package dev.reader.app.di

import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dev.reader.app.catalog.GoCatalogBackend
import dev.reader.app.loader.FileBookDocumentLoader
import dev.reader.bookio.api.loader.BookDocumentLoader
import dev.reader.bookio.api.parser.ParserRegistry
import dev.reader.bookio.epub.EpubParser
import dev.reader.bookio.fb2.Fb2Parser
import dev.reader.core.data.download.WorkManagerDownloadManager
import dev.reader.core.data.repo.BookRepositoryImpl
import dev.reader.core.data.settings.DataStoreSettingsRepository
import dev.reader.core.domain.repo.BookRepository
import dev.reader.core.domain.repo.CatalogRepository
import dev.reader.core.domain.repo.DownloadManager
import dev.reader.core.domain.repo.SettingsRepository
import dev.reader.core.domain.usecase.AddCatalogBookUseCase
import dev.reader.core.domain.usecase.ImportBookUseCase
import dev.reader.feature.reader.pagination.PaginationEngine
import dev.reader.feature.reader.pagination.StaticLayoutTextMeasurer
import dev.reader.feature.reader.pagination.TapResolver
import javax.inject.Singleton

/** Привязка интерфейсов домена к реализациям. */
@Module
@InstallIn(SingletonComponent::class)
abstract class ReaderBindingsModule {

    @Binds
    abstract fun bindBookRepository(impl: BookRepositoryImpl): BookRepository

    @Binds
    abstract fun bindSettingsRepository(impl: DataStoreSettingsRepository): SettingsRepository

    @Binds
    abstract fun bindDownloadManager(impl: WorkManagerDownloadManager): DownloadManager

    @Binds
    abstract fun bindCatalogRepository(impl: GoCatalogBackend): CatalogRepository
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
    fun bookDocumentLoader(registry: ParserRegistry): BookDocumentLoader =
        FileBookDocumentLoader(registry)

    @Provides
    @Singleton
    fun paginationEngine(): PaginationEngine = PaginationEngine(StaticLayoutTextMeasurer())

    @Provides
    @Singleton
    fun tapResolver(): TapResolver = TapResolver()

    @Provides
    @Singleton
    fun addCatalogBookUseCase(
        catalogRepository: CatalogRepository,
        bookRepository: BookRepository,
        downloadManager: DownloadManager,
    ): AddCatalogBookUseCase = AddCatalogBookUseCase(catalogRepository, bookRepository, downloadManager)

    @Provides
    @Singleton
    fun importBookUseCase(bookRepository: BookRepository): ImportBookUseCase =
        ImportBookUseCase(bookRepository)
}