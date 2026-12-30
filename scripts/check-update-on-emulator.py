"""Install the locally built second APK over the first fixture on a selected test emulator."""
from pathlib import Path
import os
import re
import subprocess
from xml.etree import ElementTree

adb = Path(os.environ["ANDROID_HOME"]) / "platform-tools/adb"
fixture = "dev.echo.singlecopy"

def run(*args):
    return subprocess.check_output([adb, *args], text=True, timeout=60).strip()

if run("shell", "getprop", "ro.kernel.qemu") != "1":
    raise SystemExit("Select a dedicated emulator with ANDROID_SERIAL first.")

def nodes():
    run("shell", "uiautomator", "dump", "/data/local/tmp/mc-check.xml")
    data = run("exec-out", "cat", "/data/local/tmp/mc-check.xml")
    return [e.attrib for e in ElementTree.fromstring(data).iter("node") if e.get("package") == fixture]

def marker(version):
    lines = [n["text"] for n in nodes() if "SharedPreferences" in n["text"]]
    if len(lines) != 1 or f"v{version}" not in lines[0] or fixture not in lines[0]:
        raise RuntimeError(f"Expected {fixture} v{version}. Keep the emulator unlocked.")
    ids = re.findall(r"[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}", lines[0])
    if len(ids) < 2 or ids[0] != ids[1]:
        raise RuntimeError("The preferences and file marker must exist and match.")
    return ids

def launch():
    run("shell", "am", "start", "-W", "-n", fixture + "/dev.echo.sample.Hello")

launch()
buttons = [n for n in nodes() if n["class"] == "android.widget.Button" and n["enabled"] == "true"]
if len(buttons) != 1:
    raise RuntimeError("Could not identify the Echo Sample test button.")
x1,y1,x2,y2 = map(int, re.findall(r"\d+",buttons[0]["bounds"]))
run("shell","input","tap",str((x1+x2)//2),str((y1+y2)//2))
before = marker("1.0")
apk = Path("app/build/fixtures/upgraded/base.apk")
if "Success" not in run("install","-r",str(apk)):
    raise RuntimeError("The system did not confirm the update.")
launch()
after = marker("2.0")
if before[:2] != after[:2]:
    raise RuntimeError("Persistent marker changed across the update.")
print("Package, preferences and file survived. Cache marker:", "retained" if after[2:] == [before[0]] else "evicted")
