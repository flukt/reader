// Package zlibrary — адаптер поиска по Z-Library (https://z-library.sk).
//
// ВНИМАНИЕ: живая верификация отложена — сайт закрыт WAF DiamWall (статус 517 +
// JS-челлендж с dwid; клиент не исполняет JavaScript). Разметка взята из снапшотов
// Wayback Machine (testdata/, снимки января 2025 и декабря 2024):
//
//   - Поиск: GET /s/?q=<query> (форма <form id="searchForm" action="/s/">, поле name="q").
//     Карточка книги: <div class="item"> -> <a href="/book/<ID>/<hash>/<slug>.html?dsource=..."> ->
//     <z-cover volume id isbn author title> — кастомный элемент с автором и названием в атрибутах;
//     дубль в alt обложки: «Автор — Название» (em dash). Снапшота страницы поиска на Wayback нет,
//     карточки взяты с главной; ожидается та же разметка карточек.
//   - Страница книги /book/<ID>/...: кнопка скачивания
//     <a class="btn btn-default addDownloadedBook" href="/dl/<ID>/<hash>">
//     Download (<span class="book-property__extension">epub</span>, 2.90 MB)</a>.
//     Прочие форматы («Convert to») — JS-ссылки (data-convert_to), AJAX-контейнер пуст.
//
// Блокировку WAF (517/dwid) адаптер распознаёт и возвращает понятную ошибку
// (см. httpclient.IsBlockedByWAF).
package zlibrary

import (
	"bytes"
	"context"
	"fmt"
	"net/url"
	"regexp"
	"strconv"
	"strings"
	"time"
	"unicode"
	"unicode/utf8"

	"golang.org/x/net/html"
	"golang.org/x/net/html/atom"

	"dev.reader/catalog/internal/httpclient"
	"dev.reader/catalog/internal/model"
)

type Adapter struct {
	client *httpclient.Client
}

func New() *Adapter {
	return &Adapter{client: httpclient.New(httpclient.DefaultUserAgent, 30*time.Second, 700*time.Millisecond)}
}

func (a *Adapter) ID() string             { return "zlibrary" }
func (a *Adapter) DisplayName() string    { return "Z-Library" }
func (a *Adapter) DefaultBaseURL() string { return "https://z-library.sk" }

// Search выполняет поиск по запросу query.
func (a *Adapter) Search(ctx context.Context, baseURL, query string) ([]model.Book, error) {
	if strings.TrimSpace(query) == "" {
		return nil, fmt.Errorf("zlibrary: empty query")
	}
	endpoint := fmt.Sprintf("%s/s/?q=%s", strings.TrimRight(baseURL, "/"), url.QueryEscape(query))
	body, err := a.getBody(ctx, endpoint)
	if err != nil {
		return nil, fmt.Errorf("zlibrary search: %w", err)
	}
	return ParseSearchResults(body)
}

// DownloadLinks возвращает ссылки скачивания для книги с идентификатором id
// (путь вида <ID>/<hash>/<slug>.html из результатов поиска).
func (a *Adapter) DownloadLinks(ctx context.Context, baseURL, id string) ([]model.DownloadLink, error) {
	bookPath := normalizeBookPath(id)
	if bookPath == "" {
		return nil, fmt.Errorf("zlibrary: empty book id")
	}
	endpoint := strings.TrimRight(baseURL, "/") + "/book/" + bookPath
	body, err := a.getBody(ctx, endpoint)
	if err != nil {
		return nil, fmt.Errorf("zlibrary download links: %w", err)
	}
	return ParseDownloadLinks(body, baseURL)
}

// getBody — обёртка над клиентом: блокировку WAF DiamWall превращает в понятную ошибку.
func (a *Adapter) getBody(ctx context.Context, rawURL string) ([]byte, error) {
	body, err := a.client.GetBody(ctx, rawURL)
	if err != nil && httpclient.IsBlockedByWAF(err) {
		return nil, fmt.Errorf("сайт блокирует автоматические запросы (WAF DiamWall): "+
			"повторите позже или укажите зеркало в настройках источника: %w", err)
	}
	return body, err
}

