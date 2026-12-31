# Чек-лист требований

Статусы: ✅ реализовано (скелет работает и покрыто тестами), 🟡 скелет (интерфейсы/структура готовы, логика — этап реализации), ⬜ не начато.
Этот документ — источник истины для агента `verifier` при приёмке.

| # | Требование | Статус | Где / комментарий |
|---|------------|--------|-------------------|
| 1 | Поддержка разных шрифтов из коробки | 🟡 | `core/designsystem/font/BundledFonts`, `scripts/fetch-fonts.sh` (PT Serif/Sans, Literata, Cormorant, Rubik, JetBrains Mono — OFL). Импорт своих шрифтов через SAF — TODO |
| 2 | Поддержка разных тем | ✅ | `ReaderTheme`: light/dark/sepia/paper + 24 палитры Omarchy (hex-данные colors.toml); выбор — экран настроек (`feature/settings`) с цветовыми превью; персист в DataStore; тест `ReaderThemeIdTest` |
| 3 | Формат EPUB | ✅ | Парсер `bookio/epub` (container/OPF/spine/XHTML, сноски) + рендер: картинки (байты ресурсов + размеры PNG/JPEG/GIF), таблицы, CSS-сабсет (text-align/font-size/bold/italic, ADR 0001); тесты на фикстурах. Границы глав — из оглавления книги (EPUB 3 nav-документ / EPUB 2 NCX): записи TOC режут поток по якорям #fragment, вложенность — pre-order; нет TOC или не больше одной валидной границы (бедное оглавление) — fallback «одна глава на spine-элемент». Кросс-файловые сноски и экзотический CSS — graceful degradation |
| 4 | Формат FB2 | ✅ | Парсер `bookio/fb2` (секции, абзацы, сноски) + рендер: изображения (`<binary>` base64, data-URI, внешние файлы), таблицы (colspan/rowspan игнорируются); тесты на фикстурах. Чтение с определением кодировки: BOM → XML-декларация → UTF-8, fallback на windows-1251 при мислейбле |
| 5 | Формат PDF | ✅ | `bookio/pdf`: рендер на встроенном `android.graphics.pdf.PdfRenderer` (FilePath + SAF content-URI); путь «страница-изображение» в читалке. Ограничение: зашифрованные паролем PDF — понятная ошибка |
| 6 | Формат DJVU | ⬜ | `bookio/djvu`: интерфейс + заготовка JNI; DjVuLibre — GPL v2+ (не LGPL!), ждёт решения по лицензии в ADR; сейчас — понятная ошибка при открытии |
| 7 | Всплывающие подсказки по тапу на сноску (без перехода в конец книги) | ✅ | `Span.footnoteId` → `TapResolver` → `FootnotePopup` (Dialog); хит-тестинг по метрикам StaticLayout (`TextMeasurer.charOffsetAt`), координаты локальны блоку; разрыв блоков по словам — символьные слайсы страниц тайлятся по тексту ровно один раз; типографика — единый источник `ReaderTypography`; тесты `TapResolverTest`, `PaginationEngineTest`, `TextSlicingTest`, `ReaderViewModelTest` |
| 8 | Библиотека: поиск | ✅ | `LibraryViewModel.onSearchChange` + доменная фильтрация (`filteredBy`: название ИЛИ автор, регистронезависимо); при непустом запросе список переключается в плоские результаты поверх видов; тесты |
| 9 | Библиотека: авторы, избранное, сортировка | ✅ | Основной список — авторы (`authorGroups()`: имя + счётчик книг, мультиавторство — под каждым автором); тап по автору — его книги (возврат «← Авторы»/системная назад); вверху основного списка — секция «Избранное» (книги разных авторов, звезда на карточке, `Book.isFavorite`, миграция Room 3→4, `BookRepository.setFavorite`); сортировка `SortOrder.AUTHOR_ASC/DESC` (+ по названию/дате); тесты `LibrarySortingTest`, `LibraryAuthorsTest`, `LibraryViewModelTest`, `LibraryScreenTest` |
| 10 | Добавление книг из внешних источников | ✅ | SAF-импорт (`ImportBookUseCase`) + открытие импортированных книг (кэш-копия content-URI → файл, `ContentUriCache`); извлечение метаданных при импорте (`BookMetadataExtractor` → лёгкий путь парсеров: EPUB OPF / FB2 description; fallback на имя файла); тесты |
| 11 | Поиск по базам flibusta.site / z-library.sk / libgen.gl | ✅ | Go-адаптеры + httpclient + bind-тесты на фикстурах реальных страниц (`catalog-go/internal/*/testdata/`): flibusta/libgen.gl сверены с живым сайтом (30.12.2026), z-library — по Wayback-снапшотам + детект WAF DiamWall (живая проверка отложена). Флибуста: поиск по авторам — опциональные интерфейсы `AuthorSearcher`/`AuthorBooksProvider` (zlibrary/libgen не поддерживают, в UI понятная ошибка); в каталоге переключатель «Книги \| Авторы», тап по автору открывает книги со страницы `/a/<ID>` |
| 12 | Добавить автора/книгу из каталога в библиотеку и скачать | ✅ | `AddCatalogBookUseCase` + `DownloadWorker`/`DownloadCoordinator`/`BookDownloader` (core:data): resume через Range/.part, распаковка однофайлового zip (fb2 от flibusta), прогресс через WorkManager, перерешение ссылки при HTML-ответе; тесты на MockWebServer. Статус загрузки на карточке библиотеки: зелёная галочка — файл скачан, кружок прелоадера + полоса процента — идёт загрузка, кнопка загрузки — не скачана, при провале кнопка + иконка ошибки (тап — диалог с текстом из outputData работы; повторный клик по кнопке перезапускает загрузку и убирает ошибку); состояния — наблюдение за работами WorkManager (`DownloadManager.observeStates`), URL/размер загрузки хранятся в книге (миграция 2→3) для retry |
| 13 | Подключаемая читалка на локальной LLM | ✅ | `LlmProvider`/фабрики, RemoteLlmProvider (SSE) с тестами; LocalLlamaProvider + JNI-слой llama.cpp v1.2.0 (externalNativeBuild, ABI arm64/x86_64, pull-based стриминг, отмена, maxTokens); тесты на фейках `LlamaNative`. GPU-оффлоад и chat-template — отдельные работы |
| 14 | Платформа Android | ✅ | minSdk 26 / target 35, Compose |
| 15 | Kotlin + Go для поиска по базам | ✅ | Kotlin-модули + `catalog-go` (gomobile bind) |
| 16 | Читалка без нейронки легковесна; ИИ не грузится в память при выключении | ✅ | Флейвор `lite` без `ai:local-llama`; ленивая загрузка (`LocalLlamaProviderTest`: native не грузится до load()); unload при выключении (`AssistantViewModelTest`) |
| 17 | Код покрыт тестами | ✅ | Unit-тесты домена/парсеров/VM/Go; UI-тесты всех экранов на Robolectric (Compose, JVM внутри Docker-гейта); Room-тесты на настоящем SQLite (миграции + DAO); гейт Kover `test koverVerify` с per-module порогами (ratchet после этапа 9.6: итог ~76%) |
| 18 | Читалка: оглавление | ✅ | Кнопка в TopAppBar → ModalBottomSheet со списком глав; переход перезапускает пагинацию (`ReaderViewModelTest`) |
| 19 | Выделение текста с маркерами | ✅ | Долгий тап → слово (`wordRangeAt`: Unicode-буквы/цифры, на пунктуации — ближайшее слово); `SelectionOverlay` с перетаскиваемыми маркерами и панелью «Копировать/Заметка/Перевод»; тесты геометрии в VM |
| 20 | Заметки к книге | ✅ | `Note` + `NoteRepository` (Room v2, `MIGRATION_1_2`); иконка со счётчиком, NotesSheet с переходом к цитате, диалог из выделения; тесты репозитория/VM |
| 21 | Перевод выделенного текста | ✅ | LLM-стриминг (`translationPrompt`, целевой язык в настройках — дефолт ru); TranslationDialog с копированием; кнопка только при `aiEnabled`; провайдер ленивый, unload при выключении ИИ |
| 22 | Озвучка главы (TTS) | ✅ | Системный TextToSpeech + sherpa-onnx MMS-rus (только full, ADR 0004); `TtsSession` (очередь предложений), подсветка зачитываемого предложения, автоперелистывание, меню движков; тесты сплиттера/сессии/VM на фейк-синтезаторе |
| 23 | Читалка: тап-зоны и полноэкранный режим | ✅ | Единый жестовый детектор контента (`TapZones`: лево/право — листание, центр — скрыть шапку и футер с прогресс-баром внизу); на границе главы листание переходит в соседнюю (в конце — начало следующей, в начале — конец предыдущей), на границах книги — ничего; span-сноска приоритетнее зоны; долгий тап — выделение слова; фикс-форматы (PDF/DJVU) — те же зоны; тесты `TapZonesTest`, VM/UI |

