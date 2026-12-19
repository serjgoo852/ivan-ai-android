#!/usr/bin/env python3
"""Validate the avatar source portrait and aligned full-canvas face masks.

This is a repository asset integrity check; it does not render or modify images.
"""
from pathlib import Path
import struct
import sys

try:
    from PIL import Image
except ImportError as exc:
    raise SystemExit(
        "ERROR: Pillow is required. Install it with: python -m pip install Pillow"
    ) from exc

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "app" / "src" / "main" / "assets"
PORTRAIT = "f057f76e-3300-4d03-8aeb-c550385ad345.png"
MASKS = (
    "avatar_face_masks/face_restore.png",
    "avatar_face_masks/eyes_open.png",
    "avatar_face_masks/eyes_closed.png",
    "avatar_face_masks/mouth_closed.png",
    "avatar_face_masks/mouth_partial.png",
    "avatar_face_masks/mouth_open.png",
)
EXPECTED_SIZE = (1536, 1024)
CROP = (14, 63, 498, 864)  # left, top, right, bottom

def validate_png(path: Path, label: str) -> None:
    if not path.is_file():
        raise ValueError(f"{label}: file is missing: {path.relative_to(ROOT)}")
    try:
        raw = path.read_bytes()
        if len(raw) < 33 or raw[:8] != b"\x89PNG\r\n\x1a\n":
            raise ValueError("not a valid PNG signature")
        bit_depth, color_type = struct.unpack(">BB", raw[24:26])
        if label == "mask" and (bit_depth != 8 or color_type != 6):
            raise ValueError(
                f"mask PNG IHDR must be 8-bit RGBA (bit_depth=8, color_type=6); "
                f"got bit_depth={bit_depth}, color_type={color_type}"
            )
        with Image.open(path) as image:
            if image.format != "PNG":
                raise ValueError(f"expected PNG, got {image.format}")
            if image.size != EXPECTED_SIZE:
                raise ValueError(
                    f"expected canvas {EXPECTED_SIZE[0]}x{EXPECTED_SIZE[1]}, "
                    f"got {image.width}x{image.height}"
                )
            if label == "mask" and image.mode != "RGBA":
                raise ValueError(f"mask must decode as RGBA, got {image.mode}")
            image.verify()
        # Reopen and force full pixel decoding; verify() alone does not decode all pixels.
        with Image.open(path) as image:
            image.load()
            if label == "portrait":
                left, top, right, bottom = CROP
                if not (0 <= left < right <= image.width and
                        0 <= top < bottom <= image.height):
                    raise ValueError(
                        f"crop {CROP} is outside the {image.width}x{image.height} canvas"
                    )
                crop = image.crop(CROP)
                crop.load()
                if crop.size != (484, 801):
                    raise ValueError(
                        f"crop X=14..498, Y=63..864 must be 484x801; got {crop.size}"
                    )
    except Exception as exc:
        raise ValueError(f"{label}: damaged or invalid PNG "
                         f"({path.relative_to(ROOT)}): {exc}") from exc

def main() -> int:
    checks = [(PORTRAIT, "portrait")] + [(name, "mask") for name in MASKS]
    errors = []
    for relative, kind in checks:
        try:
            validate_png(ASSETS / relative, kind)
            print(f"OK: {relative}")
        except ValueError as exc:
            errors.append(str(exc))
            print(f"ERROR: {exc}", file=sys.stderr)
    if errors:
        print(
            f"FAILED: {len(errors)} of {len(checks)} avatar asset checks failed. "
            "Add or repair the listed full-canvas 1536x1024 RGBA 8-bit PNG files.",
            file=sys.stderr,
        )
        return 1
    print(
        "PASS: portrait and all 6 masks decode correctly; "
        "canvas and crop X=14..498, Y=63..864 are valid."
    )
    return 0

if __name__ == "__main__":
    raise SystemExit(main())
