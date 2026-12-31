cmake_minimum_required(VERSION 3.22.1)
project(reader_llama CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
# Статические ggml/llama линкуются в наш shared .so — нужен PIC у всех целей.
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

# ccache: включается только если задан READER_NATIVE_CCACHE (Docker-сборка)
# и бинарь найден; локальные сборки работают без него.
find_program(CCACHE_PROGRAM ccache)
if (CCACHE_PROGRAM AND DEFINED ENV{READER_NATIVE_CCACHE})
    set(CMAKE_C_COMPILER_LAUNCHER "${CCACHE_PROGRAM}")
    set(CMAKE_CXX_COMPILER_LAUNCHER "${CCACHE_PROGRAM}")
endif()

# Каталог скачивания/распаковки FetchContent. В Docker подключён cache-mount
# (READER_FETCHCONTENT_DIR) — 41-МБ тарболл не перекачивается при каждой пересборке.
# Каталоги разделены по ABI: Gradle конфигурирует CMake параллельно
# (org.gradle.parallel=true), общий каталог дал бы гонку stamp-файлов.
if (DEFINED ENV{READER_FETCHCONTENT_DIR} AND DEFINED ANDROID_ABI)
    set(FETCHCONTENT_BASE_DIR "$ENV{READER_FETCHCONTENT_DIR}/${ANDROID_ABI}")
endif()

# llama.cpp v1.2.0 (MIT) — пин по тегу + SHA256 архива исходников.
# Скачивается при первой конфигурации CMake (нужна сеть; как fetch-fonts.sh).
include(FetchContent)
FetchContent_Declare(
    llamacpp
    URL https://github.com/ggml-org/llama.cpp/archive/refs/tags/v1.2.0.tar.gz
    URL_HASH SHA256=37b7738ab4410424bc0534720c39b9cfd0157f2ee99f971b2428f512c386f895
)

# Статические библиотеки внутри libreader_llama.so (один .so в APK, без упаковки
# отдельных libggml.so/libllama.so). Опции — минимальная сборка без tools/tests.
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_IS_DEV OFF CACHE BOOL "" FORCE)   # релизный тег — не dev-сборка
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)          # libomp.so не упаковывается в APK на Android
FetchContent_MakeAvailable(llamacpp)

add_library(reader_llama SHARED reader_llama_jni.cpp)
# llama публично линкует ggml — транзитивно подтянется автоматически.
target_link_libraries(reader_llama PRIVATE llama)

# 16 KB страницы памяти (Android 15+): выравнивание ELF-сегментов libreader_llama.so
# до 16384 байт. NDK r27 по умолчанию выравнивает до 4096 — флаг задаём явно,
# иначе система показывает предупреждение о несовместимости.
target_link_options(reader_llama PRIVATE -Wl,-z,max-page-size=16384)