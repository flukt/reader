// Package flibusta — адаптер поиска по Flibusta (https://flibusta.site).
//
// Разметка проверена по живому сайту (снимки в testdata/, 30.12.2026):
//
//   - Поиск: GET /booksearch?ask=<query>. Выдача — секция <h3> «Найденные книги»
//     со списком <ul><li>; каждая книга:
//     <li><a href="/b/ID">заголовок (возможны span-подсветки)</a> - <a href="/a/AID">автор</a></li>.
//     В секциях серий (<a href="/sequence/...">) и писателей (<a href="/a/...">) ссылок /b/ нет,
//     поэтому фильтр по href вида /b/<число> достаточно. Формат и размер в выдаче не показываются.
//   - Страница книги /b/<ID>: блок издания содержит <span style=size>3435K, 403 с.</span>
//     (атрибут style со значением "size") и ссылки /b/<ID>/read (online-чтение, пропускаем),
//     /b/<ID>/fb2, /b/<ID>/epub, /b/<ID>/mobi и т.п. — формат в последнем сегменте пути;
//     для компиляций вместо форматов одна ссылка /b/<ID>/download (формат неизвестен).
//   - Поиск по авторам: та же выдача /booksearch?ask=..., секция писателей — <li> с
//     <a href="/a/AID">имя</a> и счётчиком «(N книги)»; в записях книг есть и /a/-ссылка,
//     но там есть и /b/-ссылка, поэтому фильтр «есть /a/ и нет /b/» достаточно.
//   - Страница автора /a/<ID>: имя — в <title> («Имя | Флибуста»); основной список книг
//     лежит внутри <form method="POST" action="/a/<ID>"> (записи: заголовок /b/<ID>,
//     блок издания <span style=size>, ссылки форматов; серии — <a href="/s/..."> с жанрами).
//     Вне формы на странице встречаются ссылки на книги в боковых блоках («Впечатления
//     о книгах» и т.п.) — их исключаем обходом только поддерева формы; запасной путь без
//     формы принимает лишь записи с <span style=size> сразу после заголовка.
package flibusta

