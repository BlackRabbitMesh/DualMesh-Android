import base64
import struct
from pathlib import Path
import tempfile
import unittest

from flask import Flask
import messaging
from unittest.mock import patch


class DevicePairingTest(unittest.TestCase):
    def setUp(self):
        scratch = tempfile.TemporaryDirectory()
        self.addCleanup(scratch.cleanup)
        mock = patch.object(messaging, "DB", Path(scratch.name) / "dualmesh.db")
        mock.start()
        self.addCleanup(mock.stop)
        app = Flask(__name__)
        app.config["DUALMESH_REQUIRE_PAIRING"] = True
        messaging.install(app)
        self.client = app.test_client()

    def test_pending_approval_restart_and_revocation(self):
        proof = {"Authorization": "Bearer dm-device-v1." + "a"*64}
        response = self.client.post("/api/pairing/request", headers=proof, json={"label": "Phone"})
        self.assertEqual(201, response.status_code)
        device_id = response.json["id"]
        self.assertEqual(403, self.client.get("/api/admin/session", headers=proof).status_code)
        self.assertEqual(403, self.client.post("/api/messages/USA", json={}).status_code)
        with messaging.connect() as db:
            row = db.execute("SELECT * FROM paired_devices").fetchone()
            self.assertNotEqual(row["proof"], "a"*64)
            db.execute("UPDATE paired_devices SET approved=1 WHERE id=?", (device_id,))
        restarted = Flask("restarted")
        restarted.config["DUALMESH_REQUIRE_PAIRING"] = True
        messaging.install(restarted)
        client = restarted.test_client()
        self.assertEqual(200, client.get("/api/admin/session", headers=proof).status_code)
        for network in messaging.RADIOS:
            self.assertEqual(200, client.post("/api/messages/" + network, headers=proof,
                             json={"kind": "channel", "target": "0", "body": "test"}).status_code)
        wrong = {"Authorization": "Bearer dm-device-v1." + "b"*64}
        self.assertEqual(403, client.get("/api/admin/session", headers=wrong).status_code)
        with messaging.connect() as db:
            self.assertEqual(messaging.RADIOS, tuple(row[0] for row in db.execute("SELECT radio FROM outbox ORDER BY id")))
        self.assertEqual(200, client.post("/api/device/revoke", headers=proof, json={}).status_code)
        self.assertEqual(403, client.get("/api/admin/session", headers=proof).status_code)
        self.assertEqual("revoked", client.post("/api/pairing/request", headers=proof).json["status"])

    def test_unpaired_writes_and_expired_requests(self):
        for path in ("/api/radio/Philly", "/api/rules/USA", "/api/repeater/Philly", "/api/gps",
                     "/api/presets", "/api/device/revoke"):
            self.assertEqual(403, self.client.post(path, json={}).status_code, path)
        proof = {"Authorization": "Bearer dm-device-v1." + "c"*64}
        first = self.client.post("/api/pairing/request", headers=proof, json={}).json["id"]
        with messaging.connect() as db:
            db.execute("UPDATE paired_devices SET requested=0 WHERE id=?", (first,))
        second = self.client.post("/api/pairing/request", headers=proof, json={}).json["id"]
        self.assertNotEqual(first, second)
        self.assertEqual(403, self.client.get("/api/admin/session", headers=proof).status_code)

    def test_ssh_registration_depends_on_local_approval_and_rejects_key_replacement(self):
        path = "/api/device/ssh"
        proof = {"Authorization": "Bearer dm-device-v1." + "d"*64}
        device = self.client.post("/api/pairing/request", headers=proof, json={}).json["id"]
        self.assertEqual(403, self.client.get(path, headers=proof).status_code)
        with messaging.connect() as db:
            db.execute("UPDATE paired_devices SET approved=1 WHERE id=?", (device,))
        self.assertEqual("none", self.client.get(path, headers=proof).json["status"])

        def key(last):
            fields = (b"ssh-rsa", bytes((1, 0, 1)), bytes((0, 128)) + bytes(254) + bytes((last,)))
            blob = b"".join(struct.pack(">I", len(field)) + field for field in fields)
            return "ssh-rsa " + base64.b64encode(blob).decode("ascii")

        self.assertEqual(400, self.client.post(path, headers=proof,
                         json={"public_key": 'command="id" ' + key(1)}).status_code)
        for _ in range(2):
            self.assertEqual("pending", self.client.post(path, headers=proof, json={"public_key": key(1)}).json["status"])
        self.assertEqual(409, self.client.post(path, headers=proof, json={"public_key": key(3)}).status_code)
        self.assertEqual(403, self.client.get(path).status_code)
        with messaging.connect() as db:
            db.execute("UPDATE paired_ssh SET account='pi',fingerprint='SHA256:test' WHERE device=?", (device,))
        state = self.client.get(path, headers=proof).json
        self.assertEqual("authorized", state["status"])
        self.assertEqual("pi", state["account"])
        self.assertEqual(409, self.client.post("/api/device/revoke", headers=proof).status_code)
