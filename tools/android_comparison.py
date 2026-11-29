"""Capture reproducible Android screen evidence with ADB. No production data is uploaded."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import subprocess
import time
import xml.etree.ElementTree as ET

PACKAGES = {"kiekr": "app.kiekr", "dualmesh": "com.dualmesh.hub.test"}
# Only read-only navigation. Live connections, submission, reset and destructive actions are excluded.
REFERENCE = {"chat", "chats", "messages", "contacts", "nodes", "map", "settings", "more", "about",
             "appearance", "theme", "language", "notifications", "traffic", "monitor", "live traffic",
             "my nodes", "my node", "radio", "channels", "repeaters", "connection", "bluetooth",
             "device", "devices", "help", "advanced", "general", "display", "privacy"}
# A breadcrumb is replayed for each capture. A missing breadcrumb becomes an explicit coverage gap.
DUALMESH = {
    "chats": ([], "Chats"), "compact-radio-label": ([], "Radios"), "chat-public": (["Public"], "Message"),
    "nodes": (["Nodes"], "Nodes"), "node-detail": (["Nodes", "TEST USA Repeater"], "Contact settings"),
    "repeater": (["Nodes", "TEST USA Repeater", "Repeater administration"], "Repeater"),
    "map": (["Map"], "Fit nodes"), "radios": (["My Nodes"], "My Nodes"),
    "radio-settings": (["My Nodes", "LoRa radio"], "Choose preset"),
    "radio-preset-picker": (["My Nodes", "LoRa radio", "Choose preset"], "Search presets"),
    "radio-controls": (["My Nodes", "LoRa radio", "Additional radio controls"], "Restart radio"),
    "settings": (["Settings"], "Pi connection"), "pairing": (["Settings", "Pi connection"], "Pi IP address or hostname"),
    "terminal": (["Settings", "Pi Terminal"], "SSH command"),
    "terminal-new": (["Settings", "Pi Terminal", "New SSH connection"], "Connect"),
    "channels-usa": (["Settings", "USA channels"], "USA channel slots"),
    "channels-philly": (["Settings", "Philly channels"], "Philly channel slots"),
    "discovery": (["Settings", "Discovered channels"], "Search heard channels"),
    "preset-manager": (["Settings", "Radio presets"], "Search presets"),
    "bots-usa": (["Settings", "USA bots"], "USA automation"),
    "bots-philly": (["Settings", "Philly bots"], "Philly automation"),
    "bot-policy": (["Settings", "USA bots", "Response limits"], "Cooldown (30–600 seconds)"),
    "traffic": (["Live Traffic"], "Pause"), "packet-detail": (["Live Traffic", "USA · GRP_TXT"], "Observed path"),
    "gps-notifications": (["Settings", "GPS and notifications"], "Background messaging"),
    "coverage": (["Settings", "Coverage and updates"], "Official releases"),
}


def labels(node):
    return [v for k in ("text", "content-desc") if (v := node.get(k, "").strip())]


def match(nodes, label):
    target = label.casefold()
    targets = (target, "radios") if target == "my nodes" else (target,)
    for node in nodes:
        if any(v.casefold() == name or v.casefold().startswith((name + ", ", name + "\n"))
               for v in labels(node) for name in targets):
            return node
    return None


class Device:
    def __init__(self, serial, preserve_connection=False):
        self.prefix = ["adb"] + (["-s", serial] if serial else [])
        self.preserve_connection = preserve_connection

    def adb(self, *args):
        return subprocess.check_output([*self.prefix, *args], timeout=45)

    def launch(self, package):
        if not self.preserve_connection:
            self.adb("shell", "am", "force-stop", package)
        self.adb("shell", "monkey", "-p", package, "-c", "android.intent.category.LAUNCHER", "1")
        time.sleep(2)

    def snapshot(self, package):
        for _ in range(3):
            try:
                self.adb("shell", "uiautomator", "dump", "/sdcard/dualmesh-comparison.xml")
                xml = self.adb("exec-out", "cat", "/sdcard/dualmesh-comparison.xml")
                nodes = [n.attrib for n in ET.fromstring(xml).iter("node")]
                if any(n.get("package") == package for n in nodes):
                    return xml, nodes
            except (subprocess.SubprocessError, ET.ParseError):
                pass
            time.sleep(1)
        raise RuntimeError("App window inaccessible, covered by a system dialog, or no longer active")

    def tap(self, node):
        bounds = [int(x) for x in re.findall(r"-?\d+", node.get("bounds", ""))]
        if len(bounds) != 4 or bounds[2] <= bounds[0] or bounds[3] <= bounds[1]:
            raise RuntimeError("Invalid control bounds")
        x0, y0, x1, y1 = bounds
        self.adb("shell", "input", "tap", str((x0+x1)//2), str((y0+y1)//2))
        time.sleep(.7)

    def scroll(self, nodes, package):
        candidates = []
        for n in nodes:
            if n.get("scrollable") != "true" or n.get("package") != package:
                continue
            b = [int(x) for x in re.findall(r"\d+", n.get("bounds", ""))]
            if len(b) == 4 and b[3] - b[1] > 130:
                candidates.append(b)
        if not candidates:
            return False
        x0, y0, x1, y1 = max(candidates, key=lambda b: (b[2]-b[0])*(b[3]-b[1]))
        x = str((x0+x1)//2)
        y = y1-y0
        self.adb("shell", "input", "swipe", x, str(y0+3*y//4), x, str(y0+y//4), "400")
        time.sleep(.6)
        return True

    def replay(self, package, path):
        self.launch(package)
        for step, label in enumerate(path):
            for attempt in range(5):
                _, nodes = self.snapshot(package)
                node = match([n for n in nodes if n.get("package") == package], label)
                if node is not None:
                    self.tap(node)
                    break
                if attempt == 4:
                    raise RuntimeError(f"Control absent: {label}")
                if self.scroll(nodes, package):
                    continue
                if self.preserve_connection and step == 0:
                    self.adb("shell", "input", "keyevent", "4")
                    time.sleep(.7)
                    continue
                raise RuntimeError(f"Control absent: {label}")


def capture(device, package, directory, name, path, marker=None):
    screenshot = directory / f"{name}.png"
    xml_file = directory / f"{name}.xml"
    record = {"name": name, "path": path}
    try:
        device.replay(package, path)
        xml, nodes = device.snapshot(package)
        selected = [n for n in nodes if n.get("package") == package]
        for _ in range(3):
            if not marker or match(selected, marker) is not None or not device.scroll(nodes, package):
                break
            previous = xml
            xml, nodes = device.snapshot(package)
            selected = [n for n in nodes if n.get("package") == package]
            if xml == previous:
                break
        xml_file.write_bytes(xml)
        screenshot.write_bytes(device.adb("exec-out", "screencap", "-p"))
        controls = [{"labels": labels(n), "class": n.get("class"), "bounds": n.get("bounds"),
                     "enabled": n.get("enabled"), "selected": n.get("selected")}
                    for n in selected if labels(n)]
        record.update(status="captured" if not marker or match(selected, marker) is not None else "marker-missing",
                      marker=marker, screenshot=screenshot.name, hierarchy=xml_file.name, controls=controls,
                      signature=hashlib.sha256(json.dumps(sorted({v.casefold() for n in selected for v in labels(n)})).encode()).hexdigest())
        return record, selected
    except (RuntimeError, subprocess.SubprocessError) as error:
        record.update(status="unavailable", reason=str(error))
        return record, []


def reference(device, folder, max_screens):
    pending = [()]
    seen_paths = {()}
    signatures = set()
    records = []
    while pending and len(records) < max_screens:
        path = pending.pop(0)
        record, nodes = capture(device, PACKAGES["kiekr"], folder, f"route-{len(records):02d}", list(path))
        records.append(record)
        if record.get("signature") in signatures or len(path) >= 3:
            continue
        signatures.add(record.get("signature"))
        for node in nodes:
            if node.get("clickable") != "true" or node.get("checkable") == "true" or node.get("enabled") == "false":
                continue
            for value in labels(node):
                if value.casefold() in REFERENCE and value not in path:
                    next_path = (*path, value)
                    if next_path not in seen_paths:
                        seen_paths.add(next_path)
                        pending.append(next_path)
    return records, [list(p) for p in pending]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", help="ADB device serial when more than one device is connected")
    parser.add_argument("--output", type=Path, default=Path("android-comparison"))
    parser.add_argument("--app", choices=PACKAGES, required=True)
    parser.add_argument("--run-label", choices=("emulator-fixture", "emulator-no-radio", "physical"), required=True)
    parser.add_argument("--reference-limit", type=int, default=16)
    parser.add_argument("--only", nargs="+", choices=DUALMESH, help="Limit DualMesh captures to named scenarios")
    parser.add_argument("--require", nargs="*", default=[], help="Names of DualMesh scenarios required to pass")
    args = parser.parse_args()
    args.output.mkdir(parents=True, exist_ok=True)
    device = Device(args.serial, preserve_connection=args.run_label == "physical")
    if args.app == "dualmesh":
        results = [capture(device, PACKAGES[args.app], args.output, name, path, marker)[0]
                   for name, (path, marker) in DUALMESH.items() if args.only is None or name in args.only]
        pending = []
    else:
        results, pending = reference(device, args.output, args.reference_limit)
    data = {"app": args.app, "package": PACKAGES[args.app], "environment": args.run_label,
            "screens": results, "pending_reference_paths": pending,
            "scope": "Bounded read-only navigation. BLE-gated, unknown, destructive and unavailable paths require separate verification."}
    (args.output / "inventory.json").write_text(json.dumps(data, indent=2, ensure_ascii=False), encoding="utf8")
    for item in results:
        print(item["status"], item["name"], " / ".join(item["path"]), item.get("reason", ""))
    passing = {i["name"] for i in results if i["status"] == "captured"}
    return 1 if set(args.require)-passing else 0


if __name__ == "__main__":
    raise SystemExit(main())
