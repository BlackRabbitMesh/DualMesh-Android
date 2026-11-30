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
# Both packages expose explicit launcher components in their shipped manifests.
# The generic launcher intent could not resolve either component in the emulator,
# so use the verified component names rather than assuming a launcher exists.
LAUNCHERS = {
    PACKAGES["kiekr"]: ["/app.kiekr.MainActivity"],
    PACKAGES["dualmesh"]: ["/com.dualmesh.hub.ComposeActivity"],
}
# Only read-only navigation. Live connections, submission, reset and destructive actions are excluded.
NAV = {"chats", "chat", "messages", "nodes", "contacts", "map", "my nodes", "my node", "radios", "settings"}
REFERENCE = {
    "appearance", "about", "more options", "search conversations", "general", "display",
    "app settings", "contacts", "repeaters", "channel settings", "node details", "traffic monitor",
    "privacy", "help", "live traffic", "traffic", "packet monitor", "connection",
    "notifications", "language", "channels", "repeaters", "all", "direct", "rooms",
    "filter", "filters", "layers", "map layers", "diagnostics", "radio settings", "channel list",
    "network", "state", "radio", "console", "contact settings", "repeater administration",
}
# Known safe reference entry points, headed by an explicit footer tab so capture
# order does not determine the next route's starting screen.
REFERENCE_ROUTES = (
    ("chats", ("Chats",), "Search conversations"),
    ("chat-channels", ("Chats", "Channels"), "Channels"),
    ("chat-direct", ("Chats", "Direct"), "Direct"),
    ("chat-rooms", ("Chats", "Rooms"), "Rooms"),
    ("chat-public", ("Chats", "Public"), None),
    ("chat-search", ("Chats", "Search conversations"), None),
    ("chat-menu", ("Chats", "More options"), None),
    ("nodes", ("Nodes",), "Filter by name or pub-key"),
    ("node-rooms", ("Nodes", "Rooms"), "Rooms"),
    ("node-sensors", ("Nodes", "Sensors"), "Sensors"),
    ("node-filters", ("Nodes", "Filters"), "Sort by"),
    ("map", ("Map",), "Fit all pins"),
    ("map-rooms", ("Map", "Rooms"), "Fit all pins"),
    ("map-filters", ("Map", "Map filters"), None),
    ("my-node", ("My node",), "Pair a node"),
    ("settings", ("Settings",), "Contacts & channels"),
    ("settings-channels", ("Settings", "Channels"), "Add channel"),
    ("settings-traffic", ("Settings", "Live traffic"), "Export CSV"),
)
PI_FAILURE = re.compile(
    r"pi (?:connection unavailable|unreachable)|status unavailable|"
    r"showing the last reported radio readings|waiting for (?:the )?pi|failed to connect to|"
    r"connection refused|no route to host|network is unreachable|"
    r"certificate (?:verify|validation)|ssl handshake|timed? out|unable to resolve host",
    re.I,
)
DUALMESH = {
    "chats": (["Chats"], "Search conversations"),
    "compact-radio-label": (["Chats"], "Radios"),
    "chat-public": (["Chats", "@conversation"], "Conversation"),
    "chat-channel": (["Chats", "Channels", "@conversation"], "Conversation"),
    "chat-direct": (["Chats", "Direct", "@conversation"], "Conversation"),
    "nodes": (["Nodes"], "Find by name or public key"),
    "node-detail": (["Nodes", "@node"], "Public key"),
    "contact-dialog": (["Nodes", "@node", "Contact settings"], "Alias"),
    "repeater": (["Nodes", "Repeaters", "@node", "Repeater administration"], "Read path"),
    "repeater-state": (["Nodes", "Repeaters", "@node", "Repeater administration", "State"], "Telemetry"),
    "repeater-console": (["Nodes", "Repeaters", "@node", "Repeater administration", "Console"], "Firmware command"),
    "repeater-radio": (["Nodes", "Repeaters", "@node", "Repeater administration", "Radio"], "Read configuration"),
    "map": (["Map"], "Fit nodes"), "radios": (["My Nodes"], "LoRa radio"),
    "radio-settings": (["My Nodes", "LoRa radio"], "Choose preset"),
    "radio-preset-picker": (["My Nodes", "LoRa radio", "Choose preset"], "Search presets"),
    "radio-controls": (["My Nodes", "LoRa radio", "Additional radio controls"], "Restart radio"),
    "settings": (["Settings"], "Pi connection"), "pairing": (["Settings", "Pi connection"], "Pi IP address or hostname"),
    "terminal": (["Settings", "Pi Terminal"], "SSH command"),
    "terminal-saved": (["Settings", "Pi Terminal", "Saved"], "Saved SSH connections"),
    "terminal-new": (["Settings", "Pi Terminal", "New SSH connection"], "New SSH connection"),
    "channels-usa": (["Settings", "USA channels"], "USA channel slots"),
    "channels-philly": (["Settings", "Philly channels"], "Philly channel slots"),
    "channel-detail": (["Settings", "USA channels", "@channel"], "Apply on USA"),
    "discovered-channel": (["Settings", "Discovered channels", "@discovered"], "Pin channel"),
    "preset-new": (["Settings", "Radio presets", "Create custom preset"], "Custom preset"),
    "bot-new": (["Settings", "USA bots", "Add custom rule"], "Bot rule"),
    "direct-reception": (["Chats", "@reception"], "See full live traffic"),
    "map-types": (["Map", "All types"], "Repeaters"),
    "discovery": (["Settings", "Discovered channels"], "Search heard channels"),
    "preset-manager": (["Settings", "Radio presets"], "Search presets"),
    "bots-usa": (["Settings", "USA bots"], "USA automation"),
    "bots-philly": (["Settings", "Philly bots"], "Philly automation"),
    "bot-policy": (["Settings", "USA bots", "Response limits"], "Cooldown (30–600 seconds)"),
    "traffic": (["Live Traffic"], "Pause"), "packet-detail": (["Live Traffic", "@packet"], "Observed path"),
    "gps-notifications": (["Settings", "GPS and notifications"], "Background messaging"),
    "coverage": (["Settings", "Coverage and updates"], "Official releases"),
}


