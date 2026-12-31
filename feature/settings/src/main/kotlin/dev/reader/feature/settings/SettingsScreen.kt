package dev.reader.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.reader.core.designsystem.font.BundledFonts
import dev.reader.core.designsystem.theme.ReaderThemeId
import dev.reader.core.designsystem.theme.colorScheme
import dev.reader.core.domain.model.CatalogSource
import dev.reader.core.domain.model.ReaderSettings

/**
 * Экран настроек: чтение (тема/шрифт/масштаб), каталоги (базовые URL источников),
 * ИИ (только во флейворе full — [aiAvailable]).
 */
@Composable
fun SettingsScreen(
    aiAvailable: Boolean = false,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    Scaffold { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
        ) {
            ReadingSection(
                settings = state.settings,
                onThemeChange = viewModel::onThemeChange,
                onFontChange = viewModel::onFontChange,
                onFontScaleChange = viewModel::onFontScaleChange,
            )
            CatalogsSection(
                sources = state.catalogSources,
                isLoading = state.isLoadingSources,
                error = state.error,
                overrides = state.settings.catalogBaseUrls,
                onUrlChange = viewModel::onCatalogUrlChange,
                onUrlReset = viewModel::onCatalogUrlReset,
            )
            if (aiAvailable) {
                AiSection(
                    aiEnabled = state.settings.aiEnabled,
                    remoteBaseUrl = state.settings.aiRemoteBaseUrl.orEmpty(),
                    translationTargetLanguage = state.settings.translationTargetLanguage,
                    onAiEnabledChange = viewModel::onAiEnabledChange,
                    onRemoteBaseUrlChange = viewModel::onAiRemoteBaseUrlChange,
                    onTranslationLanguageChange = viewModel::onTranslationLanguageChange,
                )
            }
            UpdatesSection(
                checking = state.updateChecking,
                available = state.updateAvailable,
                installing = state.updateInstalling,
                message = state.updateMessage,
                onCheck = viewModel::onCheckUpdates,
                onInstall = viewModel::onInstallUpdate,
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SectionTitle(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 20.dp, bottom = 8.dp),
    )
}

// ---------- секция «Чтение» ----------

@Composable
private fun ReadingSection(
    settings: ReaderSettings,
    onThemeChange: (ReaderThemeId) -> Unit,
    onFontChange: (String) -> Unit,
    onFontScaleChange: (Float) -> Unit,
) {
    SectionTitle("Чтение")

    // Темы: горизонтальный список с цветовыми превью (палитры Omarchy + базовые).
    val currentTheme = ReaderThemeId.fromStorageKey(settings.themeId)
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(vertical = 4.dp),
    ) {
        items(ReaderThemeId.entries, key = { it.storageKey }) { theme ->
            ThemePreviewItem(
                theme = theme,
                selected = theme == currentTheme,
                onClick = { onThemeChange(theme) },
            )
        }
    }

    Spacer(Modifier.height(12.dp))

    // Шрифт книги: выпадающий список из BundledFonts.
    var fontMenuExpanded by remember { mutableStateOf(false) }
    val currentFont = BundledFonts.byId(settings.fontFamilyId) ?: BundledFonts.all.first()
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("Шрифт", modifier = Modifier.weight(1f))
        TextButton(onClick = { fontMenuExpanded = true }) {
            Text(currentFont.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    DropdownMenu(expanded = fontMenuExpanded, onDismissRequest = { fontMenuExpanded = false }) {
        BundledFonts.all.forEach { font ->
            DropdownMenuItem(
                text = { Text(font.displayName) },
                onClick = {
                    onFontChange(font.id)
                    fontMenuExpanded = false
                },
            )
        }
    }

    // Масштаб текста: 0.8..2.0 (шаг 0.05).
    Text(
        "Размер текста: ${"%.0f".format(settings.fontScale * 100)}%",
        modifier = Modifier.padding(top = 8.dp),
    )
    Slider(
        value = settings.fontScale.coerceIn(0.8f, 2.0f),
        onValueChange = onFontScaleChange,
        valueRange = 0.8f..2.0f,
        steps = 23, // (2.0 - 0.8) / 0.05 - 1
    )
}

/** Превью темы: круглый свотч цвета фона с акцентной обводкой; выбор — галочка. */
@Composable
private fun ThemePreviewItem(
    theme: ReaderThemeId,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val scheme = theme.colorScheme()
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .width(76.dp)
            .clip(MaterialTheme.shapes.small)
            .clickable(onClick = onClick)
            .padding(4.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(scheme.background)
                    .border(
                        width = if (selected) 3.dp else 1.dp,
                        color = if (selected) scheme.primary else MaterialTheme.colorScheme.outlineVariant,
                        shape = CircleShape,
                    ),
            )
            // Акцент палитры — точка в центре свотча.
            Box(
                modifier = Modifier
                    .size(14.dp)
                    .clip(CircleShape)
                    .background(scheme.primary),
            )
            if (selected) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = "Выбрана",
                    tint = scheme.onBackground,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = theme.displayName,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

// ---------- секция «Каталоги» ----------

@Composable
private fun CatalogsSection(
    sources: List<CatalogSource>,
    isLoading: Boolean,
    error: String?,
    overrides: Map<String, String>,
    onUrlChange: (String, String) -> Unit,
    onUrlReset: (String) -> Unit,
) {
    SectionTitle("Каталоги")

    when {
        isLoading -> CircularProgressIndicator(modifier = Modifier.padding(8.dp))
        error != null -> Text(
            text = error,
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodyMedium,
        )
        else -> sources.forEach { source ->
            CatalogSourceItem(
                source = source,
                overrideUrl = overrides[source.id].orEmpty(),
                onUrlChange = { url -> onUrlChange(source.id, url) },
                onUrlReset = { onUrlReset(source.id) },
            )
        }
    }
}

/** Базовый URL источника: поле + сброс к значению по умолчанию. */
@Composable
private fun CatalogSourceItem(
    source: CatalogSource,
    overrideUrl: String,
    onUrlChange: (String) -> Unit,
    onUrlReset: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(source.displayName, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            if (overrideUrl.isNotBlank()) {
                TextButton(onClick = onUrlReset) { Text("Сбросить") }
            }
        }
        OutlinedTextField(
            value = overrideUrl,
            onValueChange = onUrlChange,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text("Базовый URL (пусто — по умолчанию)") },
            placeholder = { Text(source.defaultBaseUrl, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        )
    }
}

// ---------- секция «Обновления» ----------

/**
 * Проверка обновлений по релизам GitHub: кнопка «Проверить обновления» превращается
 * в «Обновить», если найдена новая версия; под кнопкой — сообщение (доступна версия,
 * установлена последняя или ошибка проверки/установки).
 */
@Composable
private fun UpdatesSection(
    checking: Boolean,
    available: Boolean,
    installing: Boolean,
    message: String?,
    onCheck: () -> Unit,
    onInstall: () -> Unit,
) {
    SectionTitle("Обновления")

    val busy = checking || installing
    Button(
        onClick = if (available) onInstall else onCheck,
        enabled = !busy,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            when {
                checking -> "Проверка…"
                installing -> "Загрузка…"
                available -> "Обновить"
                else -> "Проверить обновления"
            },
        )
    }

    if (message != null) {
        Text(
            message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}

// ---------- секция «ИИ» (флейвор full) ----------

/** Языки перевода: код (для LLM-промпта) — отображаемое имя. */
private val TranslationLanguages = listOf(
    "ru" to "Русский",
    "en" to "English",
    "de" to "Deutsch",
    "fr" to "Français",
    "es" to "Español",
    "zh" to "中文",
)

@Composable
private fun AiSection(
    aiEnabled: Boolean,
    remoteBaseUrl: String,
    translationTargetLanguage: String,
    onAiEnabledChange: (Boolean) -> Unit,
    onRemoteBaseUrlChange: (String) -> Unit,
    onTranslationLanguageChange: (String) -> Unit,
) {
    SectionTitle("ИИ")

    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            Text("ИИ-ассистент", style = MaterialTheme.typography.bodyLarge)
            Text(
                "Выключено — провайдер не создаётся и в память не грузится.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = aiEnabled, onCheckedChange = onAiEnabledChange)
    }

    Spacer(Modifier.height(8.dp))

    OutlinedTextField(
        value = remoteBaseUrl,
        onValueChange = onRemoteBaseUrlChange,
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        enabled = aiEnabled,
        label = { Text("URL OpenAI-совместимого эндпоинта (Ollama/LM Studio)") },
        placeholder = { Text("пусто — значение по умолчанию") },
    )

    Spacer(Modifier.height(8.dp))

    // Язык перевода: исходный язык определяет LLM по контексту выделенного текста.
    var langMenuExpanded by remember { mutableStateOf(false) }
    val currentLanguage = TranslationLanguages.firstOrNull { it.first == translationTargetLanguage }
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("Язык перевода", modifier = Modifier.weight(1f))
        TextButton(onClick = { langMenuExpanded = true }) {
            Text(currentLanguage?.second ?: translationTargetLanguage, maxLines = 1)
        }
    }
    DropdownMenu(expanded = langMenuExpanded, onDismissRequest = { langMenuExpanded = false }) {
        TranslationLanguages.forEach { (code, name) ->
            DropdownMenuItem(
                text = { Text(name) },
                onClick = {
                    onTranslationLanguageChange(code)
                    langMenuExpanded = false
                },
            )
        }
    }
}