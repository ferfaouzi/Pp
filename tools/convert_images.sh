#!/bin/sh
# Convertit les rendus JPEG en WebP (fiche et vignette). Usage : convert_images.sh DOSSIER_RENDUS (Pillow requis)
exec "${PYTHON:-python3}" - "$1" "$(dirname "$0")/../android/app/src/main/assets/demo" <<'P'
import sys, pathlib
from PIL import Image
src, dst = map(pathlib.Path, sys.argv[1:]); (dst/"thumb").mkdir(parents=True, exist_ok=True)
for f in sorted(src.glob("*.jpg")):
    im = Image.open(f).convert("RGB"); im.save(dst/f"{f.stem}.webp", quality=84, method=6)
    im.resize((420, 420), Image.LANCZOS).save(dst/"thumb"/f"{f.stem}.webp", quality=80, method=6)
P
