package dev.reader.feature.reader

import android.graphics.Bitmap
import dev.reader.bookio.api.loader.BookDocumentLoader
import dev.reader.bookio.api.model.Block
import dev.reader.bookio.api.model.BookDocument
import dev.reader.bookio.api.model.Chapter
import dev.reader.bookio.api.model.Footnote
import dev.reader.bookio.api.model.Span
import dev.reader.bookio.api.render.FixedLayoutRenderer
import dev.reader.bookio.api.render.FixedLayoutRendererFactory
import dev.reader.bookio.api.source.BookSource
import dev.reader.core.domain.model.Book
import dev.reader.core.domain.model.BookFormat
import dev.reader.core.domain.repo.BookRepository
import dev.reader.feature.reader.pagination.GridTextMeasurer
import dev.reader.feature.reader.pagination.PaginationEngine
import dev.reader.feature.reader.pagination.TapResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Примечание: с UnconfinedTestDispatcher все viewModelScope.launch выполняются
 * синхронно, поэтому состояние проверяется через uiState.value (StateFlow
 * конфлирует промежуточные эмиссии — считать их через Turbine ненадёжно).
 */
class ReaderViewModelTest {

    private class FakeBookRepository(private val books: List<Book>) : BookRepository {
        var markedOpened: String? = null
        override fun observeAll(): Flow<List<Book>> = flowOf(books)
        override suspend fun getById(id: String): Book? = books.firstOrNull { it.id == id }
        override suspend fun upsert(book: Book) = Unit
        override suspend fun delete(id: String) = Unit
        override suspend fun updateProgress(id: String, percent: Int) = Unit
        override suspend fun markOpened(id: String, atEpochMs: Long) { markedOpened = id }
    }

    private class FakeLoader(private val document: BookDocument?) : BookDocumentLoader {
        override suspend fun load(book: Book): BookDocument =
            document ?: error("Документ не задан")
    }

    /** Фейк-рендерер фикс-формата: bitmap в unit-тестах недоступен (android.jar — заглушки). */
    private class FakeFixedRenderer(private val pages: Int) : FixedLayoutRenderer {
        var closed = false
        override val pageCount: Int = pages
        override fun renderPage(index: Int, widthPx: Int, heightPx: Int): Bitmap =
            throw UnsupportedOperationException("bitmap недоступен в unit-тестах")
        override fun close() { closed = true }
    }

    private class FakeFixedFactory(
        private val renderer: FakeFixedRenderer? = null,
        private val openError: String? = null,
    ) : FixedLayoutRendererFactory {
        var openedSource: BookSource? = null
        var openedExtension: String? = null

        override fun supportsExtension(extension: String) =
            extension.lowercase() in setOf("pdf", "djvu", "djv")

        override fun open(source: BookSource, extension: String): FixedLayoutRenderer {
            openedSource = source
            openedExtension = extension
            openError?.let { throw UnsupportedOperationException(it) }
            return renderer ?: error("Рендерер не задан")
        }
    }

    private val book = Book(
        id = "book-1",
        title = "Тестовая книга",
        authors = listOf("Автор"),
        format = BookFormat.EPUB,
        location = "/tmp/book.epub",
        addedAtEpochMs = 0L,
    )

    private val pdfBook = book.copy(
        id = "book-pdf",
        title = "PDF-книга",
        format = BookFormat.PDF,
        location = "/tmp/book.pdf",
    )

    // Текст: «Текст [1] продолжение» (21 символ). Сетка измерителя: 9px на символ,
    // 20px на строку; тап в x=78 даёт смещение 8 — внутри «[1]» [6, 9).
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

    // Детерминированная сетка: 25 символов в строке (текст теста — в одну строку).
    private val measurer = GridTextMeasurer(charsPerLine = 25, charWidthPx = 9f)

