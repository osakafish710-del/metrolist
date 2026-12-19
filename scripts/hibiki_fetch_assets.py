#!/usr/bin/env python3
"""Fetch Hibiki binary assets that are not committed to the fork.

The GitHub integration used to push the Hibiki diff only accepts UTF-8 text
files, so the bundled fonts (~25 MB) and the app icon PNG are produced here
instead of being pushed:

- Fonts are downloaded from the official google/fonts repository (OFL) into
  shared/src/commonMain/composeResources/font/, with each OFL.txt placed in
  composeResources/files/licenses/hibiki-<name>/ so the license ships with
  the app.
- The app icon is generated with Audiowide (also fetched from google/fonts):
  white "hibiki" text on a vertical purple gradient, 1024x1024, written to
  iosApp/Assets.xcassets/AppIcon.appiconset/AppIcon.png.

Run before building: python3 scripts/hibiki_fetch_assets.py
Pillow is required for icon generation; if it is missing the script tries to
install it itself (pip --user, pip --break-system-packages, then a throwaway
venv + re-exec), so the CI workflow does not need its own pip step to work.
"""

from __future__ import annotations

import io
import os
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
FONT_DIR = ROOT / "shared/src/commonMain/composeResources/font"
LICENSE_DIR = ROOT / "shared/src/commonMain/composeResources/files/licenses"
ICON_PATH = ROOT / "iosApp/Assets.xcassets/AppIcon.appiconset/AppIcon.png"
BASE = "https://raw.githubusercontent.com/google/fonts/main/ofl"

# (google/fonts directory, font file, destination file name, license URL or None)
# google/fonts has no OFL.txt for mplusrounded1c, so its license comes from
# the upstream M+ FONTS repository.
FONTS = [
    ("dotgothic16", "DotGothic16-Regular.ttf", "hibiki_dotgothic.ttf", None),
    ("kaiseidecol", "KaiseiDecol-Regular.ttf", "hibiki_kaisei_decol.ttf", None),
    (
        "mplusrounded1c",
        "MPLUSRounded1c-Regular.ttf",
        "hibiki_mplus_rounded.ttf",
        "https://raw.githubusercontent.com/coz-m/MPLUS_FONTS/master/OFL.txt",
    ),
    ("rampartone", "RampartOne-Regular.ttf", "hibiki_rampart.ttf", None),
    ("shipporimincho", "ShipporiMincho-Regular.ttf", "hibiki_shippori_mincho.ttf", None),
    ("yuseimagic", "YuseiMagic-Regular.ttf", "hibiki_yusei_magic.ttf", None),
    ("zendots", "ZenDots-Regular.ttf", "hibiki_zen_dots.ttf", None),
]

ICON_FONT = ("audiowide", "Audiowide-Regular.ttf")
ICON_SIZE = 1024
ICON_TEXT = "hibiki"
ICON_TEXT_WIDTH = 600
GRADIENT_TOP = (120, 80, 220)
GRADIENT_BOTTOM = (60, 40, 150)


def download(url: str) -> bytes:
    """Download with retries; on failure exit naming the URL and the cause."""
    last_error: Exception | None = None
    for attempt in range(1, 4):
        try:
            request = urllib.request.Request(
                url, headers={"User-Agent": "hibiki-fetch-assets"}
            )
            with urllib.request.urlopen(request, timeout=120) as response:
                return response.read()
        except urllib.error.HTTPError as error:
            last_error = error
            print(f"download attempt {attempt}/3 failed: HTTP {error.code} {url}")
            if error.code in (403, 404):
                break  # Retrying will not fix a missing/forbidden file.
        except (urllib.error.URLError, TimeoutError, ConnectionError) as error:
            last_error = error
            print(f"download attempt {attempt}/3 failed: {error} ({url})")
        if attempt < 3:
            time.sleep(2 * attempt)
    raise SystemExit(f"ERROR: could not download {url}: {last_error}")


def _pillow_available() -> bool:
    try:
        import PIL  # noqa: F401

        return True
    except ImportError:
        return False


def _run(command: list[str]) -> bool:
    print("+", " ".join(command))
    result = subprocess.run(command, capture_output=True, text=True)
    if result.returncode != 0:
        tail = (result.stderr or result.stdout).strip().splitlines()[-5:]
        for line in tail:
            print(f"  {line}")
    return result.returncode == 0


