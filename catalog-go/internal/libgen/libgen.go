// Package libgen — адаптер поиска по Library Genesis (https://libgen.gl).
//
// Разметка проверена по живому сайту libgen.gl (снимки в testdata/, 30.12.2026):
//
//   - Поиск: GET /index.php?req=<query>. Выдача — таблица id="tablelibgen",
//     9 колонок на строку: ID/Title/Series | Author(s) | Publisher | Year | Language |
//     Pages | Size | Ext. | Mirrors. Заголовок — первый <a href="edition.php?id=..."> в td0
//     (бейджи в td0 тоже содержат <a>, поэтому фильтр по префиксу href обязателен);
//     автор — td1; размер — td6 (<a href="/file.php?id=...">7 MB</a>); формат — td7;
//     MD5 книги — из <a href="/ads.php?md5=<MD5>"> в колонке Mirrors (возможен хвост
//     вида &downloadname=...). Зеркало libgen.ad требует логин для поиска, поэтому
//     базовый URL — libgen.gl.
//   - Скачивание: GET /ads.php?md5=<MD5> — страница не содержит формат файла;
//     ссылка скачивания <a href="get.php?md5=<MD5>&key=<SESSION_KEY>"> (307 -> CDN).
//     Ключ get.php работает и без cookie-сессии (проверено живьём 30.12.2026), поэтому
//     ссылка годится для отложенной загрузки; реальную загрузку выполняет DownloadWorker
//     (core:data) — при протухшем ключе сайт отдаёт HTML, координатор перерешает ссылку.
package libgen