    @Before
    fun setup() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        repository = FakeBookRepository(listOf(book))
        viewModel = newViewModel(repository)
    }

    @After
    fun teardown() {
        Dispatchers.resetMain()
    }

    private fun newViewModel(
        repo: BookRepository,
        factory: FixedLayoutRendererFactory = FakeFixedFactory(),
    ) = ReaderViewModel(
        bookRepository = repo,
        documentLoader = FakeLoader(document),
        fixedLayoutRendererFactory = factory,
        paginationEngine = PaginationEngine(measurer),
        tapResolver = TapResolver(measurer),
    )

    /** Открывает книгу и задаёт геометрию (ширина 1000px, высота 500px, плотность 1). */
    private fun openBookWithGeometry() {
        viewModel.onBookOpened(book.id)
        viewModel.onPageGeometryChanged(widthPx = 1000, heightPx = 500, density = 1f)
    }

    @Test
    fun `opening book loads document and paginates`() = runTest {
        openBookWithGeometry()

        val state = viewModel.uiState.value
        assertEquals("Тестовая книга", state.bookTitle)
        assertEquals(1, state.chapters.size)
        assertEquals("Глава 1", state.chapters[0].title)
        assertNotNull(state.page)
        assertEquals(1, state.pageCount)
        assertFalse(state.isLoading)
        assertNull(state.error)
        assertEquals(book.id, repository.markedOpened)
    }

    @Test
    fun `tap on footnote reference opens popup`() = runTest {
        openBookWithGeometry()

        // Тап по блоку 0: y=30 => строка 0; x=78 => смещение 8 символов => span «[1]».
        viewModel.onTap(placedIndex = 0, xPx = 78f, yPx = 30f)

        val popup = viewModel.uiState.value.footnotePopup
        assertNotNull("ожидалась всплывающая сноска", popup)
        assertEquals("fn1", popup!!.footnote.id)
        assertEquals("[1]", popup.anchorText)
    }

    @Test
    fun `tap on plain text does not open popup`() = runTest {
        openBookWithGeometry()

        viewModel.onTap(placedIndex = 0, xPx = 30f, yPx = 30f) // смещение ~3 => span «Текст », без сноски

        assertNull(viewModel.uiState.value.footnotePopup)
    }

    @Test
    fun `tap outside blocks does not open popup`() = runTest {
        openBookWithGeometry()

        // Индекс блока за границами страницы — тап игнорируется.
        viewModel.onTap(placedIndex = 42, xPx = 78f, yPx = 30f)

        assertNull(viewModel.uiState.value.footnotePopup)
    }

    @Test
    fun `dismiss footnote closes popup`() = runTest {
        openBookWithGeometry()

        viewModel.onTap(placedIndex = 0, xPx = 78f, yPx = 30f)
        assertNotNull(viewModel.uiState.value.footnotePopup)

        viewModel.dismissFootnote()
        assertNull(viewModel.uiState.value.footnotePopup)
    }

    @Test
    fun `missing book sets error`() = runTest {
        val vm = newViewModel(FakeBookRepository(books = emptyList()))

        vm.onBookOpened("nonexistent")

        val state = vm.uiState.value
        assertEquals("Книга не найдена", state.error)
        assertFalse(state.isLoading)
    }

    @Test
    fun `page navigation stays within bounds`() = runTest {
        openBookWithGeometry()

        // Страница одна: prev/next не меняют состояние.
        viewModel.prevPage()
        viewModel.nextPage()

        val state = viewModel.uiState.value
        assertEquals(0, state.currentPageIndex)
        assertEquals(1, state.pageCount)
    }

    // ---------- фиксированные форматы (PDF/DJVU) ----------

    @Test
    fun `pdf book opens in fixed page mode`() = runTest {
        val renderer = FakeFixedRenderer(pages = 5)
        val factory = FakeFixedFactory(renderer)
        val repo = FakeBookRepository(listOf(pdfBook))
        val vm = newViewModel(repo, factory)

        vm.onBookOpened(pdfBook.id)

        val state = vm.uiState.value
        assertTrue("ожидался фикс-режим", state.fixedMode)
        assertEquals(5, state.pageCount)
        assertEquals(0, state.currentPageIndex)
        assertNull(state.page) // пагинации нет
        assertEquals(emptyList<ChapterSummary>(), state.chapters)
        assertFalse(state.isLoading)
        assertNull(state.error)
        assertEquals(pdfBook.id, repo.markedOpened)
        // Файл открыт как FilePath с расширением pdf.
        assertEquals(BookSource.FilePath("/tmp/book.pdf"), factory.openedSource)
        assertEquals("pdf", factory.openedExtension)
    }

    @Test
    fun `fixed mode navigation stays within bounds`() = runTest {
        val renderer = FakeFixedRenderer(pages = 3)
        val repo = FakeBookRepository(listOf(pdfBook))
        val vm = newViewModel(repo, FakeFixedFactory(renderer))

        vm.onBookOpened(pdfBook.id)

        vm.prevPage() // за границей — без изменений
        assertEquals(0, vm.uiState.value.currentPageIndex)

        vm.nextPage()
        vm.nextPage()
        assertEquals(2, vm.uiState.value.currentPageIndex)

        vm.nextPage() // за последней страницей — без изменений
        assertEquals(2, vm.uiState.value.currentPageIndex)
    }

    @Test
    fun `content uri book opens as ContentUri source`() = runTest {
        val safBook = pdfBook.copy(location = "content://docs/provider/doc123")
        val renderer = FakeFixedRenderer(pages = 2)
        val factory = FakeFixedFactory(renderer)
        val vm = newViewModel(FakeBookRepository(listOf(safBook)), factory)

        vm.onBookOpened(safBook.id)

        assertEquals(BookSource.ContentUri("content://docs/provider/doc123"), factory.openedSource)
        assertTrue(vm.uiState.value.fixedMode)
    }

    @Test
    fun `unknown format falls back to location extension`() = runTest {
        // Формат UNKNOWN, но файл .pdf — рендерер должен выбраться по расширению.
        val unclearBook = book.copy(id = "book-x", format = BookFormat.UNKNOWN, location = "/tmp/file.pdf")
        val renderer = FakeFixedRenderer(pages = 1)
        val factory = FakeFixedFactory(renderer)
        val vm = newViewModel(FakeBookRepository(listOf(unclearBook)), factory)

        vm.onBookOpened(unclearBook.id)

        assertEquals("pdf", factory.openedExtension)
        assertTrue(vm.uiState.value.fixedMode)
    }

    @Test
    fun `renderer open failure surfaces error`() = runTest {
        // DJVU-заглушка: открытие бросает понятную ошибку — она попадает в состояние.
        val djvuBook = pdfBook.copy(id = "book-djvu", format = BookFormat.DJVU, location = "/tmp/book.djvu")
        val factory = FakeFixedFactory(openError = "DJVU пока не поддерживается")
        val vm = newViewModel(FakeBookRepository(listOf(djvuBook)), factory)

        vm.onBookOpened(djvuBook.id)

        val state = vm.uiState.value
        assertEquals("DJVU пока не поддерживается", state.error)
        assertFalse(state.isLoading)
        assertFalse(state.fixedMode)
    }

    @Test
    fun `opening another book closes previous fixed renderer`() = runTest {
        val renderer = FakeFixedRenderer(pages = 1)
        val repo = FakeBookRepository(listOf(pdfBook, book))
        val vm = newViewModel(repo, FakeFixedFactory(renderer))

        vm.onBookOpened(pdfBook.id)
        assertTrue(vm.uiState.value.fixedMode)

        vm.onBookOpened(book.id) // рефлоу-книга
        assertTrue("рендерер предыдущей книги должен быть закрыт", renderer.closed)
        assertFalse(vm.uiState.value.fixedMode)
    }

    @Test
    fun `onCleared closes fixed renderer`() = runTest {
        val renderer = FakeFixedRenderer(pages = 1)
        val vm = newViewModel(FakeBookRepository(listOf(pdfBook)), FakeFixedFactory(renderer))
        vm.onBookOpened(pdfBook.id)

        // onCleared — protected метод ViewModel; в unit-тесте вызываем рефлексией.
        ReaderViewModel::class.java.getDeclaredMethod("onCleared")
            .apply { isAccessible = true }
            .invoke(vm)

        assertTrue(renderer.closed)
    }

    @Test
    fun `renderFixedPage returns null when renderer missing`() = runTest {
        // Рефлоу-книга открыта: фикс-рендерера нет — renderFixedPage не падает.
        openBookWithGeometry()
        assertNull(viewModel.renderFixedPage(widthPx = 100, heightPx = 100))
    }
}
