# Шрифты «из коробки»

Бинарные файлы шрифтов в этот каталог **не коммитятся** (см. .gitignore).
Восстановите их скриптом:

```sh
./scripts/fetch-fonts.sh
```

Скрипт скачивает шрифты с лицензией OFL из репозитория google/fonts:

| Ресурс               | Шрифт              | Лицензия |
|----------------------|--------------------|----------|
| pt_serif.ttf         | PT Serif           | OFL      |
| pt_sans.ttf          | PT Sans            | OFL      |
| literata.ttf         | Literata           | OFL      |
| cormorant_garamond.ttf | Cormorant Garamond | OFL    |
| rubik.ttf            | Rubik              | OFL      |
| jetbrains_mono.ttf   | JetBrains Mono     | OFL      |

TODO(реализация): добавить bold/italic-варианты через font-family XML-ресурсы.