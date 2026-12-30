package zlibrary

import "testing"

const searchFixture = `
<html><body>
<div class="results">
  <div class="result-item">
    <a href="/book/12345">Гарри Поттер</a>
    <span class="author">Роулинг Дж.К.</span>
  </div>
  <div class="result-item">
    <a href="/book/67890">Властелин колец</a>
    <span class="author">Толкин Дж.Р.</span>
  </div>
</div>
</body></html>`

const downloadFixture = `
<html><body>
<a class="download" href="/download/12345/fb2">fb2</a>
<a class="download" href="/download/12345/epub">epub</a>
</body></html>`

func TestParseSearchResults(t *testing.T) {
	books, err := ParseSearchResults([]byte(searchFixture))
	if err != nil {
		t.Fatalf("unexpected error: %v", err)
	}
	if len(books) != 2 {
		t.Fatalf("expected 2 books, got %d", len(books))
	}
	if books[0].ID != "12345" {
		t.Errorf("id = %q, want 12345", books[0].ID)
	}
	if books[0].Title != "Гарри Поттер" {
		t.Errorf("title = %q", books[0].Title)
	}
	if books[0].Author != "Роулинг Дж.К." {
		t.Errorf("author = %q, want %q", books[0].Author, "Роулинг Дж.К.")
	}
	if books[1].ID != "67890" || books[1].Author != "Толкин Дж.Р." {
		t.Errorf("second book parsed incorrectly: %+v", books[1])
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

func TestParseDownloadLinks(t *testing.T) {
	links, err := ParseDownloadLinks([]byte(downloadFixture))
	if err != nil {
		t.Fatalf("unexpected error: %v", err)
	}
	if len(links) != 2 {
		t.Fatalf("expected 2 links, got %d", len(links))
	}
	if links[0].URL != "/download/12345/fb2" || links[0].Format != "fb2" {
		t.Errorf("first link = %+v", links[0])
	}
	if links[1].Format != "epub" {
		t.Errorf("second format = %q, want epub", links[1].Format)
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
}