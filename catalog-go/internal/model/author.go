package model

// Author — результат поиска по авторам в каталоге.
type Author struct {
	ID        string // идентификатор автора внутри источника (href /a/<ID>)
	Name      string
	BookCount int // количество книг автора; 0 если не указано в выдаче
}
