package dev.reader.feature.reader

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.reader.bookio.api.model.Block
import dev.reader.bookio.api.model.Footnote
import dev.reader.bookio.api.model.Span
import dev.reader.core.designsystem.font.BundledFonts
import dev.reader.core.domain.model.Note
import dev.reader.feature.reader.pagination.Page
import dev.reader.feature.reader.pagination.slicedSpans
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max
import androidx.compose.foundation.Image as ComposeImage
import dev.reader.bookio.api.model.TextAlign as ModelTextAlign

/**
 * @param fontFamilyId шрифт текста книги из настроек (id в BundledFonts).
 * @param fontScale масштаб текста из настроек (умножается на CSS font-size блоков).
 */
@OptIn(ExperimentalMaterial3Api::class) // TopAppBar пока экспериментальный API material3
@Composable
fun ReaderScreen(
    bookId: String,
    onBack: () -> Unit,
    fontFamilyId: String = "jetbrains_mono_nerd",
    fontScale: Float = 1.0f,
    viewModel: ReaderViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val density = LocalDensity.current
    var showToc by remember { mutableStateOf(false) }
    var showNotes by remember { mutableStateOf(false) }
    // Цитата для диалога добавления заметки (null — диалог закрыт).
    var noteDraftQuote by remember { mutableStateOf<String?>(null) }

    // Позиции блоков на странице в координатах окна — для маркеров выделения;
    // координаты корня вычитаются при размещении оверлея. Сброс не нужен: позиции
    // перезаписываются колбэками размещения при каждой раскладке текущей страницы,
    // а selection очищается при смене страницы/главы (старые индексы не читаются).
    val blockOffsets = remember { mutableStateOf(mapOf<Int, Offset>()) }
    var rootWindowOffset by remember { mutableStateOf(Offset.Zero) }

    LaunchedEffect(bookId) {
        viewModel.onBookOpened(bookId)
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned { rootWindowOffset = it.positionInWindow() },
    ) {
        val widthPx = with(density) { maxWidth.toPx() }.toInt()
        val heightPx = with(density) { maxHeight.toPx() }.toInt()

        // Сообщаем ViewModel геометрию для пагинации.
        LaunchedEffect(maxWidth, maxHeight) {
            viewModel.onPageGeometryChanged(widthPx = widthPx, heightPx = heightPx, density = density.density)
        }

        Column(modifier = Modifier.fillMaxSize()) {
            TopAppBar(
                title = { Text(state.bookTitle, maxLines = 1) },
                navigationIcon = {
                    TextButton(onClick = onBack) { Text("← Назад") }
                },
                actions = {
                    // Оглавление: кнопка видна для рефлоу-форматов (у фикс-форматов глав нет).
                    if (state.chapters.isNotEmpty()) {
                        IconButton(onClick = { showToc = true }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.List,
                                contentDescription = "Оглавление",
                            )
                        }
                    }
                    // Заметки книги со счётчиком.
                    BadgedBox(
                        badge = {
                            if (state.notes.isNotEmpty()) {
                                Badge { Text(state.notes.size.toString()) }
                            }
                        },
                    ) {
                        IconButton(onClick = { showNotes = true }) {
                            Icon(
                                imageVector = Icons.Default.Create,
                                contentDescription = "Заметки",
                            )
                        }
                    }
                    // Озвучка главы (TTS): видна при включённом ИИ и наличии движков.
                    // Тап: идёт озвучка — остановить; иначе меню выбора движка.
                    if (state.aiEnabled && state.ttsEngines.isNotEmpty()) {
                        var ttsMenuExpanded by remember { mutableStateOf(false) }
                        Box {
                            IconButton(
                                onClick = {
                                    if (state.ttsActive) viewModel.stopTts() else ttsMenuExpanded = true
                                },
                            ) {
                                Icon(
                                    imageVector = Icons.Default.PlayArrow,
                                    contentDescription = if (state.ttsActive) "Остановить озвучку" else "Озвучить главу",
                                    tint = if (state.ttsActive) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        LocalContentColor.current
                                    },
                                )
                            }
                            DropdownMenu(
                                expanded = ttsMenuExpanded,
                                onDismissRequest = { ttsMenuExpanded = false },
                            ) {
                                state.ttsEngines.forEach { engine ->
                                    DropdownMenuItem(
                                        text = { Text(engine.displayName) },
                                        onClick = {
                                            viewModel.startTts(engine.id)
                                            ttsMenuExpanded = false
                                        },
                                    )
                                }
                            }
                        }
                    }
                },
            )

            // Контент занимает всё пространство между шапкой и навигацией. weight(1f),
            // а не fillMaxSize: в Column fillMaxSize-ребёнок забирает весь остаток места
            // и вытесняет PageControls за нижний край (нулевая высота панели навигации).
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when {
                    state.error != null -> ErrorContent(state.error!!)
                    state.isLoading -> LoadingContent()
                    state.fixedMode -> FixedPageContent(
                        pageIndex = state.currentPageIndex,
                        pageCount = state.pageCount,
                        widthPx = widthPx,
                        heightPx = heightPx,
                        renderPage = viewModel::renderFixedPage,
                        onPrevTap = viewModel::prevPage,
                        onNextTap = viewModel::nextPage,
                    )
                    state.page == null -> EmptyPageContent()
                    else -> PageContent(
                        page = state.page!!,
                        fontFamilyId = fontFamilyId,
                        fontScale = fontScale,
                        selection = state.selection,
                        ttsHighlight = state.ttsHighlight,
                        onBlockTap = { placedIndex, x, y -> viewModel.onTap(placedIndex, x, y) },
                        onBlockLongPress = { placedIndex, x, y -> viewModel.onTextLongPress(placedIndex, x, y) },
                        onBlockPositioned = { index, offset ->
                            blockOffsets.value = blockOffsets.value + (index to offset)
                        },
                    )
                }
            }

            // Ошибка озвучки: ненавязчивая плашка над навигацией, закрывается крестиком.
            state.ttsError?.let { message ->
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(start = 12.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f).padding(vertical = 8.dp),
                        )
                        TextButton(onClick = viewModel::dismissTtsError) { Text("Закрыть") }
                    }
                }
            }

            PageControls(
                currentPageIndex = state.currentPageIndex,
                pageCount = state.pageCount,
                chapters = state.chapters,
                currentChapterIndex = state.currentChapterIndex,
                onPrev = viewModel::prevPage,
                onNext = viewModel::nextPage,
                onChapterSelected = viewModel::onChapterSelected,
            )
        }

        state.footnotePopup?.let { popup ->
            FootnotePopup(
                footnote = popup.footnote,
                anchorText = popup.anchorText,
                fontFamilyId = fontFamilyId,
                fontScale = fontScale,
                onDismiss = viewModel::dismissFootnote,
            )
        }

        // Оверлей выделения: маркеры в координатах корня = локальные точки блока
        // + позиция блока в окне - позиция корня в окне.
        val selection = state.selection
        if (selection != null && !state.fixedMode) {
            val blockOffset = blockOffsets.value[selection.placedIndex]
            val edges = viewModel.selectionEdgePoints()
            if (blockOffset != null && edges != null) {
                val clipboard = LocalClipboardManager.current
                val toRoot: (Float, Float) -> Offset = { x, y ->
                    Offset(x, y) + blockOffset - rootWindowOffset
                }
                SelectionOverlay(
                    startRoot = toRoot(edges.first.x.toFloat(), edges.first.y.toFloat()),
                    endRoot = toRoot(edges.second.x.toFloat(), edges.second.y.toFloat()),
                    blockOffset = blockOffset - rootWindowOffset,
                    aiEnabled = state.aiEnabled,
                    onDrag = { handle, x, y -> viewModel.onSelectionHandleDragged(handle, x, y) },
                    onCopy = {
                        viewModel.selectedText()?.let { clipboard.setText(AnnotatedString(it)) }
                        viewModel.clearSelection()
                    },
                    onAddNote = {
                        viewModel.selectedText()?.let { noteDraftQuote = it }
                    },
                    onTranslate = { viewModel.translateSelection() },
                )
            }
        }

        if (showToc) {
            TocSheet(
                chapters = state.chapters,
                currentChapterIndex = state.currentChapterIndex,
                onSelect = { index ->
                    viewModel.onChapterSelected(index)
                    showToc = false
                },
                onDismiss = { showToc = false },
            )
        }

        if (showNotes) {
            NotesSheet(
                notes = state.notes,
                chapters = state.chapters,
                onNoteClick = { note ->
                    viewModel.onChapterSelected(note.chapterIndex)
                    showNotes = false
                },
                onDelete = viewModel::deleteNote,
                onDismiss = { showNotes = false },
            )
        }

        noteDraftQuote?.let { quote ->
            NoteDialog(
                quotedText = quote,
                onConfirm = { text ->
                    viewModel.addNote(quote, text)
                    viewModel.clearSelection()
                    noteDraftQuote = null
                },
                onDismiss = { noteDraftQuote = null },
            )
        }

        state.translation?.let { translation ->
            val clipboard = LocalClipboardManager.current
            TranslationDialog(
                state = translation,
                onCopy = {
                    if (translation.translatedText.isNotBlank()) {
                        clipboard.setText(AnnotatedString(translation.translatedText))
                    }
                },
                onDismiss = viewModel::dismissTranslation,
            )
        }
    }
}