def labels(node):
    return [v for k in ("text", "content-desc") if (v := node.get(k, "").strip())]


def match(nodes, label):
    aliases = {"my nodes": {"my nodes", "my node", "radios"}, "nodes": {"nodes", "contacts"},
               "chats": {"chats", "chat", "messages"}}
    names = aliases.get(label.casefold(), {label.casefold()})
    return next((node for node in nodes if any(
        value.casefold() == name or value.casefold().startswith((name + ", ", name + "\n"))
        for value in labels(node) for name in names)), None)


def bounds(node):
    box = tuple(map(int, re.findall(r"-?\d+", node.get("bounds", ""))))
    return box if len(box) == 4 and box[0] < box[2] and box[1] < box[3] else ()


def hierarchy(xml, package):
    root = ET.fromstring(xml)
    nodes = []
    def walk(element, ancestors):
        attrs = dict(element.attrib)
        chain = ancestors
        if element.tag == "node" and attrs.get("package") == package:
            attrs["_parents"] = ancestors
            attrs["_descendant_labels"] = [v for child in element.iter("node") for v in labels(child.attrib)]
            nodes.append(attrs)
            chain = (attrs, *ancestors)
        for child in element:
            walk(child, chain)
    walk(root, ())
    return nodes


def target(node, allow_selected=False):
    if not bounds(node) or node.get("enabled") == "false":
        return None
    for parent in (node, *node.get("_parents", ())):
        if parent.get("enabled") == "false" or parent.get("checkable") == "true":
            return None
        if parent.get("clickable") == "true" and bounds(parent):
            # A clickable ancestor may wrap a row. Tap within the verified label bounds.
            return node
        if allow_selected and parent.get("selected") == "true" and bounds(parent):
            return node
    return None


def navigation(nodes):
    # A real bottom bar exposes several sibling tabs at the same vertical position.
    candidates = [n for n in nodes if bounds(n) and target(n, allow_selected=True)
                  and any(v.casefold() in NAV or v.casefold() == "my node" for v in labels(n))]
    for n in sorted(candidates, key=lambda item: bounds(item)[1], reverse=True):
        row = [other for other in candidates if abs(bounds(other)[1] - bounds(n)[1]) <= 45]
        if len({v.casefold() for other in row for v in labels(other)}) >= 3:
            return row
    return []


