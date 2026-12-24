#!/usr/bin/env python3
"""Idempotently migrate hats item model JSONs to assets/hats/skin_models/ and stub models/item/."""

from __future__ import annotations

import json
import pathlib
import sys

UTILITY_MODELS = {"hatparent", "hatparent2", "haticon", "simplehats_icon", "skin_stub"}
STUB_TEXT = '{"parent":"hats:item/skin_stub"}\n'


def main() -> int:
    repo_root = pathlib.Path(__file__).resolve().parents[2]
    models_dir = repo_root / "src/main/resources/assets/hats/models/item"
    skin_models_dir = repo_root / "src/main/resources/assets/hats/skin_models"
    skin_models_dir.mkdir(parents=True, exist_ok=True)

    migrated = 0
    already_stubbed = 0
    skipped = 0

    for path in sorted(models_dir.glob("*.json")):
        stem = path.stem
        if stem in UTILITY_MODELS or stem.endswith("_in_hand"):
            skipped += 1
            continue

        raw = path.read_text(encoding="utf-8")
        target = skin_models_dir / path.name
        parsed = json.loads(raw)

        if parsed == {"parent": "hats:item/skin_stub"}:
            if not target.is_file():
                print(f"ERROR: stubbed model without skin_models target: {path}", file=sys.stderr)
                return 1
            already_stubbed += 1
            continue

        # Preserve original model bytes verbatim (UTF-8 without BOM) under skin_models/
        if raw.startswith("\ufeff"):
            raw = raw[1:]
        target.write_text(raw, encoding="utf-8", newline="\n")
        path.write_text(STUB_TEXT, encoding="utf-8", newline="\n")
        migrated += 1

    print(f"migrated={migrated} already_stubbed={already_stubbed} skipped_utility={skipped}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
