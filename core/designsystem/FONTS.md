# Шрифты «из коробки»

Бинарники шрифтов не коммитятся (см. `.gitignore`); восстанавливаются скриптом
`scripts/fetch-fonts.sh` из корня репозитория.

## Лицензии

| Шрифт | Ресурсы | Лицензия | Источник |
|-------|---------|----------|----------|
| PT Serif / PT Sans | `pt_serif*`, `pt_sans*` | OFL 1.1 | google/fonts |
| Literata | `literata` | OFL 1.1 | google/fonts |
| Cormorant Garamond | `cormorant_garamond` | OFL 1.1 | google/fonts |
| Rubik | `rubik` | OFL 1.1 | google/fonts |
| JetBrains Mono | `jetbrains_mono` | OFL 1.1 | google/fonts |
| JetBrainsMono Nerd Font | `jetbrains_mono_nerd*` | OFL 1.1 (патч JetBrains Mono, лицензия наследуется) | ryanoasis/nerd-fonts v3.5.1 |

JetBrainsMono Nerd Font — основной шрифт текста книги по умолчанию
(`ReaderSettings.fontFamilyId`). Мультстили подключаются по конвенции имён
(`<id>_bold`, `<id>_italic`, `<id>_bold_italic`) — см. `BundledFonts.resolve`.