def dynamic(nodes, kind):
    for n in nodes:
        words = labels(n)
        if not words or not target(n):
            continue
        text = words[0]
        if kind == "@node" and n.get("text") and n["_parents"] and any(
                v == f"Toggle favorite for {text}" or v.startswith(("Direct · ", "Repeater · ", "Room · "))
                for v in n["_parents"][0]["_descendant_labels"]):
            return n
        if kind == "@conversation" and n.get("text") and any(
                v in {"USA", "Philly"} or v.startswith("Direct · ") or v.startswith("Room · ")
                for p in n["_parents"][:1] for v in p.get("_descendant_labels", ())):
            if text not in {"USA", "Philly"} and not text.startswith(("Direct · ", "Room · ")):
                return n
        if kind == "@channel" and n.get("text") and text != "Public" and any(
                re.fullmatch(r"Slot [1-9]\d*", v) for p in n["_parents"][:2] for v in p.get("_descendant_labels", ())):
            if not re.match(r"^(Slot |Empty)", text):
                return n
        if kind == "@discovered" and n.get("text", "").startswith("#") and not text.startswith("#channel"):
            return n
        if kind == "@reception" and re.match(r"^(USA|Philly)\s{2}(?:[+−-]?[0-9.]+ dB|—)$", text):
            return n
        if kind == "@packet" and re.match(r"^(USA|Philly) · [A-Z][A-Z_0-9]+$", text):
            return n
    return None


def control(nodes, label):
    if label.startswith("@"):
        return dynamic(nodes, label)
    if label.casefold() in NAV:
        return match(navigation(nodes), label)
    return next((n for n in nodes if match([n], label) is not None and target(n, allow_selected=True)), None)


def connection_warnings(nodes):
    return sorted({v for n in nodes for v in labels(n) if PI_FAILURE.search(v)})


def launch_command(package):
    """Return the adb `am start` arguments for a known shipped launcher."""
    component = LAUNCHERS.get(package)
    if component:
        return ["shell", "am", "start", "-n", package + component[0]]
    return ["shell", "am", "start", "-a", "android.intent.action.MAIN",
            "-c", "android.intent.category.LAUNCHER", "-p", package]


class Device:
    def __init__(self, serial):
        self.prefix = ["adb"] + (["-s", serial] if serial else [])

    def adb(self, *args):
        return subprocess.check_output([*self.prefix, *args], timeout=15)

    def launch(self, package):
        # Start/resume explicitly. Avoid monkey and force-stop so Bluetooth can stay active.
        self.adb(*launch_command(package))
        time.sleep(.6)

    def snapshot(self, package):
        for _ in range(2):
            try:
                remote = "/sdcard/dualmesh-comparison.xml"
                self.adb("shell", "rm", "-f", remote)
                self.adb("shell", "uiautomator", "dump", remote)
                xml = self.adb("exec-out", "cat", remote)
                self.adb("shell", "rm", "-f", remote)
                nodes = hierarchy(xml, package)
                if nodes:
                    return xml, nodes
            except (subprocess.SubprocessError, ET.ParseError):
                pass
        raise RuntimeError("App window inaccessible or blocked by a system dialog")

    def recover(self, package):
        self.launch(package)
        for _ in range(5):
            try:
                _, nodes = self.snapshot(package)
            except RuntimeError:
                self.launch(package)
                continue
            # The footer is still exposed underneath some pushed settings pages.
            # Back out of a verified in-app sheet/page before selecting its tab again.
            back = control(nodes, "Close sheet") or control(nodes, "Back")
            if match(nodes, "Community rules"):
                return nodes
            if not back and navigation(nodes):
                return nodes
            if back:
                self.tap(back)
                continue
            self.adb("shell", "input", "keyevent", "4")
            time.sleep(.5)
        raise RuntimeError("Could not recover to the app's bottom navigation")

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
        nodes = self.recover(package)
        warnings = set(connection_warnings(nodes))
        for index, label in enumerate(path):
            for attempt in range(4):
                node = control(nodes, label)
                if node is not None:
                    self.tap(node)
                    _, nodes = self.snapshot(package)
                    warnings.update(connection_warnings(nodes))
                    # A just-entered footer tab may remember its former scroll position.
                    # Let the first back/selection settle before resolving nested controls.
                    if index == 0 and len(path) > 1 and label.casefold() in NAV:
                        time.sleep(.2)
                    break
                if attempt == 0 and label == "@node" and (older := control(nodes, "Older or unknown")):
                    self.tap(older)
                elif attempt == 3 or not self.scroll(nodes, package):
                    reason = f"No visible data row for {label}" if label.startswith("@") else f"Control absent: {label}"
                    raise LookupError(reason, sorted(warnings), label.startswith("@"))
                _, nodes = self.snapshot(package)
                warnings.update(connection_warnings(nodes))
        return sorted(warnings)


