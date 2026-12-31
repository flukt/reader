#!/usr/bin/env bash
# Проверка совместимости нативных библиотек APK со страницами памяти 16 КБ
# (Android 15+; требование Google Play с ноября 2025).
#
# Что проверяется в каждой lib/<ABI>/*.so внутри APK:
#   1. ELF: у всех сегментов PT_LOAD выравнивание p_align >= 16384 (0x4000);
#   2. конгруэнтность сегментов: p_offset ≡ p_vaddr (mod p_align).
# Выравнивание записей .so внутри zip (zipalign -P 16) делает AGP отдельно.
#
# Реализация — python3-разбор program headers (без зависимости от NDK/readelf).
#
# Использование:
#   ./scripts/check-16kb.sh                 # все APK в app/build/outputs/apk
#   ./scripts/check-16kb.sh путь к одному или нескольким .apk
set -uo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"

if [[ $# -gt 0 ]]; then
  APK_LIST=("$@")
else
  # shellcheck disable=SC2207
  mapfile -t APK_LIST < <(find "$ROOT/app/build/outputs/apk" -name "*.apk" 2>/dev/null | sort)
fi

if [[ ${#APK_LIST[@]} -eq 0 ]]; then
  echo "ОШИБКА: APK не найдены — соберите ./gradlew assembleDebug"
  exit 1
fi

python3 - "${APK_LIST[@]}" <<'PYEOF'
import struct
import sys
import zipfile

MIN_ALIGN = 16384  # 16 КБ


def check_so(name: str, data: bytes) -> list[str]:
    """Возвращает список нарушений для одного ELF-файла (ELF32 и ELF64)."""
    problems = []
    if data[:4] != b"\x7fELF":
        return [f"{name}: не ELF"]
    cls = data[4]  # 1 — 32 бита, 2 — 64 бита
    if cls == 1:
        (e_phoff,) = struct.unpack_from("<I", data, 0x1C)
        e_phentsize, e_phnum = struct.unpack_from("<HH", data, 0x2A)
        align_off, fmt64 = 28, False  # ELF32 Phdr: p_flags@24, p_align@28
    elif cls == 2:
        (e_phoff,) = struct.unpack_from("<Q", data, 0x20)
        e_phentsize, e_phnum = struct.unpack_from("<HH", data, 0x36)
        align_off, fmt64 = 48, True
    else:
        return [f"{name}: неизвестный класс ELF {cls}"]
    loads = 0
    for i in range(e_phnum):
        off = e_phoff + i * e_phentsize
        (p_type,) = struct.unpack_from("<I", data, off)
        if p_type != 1:  # PT_LOAD
            continue
        loads += 1
        if fmt64:
            p_offset, p_vaddr = struct.unpack_from("<QQ", data, off + 8)
        else:
            p_offset, p_vaddr = struct.unpack_from("<II", data, off + 4)
        (p_align,) = struct.unpack_from("<Q" if fmt64 else "<I", data, off + align_off)
        if p_align < MIN_ALIGN:
            problems.append(f"{name}: PT_LOAD p_align={hex(p_align)} < {hex(MIN_ALIGN)}")
        elif (p_offset - p_vaddr) % p_align != 0:
            problems.append(f"{name}: PT_LOAD не конгруэнтен (offset={p_offset}, vaddr={p_vaddr})")
    if loads == 0:
        problems.append(f"{name}: нет сегментов PT_LOAD")
    return problems


failed = False
for apk_path in sys.argv[1:]:
    print(f"== {apk_path}")
    try:
        z = zipfile.ZipFile(apk_path)
    except zipfile.BadZipFile as e:
        print(f"  ОШИБКА: не ZIP: {e}")
        failed = True
        continue
    libs = [n for n in z.namelist() if n.startswith("lib/") and n.endswith(".so")]
    if not libs:
        print("  нативных библиотек нет — пропускаю")
        continue
    problems = []
    for lib in sorted(libs):
        problems += check_so(lib, z.read(lib))
    if problems:
        failed = True
        for p in problems:
            print(f"  ❌ {p}")
    else:
        print(f"  ✅ все {len(libs)} библиотек выровнены по 16 КБ")

sys.exit(1 if failed else 0)
PYEOF