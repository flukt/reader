package dev.reader.feature.catalog

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import dev.reader.core.domain.model.Book
import dev.reader.core.domain.model.BookFormat
import dev.reader.core.domain.model.CatalogAuthor
import dev.reader.core.domain.model.CatalogSearchResult
import dev.reader.core.domain.model.CatalogSource
import dev.reader.core.domain.model.DownloadLink
import dev.reader.core.domain.model.DownloadState
import dev.reader.core.domain.repo.BookRepository
import dev.reader.core.domain.repo.CatalogRepository
import dev.reader.core.domain.repo.DownloadManager
import dev.reader.core.domain.usecase.AddCatalogBookUseCase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * UI-тесты экрана каталогов под Robolectric (JVM, внутри Docker-гейта): экран
 * рендерится с реальным VM на фейках — поиск, выбор источника, добавление книги
 * в библиотеку (этап 9.5).
 *
 * Фейки продублированы из [CatalogViewModelTest] (там они приватные).
 * Состояние выбранного источника проверяется через VM: FilterChip в Material3
 * не экспонирует selected-семантику (только визуальное выделение).
 */
@RunWith(RobolectricTestRunner::class)
class CatalogScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    // ---------- фейки ----------

    private class FakeCatalogRepository(
        private val sourcesList: List<CatalogSource> = listOf(
            CatalogSource("flibusta", "Flibusta", "https://flibusta.site"),
            CatalogSource("zlibrary", "Z-Library", "https://z-library.sk"),
        ),
        private val searchResults: List<CatalogSearchResult> = listOf(
            CatalogSearchResult(
                "flibusta", "/get/mirror/abc?fb2=1", "Капитанская дочка", "Пушкин", BookFormat.FB2, 512 * 1024,
            ),
        ),
        private val searchError: Exception? = null,
    ) : CatalogRepository {
        var lastSearchQuery: String? = null
        var lastSearchSource: String? = null

        override suspend fun sources() = sourcesList

        override suspend fun search(sourceId: String, query: String): List<CatalogSearchResult> {
            lastSearchSource = sourceId
            lastSearchQuery = query
            searchError?.let { throw it }
            return searchResults
        }

        override suspend fun searchAuthors(sourceId: String, query: String): List<CatalogAuthor> {
            lastSearchSource = sourceId
            lastSearchQuery = query
            searchError?.let { throw it }
            return listOf(CatalogAuthor("flibusta", "345792", "Михаил Булгаков", 12))
        }

        override suspend fun authorBooks(sourceId: String, authorId: String) = listOf(
            CatalogSearchResult(
                "flibusta", "/b/890864", "Мастер и Маргарита", "Михаил Булгаков", BookFormat.FB2, 3435 * 1024,
            ),
        )

        override suspend fun downloadLinks(sourceId: String, externalId: String) =
            listOf(DownloadLink("https://example.com/book.fb2", BookFormat.FB2, 512 * 1024))
    }

    private class FakeBookRepository : BookRepository {
        val saved = mutableListOf<Book>()
        override fun observeAll(): Flow<List<Book>> = MutableStateFlow(saved.toList())
        override suspend fun getById(id: String): Book? = saved.find { it.id == id }
        override suspend fun upsert(book: Book) { saved += book }
        override suspend fun delete(id: String) = Unit
        override suspend fun updateProgress(id: String, percent: Int) = Unit
        override suspend fun markOpened(id: String, atEpochMs: Long) = Unit
        override suspend fun setFavorite(id: String, favorite: Boolean) = Unit
    }

    private class FakeDownloadManager : DownloadManager {
        val enqueued = mutableListOf<Pair<DownloadLink, String>>()
        override fun enqueue(link: DownloadLink, bookId: String) { enqueued += link to bookId }
        override fun retry(link: DownloadLink, bookId: String) = Unit
        override fun observeStates(): Flow<Map<String, DownloadState>> = flowOf(emptyMap())
    }

    private lateinit var catalogRepo: FakeCatalogRepository
    private lateinit var booksRepo: FakeBookRepository
    private lateinit var downloadManager: FakeDownloadManager
    private lateinit var viewModel: CatalogViewModel

    // ---------- тесты ----------

    @Test
    fun `sources loaded and first selected`() {
        setScreen()

        composeRule.onNodeWithText("Flibusta").assertIsDisplayed()
        composeRule.onNodeWithText("Z-Library").assertIsDisplayed()
        assertEquals("flibusta", viewModel.uiState.value.selectedSourceId)
    }

    @Test
    fun `search shows results`() {
        setScreen()

        composeRule.onNodeWithText("Поиск книги или автора").performTextInput("пушкин")
        composeRule.onNodeWithText("Найти").performClick()

        composeRule.onNodeWithText("Капитанская дочка").assertIsDisplayed()
        composeRule.onNodeWithText("Пушкин").assertIsDisplayed()
        composeRule.onNodeWithText("fb2 · 512 kB").assertIsDisplayed()
        assertEquals("пушкин", catalogRepo.lastSearchQuery)
        assertEquals("flibusta", catalogRepo.lastSearchSource)
    }

    @Test
    fun `search error is shown`() {
        setScreen(searchError = RuntimeException("Сеть недоступна"))

        composeRule.onNodeWithText("Поиск книги или автора").performTextInput("тест")
        composeRule.onNodeWithText("Найти").performClick()

        composeRule.onNodeWithText("Сеть недоступна").assertIsDisplayed()
    }

    @Test
    fun `add to library marks result added`() {
        setScreen()

        composeRule.onNodeWithText("Поиск книги или автора").performTextInput("пушкин")
        composeRule.onNodeWithText("Найти").performClick()
        composeRule.onNodeWithText("В библиотеку").performClick()

        // Кнопка стала неактивной «Добавлено ✓»; книга сохранена, скачивание в очереди.
        composeRule.onNodeWithText("Добавлено ✓").assertIsDisplayed().assertIsNotEnabled()
        assertEquals(1, booksRepo.saved.size)
        assertEquals("flibusta:/get/mirror/abc?fb2=1", booksRepo.saved[0].id)
        assertEquals(1, downloadManager.enqueued.size)
    }

    @Test
    fun `source selection clears results`() {
        setScreen()

        composeRule.onNodeWithText("Поиск книги или автора").performTextInput("пушкин")
        composeRule.onNodeWithText("Найти").performClick()
        composeRule.onNodeWithText("Капитанская дочка").assertIsDisplayed()

        // Выбор другого источника сбрасывает результаты поиска.
        composeRule.onNodeWithText("Z-Library").performClick()

        composeRule.onNodeWithText("Капитанская дочка").assertDoesNotExist()
        assertEquals("zlibrary", viewModel.uiState.value.selectedSourceId)
    }

    @Test
    fun `blank query does not search`() {
        setScreen()

        composeRule.onNodeWithText("Найти").performClick()

        assertNull("Поиск с пустым запросом не должен вызываться", catalogRepo.lastSearchQuery)
        composeRule.onNodeWithText("Капитанская дочка").assertDoesNotExist()
    }

    @Test
    fun `author mode search shows authors with book count`() {
        setScreen()

        // Переключение в режим «Авторы»: подпись поля поиска меняется.
        composeRule.onNodeWithText("Авторы").performClick()
        composeRule.onNodeWithText("Поиск по автору").assertIsDisplayed()

        composeRule.onNodeWithText("Поиск по автору").performTextInput("булгаков")
        composeRule.onNodeWithText("Найти").performClick()

        composeRule.onNodeWithText("Михаил Булгаков").assertIsDisplayed()
        composeRule.onNodeWithText("12 книг").assertIsDisplayed() // 12 → форма «книг»
        assertEquals("булгаков", catalogRepo.lastSearchQuery)
    }

    @Test
    fun `opening author shows book list and back returns to authors`() {
        setScreen()

        composeRule.onNodeWithText("Авторы").performClick()
        composeRule.onNodeWithText("Поиск по автору").performTextInput("булгаков")
        composeRule.onNodeWithText("Найти").performClick()
        composeRule.onNodeWithText("Михаил Булгаков").performClick()

        // Книги автора: шапка с именем и карточка книги.
        // (Строка «формат · размер» не ассертится: МБ форматируется через String.format
        // с локалью устройства — в тесте недетерминированно; путь kB покрыт выше.)
        composeRule.onNodeWithText("Книги автора: Михаил Булгаков").assertIsDisplayed()
        composeRule.onNodeWithText("Мастер и Маргарита").assertIsDisplayed()

        // Кнопка добавления доступна и для книги автора.
        composeRule.onNodeWithText("В библиотеку").performClick()
        composeRule.onNodeWithText("Добавлено ✓").assertIsDisplayed()

        // Назад — снова выдача поиска по авторам.
        composeRule.onNodeWithText("← Назад").performClick()
        composeRule.onNodeWithText("Михаил Булгаков").assertIsDisplayed()
        composeRule.onNodeWithText("Книги автора: Михаил Булгаков").assertDoesNotExist()
    }

    @Test
    fun `switching mode back to books restores book search`() {
        setScreen()

        composeRule.onNodeWithText("Авторы").performClick()
        composeRule.onNodeWithText("Книги").performClick()

        // Режим книг: выдача по названию работает как раньше.
        composeRule.onNodeWithText("Поиск книги или автора").performTextInput("пушкин")
        composeRule.onNodeWithText("Найти").performClick()
        composeRule.onNodeWithText("Капитанская дочка").assertIsDisplayed()
    }

    // ---------- настройка экрана ----------

    private fun setScreen(searchError: Exception? = null) {
        catalogRepo = FakeCatalogRepository(searchError = searchError)
        booksRepo = FakeBookRepository()
        downloadManager = FakeDownloadManager()
        viewModel = CatalogViewModel(catalogRepo, AddCatalogBookUseCase(catalogRepo, booksRepo, downloadManager))
        composeRule.setContent {
            CatalogScreen(viewModel = viewModel)
        }
        composeRule.waitForIdle()
    }
}
