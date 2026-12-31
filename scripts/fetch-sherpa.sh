#!/usr/bin/env bash
# Скачивание нативных библиотек sherpa-onnx и русской VITS-модели для флейвора full.
#
# Источники (релизы k2-fsa/sherpa-onnx):
#   - sherpa-onnx-v<тег>-android.tar.bz2 — готовые .so для Android (код Apache 2.0);
#   - tts-models/vits-mms-rus.tar.bz2 — модель Meta MMS-TTS rus (~107 МБ).
#
# Лицензии: код sherpa-onnx — Apache 2.0; веса модели MMS-TTS rus — CC-BY-NC 4.0
# (некоммерческие; решение зафиксировано в docs/adr/0004-sherpa-tts.md).
# Скрипт кладёт лицензионное уведомление рядом с моделью в assets.
#
# Использование: ./scripts/fetch-sherpa.sh
# Бинарники не коммитятся (см. .gitignore); скрипт идемпотентен, хэши закреплены ниже.

set -uo pipefail

SHERPA_VERSION="v2.0.4"
SHERPA_URL="https://github.com/k2-fsa/sherpa-onnx/releases/download/${SHERPA_VERSION}/sherpa-onnx-${SHERPA_VERSION}-android.tar.bz2"
SHERPA_SHA256="f173fd0253aba5a2258816a72dc2789e34f9a7ac27d29994e347adb9bdfe7305"

MODEL_NAME="vits-mms-rus.tar.bz2"
MODEL_URL="https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/${MODEL_NAME}"
MODEL_SHA256="16eb92ce701cc95f553147a8fc385befd5bdf778b4e608bff124169731868f65"

MODULE_DIR="$(cd "$(dirname "$0")/.." && pwd)/ai/sherpa-tts/src/main"
JNI_DIR="$MODULE_DIR/jniLibs"
ASSETS_MODELS_DIR="$MODULE_DIR/assets/models"
# Каталог модели в assets (совпадает с SherpaTtsSynthesizer.MODEL_DIR).
MODEL_ASSET_NAME="mms-rus"
# Нативные библиотеки, нужные JNI-обёртке (остальные из архива не нужны).
JNI_LIBS=("libsherpa-onnx-jni.so" "libonnxruntime.so")
ABIS=("arm64-v8a" "x86_64")

TMP_DIR="$(mktemp -d)"
trap 'rm -rf "$TMP_DIR"' EXIT

download() {
  local url="$1" target="$2" expected="$3" name="$4"
  if [[ -f "$target" ]]; then
    echo "== $target уже скачан, проверяю хэш"
  else
    echo "== Скачиваю $name"
    curl -sL --retry 3 --max-time 900 "$url" -o "$target" || { echo "ОШИБКА: загрузка $name"; return 1; }
  fi
  local actual
  actual="$(sha256sum "$target" | cut -d' ' -f1)"
  if [[ "$actual" != "$expected" ]]; then
    echo "ОШИБКА: хэш $name не совпадает (ожидалось $expected, получен $actual)"
    rm -f "$target"
    return 1
  fi
  echo "== Хэш $name совпал"
}

failed=0

# 1. Нативные .so: распаковываем только нужные ABI и библиотеки.
download "$SHERPA_URL" "$TMP_DIR/sherpa-android.tar.bz2" "$SHERPA_SHA256" "sherpa-onnx $SHERPA_VERSION (android)" || failed=1
if [[ $failed -eq 0 ]]; then
  for abi in "${ABIS[@]}"; do
    mkdir -p "$JNI_DIR/$abi"
    for lib in "${JNI_LIBS[@]}"; do
      tar xjf "$TMP_DIR/sherpa-android.tar.bz2" -C "$TMP_DIR" "./jniLibs/$abi/$lib" || { echo "ОШИБКА: распаковка $abi/$lib"; failed=1; break; }
      [[ $failed -eq 0 ]] && cp "$TMP_DIR/jniLibs/$abi/$lib" "$JNI_DIR/$abi/"
    done
  done
fi

# 2. Модель MMS-TTS rus: в assets/models/<имя>/ только model.onnx + tokens.txt.
download "$MODEL_URL" "$TMP_DIR/model.tar.bz2" "$MODEL_SHA256" "модель $MODEL_NAME" || failed=1
if [[ $failed -eq 0 ]]; then
  rm -rf "$ASSETS_MODELS_DIR/$MODEL_ASSET_NAME"
  mkdir -p "$ASSETS_MODELS_DIR/$MODEL_ASSET_NAME"
  tar xjf "$TMP_DIR/model.tar.bz2" -C "$TMP_DIR" || { echo "ОШИБКА: распаковка модели"; failed=1; }
  if [[ $failed -eq 0 ]]; then
    src="$TMP_DIR/vits-mms-rus"
    [[ -f "$src/model.onnx" && -f "$src/tokens.txt" ]] || { echo "ОШИБКА: в архиве модели нет model.onnx/tokens.txt"; failed=1; }
  fi
  if [[ $failed -eq 0 ]]; then
    cp "$src/model.onnx" "$src/tokens.txt" "$ASSETS_MODELS_DIR/$MODEL_ASSET_NAME/"
    # Лицензионное уведомление (CC-BY-NC 4.0, ADR 0004).
    cat > "$ASSETS_MODELS_DIR/$MODEL_ASSET_NAME/LICENSE-NOTES.txt" <<'NOTICE'
Модель речи: Meta MMS-TTS (vits-mms-rus), конвертация k2-fsa/sherpa-onnx.
Исходник: https://huggingface.co/facebook/mms-tts (models/rus/G_100000.pth)
Лицензия весов: CC-BY-NC 4.0 — некоммерческое использование.
Решение о применении: docs/adr/0004-sherpa-tts.md в репозитории reader.
NOTICE
  fi
fi

if [[ $failed -ne 0 ]]; then
  echo "ИТОГ: есть ошибки — см. выше"
  exit 1
fi

echo "ИТОГ: нативные библиотеки и модель на месте:"
echo "  $JNI_DIR/{arm64-v8a,x86_64}/"
echo "  $ASSETS_MODELS_DIR/$MODEL_ASSET_NAME/"
echo "Соберите флейвор full: ./gradlew assembleFullDebug"