/** Оглавление книги: список глав в bottom-sheet; текущая глава подсвечена. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TocSheet(
    chapters: List<ChapterSummary>,
    currentChapterIndex: Int,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
        ) {
            Text("Оглавление", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            chapters.forEach { chapter ->
                val current = chapter.index == currentChapterIndex
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.small)
                        .clickable { onSelect(chapter.index) }
                        .padding(vertical = 12.dp, horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = chapter.title,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        fontWeight = if (current) FontWeight.Bold else null,
                        modifier = Modifier.weight(1f),
                    )
                    if (current) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = "Текущая глава",
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Заметки книги: цитата, текст, дата и удаление. Тап по заметке — переход к главе.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NotesSheet(
    notes: List<Note>,
    chapters: List<ChapterSummary>,
    onNoteClick: (Note) -> Unit,
    onDelete: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
        ) {
            Text("Заметки", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            if (notes.isEmpty()) {
                Text(
                    text = "Заметок пока нет. Выделите текст долгим тапом и нажмите «Заметка».",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            notes.forEach { note ->
                val chapterTitle = chapters.getOrNull(note.chapterIndex)?.title
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.small)
                        .clickable { onNoteClick(note) }
                        .padding(vertical = 8.dp, horizontal = 8.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "«${note.quotedText}»",
                            style = MaterialTheme.typography.bodySmall,
                            fontStyle = FontStyle.Italic,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(text = note.text, style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = buildString {
                                append(formatNoteDate(note.createdAtEpochMs))
                                if (chapterTitle != null) append(" · ").append(chapterTitle)
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = { onDelete(note.id) }) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = "Удалить заметку",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

/** Дата заметки в компактном виде (dd.MM.yyyy HH:mm). */
private fun formatNoteDate(epochMs: Long): String =
    java.text.SimpleDateFormat("dd.MM.yyyy HH:mm", java.util.Locale.getDefault())
        .format(java.util.Date(epochMs))

