// Package bind — экспортируемый API каталогов для Android (gomobile bind).
//
// Данные возвращаются JSON-строками: это устойчиво к особенностям маппинга
// типов gomobile и упрощает эволюцию схемы (см. docs/adr/0002-go-integration.md).
// Kotlin-сторона парсит JSON в доменные модели core:domain.
package bind

import (
	"context"
	"encoding/json"
	"fmt"
	"time"

	"dev.reader/catalog/internal/model"
	"dev.reader/catalog/internal/registry"
)

const searchTimeout = 30 * time.Second

// Sources возвращает список источников каталогов в виде JSON:
// [{"id":"flibusta","displayName":"Flibusta","baseUrl":"https://flibusta.site"}, ...]
func Sources() (string, error) {
	data, err := json.Marshal(registry.Sources())
	if err != nil {
		return "", fmt.Errorf("bind: marshal sources: %w", err)
	}
	return string(data), nil
}

// Configure переопределяет базовый URL источника (зеркала/смена доменов).
// Пустая baseURL сбрасывает значение по умолчанию.
func Configure(sourceID, baseURL string) error {
	if err := registry.SetBaseURL(sourceID, baseURL); err != nil {
		return fmt.Errorf("bind: configure %q: %w", sourceID, err)
	}
	return nil
}

// Search выполняет поиск в указанном источнике и возвращает JSON-массив результатов:
// [{"source":"flibusta","id":"...","title":"...","author":"...","format":"fb2","size":524288}, ...]
func Search(sourceID, query string) (string, error) {
	baseURL, err := registry.BaseURL(sourceID)
	if err != nil {
		return "", err
	}
	adapter, err := registry.Get(sourceID)
	if err != nil {
		return "", err
	}

	ctx, cancel := context.WithTimeout(context.Background(), searchTimeout)
	defer cancel()

	books, err := adapter.Search(ctx, baseURL, query)
	if err != nil {
		return "", fmt.Errorf("bind: search %q: %w", sourceID, err)
	}

	out := make([]searchResultJSON, 0, len(books))
	for _, b := range books {
		out = append(out, searchResultJSON{
			Source: sourceID,
			ID:     b.ID,
			Title:  b.Title,
			Author: b.Author,
			Format: b.Format,
			Size:   b.Size,
		})
	}
	data, err := json.Marshal(out)
	if err != nil {
		return "", fmt.Errorf("bind: marshal search results: %w", err)
	}
	return string(data), nil
}

// SearchAuthors выполняет поиск по авторам в источнике (возможность есть не у всех
// источников — см. registry.AuthorSearcher) и возвращает JSON-массив:
// [{"source":"flibusta","id":"6759","name":"...","bookCount":3}, ...]
func SearchAuthors(sourceID, query string) (string, error) {
	baseURL, err := registry.BaseURL(sourceID)
	if err != nil {
		return "", err
	}
	adapter, err := registry.Get(sourceID)
	if err != nil {
		return "", err
	}
	searcher, ok := adapter.(registry.AuthorSearcher)
	if !ok {
		return "", fmt.Errorf("bind: источник %q: поиск по авторам не поддерживается", sourceID)
	}

	ctx, cancel := context.WithTimeout(context.Background(), searchTimeout)
	defer cancel()

	authors, err := searcher.SearchAuthors(ctx, baseURL, query)
	if err != nil {
		return "", fmt.Errorf("bind: search authors %q: %w", sourceID, err)
	}

	out := make([]authorJSON, 0, len(authors))
	for _, a := range authors {
		out = append(out, authorJSON{Source: sourceID, ID: a.ID, Name: a.Name, BookCount: a.BookCount})
	}
	data, err := json.Marshal(out)
	if err != nil {
		return "", fmt.Errorf("bind: marshal search authors: %w", err)
	}
	return string(data), nil
}

// AuthorBooks возвращает JSON-массив книг автора (парный к SearchAuthors; схема
// результатов совпадает с Search): [{"source":"flibusta","id":"/b/812473",...}, ...]
func AuthorBooks(sourceID, authorID string) (string, error) {
	baseURL, err := registry.BaseURL(sourceID)
	if err != nil {
		return "", err
	}
	adapter, err := registry.Get(sourceID)
	if err != nil {
		return "", err
	}
	provider, ok := adapter.(registry.AuthorBooksProvider)
	if !ok {
		return "", fmt.Errorf("bind: источник %q: список книг автора не поддерживается", sourceID)
	}

	ctx, cancel := context.WithTimeout(context.Background(), searchTimeout)
	defer cancel()

	books, err := provider.AuthorBooks(ctx, baseURL, authorID)
	if err != nil {
		return "", fmt.Errorf("bind: author books %q: %w", sourceID, err)
	}

	out := make([]searchResultJSON, 0, len(books))
	for _, b := range books {
		out = append(out, searchResultJSON{
			Source: sourceID,
			ID:     b.ID,
			Title:  b.Title,
			Author: b.Author,
			Format: b.Format,
			Size:   b.Size,
		})
	}
	data, err := json.Marshal(out)
	if err != nil {
		return "", fmt.Errorf("bind: marshal author books: %w", err)
	}
	return string(data), nil
}

// DownloadLinks возвращает JSON-массив ссылок скачивания для книги:
// [{"url":"...","format":"fb2","size":524288}, ...]
func DownloadLinks(sourceID, id string) (string, error) {
	baseURL, err := registry.BaseURL(sourceID)
	if err != nil {
		return "", err
	}
	adapter, err := registry.Get(sourceID)
	if err != nil {
		return "", err
	}

	ctx, cancel := context.WithTimeout(context.Background(), searchTimeout)
	defer cancel()

	links, err := adapter.DownloadLinks(ctx, baseURL, id)
	if err != nil {
		return "", fmt.Errorf("bind: download links %q/%q: %w", sourceID, id, err)
	}

	out := make([]downloadLinkJSON, 0, len(links))
	for _, l := range links {
		out = append(out, downloadLinkJSON{URL: l.URL, Format: l.Format, Size: l.Size})
	}
	data, err := json.Marshal(out)
	if err != nil {
		return "", fmt.Errorf("bind: marshal download links: %w", err)
	}
	return string(data), nil
}

// searchResultJSON — зеркало dev.reader.core.domain.model.CatalogSearchResult.
type searchResultJSON struct {
	Source string `json:"source"`
	ID     string `json:"id"`
	Title  string `json:"title"`
	Author string `json:"author"`
	Format string `json:"format"`
	Size   int64  `json:"size"`
}

// downloadLinkJSON — зеркало dev.reader.core.domain.model.DownloadLink.
type downloadLinkJSON struct {
	URL    string `json:"url"`
	Format string `json:"format"`
	Size   int64  `json:"size"`
}

// authorJSON — зеркало dev.reader.core.domain.model.CatalogAuthor.
type authorJSON struct {
	Source    string `json:"source"`
	ID        string `json:"id"`
	Name      string `json:"name"`
	BookCount int    `json:"bookCount"`
}

// compile-time проверка, что model используется (иначе линтеры ругаются на пустую зависимость).
var _ = model.Book{}
