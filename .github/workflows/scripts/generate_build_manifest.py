#!/usr/bin/env python3
import json
import os
import re
import shutil
import subprocess
import glob
import zipfile
from datetime import datetime, timezone
from pathlib import Path


def find_aapt():
    tools = [shutil.which("aapt2"), shutil.which("aapt")]
    android_home = os.environ.get("ANDROID_HOME", "")
    if android_home:
        tools += sorted(glob.glob(f"{android_home}/build-tools/*/aapt2"), reverse=True)
        tools += sorted(glob.glob(f"{android_home}/build-tools/*/aapt"), reverse=True)
    for candidate in tools:
        if candidate and os.path.exists(candidate) and os.access(candidate, os.X_OK):
            return candidate
    return None


def main():
    version = os.environ["RELEASE_VERSION"]
    filenames = [name.strip() for name in os.environ.get("APK_FILES", os.environ.get("APK_FILE", "")).split(",") if name.strip()]
    if not filenames:
        raise ValueError("Set APK_FILES to a comma-separated list of APK paths")
    tool = find_aapt()
    now = datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    files = {}
    for filename in filenames:
        apk = Path(filename)
        if not apk.is_file():
            raise FileNotFoundError(f"APK does not exist: {filename}")
        data = {}
        if tool:
            try:
                output = subprocess.run([tool, "dump", "badging", str(apk)], capture_output=True,
                                        text=True, check=False).stdout
                patterns = {
                    "minSdk": r"(?:sdkVersion|minSdkVersion):\x27([^\x27]+)\x27",
                    "versionCode": r"versionCode=\x27([^\x27]+)\x27",
                    "densities": r"densities:\s*(.+)",
                    "nativeLibraries": r"native-code:\s*(.+)",
                }
                for key, pattern in patterns.items():
                    match = re.search(pattern, output)
                    if match:
                        raw = match.group(1).strip()
                        if key in ("densities", "nativeLibraries"):
                            data[key] = [item.strip("\x27\"") for item in raw.split() if item.strip("\x27\"")]
                        else:
                            data[key] = raw
            except Exception as e:
                print(f"aapt dump failed for {filename}: {e}")
        if "nativeLibraries" not in data or not data["nativeLibraries"]:
            try:
                with zipfile.ZipFile(apk, "r") as z:
                    libs = sorted({f.split("/")[1] for f in z.namelist()
                                   if f.startswith("lib/") and "/" in f[4:]})
                    if libs:
                        data["nativeLibraries"] = libs
            except Exception as e:
                print(f"APK inspection failed for {filename}: {e}")
        arch = next((abi for abi in ("arm64-v8a", "armeabi-v7a", "x86_64") if abi in filename), "all")
        package_name = "org.levimc.launcher.x86_64" if arch == "x86_64" else "org.levimc.launcher"
        file_data = {
            "name": "levilaunchroid-extra", "version": version,
            "appKey": "levilaunchroid-extra", "appName": "LeviLaunchroid Extra",
            "arch": arch, "fileType": "APK", "packageName": package_name,
            "patchSources": [], "originBuild": version, "publishedAt": now,
        }
        file_data.update({key: value for key, value in data.items() if value})
        files[filename] = file_data
    manifest = {"schema": 1, "kind": "build",
                "meta": {"build": version, "channel": "stable", "publishedAt": now},
                "files": files}
    Path("build.json").write_text(json.dumps(manifest, separators=(",", ":")) + "\n")


if __name__ == "__main__":
    main()
