package dev.reader.feature.reader

import android.graphics.Bitmap
import android.graphics.Typeface
import dev.reader.ai.api.LlmProvider
import dev.reader.ai.api.LlmProviderFactory
import dev.reader.ai.api.LlmRequest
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
import dev.reader.core.domain.model.Note
import dev.reader.core.domain.model.ReaderSettings
import dev.reader.core.domain.repo.BookRepository
import dev.reader.core.domain.repo.NoteRepository
import dev.reader.core.domain.repo.SettingsRepository
import dev.reader.feature.reader.pagination.BlockPoint
import dev.reader.feature.reader.pagination.GridTextMeasurer
import dev.reader.feature.reader.pagination.PaginationEngine
import dev.reader.feature.reader.pagination.SelectionHandle
import dev.reader.feature.reader.pagination.TapResolver
import dev.reader.feature.reader.pagination.TextSelection
import dev.reader.ai.tts.SpeechSynthesizer
import dev.reader.ai.tts.SpeechSynthesizerFactory
import dev.reader.ai.tts.TtsEngineInfo
import dev.reader.ai.tts.UtteranceListener
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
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
        override suspend fun setFavorite(id: String, favorite: Boolean) = Unit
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

    private class FakeSettingsRepository(initial: ReaderSettings = ReaderSettings()) : SettingsRepository {
        private val state = MutableStateFlow(initial)
        override val settings: Flow<ReaderSettings> = state
        override suspend fun update(transform: (ReaderSettings) -> ReaderSettings) {
            state.value = transform(state.value)
        }
    }

    /** Фейк-репозиторий заметок: список в StateFlow, add/delete мутируют его. */
    private class FakeNoteRepository : NoteRepository {
        val notes = mutableListOf<Note>()
        private val state = MutableStateFlow<List<Note>>(emptyList())
        val observedBooks = mutableListOf<String>()
        override fun observeForBook(bookId: String): Flow<List<Note>> {
            observedBooks += bookId
            return state
        }
        override suspend fun add(note: Note) {
            notes += note
            state.value = notes.toList()
        }
        override suspend fun delete(id: String) {
            notes.removeAll { it.id == id }
            state.value = notes.toList()
        }
    }

    /** Фейк LLM-провайдера: стримит заданные токены; считает load/unload. */
    private class FakeLlmProvider(
        private val tokens: List<String> = listOf("Hello", " world"),
        private val failWith: Exception? = null,
    ) : LlmProvider {
        override val id: String = "fake"
        override var isLoaded: Boolean = false
            private set
        var loadCount = 0
        var unloadCount = 0
        var lastPrompt: String? = null

        override suspend fun load() {
            loadCount++
            isLoaded = true
        }

        override suspend fun unload() {
            unloadCount++
            isLoaded = false
        }

        override fun complete(request: LlmRequest): Flow<String> = flow {
            failWith?.let { throw it }
            lastPrompt = request.prompt
            tokens.forEach { emit(it) }
        }
    }

    private class FakeLlmProviderFactory(private val provider: LlmProvider?) : LlmProviderFactory {
        var createCalls = 0
        override fun createIfEnabled(settings: ReaderSettings): LlmProvider? {
            createCalls++
            return if (settings.aiEnabled) provider else null
        }
    }

    /** Фейк-синтезатор речи: запоминает озвученное, колбэки дёргает вручную. */
    private class FakeTtsSynthesizer : SpeechSynthesizer {
        private var currentListener: UtteranceListener? = null
        val spoken = mutableListOf<Pair<String, String>>()
        var stopCount = 0
        var shutdownCount = 0

        override fun setListener(listener: UtteranceListener?) {
            currentListener = listener
        }

        override fun speak(utteranceId: String, text: String) {
            spoken += utteranceId to text
        }

        override fun stop() {
            stopCount++
        }

        override fun shutdown() {
            shutdownCount++
        }

        fun complete(utteranceId: String) = currentListener?.onUtteranceCompleted(utteranceId)
    }

    private class FakeTtsFactory(private val synthesizer: SpeechSynthesizer?) : SpeechSynthesizerFactory {
        override fun availableEngines(): List<TtsEngineInfo> =
            if (synthesizer != null) listOf(TtsEngineInfo("fake", "Фейк-движок")) else emptyList()

        override fun create(engineId: String): SpeechSynthesizer? =
            if (engineId == "fake") synthesizer else null
    }

    /** Провайдер typeface: запоминает запрошенные id шрифтов. */
    private class RecordingTypefaceProvider : BookTypefaceProvider {
        val requested = mutableListOf<String>()
        override fun typeface(fontFamilyId: String): Typeface {
            requested += fontFamilyId
            // Пустой Typeface через reflection (конструктор package-private;
            // returnDefaultValues в testOptions делает его тело no-op).
            // Фабрики движков аргумент игнорируют — метрики у GridTextMeasurer.
            return Typeface::class.java.getDeclaredConstructor()
                .apply { isAccessible = true }
                .newInstance()
        }
    }

    private lateinit var repository: FakeBookRepository
    private lateinit var noteRepository: FakeNoteRepository
    private lateinit var viewModel: ReaderViewModel

    // Детерминированная сетка: 25 символов в строке (текст теста — в одну строку).
    private val measurer = GridTextMeasurer(charsPerLine = 25, charWidthPx = 9f)

    @Before
    fun setup() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        repository = FakeBookRepository(listOf(book))
        noteRepository = FakeNoteRepository()
        viewModel = newViewModel(repository)
    }

    @After
    fun teardown() {
        Dispatchers.resetMain()
    }

    private fun newViewModel(
        repo: BookRepository,
        factory: FixedLayoutRendererFactory = FakeFixedFactory(),
        doc: BookDocument = document,
        settingsRepo: SettingsRepository = FakeSettingsRepository(),
        typefaceProvider: BookTypefaceProvider = RecordingTypefaceProvider(),
        onEngineCreated: () -> Unit = {},
        llmFactory: LlmProviderFactory = FakeLlmProviderFactory(null),
        ttsFactory: SpeechSynthesizerFactory = FakeTtsFactory(null),
    ): ReaderViewModel = ReaderViewModel(
        bookRepository = repo,
        noteRepository = noteRepository,
        documentLoader = FakeLoader(doc),
        fixedLayoutRendererFactory = factory,
        llmProviderFactory = llmFactory,
        speechSynthesizerFactory = ttsFactory,
        paginationEngineFactory = { _ ->
            onEngineCreated()
            PaginationEngine(measurer)
        },
        tapResolverFactory = { _ -> TapResolver(measurer) },
        typefaceProvider = typefaceProvider,
        settingsRepository = settingsRepo,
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
        viewModel.onContentTap(TapZone.CENTER, placedIndex = 0, xPx = 78f, yPx = 30f)

        val popup = viewModel.uiState.value.footnotePopup
        assertNotNull("ожидалась всплывающая сноска", popup)
        assertEquals("fn1", popup!!.footnote.id)
        assertEquals("[1]", popup.anchorText)
        // Попап открыт — зона не отработала: хром не переключён.
        assertTrue(viewModel.uiState.value.isChromeVisible)
    }

    @Test
    fun `tap on plain text does not open popup`() = runTest {
        openBookWithGeometry()

        viewModel.onContentTap(TapZone.CENTER, placedIndex = 0, xPx = 30f, yPx = 30f) // смещение ~3 => span «Текст », без сноски

        assertNull(viewModel.uiState.value.footnotePopup)
    }

    @Test
    fun `tap outside blocks does not open popup`() = runTest {
        openBookWithGeometry()

        // Индекс блока за границами страницы — тап игнорируется (отрабатывает зона).
        viewModel.onContentTap(TapZone.CENTER, placedIndex = 42, xPx = 78f, yPx = 30f)

        assertNull(viewModel.uiState.value.footnotePopup)
    }

    @Test
    fun `dismiss footnote closes popup`() = runTest {
        openBookWithGeometry()

        viewModel.onContentTap(TapZone.CENTER, placedIndex = 0, xPx = 78f, yPx = 30f)
        assertNotNull(viewModel.uiState.value.footnotePopup)

        viewModel.dismissFootnote()
        assertNull(viewModel.uiState.value.footnotePopup)
    }

    @Test
    fun `footnote tap takes priority over zones`() = runTest {
        // Тап по span'у сноски в ПРАВОЙ зоне: открывается попап, страница не перелистывается.
        val doc = BookDocument(
            title = "Сноска на многостраничной главе",
            chapters = listOf(
                Chapter(
                    id = "ch-0",
                    title = "Глава 1",
                    blocks = listOf(
                        Block.Text(listOf(Span("Текст "), Span("[1]", footnoteId = "fn1"), Span(" продолжение"))),
                        Block.Text(listOf(Span("в".repeat(1000)))), // 40 строк => 3 страницы.
                    ),
                ),
            ),
            footnotes = mapOf(
                "fn1" to Footnote("fn1", listOf(Block.Text(listOf(Span("Текст сноски."))))),
            ),
        )
        val vm = newViewModel(repository, doc = doc)
        vm.onBookOpened(book.id)
        vm.onPageGeometryChanged(widthPx = 1000, heightPx = 500, density = 1f)
        assertEquals(3, vm.uiState.value.pageCount)

        vm.onContentTap(TapZone.RIGHT, placedIndex = 0, xPx = 78f, yPx = 30f)

        assertNotNull("сноска приоритетнее зоны", vm.uiState.value.footnotePopup)
        assertEquals("страница не должна перелистнуться", 0, vm.uiState.value.currentPageIndex)
    }

    @Test
    fun `center tap toggles chrome`() = runTest {
        openBookWithGeometry()

        assertTrue(viewModel.uiState.value.isChromeVisible)
        viewModel.onContentTap(TapZone.CENTER)
        assertFalse(viewModel.uiState.value.isChromeVisible)
        viewModel.onContentTap(TapZone.CENTER)
        assertTrue(viewModel.uiState.value.isChromeVisible)
    }

    @Test
    fun `left and right zone taps paginate`() = runTest {
        // longDocument: 600 символов => 24 строки сетки => 2 страницы (17 строк на страницу).
        val vm = newViewModel(repository, doc = longDocument)
        vm.onBookOpened(book.id)
        vm.onPageGeometryChanged(widthPx = 1000, heightPx = 500, density = 1f)

        vm.onContentTap(TapZone.RIGHT)
        assertEquals(1, vm.uiState.value.currentPageIndex)
        vm.onContentTap(TapZone.LEFT)
        assertEquals(0, vm.uiState.value.currentPageIndex)
    }

    // ---------- переходы между главами на границах страниц ----------

    /** Две главы: глава 1 — 40 строк (3 страницы), глава 2 — 2 строки (1 страница). */
    private val twoChapterDocument = BookDocument(
        title = "Две главы",
        chapters = listOf(
            Chapter(id = "ch-0", title = "Глава 1", blocks = listOf(Block.Text(listOf(Span("а".repeat(1000)))))),
            Chapter(id = "ch-1", title = "Глава 2", blocks = listOf(Block.Text(listOf(Span("б".repeat(50)))))),
        ),
    )

    @Test
    fun `last page next opens first page of next chapter`() = runTest {
        val vm = newViewModel(repository, doc = twoChapterDocument)
        vm.onBookOpened(book.id)
        vm.onPageGeometryChanged(widthPx = 1000, heightPx = 500, density = 1f)
        assertEquals(3, vm.uiState.value.pageCount)

        vm.nextPage()
        vm.nextPage() // последняя страница главы 1.
        assertEquals(2, vm.uiState.value.currentPageIndex)

        vm.nextPage() // граница: начало главы 2.

        val state = vm.uiState.value
        assertEquals(1, state.currentChapterIndex)
        assertEquals(0, state.currentPageIndex)
        assertEquals(1, state.pageCount)
    }

    @Test
    fun `first page prev opens last page of previous chapter`() = runTest {
        val vm = newViewModel(repository, doc = twoChapterDocument)
        vm.onBookOpened(book.id)
        vm.onPageGeometryChanged(widthPx = 1000, heightPx = 500, density = 1f)

        vm.nextPage()
        vm.nextPage() // последняя страница главы 1.
        vm.nextPage() // глава 2, страница 0.
        assertEquals(1, vm.uiState.value.currentChapterIndex)

        vm.prevPage() // граница: последняя страница главы 1.

        val state = vm.uiState.value
        assertEquals(0, state.currentChapterIndex)
        assertEquals(2, state.currentPageIndex)
    }

    @Test
    fun `book boundaries do nothing`() = runTest {
        val vm = newViewModel(repository, doc = twoChapterDocument)
        vm.onBookOpened(book.id)
        vm.onPageGeometryChanged(widthPx = 1000, heightPx = 500, density = 1f)

        // Начало первой главы: назад листать некуда — переходов между книгами нет.
        vm.prevPage()
        assertEquals(0, vm.uiState.value.currentChapterIndex)
        assertEquals(0, vm.uiState.value.currentPageIndex)

        // Конец книги: глава 2 (1 страница), за последней страницей — ничего.
        vm.nextPage()
        vm.nextPage()
        vm.nextPage() // граница: глава 2, страница 0.
        vm.nextPage()
        assertEquals(1, vm.uiState.value.currentChapterIndex)
        assertEquals(0, vm.uiState.value.currentPageIndex)
    }

    @Test
    fun `chapter switch stops tts`() = runTest {
        val synthesizer = FakeTtsSynthesizer()
        val vm = newViewModel(
            repository,
            doc = twoChapterDocument,
            settingsRepo = FakeSettingsRepository(ReaderSettings(aiEnabled = true)),
            ttsFactory = FakeTtsFactory(synthesizer),
        )
        vm.onBookOpened(book.id)
        vm.onPageGeometryChanged(widthPx = 1000, heightPx = 500, density = 1f)

        vm.startTts(null)
        assertTrue(vm.uiState.value.ttsActive)

        vm.nextPage()
        vm.nextPage()
        vm.nextPage() // граница => переход в главу 2.

        assertFalse("озвучка привязана к главе", vm.uiState.value.ttsActive)
        assertEquals(1, synthesizer.shutdownCount)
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

    // ---------- типографика из настроек (этап 7) ----------

    /** Длинный текст: 600 символов — на сетке 25 символов это 24 строки. */
    private val longDocument = BookDocument(
        title = "Длинная книга",
        chapters = listOf(
            Chapter(id = "ch-0", title = null, blocks = listOf(Block.Text(listOf(Span("а".repeat(600)))))),
        ),
    )

    @Test
    fun `font scale from settings changes pagination`() = runTest {
        val settingsRepo = FakeSettingsRepository(ReaderSettings(fontScale = 1.0f))
        val vm = newViewModel(FakeBookRepository(listOf(book)), doc = longDocument, settingsRepo = settingsRepo)

        vm.onBookOpened(book.id)
        vm.onPageGeometryChanged(widthPx = 1000, heightPx = 500, density = 1f)
        // Масштаб 1: высота строки 26px => (500-48)/26 = 17 строк на страницу
        // => 24 строки текста = 2 страницы.
        assertEquals(2, vm.uiState.value.pageCount)

        // Масштаб 2: строка вдвое выше (52px) => 8 строк на страницу => 3 страницы (репагинация).
        settingsRepo.update { it.copy(fontScale = 2.0f) }
        assertEquals(3, vm.uiState.value.pageCount)
        assertNotNull(vm.uiState.value.page)
    }

    @Test
    fun `non-positive font scale is ignored`() = runTest {
        val settingsRepo = FakeSettingsRepository(ReaderSettings(fontScale = 1.0f))
        val vm = newViewModel(FakeBookRepository(listOf(book)), doc = longDocument, settingsRepo = settingsRepo)

        vm.onBookOpened(book.id)
        vm.onPageGeometryChanged(widthPx = 1000, heightPx = 500, density = 1f)
        assertEquals(2, vm.uiState.value.pageCount)

        settingsRepo.update { it.copy(fontScale = 0f) }
        assertEquals("неположительный масштаб игнорируется", 2, vm.uiState.value.pageCount)
    }

    @Test
    fun `font family change recreates engines and repaginates`() = runTest {
        val settingsRepo = FakeSettingsRepository(ReaderSettings(fontFamilyId = "pt_serif"))
        val typefaceProvider = RecordingTypefaceProvider()
        var engineCreations = 0
        val vm = newViewModel(
            FakeBookRepository(listOf(book)),
            doc = longDocument,
            settingsRepo = settingsRepo,
            typefaceProvider = typefaceProvider,
            onEngineCreated = { engineCreations += 1 },
        )
        // Конструкция VM движок не создаёт (лениво); первая эмиссия настроек («pt_serif»).
        assertEquals(listOf("pt_serif"), typefaceProvider.requested)
        assertEquals(1, engineCreations)

        vm.onBookOpened(book.id)
        vm.onPageGeometryChanged(widthPx = 1000, heightPx = 500, density = 1f)
        assertNotNull(vm.uiState.value.page)

        settingsRepo.update { it.copy(fontFamilyId = "rubik") }

        assertEquals(listOf("pt_serif", "rubik"), typefaceProvider.requested)
        assertEquals("движок должен быть пересоздан при смене шрифта", 2, engineCreations)
        assertNotNull("страницы должны быть перерисованы", vm.uiState.value.page)
    }

    // ---------- выделение текста (этап 8) ----------

    @Test
    fun `long press selects word under finger`() = runTest {
        openBookWithGeometry()
        // Сетка VM: 9px на символ. x=27 => оффсет 3 — внутри «Текст» [0, 5).
        viewModel.onTextLongPress(placedIndex = 0, xPx = 27f, yPx = 5f)

        assertEquals(ActiveSelection(0, TextSelection(0, 5)), viewModel.uiState.value.selection)
        assertEquals("Текст", viewModel.selectedText())
    }

    @Test
    fun `long press on punctuation selects nearest word`() = runTest {
        openBookWithGeometry()
        // x=78 => оффсет 8 — «]»: ближайшее слово справа — «продолжение» [10, 21).
        viewModel.onTextLongPress(placedIndex = 0, xPx = 78f, yPx = 5f)

        assertEquals(TextSelection(10, 21), viewModel.uiState.value.selection?.range)
        assertEquals("продолжение", viewModel.selectedText())
    }

    @Test
    fun `dragging end handle extends selection`() = runTest {
        openBookWithGeometry()
        viewModel.onTextLongPress(placedIndex = 0, xPx = 27f, yPx = 5f) // «Текст» [0, 5)

        // Маркер END в x=78 => оффсет 8: диапазон [0, 8).
        viewModel.onSelectionHandleDragged(SelectionHandle.END, xPx = 78f, yPx = 5f)

        assertEquals(TextSelection(0, 8), viewModel.uiState.value.selection?.range)
        assertEquals("Текст [1", viewModel.selectedText())
    }

    @Test
    fun `dragging start handle past end swaps bounds`() = runTest {
        openBookWithGeometry()
        viewModel.onTextLongPress(placedIndex = 0, xPx = 27f, yPx = 5f) // [0, 5)

        // Маркер START в x=112 => оффсет 12 > charEnd: границы меняются местами.
        viewModel.onSelectionHandleDragged(SelectionHandle.START, xPx = 112f, yPx = 5f)

        assertEquals(TextSelection(5, 12), viewModel.uiState.value.selection?.range)
    }

    @Test
    fun `tap clears selection`() = runTest {
        openBookWithGeometry()
        viewModel.onTextLongPress(placedIndex = 0, xPx = 27f, yPx = 5f)
        assertNotNull(viewModel.uiState.value.selection)

        // Тап по обычному тексту (без сноски): выделение снимается.
        viewModel.onContentTap(TapZone.CENTER, placedIndex = 0, xPx = 30f, yPx = 5f)
        assertNull(viewModel.uiState.value.selection)
    }

    @Test
    fun `page change clears selection`() = runTest {
        val vm = newViewModel(FakeBookRepository(listOf(book)), doc = longDocument)
        vm.onBookOpened(book.id)
        vm.onPageGeometryChanged(widthPx = 1000, heightPx = 500, density = 1f)
        assertEquals(2, vm.uiState.value.pageCount)

        vm.onTextLongPress(placedIndex = 0, xPx = 27f, yPx = 5f)
        assertNotNull(vm.uiState.value.selection)

        vm.nextPage()
        assertNull("выделение должно сниматься при смене страницы", vm.uiState.value.selection)
    }

    @Test
    fun `selection edge points map to grid positions`() = runTest {
        openBookWithGeometry()
        viewModel.onTextLongPress(placedIndex = 0, xPx = 27f, yPx = 5f) // «Текст» [0, 5)

        val edges = viewModel.selectionEdgePoints()
        assertNotNull(edges)
        // Сетка VM: 9px на символ; начало слова — колонка 0, конец (символ 4) — колонка 4.
        assertEquals(BlockPoint(0, edges!!.first.y), edges.first)
        assertEquals(BlockPoint(36, edges.first.y), edges.second)
    }

    @Test
    fun `ai flag comes from settings`() = runTest {
        val vm = newViewModel(
            FakeBookRepository(listOf(book)),
            settingsRepo = FakeSettingsRepository(ReaderSettings(aiEnabled = true)),
        )
        assertTrue(vm.uiState.value.aiEnabled)
    }

    // ---------- заметки (этап 8) ----------

    @Test
    fun `opening book subscribes to notes`() = runTest {
        openBookWithGeometry()
        assertEquals(listOf(book.id), noteRepository.observedBooks)
    }

    @Test
    fun `notes flow into ui state`() = runTest {
        openBookWithGeometry()
        noteRepository.add(Note("n1", book.id, 0, "цитата", "текст заметки", 1000L))

        val notes = viewModel.uiState.value.notes
        assertEquals(1, notes.size)
        assertEquals("текст заметки", notes.single().text)
    }

    @Test
    fun `addNote uses current chapter and trims text`() = runTest {
        openBookWithGeometry()
        viewModel.addNote("выделенный текст", "  текст заметки  ")

        val note = noteRepository.notes.single()
        assertEquals(book.id, note.bookId)
        assertEquals(0, note.chapterIndex)
        assertEquals("выделенный текст", note.quotedText)
        assertEquals("текст заметки", note.text)
        assertTrue("id должен генерироваться", note.id.isNotBlank())
    }

    @Test
    fun `deleteNote removes note from state`() = runTest {
        openBookWithGeometry()
        viewModel.addNote("цитата", "текст")
        val id = noteRepository.notes.single().id

        viewModel.deleteNote(id)

        assertTrue(viewModel.uiState.value.notes.isEmpty())
    }

    // ---------- перевод выделенного текста (этап 8) ----------

    @Test
    fun `translation streams result into state`() = runTest {
        val provider = FakeLlmProvider(tokens = listOf("Hello", " world"))
        val vm = newViewModel(
            FakeBookRepository(listOf(book)),
            settingsRepo = FakeSettingsRepository(ReaderSettings(aiEnabled = true)),
            llmFactory = FakeLlmProviderFactory(provider),
        )
        vm.onBookOpened(book.id)
        vm.onPageGeometryChanged(widthPx = 1000, heightPx = 500, density = 1f)

        vm.onTextLongPress(placedIndex = 0, xPx = 27f, yPx = 5f) // «Текст»
        vm.translateSelection()

        val translation = vm.uiState.value.translation
        assertNotNull("ожидался диалог перевода", translation)
        assertEquals("Текст", translation!!.sourceText)
        assertEquals("Hello world", translation.translatedText)
        assertFalse(translation.isGenerating)
        assertNull(translation.error)
        assertNull("оверлей выделения закрывается", vm.uiState.value.selection)
        assertTrue("промпт должен содержать исходный текст", provider.lastPrompt!!.contains("Текст"))
    }

    @Test
    fun `translation with ai disabled shows error`() = runTest {
        openBookWithGeometry() // дефолт: aiEnabled=false
        viewModel.onTextLongPress(placedIndex = 0, xPx = 27f, yPx = 5f)

        viewModel.translateSelection()

        val translation = viewModel.uiState.value.translation
        assertNotNull(translation)
        assertEquals("Текст", translation!!.sourceText)
        assertNotNull("ожидалась ошибка выключенного ИИ", translation.error)
    }

    @Test
    fun `provider unloaded when ai disabled`() = runTest {
        val provider = FakeLlmProvider()
        val settingsRepo = FakeSettingsRepository(ReaderSettings(aiEnabled = true))
        val vm = newViewModel(
            FakeBookRepository(listOf(book)),
            settingsRepo = settingsRepo,
            llmFactory = FakeLlmProviderFactory(provider),
        )
        vm.onBookOpened(book.id)
        vm.onPageGeometryChanged(widthPx = 1000, heightPx = 500, density = 1f)
        vm.onTextLongPress(placedIndex = 0, xPx = 27f, yPx = 5f)
        vm.translateSelection()
        assertEquals(1, provider.loadCount)

        settingsRepo.update { it.copy(aiEnabled = false) }

        assertEquals("провайдер должен выгружаться при выключении ИИ", 1, provider.unloadCount)
    }

    @Test
    fun `translation failure surfaces error in state`() = runTest {
        val provider = FakeLlmProvider(failWith = RuntimeException("эндпоинт недоступен"))
        val vm = newViewModel(
            FakeBookRepository(listOf(book)),
            settingsRepo = FakeSettingsRepository(ReaderSettings(aiEnabled = true)),
            llmFactory = FakeLlmProviderFactory(provider),
        )
        vm.onBookOpened(book.id)
        vm.onPageGeometryChanged(widthPx = 1000, heightPx = 500, density = 1f)
        vm.onTextLongPress(placedIndex = 0, xPx = 27f, yPx = 5f)

        vm.translateSelection()

        val translation = vm.uiState.value.translation
        assertNotNull(translation)
        assertFalse(translation!!.isGenerating)
        assertEquals("эндпоинт недоступен", translation.error)
    }

    @Test
    fun `translation prompt contains source and target language`() {
        val prompt = translationPrompt("Hello world", "ru")
        assertTrue(prompt.contains("Hello world"))
        assertTrue(prompt.contains("ru"))
    }

    // ---------- озвучка главы (TTS, этап 8) ----------

    /**
     * Документ с длинным текстом из коротких предложений: «С0. С1. С2. ...» —
     * по 4 символа на предложение; страница VM-сетки (25 символов в строке, 17 строк)
     * вмещает 425 символов => перелистывание примерно на 107-м предложении.
     */
    private val ttsDocument = BookDocument(
        title = "TTS-книга",
        chapters = listOf(
            Chapter(
                id = "ch-0",
                title = "Глава 1",
                blocks = listOf(
                    Block.Text(listOf(Span((0 until 200).joinToString(" ") { "С$it." }))),
                ),
            ),
            Chapter(id = "ch-1", title = "Глава 2", blocks = listOf(Block.Text(listOf(Span("Финал.")))),),
        ),
    )

    private fun ttsViewModel(
        synthesizer: FakeTtsSynthesizer,
        doc: BookDocument = ttsDocument,
    ): Pair<ReaderViewModel, FakeTtsSynthesizer> {
        val vm = newViewModel(
            FakeBookRepository(listOf(book)),
            doc = doc,
            ttsFactory = FakeTtsFactory(synthesizer),
        )
        vm.onBookOpened(book.id)
        vm.onPageGeometryChanged(widthPx = 1000, heightPx = 500, density = 1f)
        return vm to synthesizer
    }

    @Test
    fun `tts engines come from factory`() = runTest {
        val (vm, _) = ttsViewModel(FakeTtsSynthesizer())
        assertEquals(listOf(TtsEngineInfo("fake", "Фейк-движок")), vm.uiState.value.ttsEngines)
    }

    @Test
    fun `startTts speaks first sentence and highlights it`() = runTest {
        val (vm, synth) = ttsViewModel(FakeTtsSynthesizer())

        vm.startTts("fake")

        assertTrue(vm.uiState.value.ttsActive)
        assertEquals("fake", vm.uiState.value.ttsEngineId)
        assertEquals(listOf("tts-0" to "С0."), synth.spoken)
        // Подсветка: первое предложение блока 0 на странице 0.
        val highlight = vm.uiState.value.ttsHighlight
        assertNotNull(highlight)
        assertEquals(0, highlight!!.placedIndex)
        assertEquals(TextSelection(0, 3), highlight.range) // «С0.» — 3 символа
    }

    @Test
    fun `startTts with unknown engine sets error`() = runTest {
        val (vm, synth) = ttsViewModel(FakeTtsSynthesizer())

        vm.startTts("nope")

        assertFalse(vm.uiState.value.ttsActive)
        assertTrue(synth.spoken.isEmpty())
        assertNotNull(vm.uiState.value.ttsError)
    }

    @Test
    fun `tts advances pages and highlight with utterances`() = runTest {
        val (vm, synth) = ttsViewModel(FakeTtsSynthesizer())
        vm.startTts("fake")
        assertEquals(0, vm.uiState.value.currentPageIndex)

        // Последовательно завершать utterance: страница сменится, когда дойдём
        // до предложения на второй странице (сетка: 425 символов на страницу).
        var index = 0
        while (vm.uiState.value.currentPageIndex == 0 && index < 300) {
            synth.complete("tts-$index")
            index++
        }

        assertTrue("ожидалось перелистывание страницы", vm.uiState.value.currentPageIndex > 0)
        assertTrue(vm.uiState.value.ttsActive)
        assertNotNull("подсветка текущего предложения", vm.uiState.value.ttsHighlight)
    }

    @Test
    fun `stopTts releases synthesizer`() = runTest {
        val (vm, synth) = ttsViewModel(FakeTtsSynthesizer())
        vm.startTts("fake")

        vm.stopTts()

        assertFalse(vm.uiState.value.ttsActive)
        assertNull(vm.uiState.value.ttsHighlight)
        assertEquals(1, synth.stopCount)
        assertEquals(1, synth.shutdownCount)
    }

    @Test
    fun `chapter change stops tts`() = runTest {
        val (vm, synth) = ttsViewModel(FakeTtsSynthesizer())
        vm.startTts("fake")

        vm.onChapterSelected(1)

        assertFalse(vm.uiState.value.ttsActive)
        assertTrue(synth.stopCount >= 1)
        assertTrue(synth.shutdownCount >= 1)
    }

    @Test
    fun `finishing chapter stops tts`() = runTest {
        // Глава из одного предложения: завершение utterance => остановка сессии.
        val oneSentenceDoc = BookDocument(
            title = "Короткая",
            chapters = listOf(Chapter(id = "ch-0", title = null, blocks = listOf(Block.Text(listOf(Span("Финал.")))))),
        )
        val (vm, synth) = ttsViewModel(FakeTtsSynthesizer(), doc = oneSentenceDoc)
        vm.startTts("fake")

        synth.complete("tts-0")

        assertFalse(vm.uiState.value.ttsActive)
        assertEquals(1, synth.stopCount)
    }

    @Test
    fun `ai disabled stops active tts`() = runTest {
        val settingsRepo = FakeSettingsRepository(ReaderSettings(aiEnabled = true))
        val synth = FakeTtsSynthesizer()
        val vm = newViewModel(
            FakeBookRepository(listOf(book)),
            doc = ttsDocument,
            settingsRepo = settingsRepo,
            ttsFactory = FakeTtsFactory(synth),
        )
        vm.onBookOpened(book.id)
        vm.onPageGeometryChanged(widthPx = 1000, heightPx = 500, density = 1f)
        vm.startTts("fake")
        assertTrue(vm.uiState.value.ttsActive)

        settingsRepo.update { it.copy(aiEnabled = false) }

        assertFalse("озвучка должна останавливаться при выключении ИИ", vm.uiState.value.ttsActive)
    }
}
