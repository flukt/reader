# AGENTS.md — инструкции для агентов-разработчиков

Проект: **Reader** — Android-читалка (Kotlin + Compose) с Go-слоем поиска по каталогам.
Читай этот файл перед любой правкой кода. Архитектура: `docs/ARCHITECTURE.md`,
решения и их обоснования: `docs/adr/`, чек-лист требований: `docs/REQUIREMENTS.md`.

## Карта модулей

```
app                  — оболочка: Hilt DI, навигация, флейворы lite/full, таск :app:gomobileBind
core/domain          — ЧИСТЫЙ Kotlin: модели, интерфейсы репозиториев, use cases. Без Android!
core/data            — Room, DataStore, WorkManager (реализации доменных интерфейсов)
core/designsystem    — темы (light/dark/sepia/paper), шрифты, типографика
feature/library      — экран библиотеки (поиск, сортировка, SAF-импорт)
feature/reader       — пагинация (PaginationEngine), тап-резолвинг (TapResolver), попап сносок
feature/catalog      — UI поиска по каталогам
feature/assistant    — UI ИИ-ассистента
bookio/api           — DocumentModel, BookParser, FixedLayoutRenderer, BookDocumentLoader
bookio/epub|fb2      — парсеры рефлоу-форматов (Jsoup)
bookio/pdf           — рендерер PDF на встроенном android.graphics.pdf.PdfRenderer
bookio/djvu          — отложен по лицензии (DjVuLibre GPL v2+); понятная ошибка при открытии
catalog-go           — Go-модуль: скрейперы flibusta/zlibrary/libgen + пакет bind (gomobile)
ai/api               — LlmProvider/LlmProviderFactory, RemoteLlmProvider (OpenAI-compatible SSE)
ai/tts-api           — порты синтеза речи: SpeechSynthesizer/UtteranceListener/SpeechSynthesizerFactory
ai/local-llama       — LocalLlamaProvider + JNI llama.cpp v1.2.0 (externalNativeBuild;
                       подключается ТОЛЬКО во флейвор full; ABI arm64-v8a/x86_64)
ai/sherpa-tts        — локальный синтез речи sherpa-onnx v2.0.4 (готовые .so + вендоренный Tts.kt,
                       модель MMS-rus CC-BY-NC из scripts/fetch-sherpa.sh; ТОЛЬКО флейвор full)
```

## Команды

```sh
# Сборка (lite по умолчанию)
./gradlew assembleDebug
./gradlew assembleFullDebug

# Тесты
./gradlew testDebugUnitTest            # Kotlin unit-тесты всех модулей
./gradlew test koverVerify             # + гейт покрытия Kover (per-module минимумы, ratchet)
cd catalog-go && go test ./...         # Go-тесты
cd catalog-go && go vet ./...          # линтер Go

# Docker (рекомендуется: JDK+Go+Android SDK внутри)
make docker-build
make docker-test

# Быстрый прогон гейта в готовом образе reader/build с кэшами (без пересборки образа):
docker run --rm --network=host --memory=4g \
  -v "$PWD:/src" \
  -v "$HOME/.cache/reader-gradle:/root/.gradle" \
  -v "$HOME/.cache/reader-robolectric:/root/.m2" \
  -v "$HOME/.cache/reader-fetchcontent:/tmp/reader-fetchcontent" \
  -w /src reader/build \
  ./gradlew --no-daemon --max-workers=2 --no-parallel test koverVerify

# Шрифты из коробки
./scripts/fetch-fonts.sh

# Нативные .so sherpa-onnx + модель TTS MMS-rus (для флейвора full)
./scripts/fetch-sherpa.sh

# Проверка нативных библиотек APK на совместимость со 16 КБ страницами памяти
./scripts/check-16kb.sh [пути к .apk]   # без аргументов — все APK в app/build/outputs/apk
```

**16 KB страницы памяти (Android 15+, требование Google Play с ноября 2025).**
Сборки должны выравнивать ELF-сегменты нативных .so до 16384 байт; флаги закреплены
в сборочной конфигурации — не убирай их:
- `libgojni.so` (gomobile): `-ldflags=-extldflags=-Wl,-z,max-page-size=16384`
  в таске `gomobileBind` (`app/build.gradle.kts`);
- `libreader_llama.so` (llama.cpp JNI): `target_link_options(... -Wl,-z,max-page-size=16384)`
  в `ai/local-llama/src/main/cpp/CMakeLists.txt`.
