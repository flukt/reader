// Package zlibrary — адаптер поиска по Z-Library (https://z-library.sk).
//
// ВНИМАНИЕ: Z-Library активно меняет домены и разметку; парсер ориентирован на
// карточки выдачи со ссылками вида /book/.... Селекторы будут уточнены фикстурами
// с реальных страниц на этапе реализации (см. zlibrary_test.go).
package zlibrary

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

func (a *Adapter) ID() string             { return "zlibrary" }
func (a *Adapter) DisplayName() string    { return "Z-Library" }
func (a *Adapter) DefaultBaseURL() string { return "https://z-library.sk" }

// Search выполняет поиск по запросу query.
func (a *Adapter) Search(ctx context.Context, baseURL, query string) ([]model.Book, error) {
	if strings.TrimSpace(query) == "" {
		return nil, fmt.Errorf("zlibrary: empty query")
	}
	endpoint := fmt.Sprintf("%s/s/%s", strings.TrimRight(baseURL, "/"), url.PathEscape(query))
	body, err := a.client.GetBody(ctx, endpoint)
	if err != nil {
		return nil, fmt.Errorf("zlibrary search: %w", err)
	}
	return ParseSearchResults(body)
}

// DownloadLinks возвращает ссылки скачивания для книги с идентификатором id.
func (a *Adapter) DownloadLinks(ctx context.Context, baseURL, id string) ([]model.DownloadLink, error) {
	if strings.TrimSpace(id) == "" {
		return nil, fmt.Errorf("zlibrary: empty book id")
	}
	endpoint := strings.TrimRight(baseURL, "/") + "/book/" + url.PathEscape(id)
	body, err := a.client.GetBody(ctx, endpoint)
	if err != nil {
		return nil, fmt.Errorf("zlibrary download links: %w", err)
	}
	return ParseDownloadLinks(body)
}

// ParseSearchResults извлекает книги из HTML выдачи. Ожидаемая структура карточки:
// <div class="result-item"> … <a href="/book/ID">Название</a> … <span class="author">Автор</span> … </div>
func ParseSearchResults(body []byte) ([]model.Book, error) {
	doc, err := html.Parse(bytes.NewReader(body))
	if err != nil {
		return nil, fmt.Errorf("zlibrary: parse html: %w", err)
	}
	var books []model.Book
	var walk func(n *html.Node)
	walk = func(n *html.Node) {
		if n.Type == html.ElementNode && n.DataAtom == atom.Div && strings.Contains(attr(n, "class"), "result-item") {
			if b, ok := parseCard(n); ok {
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

func parseCard(card *html.Node) (model.Book, bool) {
	var titleLink *html.Node
	var author string

	var walk func(n *html.Node)
	walk = func(n *html.Node) {
		if n.Type == html.ElementNode {
			switch {
			case n.DataAtom == atom.A && titleLink == nil && strings.HasPrefix(attr(n, "href"), "/book/"):
				titleLink = n
			case (n.DataAtom == atom.Span || n.DataAtom == atom.A) && author == "" &&
				strings.Contains(attr(n, "class"), "author"):
				author = strings.TrimSpace(nodeText(n))
			}
		}
		for c := n.FirstChild; c != nil; c = c.NextSibling {
			walk(c)
		}
	}
	walk(card)

	if titleLink == nil {
		return model.Book{}, false
	}
	title := strings.TrimSpace(nodeText(titleLink))
	if title == "" {
		return model.Book{}, false
	}
	href := attr(titleLink, "href")
	return model.Book{
		ID:     strings.TrimPrefix(href, "/book/"),
		Title:  title,
		Author: author,
	}, true
}

// ParseDownloadLinks извлекает ссылки на файлы со страницы книги.
func ParseDownloadLinks(body []byte) ([]model.DownloadLink, error) {
	doc, err := html.Parse(bytes.NewReader(body))
	if err != nil {
		return nil, fmt.Errorf("zlibrary: parse html: %w", err)
	}
	var links []model.DownloadLink
	var walk func(n *html.Node)
	walk = func(n *html.Node) {
		if n.Type == html.ElementNode && n.DataAtom == atom.A {
			href := attr(n, "href")
			if strings.Contains(href, "/download/") || strings.Contains(href, "dc.py") || strings.Contains(href, "book/") && strings.Contains(strings.ToLower(attr(n, "class")), "download") {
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