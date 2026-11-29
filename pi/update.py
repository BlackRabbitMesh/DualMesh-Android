#!/usr/bin/env python3
"""Install this bundle into an existing DualMesh Pi deployment."""
import argparse
import ast
from datetime import datetime, timezone
import json
import os
from pathlib import Path
import shlex
import shutil
import sqlite3
import subprocess
import time

BUNDLE = Path(__file__).resolve().parent
FILES = ("collector.py", "messaging.py", "pairing.py", "monitoring.py", "traffic.py", "presets.py", "radio-presets.json", "repeater.py", "bot_library.py", "release_update.py", "messages.html", "dashboard.py", "live_map.py", "leaflet.js", "leaflet.css", "LEAFLET-LICENSE", "radios.json")
UNITS = {"dualmesh.service": "collector.py", "dualmesh-dashboard.service": "dashboard.py"}


def command(*args):
    return subprocess.check_output(args, text=True).strip()


def config(root):
    file = root / "radios.json"
    if file.is_file():
        return json.loads(file.read_text())
    # Read the assignments from the deployed collector without executing it.
    assignments = {}
    for node in ast.parse((root / "collector.py").read_text()).body:
        if isinstance(node, ast.Assign) and len(node.targets) == 1 and isinstance(node.targets[0], ast.Name):
            if node.targets[0].id in ("BASE", "RADIOS"):
                assignments[node.targets[0].id] = node.value

    def path_value(node):
        if isinstance(node, ast.BinOp) and isinstance(node.op, ast.Add) and isinstance(node.left, ast.Name) and node.left.id == "BASE":
            return ast.literal_eval(assignments["BASE"]) + ast.literal_eval(node.right)
        return ast.literal_eval(node)

    paths = assignments.get("RADIOS")
    if not isinstance(paths, ast.Dict):
        raise RuntimeError("Supply stable USA and Philly USB paths in radios.json before updating.")
    return {ast.literal_eval(key): path_value(value) for key, value in zip(paths.keys, paths.values)}


def preflight(root):
    for unit, name in UNITS.items():
        working = command("systemctl", "show", "--property=WorkingDirectory", "--value", unit)
        execution = command("systemctl", "show", "--property=ExecStart", "--value", unit)
        if (Path(working).resolve() != root or str(root / ".venv/bin/python") not in execution or
                str(root / name) not in execution or not (root / name).is_file()):
            raise RuntimeError(f"{unit} does not match the supplied deployment")
    overrides = command("systemctl", "show", "--property=Environment", "--value", "dualmesh.service")
    if any(value.startswith("DUALMESH_RADIOS=") for value in shlex.split(overrides)):
        raise RuntimeError("Remove the collector's alternate DUALMESH_RADIOS path before using this updater")
    if not all((root / name).is_file() for name in ("certs/server.crt", "certs/server.key", "dualmesh.db")):
        raise RuntimeError("The configured HTTPS certificates and database must already exist")
    command(str(root / ".venv/bin/python"), "-c",
            "from importlib.metadata import version; import flask; from meshcore import MeshCore, EventType; "
            "assert version('meshcore') == '2.3.19', 'Expected meshcore 2.3.19'")
    with sqlite3.connect((root / "dualmesh.db").as_uri() + "?mode=ro", uri=True) as db:
        db.execute("SELECT packet_id,timestamp,radio,packet_type,node_name,latitude,longitude,accuracy,gps_age,rssi,snr,path FROM mapped_packets LIMIT 1")
        db.execute("SELECT timestamp,latitude,longitude,accuracy,speed,heading FROM gps_positions LIMIT 1")
        db.execute("SELECT id,timestamp,radio,event_type,payload FROM events LIMIT 1")
    paths = config(root)
    if (set(paths) != {"USA", "Philly"} or
            any(not isinstance(path, str) or not path.startswith("/dev/serial/by-id/") for path in paths.values()) or
            len({Path(path).resolve() for path in paths.values()}) != 2):
        raise RuntimeError("Expected distinct stable /dev/serial/by-id USB paths")
    return paths


def ownership(path, root):
    owner = root.stat()
    os.chown(path, owner.st_uid, owner.st_gid)


def replace(source, destination, root):
    temporary = destination.with_name("." + destination.name + ".new")
    shutil.copy2(source, temporary)
    ownership(temporary, root)
    os.replace(temporary, destination)


def snapshot(database, destination):
    if destination.exists():
        raise FileExistsError(destination)
    with sqlite3.connect(database.as_uri() + "?mode=ro", uri=True) as original, sqlite3.connect(destination) as copy:
        original.backup(copy)


def stop():
    command("systemctl", "stop", "dualmesh-dashboard.service", "dualmesh.service")


def start():
    command("systemctl", "start", "dualmesh.service", "dualmesh-dashboard.service")
    previous = None
    stable = 0
    for _ in range(20):
        time.sleep(1)
        processes = tuple(command("systemctl", "show", "--property=MainPID", "--value", unit) for unit in UNITS)
        stable = stable + 1 if processes == previous and all(pid.isdigit() and int(pid) > 0 for pid in processes) else 0
        if stable >= 5:
            return
        previous = processes
    raise RuntimeError("DualMesh services did not start. Check systemctl status and journalctl.")


def restore_files(root, backup):
    manifest = json.loads((backup / "manifest.json").read_text())
    if set(manifest) != set(FILES):
        raise RuntimeError("Unexpected backup file list")
    for name, existed in manifest.items():
        if existed:
            replace(backup / name, root / name, root)
        else:
            (root / name).unlink(missing_ok=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", default="/home/pi/dualmesh", type=Path)
    operation = parser.add_mutually_exclusive_group(required=True)
    operation.add_argument("--check", action="store_true")
    operation.add_argument("--apply", action="store_true")
    operation.add_argument("--rollback", type=Path)
    args = parser.parse_args()
    root = args.root.resolve()
    if args.check:
        preflight(root)
        print("Deployment preflight passed.")
        return
    if os.geteuid() != 0:
        raise RuntimeError("Use sudo for apply or rollback.")
    if args.rollback:
        backup = args.rollback.resolve()
        if backup.parent != root or not backup.name.startswith(".dualmesh-backup-"):
            raise RuntimeError("Choose an update backup inside the deployment directory.")
        stop()
        restore_files(root, backup)
        start()
        print("Previous code restored. The current database was retained.")
        return

    paths = preflight(root)
    for name in FILES[:-1]:
        if not (BUNDLE / name).is_file():
            raise RuntimeError(f"Incomplete bundle: {name}")
    timestamp = datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%S%fZ")
    backup = root / (".dualmesh-backup-" + timestamp)
    backup.mkdir(mode=0o700)
    stop()
    replaced = False
    try:
        manifest = {name: (root / name).is_file() for name in FILES}
        for name, existed in manifest.items():
            if existed:
                shutil.copy2(root / name, backup / name)
        (backup / "manifest.json").write_text(json.dumps(manifest))
        snapshot(root / "dualmesh.db", backup / "dualmesh.db")
        (backup / "new-radios.json").write_text(json.dumps(paths, indent=2) + "\n")
        replaced = True
        for name in FILES[:-1]:
            replace(BUNDLE / name, root / name, root)
        replace(backup / "new-radios.json", root / "radios.json", root)
        start()
    except Exception:
        if replaced:
            stop()
            restore_files(root, backup)
        start()
        raise
    print(f"Update installed. Rollback backup: {backup}")


if __name__ == "__main__":
    main()