def capture(device, package, directory, name, path, marker=None, expected_change=None):
    screenshot = directory / f"{name}.png"
    xml_file = directory / f"{name}.xml"
    record = {"name": name, "path": path}
    print(f"Capturing {name}: {' / '.join(path) or 'entry'}", flush=True)
    try:
        warnings = device.replay(package, path)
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
        warnings = sorted(set(warnings + connection_warnings(selected)))
        xml_file.write_bytes(xml)
        screenshot.write_bytes(device.adb("exec-out", "screencap", "-p"))
        controls = [{"labels": labels(n), "class": n.get("class"), "bounds": n.get("bounds"),
                     "enabled": n.get("enabled"), "selected": n.get("selected")}
                    for n in selected if labels(n)]
        content = content_signature(selected)
        footer = navigation(selected)
        tab = match(footer, path[-1]) if path and path[-1].casefold() in NAV else None
        selected_tab = tab is not None and any(
            n.get("selected") == "true" for n in (tab, *tab["_parents"][:3]))
        active_footer = any(n.get("selected") == "true" for tab_label in footer
                            for n in (tab_label, *tab_label["_parents"][:3]))
        verified = (not marker or match(selected, marker) is not None) and (
            expected_change is None or bool(content - expected_change)) and (
            not active_footer or not path or path[-1].casefold() not in NAV or selected_tab)
        status = "captured" if verified else "pi-connectivity" if warnings else "marker-missing"
        record.update(status=status, pi_connectivity=warnings,
                      marker=marker, screenshot=screenshot.name, hierarchy=xml_file.name, controls=controls,
                      signature=hashlib.sha256(json.dumps(sorted(content)).encode()).hexdigest())
        return record, selected
    except LookupError as error:
        reason, warnings, data_missing = error.args
        record.update(status="pi-connectivity" if warnings else "no-data" if data_missing else "unavailable",
                      reason=reason, pi_connectivity=warnings)
        return record, []
    except (RuntimeError, subprocess.SubprocessError) as error:
        record.update(status="unavailable", reason=str(error))
        return record, []


def content_signature(nodes):
    footer = {id(n) for n in navigation(nodes)}
    return {v.casefold() + (
                " [selected]" if any(p.get("selected") == "true" for p in (n, *n["_parents"][:2])) else "")
            for n in nodes if id(n) not in footer
            for v in labels(n) if not re.search(r"\b(?:ago|dB|minutes?|seconds?)$", v, re.I)}


def reference(device, folder, max_screens, checkpoint=lambda results, pending: None):
    pending = [("startup", (), None, None)]
    pending.extend((name, path, marker, None) for name, path, marker in REFERENCE_ROUTES)
    seen_paths = {path for _, path, _, _ in pending}
    signatures = set()
    screen_contents = {}
    records = []
    while pending and len(records) < max_screens:
        name, path, marker, before = pending.pop(0)
        prior = before if before is not None else screen_contents.get(path[:-1]) if len(path) > 1 else None
        record, nodes = capture(device, PACKAGES["kiekr"], folder, f"route-{len(records):02d}", list(path),
                                marker=marker, expected_change=prior)
        record["scenario"] = name
        if record["status"] == "captured":
            screen_contents[path] = content_signature(nodes)
        records.append(record)
        checkpoint(records, [list(path) for _, path, _, _ in pending])
        if record["status"] != "captured" or record.get("signature") in signatures or len(path) >= 4:
            continue
        signatures.add(record.get("signature"))
        # Dynamic scans follow the curated routes. Each discovered path stays
        # anchored to its known tab instead of accidentally inheriting a previous one.
        if not path:
            continue
        before = content_signature(nodes)
        options = {v for n in nodes if target(n) for v in labels(n) if v.casefold() in REFERENCE - NAV}
        if path[-1].casefold() in {"settings", "more options", "advanced", "general"}:
            for _ in range(2):
                try:
                    if not device.scroll(nodes, PACKAGES["kiekr"]):
                        break
                    _, nodes = device.snapshot(PACKAGES["kiekr"])
                except (RuntimeError, subprocess.SubprocessError):
                    break
                options.update(v for n in nodes if target(n) for v in labels(n) if v.casefold() in REFERENCE - NAV)
        for value in sorted(options, key=str.casefold):
            next_path = (*path, value)
            if next_path not in seen_paths and not any(value.casefold() == step.casefold() for step in path):
                seen_paths.add(next_path)
                pending.append(("discovered", next_path, None, before))
    return records, [list(path) for _, path, _, _ in pending]


