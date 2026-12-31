package flibusta

import (
	"os"
	"strings"
	"testing"
)

// Фикстуры — обрезанные фрагменты реальных страниц (см. комментарии внутри файлов):
// testdata/search.html — https://flibusta.site/booksearch?ask=…, testdata/book.html — /b/890864.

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
	if len(books) != 5 {
		t.Fatalf("expected 5 books (li серии и содержимое комментария пропущены), got %d", len(books))
	}

	want := []struct{ id, title, author string }{
		{"/b/368728", "«Мастер и Маргарита» в иллюстрациях [только иллюстрации, компиляция]", "Андрей Петрович Карапетян (иллюстратор)"},
		{"/b/890864", "«Мастер и Маргарита». Роман Михаила Булгакова о времени и о себе [litres]", "Александр Сергеевич Разумов"},
		{"/b/150709", "«Мастер и Маргарита»: За Христа или против?", "Андрей Вячеславович Кураев"},
		{"/b/757936", "«Мастер и Маргарита»: За Христа или против? (3-е изд., доп. и перераб.) [litres+]", "Андрей Вячеславович Кураев"},
		{"/b/80987", "«Мастер и Маргарита»: гимн демонизму? либо Евангелие беззаветной веры", "Внутренний Предиктор СССР"},
	}
	for i, w := range want {
		if books[i].ID != w.id || books[i].Title != w.title || books[i].Author != w.author {
			t.Errorf("book[%d] = %+v, want id=%q title=%q author=%q", i, books[i], w.id, w.title, w.author)
		}
		// Формат и размер в выдаче поиска не показываются.
		if books[i].Format != "" || books[i].Size != 0 {
			t.Errorf("book[%d] format/size = %q/%d, want \"\"/0", i, books[i].Format, books[i].Size)
		}
	}
}

func TestParseSearchResultsEmpty(t *testing.T) {
	fixture := `<html><body>
<ul><li><a href="/sequence/101136">Литература и история</a> (3 книги)</li></ul>
<h3> Найденные книги (0 из 0):</h3>
</body></html>`
	books, err := ParseSearchResults([]byte(fixture))
	if err != nil {
		t.Fatalf("unexpected error: %v", err)
	}
	if len(books) != 0 {
		t.Fatalf("expected 0 books, got %d", len(books))
	}
}

func TestParseAuthorsRealFixture(t *testing.T) {
	// Секция писателей в выдаче поиска: li с /a/-ссылкой и счётчиком «(3 книги)»;
	// записи книг (есть /b/-ссылка) и серия (/sequence/) отбрасываются.
	authors, err := ParseAuthors(readFixture(t, "search.html"))
	if err != nil {
		t.Fatalf("unexpected error: %v", err)
	}
	if len(authors) != 1 {
		t.Fatalf("expected 1 author, got %d: %+v", len(authors), authors)
	}
	a := authors[0]
	// Имя склеивается из span-подсветок совпадений.
	if a.ID != "291778" || a.Name != "Маргарита Мастеркова-Тупицына" || a.BookCount != 3 {
		t.Errorf("author = %+v, want id=291778 name=%q bookCount=3", a, "Маргарита Мастеркова-Тупицына")
	}
}

func TestParseAuthorsEmpty(t *testing.T) {
	// Выдача без секции писателей: только книги и серии.
	fixture := `<html><body>
<ul><li><a href="/sequence/101136">Литература и история</a> (3 книги)</li></ul>
<h3> Найденные книги (1 из 1):</h3>
<ul><li><a href="/b/123">Капитанская дочка</a> - <a href="/a/456">Пушкин</a></li></ul>
</body></html>`
	authors, err := ParseAuthors([]byte(fixture))
	if err != nil {
		t.Fatalf("unexpected error: %v", err)
	}
	if len(authors) != 0 {
		t.Fatalf("expected 0 authors, got %d: %+v", len(authors), authors)
	}
}

func TestParseAuthorBooksRealFixture(t *testing.T) {
	books, err := ParseAuthorBooks(readFixture(t, "author.html"))
	if err != nil {
		t.Fatalf("unexpected error: %v", err)
	}
	if len(books) != 3 {
		t.Fatalf("expected 3 books, got %d: %+v", len(books), books)
	}
	want := []struct{ id, title string; size int64 }{
		{"/b/812473", "Мифология русских войн. Том I", 1621 * 1024},
		{"/b/812474", "Мифология русских войн. Том II", 1910 * 1024},
		{"/b/895965", "Священные войны православного мира", 2287 * 1024},
	}
	for i, w := range want {
		b := books[i]
		if b.ID != w.id || b.Title != w.title {
			t.Errorf("book[%d] = %+v, want id=%q title=%q", i, b, w.id, w.title)
		}
		if b.Size != w.size {
			t.Errorf("book[%d].Size = %d, want %d", i, b.Size, w.size)
		}
		// Имя автора — из <title> страницы; формат — первая ссылка (/b/ID/fb2).
		if b.Author != "Андрей Вячеславович Кураев" {
			t.Errorf("book[%d].Author = %q", i, b.Author)
		}
		if b.Format != "fb2" {
			t.Errorf("book[%d].Format = %q, want fb2", i, b.Format)
		}
	}
}

