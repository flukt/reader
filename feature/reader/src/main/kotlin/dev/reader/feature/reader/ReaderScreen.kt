package dev.reader.feature.reader

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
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
import dev.reader.feature.reader.pagination.Page

@OptIn(ExperimentalMaterial3Api::class) // TopAppBar пока экспериментальный API material3
@Composable
fun ReaderScreen(
    bookId: String,
    onBack: () -> Unit,
    viewModel: ReaderViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val density = LocalDensity.current

    LaunchedEffect(bookId) {
        viewModel.onBookOpened(bookId)
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        // Сообщаем ViewModel геометрию для пагинации.
        LaunchedEffect(maxWidth, maxHeight) {
            viewModel.onPageGeometryChanged(
                widthPx = with(density) { maxWidth.toPx() }.toInt(),
                heightPx = with(density) { maxHeight.toPx() }.toInt(),
                density = density.density,
            )
        }

        Column(modifier = Modifier.fillMaxSize()) {
            TopAppBar(
                title = { Text(state.bookTitle, maxLines = 1) },
                navigationIcon = {
                    TextButton(onClick = onBack) { Text("← Назад") }
                },
            )

            when {
                state.error != null -> ErrorContent(state.error!!)
                state.isLoading -> LoadingContent()
                state.page == null -> EmptyPageContent()
                else -> PageContent(
                    page = state.page!!,
                    onTextTap = { x, y -> viewModel.onTap(x, y) },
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
                onDismiss = viewModel::dismissFootnote,
            )
        }
    }
}

@Composable
private fun PageContent(page: Page, onTextTap: (Float, Float) -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp)
            // Тап по тексту: резолвим в span; сноска открывается попапом.
            .pointerInput(page.chapterId, page.index) {
                detectTapGestures { offset -> onTextTap(offset.x, offset.y) }
            }
            .verticalScroll(rememberScrollState()),
    ) {
        for (placed in page.blocks) {
            BlockContent(placed.block)
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun BlockContent(block: Block) {
    when (block) {
        is Block.Text -> Text(
            text = block.toAnnotatedString(),
            style = MaterialTheme.typography.bodyLarge,
        )
        is Block.Heading -> Text(
            text = block.text,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(top = 8.dp),
        )
        is Block.Image -> Text(
            text = "[изображение: ${block.resourceRef}]",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun Block.Text.toAnnotatedString(): AnnotatedString = buildAnnotatedString {
    for (span in spans) {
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
                    for (block in footnote.blocks) {
                        when (block) {
                            is Block.Text -> Text(
                                block.spans.joinToString("") { it.text },
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            is Block.Heading -> Text(block.text, style = MaterialTheme.typography.titleSmall)
                            is Block.Image -> Spacer(Modifier.height(4.dp))
                        }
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