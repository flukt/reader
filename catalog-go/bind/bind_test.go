package bind

import (
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
)

// Фикстуры повторяют живую разметку flibusta.site (см. internal/flibusta/testdata/):
// поиск — /booksearch?ask=..., список книг — <ul><li> со ссылками /b/<ID>;
// страница книги — <span style=size> и ссылки /b/<ID>/<format>.
const flibustaSearchFixture = `
<html><body>
<ul>
<li><a href="/a/456">Пушкин А.С.</a> (2 книги)</li>
</ul>
<h3> Найденные книги (1 - 2 из 2):</h3>
<ul>
<li><a href="/b/123">«Капитанская дочка»</a> - <a href="/a/456">Пушкин А.С.</a></li>
<li><a href="/b/789">«Война и мир»</a> - <a href="/a/101">Толстой Л.Н.</a></li>
</ul>
</body></html>`

const flibustaBookFixture = `
<html><body>
<div>«Капитанская дочка» <span style=size>512K, 256 с.</span> <a href="/b/123/read">(читать)</a> скачать: <a href="/b/123/fb2">(fb2)</a> - <a href="/b/123/epub">(epub)</a></div>
</body></html>`

// Страница автора: имя в <title>, список книг внутри формы POST /a/<ID>.
const flibustaAuthorFixture = `
<html><head><title>Пушкин А.С. | Флибуста</title></head><body>
<form method="POST" action="/a/456"><br>
- 1. <a href="/b/123">«Капитанская дочка»</a> <span style=size>512K, 256 с.</span> <a href="/b/123/read">(читать)</a> скачать: <a href="/b/123/fb2">(fb2)</a> - <a href="/b/123/epub">(epub)</a>
<br>
- 2. <a href="/b/789">«Пиковая дама»</a> <span style=size>300K, 100 с.</span> <a href="/b/789/read">(читать)</a> скачать: <a href="/b/789/fb2">(fb2)</a>
<br>
</form>
<!-- Боковой блок: ссылка на книгу вне формы — должна быть отброшена. -->
<div class="block"><h2 class="title">Впечатления</h2><ul><li><a href="/b/999">Чужая книга</a> (рецензия)</li></ul></div>
</body></html>`

func newTestServer() *httptest.Server {
	return httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		switch {
		case r.URL.Path == "/booksearch":
			_, _ = w.Write([]byte(flibustaSearchFixture))
		case strings.HasPrefix(r.URL.Path, "/a/"):
			_, _ = w.Write([]byte(flibustaAuthorFixture))
		case strings.HasPrefix(r.URL.Path, "/b/"):
			_, _ = w.Write([]byte(flibustaBookFixture))
		default:
			w.WriteHeader(http.StatusNotFound)
		}
	}))
}

func TestSourcesJSON(t *testing.T) {
	out, err := Sources()
	if err != nil {
		t.Fatalf("unexpected error: %v", err)
	}
	var sources []struct {
		ID          string `json:"id"`
		DisplayName string `json:"displayName"`
		BaseURL     string `json:"baseUrl"`
	}
	if err := json.Unmarshal([]byte(out), &sources); err != nil {
		t.Fatalf("invalid JSON: %v (out=%s)", err, out)
	}
	ids := map[string]string{}
	for _, s := range sources {
		ids[s.ID] = s.BaseURL
	}
	for _, want := range []string{"flibusta", "zlibrary", "libgen"} {
		if _, ok := ids[want]; !ok {
			t.Errorf("source %q missing in %v", want, ids)
		}
	}
	if ids["flibusta"] != "https://flibusta.site" {
		t.Errorf("flibusta baseUrl = %q", ids["flibusta"])
	}
}

func TestSearchEndToEnd(t *testing.T) {
	srv := newTestServer()
	defer srv.Close()

	if err := Configure("flibusta", srv.URL); err != nil {
		t.Fatalf("configure: %v", err)
	}
	defer func() { _ = Configure("flibusta", "") }() // сброс override

	out, err := Search("flibusta", "пушкин")
	if err != nil {
		t.Fatalf("unexpected error: %v", err)
	}
	var results []struct {
		Source string `json:"source"`
		ID     string `json:"id"`
		Title  string `json:"title"`
		Author string `json:"author"`
		Format string `json:"format"`
		Size   int64  `json:"size"`
	}
	if err := json.Unmarshal([]byte(out), &results); err != nil {
		t.Fatalf("invalid JSON: %v (out=%s)", err, out)
	}
	if len(results) != 2 {
		t.Fatalf("expected 2 results, got %d", len(results))
	}
	got := results[0]
	// Формат и размер в выдаче поиска flibusta не показываются — уточняются на странице книги.
	if got.Source != "flibusta" || got.ID != "/b/123" || got.Title != "«Капитанская дочка»" ||
		got.Author != "Пушкин А.С." || got.Format != "" || got.Size != 0 {
		t.Errorf("unexpected result: %+v", got)
	}
	if results[1].ID != "/b/789" || results[1].Title != "«Война и мир»" {
		t.Errorf("unexpected second result: %+v", results[1])
	}
}

