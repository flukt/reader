package dev.reader.app.catalog

import dev.reader.core.domain.repo.SettingsRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Применение переопределений базовых URL каталогов из настроек в Go-слой.
 *
 * Применение — ленивое: перед каждым запросом к каталогу ([applyIfNeeded])
 * сверяется снимок overrides с уже применённым; без изменений — no-op. Это покрывает
 * и старт приложения (первый поиск), и изменение URL в настройках (следующий запрос).
 */
@Singleton
class CatalogUrlApplier @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val configurer: CatalogConfigurer,
) {

    private val mutex = Mutex()
    private var applied: Map<String, String> = emptyMap()

    /** Применяет изменённые overrides; повторный вызов без изменений — no-op. */
    suspend fun applyIfNeeded() {
        mutex.withLock {
            val current = settingsRepository.settings.first().catalogBaseUrls
            if (current == applied) return@withLock
            // Изменённые/новые ключи — применить; удалённые — сбросить к дефолту источника.
            (current.keys + applied.keys).forEach { sourceId ->
                if (current[sourceId] != applied[sourceId]) {
                    configurer.configure(sourceId, current[sourceId].orEmpty())
                }
            }
            applied = current
        }
    }
}