#!/usr/bin/env python3
"""Create aligned, transparent RGBA starter canvases for Ivan's avatar layers.

These are deliberately EMPTY templates, not inferred facial artwork. A single
portrait cannot safely provide genuine open/closed eye or mouth expressions.
The transparent alpha channel makes them harmless when composited: they do not
cover or shift the original portrait. Paint the required facial pixels into
these full-canvas files before enabling facial animation.
"""
from pathlib import Path
import struct
import zlib

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / "app/src/main/assets/f057f76e-3300-4d03-8aeb-c550385ad345.png"
OUT = ROOT / "app/src/main/assets/avatar_face_masks"
WIDTH, HEIGHT = 1536, 1024
NAMES = (
    "face_restore.png",
    "eyes_open.png",
    "eyes_closed.png",
    "mouth_closed.png",
    "mouth_partial.png",
    "mouth_open.png",
)

def png_chunk(kind: bytes, data: bytes) -> bytes:
    payload = kind + data
    return struct.pack(">I", len(data)) + payload + struct.pack(">I", zlib.crc32(payload) & 0xffffffff)

def write_transparent_rgba(path: Path) -> None:
    # PNG color type 6 = RGBA; bit depth 8. Each scanline uses filter 0.
    row = b"\x00" + (b"\x00" * WIDTH * 4)
    raw = row * HEIGHT
    png = (
        b"\x89PNG\r\n\x1a\n"
        + png_chunk(b"IHDR", struct.pack(">IIBBBBB", WIDTH, HEIGHT, 8, 6, 0, 0, 0))
        + png_chunk(b"IDAT", zlib.compress(raw, 9))
        + png_chunk(b"IEND", b"")
    )
    path.write_bytes(png)

def main() -> None:
    if not SOURCE.is_file():
        raise SystemExit(f"Исходный портрет не найден: {SOURCE}")
    header = SOURCE.read_bytes()[:24]
    if len(header) < 24 or header[:8] != b"\x89PNG\r\n\x1a\n":
        raise SystemExit("Исходный портрет не является корректным PNG")
    width, height = struct.unpack(">II", header[16:24])
    if (width, height) != (WIDTH, HEIGHT):
        raise SystemExit(f"Неверный размер исходного портрета: {width}x{height}; ожидался 1536x1024")
    OUT.mkdir(parents=True, exist_ok=True)
    for name in NAMES:
        write_transparent_rgba(OUT / name)
        print(f"Создано: {OUT / name} ({WIDTH}x{HEIGHT}, RGBA-8, transparent)")
    print("Готовы только пустые шаблоны. Реальные пиксели мимики нужно нарисовать отдельно.")
    print("Координаты исходного холста сохранены; кроп X=14..498, Y=63..864 не применяется и не меняется.")

if __name__ == "__main__":
    main()