## Этапы реализации (предложение)

1. ✅ Уточнить селекторы скрейперов по реальным страницам каталогов (+ фикстуры).
2. ✅ DownloadWorker: реальная загрузка (OkHttp, resume, прогресс, обновление Book.location).
3. ✅ PDF-рендер (встроенный PdfRenderer; PdfiumAndroid отклонён — см. ARCHITECTURE.md).
   DJVU отложен: DjVuLibre — GPL v2+, нужно решение по лицензии (ADR) + JNI-слой.
4. ✅ llama.cpp JNI для LocalLlamaProvider (externalNativeBuild; v1.2.0, ABI arm64/x86_64).
5. ✅ Точный hit-testing сносок по метрикам StaticLayout; разрыв блоков по словам.
6. ✅ Извлечение метаданных при импорте (название/авторы из OPF/FB2).
7. ✅ Настройки: выбор темы/шрифта/масштаба, управление источниками каталогов (базовые URL), флаг ИИ.
   Экран `feature/settings` (4-я вкладка): темы с превью (Omarchy + базовые), шрифт книги
   (основной — JetBrainsMono Nerd Font, OFL), масштаб 0.8–2.0; проводка типографики в
   читалку (пересоздание движков при смене шрифта — ADR 0001); overrides URL каталогов
   через `CatalogUrlApplier` → `Bind.Configure`; секция ИИ только во флейворе full.
