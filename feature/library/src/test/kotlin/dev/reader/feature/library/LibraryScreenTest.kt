package dev.reader.feature.library

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import dev.reader.core.domain.model.Book
import dev.reader.core.domain.model.BookFormat
import dev.reader.core.domain.model.DownloadLink
import dev.reader.core.domain.model.DownloadState
import dev.reader.core.domain.repo.BookRepository
import dev.reader.core.domain.repo.DownloadManager
import dev.reader.core.domain.usecase.ImportBookUseCase
import dev.reader.core.domain.usecase.StartDownloadUseCase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * UI-тесты экрана библиотеки под Robolectric (JVM, внутри Docker-гейта):
 * экран рендерится с реальным VM на фейковом репозитории (этап 9.4).
 */
@RunWith(RobolectricTestRunner::class)
class LibraryScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    /** Фейк-репозиторий: список в StateFlow, delete/upsert мутируют его. */
    private class FakeBookRepository(initial: List<Book>) : BookRepository {
        private val books = initial.toMutableList()
        private val state = MutableStateFlow(books.toList())

        override fun observeAll(): Flow<List<Book>> = state

        override suspend fun getById(id: String): Book? = books.find { it.id == id }
        override suspend fun upsert(book: Book) {
            val index = books.indexOfFirst { it.id == book.id }
            if (index >= 0) books[index] = book else books += book
            state.value = books.toList()
        }

        override suspend fun delete(id: String) {
            books.removeAll { it.id == id }
            state.value = books.toList()
        }

        override suspend fun updateProgress(id: String, percent: Int) = Unit
        override suspend fun markOpened(id: String, atEpochMs: Long) = Unit

        override suspend fun setFavorite(id: String, favorite: Boolean) {
            val index = books.indexOfFirst { it.id == id }
            if (index >= 0) books[index] = books[index].copy(isFavorite = favorite)
            state.value = books.toList()
        }
    }

    @Test
    fun `main list shows authors and tapping opens their books`() {
        setScreen(
            listOf(
                book("1", "Война и мир", "Толстой", addedAt = 300),
                book("2", "Капитанская дочка", "Пушкин", addedAt = 100),
                book("3", "Гарри Поттер", "Роулинг", addedAt = 200),
            ),
        )

        // Основной список — авторы, а не книги.
        composeRule.onNodeWithText("Толстой").assertIsDisplayed()
        composeRule.onNodeWithText("Война и мир").assertDoesNotExist()

        composeRule.onNodeWithText("Толстой").performClick()

        composeRule.onNodeWithText("Война и мир").assertIsDisplayed()
        composeRule.onNodeWithText("Капитанская дочка").assertDoesNotExist()
    }

    @Test
    fun `search filters books by title and author`() {
        setScreen(
            listOf(
                book("1", "Война и мир", "Толстой", addedAt = 300),
                book("2", "Капитанская дочка", "Пушкин", addedAt = 100),
            ),
        )

        composeRule.onNodeWithText("Поиск по названию и авторам").performTextInput("Пушкин")

        composeRule.onNodeWithText("Капитанская дочка").assertIsDisplayed()
        composeRule.onNodeWithText("Война и мир").assertDoesNotExist()
    }

    @Test
    fun `sort menu reorders books by title`() {
        setScreen(
            listOf(
                book("1", "Альфа", "Толстой", addedAt = 300),
                book("2", "Бета", "Толстой", addedAt = 100),
                book("3", "Гамма", "Толстой", addedAt = 200),
            ),
        )
        // Плоские результаты поиска — без шапки автора, все три карточки видны.
        composeRule.onNodeWithText("Поиск по названию и авторам").performTextInput("а")

        // Меню сортировки → «Название (А–Я)».
        composeRule.onNodeWithText("Сначала новые").performClick()
        composeRule.onNodeWithText("Название (А–Я)").performClick()

        // Порядок по названию: Альфа < Бета < Гамма.
        assertOrder("Альфа", "Бета", "Гамма")
    }

    @Test
    fun `delete button removes book`() {
        setScreen(
            listOf(
                book("1", "Война и мир", "Толстой", addedAt = 300),
                book("2", "Капитанская дочка", "Толстой", addedAt = 100),
            ),
        )
        composeRule.onNodeWithText("Толстой").performClick()

        // Первая карточка в порядке «сначала новые» — «Война и мир».
        composeRule.onAllNodesWithText("Удалить")[0].performClick()

        composeRule.onNodeWithText("Война и мир").assertDoesNotExist()
        composeRule.onNodeWithText("Капитанская дочка").assertIsDisplayed()
    }

    @Test
    fun `clicking book card opens it`() {
        val opened = mutableListOf<String>()
        setScreen(
            listOf(book("1", "Война и мир", "Толстой", addedAt = 300)),
            onOpenBook = { opened += it },
        )
        composeRule.onNodeWithText("Толстой").performClick()

        composeRule.onNodeWithText("Война и мир").performClick()

        assertEquals(listOf("1"), opened)
    }

    // ---------- статусы загрузки на карточке ----------

    @Test
    fun `downloaded book shows check icon instead of download button`() {
        setScreen(listOf(book("1", "Война и мир", "Толстой", addedAt = 300)))
        composeRule.onNodeWithText("Толстой").performClick()

        composeRule.onNodeWithContentDescription("Файл загружен").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Скачать книгу").assertDoesNotExist()
    }

    @Test
    fun `not downloaded book shows download button and tap retries`() {
        setScreen(
            listOf(book("1", "Капитанская дочка", "Пушкин", addedAt = 300, location = null, url = "https://example.com/b.epub")),
        )
        composeRule.onNodeWithText("Пушкин").performClick()

        composeRule.onNodeWithContentDescription("Скачать книгу").performClick()

        assertEquals(1, downloadManager.retried.size)
        assertEquals("https://example.com/b.epub", downloadManager.retried.single().first.url)
    }

    @Test
    fun `failed download shows error icon with dialog and retry clears it`() {
        val states = MutableStateFlow<Map<String, DownloadState>>(
            mapOf("1" to DownloadState.Failed("соединение сброшено")),
        )
        setScreen(
            listOf(book("1", "Война и мир", "Толстой", addedAt = 300, location = null)),
            states = states,
        )
        composeRule.onNodeWithText("Толстой").performClick()

        // Иконка ошибки рядом с кнопкой загрузки; тап по ней — диалог с текстом.
        composeRule.onNodeWithContentDescription("Ошибка загрузки").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Ошибка загрузки").performClick()
        composeRule.onNodeWithText("соединение сброшено").assertIsDisplayed()

        // Повторный клик по кнопке загрузки: диалог закрыт, загрузка перезапущена.
        composeRule.onNodeWithContentDescription("Скачать книгу").performClick()
        composeRule.onNodeWithText("соединение сброшено").assertDoesNotExist()
        assertEquals(1, downloadManager.retried.size)

        // Работа перешла в RUNNING: иконка ошибки исчезает сама.
        states.value = mapOf<String, DownloadState>("1" to DownloadState.InProgress(null))
        composeRule.onNodeWithContentDescription("Ошибка загрузки").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Загрузка файла").assertIsDisplayed()
    }

    @Test
    fun `in progress book shows spinner and percent bar`() {
        val states = MutableStateFlow<Map<String, DownloadState>>(mapOf("1" to DownloadState.InProgress(42)))
        setScreen(
            listOf(book("1", "Война и мир", "Толстой", addedAt = 300, location = null)),
            states = states,
        )
        composeRule.onNodeWithText("Толстой").performClick()

        composeRule.onNodeWithContentDescription("Загрузка файла").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Прогресс загрузки").assertIsDisplayed()
    }

    @Test
    fun `empty library shows placeholder`() {
        setScreen(emptyList())

        composeRule
            .onNodeWithText("Библиотека пуста.\nДобавьте книгу кнопкой «+» или найдите её в каталогах.")
            .assertIsDisplayed()
    }

    @Test
    fun `search with no matches shows nothing found`() {
        setScreen(listOf(book("1", "Война и мир", "Толстой", addedAt = 300)))

        composeRule.onNodeWithText("Поиск по названию и авторам").performTextInput("zzz")

        composeRule.onNodeWithText("Ничего не найдено").assertIsDisplayed()
    }

    // ---------- авторы и избранное ----------

    @Test
    fun `author row shows book count`() {
        setScreen(
            listOf(
                book("1", "Война и мир", "Толстой", addedAt = 300),
                book("2", "Анна Каренина", "Толстой", addedAt = 100),
                book("3", "Капитанская дочка", "Пушкин", addedAt = 200),
            ),
        )

        // Счётчик рядом с именем: Толстой — 2 книги, Пушкин — 1.
        composeRule.onNodeWithText("2").assertIsDisplayed()
        composeRule.onNodeWithText("1").assertIsDisplayed()
    }

    @Test
    fun `favorites section on top of authors list`() {
        setScreen(
            listOf(
                book("1", "Война и мир", "Толстой", addedAt = 300, isFavorite = true),
                book("2", "Капитанская дочка", "Пушкин", addedAt = 100),
            ),
        )

        composeRule.onNodeWithText("Избранное").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Убрать из избранного").assertIsDisplayed()
        // Избранное — выше строк авторов.
        assertOrder("Избранное", "Пушкин")
    }

    @Test
    fun `star toggles favorite and book joins favorites section`() {
        setScreen(listOf(book("1", "Война и мир", "Толстой", addedAt = 300)))

        // Основной список — авторы: открываем автора, чтобы добраться до карточки.
        composeRule.onNodeWithText("Толстой").performClick()
        composeRule.onNodeWithContentDescription("Добавить в избранное").performClick()

        // Возврат в основной список: книга в избранном.
        composeRule.onNodeWithText("← Авторы").performClick()
        composeRule.onNodeWithText("Избранное").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Убрать из избранного").assertIsDisplayed()
    }

    // ---------- настройка экрана ----------

    /** Фейк менеджера загрузок: состояния — внешний StateFlow, retry пишется в журнал. */
    private class FakeDownloadManager(
        private val states: MutableStateFlow<Map<String, DownloadState>>,
    ) : DownloadManager {
        val retried = mutableListOf<Pair<DownloadLink, String>>()
        override fun enqueue(link: DownloadLink, bookId: String) = Unit
        override fun retry(link: DownloadLink, bookId: String) { retried += link to bookId }
        override fun observeStates(): Flow<Map<String, DownloadState>> = states
    }

    private lateinit var downloadManager: FakeDownloadManager

    private fun setScreen(
        books: List<Book>,
        onOpenBook: (String) -> Unit = {},
        states: MutableStateFlow<Map<String, DownloadState>> = MutableStateFlow(emptyMap()),
    ) {
        val repository = FakeBookRepository(books)
        downloadManager = FakeDownloadManager(states)
        val viewModel = LibraryViewModel(
            repository,
            ImportBookUseCase(repository),
            downloadManager,
            StartDownloadUseCase(repository, downloadManager),
        )
        composeRule.setContent {
            LibraryScreen(onOpenBook = onOpenBook, viewModel = viewModel)
        }
        composeRule.waitForIdle()
    }

    /** Порядок книг на экране: верхние границы карточек по возрастанию. */
    private fun assertOrder(vararg titles: String) {
        val tops = titles.map { title ->
            composeRule.onNodeWithText(title).fetchSemanticsNode().boundsInRoot.top
        }
        assertEquals("Порядок: ${titles.joinToString()}", tops.sorted(), tops)
    }

    private fun book(
        id: String,
        title: String,
        author: String,
        addedAt: Long,
        location: String? = "/tmp/$id.epub",
        url: String? = "https://example.com/$id.epub",
        isFavorite: Boolean = false,
    ) = Book(
        id = id,
        title = title,
        authors = listOf(author),
        format = BookFormat.EPUB,
        location = location,
        addedAtEpochMs = addedAt,
        downloadUrl = url,
        downloadSizeBytes = 1024,
        isFavorite = isFavorite,
    )
}