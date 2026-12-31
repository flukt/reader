package dev.reader.app.catalog

import dev.reader.catalog.bind.Bind
import dev.reader.core.domain.model.BookFormat
import dev.reader.core.domain.model.CatalogAuthor
import dev.reader.core.domain.model.CatalogSearchResult
import dev.reader.core.domain.model.CatalogSource
import dev.reader.core.domain.model.DownloadLink
import dev.reader.core.domain.repo.CatalogRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Реализация [CatalogRepository] поверх Go-слоя (catalog-go, gomobile bind).
 * Go возвращает JSON-строки — здесь они маппятся в доменные модели.
 * Перед запросами применяются переопределения базовых URL из настроек
 * ([CatalogUrlApplier]).
 */
@Singleton
class GoCatalogBackend @Inject constructor(
    private val urlApplier: CatalogUrlApplier,
) : CatalogRepository {

    override suspend fun sources(): List<CatalogSource> = withContext(Dispatchers.IO) {
        val array = JSONArray(Bind.sources())
        (0 until array.length()).map { i ->
            val obj = array.getJSONObject(i)
            val id = obj.getString("id")
            CatalogSource(
                id = id,
                displayName = obj.optString("displayName", id),
                defaultBaseUrl = obj.optString("baseUrl", ""),
            )
        }
    }

    override suspend fun search(sourceId: String, query: String): List<CatalogSearchResult> =
        withContext(Dispatchers.IO) {
            urlApplier.applyIfNeeded()
            val array = JSONArray(Bind.search(sourceId, query))
            (0 until array.length()).map { i ->
                val obj = array.getJSONObject(i)
                CatalogSearchResult(
                    sourceId = obj.getString("source"),
                    externalId = obj.getString("id"),
                    title = obj.getString("title"),
                    author = obj.optString("author", ""),
                    format = parseFormat(obj.optString("format")),
                    sizeBytes = obj.optLong("size", 0L),
                )
            }
        }

    override suspend fun searchAuthors(sourceId: String, query: String): List<CatalogAuthor> =
        withContext(Dispatchers.IO) {
            urlApplier.applyIfNeeded()
            val array = JSONArray(Bind.searchAuthors(sourceId, query))
            (0 until array.length()).map { i ->
                val obj = array.getJSONObject(i)
                CatalogAuthor(
                    sourceId = obj.getString("source"),
                    externalId = obj.getString("id"),
                    name = obj.getString("name"),
                    bookCount = obj.optInt("bookCount", 0),
                )
            }
        }

    override suspend fun authorBooks(sourceId: String, authorId: String): List<CatalogSearchResult> =
        withContext(Dispatchers.IO) {
            urlApplier.applyIfNeeded()
            val array = JSONArray(Bind.authorBooks(sourceId, authorId))
            (0 until array.length()).map { i ->
                val obj = array.getJSONObject(i)
                CatalogSearchResult(
                    sourceId = obj.getString("source"),
                    externalId = obj.getString("id"),
                    title = obj.getString("title"),
                    author = obj.optString("author", ""),
                    format = parseFormat(obj.optString("format")),
                    sizeBytes = obj.optLong("size", 0L),
                )
            }
        }

    override suspend fun downloadLinks(sourceId: String, externalId: String): List<DownloadLink> =
        withContext(Dispatchers.IO) {
            urlApplier.applyIfNeeded()
            val array = JSONArray(Bind.downloadLinks(sourceId, externalId))
            (0 until array.length()).map { i ->
                val obj = array.getJSONObject(i)
                DownloadLink(
                    url = obj.getString("url"),
                    format = parseFormat(obj.optString("format")),
                    sizeBytes = obj.optLong("size", 0L),
                )
            }
        }

    private fun parseFormat(value: String?): BookFormat = when (value?.lowercase()) {
        "epub" -> BookFormat.EPUB
        "fb2" -> BookFormat.FB2
        "pdf" -> BookFormat.PDF
        "djvu", "djv" -> BookFormat.DJVU
        else -> BookFormat.UNKNOWN
    }
}