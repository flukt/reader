// Package registry — реестр источников каталогов и их адаптеров.
package registry

import (
	"context"
	"fmt"
	"sort"
	"sync"

	"dev.reader/catalog/internal/flibusta"
	"dev.reader/catalog/internal/libgen"
	"dev.reader/catalog/internal/model"
	"dev.reader/catalog/internal/zlibrary"
)

// Adapter — интерфейс адаптера конкретного сайта-каталога.
type Adapter interface {
	ID() string
	DisplayName() string
	DefaultBaseURL() string
	Search(ctx context.Context, baseURL, query string) ([]model.Book, error)
	DownloadLinks(ctx context.Context, baseURL, id string) ([]model.DownloadLink, error)
}

// AuthorSearcher — опциональная возможность адаптера: поиск по авторам.
// Реализуется не всеми источниками (поиск по авторам есть у Flibusta);
// вызывающая сторона проверяет через type assertion.
type AuthorSearcher interface {
	SearchAuthors(ctx context.Context, baseURL, query string) ([]model.Author, error)
}

// AuthorBooksProvider — опциональная возможность адаптера: список книг автора.
// Парный к [AuthorSearcher]; идентификатор автора — путь вида /a/<ID> или просто <ID>.
type AuthorBooksProvider interface {
	AuthorBooks(ctx context.Context, baseURL, authorID string) ([]model.Book, error)
}

// SourceInfo — описание источника для Kotlin-стороны.
type SourceInfo struct {
	ID          string `json:"id"`
	DisplayName string `json:"displayName"`
	BaseURL     string `json:"baseUrl"`
}

var (
	mu       sync.RWMutex
	adapters = map[string]Adapter{}
	// overrides — пользовательские базовые URL (домены зеркал меняются).
	overrides = map[string]string{}
)

func init() {
	for _, a := range []Adapter{flibusta.New(), zlibrary.New(), libgen.New()} {
		adapters[a.ID()] = a
	}
}

// Get возвращает адаптер по идентификатору источника.
func Get(id string) (Adapter, error) {
	mu.RLock()
	defer mu.RUnlock()
	a, ok := adapters[id]
	if !ok {
		return nil, fmt.Errorf("unknown catalog source: %q", id)
	}
	return a, nil
}

// Sources возвращает список источников (отсортированный по ID) с учётом overrides.
func Sources() []SourceInfo {
	mu.RLock()
	defer mu.RUnlock()
	ids := make([]string, 0, len(adapters))
	for id := range adapters {
		ids = append(ids, id)
	}
	sort.Strings(ids)

	out := make([]SourceInfo, 0, len(ids))
	for _, id := range ids {
		a := adapters[id]
		base := a.DefaultBaseURL()
		if ov, ok := overrides[id]; ok && ov != "" {
			base = ov
		}
		out = append(out, SourceInfo{ID: id, DisplayName: a.DisplayName(), BaseURL: base})
	}
	return out
}

// BaseURL возвращает активный базовый URL источника (override или default).
func BaseURL(id string) (string, error) {
	a, err := Get(id)
	if err != nil {
		return "", err
	}
	mu.RLock()
	defer mu.RUnlock()
	if ov, ok := overrides[id]; ok && ov != "" {
		return ov, nil
	}
	return a.DefaultBaseURL(), nil
}

// SetBaseURL переопределяет базовый URL источника; пустая строка сбрасывает к значению по умолчанию.
func SetBaseURL(id, baseURL string) error {
	if _, err := Get(id); err != nil {
		return err
	}
	mu.Lock()
	defer mu.Unlock()
	if baseURL == "" {
		delete(overrides, id)
	} else {
		overrides[id] = baseURL
	}
	return nil
}
