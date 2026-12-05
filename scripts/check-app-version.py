"""Require a new app version when installable app code changes."""

import re
import subprocess
import sys
from pathlib import Path


VERSION_FILE = "app/build.gradle.kts"
APP_PATHS = ("app/src/main", VERSION_FILE, "build.gradle.kts", "settings.gradle.kts", "gradle.properties")


def read_version(gradle_text):
    code = re.search(r"(?m)^\s*versionCode\s*=\s*(\d+)\s*$", gradle_text)
    name = re.search(r'(?m)^\s*versionName\s*=\s*"([^"]+)"\s*$', gradle_text)
    if not code or not name:
        raise SystemExit(f"Expected a literal versionCode and versionName in {VERSION_FILE}")
    return int(code[1]), name[1]


base = sys.argv[1]
if not base or set(base) == {"0"}:
    base = subprocess.check_output(["git", "merge-base", "HEAD", "origin/main"], text=True).strip()

changed = subprocess.check_output(
    ["git", "diff", "--name-only", base, "HEAD", "--", *APP_PATHS], text=True
).strip()
if not changed:
    raise SystemExit(0)

old_source = subprocess.check_output(["git", "show", f"{base}:{VERSION_FILE}"], text=True)
old_code, old_name = read_version(old_source)
code, name = read_version(Path(VERSION_FILE).read_text(encoding="utf-8"))
if code <= old_code or name == old_name:
    raise SystemExit(
        f"App changes require a new versionName and a versionCode above {old_code}. "
        f"Found {name} ({code}) in {VERSION_FILE}."
    )
print(f"App version advanced from {old_name} ({old_code}) to {name} ({code}).")