/** Диалог добавления заметки: цитата показана, пользователь вводит текст. */
@Composable
private fun NoteDialog(
    quotedText: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Заметка") },
        text = {
            Column {
                Text(
                    text = "«$quotedText»",
                    style = MaterialTheme.typography.bodySmall,
                    fontStyle = FontStyle.Italic,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("Текст заметки") },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(text) }, enabled = text.isNotBlank()) {
                Text("Сохранить")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        },
    )
}

/**
 * Диалог перевода: исходный текст (цитата) и результат стриминга LLM.
 * Ошибка показывается внутри диалога; копирование — только готового перевода.
 */
@Composable
private fun TranslationDialog(
    state: TranslationState,
    onCopy: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Перевод") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    text = "«${state.sourceText}»",
                    style = MaterialTheme.typography.bodySmall,
                    fontStyle = FontStyle.Italic,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                val error = state.error
                if (error != null) {
                    Text(text = error, color = MaterialTheme.colorScheme.error)
                } else {
                    Text(
                        text = state.translatedText.ifEmpty { "…" },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (state.isGenerating) {
                        Spacer(Modifier.height(8.dp))
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    }
                }
            }
        },
        confirmButton = {
            Row {
                if (state.translatedText.isNotBlank()) {
                    TextButton(onClick = onCopy) { Text("Копировать") }
                }
                TextButton(onClick = onDismiss) { Text("Закрыть") }
            }
        },
    )
}

