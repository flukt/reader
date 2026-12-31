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
    }

    @Test
    fun `library shows books`() {
        setScreen(
            listOf(
                book("1", "Война и мир", "Толстой", addedAt = 300),
                book("2", "Капитанская дочка", "Пушкин", addedAt = 100),
                book("3", "Гарри Поттер", "Роулинг", addedAt = 200),
            ),
        )

        composeRule.onNodeWithText("Война и мир").assertIsDisplayed()
        composeRule.onNodeWithText("Толстой").assertIsDisplayed()
        composeRule.onNodeWithText("Гарри Поттер").assertIsDisplayed()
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
                book("1", "Война и мир", "Толстой", addedAt = 300),
                book("2", "Капитанская дочка", "Пушкин", addedAt = 100),
                book("3", "Гарри Поттер", "Роулинг", addedAt = 200),
            ),
        )

        // Меню сортировки → «Название (А–Я)».
        composeRule.onNodeWithText("Сначала новые").performClick()
        composeRule.onNodeWithText("Название (А–Я)").performClick()

        // Порядок по названию: Война и мир < Гарри Поттер < Капитанская дочка.
        assertOrder("Война и мир", "Гарри Поттер", "Капитанская дочка")
    }

    @Test
    fun `delete button removes book`() {
        setScreen(
            listOf(
                book("1", "Война и мир", "Толстой", addedAt = 300),
                book("2", "Капитанская дочка", "Пушкин", addedAt = 100),
            ),
        )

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

        composeRule.onNodeWithText("Война и мир").performClick()

        assertEquals(listOf("1"), opened)
    }

    // ---------- статусы загрузки на карточке ----------

    @Test
    fun `downloaded book shows check icon instead of download button`() {
        setScreen(listOf(book("1", "Война и мир", "Толстой", addedAt = 300)))

        composeRule.onNodeWithContentDescription("Файл загружен").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Скачать книгу").assertDoesNotExist()
    }

    @Test
    fun `not downloaded book shows download button and tap retries`() {
        setScreen(
            listOf(book("1", "Капитанская дочка", "Пушкин", addedAt = 300, location = null, url = "https://example.com/b.epub")),
        )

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
    ) = Book(
        id = id,
        title = title,
        authors = listOf(author),
        format = BookFormat.EPUB,
        location = location,
        addedAtEpochMs = addedAt,
        downloadUrl = url,
        downloadSizeBytes = 1024,
    )
}