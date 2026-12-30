// Package flibusta — адаптер поиска по Flibusta (https://flibusta.site).
//
// ВНИМАНИЕ: разметка страницы поиска может отличаться в зависимости от зеркала.
// Парсер ниже ориентирован на типовую табличную выдачу со ссылками вида /get/...;
// фактические селекторы будут уточнены фикстурами с реальных страниц на этапе
// реализации (см. flibusta_test.go — тесты завязаны на текущую ожидаемую разметку).
package flibusta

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

func (a *Adapter) ID() string             { return "flibusta" }
func (a *Adapter) DisplayName() string    { return "Flibusta" }
func (a *Adapter) DefaultBaseURL() string { return "https://flibusta.site" }

// Search выполняет поиск по запросу query.
func (a *Adapter) Search(ctx context.Context, baseURL, query string) ([]model.Book, error) {
	if strings.TrimSpace(query) == "" {
		return nil, fmt.Errorf("flibusta: empty query")
	}
	endpoint := fmt.Sprintf("%s/fsearch/%s", strings.TrimRight(baseURL, "/"), url.PathEscape(query))
	body, err := a.client.GetBody(ctx, endpoint)
	if err != nil {
		return nil, fmt.Errorf("flibusta search: %w", err)
	}
	return ParseSearchResults(body)
}

// DownloadLinks возвращает ссылки скачивания для книги с идентификатором id.
func (a *Adapter) DownloadLinks(ctx context.Context, baseURL, id string) ([]model.DownloadLink, error) {
	if strings.TrimSpace(id) == "" {
		return nil, fmt.Errorf("flibusta: empty book id")
	}
	endpoint := strings.TrimRight(baseURL, "/") + id
	body, err := a.client.GetBody(ctx, endpoint)
	if err != nil {
		return nil, fmt.Errorf("flibusta download links: %w", err)
	}
	return ParseDownloadLinks(body, baseURL)
}

// ParseSearchResults извлекает книги из HTML выдачи поиска.
func ParseSearchResults(body []byte) ([]model.Book, error) {
	doc, err := html.Parse(bytes.NewReader(body))
	if err != nil {
		return nil, fmt.Errorf("flibusta: parse html: %w", err)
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

// parseRow разбирает одну строку таблицы выдачи. Ожидаемая структура:
// <tr><td>…</td><td><a href="/author/...">Автор</a></td>
//     <td><a href="/get/mirror/ID?fb2=1">Название</a></td>…<td>512 kB</td></tr>
func parseRow(tr *html.Node) (model.Book, bool) {
	var bookLink *html.Node
	var author string
	var sizeText string

	for el := tr.FirstChild; el != nil; el = el.NextSibling {
		if el.Type != html.ElementNode || el.DataAtom != atom.Td {
			continue
		}
		text := strings.TrimSpace(nodeText(el))
		if text != "" && sizeText == "" && looksLikeSize(text) {
			sizeText = text
		}
		for a := el.FirstChild; a != nil; a = a.NextSibling {
			if a.Type != html.ElementNode || a.DataAtom != atom.A {
				continue
			}
			href := attr(a, "href")
			switch {
			case strings.HasPrefix(href, "/get/"):
				if bookLink == nil {
					bookLink = a
				}
			case strings.HasPrefix(href, "/author/") && author == "":
				author = strings.TrimSpace(nodeText(a))
			}
		}
	}
	if bookLink == nil {
		return model.Book{}, false
	}

	href := attr(bookLink, "href")
	title := strings.TrimSpace(nodeText(bookLink))
	if title == "" {
		return model.Book{}, false
	}
	return model.Book{
		ID:     href,
		Title:  title,
		Author: author,
		Format: formatFromHref(href),
		Size:   parseSize(sizeText),
	}, true
}

// ParseDownloadLinks извлекает прямые ссылки на файлы со страницы книги.
func ParseDownloadLinks(body []byte, baseURL string) ([]model.DownloadLink, error) {
	doc, err := html.Parse(bytes.NewReader(body))
	if err != nil {
		return nil, fmt.Errorf("flibusta: parse html: %w", err)
	}
	var links []model.DownloadLink
	var walk func(n *html.Node)
	walk = func(n *html.Node) {
		if n.Type == html.ElementNode && n.DataAtom == atom.A {
			href := attr(n, "href")
			if strings.HasPrefix(href, "/get/") || strings.Contains(href, "/download/") {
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

func formatFromHref(href string) string {
	lower := strings.ToLower(href)
	switch {
	case strings.Contains(lower, "fb2="):
		return "fb2"
	case strings.Contains(lower, "epub="):
		return "epub"
	case strings.Contains(lower, ".pdf"):
		return "pdf"
	case strings.Contains(lower, ".djvu"):
		return "djvu"
	default:
		return ""
	}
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

func looksLikeSize(s string) bool {
	lower := strings.ToLower(s)
	return strings.Contains(lower, "kb") || strings.Contains(lower, "mb") || strings.Contains(lower, "байт")
}

// parseSize парсит «512 kB», «1.5 MB» и т.п. в байты; 0 если не распознано.
func parseSize(s string) int64 {
	lower := strings.ToLower(strings.ReplaceAll(s, "\u00a0", " "))
	if lower == "" {
		return 0
	}
	mult := int64(1)
	switch {
	case strings.Contains(lower, "mb"):
		mult = 1024 * 1024
	case strings.Contains(lower, "kb"):
		mult = 1024
	}
	var num float64
	if _, err := fmt.Sscanf(strings.TrimSpace(lower), "%f", &num); err != nil {
		return 0
	}
	return int64(num * float64(mult))
}