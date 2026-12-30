// Package libgen — адаптер поиска по Library Genesis (https://libgen.ad).
//
// ВНИМАНИЕ: сеть LibGen работает через множество зеркал с разной разметкой;
// парсер ориентирован на табличную выдачу со ссылками вида /bookdown.php?...
// Селекторы будут уточнены фикстурами с реальных страниц на этапе реализации.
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
func (a *Adapter) DefaultBaseURL() string { return "https://libgen.ad" }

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

// DownloadLinks возвращает ссылки скачивания для книги с идентификатором id.
func (a *Adapter) DownloadLinks(ctx context.Context, baseURL, id string) ([]model.DownloadLink, error) {
	if strings.TrimSpace(id) == "" {
		return nil, fmt.Errorf("libgen: empty book id")
	}
	endpoint := fmt.Sprintf("%s/bookdown.php?md5=%s", strings.TrimRight(baseURL, "/"), url.QueryEscape(id))
	body, err := a.client.GetBody(ctx, endpoint)
	if err != nil {
		return nil, fmt.Errorf("libgen download links: %w", err)
	}
	return ParseDownloadLinks(body, baseURL)
}

// ParseSearchResults извлекает книги из HTML выдачи. Ожидаемая структура строки:
// <tr><td>1</td><td><a href="/bookdown.php?md5=ID&id=...">Название</a></td>
//     <td>Автор, год</td>…<td><a href="...">fb2</a></td>…</tr>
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

func parseRow(tr *html.Node) (model.Book, bool) {
	var bookLink *html.Node
	var authorCell string
	var format string

	for el := tr.FirstChild; el != nil; el = el.NextSibling {
		if el.Type != html.ElementNode || el.DataAtom != atom.Td {
			continue
		}
		hasBookdownLink := false
		for a := el.FirstChild; a != nil; a = a.NextSibling {
			if a.Type != html.ElementNode || a.DataAtom != atom.A {
				continue
			}
			href := attr(a, "href")
			if !strings.Contains(href, "bookdown.php") {
				continue
			}
			if bookLink == nil {
				bookLink = a
				hasBookdownLink = true
				if f := formatFromLabel(strings.ToLower(strings.TrimSpace(nodeText(a)))); f != "" {
					format = f
				}
			} else if format == "" {
				if f := formatFromLabel(strings.ToLower(strings.TrimSpace(nodeText(a)))); f != "" {
					format = f
				}
			}
		}
		text := strings.TrimSpace(nodeText(el))
		if bookLink != nil && authorCell == "" && !hasBookdownLink &&
			text != "" && !isRowNumber(text) && formatFromLabel(strings.ToLower(text)) == "" {
			authorCell = text
		}
	}
	if bookLink == nil {
		return model.Book{}, false
	}
	title := strings.TrimSpace(nodeText(bookLink))
	if title == "" {
		return model.Book{}, false
	}
	href := attr(bookLink, "href")
	id := md5FromHref(href)
	if id == "" {
		return model.Book{}, false
	}
	return model.Book{
		ID:     id,
		Title:  title,
		Author: authorCell,
		Format: format,
	}, true
}

// isRowNumber — клетка с порядковым номером строки («1», «2», …).
func isRowNumber(s string) bool {
	for _, r := range s {
		if r < '0' || r > '9' {
			return false
		}
	}
	return s != ""
}

// ParseDownloadLinks извлекает ссылки на файлы со страницы bookdown.
func ParseDownloadLinks(body []byte, baseURL string) ([]model.DownloadLink, error) {
	doc, err := html.Parse(bytes.NewReader(body))
	if err != nil {
		return nil, fmt.Errorf("libgen: parse html: %w", err)
	}
	var links []model.DownloadLink
	var walk func(n *html.Node)
	walk = func(n *html.Node) {
		if n.Type == html.ElementNode && n.DataAtom == atom.A {
			href := attr(n, "href")
			if strings.Contains(href, "get.php") || strings.Contains(href, "dialog.php") {
				if strings.HasPrefix(href, "/") {
					href = strings.TrimRight(baseURL, "/") + href
				}
				label := strings.ToLower(strings.TrimSpace(nodeText(n)))
				links = append(links, model.DownloadLink{URL: href, Format: formatFromLabel(label)})
			}
		}
		for c := n.FirstChild; c != nil; c = c.NextSibling {
			walk(c)
		}
	}
	walk(doc)
	return links, nil
}

func md5FromHref(href string) string {
	u, err := url.Parse(href)
	if err != nil {
		return ""
	}
	return u.Query().Get("md5")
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