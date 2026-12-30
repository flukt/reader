#!/usr/bin/env bash
# Скачивание шрифтов «из коробки» (лицензии OFL) из репозитория google/fonts
# в core/designsystem/src/main/res/font/.
#
# Использование: ./scripts/fetch-fonts.sh
# Бинарники не коммитятся (см. .gitignore); скрипт идемпотентен.

set -uo pipefail

REPO_BASE="https://raw.githubusercontent.com/google/fonts/main"
FONT_DIR="$(cd "$(dirname "$0")/.." && pwd)/core/designsystem/src/main/res/font"

mkdir -p "$FONT_DIR"

# Формат записи: <имя ресурса>|<путь в репозитории google/fonts>
FONTS=(
  "pt_serif|ofl/ptserif/PT_Serif-Web-Regular.ttf"
  "pt_serif_bold|ofl/ptserif/PT_Serif-Web-Bold.ttf"
  "pt_sans|ofl/ptsans/PT_Sans-Web-Regular.ttf"
  "pt_sans_bold|ofl/ptsans/PT_Sans-Web-Bold.ttf"
  "literata|ofl/literata/Literata%5Bopsz%2Cwght%5D.ttf"
  "cormorant_garamond|ofl/cormorantgaramond/CormorantGaramond%5Bwght%5D.ttf"
  "rubik|ofl/rubik/Rubik%5Bwght%5D.ttf"
  "jetbrains_mono|ofl/jetbrainsmono/JetBrainsMono%5Bwght%5D.ttf"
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

  if curl -sfL --retry 3 --max-time 60 -o "$target" "$REPO_BASE/$path"; then
    echo "✓ $name.ttf"
  else
    rm -f "$target"
    echo "✗ $name.ttf — не удалось скачать $path" >&2
    failed=$((failed + 1))
  fi
done

if [ "$failed" -gt 0 ]; then
  echo "Внимание: $failed шрифт(ов) не загружено. Приложение откатится на системные шрифты." >&2
fi
echo "Готово. Каталог: $FONT_DIR"