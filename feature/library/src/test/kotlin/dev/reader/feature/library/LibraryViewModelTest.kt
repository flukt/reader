package dev.reader.feature.library

import app.cash.turbine.test
import dev.reader.core.domain.model.Book
import dev.reader.core.domain.model.BookFormat
import dev.reader.core.domain.model.SortOrder
import dev.reader.core.domain.repo.BookRepository
import dev.reader.core.domain.usecase.ImportBookUseCase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class LibraryViewModelTest {

    private class FakeBookRepository(initial: List<Book> = emptyList()) : BookRepository {
        private val state = MutableStateFlow(initial)
        val books = initial.toMutableList()

        override fun observeAll(): Flow<List<Book>> = state

        override suspend fun getById(id: String): Book? = books.find { it.id == id }

        override suspend fun upsert(book: Book) {
            books.removeAll { it.id == book.id }
            books += book
            state.value = books.toList()
        }

        override suspend fun delete(id: String) {
            books.removeAll { it.id == id }
            state.value = books.toList()
        }

        override suspend fun updateProgress(id: String, percent: Int) = Unit
        override suspend fun markOpened(id: String, atEpochMs: Long) = Unit
    }

    private lateinit var repository: FakeBookRepository
    private lateinit var viewModel: LibraryViewModel

    @Before
    fun setup() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        repository = FakeBookRepository(
            listOf(
                book("1", "Война и мир", "Толстой", addedAt = 300),
                book("2", "Капитанская дочка", "Пушкин", addedAt = 100),
                book("3", "Гарри Поттер", "Роулинг", addedAt = 200),
            ),
        )
        viewModel = LibraryViewModel(repository, ImportBookUseCase(repository))
    }

    @After
    fun teardown() {
        Dispatchers.resetMain()
    }

    private fun book(id: String, title: String, author: String, addedAt: Long) = Book(
        id = id,
        title = title,
        authors = listOf(author),
        format = BookFormat.EPUB,
        location = "/tmp/$id.epub",
        addedAtEpochMs = addedAt,
    )

    @Test
    fun `initial state shows all books sorted by added desc`() = runTest {
        viewModel.uiState.test {
            val state = awaitItem()
            assertEquals(listOf("1", "3", "2"), state.books.map { it.id })
            assertEquals(SortOrder.ADDED_DESC, state.sort)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `search filters books by title and author`() = runTest {
        viewModel.uiState.test {
            awaitItem() // initial
            viewModel.onSearchChange("пуш")
            val filtered = awaitItem()
            assertEquals(listOf("2"), filtered.books.map { it.id })
            assertEquals("пуш", filtered.search)

            viewModel.onSearchChange("")
            val restored = awaitItem()
            assertEquals(3, restored.books.size)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `sort change reorders books`() = runTest {
        viewModel.uiState.test {
            awaitItem() // initial
            viewModel.onSortChange(SortOrder.AUTHOR_ASC)
            val sorted = awaitItem()
            // По алфавиту: Пушкин (2), Роулинг (3), Толстой (1)
            assertEquals(listOf("2", "3", "1"), sorted.books.map { it.id })
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `delete removes book from state`() = runTest {
        viewModel.uiState.test {
            awaitItem() // initial
            viewModel.deleteBook("3")
            val updated = awaitItem()
            assertEquals(listOf("1", "2"), updated.books.map { it.id })
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `import adds book derived from file name`() = runTest {
        viewModel.uiState.test {
            awaitItem() // initial
            viewModel.onImported("content://docs/document/123", "Мастер и Маргарита.fb2")
            val updated = awaitItem()
            assertEquals(4, updated.books.size)
            val imported = updated.books.first { it.id !in setOf("1", "2", "3") }
            assertEquals("Мастер и Маргарита", imported.title)
            assertEquals(BookFormat.FB2, imported.format)
            cancelAndIgnoreRemainingEvents()
        }
    }
}