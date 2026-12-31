package dev.reader.feature.library

import app.cash.turbine.test
import dev.reader.core.domain.model.AuthorEntry
import dev.reader.core.domain.model.Book
import dev.reader.core.domain.model.BookFormat
import dev.reader.core.domain.model.DownloadLink
import dev.reader.core.domain.model.DownloadState
import dev.reader.core.domain.model.SortOrder
import dev.reader.core.domain.repo.BookRepository
import dev.reader.core.domain.repo.DownloadManager
import dev.reader.core.domain.usecase.ImportBookUseCase
import dev.reader.core.domain.usecase.StartDownloadUseCase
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

        override suspend fun setFavorite(id: String, favorite: Boolean) {
            val index = books.indexOfFirst { it.id == id }
            if (index >= 0) books[index] = books[index].copy(isFavorite = favorite)
            state.value = books.toList()
        }
    }

    /** Фейк менеджера загрузок: состояния — внешний StateFlow, retry пишется в журнал. */
    private class FakeDownloadManager : DownloadManager {
        val states = MutableStateFlow<Map<String, DownloadState>>(emptyMap())
        val retried = mutableListOf<Pair<DownloadLink, String>>()
        override fun enqueue(link: DownloadLink, bookId: String) = Unit
        override fun retry(link: DownloadLink, bookId: String) { retried += link to bookId }
        override fun observeStates(): Flow<Map<String, DownloadState>> = states
    }

    private lateinit var repository: FakeBookRepository
    private lateinit var downloadManager: FakeDownloadManager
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
        downloadManager = FakeDownloadManager()
        viewModel = LibraryViewModel(
            repository,
            ImportBookUseCase(repository),
            downloadManager,
            StartDownloadUseCase(repository, downloadManager),
        )
    }

    @After
    fun teardown() {
        Dispatchers.resetMain()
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

    // ---------- состояния загрузок и диалог ошибки ----------

    @Test
    fun `download states flow into ui state`() = runTest {
        viewModel.uiState.test {
            awaitItem() // initial
            downloadManager.states.value = mapOf("1" to DownloadState.InProgress(42))
            val updated = awaitItem()
            assertEquals(DownloadState.InProgress(42), updated.downloadStates["1"])
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `download click retries with saved url`() = runTest {
        // Книга из каталога без файла: retry берёт URL из сохранённых полей книги.
        val notDownloaded = book("1", "Война и мир", "Толстой", addedAt = 300, location = null)
        repository.upsert(notDownloaded)

        viewModel.onDownloadClick(notDownloaded)

        assertEquals(
            listOf(DownloadLink("https://example.com/1.epub", BookFormat.EPUB, 1024) to "1"),
            downloadManager.retried,
        )
    }

    @Test
    fun `error dialog opens dismisses and closes on retry`() = runTest {
        viewModel.uiState.test {
            awaitItem() // initial

            viewModel.onDownloadErrorClick("1")
            assertEquals("1", awaitItem().errorDialogBookId)

            viewModel.onDismissErrorDialog()
            assertEquals(null, awaitItem().errorDialogBookId)

            // Повторный запуск загрузки закрывает диалог ошибки.
            viewModel.onDownloadErrorClick("2")
            awaitItem()
            viewModel.onDownloadClick(book("1", "Война и мир", "Толстой", addedAt = 300))
            assertEquals(null, awaitItem().errorDialogBookId)
            cancelAndIgnoreRemainingEvents()
        }
    }

    // ---------- авторы, избранное, поиск ----------

    @Test
    fun `authors list groups books by author`() = runTest {
        viewModel.uiState.test {
            val state = awaitItem()
            // По алфавиту: Пушкин, Роулинг, Толстой — по книге на автора.
            assertEquals(
                listOf(AuthorEntry("Пушкин", 1), AuthorEntry("Роулинг", 1), AuthorEntry("Толстой", 1)),
                state.authors,
            )
            assertEquals(null, state.selectedAuthor)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `author click opens their books and back returns`() = runTest {
        viewModel.uiState.test {
            awaitItem() // initial
            viewModel.onAuthorClick("Толстой")
            val opened = awaitItem()
            assertEquals("Толстой", opened.selectedAuthor)
            assertEquals(listOf("1"), opened.authorBooks.map { it.id })

            viewModel.onBackToAuthors()
            val back = awaitItem()
            assertEquals(null, back.selectedAuthor)
            assertEquals(emptyList<String>(), back.authorBooks.map { it.id })
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `search shows flat results even with open author`() = runTest {
        viewModel.uiState.test {
            awaitItem() // initial
            viewModel.onAuthorClick("Толстой")
            awaitItem()
            viewModel.onSearchChange("пуш")
            val searched = awaitItem()
            assertEquals(listOf("2"), searched.books.map { it.id })
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `toggle favorite moves book to favorites section`() = runTest {
        viewModel.uiState.test {
            val initial = awaitItem()
            assertEquals(emptyList<String>(), initial.favorites.map { it.id })

            viewModel.onToggleFavorite(book("1", "Война и мир", "Толстой", addedAt = 300))
            val updated = awaitItem()
            assertEquals(listOf("1"), updated.favorites.map { it.id })

            // Повторный клик убирает из избранного.
            viewModel.onToggleFavorite(updated.favorites.single())
            assertEquals(emptyList<String>(), awaitItem().favorites.map { it.id })
            cancelAndIgnoreRemainingEvents()
        }
    }
}