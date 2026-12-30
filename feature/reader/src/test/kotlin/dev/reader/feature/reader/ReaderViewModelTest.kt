package dev.reader.feature.reader

import app.cash.turbine.test
import dev.reader.bookio.api.loader.BookDocumentLoader
import dev.reader.bookio.api.model.Block
import dev.reader.bookio.api.model.BookDocument
import dev.reader.bookio.api.model.Chapter
import dev.reader.bookio.api.model.Footnote
import dev.reader.bookio.api.model.Span
import dev.reader.core.domain.model.Book
import dev.reader.core.domain.model.BookFormat
import dev.reader.core.domain.repo.BookRepository
import dev.reader.feature.reader.pagination.PaginationEngine
import dev.reader.feature.reader.pagination.TapResolver
import dev.reader.feature.reader.pagination.TextMeasurer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class ReaderViewModelTest {

    private class FakeBookRepository(private val book: Book?) : BookRepository {
        var markedOpened: String? = null
        override fun observeAll(): Flow<List<Book>> = flowOf(listOfNotNull(book))
        override suspend fun getById(id: String): Book? = book?.takeIf { it.id == id }
        override suspend fun upsert(book: Book) = Unit
        override suspend fun delete(id: String) = Unit
        override suspend fun updateProgress(id: String, percent: Int) = Unit
        override suspend fun markOpened(id: String, atEpochMs: Long) { markedOpened = id }
    }

    private class FakeLoader(private val document: BookDocument?) : BookDocumentLoader {
        override suspend fun load(book: Book): BookDocument =
            document ?: error("Документ не задан")
    }

    private val book = Book(
        id = "book-1",
        title = "Тестовая книга",
        authors = listOf("Автор"),
        format = BookFormat.EPUB,
        location = "/tmp/book.epub",
        addedAtEpochMs = 0L,
    )

    // Текст: "Текст [1] продолжение" (21 символ). При density=1 и шрифте 18sp
    // ViewModel считает ~9px на символ; тап в x=78 даёт смещение 6 — начало "[1]".
    private val document = BookDocument(
        title = "Тестовая книга",
        chapters = listOf(
            Chapter(
                id = "ch-0",
                title = "Глава 1",
                blocks = listOf(
                    Block.Text(
                        listOf(
                            Span("Текст "),
                            Span("[1]", footnoteId = "fn1"),
                            Span(" продолжение"),
                        ),
                    ),
                ),
            ),
        ),
        footnotes = mapOf(
            "fn1" to Footnote("fn1", listOf(Block.Text(listOf(Span("Текст сноски."))))),
        ),
    )

    private lateinit var repository: FakeBookRepository
    private lateinit var viewModel: ReaderViewModel

    @Before
    fun setup() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        repository = FakeBookRepository(book)
        viewModel = newViewModel(repository)
    }

    @After
    fun teardown() {
        Dispatchers.resetMain()
    }

    private fun newViewModel(repo: BookRepository) = ReaderViewModel(
        bookRepository = repo,
        documentLoader = FakeLoader(document),
        // 1 строка на блок — текст гарантированно в одну строку.
        paginationEngine = PaginationEngine(TextMeasurer { _, _, _ -> 1 }),
        tapResolver = TapResolver(),
    )

    /**
     * Открывает книгу и задаёт геометрию. Эмиссии состояния по порядку:
     * B — isLoading=true, C — книга загружена, D — страница построена.
     */
    private fun openBookWithGeometry() {
        viewModel.onBookOpened(book.id)
        // Геометрия: ширина 1000px, высота 500px, плотность 1 => fontSizePx = 18.
        viewModel.onPageGeometryChanged(widthPx = 1000, heightPx = 500, density = 1f)
    }

    @Test
    fun `opening book loads document and paginates`() = runTest {
        viewModel.uiState.test {
            awaitItem() // A: initial
            openBookWithGeometry()
            skipItems(2) // B: isLoading, C: загружена
            val state = awaitItem() // D: страница построена

            assertEquals("Тестовая книга", state.bookTitle)
            assertEquals(1, state.chapters.size)
            assertEquals("Глава 1", state.chapters[0].title)
            assertNotNull(state.page)
            assertEquals(1, state.pageCount)
            assertNull(state.error)
            assertEquals(book.id, repository.markedOpened)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `tap on footnote reference opens popup`() = runTest {
        viewModel.uiState.test {
            awaitItem() // A
            openBookWithGeometry()
            skipItems(2) // B, C
            awaitItem() // D

            // Тап: y=30 => строка 0; x=78 => смещение 6 символов => span "[1]".
            viewModel.onTap(xPx = 78f, yPx = 30f)

            val withPopup = awaitItem() // E
            val popup = withPopup.footnotePopup
            assertNotNull("ожидалась всплывающая сноска", popup)
            assertEquals("fn1", popup!!.footnote.id)
            assertEquals("[1]", popup.anchorText)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `tap on plain text does not open popup`() = runTest {
        viewModel.uiState.test {
            awaitItem() // A
            openBookWithGeometry()
            skipItems(3) // B, C, D

            viewModel.onTap(xPx = 30f, yPx = 30f) // смещение ~0 => span "Текст ", без сноски

            expectNoEvents() // состояние не изменилось
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `dismiss footnote closes popup`() = runTest {
        viewModel.uiState.test {
            awaitItem() // A
            openBookWithGeometry()
            skipItems(2) // B, C
            awaitItem() // D

            viewModel.onTap(xPx = 78f, yPx = 30f)
            assertNotNull(awaitItem().footnotePopup) // E

            viewModel.dismissFootnote()
            assertNull(awaitItem().footnotePopup) // F
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `missing book sets error`() = runTest {
        val vm = newViewModel(FakeBookRepository(book = null))
        vm.uiState.test {
            awaitItem() // A
            vm.onBookOpened("nonexistent")
            skipItems(1) // B: isLoading=true
            val state = awaitItem() // C: ошибка
            assertEquals("Книга не найдена", state.error)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `page navigation stays within bounds`() = runTest {
        viewModel.uiState.test {
            awaitItem() // A
            openBookWithGeometry()
            skipItems(3) // B, C, D

            // Страница одна: prev/next не меняют состояние.
            viewModel.prevPage()
            viewModel.nextPage()
            expectNoEvents()
            cancelAndIgnoreRemainingEvents()
        }
    }
}