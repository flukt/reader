# Архитектура Reader

Android-читалка: Kotlin + Compose (MVVM), Go-слой поиска по каталогам через gomobile,
опциональный ИИ-ассистент на локальной LLM. Ключевые решения зафиксированы в ADR:

- [ADR 0001 — собственный движок рендеринга EPUB/FB2](adr/0001-rendering-engine.md)
- [ADR 0002 — интеграция Go через gomobile bind](adr/0002-go-integration.md)
- [ADR 0003 — LLM: локальная + удалённая, ленивая загрузка](adr/0003-llm-integration.md)
- [ADR 0004 — sherpa-onnx TTS: модель MMS-rus (CC-BY-NC)](adr/0004-sherpa-tts.md)

## Слои и зависимости

```
            ┌────────────────────────── app (Hilt, навигация, флейворы) ──────────────────────────┐
            │                                                                                      │
   feature:library  feature:reader  feature:catalog  feature:assistant  feature:settings             │
            │               │               │               │                │                       │
            └───────┬───────┴───────┬───────┴───────┬───────┴───────┬───────┘                        │
                    ▼               ▼               ▼                                             │
              core:domain ◄── core:data      bookio:api ◄── bookio:{epub,fb2,pdf,djvu}            │
                    ▲               ▲                 ai:tts-api ◄── ai:sherpa-tts (full)         │
                    ▲               ▲                                          ai:api ◄── ai:local-llama (full)
                    │               │                                                     ▲
              catalog-go (Go) ── app/catalog/GoCatalogBackend ──────────────────────────────┘
```

Правила зависимостей:

- `core/domain` — чистый Kotlin JVM: модели, интерфейсы репозиториев, use cases. Никак не зависит от Android.
- `feature/*` зависят от `core/domain` (и `bookio/api` / `ai/api` — точечно), не зависят друг от друга.
- Реализации (`core/data`, `app`) привязывают интерфейсы через Hilt (`@Binds` в `app/di`).
- `catalog-go` — отдельный Go-модуль; Kotlin-сторона видит его только через интерфейс
  `CatalogRepository` и адаптер `GoCatalogBackend` (app).

## Рендеринг книг

Два пути рендера, объединённые экраном читалки:

1. **Рефлоу (EPUB, FB2)** — парсер (`bookio/*`) приводит формат к нейтральной модели
   `BookDocument` (главы → блоки: текст/заголовки/изображения/таблицы → span'ы).
   `PaginationEngine` (feature/reader) раскладывает блоки по страницам через `TextMeasurer`
   (в проде — `StaticLayout`; в тестах — фейк): текст режется по строкам, таблицы — по строкам
   ячеек, изображения переносятся на следующую страницу целиком. CSS — прагматичный сабсет
   по ADR 0001 (text-align, font-size, bold/italic из `<style>`-блоков, подключённых
   stylesheet'ов и inline-style; простые селекторы, без комбинаторов и каскада).
   Тап резолвится `TapResolver`'ом в span; span со `footnoteId` открывает `FootnotePopup`
   (требование: сноска — всплывающая подсказка, а не переход в конец книги).
2. **Фиксированные форматы (PDF, DJVU)** — порт `FixedLayoutRendererFactory`/`FixedLayoutRenderer`
   в `bookio/api`; читалка работает только с портом, реализации привязываются в DI app.
   UI-путь «страница-изображение»: `ReaderViewModel` (fixedMode) + `ReaderScreen`
   (bitmap страницы, тап-зоны: левая треть — назад, правые две трети — вперёд).
   - **PDF** — встроенный `android.graphics.pdf.PdfRenderer` (pdfium в AOSP, API 21+):
     ноль зависимостей, работает с FilePath и content-URI (SAF). Ограничения: зашифрованные
     паролем PDF не открываются (понятная ошибка), аннотации не рендерятся. PdfiumAndroid
     отклонён: старая библиотека, требует jetifier, ~6 МБ натива на ABI.
   - **DJVU** — отложен: DjVuLibre распространяется под GPL v2+ (не LGPL!), AGENTS.md п.5
     его не разрешает; нужен отдельный ADR + LICENSE-файл проекта. До решения формат
     открывается с понятной ошибкой (`DjvuFixedLayoutRendererFactory`).

Шрифты и темы — в `core/designsystem`: `ReaderTheme` (базовые light/dark/sepia/paper +
24 палитры терминала Omarchy, hex-данные из colors.toml — не заимствованный код),
`BundledFonts` (OFL-шрифты из res/font, скачиваются `scripts/fetch-fonts.sh`; основной
шрифт книги — JetBrainsMono Nerd Font; мягкий откат на системный шрифт)
+ импорт пользовательских шрифтов через SAF (TODO).

## Читалка: оглавление, выделение, заметки, перевод, озвучка

Возможности поверх рендеринга (всё — в `feature/reader` + `ReaderViewModel`):

- **Оглавление**: кнопка в TopAppBar → `ModalBottomSheet` со списком глав
  (`ChapterSummary`); переход — `onChapterSelected` (перезапуск пагинации главы).
- **Выделение текста**: долгий тап по блоку → `TapResolver.charOffset/pointInBlock` →
  `wordRangeAt` (границы слова по Unicode-буквам/цифрам; на пунктуации — ближайшее
  слово). Состояние — `ActiveSelection(placedIndex, TextSelection)`; `SelectionOverlay`
  рисует перетаскиваемые маркеры начала/конца (drag-снимок позиции на старте жеста)
  и контекстную панель «Копировать / Заметка / Перевод».
- **Заметки к книге**: `Note(id, bookId, chapterIndex, quotedText, text, createdAtEpochMs)`
  + порт `NoteRepository` (реализация — Room v2, миграция `MIGRATION_1_2`). UI: иконка
  со счётчиком в TopAppBar, `NotesSheet` (переход к цитате), `NoteDialog` из выделения.
- **Перевод**: при `aiEnabled=true` контекстное меню показывает «Перевод» → LLM-стриминг
  (`translationPrompt`: целевой язык из настроек, дефолт `ru`; исходный определяет модель)
  в `TranslationDialog` с копированием. Провайдер создаётся лениво, при выключении ИИ — unload.
- **Озвучка главы (TTS)**: порт синтеза речи — `ai/tts-api` (`SpeechSynthesizer`,
  `UtteranceListener`, `SpeechSynthesizerFactory`); чистая логика в `feature/reader/tts`:
  `splitSentenceRanges`/`buildChapterSentences` (границы предложений ru/en, только
  текстовые блоки) и `TtsSession` (очередь предложений, колбэки завершения, игнор
  устаревших колбэков). VM: старт/стоп, автоперелистывание страницы под зачитываемое
  предложение, подсветка диапазона (`ttsHighlight`: жирный + другой цвет; выделение
  приоритетнее), остановка при смене главы/выключении ИИ/`onCleared`.
  Реализации: системный `TextToSpeech` (app, очередь фраз до асинхронной инициализации)
  и sherpa-onnx MMS-rus (`ai/sherpa-tts`, только full; ADR 0004). Меню выбора движка —
  в TopAppBar; список движков из фабрики (пустой — кнопка скрыта).

## Настройки (`feature/settings`)

Экран настроек — 4-я вкладка навигации. Три секции:

- **Чтение**: выбор темы (список с цветовыми превью `ReaderThemeId.colorScheme()`),
  шрифт книги (`BundledFonts`), масштаб текста (0.8–2.0). Типографика проводятся в
  читалку через `SettingsRepository`: `ReaderViewModel` пересоздаёт `PaginationEngine`/
  `TapResolver` при смене шрифта (измеритель обязан использовать тот же шрифт, что и
  Compose-рендер — ADR 0001) и перерисовывает страницы при смене масштаба.
- **Каталоги**: базовый URL каждого источника (`CatalogRepository.sources()`) + сброс
  к значению по умолчанию. Overrides живут в настройках (`ReaderSettings.catalogBaseUrls`);
  `CatalogUrlApplier` (app) лениво применяет их к Go-слою (`Bind.Configure`) перед
  запросами — пустая строка сбрасывает источник к дефолту.
- **ИИ**: флаг `aiEnabled` + URL удалённого эндпоинта. Секция видна только во флейворе
  `full` (`FlavorFlags.aiAvailable` из flavor-специфичного source set); путь к локальной
  GGUF-модели (SAF-пикер) — вне текущего скоупа.

## Каталог (Go-слой)

`catalog-go` — чистый Go (stdlib + `golang.org/x/net/html`, без cgo):

- `internal/registry` — реестр адаптеров (`Adapter`: ID, DisplayName, DefaultBaseURL,
  Search, DownloadLinks) и переопределение базовых URL (зеркала меняют домены).
- `internal/{flibusta,zlibrary,libgen}` — адаптеры сайтов; парсинг HTML через x/net/html.
- `internal/httpclient` — клиент с браузерным UA, ретраями на 5xx/429 и throttling по хостам.
- `bind` — экспортируемый API для gomobile: `Sources()`, `Configure()`, `Search()`,
  `DownloadLinks()` возвращают **JSON-строки** (устойчиво к маппингу типов gomobile).

Kotlin-сторона: `GoCatalogBackend` (app) вызывает `Bind.*` на `Dispatchers.IO` и маппит
JSON в доменные модели. UI (`feature/catalog`) работает только с интерфейсом `CatalogRepository`.

Добавление книги: `AddCatalogBookUseCase` (domain) получает ссылки скачивания,
создаёт `Book` (location=null до завершения загрузки) и ставит задачу в `DownloadManager`
(WorkManager; реальная загрузка с resume — TODO).

## ИИ-ассистент

- `ai/api`: интерфейс `LlmProvider` (load/unload/complete-стриминг), `LlmProviderFactory`,
  `RemoteLlmProvider` (OpenAI-compatible SSE: Ollama/LM Studio/llama-server).
- `ai/local-llama`: `LocalLlamaProvider` + JNI-слой llama.cpp v1.2.0 (MIT; FetchContent
  с пином по тегу и SHA256, `src/main/cpp/`). Дизайн pull-based: Kotlin-поток крутит
  `generateNext()` и между шагами проверяет отмену корутины; native в Java не вызывает.
  Тонкий мост `LlamaNative` (интерфейс) — unit-тесты работают на фейках без native-библиотеки.
  Модуль подключается **только** во флейвор `full` (`fullImplementation`).
- Флейворы: `lite` (по умолчанию) — без нативного кода ИИ вовсе; `full` — с ним.
  Выбор провайдера — flavor-специфичные Hilt-модули (`app/src/lite`, `app/src/full`).

**Требование памяти**: провайдер создаётся только при `aiEnabled=true`; конструктор
не трогает native; модель грузится в `load()` и освобождается в `unload()`.
`AssistantViewModel` при выключении флага вызывает `unload()`.

**Нативная сборка** (`ai/local-llama`, externalNativeBuild + CMake): ABI `arm64-v8a` и
`x86_64`; статические ggml/llama линкуются в один `libreader_llama.so` (BUILD_SHARED_LIBS=OFF,
GGML_OPENMP=OFF — libomp.so не упаковывается в APK). Только CPU (`n_gpu_layers=0`).
Сэмплирование: top-k(40) → top-p(0.95) → temp(0.7) → dist(seed=42, воспроизводимость).
В Docker ccache включён (`READER_NATIVE_CCACHE` + cache-mount `/root/.ccache`).

## Данные

- Room (`core/data`): таблицы books (авторы — JSON-массив; FTS/нормализация — TODO)
  и notes (v2, миграция `MIGRATION_1_2`). Фильтрация/сортировка библиотеки — чистые
  функции домена (`LibrarySorting.kt`), покрытые тестами без эмулятора.
- DataStore: настройки (тема, шрифт, масштаб, флаги ИИ, целевой язык перевода,
  overrides базовых URL каталогов — JSON-строка, т.к. DataStore не имеет map-ключей).
- SAF-импорт: файлы внешних источников → `ImportBookUseCase` (локация = URI/путь).
  Книги с content-URI при открытии копируются в кэш приложения (`ContentUriCache`, app):
  парсеры и рендереры получают обычный файл; повторное открытие поток не перечитывает.
  При импорте название/авторы извлекаются из файла лёгким путём парсеров
  (`BookMetadataExtractor` → `BookParser.parseMetadata`: EPUB — OPF, FB2 — description);
  при сбое или неподдерживаемом формате — fallback на имя файла.

## Тесты

- Kotlin unit-тесты: домен (сортировка, use cases), парсеры (фикстуры EPUB/FB2 в коде тестов),
  ViewModel'ы (фейки репозиториев + Turbine/coroutines-test), провайдеры LLM (MockWebServer).
- Go: table-driven тесты адаптеров на HTML-фикстурах, httpclient (httptest: ретраи, UA, throttling),
  end-to-end bind-тесты через httptest + Configure(override URL).
- Гейт покрытия: Kover (`koverVerify` в Docker-стадии `test`).
- UI-тесты (Compose) и instrumented-тесты Room — TODO этапа реализации (нужен эмулятор).

## Сборка

Multi-stage Dockerfile: тулчейн (JDK 17 + Go + Android SDK/NDK) → кэш зависимостей →
сборка APK (включая `gomobile bind`) → тесты с гейтом покрытия → артефакты.
См. `Makefile` и `AGENTS.md`.