/**
 * Страница фиксированного формата (PDF/DJVU): изображение страницы + тап-зоны
 * (левая треть — назад, правые две трети — вперёд).
 */
@Composable
private fun FixedPageContent(
    pageIndex: Int,
    pageCount: Int,
    widthPx: Int,
    heightPx: Int,
    renderPage: (Int, Int) -> Bitmap?,
    onPrevTap: () -> Unit,
    onNextTap: () -> Unit,
) {
    var bitmap by remember(pageIndex, widthPx, heightPx) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(pageIndex, widthPx, heightPx) {
        bitmap = withContext(Dispatchers.Default) { renderPage(widthPx, heightPx) }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(pageIndex) {
                detectTapGestures { offset ->
                    if (offset.x < size.width / 3f) onPrevTap() else onNextTap()
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        val bmp = bitmap
        if (bmp != null) {
            ComposeImage(
                bitmap = bmp.asImageBitmap(),
                contentDescription = "Страница ${pageIndex + 1} из $pageCount",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit,
            )
        } else {
            CircularProgressIndicator()
        }
    }
}

@Composable
private fun PageContent(
    page: Page,
    fontFamilyId: String,
    fontScale: Float,
    selection: ActiveSelection?,
    ttsHighlight: ActiveSelection?,
    onBlockTap: (Int, Float, Float) -> Unit,
    onBlockLongPress: (Int, Float, Float) -> Unit,
    onBlockPositioned: (Int, Offset) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = ReaderTypography.MARGIN_DP.dp)
            .verticalScroll(rememberScrollState()),
    ) {
        page.blocks.forEachIndexed { index, placed ->
            // Подсветки: диапазон в координатах текста блока → срез внутри слайса страницы.
            // Выделение и зачитываемое предложение TTS — разные стили; выделение приоритетнее.
            val isText = placed.block is Block.Text
            fun sliceRange(sel: ActiveSelection?): IntRange? {
                if (sel == null || sel.placedIndex != index || !isText) return null
                val from = maxOf(sel.range.charStart, placed.charStartInBlock)
                val until = minOf(sel.range.charEnd, placed.charEndInBlock)
                return if (from < until) IntRange(from - placed.charStartInBlock, until - placed.charStartInBlock - 1) else null
            }
            val selectionRange = sliceRange(selection)
            val ttsRange = if (selectionRange == null) sliceRange(ttsHighlight) else null
            val highlightStyle = when {
                selectionRange != null -> SpanStyle(background = MaterialTheme.colorScheme.primaryContainer)
                ttsRange != null -> SpanStyle(
                    background = MaterialTheme.colorScheme.tertiaryContainer,
                    fontWeight = FontWeight.Bold, // зачитываемое предложение — другим цветом и жирным
                )
                else -> null
            }
            BlockContent(
                block = placed.block,
                charStartInBlock = placed.charStartInBlock,
                charEndInBlock = placed.charEndInBlock,
                tableRowOffset = placed.rowOffsetInBlock,
                tableRowCount = if (placed.block is Block.Table) placed.lineCount else Int.MAX_VALUE,
                // Тап по тексту: резолвим в span; сноска открывается попапом.
                // Координаты локальны блоку — pointerInput висит на самом блоке.
                onTap = if (isText) { x, y -> onBlockTap(index, x, y) } else null,
                onLongPress = if (isText) { x, y -> onBlockLongPress(index, x, y) } else null,
                highlightRange = selectionRange ?: ttsRange,
                highlightStyle = highlightStyle,
                onPositioned = { offset -> onBlockPositioned(index, offset) },
                fontFamilyId = fontFamilyId,
                fontScale = fontScale,
            )
            Spacer(Modifier.height(8.dp))
        }
    }
}

