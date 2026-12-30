package dev.reader.feature.reader

import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.reader.ai.api.LlmProvider
import dev.reader.ai.api.LlmProviderFactory
import dev.reader.ai.api.LlmRequest
import dev.reader.bookio.api.loader.BookDocumentLoader
import dev.reader.bookio.api.model.Block
import dev.reader.bookio.api.model.BookDocument
import dev.reader.bookio.api.model.Footnote
import dev.reader.bookio.api.model.plainText
import dev.reader.bookio.api.render.FixedLayoutRenderer
import dev.reader.bookio.api.render.FixedLayoutRendererFactory
import dev.reader.bookio.api.source.BookSource
import dev.reader.core.domain.model.Book
import dev.reader.core.domain.model.BookFormat
import dev.reader.core.domain.model.Note
import dev.reader.core.domain.model.ReaderSettings
import dev.reader.feature.reader.pagination.BlockPoint
import dev.reader.feature.reader.pagination.Page
import dev.reader.feature.reader.pagination.PageConfig
import dev.reader.feature.reader.pagination.PaginationEngine
import dev.reader.feature.reader.pagination.PaginationEngineFactory
import dev.reader.feature.reader.pagination.SelectionHandle
import dev.reader.feature.reader.pagination.TapResolver
import dev.reader.feature.reader.pagination.TapResolverFactory
import dev.reader.feature.reader.pagination.TextSelection
import dev.reader.feature.reader.pagination.wordRangeAt
import dev.reader.core.domain.repo.BookRepository
import dev.reader.core.domain.repo.NoteRepository
import dev.reader.core.domain.repo.SettingsRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

data class ChapterSummary(val index: Int, val title: String)

/** Активное выделение текста: блок на странице + символьный диапазон в его тексте. */
data class ActiveSelection(
    val placedIndex: Int,
    val range: TextSelection,
)

/** Геометрия страницы читалки (px + плотность экрана) — для пересборки [PageConfig]. */
private data class PageGeometry(val widthPx: Int, val heightPx: Int, val density: Float)

/** Состояние всплывающей подсказки сноски (показывается по тапу, а не переходом в конец книги). */
data class FootnotePopupState(
    val footnote: Footnote,
    val anchorText: String,
)

/** Состояние перевода выделенного текста (text-to-text через LLM). */
data class TranslationState(
    val sourceText: String,
    val translatedText: String = "",
    val isGenerating: Boolean = false,
    val error: String? = null,
)

/**
 * Промпт перевода: исходный язык определяется моделью по контексту, целевой — из настроек.
 * Чистая функция (тестируется без Android).
 */
internal fun translationPrompt(sourceText: String, targetLanguage: String): String = buildString {
    append("Определи язык текста по контексту и переведи его на язык с кодом «")
    append(targetLanguage)
    append("». Верни только перевод, без пояснений и кавычек.\n\nТекст:\n")
    append(sourceText)
}

data class ReaderUiState(
    val isLoading: Boolean = false,
    val bookTitle: String = "",
    val chapters: List<ChapterSummary> = emptyList(),
    val currentChapterIndex: Int = 0,
    val currentPageIndex: Int = 0,
    val pageCount: Int = 0,
    val page: Page? = null,
    /** Фиксированный формат (PDF/DJVU): страницы — изображения, пагинации нет. */
    val fixedMode: Boolean = false,
    val footnotePopup: FootnotePopupState? = null,
    /** Выделение текста по долгому тапу (слово + перетаскиваемые маркеры). */
    val selection: ActiveSelection? = null,
    /** Флаг ИИ из настроек: контекстное меню показывает «Перевод» только при включённом ИИ. */
    val aiEnabled: Boolean = false,
    /** Заметки открытой книги (новые сверху). */
    val notes: List<Note> = emptyList(),
    /** Перевод выделенного текста (показывается при активном запросе). */
    val translation: TranslationState? = null,
    val error: String? = null,
)

