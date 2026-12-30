// Package model — общие типы предметной области каталогов книг.
package model

// Book — результат поиска в каталоге.
type Book struct {
	ID     string // идентификатор книги внутри источника (href/md5/id)
	Title  string
	Author string
	Format string // epub | fb2 | pdf | djvu | "" если неизвестен
	Size   int64  // размер в байтах, 0 если неизвестен
}

// DownloadLink — ссылка на скачивание книги.
type DownloadLink struct {
	URL    string
	Format string
	Size   int64
}
