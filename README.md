# Reader

Лёгкая читалка для Android с поддержкой EPUB/FB2/PDF/DJVU, всплывающих сносок,
поиска по онлайн-каталогам (Flibusta, Z-Library, Library Genesis) и подключаемого
ИИ-ассистента на локальной LLM.

## Ключевые возможности

- **Форматы**: EPUB, FB2 (рефлоу-движок собственной разработки), PDF (Pdfium), DJVU (DjVuLibre JNI — в реализации)
- **Сноски**: тап по ссылке на сноску открывает всплывающую подсказку, а не переводит в конец книги
- **Шрифты из коробки**: PT Serif, PT Sans, Literata, Rubik, JetBrains Mono (OFL) + импорт своих
- **Темы**: светлая, тёмная, сепия, бумага
- **Библиотека**: поиск, сортировка по авторам/названию/дате, импорт файлов через SAF
- **Каталоги**: поиск по flibusta.site / z-library.sk / libgen.ad (Go-слой), добавление книги в библиотеку и скачивание
- **ИИ-ассистент**: локальная llama.cpp (флейвор `full`) или удалённый OpenAI-совместимый эндпоинт; при выключенном ИИ ничего не загружается в память
- **Лёгкость**: флейвор `lite` не содержит нативного кода нейросети вовсе

## Сборка

Рекомендуемый способ — Docker (репроducible-окружение: JDK 17 + Go + Android SDK/NDK):

```sh
make docker-build   # APK в контейнере, цель build
make docker-test    # все тесты (Kotlin + Go) с гейтом покрытия
```

Локально (нужны JDK 17, Android SDK, Go + gomobile):

```sh
./scripts/fetch-fonts.sh        # шрифты «из коробки»
./gradlew assembleDebug         # lite-флейвор по умолчанию
./gradlew assembleFullDebug     # флейвор с локальной LLM
./gradlew testDebugUnitTest     # Kotlin unit-тесты
cd catalog-go && go test ./...  # Go-тесты скрейперов
```

## Структура

| Модуль | Назначение |
|---|---|
| `app` | Оболочка: DI, навигация, флейворы lite/full, таск gomobile bind |
| `core/domain` | Доменные модели и интерфейсы (чистый Kotlin) |
| `core/data` | Room, DataStore, WorkManager-загрузки |
| `core/designsystem` | Темы, шрифты, типографика |
| `feature/library` | Экран библиотеки |
| `feature/reader` | Пагинация, тап-резолвинг сносок, экран читалки |
| `feature/catalog` | Поиск по онлайн-каталогам |
| `feature/assistant` | ИИ-ассистент |
| `bookio/*` | Парсеры EPUB/FB2 и рендереры PDF/DJVU |
| `catalog-go` | Go-скрейперы каталогов (gomobile bind) |
| `ai/api`, `ai/local-llama` | Интерфейс LLM и локальный провайдер llama.cpp |

Подробнее: [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md), решения — в [docs/adr/](docs/adr/).

## Замечание

Проект интеграется с сторонними книжными каталогами на уровне технической
реализации поиска/скачивания; ответственность за использование сервиса —
на пользователе. Домены зеркал конфигурируемы (менятся владельцами сайтов).