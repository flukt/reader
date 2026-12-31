package dev.reader.feature.catalog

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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/**
 * Примечание: с UnconfinedTestDispatcher все viewModelScope.launch выполняются
 * синхронно, поэтому состояние проверяется через uiState.value без подсчёта эмиссий.
 */
class CatalogViewModelTest {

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
        private val authorsList: List<CatalogAuthor> = listOf(
            CatalogAuthor("flibusta", "345792", "Михаил Булгаков", 12),
        ),
        private val authorBooksList: List<CatalogSearchResult> = listOf(
            CatalogSearchResult(
                "flibusta", "/b/890864", "Мастер и Маргарита", "Михаил Булгаков", BookFormat.FB2, 3435 * 1024,
            ),
        ),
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
            return authorsList
        }

        override suspend fun authorBooks(sourceId: String, authorId: String) = authorBooksList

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

    @Before
    fun setup() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun teardown() {
        Dispatchers.resetMain()
    }

    private fun newViewModel(
        catalog: CatalogRepository = FakeCatalogRepository(),
        books: BookRepository = FakeBookRepository(),
        downloads: DownloadManager = FakeDownloadManager(),
    ) = CatalogViewModel(catalog, AddCatalogBookUseCase(catalog, books, downloads))

    @Test
    fun `loads sources on init and selects first`() = runTest {
        val vm = newViewModel()
        val state = vm.uiState.value
        assertEquals(2, state.sources.size)
        assertEquals("flibusta", state.selectedSourceId)
        assertNull(state.error)
    }

    @Test
    fun `search populates results`() = runTest {
        val catalog = FakeCatalogRepository()
        val vm = newViewModel(catalog)

        vm.onQueryChange("пушкин")
        vm.search()

        val state = vm.uiState.value
        assertEquals(1, state.results.size)
        assertEquals("Капитанская дочка", state.results[0].title)
        assertEquals(false, state.isSearching)
        assertNull(state.error)
        assertEquals("пушкин", catalog.lastSearchQuery)
        assertEquals("flibusta", catalog.lastSearchSource)
    }

    @Test
    fun `search error is surfaced`() = runTest {
        val vm = newViewModel(catalog = FakeCatalogRepository(searchError = RuntimeException("Сеть недоступна")))

        vm.onQueryChange("тест")
        vm.search()

        val state = vm.uiState.value
        assertEquals("Сеть недоступна", state.error)
        assertEquals(false, state.isSearching)
    }

    @Test
    fun `add to library saves book and enqueues download`() = runTest {
        val books = FakeBookRepository()
        val downloads = FakeDownloadManager()
        val vm = newViewModel(books = books, downloads = downloads)

        val result = CatalogSearchResult(
            "flibusta", "/get/mirror/abc?fb2=1", "Капитанская дочка", "Пушкин", BookFormat.FB2, 0,
        )
        vm.addToLibrary(result)

        assertEquals(1, books.saved.size)
        assertEquals("flibusta:/get/mirror/abc?fb2=1", books.saved[0].id)
        assertEquals(1, downloads.enqueued.size)
        assertEquals("flibusta:/get/mirror/abc?fb2=1", vm.uiState.value.addedKeys.single())
    }

    @Test
    fun `add to library failure is surfaced`() = runTest {
        // Каталог без ссылок скачивания => AddCatalogBookUseCase бросает ошибку.
        val catalog = object : CatalogRepository by FakeCatalogRepository() {
            override suspend fun downloadLinks(sourceId: String, externalId: String) = emptyList<DownloadLink>()
        }
        val vm = newViewModel(catalog = catalog)

        vm.addToLibrary(
            CatalogSearchResult("flibusta", "id1", "Книга", "Автор", BookFormat.FB2, 0),
        )

        val error = vm.uiState.value.error
        assertEquals(true, error?.contains("ссылки скачивания") == true)
    }

    @Test
    fun `source selection clears results`() = runTest {
        val vm = newViewModel()
        vm.onSourceSelected("zlibrary")
        val state = vm.uiState.value
        assertEquals("zlibrary", state.selectedSourceId)
        assertEquals(0, state.results.size)
    }

    @Test
    fun `blank query does not search`() = runTest {
        val catalog = FakeCatalogRepository()
        val vm = newViewModel(catalog)

        vm.onQueryChange("   ")
        vm.search()

        assertNull(catalog.lastSearchQuery)
        assertEquals(0, vm.uiState.value.results.size)
    }

    @Test
    fun `author mode search populates authors`() = runTest {
        val catalog = FakeCatalogRepository()
        val vm = newViewModel(catalog)

        vm.onSearchModeChange(SearchMode.AUTHORS)
        vm.onQueryChange("булгаков")
        vm.search()

        val state = vm.uiState.value
        assertEquals(1, state.authors.size)
        assertEquals("Михаил Булгаков", state.authors[0].name)
        assertEquals(12, state.authors[0].bookCount)
        assertEquals(0, state.results.size) // выдача книг очищена
        assertEquals("булгаков", catalog.lastSearchQuery)
    }

    @Test
    fun `mode switch clears previous output`() = runTest {
        val vm = newViewModel()

        vm.onQueryChange("пушкин")
        vm.search()
        assertEquals(1, vm.uiState.value.results.size)

        vm.onSearchModeChange(SearchMode.AUTHORS)
        val state = vm.uiState.value
        assertEquals(0, state.results.size)
        assertEquals(0, state.authors.size)
    }

    @Test
    fun `openAuthor loads author books and closeAuthor clears them`() = runTest {
        val vm = newViewModel()

        vm.openAuthor(CatalogAuthor("flibusta", "345792", "Михаил Булгаков", 12))

        val state = vm.uiState.value
        assertEquals("Михаил Булгаков", state.selectedAuthor?.name)
        assertEquals(1, state.authorBooks.size)
        assertEquals("Мастер и Маргарита", state.authorBooks[0].title)

        vm.closeAuthor()
        assertNull(vm.uiState.value.selectedAuthor)
        assertEquals(0, vm.uiState.value.authorBooks.size)
    }

    @Test
    fun `author search error is surfaced`() = runTest {
        val vm = newViewModel(catalog = FakeCatalogRepository(searchError = RuntimeException("Сеть недоступна")))

        vm.onSearchModeChange(SearchMode.AUTHORS)
        vm.onQueryChange("тест")
        vm.search()

        assertEquals("Сеть недоступна", vm.uiState.value.error)
        assertFalse(vm.uiState.value.isSearching)
    }
}