/**
 * Рендер блока нейтральной модели.
 *
 * Текстовые/заголовочные блоки рендерят только свой символьный слайс страницы
 * [[charStartInBlock, charEndInBlock) — разорванный пагинацией блок не дублируется
 * целиком на каждой странице. Таблицы, разрезанные пагинацией, отображают только
 * свои строки со смещением [tableRowOffset]. [onTap] — тап по блоку в локальных
 * координатах (только для текстовых блоков).
 */
@Composable
private fun BlockContent(
    block: Block,
    charStartInBlock: Int = 0,
    charEndInBlock: Int = Int.MAX_VALUE,
    tableRowOffset: Int = 0,
    tableRowCount: Int = Int.MAX_VALUE,
    onTap: ((Float, Float) -> Unit)? = null,
    onLongPress: ((Float, Float) -> Unit)? = null,
    highlightRange: IntRange? = null,
    highlightStyle: SpanStyle? = null,
    onPositioned: ((Offset) -> Unit)? = null,
    fontFamilyId: String = "jetbrains_mono_nerd",
    fontScale: Float = 1.0f,
) {
    when (block) {
        is Block.Text -> {
            Box(
                modifier = Modifier.onGloballyPositioned { coords ->
                    onPositioned?.invoke(coords.positionInWindow())
                },
            ) {
                Text(
                    text = block.slicedSpans(charStartInBlock, charEndInBlock)
                        .toAnnotatedString(highlightRange, highlightStyle),
                    style = bodyStyle(block.fontScale, fontFamilyId, fontScale),
                    modifier = tapModifier(onTap, onLongPress).fillMaxWidth(),
                    textAlign = block.align?.toComposeAlign(),
                )
            }
        }
        is Block.Heading -> {
            val headingText = block.text
            val from = charStartInBlock.coerceIn(0, headingText.length)
            val to = charEndInBlock.coerceIn(from, headingText.length)
            Text(
                text = headingText.substring(from, to),
                style = scaledStyle(MaterialTheme.typography.titleMedium, fontScale),
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        is Block.Image -> ImageContent(block)
        is Block.Table -> TableContent(
            block,
            rowOffset = tableRowOffset,
            rowCount = tableRowCount,
            fontFamilyId = fontFamilyId,
            fontScale = fontScale,
        )
    }
}

/** Модификатор тапа/долгого тапа для текстового блока: координаты локальны блоку. */
@Composable
private fun tapModifier(onTap: ((Float, Float) -> Unit)?, onLongPress: ((Float, Float) -> Unit)? = null): Modifier {
    if (onTap == null && onLongPress == null) return Modifier
    val tapCallback = onTap
    val longPressCallback = onLongPress
    return Modifier.pointerInput(tapCallback, longPressCallback) {
        detectTapGestures(
            onTap = { offset -> tapCallback?.invoke(offset.x, offset.y) },
            onLongPress = { offset -> longPressCallback?.invoke(offset.x, offset.y) },
        )
    }
}

/**
 * Стиль основного текста: шрифт книги из настроек (тот же ресурс, что у измерителя
 * пагинации) + масштаб из настроек × множитель CSS font-size блока (сабсет ADR 0001).
 */
@Composable
private fun bodyStyle(cssFontScale: Float?, fontFamilyId: String, settingsFontScale: Float): TextStyle {
    val context = LocalContext.current
    val base = MaterialTheme.typography.bodyLarge.copy(
        fontFamily = BundledFonts.resolve(context, fontFamilyId),
    )
    val scale = (cssFontScale ?: 1f) * settingsFontScale
    if (scale <= 0f) return base
    return scaledStyle(base, scale)
}

/** Размер/высота строки стиля × масштаб (защита от неположительного масштаба). */
private fun scaledStyle(style: TextStyle, scale: Float): TextStyle {
    if (scale <= 0f) return style
    return style.copy(
        fontSize = style.fontSize * scale,
        lineHeight = style.lineHeight * scale,
    )
}

private fun ModelTextAlign.toComposeAlign(): TextAlign = when (this) {
    ModelTextAlign.LEFT -> TextAlign.Left
    ModelTextAlign.CENTER -> TextAlign.Center
    ModelTextAlign.RIGHT -> TextAlign.Right
    ModelTextAlign.JUSTIFY -> TextAlign.Justify
}

/** Изображение книги: декод байтов с даунсэмплингом; без данных — текстовая заглушка. */
@Composable
private fun ImageContent(image: Block.Image) {
    val bytes = image.bytes
    if (bytes == null || bytes.isEmpty()) {
        ImagePlaceholder(image.altText?.ifBlank { null } ?: image.resourceRef)
        return
    }

    var bitmap by remember(bytes) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(bytes) {
        bitmap = withContext(Dispatchers.Default) { decodeSampled(bytes) }
    }
    val bmp = bitmap
    if (bmp == null) {
        // Декод не удался (или ещё идёт) — заглушка вместо пустоты.
        ImagePlaceholder(image.altText ?: image.resourceRef)
    } else {
        ComposeImage(
            bitmap = bmp.asImageBitmap(),
            contentDescription = image.altText,
            modifier = Modifier.fillMaxWidth(),
            contentScale = ContentScale.FillWidth,
        )
    }
}

@Composable
private fun ImagePlaceholder(description: String) {
    Text(
        text = "[изображение: $description]",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** Декод с даунсэмплингом: ограничивает максимальную сторону (защита памяти на больших картинках). */
private fun decodeSampled(bytes: ByteArray): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    var sampleSize = 1
    while (max(bounds.outWidth, bounds.outHeight) / sampleSize > MAX_IMAGE_DIMENSION_PX) {
        sampleSize *= 2
    }
    val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
    return runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) }.getOrNull()
}

private const val MAX_IMAGE_DIMENSION_PX = 2048

/** Таблица: строки ячеек с рамками; заголовочные ячейки (<th>) — полужирным. */
@Composable
private fun TableContent(
    table: Block.Table,
    rowOffset: Int,
    rowCount: Int,
    fontFamilyId: String = "jetbrains_mono_nerd",
    fontScale: Float = 1.0f,
) {
    val rows = table.rows
    if (rows.isEmpty()) return
    val from = rowOffset.coerceIn(0, rows.size)
    val to = (from + rowCount).coerceIn(from, rows.size)
    // Шрифт книги — как у основного текста: пагинация ячеек меряется тем же измерителем
    // (ADR 0001: метрики расклада = метрики рендера).
    val cellFontFamily = BundledFonts.resolve(LocalContext.current, fontFamilyId)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        for (row in rows.subList(from, to)) {
            Row(modifier = Modifier.fillMaxWidth()) {
                for (cell in row.cells) {
                    Text(
                        text = cell.spans.joinToString("") { it.text },
                        modifier = Modifier
                            .weight(1f)
                            .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant)
                            .padding(6.dp),
                        style = scaledStyle(
                            MaterialTheme.typography.bodyMedium.copy(fontFamily = cellFontFamily),
                            fontScale,
                        ),
                        fontWeight = if (cell.isHeader) FontWeight.Bold else null,
                    )
                }
            }
        }
    }
}