def write_inventory(args, results, pending):
    data = {"app": args.app, "package": PACKAGES[args.app], "environment": args.run_label,
            "screens": results, "pending_reference_paths": pending,
            "scope": "Read-only navigation. BLE-gated, unknown and unavailable routes are reported separately."}
    (args.output / "inventory.json").write_text(json.dumps(data, indent=2, ensure_ascii=False), encoding="utf8")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", help="ADB device serial when more than one device is connected")
    parser.add_argument("--output", type=Path, default=Path("android-comparison"))
    parser.add_argument("--app", choices=PACKAGES, required=True)
    parser.add_argument("--run-label", choices=("emulator-fixture", "emulator-no-radio", "physical"), required=True)
    parser.add_argument("--reference-limit", type=int, default=16)
    parser.add_argument("--only", nargs="+", choices=DUALMESH, help="Limit DualMesh captures to named scenarios")
    parser.add_argument("--require", nargs="*", default=[], help="Names of capture scenarios required to pass")
    parser.add_argument("--accept-reference-rules", action="store_true", help="Operator-authorized consent in isolated KiekR emulator only")
    args = parser.parse_args()
    args.output.mkdir(parents=True, exist_ok=True)
    device = Device(args.serial)
    if args.accept_reference_rules:
        if args.app != "kiekr" or args.run_label != "emulator-no-radio":
            parser.error("Consent is authorized only for the isolated reference emulator")
        serial = device.adb("get-serialno").decode().strip()
        if not re.fullmatch(r"emulator-\d+", serial):
            parser.error("Consent requires a local Android emulator")
        device.launch(PACKAGES["kiekr"])
        xml, nodes = device.snapshot(PACKAGES["kiekr"])
        if match(nodes, "Community rules"):
            (args.output / "consent-before.xml").write_bytes(xml)
            (args.output / "consent-before.png").write_bytes(device.adb("exec-out", "screencap", "-p"))
            allowed = {"accept", "i accept", "agree", "i agree", "accept community rules", "agree and continue", "accept and continue"}
            choices = [n for n in nodes if target(n) and any(v.casefold() in allowed for v in labels(n))]
            if len(choices) == 1:
                device.tap(choices[0])
                xml, nodes = device.snapshot(PACKAGES["kiekr"])
                (args.output / "consent-after.xml").write_bytes(xml)
                (args.output / "consent-after.png").write_bytes(device.adb("exec-out", "screencap", "-p"))
            else:
                print("Consent control not uniquely identified; retaining gate evidence", flush=True)
            if match(nodes, "Community rules"):
                print("Community rules gate remains; interior comparison blocked", flush=True)
    if args.app == "dualmesh":
        results = []
        for name, (path, marker) in DUALMESH.items():
            if args.only is None or name in args.only:
                results.append(capture(device, PACKAGES[args.app], args.output, name, path, marker)[0])
                write_inventory(args, results, [])

        pending = []
    else:
        results, pending = reference(device, args.output, args.reference_limit, lambda records, paths: write_inventory(args, records, paths))
    write_inventory(args, results, pending)
    for item in results:
        print(item["status"], item["name"], " / ".join(item["path"]), item.get("reason", ""), flush=True)
    passing = {i["name"] for i in results if i["status"] == "captured"}
    return 1 if set(args.require)-passing else 0


if __name__ == "__main__":
    raise SystemExit(main())
