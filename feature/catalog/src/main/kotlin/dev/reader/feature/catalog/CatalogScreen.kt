package dev.reader.feature.catalog

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.reader.core.domain.model.CatalogAuthor
import dev.reader.core.domain.model.CatalogSearchResult

@Composable
fun CatalogScreen(
    viewModel: CatalogViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    Column(modifier = Modifier.fillMaxSize().padding(12.dp)) {
        Text("Каталоги", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))

        // Выбор источника (flibusta / z-library / libgen).
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            state.sources.forEach { source ->
                FilterChip(
                    selected = source.id == state.selectedSourceId,
                    onClick = { viewModel.onSourceSelected(source.id) },
                    label = { Text(source.displayName) },
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        val author = state.selectedAuthor
        if (author != null) {
            // Книги открытого автора: назад — к выдаче поиска по авторам.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TextButton(onClick = viewModel::closeAuthor) { Text("← Назад") }
                Text(
                    "Книги автора: ${author.name}",
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        } else {
            // Переключатель режима поиска: по названию книги или по авторам.
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = state.searchMode == SearchMode.BOOKS,
                    onClick = { viewModel.onSearchModeChange(SearchMode.BOOKS) },
                    label = { Text("Книги") },
                )
                FilterChip(
                    selected = state.searchMode == SearchMode.AUTHORS,
                    onClick = { viewModel.onSearchModeChange(SearchMode.AUTHORS) },
                    label = { Text("Авторы") },
                )
            }

            Spacer(Modifier.height(8.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = state.query,
                    onValueChange = viewModel::onQueryChange,
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    label = {
                        Text(if (state.searchMode == SearchMode.AUTHORS) "Поиск по автору" else "Поиск книги или автора")
                    },
                )
                Button(onClick = viewModel::search, enabled = !state.isSearching) {
                    Text("Найти")
                }
            }
        }

        state.error?.let { error ->
            Spacer(Modifier.height(8.dp))
            Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }

        Spacer(Modifier.height(8.dp))

        if (state.isSearching) {
            CircularProgressIndicator(modifier = Modifier.padding(16.dp))
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(bottom = 12.dp),
        ) {
            when {
                author != null -> items(state.authorBooks, key = { it.libraryKey() }) { result ->
                    CatalogResultItem(
                        result = result,
                        added = result.libraryKey() in state.addedKeys,
                        onAdd = { viewModel.addToLibrary(result) },
                    )
                }
                state.searchMode == SearchMode.AUTHORS -> items(state.authors, key = { it.externalId }) { authorItem ->
                    AuthorItem(
                        author = authorItem,
                        onClick = { viewModel.openAuthor(authorItem) },
                    )
                }
                else -> items(state.results, key = { it.libraryKey() }) { result ->
                    CatalogResultItem(
                        result = result,
                        added = result.libraryKey() in state.addedKeys,
                        onAdd = { viewModel.addToLibrary(result) },
                    )
                }
            }
        }
    }
}

/** Карточка автора в выдаче поиска по авторам: тап открывает список его книг. */
@Composable
private fun AuthorItem(
    author: CatalogAuthor,
    onClick: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(author.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (author.bookCount > 0) {
                    Text(
                        bookCountLabel(author.bookCount),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Text("›", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        }
    }
}

/** Русская форма множественного числа: 1 книга / 2 книги / 5 книг. */
private fun bookCountLabel(count: Int): String {
    val mod100 = count % 100
    val mod10 = count % 10
    val form = when {
        mod100 in 11..14 -> "книг"
        mod10 == 1 -> "книга"
        mod10 in 2..4 -> "книги"
        else -> "книг"
    }
    return "$count $form"
}

@Composable
private fun CatalogResultItem(
    result: CatalogSearchResult,
    added: Boolean,
    onAdd: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(result.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (result.author.isNotBlank()) {
                    Text(
                        result.author,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    buildString {
                        append(result.format.name.lowercase())
                        if (result.sizeBytes > 0) {
                            append(" · ")
                            append(formatSize(result.sizeBytes))
                        }
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Button(onClick = onAdd, enabled = !added) {
                Text(if (added) "Добавлено ✓" else "В библиотеку")
            }
        }
    }
}

private fun formatSize(bytes: Long): String = when {
    bytes >= 1024 * 1024 -> String.format("%.1f MB", bytes / (1024.0 * 1024.0))
    bytes >= 1024 -> "${bytes / 1024} kB"
    else -> "$bytes B"
}