package dev.reader.core.domain.repo

import dev.reader.core.domain.model.ReaderSettings
import kotlinx.coroutines.flow.Flow

/** Настройки приложения (тема, шрифт, ИИ). */
interface SettingsRepository {
    val settings: Flow<ReaderSettings>

    suspend fun update(transform: (ReaderSettings) -> ReaderSettings)
}