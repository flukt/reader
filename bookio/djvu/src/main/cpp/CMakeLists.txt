# TODO(реализация): нативная JNI-обёртка над DjVuLibre.
# Подключается через android.externalNativeBuild в build.gradle.kts модуля bookio:djvu.
#
# cmake_minimum_required(VERSION 3.22.1)
# project(reader_djvu)
# add_library(reader_djvu SHARED cpp/djvu_jni.cpp)
# target_link_libraries(reader_djvu android djvulibre)