def ensure_pillow() -> None:
    """Make Pillow importable, installing it if needed.

    macOS GitHub runners ship an externally-managed Python (PEP 668), so a
    plain `pip install pillow` fails there. Try, in order: pip --user,
    pip --break-system-packages, and finally a throwaway venv with this
    script re-executed under the venv interpreter (guarded against loops).
    """
    if _pillow_available():
        return
    print("Pillow not found; trying to install it")
    pip = [sys.executable, "-m", "pip", "install", "--quiet", "pillow"]
    for extra in (["--user"], ["--break-system-packages"]):
        if _run(pip + extra):
            # A --user install may land in a site-packages dir that this
            # already-running interpreter has not picked up yet.
            import importlib
            import site

            importlib.invalidate_caches()
            user_site = site.getusersitepackages()
            if user_site not in sys.path:
                site.addsitedir(user_site)
            if _pillow_available():
                print("Pillow installed via pip", " ".join(extra))
                return
    if os.environ.get("HIBIKI_ASSETS_REEXEC") == "1":
        raise SystemExit(
            "ERROR: Pillow is still unavailable after venv re-exec; "
            "install it manually (pip install pillow) and rerun"
        )
    venv_dir = Path(tempfile.mkdtemp(prefix="hibiki-assets-venv-"))
    print(f"falling back to a throwaway venv at {venv_dir}")
    if not _run([sys.executable, "-m", "venv", str(venv_dir)]):
        raise SystemExit("ERROR: could not create a venv to install Pillow")
    venv_python = venv_dir / ("Scripts/python.exe" if os.name == "nt" else "bin/python")
    if not _run([str(venv_python), "-m", "pip", "install", "--quiet", "pillow"]):
        raise SystemExit("ERROR: could not install Pillow into the throwaway venv")
    env = dict(os.environ, HIBIKI_ASSETS_REEXEC="1")
    print(f"re-executing under {venv_python}")
    result = subprocess.run(
        [str(venv_python), str(Path(__file__).resolve()), *sys.argv[1:]], env=env
    )
    sys.exit(result.returncode)


def download_license(url: str) -> bytes:
    # Some upstream OFL.txt files use CRLF; normalize to LF.
    data = download(url).replace(b"\r\n", b"\n")
    return b"\n".join(line.rstrip() for line in data.split(b"\n"))


def fetch_fonts() -> None:
    FONT_DIR.mkdir(parents=True, exist_ok=True)
    for directory, filename, destination, license_url in FONTS:
        data = download(f"{BASE}/{directory}/{filename}")
        if not data.startswith(b"\x00\x01\x00\x00"):
            raise SystemExit(f"Downloaded {filename} does not look like a TTF font")
        (FONT_DIR / destination).write_bytes(data)
        print(f"font {destination}: {len(data)} bytes")
        license_data = download_license(license_url or f"{BASE}/{directory}/OFL.txt")
        license_path = LICENSE_DIR / f"hibiki-{directory}" / "OFL.txt"
        license_path.parent.mkdir(parents=True, exist_ok=True)
        license_path.write_bytes(license_data)
        print(f"license hibiki-{directory}/OFL.txt: {len(license_data)} bytes")


def generate_icon() -> None:
    ensure_pillow()
    from PIL import Image, ImageDraw, ImageFont

    directory, filename = ICON_FONT
    font_data = download(f"{BASE}/{directory}/{filename}")
    license_data = download_license(f"{BASE}/{directory}/OFL.txt")
    license_path = LICENSE_DIR / f"hibiki-{directory}" / "OFL.txt"
    license_path.parent.mkdir(parents=True, exist_ok=True)
    license_path.write_bytes(license_data)

    image = Image.new("RGB", (ICON_SIZE, ICON_SIZE))
    draw = ImageDraw.Draw(image)
    for y in range(ICON_SIZE):
        ratio = y / (ICON_SIZE - 1)
        color = tuple(
            round(top + (bottom - top) * ratio)
            for top, bottom in zip(GRADIENT_TOP, GRADIENT_BOTTOM)
        )
        draw.line([(0, y), (ICON_SIZE - 1, y)], fill=color)

    # Fit the text to the target width by binary-searching the font size.
    low, high = 10, 1000
    font = None
    while low <= high:
        size = (low + high) // 2
        candidate = ImageFont.truetype(io.BytesIO(font_data), size)
        bbox = draw.textbbox((0, 0), ICON_TEXT, font=candidate)
        if bbox[2] - bbox[0] <= ICON_TEXT_WIDTH:
            font = candidate
            low = size + 1
        else:
            high = size - 1
    if font is None:
        raise SystemExit("Could not fit icon text")

    bbox = draw.textbbox((0, 0), ICON_TEXT, font=font)
    x = (ICON_SIZE - (bbox[2] - bbox[0])) // 2 - bbox[0]
    y = (ICON_SIZE - (bbox[3] - bbox[1])) // 2 - bbox[1]
    draw.text((x, y), ICON_TEXT, font=font, fill=(255, 255, 255))

    ICON_PATH.parent.mkdir(parents=True, exist_ok=True)
    image.save(ICON_PATH, format="PNG")
    print(f"icon {ICON_PATH.relative_to(ROOT)}: {ICON_PATH.stat().st_size} bytes")


def restore_exec_bits() -> None:
    # The GitHub integration used to push this diff does not preserve file
    # modes, so scripts/build_ios.sh lands on the fork without its execute
    # bit and the workflow's `./scripts/build_ios.sh --ipa` step fails with
    # "Permission denied" (CI run #6). This script runs in an earlier
    # workflow step via python3, so restore the bit here instead of making
    # anyone edit the workflow file by hand.
    build_script = ROOT / "scripts/build_ios.sh"
    if build_script.exists():
        build_script.chmod(0o755)
        print(f"exec bit restored: {build_script.relative_to(ROOT)}")


def main() -> int:
    # CI logs are easier to read when progress appears as it happens.
    sys.stdout.reconfigure(line_buffering=True)  # type: ignore[union-attr]
    restore_exec_bits()
    fetch_fonts()
    generate_icon()
    print("hibiki assets ready")
    return 0


if __name__ == "__main__":
    sys.exit(main())