func TestParseAuthorBooksFallbackNoForm(t *testing.T) {
	// Без формы основного списка — обход всего документа, но только записи
	// с <span style=size> после заголовка: боковая ссылка на книгу отбрасывается.
	books, err := ParseAuthorBooks(readFixture(t, "author_noform.html"))
	if err != nil {
		t.Fatalf("unexpected error: %v", err)
	}
	if len(books) != 3 {
		t.Fatalf("expected 3 books (боковая ссылка отброшена), got %d: %+v", len(books), books)
	}
	for _, b := range books {
		if b.ID == "/b/861166" {
			t.Errorf("sidebar book link leaked into results: %+v", b)
		}
	}
}

func TestAuthorPathFromID(t *testing.T) {
	tests := []struct{ in, want string }{
		{"/a/6759", "/a/6759"},
		{"6759", "/a/6759"},
		{"/a/6759?x=1", "/a/6759"},
		{"", ""},
		{"abc", "/abc"}, // неизвестный формат — как есть
	}
	for _, tt := range tests {
		if got := authorPathFromID(tt.in); got != tt.want {
			t.Errorf("authorPathFromID(%q) = %q, want %q", tt.in, got, tt.want)
		}
	}
}

func TestParseDownloadLinksRealFixture(t *testing.T) {
	links, err := ParseDownloadLinks(readFixture(t, "book.html"), "https://flibusta.site")
	if err != nil {
		t.Fatalf("unexpected error: %v", err)
	}
	// /b/890864/read пропускается; остаются fb2, epub, mobi.
	if len(links) != 3 {
		t.Fatalf("expected 3 links (read пропущен), got %d: %+v", len(links), links)
	}
	wantFormats := []string{"fb2", "epub", "mobi"}
	wantSize := int64(3435 * 1024) // <span style=size>3435K, 403 с.</span>
	for i, l := range links {
		if l.Format != wantFormats[i] {
			t.Errorf("link[%d].Format = %q, want %q", i, l.Format, wantFormats[i])
		}
		wantURL := "https://flibusta.site/b/890864/" + wantFormats[i]
		if l.URL != wantURL {
			t.Errorf("link[%d].URL = %q, want %q", i, l.URL, wantURL)
		}
		if l.Size != wantSize {
			t.Errorf("link[%d].Size = %d, want %d", i, l.Size, wantSize)
		}
	}
}

func TestParseDownloadLinksCompiledBook(t *testing.T) {
	// Компиляция: вместо ссылок по форматам одна /b/<ID>/download (формат в URL неизвестен).
	// Фрагмент живой страницы https://flibusta.site/b/368728 (снимок 30.12.2026).
	fixture := `<html><body>
<div>«Мастер и Маргарита» в иллюстрациях <span style=size>8536K</span> <a href="/b/368728/download">(скачать docx)</a></div>
</body></html>`
	links, err := ParseDownloadLinks([]byte(fixture), "https://flibusta.site")
	if err != nil {
		t.Fatalf("unexpected error: %v", err)
	}
	if len(links) != 1 {
		t.Fatalf("expected 1 link, got %d: %+v", len(links), links)
	}
	if links[0].URL != "https://flibusta.site/b/368728/download" {
		t.Errorf("url = %q", links[0].URL)
	}
	if links[0].Format != "" {
		t.Errorf("format = %q, want empty (неизвестен из URL)", links[0].Format)
	}
	if want := int64(8536 * 1024); links[0].Size != want {
		t.Errorf("size = %d, want %d", links[0].Size, want)
	}
}

func TestParseSize(t *testing.T) {
	twoPointFour := 2.4
	twoPointNine := 2.90
	tests := []struct {
		in   string
		want int64
	}{
		{"512 kB", 512 * 1024},
		{"2.4 MB", int64(twoPointFour * 1024 * 1024)},
		{"3435K", 3435 * 1024},                         // flibusta: одиночная «K» — килобайты
		{"3435K, 403 с.", 3435 * 1024},                 // размер издания + число страниц
		{"7 MB", 7 * 1024 * 1024},                      // libgen-формат
		{"2,90 MB", int64(twoPointNine * 1024 * 1024)}, // запятая как десятичный разделитель
		{"1024", 1024},                                 // без единицы — байты
		{"", 0},
		{"неизвестно", 0},
	}
	for _, tt := range tests {
		if got := parseSize(tt.in); got != tt.want {
			t.Errorf("parseSize(%q) = %d, want %d", tt.in, got, tt.want)
		}
	}
}

func TestBookPathFromID(t *testing.T) {
	tests := []struct{ in, want string }{
		{"/b/890864", "/b/890864"},
		{"890864", "/b/890864"},
		{"/b/890864?x=1", "/b/890864"},
		{"", ""},
		{"abc", "/abc"}, // неизвестный формат — как есть
	}
	for _, tt := range tests {
		if got := bookPathFromID(tt.in); got != tt.want {
			t.Errorf("bookPathFromID(%q) = %q, want %q", tt.in, got, tt.want)
		}
	}
}

func TestAdapterMetadata(t *testing.T) {
	a := New()
	if a.ID() != "flibusta" {
		t.Errorf("ID = %q", a.ID())
	}
	if a.DefaultBaseURL() != "https://flibusta.site" {
		t.Errorf("DefaultBaseURL = %q", a.DefaultBaseURL())
	}
	if !strings.HasPrefix(a.DisplayName(), "F") {
		t.Errorf("DisplayName = %q", a.DisplayName())
	}
}
