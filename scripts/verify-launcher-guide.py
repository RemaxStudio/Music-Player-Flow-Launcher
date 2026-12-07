#!/usr/bin/env python3
"""Fail CI if the signed AAB omits the shared custom onboarding implementation."""

import argparse
import json
from pathlib import Path, PurePosixPath
import zipfile


def verify(aab, resources):
    with zipfile.ZipFile(aab) as archive:
        names = archive.namelist()
        manifest = archive.read("base/manifest/AndroidManifest.xml")
        activity = "com.remax.launcherguide.LauncherGuideActivity"
        if activity.encode() not in manifest:
            raise ValueError("Custom guide Activity missing from merged manifest")
        descriptor = ("L" + activity.replace(".", "/") + ";").encode()
        if not any(descriptor in archive.read(name) for name in names if name.startswith("base/dex/") and name.endswith(".dex")):
            raise ValueError("Custom guide implementation missing from DEX")

        bundled = {PurePosixPath(name).name: name for name in names if name.startswith("base/res/")}
        for filename in ("lguide_loading.xml", "lguide_legacy_set_default.xml"):
            if filename not in bundled:
                raise ValueError(f"Custom guide layout missing: {filename}")
        for source in (resources / "images").iterdir():
            if source.suffix.lower() not in {".webp", ".png"}:
                continue
            # The resource generator strips guide_ except for guide1/guide2.
            stem = source.stem.removeprefix("guide_")
            filename = "lguide_" + stem + (".9.png" if stem in {"legacy_btn_main", "legacy_btn_sec"} else source.suffix)
            if filename not in bundled:
                raise ValueError(f"Custom guide image missing: {filename}")
        expected = json.loads((resources / "launcher_onboarding_config_default.json").read_text())
        actual = json.loads(archive.read(bundled["lguide_onboarding_config_default.json"]))
        if actual != expected:
            raise ValueError("Bundled guide defaults do not match shared configuration")
    print("Custom guide verified: Activity, DEX, layouts, images and shared defaults are present.")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("aab", type=Path)
    parser.add_argument("--resources", type=Path, default=Path("app/launcher-guide"))
    args = parser.parse_args()
    verify(args.aab, args.resources)
