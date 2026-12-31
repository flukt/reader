package dev.reader.feature.library

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextInput
import dev.reader.core.domain.model.Book
import dev.reader.core.domain.model.BookFormat
import dev.reader.core.domain.repo.BookRepository
import dev.reader.core.domain.usecase.ImportBookUseCase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Демонстрационный Compose UI-тест под Robolectric (JVM, внутри Docker-гейта):
 * экран библиотеки рендерится с реальным VM на фейковом репозитории.
 * Полный набор сценариев — этап 9.4.
 */
@RunWith(RobolectricTestRunner::class)
class LibraryScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private class FakeBookRepository(initial: List<Book>) : BookRepository {
        private val state = MutableStateFlow(initial)

        override fun observeAll(): Flow<List<Book>> = state

        override suspend fun getById(id: String): Book? = state.value.find { it.id == id }
        override suspend fun upsert(book: Book) = Unit
        override suspend fun delete(id: String) = Unit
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
    fun `empty library shows placeholder`() {
        setScreen(emptyList())

        composeRule
            .onNodeWithText("Библиотека пуста.\nДобавьте книгу кнопкой «+» или найдите её в каталогах.")
            .assertIsDisplayed()
    }

    private fun setScreen(books: List<Book>) {
        val repository = FakeBookRepository(books)
        val viewModel = LibraryViewModel(repository, ImportBookUseCase(repository))
        composeRule.setContent {
            LibraryScreen(onOpenBook = {}, viewModel = viewModel)
        }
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