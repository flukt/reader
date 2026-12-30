# Чек-лист требований

Статусы: ✅ реализовано (скелет работает и покрыто тестами), 🟡 скелет (интерфейсы/структура готовы, логика — этап реализации), ⬜ не начато.
Этот документ — источник истины для агента `verifier` при приёмке.

| # | Требование | Статус | Где / комментарий |
|---|------------|--------|-------------------|
| 1 | Поддержка разных шрифтов из коробки | 🟡 | `core/designsystem/font/BundledFonts`, `scripts/fetch-fonts.sh` (PT Serif/Sans, Literata, Cormorant, Rubik, JetBrains Mono — OFL). Импорт своих шрифтов через SAF — TODO |
| 2 | Поддержка разных тем | ✅ | `ReaderTheme`: light/dark/sepia/paper + персист в DataStore; тест `ReaderThemeIdTest` |
| 3 | Формат EPUB | 🟡 | Парсер `bookio/epub` (container/OPF/spine/XHTML, сноски) + тесты на фикстурах; рендер страниц/картинок/CSS — TODO |
| 4 | Формат FB2 | 🟡 | Парсер `bookio/fb2` (секции, абзацы, сноски, изображения) + тесты; таблицы — TODO |
| 5 | Формат PDF | 🟡 | `bookio/pdf`: интерфейс + зависимость PdfiumAndroid; рендер — TODO |
| 6 | Формат DJVU | ⬜ | `bookio/djvu`: интерфейс + заготовка JNI; DjVuLibre + CMake — TODO |
| 7 | Всплывающие подсказки по тапу на сноску (без перехода в конец книги) | 🟡 | Механика готова: `Span.footnoteId` → `TapResolver` → `FootnotePopup` (Dialog); тесты `TapResolverTest`, `ReaderViewModelTest`. Точный hit-testing по метрикам StaticLayout — TODO (сейчас аппроксимация) |
| 8 | Библиотека: поиск | ✅ | `LibraryViewModel.onSearchChange` + доменная фильтрация; тесты |
| 9 | Библиотека: сортировка по авторам | ✅ | `SortOrder.AUTHOR_ASC/DESC` (+ по названию/дате); тесты `LibrarySortingTest`, `LibraryViewModelTest` |
| 10 | Добавление книг из внешних источников | 🟡 | SAF-импорт (`ImportBookUseCase`) + тесты; извлечение метаданных из файла — TODO |
| 11 | Поиск по базам flibusta.site / z-library.sk / libgen.gl | ✅ | Go-адаптеры + httpclient + bind-тесты на фикстурах реальных страниц (`catalog-go/internal/*/testdata/`): flibusta/libgen.gl сверены с живым сайтом (30.12.2026), z-library — по Wayback-снапшотам + детект WAF DiamWall (живая проверка отложена) |
| 12 | Добавить автора/книгу из каталога в библиотеку и скачать | ✅ | `AddCatalogBookUseCase` + `DownloadWorker`/`DownloadCoordinator`/`BookDownloader` (core:data): resume через Range/.part, распаковка однофайлового zip (fb2 от flibusta), прогресс через WorkManager, перерешение ссылки при HTML-ответе; тесты на MockWebServer. Отображение статуса загрузки в UI библиотеки — следующий шаг |
| 13 | Подключаемая читалка на локальной LLM | 🟡 | `LlmProvider`/фабрики, RemoteLlmProvider (SSE) с тестами; LocalLlamaProvider — скелет, llama.cpp JNI — TODO |
| 14 | Платформа Android | ✅ | minSdk 26 / target 35, Compose |
| 15 | Kotlin + Go для поиска по базам | ✅ | Kotlin-модули + `catalog-go` (gomobile bind) |
| 16 | Читалка без нейронки легковесна; ИИ не грузится в память при выключении | ✅ | Флейвор `lite` без `ai:local-llama`; ленивая загрузка (`LocalLlamaProviderTest`: native не грузится до load()); unload при выключении (`AssistantViewModelTest`) |
| 17 | Код покрыт тестами | 🟡 | Unit-тесты домена/парсеров/VM/Go; гейт Kover в Docker `test`; UI/instrumented — TODO |

## Этапы реализации (предложение)

1. ✅ Уточнить селекторы скрейперов по реальным страницам каталогов (+ фикстуры).
2. ✅ DownloadWorker: реальная загрузка (OkHttp, resume, прогресс, обновление Book.location).
3. PDF-рендер (PdfiumCore) и DJVU (JNI DjVuLibre + CMake).
4. llama.cpp JNI для LocalLlamaProvider (externalNativeBuild).
5. Точный hit-testing сносок по метрикам StaticLayout; разрыв блоков по словам.
6. Извлечение метаданных при импорте (название/авторы из OPF/FB2).
7. Настройки: выбор темы/шрифта/масштаба, управление источниками каталогов (базовые URL), флаг ИИ.
8. UI-тесты (Compose) и instrumented-тесты Room; повышение гейта покрытия.