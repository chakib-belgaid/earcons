"""Check assets/categories.json (and local/categories.json when present) before a build.

Fails when the JSON is malformed, an entry is not a string, a package sits in two
categories, a category has no tone in assets/tones or local/tones, or a description
is not text for an existing category.

Run: python3 tools/check_config.py
"""

from __future__ import annotations

import json
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
TONE_EXTS = (".wav", ".ogg")


def tone_exists(category: str, tone_dirs: list[Path]) -> bool:
    return any((d / f"{category}{ext}").is_file() for d in tone_dirs for ext in TONE_EXTS)


def check(path: Path, tone_dirs: list[Path]) -> list[str]:
    errors: list[str] = []
    try:
        cfg = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as e:
        return [f"{path}: {e}"]

    apps = cfg.get("apps")
    if not isinstance(apps, dict) or not apps:
        return [f"{path}: 'apps' must be a non-empty object"]
    fallback = cfg.get("fallback", "other")
    android_category = cfg.get("android_category", {})
    if not isinstance(android_category, dict):
        errors.append(f"{path}: 'android_category' must be an object")
        android_category = {}

    seen: dict[str, str] = {}
    for category, entries in apps.items():
        if not isinstance(entries, list):
            errors.append(f"{path}: apps.{category} must be a list")
            continue
        for entry in entries:
            if not isinstance(entry, str) or not entry.strip():
                errors.append(f"{path}: apps.{category} has a non-string or empty entry: {entry!r}")
                continue
            if entry in seen and seen[entry] != category:
                errors.append(f"{path}: {entry} is in both {seen[entry]} and {category}")
            seen[entry] = category

    categories = set(apps) | {fallback} | set(android_category.values())
    for category in sorted(categories):
        if not tone_exists(category, tone_dirs):
            errors.append(f"{path}: no tone for '{category}' in " + " or ".join(str(d) for d in tone_dirs))

    descriptions = cfg.get("descriptions", {})
    if not isinstance(descriptions, dict):
        errors.append(f"{path}: 'descriptions' must be an object of category -> text")
        descriptions = {}
    for category, text in descriptions.items():
        if category not in categories:
            errors.append(f"{path}: descriptions.{category} names no category")
        if not isinstance(text, str):
            errors.append(f"{path}: descriptions.{category} must be a string, got {text!r}")
    return errors


def main() -> int:
    assets_tones = ROOT / "assets" / "tones"
    local_tones = ROOT / "local" / "tones"
    errors = check(ROOT / "assets" / "categories.json", [assets_tones])
    local_cfg = ROOT / "local" / "categories.json"
    if local_cfg.is_file():
        errors += check(local_cfg, [local_tones, assets_tones])
    for e in errors:
        print(e, file=sys.stderr)
    print("config ok" if not errors else f"{len(errors)} problem(s)")
    return 1 if errors else 0


if __name__ == "__main__":
    sys.exit(main())