// ParseSearchResults извлекает книги из HTML выдачи /s/?q=...
// Карточка книги определяется кастомным элементом <z-cover> (автор/название в атрибутах);
// ссылка на книгу — ближайший предок <a href="/book/...">.
func ParseSearchResults(body []byte) ([]model.Book, error) {
	doc, err := html.Parse(bytes.NewReader(body))
	if err != nil {
		return nil, fmt.Errorf("zlibrary: parse html: %w", err)
	}
	var books []model.Book
	var walk func(n *html.Node)
	walk = func(n *html.Node) {
		if n.Type == html.ElementNode && n.Data == "z-cover" {
			if b, ok := parseCover(n); ok {
				books = append(books, b)
			}
		}
		for c := n.FirstChild; c != nil; c = c.NextSibling {
			walk(c)
		}
	}
	walk(doc)
	return books, nil
}

// parseCover разбирает карточку по элементу <z-cover volume id isbn author title>.
// Идентификатор — путь из href предка-ссылки /book/<ID>/<hash>/<slug>.html (без query).
func parseCover(cover *html.Node) (model.Book, bool) {
	bookLink := ancestorBookLink(cover)
	if bookLink == nil {
		return model.Book{}, false
	}
	id := bookIDFromHref(attr(bookLink, "href"))
	if id == "" {
		return model.Book{}, false
	}

	title := strings.TrimSpace(attr(cover, "title"))
	author := strings.TrimSpace(attr(cover, "author"))

	// Фолбэк 1: alt обложки «Автор — Название» (em dash).
	if title == "" || author == "" {
		if alt := coverImageAlt(cover); alt != "" {
			parts := strings.SplitN(alt, "\u2014", 2)
			if len(parts) == 2 {
				if author == "" {
					author = strings.TrimSpace(parts[0])
				}
				if title == "" {
					title = strings.TrimSpace(parts[1])
				}
			} else if title == "" {
				title = strings.TrimSpace(alt)
			}
		}
	}
	// Фолбэк 2: текст ссылки-карточки.
	if title == "" {
		title = strings.TrimSpace(nodeText(bookLink))
	}
	if title == "" {
		return model.Book{}, false
	}
	return model.Book{ID: id, Title: title, Author: author}, true
}

// ancestorBookLink поднимается по предкам от <z-cover> до ссылки /book/....
func ancestorBookLink(n *html.Node) *html.Node {
	for p := n.Parent; p != nil; p = p.Parent {
		if p.Type == html.ElementNode && p.DataAtom == atom.A &&
			strings.HasPrefix(attr(p, "href"), "/book/") {
			return p
		}
	}
	return nil
}

// coverImageAlt возвращает alt обложки внутри <z-cover> (если есть).
func coverImageAlt(cover *html.Node) string {
	var alt string
	var walk func(n *html.Node)
	walk = func(n *html.Node) {
		if alt != "" {
			return
		}
		if n.Type == html.ElementNode && n.DataAtom == atom.Img {
			alt = attr(n, "alt")
			return
		}
		for c := n.FirstChild; c != nil; c = c.NextSibling {
			walk(c)
		}
	}
	walk(cover)
	return strings.TrimSpace(alt)
}

// bookIDFromHref извлекает идентификатор книги из href вида
// /book/17913839/722941/atomic-habits.html?dsource=... -> "17913839/722941/atomic-habits.html".
func bookIDFromHref(href string) string {
	id := strings.TrimPrefix(href, "/book/")
	if id == href || id == "" {
		return ""
	}
	if i := strings.IndexAny(id, "?#"); i >= 0 {
		id = id[:i]
	}
	return id
}

// normalizeBookPath очищает идентификатор книги от query/fragment, ведущего слэша
// и дублирующего префикса «book/» (id из поиска уже без него).
func normalizeBookPath(id string) string {
	id = strings.TrimSpace(id)
	if i := strings.IndexAny(id, "?#"); i >= 0 {
		id = id[:i]
	}
	id = strings.TrimPrefix(id, "/")
	return strings.TrimPrefix(id, "book/")
}

