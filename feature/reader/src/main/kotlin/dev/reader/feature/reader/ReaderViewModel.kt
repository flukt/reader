package dev.reader.feature.reader

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.reader.bookio.api.loader.BookDocumentLoader
import dev.reader.bookio.api.model.BookDocument
import dev.reader.bookio.api.model.Footnote
import dev.reader.feature.reader.pagination.Page
import dev.reader.feature.reader.pagination.PageConfig
import dev.reader.feature.reader.pagination.PaginationEngine
import dev.reader.feature.reader.pagination.TapResolver
import dev.reader.core.domain.repo.BookRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject
import kotlin.math.floor

data class ChapterSummary(val index: Int, val title: String)

/** Состояние всплывающей подсказки сноски (показывается по тапу, а не переходом в конец книги). */
data class FootnotePopupState(
    val footnote: Footnote,
    val anchorText: String,
)

data class ReaderUiState(
    val isLoading: Boolean = false,
    val bookTitle: String = "",
    val chapters: List<ChapterSummary> = emptyList(),
    val currentChapterIndex: Int = 0,
    val currentPageIndex: Int = 0,
    val pageCount: Int = 0,
    val page: Page? = null,
    val footnotePopup: FootnotePopupState? = null,
    val error: String? = null,
)

@HiltViewModel
class ReaderViewModel @Inject constructor(
    private val bookRepository: BookRepository,
    private val documentLoader: BookDocumentLoader,
    private val paginationEngine: PaginationEngine,
    private val tapResolver: TapResolver,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ReaderUiState())
    val uiState: StateFlow<ReaderUiState> = _uiState.asStateFlow()

    private var document: BookDocument? = null
    private var pageConfig: PageConfig? = null
    private val pagesByChapter = mutableMapOf<Int, List<Page>>()

    fun onBookOpened(bookId: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }
            try {
                val book = bookRepository.getById(bookId)
                if (book == null) {
                    _uiState.update { it.copy(isLoading = false, error = "Книга не найдена") }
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
                        footnotePopup = null,
                    )
                }
                repaginate()
            } catch (e: Exception) {
                _uiState.update { it.copy(isLoading = false, error = e.message ?: "Не удалось открыть книгу") }
            }
        }
    }

    /** Вызывается экраном после измерения геометрии (размер и плотность экрана). */
    fun onPageGeometryChanged(widthPx: Int, heightPx: Int, density: Float) {
        pageConfig = PageConfig(
            widthPx = widthPx,
            heightPx = heightPx,
            fontSizePx = DEFAULT_FONT_SIZE_SP * density,
        )
        pagesByChapter.clear()
        repaginate()
    }

    fun onChapterSelected(index: Int) {
        if (index == _uiState.value.currentChapterIndex) return
        _uiState.update { it.copy(currentChapterIndex = index, currentPageIndex = 0, footnotePopup = null) }
        repaginate()
    }

    fun nextPage() = movePage(+1)

    fun prevPage() = movePage(-1)

    private fun movePage(delta: Int) {
        val state = _uiState.value
        val target = state.currentPageIndex + delta
        if (target !in 0 until state.pageCount) return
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
            )
        }
    }

    /**
     * Тап по странице: резолвим строку/символ в span; если это ссылка на сноску —
     * показываем всплывающую подсказку (требование: без перехода в конец книги).
     */
    fun onTap(xPx: Float, yPx: Float) {
        val state = _uiState.value
        val page = state.page ?: return
        val config = pageConfig ?: return

        val lineIndex = floor((yPx - config.marginPx) / config.lineHeightPx).toInt()
        val averageCharWidthPx = config.fontSizePx * AVERAGE_CHAR_WIDTH_RATIO
        val charOffsetInLine = floor((xPx - config.marginPx) / averageCharWidthPx).toInt().coerceAtLeast(0)

        val span = tapResolver.resolveSpan(page, lineIndex, charOffsetInLine) ?: return
        val footnoteId = span.footnoteId ?: return
        val footnote = document?.footnotes?.get(footnoteId) ?: return

        _uiState.update {
            it.copy(footnotePopup = FootnotePopupState(footnote = footnote, anchorText = span.text))
        }
    }

    fun dismissFootnote() {
        _uiState.update { it.copy(footnotePopup = null) }
    }

    private fun repaginate() {
        val doc = document ?: return
        val config = pageConfig ?: return // ждём геометрию от экрана
        val chapterIndex = _uiState.value.currentChapterIndex
        val chapter = doc.chapters.getOrNull(chapterIndex) ?: return

        val pages = pagesByChapter.getOrPut(chapterIndex) {
            paginationEngine.paginate(chapter, config)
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

    private companion object {
        const val DEFAULT_FONT_SIZE_SP = 18f
        const val AVERAGE_CHAR_WIDTH_RATIO = 0.5f
    }
}