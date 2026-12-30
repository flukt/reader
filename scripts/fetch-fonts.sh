#!/usr/bin/env bash
# Скачивание шрифтов «из коробки» (лицензии OFL) в core/designsystem/src/main/res/font/.
# Источники: репозиторий google/fonts и релизы nerd-fonts (патчи исходных шрифтов,
# лицензия наследуется: JetBrains Mono — OFL 1.1).
#
# Использование: ./scripts/fetch-fonts.sh
# Бинарники не коммитятся (см. .gitignore); скрипт идемпотентен.

set -uo pipefail

REPO_BASE="https://raw.githubusercontent.com/google/fonts/main"
# Пин по тегу релиза nerd-fonts (обновлять осознанно, сверяя лицензию патча).
NERD_FONTS_BASE="https://raw.githubusercontent.com/ryanoasis/nerd-fonts/v3.5.1/patched-fonts"
FONT_DIR="$(cd "$(dirname "$0")/.." && pwd)/core/designsystem/src/main/res/font"

mkdir -p "$FONT_DIR"

# Формат записи: <имя ресурса>|<путь в репозитории google/fonts или абсолютный URL>
FONTS=(
  "pt_serif|ofl/ptserif/PT_Serif-Web-Regular.ttf"
  "pt_serif_bold|ofl/ptserif/PT_Serif-Web-Bold.ttf"
  "pt_sans|ofl/ptsans/PT_Sans-Web-Regular.ttf"
  "pt_sans_bold|ofl/ptsans/PT_Sans-Web-Bold.ttf"
  "literata|ofl/literata/Literata%5Bopsz%2Cwght%5D.ttf"
  "cormorant_garamond|ofl/cormorantgaramond/CormorantGaramond%5Bwght%5D.ttf"
  "rubik|ofl/rubik/Rubik%5Bwght%5D.ttf"
  "jetbrains_mono|ofl/jetbrainsmono/JetBrainsMono%5Bwght%5D.ttf"
  # JetBrainsMono Nerd Font — основной шрифт книги (патч JetBrains Mono, OFL 1.1).
  "jetbrains_mono_nerd|$NERD_FONTS_BASE/JetBrainsMono/Ligatures/JetBrainsMonoNerdFont-Regular.ttf"
  "jetbrains_mono_nerd_bold|$NERD_FONTS_BASE/JetBrainsMono/Ligatures/JetBrainsMonoNerdFont-Bold.ttf"
  "jetbrains_mono_nerd_italic|$NERD_FONTS_BASE/JetBrainsMono/Ligatures/JetBrainsMonoNerdFont-Italic.ttf"
  "jetbrains_mono_nerd_bold_italic|$NERD_FONTS_BASE/JetBrainsMono/Ligatures/JetBrainsMonoNerdFont-BoldItalic.ttf"
)

failed=0
for entry in "${FONTS[@]}"; do
  name="${entry%%|*}"
  path="${entry#*|}"
  target="$FONT_DIR/$name.ttf"

  if [ -s "$target" ]; then
    echo "✓ $name.ttf (уже скачан)"
    continue
  fi

  # Путь может быть относительным (google/fonts) или абсолютным URL (nerd-fonts).
  case "$path" in
    http*) url="$path" ;;
    *) url="$REPO_BASE/$path" ;;
  esac

  if curl -sfL --retry 3 --max-time 60 -o "$target" "$url"; then
    echo "✓ $name.ttf"
  else
    rm -f "$target"
    echo "✗ $name.ttf — не удалось скачать $url" >&2
    failed=$((failed + 1))
  fi
done

if [ "$failed" -gt 0 ]; then
  echo "Внимание: $failed шрифт(ов) не загружено. Приложение откатится на системные шрифты." >&2
fi
echo "Готово. Каталог: $FONT_DIR"