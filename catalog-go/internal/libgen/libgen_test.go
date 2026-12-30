package libgen

import "testing"

const searchFixture = `
<html><body>
<table>
<tr>
  <td>1</td>
  <td><a href="/bookdown.php?md5=abc123def456&id=789">Нейромант</a></td>
  <td>Гибсон У., 1984</td>
  <td><a href="/bookdown.php?md5=abc123def456&id=789&file=f1">fb2</a></td>
</tr>
<tr>
  <td>2</td>
  <td><a href="/bookdown.php?md5=fff000&id=790">Пикник на обочине</a></td>
  <td>Стругацкие, 1972</td>
  <td><a href="/bookdown.php?md5=fff000&id=790&file=f1">epub</a></td>
</tr>
</table>
</body></html>`

const downloadFixture = `
<html><body>
<a href="/get.php?md5=abc123def456&hash=x">скачать fb2 (512 КБ)</a>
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
	if first.ID != "abc123def456" {
		t.Errorf("id = %q, want abc123def456", first.ID)
	}
	if first.Title != "Нейромант" {
		t.Errorf("title = %q", first.Title)
	}
	if first.Author != "Гибсон У., 1984" {
		t.Errorf("author = %q, want %q", first.Author, "Гибсон У., 1984")
	}
	if first.Format != "fb2" {
		t.Errorf("format = %q, want fb2", first.Format)
	}

	if books[1].Format != "epub" {
		t.Errorf("second format = %q, want epub", books[1].Format)
	}
}

func TestParseSearchResultsSkipsRowsWithoutBookLink(t *testing.T) {
	fixture := `<html><body><table><tr><td>заголовок</td></tr></table></body></html>`
	books, err := ParseSearchResults([]byte(fixture))
	if err != nil {
		t.Fatalf("unexpected error: %v", err)
	}
	if len(books) != 0 {
		t.Fatalf("expected 0 books, got %d", len(books))
	}
}

func TestParseDownloadLinks(t *testing.T) {
	links, err := ParseDownloadLinks([]byte(downloadFixture), "https://libgen.ad")
	if err != nil {
		t.Fatalf("unexpected error: %v", err)
	}
	if len(links) != 1 {
		t.Fatalf("expected 1 link, got %d", len(links))
	}
	want := "https://libgen.ad/get.php?md5=abc123def456&hash=x"
	if links[0].URL != want {
		t.Errorf("url = %q, want %q", links[0].URL, want)
	}
	if links[0].Format != "fb2" {
		t.Errorf("format = %q, want fb2", links[0].Format)
	}
}

func TestAdapterMetadata(t *testing.T) {
	a := New()
	if a.ID() != "libgen" {
		t.Errorf("ID = %q", a.ID())
	}
	if a.DefaultBaseURL() != "https://libgen.ad" {
		t.Errorf("DefaultBaseURL = %q", a.DefaultBaseURL())
	}
}