import (
	"bytes"
	"context"
	"fmt"
	"net/url"
	"strings"
	"time"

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

func (a *Adapter) ID() string             { return "libgen" }
func (a *Adapter) DisplayName() string    { return "Library Genesis" }
func (a *Adapter) DefaultBaseURL() string { return "https://libgen.gl" }

// Search выполняет поиск по запросу query.
func (a *Adapter) Search(ctx context.Context, baseURL, query string) ([]model.Book, error) {
	if strings.TrimSpace(query) == "" {
		return nil, fmt.Errorf("libgen: empty query")
	}
	endpoint := fmt.Sprintf("%s/index.php?req=%s", strings.TrimRight(baseURL, "/"), url.QueryEscape(query))
	body, err := a.client.GetBody(ctx, endpoint)
	if err != nil {
		return nil, fmt.Errorf("libgen search: %w", err)
	}
	return ParseSearchResults(body)
}

// DownloadLinks возвращает ссылку скачивания для книги с идентификатором id (MD5).
func (a *Adapter) DownloadLinks(ctx context.Context, baseURL, id string) ([]model.DownloadLink, error) {
	if strings.TrimSpace(id) == "" {
		return nil, fmt.Errorf("libgen: empty book id")
	}
	endpoint := fmt.Sprintf("%s/ads.php?md5=%s", strings.TrimRight(baseURL, "/"), url.QueryEscape(id))
	body, err := a.client.GetBody(ctx, endpoint)
	if err != nil {
		return nil, fmt.Errorf("libgen download links: %w", err)
	}
	return ParseDownloadLinks(body, baseURL)
}

// ParseSearchResults извлекает книги из HTML выдачи /index.php?req=...
// Строка считается книгой, если в ней есть ссылка edition.php (заголовок) и ads.php?md5= (идентификатор).
func ParseSearchResults(body []byte) ([]model.Book, error) {
	doc, err := html.Parse(bytes.NewReader(body))
	if err != nil {
		return nil, fmt.Errorf("libgen: parse html: %w", err)
	}
	var books []model.Book
	var walk func(n *html.Node)
	walk = func(n *html.Node) {
		if n.Type == html.ElementNode && n.DataAtom == atom.Tr {
			if b, ok := parseRow(n); ok {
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

// parseRow разбирает одну строку таблицы выдачи (9 колонок):
// td0 — заголовок (<a href="edition.php?id=...">), td1 — автор, td6 — размер, td7 — формат,
// td8 — зеркала (<a href="/ads.php?md5=<MD5>">). Колонки фиксированы разметкой tablelibgen.
func parseRow(tr *html.Node) (model.Book, bool) {
	var tds []*html.Node
	for el := tr.FirstChild; el != nil; el = el.NextSibling {
		if el.Type == html.ElementNode && el.DataAtom == atom.Td {
			tds = append(tds, el)
		}
	}

	titleLink, md5 := findTitleAndMD5(tr)
	if titleLink == nil || md5 == "" {
		return model.Book{}, false
	}
	title := strings.TrimSpace(nodeText(titleLink))
	if title == "" {
		return model.Book{}, false
	}

	book := model.Book{ID: md5, Title: title}
	if len(tds) >= 2 {
		book.Author = strings.TrimSpace(nodeText(tds[1]))
	}
	if len(tds) >= 7 {
		book.Size = parseSize(nodeText(tds[6]))
	}
	if len(tds) >= 8 {
		book.Format = formatFromLabel(strings.ToLower(strings.TrimSpace(nodeText(tds[7]))))
	}
	return book, true
}

// findTitleAndMD5 ищет в строке ссылку заголовка (edition.php?id=...) и MD5 из зеркала
// (ads.php?md5=<MD5>, хвост вида &downloadname=... отбрасывается).
func findTitleAndMD5(tr *html.Node) (*html.Node, string) {
	var titleLink *html.Node
	var md5 string
	var walk func(n *html.Node)
	walk = func(n *html.Node) {
		if n.Type == html.ElementNode && n.DataAtom == atom.A {
			href := attr(n, "href")
			if titleLink == nil && strings.HasPrefix(strings.TrimPrefix(href, "/"), "edition.php?id=") {
				titleLink = n
			}
			if md5 == "" && strings.Contains(href, "ads.php?md5=") {
				if u, err := url.Parse(href); err == nil {
					md5 = u.Query().Get("md5")
				}
			}
		}
		for c := n.FirstChild; c != nil; c = c.NextSibling {
			walk(c)
		}
	}
	walk(tr)
	return titleLink, md5
}

// ParseDownloadLinks извлекает ссылку скачивания со страницы /ads.php?md5=<MD5>.
// Формат файла на этой странице не указывается — Format пуст.
func ParseDownloadLinks(body []byte, baseURL string) ([]model.DownloadLink, error) {
	doc, err := html.Parse(bytes.NewReader(body))
	if err != nil {
		return nil, fmt.Errorf("libgen: parse html: %w", err)
	}
	var links []model.DownloadLink
	seen := map[string]bool{}
	var walk func(n *html.Node)
	walk = func(n *html.Node) {
		if n.Type == html.ElementNode && n.DataAtom == atom.A {
			href := attr(n, "href")
			if strings.Contains(href, "get.php?md5=") {
				abs := href
				if strings.HasPrefix(href, "/") {
					abs = strings.TrimRight(baseURL, "/") + href
				} else if !strings.Contains(href, "://") {
					// относительная ссылка вида get.php?... (страница ads.php в корне сайта)
					abs = strings.TrimRight(baseURL, "/") + "/" + href
				}
				if !seen[abs] {
					seen[abs] = true
					links = append(links, model.DownloadLink{URL: abs})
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

// parseSize парсит «7 MB», «814 kB», «3435K» и т.п. в байты; 0 если не распознано.
func parseSize(s string) int64 {
	lower := strings.ToLower(strings.ReplaceAll(s, "\u00a0", " "))
	lower = strings.TrimSpace(lower)
	if lower == "" {
		return 0
	}
	mult := int64(1)
	switch {
	case strings.Contains(lower, "mb"), strings.HasSuffix(lower, "m"):
		mult = 1024 * 1024
	case strings.Contains(lower, "kb"), strings.HasSuffix(lower, "k"):
		mult = 1024
	case strings.Contains(lower, "gb"), strings.HasSuffix(lower, "g"):
		mult = 1024 * 1024 * 1024
	}
	var num float64
	if _, err := fmt.Sscanf(lower, "%f", &num); err != nil {
		return 0
	}
	return int64(num * float64(mult))
}

func formatFromLabel(label string) string {
	switch {
	case strings.Contains(label, "fb2"):
		return "fb2"
	case strings.Contains(label, "epub"):
		return "epub"
	case strings.Contains(label, "pdf"):
		return "pdf"
	case strings.Contains(label, "djvu"):
		return "djvu"
	default:
		return ""
	}
}
