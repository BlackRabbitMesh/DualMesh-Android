"""Summarize screen inventories and rendered evidence without matching proprietary artwork."""
import argparse
from collections import Counter
import json
from pathlib import Path
from PIL import Image

GROUPS = {
    "Chats": ({"chats", "chat", "messages"}, ["chats", "chat-public"]),
    "Nodes": ({"nodes", "contacts"}, ["nodes", "node-detail", "repeater"]),
    "Map": ({"map"}, ["map"]),
    "Radio": ({"my nodes", "radio", "device", "devices"}, ["radios", "radio-settings", "radio-controls"]),
    "Settings": ({"settings", "more"}, ["settings", "pairing", "coverage", "gps-notifications"]),
    "Traffic": ({"monitor", "traffic", "live traffic"}, ["traffic", "packet-detail"]),
    "Channels": ({"channels"}, ["channels-usa", "channels-philly", "discovery"]),
}


def load(folder):
    records = json.loads((folder / "inventory.json").read_text(encoding="utf8"))
    for screen in records["screens"]:
        if screen.get("screenshot"):
            with Image.open(folder / screen["screenshot"]) as image:
                palette = Counter(image.convert("RGB").resize((45, 80)).quantize(colors=8).convert("RGB").getdata())
                screen["render"] = {"size": list(image.size), "palette": ["#%02x%02x%02x" % color for color, _ in palette.most_common(4)]}
    return records


def summary(item):
    if not item:
        return "Unobserved"
    result = item["status"]
    if item.get("render"):
        pixels = "×".join(map(str, item["render"]["size"]))
        result += f"; {pixels}; {len(item['controls'])} labelled nodes; " + " ".join(item["render"]["palette"])
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for value in ("reference", "baseline", "candidate", "output"):
        parser.add_argument(value, type=Path)
    args = parser.parse_args()
    reference = load(args.reference)
    baseline = {x["name"]: x for x in load(args.baseline)["screens"]}
    candidate = {x["name"]: x for x in load(args.candidate)["screens"]}
    lines = ["# Android comparison", "",
        "KiekR ran without a live Bluetooth radio. DualMesh ran with an isolated, seeded Pi service. "
        "A recorded control or fixture response does not establish real radio behavior.", "",
        "Colors are sampled dominant screenshot colors. UI hierarchy records label, control state and pixel bounds. "
        "Hierarchy data does not expose rendered font families or point sizes.", "",
        "| Area | KiekR navigation evidence | Baseline DualMesh | Candidate DualMesh |",
        "| --- | --- | --- | --- |"]
    for topic, (aliases, screens) in GROUPS.items():
        found = [s for s in reference["screens"] if s["path"] and s["path"][-1].casefold() in aliases and s["status"] == "captured"]
        ref = "; ".join(f"{s['name']} {summary(s)}" for s in found[:2]) or "Unobserved"
        before = "<br>".join(f"{name}: {summary(baseline.get(name))}" for name in screens)
        after = "<br>".join(f"{name}: {summary(candidate.get(name))}" for name in screens)
        lines.append(f"| {topic} | {ref} | {before} | {after} |")
    lines += ["", "## Coverage gaps", ""]
    for title, entries in (("KiekR", reference["screens"]), ("DualMesh baseline", baseline.values()), ("DualMesh candidate", candidate.values())):
        for item in entries:
            if item["status"] != "captured":
                reason = item.get("reason", f"Expected marker absent: {item.get('marker')}")
                lines.append(f"- {title} {item['name']}: {reason}")
    lines += ["", f"KiekR breadcrumbs remaining at the crawl limit: {len(reference['pending_reference_paths'])}.",
              "Unobserved features may require hardware, permissions, a different account or a navigation path outside the safe crawler."]
    args.output.write_text("\n".join(lines) + "\n", encoding="utf8")


if __name__ == "__main__":
    main()
