package libgen

import (
	"os"
	"testing"
)

// Фикстуры — обрезанные фрагменты реальных страниц (см. комментарии внутри файлов):
// testdata/search.html — https://libgen.gl/index.php?req=dostoevsky,
// testdata/ads.html — https://libgen.gl/ads.php?md5=ef293789f652a446e19fbf2b7393f977.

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
	if len(books) != 3 {
		t.Fatalf("expected 3 books (заголовочная строка пропущена), got %d", len(books))
	}

	tests := []struct {
		id, title, author, format string
		size                      int64
	}{
		{
			id:     "ef293789f652a446e19fbf2b7393f977",
			title:  "Die Werke von Fyodor Dostoevsky",
			author: "Dostoevsky, Fyodor Mikhailovich",
			format: "epub", size: 7 * 1024 * 1024,
		},
		{
			id:     "26edb82abc44ae7bfe3027863c4cb49c",
			title:  "Complete Works of Fyodor Dostoevsky from MobileReference",
			author: "Dostoevsky, Fyodor ; MobileReference,",
			format: "epub", size: 3 * 1024 * 1024,
		},
		{
			// В href зеркала есть хвост &downloadname=... — MD5 должен быть очищен.
			id:     "70ffe2a9526317602eaf581b1f256da8",
			title:  "1975-apr vol. 34 iss. 2",
			author: "Ellen Chances and Fedor Dostoevsky",
			format: "pdf", size: 2 * 1024 * 1024,
		},
	}
	for i, w := range tests {
		b := books[i]
		if b.ID != w.id || b.Title != w.title || b.Author != w.author ||
			b.Format != w.format || b.Size != w.size {
			t.Errorf("book[%d] = %+v, want id=%q title=%q author=%q format=%q size=%d",
				i, b, w.id, w.title, w.author, w.format, w.size)
		}
	}
}

func TestParseSearchResultsSkipsNonBookRows(t *testing.T) {
	fixture := `<html><body>
<table id="tablelibgen">
<thead><tr><th>ID</th><th>Title</th></tr></thead>
<tbody>
<tr><td>1</td><td>строка без ссылок edition.php и ads.php</td></tr>
<tr><td>2</td><td><a href="edition.php?id=1">Только заголовок</a></td></tr>
</tbody>
</table>
</body></html>`
	books, err := ParseSearchResults([]byte(fixture))
	if err != nil {
		t.Fatalf("unexpected error: %v", err)
	}
	if len(books) != 0 {
		t.Fatalf("expected 0 books, got %d: %+v", len(books), books)
	}
}

func TestParseDownloadLinksRealFixture(t *testing.T) {
	links, err := ParseDownloadLinks(readFixture(t, "ads.html"), "https://libgen.gl")
	if err != nil {
		t.Fatalf("unexpected error: %v", err)
	}
	if len(links) != 1 {
		t.Fatalf("expected 1 link, got %d: %+v", len(links), links)
	}
	want := "https://libgen.gl/get.php?md5=ef293789f652a446e19fbf2b7393f977&key=GT99M70O6W1EEGEO"
	if links[0].URL != want {
		t.Errorf("url = %q, want %q", links[0].URL, want)
	}
	// На странице ads.php формат файла не указывается.
	if links[0].Format != "" {
		t.Errorf("format = %q, want empty", links[0].Format)
	}
}

func TestParseSize(t *testing.T) {
	tests := []struct {
		in   string
		want int64
	}{
		{"7 MB", 7 * 1024 * 1024},
		{"814 kB", 814 * 1024},
		{"3435K", 3435 * 1024},
		{"1.5 GB", int64(1.5 * 1024 * 1024 * 1024)},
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
	if a.ID() != "libgen" {
		t.Errorf("ID = %q", a.ID())
	}
	// libgen.ad требует логин для поиска; базовый URL — libgen.gl (проверен на живом сайте).
	if a.DefaultBaseURL() != "https://libgen.gl" {
		t.Errorf("DefaultBaseURL = %q, want https://libgen.gl", a.DefaultBaseURL())
	}
}
