"""Keep the desktop-only flow free of background services and monitoring permissions."""
import argparse
import os
from pathlib import Path
import re
import subprocess
import xml.etree.ElementTree as ET

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("apk", type=Path, nargs="?", help="also verify the actual merged permissions")
args = parser.parse_args()

manifest = ET.parse(Path(__file__).resolve().parents[1] / "app/src/main/AndroidManifest.xml")
android = "{http://schemas.android.com/apk/res/android}"
tools = "{http://schemas.android.com/tools}"
expected = {"android.permission.INTERNET", "android.permission.REQUEST_INSTALL_PACKAGES",
            "android.permission.ACCESS_NETWORK_STATE", "android.permission.ACCESS_WIFI_STATE"}
permissions = {node.get(android + "name") for node in manifest.getroot()
               if node.tag.startswith("uses-permission") and node.get(tools + "node") != "remove"}
if permissions != expected:
    raise SystemExit("Unexpected source permissions: " + repr(permissions))
app = manifest.find("application")
assert not app.findall("service"), "Shortcut launches must work without a service"
receivers = {node.get(android + "name"): node.get(android + "exported")
             for node in app.findall("receiver")}
assert receivers == {".StudyShortcut$Pinned": "false"}, receivers
activities = {node.get(android + "name") for node in app.findall("activity")
              if node.get(android + "exported") == "true"}
assert activities == {".MainActivity", ".StudyLaunchActivity"}, activities
print("Desktop shortcuts: no services or monitoring permissions, private pin callback")

if args.apk:
    aapt = Path(os.environ["ANDROID_HOME"]) / "build-tools/36.0.0/aapt"
    dump = subprocess.check_output([str(aapt), "dump", "permissions", str(args.apk)], text=True)
    actual = set()
    for line in dump.splitlines():
        if line.lstrip().startswith("uses-permission"):
            match = re.search(r"\bname='([^']+)'", line)
            if not match:
                raise SystemExit("Cannot read APK permission declaration")
            actual.add(match.group(1))
    if actual != expected:
        raise SystemExit(f"APK permission mismatch: missing {expected - actual}, extra {actual - expected}")
    print("Merged APK: only internet, network state, Wi-Fi state and update installation permissions")
