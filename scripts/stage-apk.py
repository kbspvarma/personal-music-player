"""Copy a built TuneSphere APK to its distribution filename."""

import json
import re
import shutil
import sys
from pathlib import Path


variant, destination = sys.argv[1:]
if variant not in {"debug", "release"}:
    raise SystemExit(f"Unknown APK variant: {variant}")

apk_dir = Path("app/build/outputs/apk") / variant
metadata = json.loads((apk_dir / "output-metadata.json").read_text(encoding="utf-8"))
if len(metadata["elements"]) != 1:
    raise SystemExit(f"Expected one APK for {variant}")

apk = metadata["elements"][0]
version = apk.get("versionName")
if not isinstance(version, str) or not re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9._+-]*", version):
    raise SystemExit(f"Invalid APK version for filename: {version!r}")

target = Path(destination) / f"TuneSphere-{version}-{variant}.apk"
target.parent.mkdir(parents=True, exist_ok=True)
shutil.copyfile(apk_dir / apk["outputFile"], target)
print(target)
