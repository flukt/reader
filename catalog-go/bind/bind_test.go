package bind

import (
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
)

const flibustaSearchFixture = `
<html><body>
<table class="b_flibusta">
<tr>
  <td>1</td>
  <td><a href="/author/pushkin">Пушкин А.С.</a></td>
  <td><a href="/get/mirror/abc123?fb2=1">Капитанская дочка</a></td>
  <td>1836</td>
  <td><a href="/get/mirror/abc123?fb2=1">fb2</a></td>
  <td>512 kB</td>
</tr>
</table>
</body></html>`

const flibustaBookFixture = `
<html><body>
<a href="/get/mirror/abc123?fb2=1">скачать fb2</a>
</body></html>`

func newTestServer() *httptest.Server {
	return httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		switch {
		case strings.HasPrefix(r.URL.Path, "/fsearch/"):
			_, _ = w.Write([]byte(flibustaSearchFixture))
		case strings.HasPrefix(r.URL.Path, "/get/"):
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
	if len(results) != 1 {
		t.Fatalf("expected 1 result, got %d", len(results))
	}
	got := results[0]
	if got.Source != "flibusta" || got.Title != "Капитанская дочка" ||
		got.Author != "Пушкин А.С." || got.Format != "fb2" || got.Size != 512*1024 {
		t.Errorf("unexpected result: %+v", got)
	}
}

func TestDownloadLinksEndToEnd(t *testing.T) {
	srv := newTestServer()
	defer srv.Close()

	if err := Configure("flibusta", srv.URL); err != nil {
		t.Fatalf("configure: %v", err)
	}
	defer func() { _ = Configure("flibusta", "") }()

	out, err := DownloadLinks("flibusta", "/get/mirror/abc123?fb2=1")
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
	if len(links) != 1 {
		t.Fatalf("expected 1 link, got %d", len(links))
	}
	if !strings.HasPrefix(links[0].URL, srv.URL) || links[0].Format != "fb2" {
		t.Errorf("unexpected link: %+v", links[0])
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
	if !strings.Contains(out, "https://libgen.ad") {
		t.Errorf("expected default libgen URL after reset, got: %s", out)
	}
}