import (
	"bytes"
	"context"
	"fmt"
	"net/url"
	"regexp"
	"strconv"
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

func (a *Adapter) ID() string          { return "flibusta" }
func (a *Adapter) DisplayName() string { return "Flibusta" }
func (a *Adapter) DefaultBaseURL() string {
	return "https://flibusta.site"
}

// Search выполняет поиск по запросу query.
func (a *Adapter) Search(ctx context.Context, baseURL, query string) ([]model.Book, error) {
	if strings.TrimSpace(query) == "" {
		return nil, fmt.Errorf("flibusta: empty query")
	}
	endpoint := fmt.Sprintf("%s/booksearch?ask=%s", strings.TrimRight(baseURL, "/"), url.QueryEscape(query))
	body, err := a.client.GetBody(ctx, endpoint)
	if err != nil {
		return nil, fmt.Errorf("flibusta search: %w", err)
	}
	return ParseSearchResults(body)
}

// SearchAuthors выполняет поиск по авторам: та же выдача /booksearch?ask=...,
// но извлекается секция писателей (реализует registry.AuthorSearcher).
func (a *Adapter) SearchAuthors(ctx context.Context, baseURL, query string) ([]model.Author, error) {
	if strings.TrimSpace(query) == "" {
		return nil, fmt.Errorf("flibusta: empty query")
	}
	endpoint := fmt.Sprintf("%s/booksearch?ask=%s", strings.TrimRight(baseURL, "/"), url.QueryEscape(query))
	body, err := a.client.GetBody(ctx, endpoint)
	if err != nil {
		return nil, fmt.Errorf("flibusta search authors: %w", err)
	}
	return ParseAuthors(body)
}

// AuthorBooks возвращает список книг автора с страницы /a/<ID>
// (реализует registry.AuthorBooksProvider; идентификатор — путь вида /a/<ID> или просто <ID>).
func (a *Adapter) AuthorBooks(ctx context.Context, baseURL, authorID string) ([]model.Book, error) {
	authorPath := authorPathFromID(authorID)
	if authorPath == "" {
		return nil, fmt.Errorf("flibusta: empty author id")
	}
	endpoint := strings.TrimRight(baseURL, "/") + authorPath
	body, err := a.client.GetBody(ctx, endpoint)
	if err != nil {
		return nil, fmt.Errorf("flibusta author books: %w", err)
	}
	return ParseAuthorBooks(body)
}

// DownloadLinks возвращает ссылки скачивания для книги с идентификатором id
// (путь вида /b/<ID> из результатов поиска или просто <ID>).
func (a *Adapter) DownloadLinks(ctx context.Context, baseURL, id string) ([]model.DownloadLink, error) {
	bookPath := bookPathFromID(id)
	if bookPath == "" {
		return nil, fmt.Errorf("flibusta: empty book id")
	}
	endpoint := strings.TrimRight(baseURL, "/") + bookPath
	body, err := a.client.GetBody(ctx, endpoint)
	if err != nil {
		return nil, fmt.Errorf("flibusta download links: %w", err)
	}
	return ParseDownloadLinks(body, baseURL)
}

// ParseSearchResults извлекает книги из HTML выдачи поиска /booksearch?ask=...
func ParseSearchResults(body []byte) ([]model.Book, error) {
	doc, err := html.Parse(bytes.NewReader(body))
	if err != nil {
		return nil, fmt.Errorf("flibusta: parse html: %w", err)
	}
	var books []model.Book
	var walk func(n *html.Node)
	walk = func(n *html.Node) {
		if n.Type == html.ElementNode && n.DataAtom == atom.Li {
			if b, ok := parseBookItem(n); ok {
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

// parseBookItem разбирает один <li> выдачи. Ожидаемая структура:
//
//	<li><a href="/b/ID">«<span …>Название</span>»</a> - <a href="/a/AID">Автор</a></li>
//
// Заголовок может содержать span-подсветки совпадений — nodeText склеивает их корректно.
// Ссылки /b/ встречаются только в секции книг, поэтому фильтр по href достаточен.
func parseBookItem(li *html.Node) (model.Book, bool) {
	var titleLink *html.Node
	var author string

	var walk func(n *html.Node)
	walk = func(n *html.Node) {
		if n.Type == html.ElementNode && n.DataAtom == atom.A {
			href := attr(n, "href")
			if titleLink == nil && bookPathFromHref(href) != "" {
				titleLink = n
			} else if author == "" && strings.HasPrefix(href, "/a/") {
				author = strings.TrimSpace(nodeText(n))
			}
		}
		for c := n.FirstChild; c != nil; c = c.NextSibling {
			walk(c)
		}
	}
	walk(li)

	if titleLink == nil {
		return model.Book{}, false
	}
	title := strings.TrimSpace(nodeText(titleLink))
	if title == "" {
		return model.Book{}, false
	}
	return model.Book{
		ID:     bookPathFromHref(attr(titleLink, "href")),
		Title:  title,
		Author: author,
		// Формат и размер в выдаче поиска не показываются — уточняются на странице книги.
	}, true
}

// ParseAuthors извлекает авторов из HTML выдачи поиска /booksearch?ask=...
// (секция писателей; см. описание пакета).
func ParseAuthors(body []byte) ([]model.Author, error) {
	doc, err := html.Parse(bytes.NewReader(body))
	if err != nil {
		return nil, fmt.Errorf("flibusta: parse html: %w", err)
	}
	var authors []model.Author
	var walk func(n *html.Node)
	walk = func(n *html.Node) {
		if n.Type == html.ElementNode && n.DataAtom == atom.Li {
			if a, ok := parseAuthorItem(n); ok {
				authors = append(authors, a)
			}
		}
		for c := n.FirstChild; c != nil; c = c.NextSibling {
			walk(c)
		}
	}
	walk(doc)
	return authors, nil
}

// authorBookCountRe — счётчик книг в записи писателя: «(3 книги)», «(1 книга)», «(12 книг)».
var authorBookCountRe = regexp.MustCompile(`(\d+)\s*книг`)

// parseAuthorItem разбирает один <li> выдачи как запись писателя:
// есть /a/-ссылка (имя автора) и нет /b/-ссылки (иначе это запись книги —
// в ней /a/-ссылка стоит после дефиса как автор издания).
func parseAuthorItem(li *html.Node) (model.Author, bool) {
	var authorPath, name string
	hasBookLink := false

	var walk func(n *html.Node)
	walk = func(n *html.Node) {
		if n.Type == html.ElementNode && n.DataAtom == atom.A {
			href := attr(n, "href")
			switch {
			case bookPathFromHref(href) != "":
				hasBookLink = true
			case authorPath == "" && authorPathFromHref(href) != "":
				authorPath = authorPathFromHref(href)
				name = strings.TrimSpace(nodeText(n))
			}
		}
		for c := n.FirstChild; c != nil; c = c.NextSibling {
			walk(c)
		}
	}
	walk(li)

	if authorPath == "" || hasBookLink || name == "" {
		return model.Author{}, false
	}
	count := 0
	if m := authorBookCountRe.FindStringSubmatch(nodeText(li)); m != nil {
		count, _ = strconv.Atoi(m[1]) // regex гарантирует число; переполнение → 0
	}
	return model.Author{
		ID:        strings.TrimPrefix(authorPath, "/a/"),
		Name:      name,
		BookCount: count,
	}, true
}

// ParseAuthorBooks извлекает книги со страницы автора /a/<ID>.
// Основной список берётся из поддерева <form method="POST" action="/a/..."> (боковые
// блоки со ссылками на книги исключаются). Если форма не найдена — обход всего
// документа, но принимаются только записи с блоком издания <span style=size>
// сразу после заголовка (у боковых ссылок его нет).
func ParseAuthorBooks(body []byte) ([]model.Book, error) {
	doc, err := html.Parse(bytes.NewReader(body))
	if err != nil {
		return nil, fmt.Errorf("flibusta: parse html: %w", err)
	}
	authorName := extractPageTitle(doc)

	listRoot := findBookListForm(doc)
	requireSize := listRoot == nil
	root := doc
	if listRoot != nil {
		root = listRoot
	}

	var books []model.Book
	cur := -1 // индекс текущей книги в books (-1 — ещё не задана)

	var walk func(n *html.Node)
	walk = func(n *html.Node) {
		if n.Type == html.ElementNode {
			switch n.DataAtom {
			case atom.A:
				href := attr(n, "href")
				if p := bookPathFromHref(href); p != "" {
					title := strings.TrimSpace(nodeText(n))
					if title != "" && (!requireSize || nextElementSiblingIsSizeSpan(n)) {
						books = append(books, model.Book{ID: p, Title: title, Author: authorName})
						cur = len(books) - 1
						return // в заголовке книги вложенных ссылок нет
					}
				} else if format, ok := downloadFormatFromHref(href); ok && cur >= 0 && books[cur].Format == "" {
					books[cur].Format = format
				}
			case atom.Span:
				if attr(n, "style") == "size" && cur >= 0 && books[cur].Size == 0 {
					books[cur].Size = parseSize(nodeText(n))
				}
			}
		}
		for c := n.FirstChild; c != nil; c = c.NextSibling {
			walk(c)
		}
	}
	walk(root)
	return books, nil
}

// findBookListForm ищет в дереве форму основного списка книг автора:
// <form method="POST" action="/a/..."> (форма сортировки выше — без method=POST).
func findBookListForm(doc *html.Node) *html.Node {
	var found *html.Node
	var walk func(n *html.Node)
	walk = func(n *html.Node) {
		if found != nil {
			return
		}
		if n.Type == html.ElementNode && n.DataAtom == atom.Form &&
			attr(n, "method") == "POST" && strings.HasPrefix(attr(n, "action"), "/a/") {
			found = n
			return
		}
		for c := n.FirstChild; c != nil; c = c.NextSibling {
			walk(c)
		}
	}
	walk(doc)
	return found
}

// nextElementSiblingIsSizeSpan — следующий элементный сосед узла (пробельный текст
// пропускается) — блок издания <span style=size>: признак записи книги на странице автора.
func nextElementSiblingIsSizeSpan(n *html.Node) bool {
	for c := n.NextSibling; c != nil; c = c.NextSibling {
		if c.Type == html.TextNode && strings.TrimSpace(c.Data) == "" {
			continue
		}
		return c.Type == html.ElementNode && c.DataAtom == atom.Span && attr(c, "style") == "size"
	}
	return false
}

// extractPageTitle извлекает имя автора из <title> страницы: «Имя | Флибуста» → «Имя».
// В дереве первый <title> — заголовок документа (svg-подписи оценок идут позже).
func extractPageTitle(doc *html.Node) string {
	var titleText string
	var walk func(n *html.Node)
	walk = func(n *html.Node) {
		if titleText != "" {
			return
		}
		if n.Type == html.ElementNode && n.DataAtom == atom.Title {
			titleText = strings.TrimSpace(nodeText(n))
			return
		}
		for c := n.FirstChild; c != nil; c = c.NextSibling {
			walk(c)
		}
	}
	walk(doc)
	if i := strings.Index(titleText, "|"); i >= 0 {
		titleText = titleText[:i]
	}
	return strings.TrimSpace(titleText)
}

// authorPathFromHref возвращает нормализованный путь автора /a/<ID> из href ссылки,
// если тот ведёт на автора (/a/<число>, без вложенных сегментов), иначе "".
func authorPathFromHref(href string) string {
	if !strings.HasPrefix(href, "/a/") {
		return ""
	}
	rest := href[len("/a/"):]
	if i := strings.IndexAny(rest, "?#"); i >= 0 {
		rest = rest[:i]
	}
	if !isDigits(rest) {
		return ""
	}
	return "/a/" + rest
}

// authorPathFromID нормализует идентификатор автора к пути /a/<ID>:
// принимает как «/a/6759», так и «6759».
func authorPathFromID(id string) string {
	id = strings.TrimSpace(id)
	if id == "" {
		return ""
	}
	if p := authorPathFromHref(id); p != "" {
		return p
	}
	if isDigits(id) {
		return "/a/" + id
	}
	// Неизвестный формат — используем как есть (на случай изменений разметки).
	if !strings.HasPrefix(id, "/") {
		return "/" + id
	}
	return id
}

// ParseDownloadLinks извлекает ссылки скачивания со страницы книги /b/<ID>.
// Формат берётся из последнего сегмента пути (/b/890864/fb2 -> fb2); ссылка /read пропускается.
// Размер издания (<span style=size>3435K, 403 с.</span>) проставляется всем ссылкам:
// на странице книги один блок издания, отдельных размеров по форматам нет.
func ParseDownloadLinks(body []byte, baseURL string) ([]model.DownloadLink, error) {
	doc, err := html.Parse(bytes.NewReader(body))
	if err != nil {
		return nil, fmt.Errorf("flibusta: parse html: %w", err)
	}

	// Размер издания: первый <span> с атрибутом style="size" (в разметке — <span style=size>).
	size := int64(0)
	var walkSize func(n *html.Node)
	walkSize = func(n *html.Node) {
		if size != 0 {
			return
		}
		if n.Type == html.ElementNode && n.DataAtom == atom.Span && attr(n, "style") == "size" {
			size = parseSize(nodeText(n))
			return
		}
		for c := n.FirstChild; c != nil; c = c.NextSibling {
			walkSize(c)
		}
	}
	walkSize(doc)

	var links []model.DownloadLink
	seen := map[string]bool{}
	var walk func(n *html.Node)
	walk = func(n *html.Node) {
		if n.Type == html.ElementNode && n.DataAtom == atom.A {
			href := attr(n, "href")
			if format, ok := downloadFormatFromHref(href); ok {
				abs := href
				if strings.HasPrefix(href, "/") {
					abs = strings.TrimRight(baseURL, "/") + href
				}
				if !seen[abs] {
					seen[abs] = true
					links = append(links, model.DownloadLink{URL: abs, Format: format, Size: size})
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

// downloadFormatFromHref возвращает формат файла из ссылки /b/<ID>/<format>.
// Ссылка /b/<ID>/read (online-чтение) не подходит; для /b/<ID>/download (архив
// всего издания — компиляции, формат в URL неизвестен) ссылка возвращается
// с пустым форматом.
func downloadFormatFromHref(href string) (string, bool) {
	if !strings.HasPrefix(href, "/b/") {
		return "", false
	}
	rest := href[len("/b/"):]
	if i := strings.IndexAny(rest, "?#"); i >= 0 {
		rest = rest[:i]
	}
	parts := strings.SplitN(rest, "/", 2)
	if len(parts) != 2 || !isDigits(parts[0]) {
		return "", false
	}
	format := strings.ToLower(parts[1])
	switch format {
	case "read":
		return "", false // online-чтение — не скачивание
	case "download":
		return "", true // архив издания (компиляции): формат неизвестен из URL
	}
	return format, true
}

// bookPathFromHref возвращает нормализованный путь книги /b/<ID> из href ссылки,
// если тот ведёт на книгу (/b/<число>, без вложенных сегментов), иначе "".
func bookPathFromHref(href string) string {
	if !strings.HasPrefix(href, "/b/") {
		return ""
	}
	rest := href[len("/b/"):]
	if i := strings.IndexAny(rest, "?#"); i >= 0 {
		rest = rest[:i]
	}
	if !isDigits(rest) {
		return ""
	}
	return "/b/" + rest
}

// bookPathFromID нормализует идентификатор книги к пути /b/<ID>:
// принимает как «/b/890864», так и «890864».
func bookPathFromID(id string) string {
	id = strings.TrimSpace(id)
	if id == "" {
		return ""
	}
	if p := bookPathFromHref(id); p != "" {
		return p
	}
	if isDigits(id) {
		return "/b/" + id
	}
	// Неизвестный формат — используем как есть (на случай изменений разметки).
	if !strings.HasPrefix(id, "/") {
		return "/" + id
	}
	return id
}

func isDigits(s string) bool {
	if s == "" {
		return false
	}
	for _, r := range s {
		if r < '0' || r > '9' {
			return false
		}
	}
	return true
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

// sizeRe — число с необязательным суффиксом единицы измерения в начале строки:
// «3435K», «512 kB», «2.4 MB», «7 МБ» и т.п.
var sizeRe = regexp.MustCompile(`^([0-9]+(?:[.,][0-9]+)?)\s*(кб|kb|k|мб|mb|m|гб|gb|g|байт)?`)

// parseSize парсит «512 kB», «2.4 MB», «3435K» и т.п. в байты; 0 если не распознано.
// Число без единицы измерения считается в байтах (старое поведение).
func parseSize(s string) int64 {
	m := sizeRe.FindStringSubmatch(strings.ToLower(strings.ReplaceAll(s, "\u00a0", " ")))
	if m == nil {
		return 0
	}
	num, err := strconv.ParseFloat(strings.ReplaceAll(m[1], ",", "."), 64)
	if err != nil {
		return 0
	}
	mult := int64(1)
	switch m[2] {
	case "кб", "kb", "k":
		mult = 1024
	case "мб", "mb", "m":
		mult = 1024 * 1024
	case "гб", "gb", "g":
		mult = 1024 * 1024 * 1024
	}
	return int64(num * float64(mult))
}
