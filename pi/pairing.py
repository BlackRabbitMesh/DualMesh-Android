"""HTTPS device pairing with local approval and independently revocable devices."""
import argparse
from contextlib import closing
import hashlib
from pathlib import Path
import re
import sqlite3
import time
import uuid

from flask import g, jsonify, request

SCHEMA = """
CREATE TABLE IF NOT EXISTS paired_devices (
    id TEXT PRIMARY KEY,
    proof TEXT NOT NULL UNIQUE,
    label TEXT NOT NULL,
    requested INTEGER NOT NULL,
    approved INTEGER,
    revoked INTEGER
);
"""
DEVICE_PREFIX = "dm-device-v1."
PENDING_SECONDS = 600


def digest(value):
    return hashlib.sha256(value.encode("ascii")).hexdigest()


def proof_header():
    value = request.headers.get("Authorization", "")
    prefix = "Bearer " + DEVICE_PREFIX
    return value[len(prefix):] if value.startswith(prefix) else ""


def valid_proof(value):
    return re.fullmatch(r"[a-f0-9]{64}", value) is not None


def install(app, connect):
    @app.before_request
    def authenticate_device():
        g.paired_device = None
        if not request.path.startswith("/api/") or request.path.startswith("/api/pairing/"):
            return None
        authorization = request.headers.get("Authorization", "")
        if authorization.startswith("Bearer " + DEVICE_PREFIX):
            proof = proof_header()
            if valid_proof(proof):
                with connect() as db:
                    record = db.execute(
                        "SELECT id FROM paired_devices WHERE proof=? AND approved IS NOT NULL AND revoked IS NULL",
                        (digest(proof),),
                    ).fetchone()
                    if record:
                        g.paired_device = record["id"]
            if not g.paired_device:
                return jsonify(error="This device pairing is unavailable or revoked"), 403
        if (app.config.get("DUALMESH_REQUIRE_PAIRING") and request.method not in ("GET", "HEAD", "OPTIONS")
                and not g.paired_device):
            from monitoring import admin_token, authorize
            if not authorize(admin_token()):
                return jsonify(error="Pair this phone in DualMesh settings"), 403
        return None

    @app.post("/api/device/revoke")
    def revoke_self():
        if not g.paired_device:
            return jsonify(error="Device authorization required"), 403
        with connect() as db:
            db.execute("UPDATE paired_devices SET revoked=? WHERE id=? AND revoked IS NULL",
                       (int(time.time()), g.paired_device))
        return jsonify(revoked=True)

    @app.post("/api/pairing/request")
    def pair_request():
        proof = proof_header()
        if not valid_proof(proof):
            return jsonify(error="Invalid device credential"), 400
        now = int(time.time())
        with connect() as db:
            db.execute("BEGIN IMMEDIATE")
            db.execute("DELETE FROM paired_devices WHERE approved IS NULL AND requested<?", (now-PENDING_SECONDS,))
            existing = db.execute("SELECT id,approved,revoked FROM paired_devices WHERE proof=?", (digest(proof),)).fetchone()
            if existing:
                status = "revoked" if existing["revoked"] else "approved" if existing["approved"] else "pending"
                return jsonify(id=existing["id"], status=status)
            if db.execute("SELECT COUNT(*) FROM paired_devices WHERE approved IS NULL").fetchone()[0] >= 10:
                return jsonify(error="Too many pending pairing requests. Try again in ten minutes."), 429
            body = request.get_json(silent=True)
            label = body.get("label") if isinstance(body, dict) else ""
            label = "".join(c for c in label if c.isprintable())[:64] if isinstance(label, str) else ""
            device_id = uuid.uuid4().hex
            db.execute("INSERT INTO paired_devices(id,proof,label,requested) VALUES(?,?,?,?)",
                       (device_id, digest(proof), label or "Android phone", now))
            return jsonify(id=device_id, status="pending"), 201


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("command", choices=("list", "approve", "revoke"))
    parser.add_argument("device", nargs="?")
    args = parser.parse_args()
    if args.command != "list" and not re.fullmatch(r"[a-f0-9]{32}", args.device or ""):
        parser.error("Use the exact request ID displayed on your phone.")
    database = Path(__file__).with_name("dualmesh.db")
    with closing(sqlite3.connect(database)) as db, db:
        db.row_factory = sqlite3.Row
        db.executescript(SCHEMA)
        now = int(time.time())
        if args.command == "list":
            for row in db.execute("SELECT id,label,approved,revoked FROM paired_devices WHERE approved IS NOT NULL OR requested>=?", (now-PENDING_SECONDS,)):
                status = "revoked" if row["revoked"] else "approved" if row["approved"] else "pending"
                print(row["id"], status, row["label"])
        elif args.command == "approve":
            from monitoring import admin_token, TOKEN_FILE
            if not admin_token():
                import os
                import secrets
                try:
                    with os.fdopen(os.open(TOKEN_FILE, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600), "w") as token_file:
                        token_file.write(secrets.token_hex(32) + "\n")
                except FileExistsError:
                    parser.error("The existing command encryption key is unavailable. Restore it before approval.")
            if not db.execute("UPDATE paired_devices SET approved=? WHERE id=? AND approved IS NULL AND requested>=?",
                              (now, args.device, now-PENDING_SECONDS)).rowcount:
                parser.error("No active pending request matches this ID.")
            print("Device approved.")
        else:
            if not db.execute("UPDATE paired_devices SET revoked=? WHERE id=? AND approved IS NOT NULL AND revoked IS NULL",
                              (now, args.device)).rowcount:
                parser.error("No approved device matches this ID.")
            print("Device revoked.")


if __name__ == "__main__":
    main()