/**
 * AnnotatedString из list'а span'ов (включая срезанные слайсы страницы).
 * [highlight] — диапазон подсветки (вclusive) в координатах итогового текста;
 * [highlightStyle] накладывается базовый стиль span'ов на пересечении.
 */
private fun List<Span>.toAnnotatedString(
    highlight: IntRange? = null,
    highlightStyle: SpanStyle? = null,
): AnnotatedString = buildAnnotatedString {
    var offset = 0
    for (span in this@toAnnotatedString) {
        val base = when {
            span.bold && span.italic -> SpanStyle(fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic)
            span.bold -> SpanStyle(fontWeight = FontWeight.Bold)
            span.italic -> SpanStyle(fontStyle = FontStyle.Italic)
            else -> SpanStyle()
        }
        val start = offset
        val end = offset + span.text.length
        offset = end
        if (highlight == null || highlightStyle == null || end <= highlight.first || start > highlight.last) {
            emitText(span.text, base)
            continue
        }
        // Пересечение span'а с подсветкой: три сегмента (база / подсветка / база).
        val hStart = maxOf(start, highlight.first) - start
        val hEnd = minOf(end - 1, highlight.last) - start + 1 // исключая
        emitText(span.text.substring(0, hStart), base)
        emitText(span.text.substring(hStart, hEnd), base + highlightStyle)
        emitText(span.text.substring(hEnd), base)
    }
}

