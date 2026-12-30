package zlibrary

import (
	"net/http"
	"net/http/httptest"
	"os"
	"strings"
	"testing"
	"time"

	"dev.reader/catalog/internal/httpclient"
)

// Фикстуры — фрагменты разметки Z-Library из Wayback Machine (см. комментарии внутри файлов):
// testdata/search.html — карточки с главной страницы (снимок января 2025),
// testdata/book.html — страница книги (снимок декабря 2024).
// Живая верификация отложена: сайт закрыт WAF DiamWall (517 + JS-челлендж dwid).

func readFixture(t *testing.T, name string) []byte {
	t.Helper()
	data, err := os.ReadFile("testdata/" + name)
	if err != nil {
		t.Fatalf("read fixture %s: %v", name, err)
	}
	return data
}

func TestParseSearchResultsRealFixture(t *testing.T) {
	books, err := ParseSearchResults(readFixture(t, "search.html"))
	if err != nil {
		t.Fatalf("unexpected error: %v", err)
	}
	if len(books) != 4 {
		t.Fatalf("expected 4 books, got %d", len(books))
	}

	tests := []struct{ id, title, author string }{
		{"17913839/722941/atomic-habits.html", "Atomic Habits", "James Clear"},
		{"29348616/879f8d/the-wedding-people.html", "The Wedding People", "Alison Espach"},
		{"28167652/ade6ed/the-anxious-generation-how-the-great-rewiring-of-childhood-is-causing-an-epidemic-of-mental-illness.html",
			"The Anxious Generation: How the Great Rewiring of Childhood Is Causing an Epidemic of Mental Illness",
			"Jonathan Haidt"},
		// &amp; в атрибутах декодируется парсером.
		{"28791747/8bc0d6/quicksilver-the-fae-alchemy-series-book-1.html",
			"Quicksilver (The Fae & Alchemy Series Book 1)", "Callie Hart"},
	}
	for i, w := range tests {
		b := books[i]
		if b.ID != w.id || b.Title != w.title || b.Author != w.author {
			t.Errorf("book[%d] = %+v, want id=%q title=%q author=%q", i, b, w.id, w.title, w.author)
		}
	}
}

func TestParseSearchResultsNoCards(t *testing.T) {
	books, err := ParseSearchResults([]byte("<html><body><p>ничего не найдено</p></body></html>"))
	if err != nil {
		t.Fatalf("unexpected error: %v", err)
	}
	if len(books) != 0 {
		t.Fatalf("expected 0 books, got %d", len(books))
	}
}

func TestParseSearchResultsFallbacks(t *testing.T) {
	// Без атрибутов title/author у z-cover: фолбэк на alt обложки «Автор — Название».
	fixture := `<html><body>
<div class="item">
  <a href="/book/111/abc/some-book.html">
    <z-cover volume id="111" isbn="" author="" title="">
      <img src="x.jpg" alt="Иван Иванов — Some Book" />
    </z-cover>
  </a>
</div>
<div class="item">
  <a href="/book/222/def/another.html">Название из текста ссылки
    <z-cover volume id="222"></z-cover>
  </a>
</div>
</body></html>`
	books, err := ParseSearchResults([]byte(fixture))
	if err != nil {
		t.Fatalf("unexpected error: %v", err)
	}
	if len(books) != 2 {
		t.Fatalf("expected 2 books, got %d", len(books))
	}
	if books[0].ID != "111/abc/some-book.html" || books[0].Title != "Some Book" || books[0].Author != "Иван Иванов" {
		t.Errorf("book[0] (alt-фолбэк) = %+v", books[0])
	}
	if books[1].ID != "222/def/another.html" || books[1].Title != "Название из текста ссылки" || books[1].Author != "" {
		t.Errorf("book[1] (текст ссылки) = %+v", books[1])
	}
}

func TestParseDownloadLinksRealFixture(t *testing.T) {
	links, err := ParseDownloadLinks(readFixture(t, "book.html"), "https://z-library.sk")
	if err != nil {
		t.Fatalf("unexpected error: %v", err)
	}
	if len(links) != 1 {
		t.Fatalf("expected 1 link, got %d: %+v", len(links), links)
	}
	l := links[0]
	if l.URL != "https://z-library.sk/dl/17913839/b5f1c4" {
		t.Errorf("url = %q", l.URL)
	}
	if l.Format != "epub" {
		t.Errorf("format = %q, want epub", l.Format)
	}
	twoPointNine := 2.90
	if want := int64(twoPointNine * 1024 * 1024); l.Size != want {
		t.Errorf("size = %d, want %d (2.90 MB)", l.Size, want)
	}
}

func TestBookIDFromHref(t *testing.T) {
	tests := []struct{ in, want string }{
		{"/book/17913839/722941/atomic-habits.html?dsource=mostpopular", "17913839/722941/atomic-habits.html"},
		{"/book/111/abc/x.html#frag", "111/abc/x.html"},
		{"/other/123", ""},
		{"/book/", ""},
	}
	for _, tt := range tests {
		if got := bookIDFromHref(tt.in); got != tt.want {
			t.Errorf("bookIDFromHref(%q) = %q, want %q", tt.in, got, tt.want)
		}
	}
}

func TestParseSizeFromText(t *testing.T) {
	twoPointNine := 2.90
	tests := []struct {
		in   string
		want int64
	}{
		{"Download (epub, 2.90 MB)", int64(twoPointNine * 1024 * 1024)},
		{"Скачать (fb2, 512 KB)", 512 * 1024},
		{"нет данных", 0},
		{"", 0},
	}
	for _, tt := range tests {
		if got := parseSizeFromText(tt.in); got != tt.want {
			t.Errorf("parseSizeFromText(%q) = %d, want %d", tt.in, got, tt.want)
		}
	}
}

func TestSearchWAFBlocked(t *testing.T) {
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, _ *http.Request) {
		w.WriteHeader(517)
		_, _ = w.Write([]byte(`<html><script>var dwid="challenge"; /* DiamWall */</script></html>`))
	}))
	defer srv.Close()

	a := &Adapter{client: httpclient.New("", time.Second, 0)}
	_, err := a.Search(t.Context(), srv.URL, "atomic habits")
	if err == nil {
		t.Fatal("expected error for WAF challenge")
	}
	if !strings.Contains(err.Error(), "блокирует автоматические запросы") {
		t.Errorf("error = %q, want friendly WAF message", err.Error())
	}
}

func TestSearchNonWAFErrorPassesThrough(t *testing.T) {
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, _ *http.Request) {
		w.WriteHeader(http.StatusNotFound)
	}))
	defer srv.Close()

	a := &Adapter{client: httpclient.New("", time.Second, 0)}
	_, err := a.Search(t.Context(), srv.URL, "query")
	if err == nil {
		t.Fatal("expected error for 404")
	}
	if strings.Contains(err.Error(), "блокирует") {
		t.Errorf("error = %q, want plain error (not WAF message)", err.Error())
	}
}

func TestAdapterMetadata(t *testing.T) {
	a := New()
	if a.ID() != "zlibrary" {
		t.Errorf("ID = %q", a.ID())
	}
	if a.DisplayName() != "Z-Library" {
		t.Errorf("DisplayName = %q", a.DisplayName())
	}
	if a.DefaultBaseURL() != "https://z-library.sk" {
		t.Errorf("DefaultBaseURL = %q", a.DefaultBaseURL())
	}
}
