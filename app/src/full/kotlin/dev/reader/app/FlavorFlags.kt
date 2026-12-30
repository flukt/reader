package dev.reader.app

/**
 * Флейвор-специфичные возможности приложения (source set full).
 * [aiAvailable] — секция «ИИ» в настройках доступна (локальная llama.cpp + удалённый эндпоинт).
 */
object FlavorFlags {
    val aiAvailable: Boolean = true
}