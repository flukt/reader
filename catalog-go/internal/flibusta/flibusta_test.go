package flibusta

import (
	"strings"
	"testing"
)

const searchFixture = `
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
<tr>
  <td>2</td>
  <td><a href="/author/tolstoy">Толстой Л.Н.</a></td>
  <td><a href="/get/mirror/def456?epub=1">Война и мир</a></td>
  <td>1869</td>
  <td><a href="/get/mirror/def456?epub=1">epub</a></td>
  <td>2.4 MB</td>
</tr>
</table>
</body></html>`

const downloadFixture = `
<html><body>
<a href="/get/mirror/abc123?fb2=1">скачать fb2</a>
<a href="/get/mirror/abc123?epub=1">скачать epub</a>
</body></html>`

func TestParseSearchResults(t *testing.T) {
	books, err := ParseSearchResults([]byte(searchFixture))
	if err != nil {
		t.Fatalf("unexpected error: %v", err)
	}
	if len(books) != 2 {
		t.Fatalf("expected 2 books, got %d", len(books))
	}

	first := books[0]
	if first.Title != "Капитанская дочка" {
		t.Errorf("title = %q, want %q", first.Title, "Капитанская дочка")
	}
	if first.Author != "Пушкин А.С." {
		t.Errorf("author = %q, want %q", first.Author, "Пушкин А.С.")
	}
	if first.ID != "/get/mirror/abc123?fb2=1" {
		t.Errorf("id = %q, want %q", first.ID, "/get/mirror/abc123?fb2=1")
	}
	if first.Format != "fb2" {
		t.Errorf("format = %q, want fb2", first.Format)
	}
	if first.Size != 512*1024 {
		t.Errorf("size = %d, want %d", first.Size, 512*1024)
	}

	second := books[1]
	if second.Format != "epub" {
		t.Errorf("format = %q, want epub", second.Format)
	}
	// 2.4 MB считаем в runtime: у нетипизированных констант Go нет усечения при конвертации в int64.
	twoPointFour := 2.4
	wantSize := int64(twoPointFour * 1024 * 1024)
	if second.Size != wantSize {
		t.Errorf("size = %d, want %d", second.Size, wantSize)
	}
}

func TestParseSearchResultsEmpty(t *testing.T) {
	books, err := ParseSearchResults([]byte("<html><body><table></table></body></html>"))
	if err != nil {
		t.Fatalf("unexpected error: %v", err)
	}
	if len(books) != 0 {
		t.Fatalf("expected 0 books, got %d", len(books))
	}
}

func TestParseDownloadLinks(t *testing.T) {
	links, err := ParseDownloadLinks([]byte(downloadFixture), "https://flibusta.site")
	if err != nil {
		t.Fatalf("unexpected error: %v", err)
	}
	if len(links) != 2 {
		t.Fatalf("expected 2 links, got %d", len(links))
	}
	want := "https://flibusta.site/get/mirror/abc123?fb2=1"
	if links[0].URL != want {
		t.Errorf("url = %q, want %q", links[0].URL, want)
	}
	if links[0].Format != "fb2" {
		t.Errorf("format = %q, want fb2", links[0].Format)
	}
	if links[1].Format != "epub" {
		t.Errorf("format = %q, want epub", links[1].Format)
	}
}

func TestParseSize(t *testing.T) {
	twoPointFour := 2.4
	tests := []struct {
		in   string
		want int64
	}{
		{"512 kB", 512 * 1024},
		{"2.4 MB", int64(twoPointFour * 1024 * 1024)},
		{"", 0},
		{"неизвестно", 0},
	}
	for _, tt := range tests {
		if got := parseSize(tt.in); got != tt.want {
			t.Errorf("parseSize(%q) = %d, want %d", tt.in, got, tt.want)
		}
	}
}

func TestAdapterMetadata(t *testing.T) {
	a := New()
	if a.ID() != "flibusta" {
		t.Errorf("ID = %q", a.ID())
	}
	if !strings.HasPrefix(a.DefaultBaseURL(), "https://") {
		t.Errorf("DefaultBaseURL = %q", a.DefaultBaseURL())
	}
}