Готовые .so sherpa-onnx/onnxruntime и AndroidX-библиотеки (graphics-path, datastore)
уже выровнены вендорами. Выравнивание записей .so внутри APK (zipalign -P 16) делает AGP.
Проверка после сборки: `./scripts/check-16kb.sh` (разбор ELF-заголовков на python3,
NDK не нужен).

UI-тесты Compose и тесты Room — на **Robolectric** (JVM), внутри того же Docker-гейта:
эмулятор не нужен. Экраны рендерятся через `createComposeRule()` с реальным ViewModel
на фейках; `testReleaseUnitTest` в UI-модулях отключён (дублирует debug). Robolectric
скачивает android-all jar (~150 МБ) в `~/.m2` при первом прогоне — для группы
`org.robolectric` в `settings.gradle.kts` подключено зеркало Google Maven Central
(central отдаёт 429 на большие jar-и); не удаляй его.

Локальная сборка требует JDK 17, Android SDK (ANDROID_HOME), Go 1.26+ и gomobile
(`go install golang.org/x/mobile/cmd/gomobile@v0.0.0-20261210021432-8278c22f72ca && gomobile init`;
версия закреплена в Dockerfile и catalog-go/go.mod). Нативный слой `ai:local-llama`
дополнительно требует NDK 27.0.12077973 и CMake 3.22.1
(`sdkmanager "ndk;27.0.12077973" "cmake;3.22.1"`): таск `assembleDebug` собирает все флейворы
debug, включая full с JNI-компиляцией llama.cpp. Сам llama.cpp v1.2.0 скачивается CMake
FetchContent при первой конфигурации (нужна сеть; пин по тегу + SHA256 в CMakeLists.txt).
Таск `:app:gomobileBind` собирает AAR каталогов в `app/libs/reader-catalog.aar`
(Java-пакет `dev.reader.catalog.bind`, класс `Bind`, методы со строчной первой буквы:
`sources()`, `search()`, `downloadLinks()` — так gobind маппит Go-имена). Модуль
`ai:sherpa-tts` NDK не требует (нативные .so берутся готовыми из релиза), но для
сборки full нужен запуск `./scripts/fetch-sherpa.sh` (~160 МБ: .so + модель MMS-rus);
без него full собирается, а движок sherpa просто не появляется в меню озвучки.

## Конвенции

- Пакеты: `dev.reader.<модуль>`; namespace Android-модулей совпадают с пакетами.
- UI только на Compose (Material 3); экраны — `@Composable` функции + ViewModel (MVVM, StateFlow).
- Доменный слой (`core/domain`) не имеет Android-зависимостей — сохраняй это.
- Go-код: только stdlib + `golang.org/x/net/html` (gomobile не поддерживает cgo).
- Скрипты и комментарии в коде — на русском; идентификаторы — на английском.
- Минимальный SDK 26, compileSdk/targetSdk 35, Java/Kotlin target 17.

## Правила для кода

1. **Тесты обязательны.** Любая нетривиальная логика покрыта unit-тестами:
   Kotlin — JUnit4 + Turbine + coroutines-test (фейки вместо моков, где возможно);
   Go — table-driven тесты с httptest и HTML-фикстурами. Гейт покрытия — Kover.
2. **Лёгкость lite-сборки.** Не добавляй в `app` (main source set) зависимостей от
   `ai/local-llama` и JNI-кода: он доступен только через `fullImplementation`
   и flavor-специфичные source sets (`app/src/lite`, `app/src/full`).
3. **Память ИИ.** Провайдер LLM создаётся только при `aiEnabled=true`; конструктор
   провайдера не должен грузить native-библиотеку (только `load()`).
4. **Сноски — попап, не переход.** Тап по span со `footnoteId` открывает
   `FootnotePopup`; не меняй это поведение на навигацию.
5. **Лицензии.** Разрешены: Apache 2.0, MIT, BSD, LGPL (динамическая линковка), OFL.
   AGPL-код (например, MuPDF) — запрещён без отдельного решения в ADR.
6. Селекторы скрейперов каталогов помечены TODO «уточнить по фикстурам реальных
   страниц» — не выдавливай их «улучшениями» без проверки на живых сайтах.

## Ревью-чеклист (для агента reviewer)

- Границы модулей соблюдены (domain чист, features не зависят друг от друга).
- Нет утечек памяти ИИ при выключенном флаге; lite-сборка без JNI.
- Тесты есть и они детерминированные (никаких `Thread.sleep` в тестах).
- Лицензии зависимостей допустимы.
- Ошибки каталогов/сети обрабатываются и показываются пользователю, а не роняют приложение.