// ParseDownloadLinks извлекает ссылки скачивания со страницы книги.
// Кнопка: <a class="... addDownloadedBook" href="/dl/<ID>/<hash>">Download (epub, 2.90 MB)</a>.
func ParseDownloadLinks(body []byte, baseURL string) ([]model.DownloadLink, error) {
	doc, err := html.Parse(bytes.NewReader(body))
	if err != nil {
		return nil, fmt.Errorf("zlibrary: parse html: %w", err)
	}
	var links []model.DownloadLink
	seen := map[string]bool{}
	var walk func(n *html.Node)
	walk = func(n *html.Node) {
		if n.Type == html.ElementNode && n.DataAtom == atom.A {
			href := attr(n, "href")
			isDownload := strings.HasPrefix(href, "/dl/") ||
				strings.Contains(attr(n, "class"), "addDownloadedBook")
			if isDownload && href != "" {
				abs := href
				if !strings.Contains(href, "://") {
					abs = strings.TrimRight(baseURL, "/") + href
				}
				if !seen[abs] {
					seen[abs] = true
					links = append(links, model.DownloadLink{
						URL:    abs,
						Format: downloadFormat(n),
						Size:   parseSizeFromText(nodeText(n)),
					})
				}
			}
		}
		for c := n.FirstChild; c != nil; c = c.NextSibling {
			walk(c)
		}
	}
	walk(doc)
	return links, nil
}

// downloadFormat извлекает формат из вложенного <span class="book-property__extension">epub</span>.
func downloadFormat(a *html.Node) string {
	var format string
	var walk func(n *html.Node)
	walk = func(n *html.Node) {
		if format != "" {
			return
		}
		if n.Type == html.ElementNode && n.DataAtom == atom.Span &&
			strings.Contains(attr(n, "class"), "book-property__extension") {
			format = strings.ToLower(strings.TrimSpace(nodeText(n)))
			return
		}
		for c := n.FirstChild; c != nil; c = c.NextSibling {
			walk(c)
		}
	}
	walk(a)
	return format
}

func attr(n *html.Node, key string) string {
	for _, a := range n.Attr {
		if a.Key == key {
			return a.Val
		}
	}
	return ""
}

func nodeText(n *html.Node) string {
	var sb strings.Builder
	var walk func(*html.Node)
	walk = func(c *html.Node) {
		if c.Type == html.TextNode {
			sb.WriteString(c.Data)
		}
		for x := c.FirstChild; x != nil; x = x.NextSibling {
			walk(x)
		}
	}
	walk(n)
	return sb.String()
}

// sizeInTextRe — число с необязательным суффиксом единицы измерения в тексте
// («Download (epub, 2.90 MB)» -> «2.90 MB»).
var sizeInTextRe = regexp.MustCompile(`([0-9]+(?:[.,][0-9]+)?)\s*(кб|kb|k|мб|mb|m|гб|gb|g|байт)?`)

// parseSizeFromText находит размер в произвольном тексте и возвращает его в байтах;
// 0 если не распознано. Числа внутри слов (например, «fb2») игнорируются:
// размер должен стоять отдельно — после пробела/запятой/скобки или в начале строки.
func parseSizeFromText(s string) int64 {
	lower := strings.ToLower(strings.ReplaceAll(s, "\u00a0", " "))
	for _, m := range sizeInTextRe.FindAllStringSubmatchIndex(lower, -1) {
		if m[0] > 0 {
			prev, _ := utf8.DecodeLastRuneInString(lower[:m[0]])
			if unicode.IsLetter(prev) || unicode.IsDigit(prev) {
				continue // часть слова («fb2», «djvu4» и т.п.) — не размер
			}
		}
		numStr := lower[m[2]:m[3]]
		num, err := strconv.ParseFloat(strings.ReplaceAll(numStr, ",", "."), 64)
		if err != nil {
			continue
		}
		unit := ""
		if m[4] >= 0 { // у неприсутствующей группы индексы -1
			unit = lower[m[4]:m[5]]
		}
		mult := int64(1)
		switch unit {
		case "кб", "kb", "k":
			mult = 1024
		case "мб", "mb", "m":
			mult = 1024 * 1024
		case "гб", "gb", "g":
			mult = 1024 * 1024 * 1024
		}
		return int64(num * float64(mult))
	}
	return 0
}
