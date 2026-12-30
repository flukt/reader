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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.reader.bookio.api.model.Block
import dev.reader.bookio.api.model.Footnote
import dev.reader.bookio.api.model.Span
import dev.reader.core.designsystem.font.BundledFonts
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

    LaunchedEffect(bookId) {
        viewModel.onBookOpened(bookId)
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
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
                },
            )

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
                    onBlockTap = { placedIndex, x, y -> viewModel.onTap(placedIndex, x, y) },
                )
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
    onBlockTap: (Int, Float, Float) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = ReaderTypography.MARGIN_DP.dp)
            .verticalScroll(rememberScrollState()),
    ) {
        page.blocks.forEachIndexed { index, placed ->
            BlockContent(
                block = placed.block,
                charStartInBlock = placed.charStartInBlock,
                charEndInBlock = placed.charEndInBlock,
                tableRowOffset = placed.rowOffsetInBlock,
                tableRowCount = if (placed.block is Block.Table) placed.lineCount else Int.MAX_VALUE,
                // Тап по тексту: резолвим в span; сноска открывается попапом.
                // Координаты локальны блоку — pointerInput висит на самом блоке.
                onTap = if (placed.block is Block.Text) { x, y -> onBlockTap(index, x, y) } else null,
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
    fontFamilyId: String = "jetbrains_mono_nerd",
    fontScale: Float = 1.0f,
) {
    when (block) {
        is Block.Text -> Text(
            text = block.slicedSpans(charStartInBlock, charEndInBlock).toAnnotatedString(),
            style = bodyStyle(block.fontScale, fontFamilyId, fontScale),
            modifier = tapModifier(onTap).fillMaxWidth(),
            textAlign = block.align?.toComposeAlign(),
        )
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

/** Модификатор тапа для текстового блока: координаты локальны блоку (фикс scroll-offset). */
@Composable
private fun tapModifier(onTap: ((Float, Float) -> Unit)?): Modifier {
    if (onTap == null) return Modifier
    val callback = onTap
    return Modifier.pointerInput(callback) {
        detectTapGestures { offset -> callback(offset.x, offset.y) }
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

/** AnnotatedString из list'а span'ов (включая срезанные слайсы страницы). */
private fun List<Span>.toAnnotatedString(): AnnotatedString = buildAnnotatedString {
    for (span in this@toAnnotatedString) {
        val style = when {
            span.bold && span.italic -> SpanStyle(fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic)
            span.bold -> SpanStyle(fontWeight = FontWeight.Bold)
            span.italic -> SpanStyle(fontStyle = FontStyle.Italic)
            else -> SpanStyle()
        }
        pushStyle(style)
        append(span.text)
        pop()
    }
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
