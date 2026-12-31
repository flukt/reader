package dev.reader.feature.library

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.reader.core.domain.model.Book
import dev.reader.core.domain.model.DownloadState
import dev.reader.core.domain.model.SortOrder

/** Зелёный «файл загружен»: фиксированный success-цвет (в темах нет слота успеха). */
private val SuccessGreen = Color(0xFF4CAF50)

@Composable
fun LibraryScreen(
    onOpenBook: (String) -> Unit,
    viewModel: LibraryViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    // Импорт из внешних источников через SAF.
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let {
            val displayName = queryDisplayName(context, it) ?: it.lastPathSegment ?: "book"
            viewModel.onImported(it.toString(), displayName)
        }
    }

    Scaffold(
        floatingActionButton = {
            FloatingActionButton(onClick = { importLauncher.launch(arrayOf("*/*")) }) {
                Text("+", style = MaterialTheme.typography.headlineMedium)
            }
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            SearchAndSortBar(
                search = state.search,
                sort = state.sort,
                onSearchChange = viewModel::onSearchChange,
                onSortChange = viewModel::onSortChange,
            )
            when {
                state.books.isEmpty() -> EmptyLibraryPlaceholder(hasQuery = state.search.isNotBlank())
                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(state.books, key = { it.id }) { book ->
                        BookItem(
                            book = book,
                            downloadState = state.downloadStates[book.id] ?: DownloadState.NotStarted,
                            onClick = { onOpenBook(book.id) },
                            onDelete = { viewModel.deleteBook(book.id) },
                            onDownloadClick = { viewModel.onDownloadClick(book) },
                            onErrorIconClick = { viewModel.onDownloadErrorClick(book.id) },
                        )
                    }
                }
            }
        }
    }

    // Диалог ошибки загрузки: текст — из состояния работы загрузки книги.
    state.errorDialogBookId?.let { bookId ->
        val message = (state.downloadStates[bookId] as? DownloadState.Failed)?.message
        AlertDialog(
            onDismissRequest = viewModel::onDismissErrorDialog,
            title = { Text("Ошибка загрузки") },
            text = { Text(message.orEmpty()) },
            confirmButton = {
                TextButton(onClick = viewModel::onDismissErrorDialog) { Text("Закрыть") }
            },
        )
    }
}

@Composable
private fun SearchAndSortBar(
    search: String,
    sort: SortOrder,
    onSearchChange: (String) -> Unit,
    onSortChange: (SortOrder) -> Unit,
) {
    var sortMenuExpanded by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedTextField(
            value = search,
            onValueChange = onSearchChange,
            modifier = Modifier.weight(1f),
            singleLine = true,
            label = { Text("Поиск по названию и авторам") },
        )
        TextButton(onClick = { sortMenuExpanded = true }) {
            Text(sort.label(), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        DropdownMenu(expanded = sortMenuExpanded, onDismissRequest = { sortMenuExpanded = false }) {
            SortOrder.entries.forEach { order ->
                DropdownMenuItem(
                    text = { Text(order.label()) },
                    onClick = {
                        onSortChange(order)
                        sortMenuExpanded = false
                    },
                )
            }
        }
    }
}

@Composable
private fun BookItem(
    book: Book,
    downloadState: DownloadState,
    onClick: () -> Unit,
    onDelete: () -> Unit,
    onDownloadClick: () -> Unit,
    onErrorIconClick: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(book.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (book.authors.isNotEmpty()) {
                    Text(
                        book.authors.joinToString(", "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(4.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        book.format.name.lowercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    // Статус загрузки рядом с расширением файла: галочка — файл на диске,
                    // кружок — идёт загрузка, кнопка — не загружена, ошибка — провал.
                    if (book.location != null) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = "Файл загружен",
                            tint = SuccessGreen,
                            modifier = Modifier.size(20.dp),
                        )
                    } else {
                        DownloadStatusIcon(downloadState, onDownloadClick, onErrorIconClick)
                    }
                }
                // Процент загрузки — из состояния работы (null — размер неизвестен).
                val percent = (downloadState as? DownloadState.InProgress)?.percent
                if (percent != null && percent > 0) {
                    Spacer(Modifier.height(4.dp))
                    LinearProgressIndicator(
                        progress = { percent / 100f },
                        modifier = Modifier.fillMaxWidth().height(4.dp)
                            .semantics { contentDescription = "Прогресс загрузки" },
                    )
                }
            }
            TextButton(onClick = onDelete) { Text("Удалить") }
        }
    }
}

/** Иконки статуса загрузки книги: не загружена / идёт / провалена. */
@Composable
private fun DownloadStatusIcon(
    state: DownloadState,
    onDownloadClick: () -> Unit,
    onErrorIconClick: () -> Unit,
) {
    when (state) {
        is DownloadState.InProgress -> CircularProgressIndicator(
            // Описание для доступности и UI-тестов: у кружка прелоадера нет текста.
            modifier = Modifier.size(20.dp).semantics { contentDescription = "Загрузка файла" },
            strokeWidth = 2.dp,
        )
        is DownloadState.Failed -> Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            // Повторный запуск: иконка ошибки исчезнет по состоянию работы (RUNNING).
            IconButton(onClick = onDownloadClick, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Default.FileDownload, contentDescription = "Скачать книгу")
            }
            IconButton(onClick = onErrorIconClick, modifier = Modifier.size(32.dp)) {
                Icon(
                    Icons.Default.ErrorOutline,
                    contentDescription = "Ошибка загрузки",
                    tint = MaterialTheme.colorScheme.error,
                )
            }
        }
        DownloadState.NotStarted -> IconButton(onClick = onDownloadClick, modifier = Modifier.size(32.dp)) {
            Icon(Icons.Default.FileDownload, contentDescription = "Скачать книгу")
        }
    }
}

@Composable
private fun EmptyLibraryPlaceholder(hasQuery: Boolean) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            if (hasQuery) "Ничего не найдено" else "Библиотека пуста.\nДобавьте книгу кнопкой «+» или найдите её в каталогах.",
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}

private fun SortOrder.label(): String = when (this) {
    SortOrder.AUTHOR_ASC -> "Авторы (А–Я)"
    SortOrder.AUTHOR_DESC -> "Авторы (Я–А)"
    SortOrder.TITLE_ASC -> "Название (А–Я)"
    SortOrder.TITLE_DESC -> "Название (Я–А)"
    SortOrder.ADDED_DESC -> "Сначала новые"
    SortOrder.LAST_READ_DESC -> "По последнему чтению"
}

private fun queryDisplayName(context: Context, uri: Uri): String? = runCatching {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) cursor.getString(0) else null
    }
}.getOrNull()