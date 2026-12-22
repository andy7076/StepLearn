"""Keep the desktop-only flow free of background services and monitoring permissions."""
from pathlib import Path
import xml.etree.ElementTree as ET

manifest = ET.parse(Path(__file__).resolve().parents[1] / "app/src/main/AndroidManifest.xml")
android = "{http://schemas.android.com/apk/res/android}"
permissions = {node.get(android + "name") for node in manifest.getroot()
               if node.tag.startswith("uses-permission")}
assert permissions == {"android.permission.INTERNET", "android.permission.REQUEST_INSTALL_PACKAGES"}, permissions
app = manifest.find("application")
assert not app.findall("service"), "Shortcut launches must work without a service"
receivers = {node.get(android + "name"): node.get(android + "exported")
             for node in app.findall("receiver")}
assert receivers == {".StudyShortcut$Pinned": "false"}, receivers
activities = {node.get(android + "name") for node in app.findall("activity")
              if node.get(android + "exported") == "true"}
assert activities == {".MainActivity", ".StudyLaunchActivity"}, activities
print("Desktop shortcuts: no services or monitoring permissions, private pin callback")
