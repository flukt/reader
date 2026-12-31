package dev.reader.feature.reader

import android.graphics.Typeface
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import dev.reader.ai.api.LlmProvider
import dev.reader.ai.api.LlmProviderFactory
import dev.reader.ai.api.LlmRequest
import dev.reader.ai.tts.SpeechSynthesizer
import dev.reader.ai.tts.SpeechSynthesizerFactory
import dev.reader.ai.tts.TtsEngineInfo
import dev.reader.ai.tts.UtteranceListener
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
import dev.reader.feature.reader.pagination.GridTextMeasurer
import dev.reader.feature.reader.pagination.PaginationEngine
import dev.reader.feature.reader.pagination.TapResolver
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * UI-тесты экрана читалки под Robolectric (JVM, внутри Docker-гейта): реальный VM
 * на фейках, детерминированная пагинация через [GridTextMeasurer] (сетка 25 символов
 * × 9px). Координаты тапов локальны текстовому блоку: x=78 → смещение 8 (внутри
 * span'а-сноски «[1]» [6, 9)); x=18 → смещение 2 (слово «Текст»).
 *
 * Фейки продублированы из [ReaderViewModelTest] (там они приватные).
 */
@RunWith(RobolectricTestRunner::class)
class ReaderScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    // ---------- фейки ----------

    private class FakeBookRepository(private val books: List<Book>) : BookRepository {
        override fun observeAll(): Flow<List<Book>> = flowOf(books)
        override suspend fun getById(id: String): Book? = books.firstOrNull { it.id == id }
        override suspend fun upsert(book: Book) = Unit
        override suspend fun delete(id: String) = Unit
        override suspend fun updateProgress(id: String, percent: Int) = Unit
        override suspend fun markOpened(id: String, atEpochMs: Long) = Unit
        override suspend fun setFavorite(id: String, favorite: Boolean) = Unit
    }

    private class FakeLoader(private val document: BookDocument?) : BookDocumentLoader {
        override suspend fun load(book: Book): BookDocument =
            document ?: error("Документ не задан")
    }

    /** Фикс-форматы в UI-тестах не открываются: EPUB-книга не должна до них доходить. */
    private class FakeFixedFactory : FixedLayoutRendererFactory {
        override fun supportsExtension(extension: String) =
            extension.lowercase() in setOf("pdf", "djvu", "djv")

        override fun open(source: BookSource, extension: String): FixedLayoutRenderer =
            throw UnsupportedOperationException("Фикс-формат не ожидается в UI-тестах")
    }

    private class FakeSettingsRepository(initial: ReaderSettings = ReaderSettings()) : SettingsRepository {
        private val state = MutableStateFlow(initial)
        override val settings: Flow<ReaderSettings> = state
        override suspend fun update(transform: (ReaderSettings) -> ReaderSettings) {
            state.value = transform(state.value)
        }
    }

    private class FakeNoteRepository : NoteRepository {
        private val notes = mutableListOf<Note>()
        private val state = MutableStateFlow<List<Note>>(emptyList())
        override fun observeForBook(bookId: String): Flow<List<Note>> = state
        override suspend fun add(note: Note) {
            notes += note
            state.value = notes.toList()
        }

        override suspend fun delete(id: String) {
            notes.removeAll { it.id == id }
            state.value = notes.toList()
        }
    }

    private class FakeLlmProvider(
        private val tokens: List<String>,
    ) : LlmProvider {
        override val id: String = "fake"
        override var isLoaded: Boolean = false
            private set

        override suspend fun load() {
            isLoaded = true
        }

        override suspend fun unload() {
            isLoaded = false
        }

        override fun complete(request: LlmRequest): Flow<String> = flow {
            tokens.forEach { emit(it) }
        }
    }

    private class FakeLlmProviderFactory(private val provider: LlmProvider?) : LlmProviderFactory {
        override fun createIfEnabled(settings: ReaderSettings): LlmProvider? =
            if (settings.aiEnabled) provider else null
    }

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
    }

    private class FakeTtsFactory(private val synthesizer: SpeechSynthesizer?) : SpeechSynthesizerFactory {
        override fun availableEngines(): List<TtsEngineInfo> =
            if (synthesizer != null) listOf(TtsEngineInfo("fake", "Фейк-движок")) else emptyList()

        override fun create(engineId: String): SpeechSynthesizer? =
            if (engineId == "fake") synthesizer else null
    }

    /** Метрики шрифта не важны: пагинацию задаёт GridTextMeasurer, рендер — дефолтный. */
    private object SimpleTypefaceProvider : BookTypefaceProvider {
        override fun typeface(fontFamilyId: String): Typeface = Typeface.DEFAULT
    }

    // ---------- данные ----------

    private val book = Book(
        id = "book-1",
        title = "Тестовая книга",
        authors = listOf("Автор"),
        format = BookFormat.EPUB,
        location = "/tmp/book.epub",
        addedAtEpochMs = 0L,
    )

    // «Текст [1] продолжение» — 21 символ, одна строка сетки (25 симв./строку).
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

    private lateinit var noteRepository: FakeNoteRepository
    private lateinit var ttsSynthesizer: FakeTtsSynthesizer
    private lateinit var viewModel: ReaderViewModel

    // Плотность захватывается в композиции: координаты тапов считаются от полей контента (dp → px).
    private var testDensity = 1f

    /** Левое поле контента в px (ReaderTypography.MARGIN_DP × плотность). */
    private fun marginPx(): Float = ReaderTypography.MARGIN_DP * testDensity

    /** Ширина контейнера контента в px — для расчёта зон тапа. */
    private fun contentWidthPx(): Int =
        composeRule.onNodeWithTag(READER_CONTENT_TAG).fetchSemanticsNode().size.width

    // ---------- тесты ----------

    @Test
    fun `book opens and shows first page`() {
        setScreen()

        composeRule.onNodeWithText("← Назад").assertIsDisplayed()
        composeRule.onNodeWithText("Тестовая книга").assertIsDisplayed()
        composeRule.onNodeWithText("Текст [1] продолжение").assertIsDisplayed()
        composeRule.onNodeWithText("1 / 1").assertIsDisplayed()
    }

    @Test
    fun `long press selects word, tap clears selection`() {
        setScreen()

        // Тапы — уровня контейнера контента; блок 0 начинается с левого поля.
        val content = composeRule.onNodeWithTag(READER_CONTENT_TAG)
        // Долгий тап на x=18 → смещение 2 → слово «Текст» выделено.
        content.performTouchInput { longClick(Offset(marginPx() + 18f, 5f)) }

        // Оверлей: копирование + заметка; ИИ выключен — перевода нет.
        composeRule.onNodeWithText("Копировать").assertIsDisplayed()
        composeRule.onNodeWithText("Заметка").assertIsDisplayed()
        composeRule.onNodeWithText("Перевод").assertDoesNotExist()

        // Тап по тексту (здесь нет сноски) снимает выделение.
        content.performTouchInput { click(Offset(marginPx() + 18f, 5f)) }
        composeRule.onNodeWithText("Копировать").assertDoesNotExist()
    }

    @Test
    fun `tap on footnote span opens popup and closes it`() {
        setScreen()

        // x=78 → смещение 8: внутри «[1]» [6, 9) — span со ссылкой на сноску.
        // Сноска приоритетнее зон тапа: попап открывается вне зависимости от трети экрана.
        composeRule.onNodeWithTag(READER_CONTENT_TAG)
            .performTouchInput { click(Offset(marginPx() + 78f, 5f)) }

        composeRule.onNodeWithText("Сноска «[1]»").assertIsDisplayed()
        composeRule.onNodeWithText("Текст сноски.").assertIsDisplayed()

        composeRule.onNodeWithText("Закрыть").performClick()
        composeRule.onNodeWithText("Сноска «[1]»").assertDoesNotExist()
    }

    @Test
    fun `note dialog adds note, badge counts and sheet deletes it`() {
        setScreen()

        // Выделяем «Текст» → «Заметка» в оверлее.
        composeRule.onNodeWithTag(READER_CONTENT_TAG)
            .performTouchInput { longClick(Offset(marginPx() + 18f, 5f)) }
        composeRule.onNodeWithText("Заметка").performClick()

        // Диалог: цитата показана; пустой ввод — «Сохранить» неактивна.
        composeRule.onNodeWithText("«Текст»").assertIsDisplayed()
        composeRule.onNodeWithText("Сохранить").assertIsNotEnabled()

        composeRule.onNode(hasSetTextAction()).performTextInput("моя мысль")
        composeRule.onNodeWithText("Сохранить").performClick()

        // Диалог закрыт, на кнопке заметок — счётчик.
        composeRule.onNodeWithText("«Текст»").assertDoesNotExist()
        composeRule.onNodeWithText("1").assertIsDisplayed()

        // Шит заметок: текст и глава; удаление очищает список.
        composeRule.onNodeWithContentDescription("Заметки").performClick()
        composeRule.onNodeWithText("моя мысль").assertIsDisplayed()
        composeRule.onNodeWithText("Глава 1", substring = true).assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Удалить заметку").performClick()
        composeRule.onNodeWithText(
            "Заметок пока нет. Выделите текст долгим тапом и нажмите «Заметка».",
        ).assertIsDisplayed()
        composeRule.onNodeWithText("1").assertDoesNotExist()
    }

    @Test
    fun `toc sheet switches chapter`() {
        val twoChapters = BookDocument(
            title = "Две главы",
            chapters = listOf(
                Chapter("ch-0", "Глава 1", listOf(Block.Text(listOf(Span("Первая глава текст"))))),
                Chapter("ch-1", "Глава 2", listOf(Block.Text(listOf(Span("Вторая глава текст"))))),
            ),
        )
        setScreen(doc = twoChapters)

        composeRule.onNodeWithContentDescription("Оглавление").performClick()
        // Текущая глава (первая) отмечена галочкой.
        composeRule.onNodeWithContentDescription("Текущая глава").assertIsDisplayed()

        composeRule.onNodeWithText("Глава 2").performClick()

        // Шит закрыт: контролы показывают текущую главу, страница — текст главы 2.
        composeRule.onNodeWithText("Вторая глава текст").assertIsDisplayed()
        composeRule.onNodeWithText("Глава 2").assertIsDisplayed()
    }

    @Test
    fun `toc sheet scrolls to late chapters`() {
        // 40 глав: список заведомо выше шита — без прокрутки поздние главы
        // недостижимы (у EPUB с дробным spine глав может быть >100).
        val manyChapters = BookDocument(
            title = "Много глав",
            chapters = (1..40).map { i ->
                Chapter("ch-$i", "Глава $i", listOf(Block.Text(listOf(Span("Текст главы $i")))))
            },
        )
        setScreen(doc = manyChapters)

        composeRule.onNodeWithContentDescription("Оглавление").performClick()
        // Последняя глава существует в дереве, но вне видимой области шита.
        composeRule.onNodeWithText("Глава 40").assertExists()

        // Прокрутка списка до главы: она становится видимой и выбираемой.
        composeRule.onNodeWithText("Глава 40").performScrollTo()
        composeRule.onNodeWithText("Глава 40").assertIsDisplayed()
        composeRule.onNodeWithText("Глава 40").performClick()

        composeRule.onNodeWithText("Текст главы 40").assertIsDisplayed()
    }

    @Test
    fun `page navigation prev and next`() {
        // 100 строк сетки (10 симв./строку) — заведомо несколько страниц при любой геометрии.
        val longDoc = BookDocument(
            title = "Длинная книга",
            chapters = listOf(
                Chapter("ch-0", "Глава 1", listOf(Block.Text(listOf(Span("а".repeat(1000))))))),
        )
        setScreen(doc = longDoc, measurer = GridTextMeasurer(charsPerLine = 10))

        composeRule.onNodeWithText("‹").assertIsNotEnabled() // страница 0
        composeRule.onNodeWithText("›").performClick()
        composeRule.onNodeWithText("‹").assertIsEnabled() // страница ≥ 1
        composeRule.onNodeWithText("‹").performClick()
        composeRule.onNodeWithText("‹").assertIsNotEnabled()
    }

    @Test
    fun `center tap toggles fullscreen chrome`() {
        // Документ без сносок: тап по центру гарантированно переключает хром,
        // а не открывает попап (приоритет сноски не срабатывает).
        val plainDoc = BookDocument(
            title = "Тестовая книга",
            chapters = listOf(
                Chapter("ch-0", "Глава 1", listOf(Block.Text(listOf(Span("Простой текст без сносок"))))),
            ),
        )
        setScreen(doc = plainDoc)

        val width = contentWidthPx()
        composeRule.onNodeWithTag(READER_CONTENT_TAG)
            .performTouchInput { click(Offset(width / 2f, 5f)) }

        // Полноэкранный режим: шапка и футер скрыты.
        composeRule.onNodeWithText("← Назад").assertDoesNotExist()
        composeRule.onNodeWithText("1 / 1").assertDoesNotExist()

        // Второй тап по центру — хром вернулся.
        composeRule.onNodeWithTag(READER_CONTENT_TAG)
            .performTouchInput { click(Offset(width / 2f, 5f)) }
        composeRule.onNodeWithText("← Назад").assertIsDisplayed()
        composeRule.onNodeWithText("1 / 1").assertIsDisplayed()
    }

    @Test
    fun `left and right zone taps paginate`() {
        // 500 строк сетки — заведомо несколько страниц при любой геометрии.
        val longDoc = BookDocument(
            title = "Длинная книга",
            chapters = listOf(
                Chapter("ch-0", "Глава 1", listOf(Block.Text(listOf(Span("а".repeat(5000)))))),
            ),
        )
        setScreen(doc = longDoc, measurer = GridTextMeasurer(charsPerLine = 10))

        val width = contentWidthPx()
        // Правая зона — следующая страница.
        composeRule.onNodeWithTag(READER_CONTENT_TAG)
            .performTouchInput { click(Offset(width * 0.9f, 5f)) }
        assertEquals(1, viewModel.uiState.value.currentPageIndex)

        // Левая зона — предыдущая страница.
        composeRule.onNodeWithTag(READER_CONTENT_TAG)
            .performTouchInput { click(Offset(width * 0.1f, 5f)) }
        assertEquals(0, viewModel.uiState.value.currentPageIndex)
    }

    @Test
    fun `chapter boundary taps switch chapters`() {
        val twoChapters = BookDocument(
            title = "Две главы",
            chapters = listOf(
                Chapter("ch-0", "Глава 1", listOf(Block.Text(listOf(Span("а".repeat(5000)))))),
                Chapter("ch-1", "Глава 2", listOf(Block.Text(listOf(Span("Конец книги"))))),
            ),
        )
        setScreen(doc = twoChapters, measurer = GridTextMeasurer(charsPerLine = 10))

        val width = contentWidthPx()
        // Подготовка: последняя страница главы 1 (детерминированно через VM).
        while (viewModel.uiState.value.currentPageIndex < viewModel.uiState.value.pageCount - 1) {
            viewModel.nextPage()
        }
        val ch0LastPage = viewModel.uiState.value.pageCount - 1
        assertEquals(0, viewModel.uiState.value.currentChapterIndex)

        // Тап справа на последней странице — начало главы 2.
        composeRule.onNodeWithTag(READER_CONTENT_TAG)
            .performTouchInput { click(Offset(width * 0.9f, 5f)) }
        assertEquals(1, viewModel.uiState.value.currentChapterIndex)
        assertEquals(0, viewModel.uiState.value.currentPageIndex)
        composeRule.onNodeWithText("Конец книги").assertIsDisplayed()

        // Тап слева на первой странице главы 2 — последняя страница главы 1.
        composeRule.onNodeWithTag(READER_CONTENT_TAG)
            .performTouchInput { click(Offset(width * 0.1f, 5f)) }
        assertEquals(0, viewModel.uiState.value.currentChapterIndex)
        assertEquals(ch0LastPage, viewModel.uiState.value.currentPageIndex)
    }

    @Test
    fun `tts menu starts and stops speech`() {
        setScreen(settings = ReaderSettings(aiEnabled = true))

        // Кнопка озвучки → меню движков → старт.
        composeRule.onNodeWithContentDescription("Озвучить главу").performClick()
        composeRule.onNodeWithText("Фейк-движок").performClick()

        composeRule.onNodeWithContentDescription("Остановить озвучку").assertIsDisplayed()
        assertTrue("Глава должна быть озвучена", ttsSynthesizer.spoken.isNotEmpty())
        assertTrue(ttsSynthesizer.spoken.single().second.contains("Текст"))

        // Второй тап — остановка: синтезатор освобождён.
        composeRule.onNodeWithContentDescription("Остановить озвучку").performClick()
        composeRule.onNodeWithContentDescription("Озвучить главу").assertIsDisplayed()
        assertEquals(1, ttsSynthesizer.shutdownCount)
    }

    @Test
    fun `translation dialog shows llm result`() {
        setScreen(
            settings = ReaderSettings(aiEnabled = true),
            llmProvider = FakeLlmProvider(tokens = listOf("Перевод: ", "готово")),
        )

        // Выделяем слово → «Перевод» (ИИ включён).
        composeRule.onNodeWithTag(READER_CONTENT_TAG)
            .performTouchInput { longClick(Offset(marginPx() + 18f, 5f)) }
        composeRule.onNodeWithText("Перевод").performClick()

        // Диалог: исходная цитата и результат стриминга; копирование доступно.
        composeRule.onNodeWithText("«Текст»").assertIsDisplayed()
        composeRule.onNodeWithText("Перевод: готово").assertIsDisplayed()
        composeRule.onNodeWithText("Копировать").assertIsDisplayed()

        composeRule.onNodeWithText("Закрыть").performClick()
        composeRule.onNodeWithText("Перевод: готово").assertDoesNotExist()
    }

    @Test
    fun `missing book shows error`() {
        setScreen(books = emptyList())

        composeRule.onNodeWithText("Книга не найдена").assertIsDisplayed()
    }

    // ---------- настройка экрана ----------

    private fun setScreen(
        doc: BookDocument = document,
        books: List<Book> = listOf(book),
        settings: ReaderSettings = ReaderSettings(),
        measurer: GridTextMeasurer = GridTextMeasurer(charsPerLine = 25, charWidthPx = 9f),
        llmProvider: LlmProvider? = null,
    ) {
        noteRepository = FakeNoteRepository()
        ttsSynthesizer = FakeTtsSynthesizer()
        viewModel = ReaderViewModel(
            bookRepository = FakeBookRepository(books),
            noteRepository = noteRepository,
            documentLoader = FakeLoader(doc),
            fixedLayoutRendererFactory = FakeFixedFactory(),
            llmProviderFactory = FakeLlmProviderFactory(llmProvider),
            speechSynthesizerFactory = FakeTtsFactory(ttsSynthesizer),
            paginationEngineFactory = { _ -> PaginationEngine(measurer) },
            tapResolverFactory = { _ -> TapResolver(measurer) },
            typefaceProvider = SimpleTypefaceProvider,
            settingsRepository = FakeSettingsRepository(settings),
        )
        composeRule.setContent {
            testDensity = LocalDensity.current.density
            // Id шрифта отсутствует в ресурсах → BundledFonts откатывается на Serif:
            // рендер детерминирован под Robolectric (метрики шрифта на ассерты не влияют).
            ReaderScreen(
                bookId = book.id,
                onBack = {},
                fontFamilyId = "no_such_font",
                viewModel = viewModel,
            )
        }
        composeRule.waitForIdle()
    }
}