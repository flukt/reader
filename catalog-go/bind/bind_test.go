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

func newTestServer() *httptest.Server {
	return httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		switch {
		case r.URL.Path == "/booksearch":
			_, _ = w.Write([]byte(flibustaSearchFixture))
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

func TestSearchUnknownSource(t *testing.T) {
	if _, err := Search("no-such-source", "query"); err == nil {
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