func TestDownloadLinksEndToEnd(t *testing.T) {
	srv := newTestServer()
	defer srv.Close()

	if err := Configure("flibusta", srv.URL); err != nil {
		t.Fatalf("configure: %v", err)
	}
	defer func() { _ = Configure("flibusta", "") }()

	out, err := DownloadLinks("flibusta", "/b/123")
	if err != nil {
		t.Fatalf("unexpected error: %v", err)
	}
	var links []struct {
		URL    string `json:"url"`
		Format string `json:"format"`
		Size   int64  `json:"size"`
	}
	if err := json.Unmarshal([]byte(out), &links); err != nil {
		t.Fatalf("invalid JSON: %v (out=%s)", err, out)
	}
	// /b/123/read пропускается; остаются fb2 и epub.
	if len(links) != 2 {
		t.Fatalf("expected 2 links, got %d: %+v", len(links), links)
	}
	if !strings.HasPrefix(links[0].URL, srv.URL) || links[0].Format != "fb2" || links[0].Size != 512*1024 {
		t.Errorf("unexpected link: %+v", links[0])
	}
	if links[1].Format != "epub" {
		t.Errorf("unexpected second link: %+v", links[1])
	}
}

func TestSearchAuthorsEndToEnd(t *testing.T) {
	srv := newTestServer()
	defer srv.Close()

	if err := Configure("flibusta", srv.URL); err != nil {
		t.Fatalf("configure: %v", err)
	}
	defer func() { _ = Configure("flibusta", "") }() // сброс override

	out, err := SearchAuthors("flibusta", "пушкин")
	if err != nil {
		t.Fatalf("unexpected error: %v", err)
	}
	var authors []struct {
		Source    string `json:"source"`
		ID        string `json:"id"`
		Name      string `json:"name"`
		BookCount int    `json:"bookCount"`
	}
	if err := json.Unmarshal([]byte(out), &authors); err != nil {
		t.Fatalf("invalid JSON: %v (out=%s)", err, out)
	}
	if len(authors) != 1 {
		t.Fatalf("expected 1 author, got %d", len(authors))
	}
	if authors[0].Source != "flibusta" || authors[0].ID != "456" ||
		authors[0].Name != "Пушкин А.С." || authors[0].BookCount != 2 {
		t.Errorf("unexpected author: %+v", authors[0])
	}
}

func TestAuthorBooksEndToEnd(t *testing.T) {
	srv := newTestServer()
	defer srv.Close()

	if err := Configure("flibusta", srv.URL); err != nil {
		t.Fatalf("configure: %v", err)
	}
	defer func() { _ = Configure("flibusta", "") }()

	out, err := AuthorBooks("flibusta", "456")
	if err != nil {
		t.Fatalf("unexpected error: %v", err)
	}
	var results []struct {
		Source string `json:"source"`
		ID     string `json:"id"`
		Title  string `json:"title"`
		Author string `json:"author"`
		Format string `json:"format"`
		Size   int64  `json:"size"`
	}
	if err := json.Unmarshal([]byte(out), &results); err != nil {
		t.Fatalf("invalid JSON: %v (out=%s)", err, out)
	}
	// Боковая ссылка вне формы отброшена: только две книги списка.
	if len(results) != 2 {
		t.Fatalf("expected 2 books, got %d: %+v", len(results), results)
	}
	got := results[0]
	if got.Source != "flibusta" || got.ID != "/b/123" || got.Title != "«Капитанская дочка»" ||
		got.Author != "Пушкин А.С." || got.Format != "fb2" || got.Size != 512*1024 {
		t.Errorf("unexpected result: %+v", got)
	}
	if results[1].ID != "/b/789" || results[1].Title != "«Пиковая дама»" {
		t.Errorf("unexpected second result: %+v", results[1])
	}
}

func TestSearchAuthorsUnsupportedSource(t *testing.T) {
	// zlibrary/libgen не реализуют AuthorSearcher/AuthorBooksProvider — понятная ошибка.
	if _, err := SearchAuthors("zlibrary", "пушкин"); err == nil {
		t.Fatal("expected error for unsupported source")
	}
	if _, err := AuthorBooks("libgen", "123"); err == nil {
		t.Fatal("expected error for unsupported source")
	}
}

func TestSearchUnknownSource(t *testing.T) {
	if _, err := Search("no-such-source", "query"); err == nil {
		t.Fatal("expected error for unknown source")
	}
	if _, err := SearchAuthors("no-such-source", "query"); err == nil {
		t.Fatal("expected error for unknown source")
	}
	if _, err := AuthorBooks("no-such-source", "123"); err == nil {
		t.Fatal("expected error for unknown source")
	}
}

func TestConfigureUnknownSource(t *testing.T) {
	if err := Configure("no-such-source", "https://example.com"); err == nil {
		t.Fatal("expected error for unknown source")
	}
}

func TestConfigureResetToDefault(t *testing.T) {
	if err := Configure("libgen", "https://mirror.example"); err != nil {
		t.Fatalf("configure: %v", err)
	}
	if err := Configure("libgen", ""); err != nil {
		t.Fatalf("reset: %v", err)
	}
	out, err := Sources()
	if err != nil {
		t.Fatalf("sources: %v", err)
	}
	if !strings.Contains(out, "https://libgen.gl") {
		t.Errorf("expected default libgen URL after reset, got: %s", out)
	}
}