8. ✅ Читалка: оглавление, выделение с маркерами, заметки к книге (Room v2), перевод
   выделенного текста через LLM, озвучка главы (системный TTS + sherpa-onnx MMS-rus
   во флейворе full — ADR 0004; `scripts/fetch-sherpa.sh`).
9. ✅ UI-тесты (Compose) и тесты Room; повышение гейта покрытия. Robolectric вместо
   эмулятора: UI-тесты всех экранов (читалка, библиотека, настройки, каталоги, ассистент)
   как JVM-тесты в существующем Docker-гейте; Room — миграция v1→v2 и BookDao на настоящем
   SQLite. Per-module пороги Kover от замеренного базиса (9.2), ratchet после UI-тестов
   (9.6). Тесты нашли и починили два бага вёрстки читалки (PageControls с нулевой высотой,
   гонка сброса позиций блоков — см. коммит 9.4).
10. ✅ Поиск по авторам (флибуста): в Go — опциональные интерфейсы `AuthorSearcher`/
    `AuthorBooksProvider` (type assertion в bind; zlibrary/libgen не трогаем), парсеры
    секции писателей выдачи и страницы `/a/<ID>` (основной список — поддерево формы
    POST, боковые блоки со ссылками на книги отбрасываются). В Kotlin — `CatalogAuthor`,
    методы порта `CatalogRepository`, в экране каталога режимы «Книги | Авторы» и
    drill-down книг автора с возвратом к выдаче.