@HiltViewModel
class ReaderViewModel @Inject constructor(
    private val bookRepository: BookRepository,
    private val noteRepository: NoteRepository,
    private val documentLoader: BookDocumentLoader,
    private val fixedLayoutRendererFactory: FixedLayoutRendererFactory,
    private val llmProviderFactory: LlmProviderFactory,
    paginationEngineFactory: PaginationEngineFactory,
    tapResolverFactory: TapResolverFactory,
    private val typefaceProvider: BookTypefaceProvider,
    settingsRepository: SettingsRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ReaderUiState())
    val uiState: StateFlow<ReaderUiState> = _uiState.asStateFlow()

    private var document: BookDocument? = null
    private var pageConfig: PageConfig? = null
    private val pagesByChapter = mutableMapOf<Int, List<Page>>()
    private var fixedRenderer: FixedLayoutRenderer? = null
    private var currentBookId: String? = null
    private var notesJob: Job? = null

    // LLM-провайдер для перевода: создаётся лениво при первом переводе; при выключении
    // ИИ выгружается (контракт памяти ai/api). Текущие настройки — для промпта и флага.
    private var provider: LlmProvider? = null
    private var currentSettings = ReaderSettings()

    // Типографика из настроек: шрифт текста и масштаб. Движок/резолвер пересоздаются
    // при смене шрифта (измеритель должен совпадать со шрифтом рендера — ADR 0001).
    // До первой эмиссии настроек движок не создан: repaginate/onTap его дожидаются,
    // а первая эмиссия (fontFamilyId != null) всегда создаёт движок.
    private var paginationEngine: PaginationEngine? = null
    private var tapResolver: TapResolver? = null
    private var currentFontFamilyId: String? = null
    private var fontScale: Float = 1.0f
    private var geometry: PageGeometry? = null

    init {
        viewModelScope.launch {
            settingsRepository.settings.collect { settings ->
                var typographyChanged = false
                if (settings.fontFamilyId != currentFontFamilyId) {
                    currentFontFamilyId = settings.fontFamilyId
                    val typeface = typefaceProvider.typeface(settings.fontFamilyId)
                    paginationEngine = paginationEngineFactory.create(typeface)
                    tapResolver = tapResolverFactory.create(typeface)
                    typographyChanged = true
                }
                if (settings.fontScale > 0f && settings.fontScale != fontScale) {
                    fontScale = settings.fontScale
                    typographyChanged = true
                }
                currentSettings = settings
                _uiState.update { it.copy(aiEnabled = settings.aiEnabled) }
                if (!settings.aiEnabled) {
                    // ИИ выключен — гарантированно освобождаем память (контракт ai/api).
                    provider?.let { active ->
                        provider = null
                        runCatching { active.unload() }
                    }
                }
                if (typographyChanged) rebuildConfigAndRepaginate()
            }
        }
    }

    fun onBookOpened(bookId: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }
            try {
                val book = bookRepository.getById(bookId)
                if (book == null) {
                    _uiState.update { it.copy(isLoading = false, error = "Книга не найдена") }
                    return@launch
                }
                closeFixedRenderer() // рендерер предыдущей книги (если открывали фикс-формат)
                currentBookId = bookId
                observeNotes(bookId)

                val extension = fixedExtension(book)
                if (fixedLayoutRendererFactory.supportsExtension(extension)) {
                    openFixedBook(book, extension)
                    return@launch
                }

                val doc = documentLoader.load(book)
                document = doc
                pagesByChapter.clear()
                bookRepository.markOpened(bookId, System.currentTimeMillis())
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        bookTitle = doc.title,
                        chapters = doc.chapters.mapIndexed { i, chapter ->
                            ChapterSummary(i, chapter.title ?: "Глава ${i + 1}")
                        },
                        currentChapterIndex = 0,
                        currentPageIndex = 0,
                        fixedMode = false,
                        footnotePopup = null,
                    )
                }
                repaginate()
            } catch (e: Exception) {
                _uiState.update { it.copy(isLoading = false, error = e.message ?: "Не удалось открыть книгу") }
            }
        }
    }

    /** Подписка на заметки открытой книги; предыдущая подписка отменяется. */
    private fun observeNotes(bookId: String) {
        notesJob?.cancel()
        notesJob = viewModelScope.launch {
            noteRepository.observeForBook(bookId).collect { notes ->
                _uiState.update { it.copy(notes = notes) }
            }
        }
    }

    /** Добавить заметку к текущей главе (цитата — выделенный текст, текст — ввод пользователя). */
    fun addNote(quotedText: String, text: String) {
        val state = _uiState.value
        viewModelScope.launch {
            noteRepository.add(
                Note(
                    id = UUID.randomUUID().toString(),
                    bookId = currentBookId ?: return@launch,
                    chapterIndex = state.currentChapterIndex,
                    quotedText = quotedText,
                    text = text.trim(),
                    createdAtEpochMs = System.currentTimeMillis(),
                ),
            )
        }
    }

    fun deleteNote(id: String) {
        viewModelScope.launch { noteRepository.delete(id) }
    }

    // ---------- перевод выделенного текста (text-to-text) ----------

    /**
     * Перевод выделенного текста через LLM: исходный язык определяется моделью по контексту,
     * целевой — из настроек. Стриминг результата в [ReaderUiState.translation].
     */
    fun translateSelection() {
        val source = selectedText() ?: return
        if (!currentSettings.aiEnabled) {
            _uiState.update {
                it.copy(translation = TranslationState(source, error = "ИИ выключен. Включите его в настройках."))
            }
            return
        }
        _uiState.update {
            it.copy(
                translation = TranslationState(source, isGenerating = true),
                selection = null, // оверлей выделения закрывается — открыт диалог перевода
            )
        }
        viewModelScope.launch {
            try {
                val active = provider ?: llmProviderFactory.createIfEnabled(currentSettings)?.also {
                    provider = it
                }
                if (active == null) {
                    _uiState.update {
                        it.copy(translation = it.translation?.copy(isGenerating = false, error = "Провайдер ИИ недоступен"))
                    }
                    return@launch
                }
                active.load() // ленивая загрузка: модель попадает в память только здесь
                active.complete(
                    LlmRequest(
                        prompt = translationPrompt(source, currentSettings.translationTargetLanguage),
                        maxTokens = 1024,
                    ),
                ).collect { token ->
                    _uiState.update { state ->
                        val current = state.translation ?: return@update state
                        state.copy(translation = current.copy(translatedText = current.translatedText + token))
                    }
                }
                _uiState.update { it.copy(translation = it.translation?.copy(isGenerating = false)) }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(translation = it.translation?.copy(isGenerating = false, error = e.message ?: "Ошибка перевода"))
                }
            }
        }
    }

    fun dismissTranslation() {
        _uiState.update { it.copy(translation = null) }
    }

    /** Вызывается экраном после измерения геометрии (размер и плотность экрана). */
    fun onPageGeometryChanged(widthPx: Int, heightPx: Int, density: Float) {
        geometry = PageGeometry(widthPx, heightPx, density)
        rebuildConfigAndRepaginate()
    }

    /**
     * Пересобирает [PageConfig] из геометрии экрана и типографики настроек
     * (размеры — из [ReaderTypography]/темы designsystem, их же использует Compose-рендер;
     * масштаб шрифта — из настроек) и перерисовывает текущую главу.
     */
    private fun rebuildConfigAndRepaginate() {
        val g = geometry ?: return // ждём геометрию от экрана
        pageConfig = PageConfig(
            widthPx = g.widthPx,
            heightPx = g.heightPx,
            marginPx = (ReaderTypography.MARGIN_DP * g.density).toInt(),
            fontSizePx = ReaderTypography.FONT_SIZE_SP * g.density * fontScale,
            lineHeightMultiplier = ReaderTypography.LINE_HEIGHT_MULTIPLIER,
        )
        pagesByChapter.clear()
        repaginate()
    }

    fun onChapterSelected(index: Int) {
        if (index == _uiState.value.currentChapterIndex) return
        _uiState.update {
            it.copy(currentChapterIndex = index, currentPageIndex = 0, footnotePopup = null, selection = null)
        }
        repaginate()
    }

    fun nextPage() = movePage(+1)

    fun prevPage() = movePage(-1)

    private fun movePage(delta: Int) {
        val state = _uiState.value
        val target = state.currentPageIndex + delta
        if (target !in 0 until state.pageCount) return
        if (state.fixedMode) {
            // Фикс-формат: страницы рендерит экран по currentPageIndex, пагинации нет.
            _uiState.update { it.copy(currentPageIndex = target, footnotePopup = null, selection = null) }
            return
        }
        // TODO(реализация): автоматический переход на следующую главу на границе страниц.
        updatePage(target)
    }

    private fun updatePage(index: Int) {
        val pages = pagesByChapter[_uiState.value.currentChapterIndex] ?: return
        _uiState.update {
            it.copy(
                currentPageIndex = index,
                page = pages.getOrNull(index),
                footnotePopup = null,
                selection = null,
            )
        }
    }

    /**
     * Тап по текстовому блоку страницы: координаты локальны блоку (pointerInput внутри блока),
     * [placedIndex] — индекс блока на странице. Хит-тестинг — по метрикам измерителя
     * ([TapResolver]); если это ссылка на сноску — показываем всплывающую подсказку
     * (требование: без перехода в конец книги).
     */
    fun onTap(placedIndex: Int, xPx: Float, yPx: Float) {
        // Тап вне выделения снимает его; логика сносок работает как раньше.
        if (_uiState.value.selection != null) clearSelection()
        val page = _uiState.value.page ?: return
        val config = pageConfig ?: return
        val resolver = tapResolver ?: return
        val placed = page.blocks.getOrNull(placedIndex) ?: return

        val span = resolver.resolveSpan(placed, config, xPx, yPx) ?: return
        val footnoteId = span.footnoteId ?: return
        val footnote = document?.footnotes?.get(footnoteId) ?: return

        _uiState.update {
            it.copy(footnotePopup = FootnotePopupState(footnote = footnote, anchorText = span.text))
        }
    }

    fun dismissFootnote() {
        _uiState.update { it.copy(footnotePopup = null) }
    }

    // ---------- выделение текста (долгий тап + маркеры) ----------

    /** Долгий тап по текстовому блоку: выделяем слово под точкой. */
    fun onTextLongPress(placedIndex: Int, xPx: Float, yPx: Float) {
        val page = _uiState.value.page ?: return
        val config = pageConfig ?: return
        val resolver = tapResolver ?: return
        val placed = page.blocks.getOrNull(placedIndex) ?: return
        val block = placed.block as? Block.Text ?: return

        val offset = resolver.charOffset(placed, config, xPx, yPx) ?: return
        val word = wordRangeAt(block.plainText(), offset) ?: return
        _uiState.update {
            it.copy(
                selection = ActiveSelection(placedIndex, TextSelection(word.first, word.last + 1)),
                footnotePopup = null,
            )
        }
    }

    /** Перетаскивание маркера выделения: координаты локальны блоку. */
    fun onSelectionHandleDragged(handle: SelectionHandle, xPx: Float, yPx: Float) {
        val selection = _uiState.value.selection ?: return
        val page = _uiState.value.page ?: return
        val config = pageConfig ?: return
        val resolver = tapResolver ?: return
        val placed = page.blocks.getOrNull(selection.placedIndex) ?: return
        val block = placed.block as? Block.Text ?: return

        val offset = resolver.charOffset(placed, config, xPx, yPx)?.coerceIn(0, block.plainText().length - 1)
            ?: return
        val (start, end) = when (handle) {
            SelectionHandle.START -> minOf(offset, selection.range.charEnd) to maxOf(offset, selection.range.charEnd)
            SelectionHandle.END -> minOf(selection.range.charStart, offset) to maxOf(selection.range.charStart, offset)
        }
        _uiState.update { it.copy(selection = selection.copy(range = TextSelection(start, end))) }
    }

    fun clearSelection() {
        if (_uiState.value.selection != null) _uiState.update { it.copy(selection = null) }
    }

    /** Выделенный текст (для копирования); null — выделения нет. */
    fun selectedText(): String? {
        val selection = _uiState.value.selection ?: return null
        val page = _uiState.value.page ?: return null
        val placed = page.blocks.getOrNull(selection.placedIndex) ?: return null
        val block = placed.block as? Block.Text ?: return null
        val text = block.plainText()
        return text.substring(
            selection.range.charStart.coerceIn(0, text.length),
            selection.range.charEnd.coerceIn(0, text.length),
        ).ifEmpty { null }
    }

    /**
     * Позиции маркеров выделения в локальных координатах блока (начало/конец диапазона);
     * null — выделения нет или блок не текстовый. UI складывает их со смещением блока.
     */
    fun selectionEdgePoints(): Pair<BlockPoint, BlockPoint>? {
        val selection = _uiState.value.selection ?: return null
        val page = _uiState.value.page ?: return null
        val config = pageConfig ?: return null
        val resolver = tapResolver ?: return null
        val placed = page.blocks.getOrNull(selection.placedIndex) ?: return null
        val start = resolver.pointInBlock(placed, config, selection.range.charStart) ?: return null
        val end = resolver.pointInBlock(placed, config, (selection.range.charEnd - 1).coerceAtLeast(0)) ?: return null
        return start to end
    }

    /**
     * Рендерит текущую страницу фиксированного формата (вызывается экраном
     * с фонового потока). null — рендер невозможен; причина — в [ReaderUiState.error].
     */
    fun renderFixedPage(widthPx: Int, heightPx: Int): Bitmap? {
        val renderer = fixedRenderer ?: return null
        val index = _uiState.value.currentPageIndex
        return try {
            renderer.renderPage(index, widthPx, heightPx)
        } catch (e: Exception) {
            _uiState.update { it.copy(error = "Не удалось отрисовать страницу: ${e.message}") }
            null
        }
    }

    private fun repaginate() {
        val doc = document ?: return
        val config = pageConfig ?: return // ждём геометрию от экрана
        val engine = paginationEngine ?: return // ждём первую эмиссию настроек (шрифт)
        val chapterIndex = _uiState.value.currentChapterIndex
        val chapter = doc.chapters.getOrNull(chapterIndex) ?: return

        val pages = pagesByChapter.getOrPut(chapterIndex) {
            engine.paginate(chapter, config)
        }
        val pageIndex = _uiState.value.currentPageIndex.coerceIn(0, pages.lastIndex)
        _uiState.update {
            it.copy(
                pageCount = pages.size,
                currentPageIndex = pageIndex,
                page = pages.getOrNull(pageIndex),
                footnotePopup = null,
            )
        }
    }

    /**
     * Расширение для выбора рендерера фикс-формата: из имени файла либо из формата книги
     * (у непрозрачных content-URI SAF расширения может не быть).
     */
    private fun fixedExtension(book: Book): String {
        val locationExt = book.location?.substringAfterLast('.', "")?.lowercase().orEmpty()
        if (locationExt in FIXED_EXTENSIONS) return locationExt
        return when (book.format) {
            BookFormat.PDF -> "pdf"
            BookFormat.DJVU -> "djvu"
            else -> ""
        }
    }

    /** Открывает фиксированный формат (PDF/DJVU): постраничный рендер вместо пагинации. */
    private suspend fun openFixedBook(book: Book, extension: String) {
        val location = book.location ?: error("Книга «${book.title}» ещё не скачана")
        val source = if (location.startsWith("content://")) {
            BookSource.ContentUri(location)
        } else {
            BookSource.FilePath(location)
        }

        val renderer = fixedLayoutRendererFactory.open(source, extension)
        fixedRenderer = renderer
        bookRepository.markOpened(book.id, System.currentTimeMillis())
        _uiState.update {
            it.copy(
                isLoading = false,
                bookTitle = book.title,
                chapters = emptyList(),
                currentChapterIndex = 0,
                currentPageIndex = 0,
                pageCount = renderer.pageCount,
                page = null,
                fixedMode = true,
                footnotePopup = null,
            )
        }
    }

    private fun closeFixedRenderer() {
        runCatching { fixedRenderer?.close() }
        fixedRenderer = null
    }

    override fun onCleared() {
        closeFixedRenderer()
        super.onCleared()
    }

    private companion object {
        val FIXED_EXTENSIONS = setOf("pdf", "djvu", "djv")
    }
}