private fun androidx.compose.ui.text.AnnotatedString.Builder.emitText(text: String, style: SpanStyle) {
    if (text.isEmpty()) return
    pushStyle(style)
    append(text)
    pop()
}

/**
 * Всплывающая подсказка сноски: открывается по тапу на ссылку-сноску,
 * закрывается тапом вне или кнопкой «Закрыть». Перехода в конец книги нет.
 */
@Composable
fun FootnotePopup(
    footnote: Footnote,
    anchorText: String,
    fontFamilyId: String = "jetbrains_mono_nerd",
    fontScale: Float = 1.0f,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Card(modifier = Modifier.fillMaxWidth().padding(24.dp)) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Сноска «$anchorText»",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(8.dp))
                Column(
                    modifier = Modifier
                        .heightIn(max = 320.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    // Тот же рендер блоков, что и на странице (картинки/таблицы — полноценно).
                    for (block in footnote.blocks) {
                        BlockContent(block, fontFamilyId = fontFamilyId, fontScale = fontScale)
                        Spacer(Modifier.height(4.dp))
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                    TextButton(onClick = onDismiss) { Text("Закрыть") }
                }
            }
        }
    }
}

@Composable
private fun PageControls(
    currentPageIndex: Int,
    pageCount: Int,
    chapters: List<ChapterSummary>,
    currentChapterIndex: Int,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onChapterSelected: (Int) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(onClick = onPrev, enabled = currentPageIndex > 0) { Text("‹") }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (chapters.size > 1) {
                Text(
                    text = chapters.getOrNull(currentChapterIndex)?.title.orEmpty(),
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                )
            }
            Text(
                text = "${currentPageIndex + 1} / $pageCount",
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center,
            )
        }

        TextButton(onClick = onNext, enabled = currentPageIndex < pageCount - 1) { Text("›") }
    }
}

@Composable
private fun ErrorContent(message: String) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(message, color = MaterialTheme.colorScheme.error)
    }
}

@Composable
private fun LoadingContent() {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator()
    }
}

@Composable
private fun EmptyPageContent() {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Пустая страница")
    }
}
