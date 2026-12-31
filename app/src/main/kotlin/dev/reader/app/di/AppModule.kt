package dev.reader.app.di

import android.content.Context
import android.net.Uri
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dev.reader.app.catalog.CatalogConfigurer
import dev.reader.app.catalog.GoCatalogBackend
import dev.reader.app.catalog.GoCatalogConfigurer
import dev.reader.app.fonts.AndroidBookTypefaceProvider
import dev.reader.app.loader.ContentUriCache
import dev.reader.app.loader.FileBookDocumentLoader
import dev.reader.app.loader.ParserMetadataExtractor
import dev.reader.bookio.api.loader.BookDocumentLoader
import dev.reader.bookio.api.parser.ParserRegistry
import dev.reader.bookio.api.render.CompositeFixedLayoutRendererFactory
import dev.reader.bookio.api.render.FixedLayoutRendererFactory
import dev.reader.bookio.djvu.DjvuFixedLayoutRendererFactory
import dev.reader.bookio.epub.EpubParser
import dev.reader.bookio.fb2.Fb2Parser
import dev.reader.bookio.pdf.PdfFixedLayoutRendererFactory
import dev.reader.core.data.download.WorkManagerDownloadManager
import dev.reader.core.data.repo.BookRepositoryImpl
import dev.reader.core.data.repo.NoteRepositoryImpl
import dev.reader.core.data.settings.DataStoreSettingsRepository
import dev.reader.core.domain.metadata.BookMetadataExtractor
import dev.reader.core.domain.repo.BookRepository
import dev.reader.core.domain.repo.CatalogRepository
import dev.reader.core.domain.repo.DownloadManager
import dev.reader.core.domain.repo.NoteRepository
import dev.reader.core.domain.repo.SettingsRepository
import dev.reader.core.domain.usecase.AddCatalogBookUseCase
import dev.reader.core.domain.usecase.ImportBookUseCase
import dev.reader.core.domain.usecase.StartDownloadUseCase
import dev.reader.feature.reader.BookTypefaceProvider
import dev.reader.feature.reader.pagination.PaginationEngine
import dev.reader.feature.reader.pagination.PaginationEngineFactory
import dev.reader.feature.reader.pagination.StaticLayoutTextMeasurer
import dev.reader.feature.reader.pagination.TapResolver
import dev.reader.feature.reader.pagination.TapResolverFactory
import javax.inject.Singleton

/** Привязка интерфейсов домена к реализациям. */
@Module
@InstallIn(SingletonComponent::class)
abstract class ReaderBindingsModule {

    @Binds
    abstract fun bindBookRepository(impl: BookRepositoryImpl): BookRepository

    @Binds
    abstract fun bindNoteRepository(impl: NoteRepositoryImpl): NoteRepository

    @Binds
    abstract fun bindSettingsRepository(impl: DataStoreSettingsRepository): SettingsRepository

    @Binds
    abstract fun bindDownloadManager(impl: WorkManagerDownloadManager): DownloadManager

    @Binds
    abstract fun bindCatalogRepository(impl: GoCatalogBackend): CatalogRepository

    @Binds
    abstract fun bindCatalogConfigurer(impl: GoCatalogConfigurer): CatalogConfigurer
}

/** Провайдеры компонентов, которые не строятся конструкторным внедрением. */
@Module
@InstallIn(SingletonComponent::class)
object AppProvidersModule {

    @Provides
    @Singleton
    fun parserRegistry(): ParserRegistry = ParserRegistry(listOf(EpubParser(), Fb2Parser()))
    // PDF/DJVU — фиксированные форматы: рендерятся постранично (FixedLayoutRenderer),
    // а не парсятся в DocumentModel.

    @Provides
    @Singleton
    fun contentUriCache(@ApplicationContext context: Context): ContentUriCache =
        ContentUriCache(context.cacheDir) { uri ->
            context.contentResolver.openInputStream(Uri.parse(uri))
                ?: throw IllegalStateException("Не удалось открыть книгу по URI: $uri")
        }

    @Provides
    @Singleton
    fun bookDocumentLoader(registry: ParserRegistry, contentUriCache: ContentUriCache): BookDocumentLoader =
        FileBookDocumentLoader(registry, contentUriCache)

    @Provides
    @Singleton
    fun bookMetadataExtractor(registry: ParserRegistry, contentUriCache: ContentUriCache): BookMetadataExtractor =
        ParserMetadataExtractor(registry, contentUriCache)

    /**
     * Фабрика рендереров фиксированных форматов: PDF — встроенный PdfRenderer;
     * DJVU — заглушка с понятной ошибкой (DjVuLibre — GPL, решение отложено в ADR).
     */
    @Provides
    @Singleton
    fun fixedLayoutRendererFactory(@ApplicationContext context: Context): FixedLayoutRendererFactory =
        CompositeFixedLayoutRendererFactory(
            listOf(
                PdfFixedLayoutRendererFactory(context),
                DjvuFixedLayoutRendererFactory(),
            ),
        )

    // Движок пагинации и резолвер тапов создаются фабриками с typeface из настроек:
    // измеритель обязан использовать тот же шрифт, что и Compose-рендер (ADR 0001).
    @Provides
    @Singleton
    fun paginationEngineFactory(): PaginationEngineFactory =
        PaginationEngineFactory { typeface -> PaginationEngine(StaticLayoutTextMeasurer(typeface)) }

    @Provides
    @Singleton
    fun tapResolverFactory(): TapResolverFactory =
        TapResolverFactory { typeface -> TapResolver(StaticLayoutTextMeasurer(typeface)) }

    @Provides
    @Singleton
    fun bookTypefaceProvider(@ApplicationContext context: Context): BookTypefaceProvider =
        AndroidBookTypefaceProvider(context)

    @Provides
    @Singleton
    fun addCatalogBookUseCase(
        catalogRepository: CatalogRepository,
        bookRepository: BookRepository,
        downloadManager: DownloadManager,
    ): AddCatalogBookUseCase = AddCatalogBookUseCase(catalogRepository, bookRepository, downloadManager)

    @Provides
    @Singleton
    fun importBookUseCase(
        bookRepository: BookRepository,
        metadataExtractor: BookMetadataExtractor,
    ): ImportBookUseCase = ImportBookUseCase(bookRepository, metadataExtractor)

    @Provides
    @Singleton
    fun startDownloadUseCase(
        bookRepository: BookRepository,
        downloadManager: DownloadManager,
    ): StartDownloadUseCase = StartDownloadUseCase(bookRepository, downloadManager)
}