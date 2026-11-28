"""Capture actual Build 4 screens on an Android emulator at three logical sizes."""
from pathlib import Path
import re
import subprocess
import time
import xml.etree.ElementTree as ET

PACKAGE = "com.dualmesh.hub"


def adb(*args, output=None):
    return subprocess.run(["adb", *args], check=True, stdout=output, timeout=55)


def tap(label):
    for _ in range(6):
        adb("shell", "uiautomator", "dump", "/sdcard/dualmesh-window.xml", output=subprocess.DEVNULL)
        result = adb("shell", "cat", "/sdcard/dualmesh-window.xml", output=subprocess.PIPE)
        tree = ET.fromstring(result.stdout)
        for node in tree.iter("node"):
            desc, text = node.get("content-desc", ""), node.get("text", "")
            if desc != label and text != label and not desc.startswith(label + ", "):
                continue
            left, top, right, bottom = map(int, re.findall(r"\d+", node.get("bounds", "")))
            if right <= left or bottom <= top:
                continue
            adb("shell", "input", "tap", str((left+right)//2), str((top+bottom)//2))
            time.sleep(.65)
            return
        time.sleep(.7)
    raise RuntimeError(f"Missing visible control: {label}")


def shot(folder, name):
    with (folder / (name + ".png")).open("wb") as output:
        adb("exec-out", "screencap", "-p", output=output)


def back():
    adb("shell","input","keyevent","4")
    time.sleep(.65)


def capture(name, size):
    folder=Path("screenshots") / name
    folder.mkdir(parents=True)
    adb("shell","wm","density","160")
    adb("shell","wm","size",size)
    adb("shell","am","force-stop",PACKAGE)
    adb("shell","am","start","-n",PACKAGE + "/.MainActivity")
    time.sleep(2.5)
    shot(folder,"01-home")
    tap("Chats")
    shot(folder,"02-chats")
    tap("Public")
    shot(folder,"03-conversation")
    back()
    tap("Nodes")
    shot(folder,"04-nodes")
    tap("Map")
    shot(folder,"05-map")
    tap("More")
    shot(folder,"06-more")
    tap("Bots")
    shot(folder,"07-bots")
    back()
    tap("Radio configuration")
    shot(folder,"08-radio-configuration")
    back()
    tap("Settings")
    shot(folder,"09-settings")


if __name__ == "__main__":
    adb("install","-r","emulator-app/emulator.apk")
    adb("shell","pm","grant",PACKAGE,"android.permission.POST_NOTIFICATIONS")
    capture("compact-light","320x640")
    adb("shell","cmd","uimode","night","yes")
    capture("standard-dark","400x820")
    capture("wide-dark","720x960")
    Path("screenshots/README.txt").write_text(
        "Actual Android API 35 emulator captures. No physical Pi/radios were attached.\n"
        "Connection, statistics, nodes, map and bot content reflect the offline environment.\n")
