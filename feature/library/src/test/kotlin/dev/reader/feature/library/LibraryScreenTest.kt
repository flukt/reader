package dev.reader.feature.library

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import dev.reader.core.domain.model.Book
import dev.reader.core.domain.model.BookFormat
import dev.reader.core.domain.repo.BookRepository
import dev.reader.core.domain.usecase.ImportBookUseCase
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

    private fun setScreen(
        books: List<Book>,
        onOpenBook: (String) -> Unit = {},
    ) {
        val repository = FakeBookRepository(books)
        val viewModel = LibraryViewModel(repository, ImportBookUseCase(repository))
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

    private fun book(id: String, title: String, author: String, addedAt: Long) = Book(
        id = id,
        title = title,
        authors = listOf(author),
        format = BookFormat.EPUB,
        location = "/tmp/$id.epub",
        addedAtEpochMs = addedAt,
    )
}