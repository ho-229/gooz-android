"""Feed Android's system GPS test provider from adb. Run on a development device."""
import argparse
import csv
import math
import os
from pathlib import Path
import re
import shutil
import subprocess
import time


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", help="adb device serial")
    source = parser.add_mutually_exclusive_group(required=True)
    source.add_argument("--point", nargs=2, type=float, metavar=("LAT", "LON"))
    source.add_argument("--route", type=Path, help="CSV with latitude,longitude and optional accuracy")
    parser.add_argument("--accuracy", type=float, default=5.0, help="horizontal accuracy in metres")
    parser.add_argument("--seconds", type=int, default=30, help="seconds to hold a single point")
    args = parser.parse_args()
    if args.route:
        with args.route.open(encoding="utf-8-sig", newline="") as handle:
            fixes = [(float(r["latitude"]), float(r["longitude"]), float(r.get("accuracy") or args.accuracy))
                     for r in csv.DictReader(handle)]
    else:
        fixes = [(*args.point, args.accuracy)] * args.seconds
    if not fixes or any(not (-90 <= lat <= 90 and -180 <= lon <= 180 and math.isfinite(acc) and acc > 0)
                        for lat, lon, acc in fixes):
        parser.error("Provide at least one valid point and positive accuracy.")

    sdk = os.getenv("ANDROID_HOME") or os.getenv("ANDROID_SDK_ROOT")
    if not sdk and os.getenv("LOCALAPPDATA"):
        sdk = Path(os.environ["LOCALAPPDATA"]) / "Android/Sdk"
    adb = shutil.which("adb") or (Path(sdk) / "platform-tools" / ("adb.exe" if os.name == "nt" else "adb") if sdk else "adb")
    command = [str(adb)] + (["-s", args.serial] if args.serial else [])
    def shell(*parts):
        return subprocess.check_output([*command, "shell", *parts], text=True).strip()

    old = shell("appops", "get", "com.android.shell", "android:mock_location")
    match = re.search(r"MOCK_LOCATION:\s*(allow|deny|ignore|default|foreground)", old, re.I)
    mode = match[1].lower() if match else "default"
    added = False
    try:
        if mode != "allow":
            shell("appops", "set", "com.android.shell", "android:mock_location", "allow")
        shell("cmd", "location", "providers", "add-test-provider", "gps")
        added = True
        shell("cmd", "location", "providers", "set-test-provider-enabled", "gps", "true")
        for lat, lon, acc in fixes:
            shell("cmd", "location", "providers", "set-test-provider-location", "gps",
                  "--location", f"{lat},{lon}", "--accuracy", str(acc))
            time.sleep(1)
    finally:
        try:
            if added:
                shell("cmd", "location", "providers", "remove-test-provider", "gps")
        finally:
            if mode != "allow":
                shell("appops", "set", "com.android.shell", "android:mock_location", mode)


if __name__ == "__main__":
    main()
