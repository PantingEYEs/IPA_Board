"""Generate the offline Han lookup table from pinned Unicode 17.0.0 inputs.

Run python3 tools/build_han_filters.py DIR with Unihan.zip and CJKRadicals.txt
from https://www.unicode.org/Public/17.0.0/ucd/ and https://www.unicode.org/license.txt
(saved as LICENSE.txt). Routine builds use the checked-in assets without network access.
"""
import argparse
import hashlib
import struct
import zipfile
from pathlib import Path

ASSETS = Path(__file__).resolve().parents[1] / "app/src/main/assets"
INPUTS = {
    "Unihan.zip": "f7a48b2b545acfaa77b2d607ae28747404ce02baefee16396c5d2d7a8ef34b5e",
    "CJKRadicals.txt": "826f83be25cd18fb8a5015a514704504e1982e840ea14d058bf583e1cc620c83",
    "LICENSE.txt": "e7a93b009565cfce55919a381437ac4db883e9da2126fa28b91d12732bc53d96",
}


def generate(directory):
    for name, digest in INPUTS.items():
        if hashlib.sha256((directory / name).read_bytes()).hexdigest() != digest:
            raise ValueError(f"Unexpected contents of {name}")
    radicals = {}
    for line in (directory / "CJKRadicals.txt").read_text(encoding="utf8").splitlines():
        if line and not line.startswith("#"):
            number, _, glyph = map(str.strip, line.split(";"))
            radicals[number] = int(glyph, 16)

    glyphs, totals = {}, {}
    with zipfile.ZipFile(directory / "Unihan.zip") as archive:
        with archive.open("Unihan_IRGSources.txt") as source:
            for line in source:
                if not line.startswith(b"U+"):
                    continue
                code, field, value = line.decode().strip().split("\t")
                if field == "kRSUnicode":
                    glyphs[int(code[2:], 16)] = {radicals[v.split(".")[0]] for v in value.split()}
                elif field == "kTotalStrokes":
                    totals[int(code[2:], 16)] = set(map(int, value.split()))

    # One sorted, fixed-size record per alternative. Radical and total are independent.
    data = bytearray()
    for code in sorted(glyphs.keys() | totals.keys()):
        for radical in sorted(glyphs.get(code, {0})):
            for count in sorted(totals.get(code, {0})):
                data.extend(struct.pack(">IIB", code, radical, count))
    (ASSETS / "han-filters.bin").write_bytes(data)
    notice = ("Unicode 17.0.0 — Unihan_IRGSources.txt (kRSUnicode, kTotalStrokes) and CJKRadicals.txt\n"
              "https://www.unicode.org/Public/17.0.0/ucd/\n\n")
    (ASSETS / "licenses/Unicode-Unihan-LICENSE.txt").write_bytes(
        notice.encode() + (directory / "LICENSE.txt").read_bytes())


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("directory", type=Path)
    generate(parser.parse_args().directory)
