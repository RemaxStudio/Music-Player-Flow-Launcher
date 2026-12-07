#!/usr/bin/env python3
"""Remove embedded R8 mappings, re-sign with the upload key, and verify the AAB."""

import argparse
import os
from pathlib import Path, PurePosixPath
import subprocess
import tempfile
import zipfile


def is_mapping(name):
    path = PurePosixPath(name.lower())
    return path.name in {"mapping.txt", "proguard.map"} or (
        "bundle-metadata/com.android.tools.build.obfuscation/" in name.lower()
    )


def is_signature(name):
    path = PurePosixPath(name.upper())
    return path.parent == PurePosixPath("META-INF") and (
        path.name == "MANIFEST.MF"
        or path.suffix in {".SF", ".RSA", ".DSA", ".EC"}
        or path.name.startswith("SIG-")
    )


def verify_no_mapping(aab):
    with zipfile.ZipFile(aab) as archive:
        forbidden = [name for name in archive.namelist() if is_mapping(name)]
        if forbidden:
            raise ValueError(f"Mapping files in artifact: {forbidden}")
        if archive.testzip() is not None:
            raise ValueError("Corrupt AAB")
    print(f"Verified: {aab.name} contains no mapping files.")


def prepare(aab, properties_path):
    # This repository's CI generates simple key=value properties (hex passwords).
    properties = {}
    for line in properties_path.read_text().splitlines():
        if line.strip() and not line.lstrip().startswith(("#", "!")):
            key, separator, value = line.partition("=")
            if not separator:
                raise ValueError("Expected key=value signing properties")
            properties[key.strip()] = value.strip()
    keystore = properties_path.parent / properties["storeFile"]
    env = os.environ.copy()
    env["AAB_STORE_PASSWORD"] = properties["storePassword"]
    env["AAB_KEY_PASSWORD"] = properties["keyPassword"]
    with tempfile.TemporaryDirectory(prefix="aab-without-mapping-", dir=aab.parent) as directory:
        cleaned = Path(directory) / aab.name
        with zipfile.ZipFile(aab) as original, zipfile.ZipFile(cleaned, "w") as output:
            for entry in original.infolist():
                if is_mapping(entry.filename):
                    print(f"Removed: {entry.filename}")
                elif not is_signature(entry.filename):
                    output.writestr(entry, original.read(entry))
        subprocess.run([
            "jarsigner", "-keystore", str(keystore),
            "-storepass:env", "AAB_STORE_PASSWORD", "-keypass:env", "AAB_KEY_PASSWORD",
            str(cleaned), properties["keyAlias"],
        ], env=env, check=True)
        subprocess.run([
            "jarsigner", "-verify", "-strict", "-keystore", str(keystore),
            "-storepass:env", "AAB_STORE_PASSWORD", str(cleaned), properties["keyAlias"],
        ], env=env, check=True)
        verify_no_mapping(cleaned)
        # Confirm that stripping and signing did not change application contents.
        with zipfile.ZipFile(aab) as original, zipfile.ZipFile(cleaned) as output:
            expected = {n for n in original.namelist() if not is_mapping(n) and not is_signature(n)}
            actual = {n for n in output.namelist() if not is_signature(n)}
            if expected != actual or any(original.read(n) != output.read(n) for n in expected):
                raise ValueError("Application contents changed while preparing artifact")
        cleaned.replace(aab)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("aab", type=Path)
    parser.add_argument("signing_properties", type=Path, nargs="?")
    args = parser.parse_args()
    if args.signing_properties:
        prepare(args.aab, args.signing_properties)
    else:
        verify_no_mapping(args.aab)
