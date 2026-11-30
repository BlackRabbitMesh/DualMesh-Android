import asyncio
import json
import sqlite3
import tempfile
import time
import unittest
from pathlib import Path
from unittest.mock import AsyncMock, patch
from types import SimpleNamespace

from flask import Flask
from meshcore.events import Event, EventType

import collector
import live_map
import messaging
import monitoring

with tempfile.TemporaryDirectory() as startup:
    original = messaging.DB
    messaging.DB = Path(startup) / "dualmesh.db"
    import dashboard
    messaging.DB = original


class DualMeshTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.db = Path(temp.name) / "dualmesh.db"
        for module in (dashboard, live_map, messaging):
            old = module.DB
            self.addCleanup(setattr, module, "DB", old)
            module.DB = self.db
        app = Flask(__name__)
        messaging.install(app)
        live_map.install_map(app)
        app.add_url_rule("/api/gps", view_func=dashboard.save_gps, methods=["POST"])
        self.client = app.test_client()

    def send(self, radio="USA", kind="channel", target="0", body="Hello", request_id="retry"):
        return self.client.post("/api/messages/" + radio, json=dict(kind=kind,target=target,body=body,request_id=request_id))

    def sync(self, radio="USA", query=""):
        return self.client.get("/api/sync/" + radio + query).get_json()

    def test_private_channel_requires_a_confirmed_slot(self):
        self.assertEqual(409, self.send(target="1").status_code)
        with messaging.connect() as db:
            self.assertEqual(0, db.execute("SELECT COUNT(*) FROM outbox").fetchone()[0])
            db.execute("INSERT INTO radio_channels(radio,slot,name) VALUES('USA',1,'#test')")
        response = self.send(target="1", request_id="confirmed-slot")
        self.assertEqual(200, response.status_code)
        self.assertEqual("queued", response.json["status"])
        self.assertEqual(200, self.send(target="0", request_id="public-slot").status_code)

    def test_migration_idempotency_and_network_isolation(self):
        old = self.db.with_name("legacy.db")
        with sqlite3.connect(old) as db:
            db.executescript("""CREATE TABLE outbox(id INTEGER PRIMARY KEY, radio TEXT, kind TEXT, target TEXT, body TEXT, status TEXT DEFAULT 'queued', detail TEXT DEFAULT '', created REAL);
              INSERT INTO outbox VALUES(1,'USA','channel','0','legacy','submitted','',1);
              CREATE TABLE bots(radio TEXT PRIMARY KEY, enabled INTEGER, trigger TEXT, reply TEXT);
              INSERT INTO bots VALUES('USA',1,'!ping','pong');""")
        messaging.DB = old
        messaging.initialize()
        messaging.initialize()
        self.assertEqual(self.sync()["outgoing"][0]["body"], "legacy")
        self.assertEqual(self.client.get("/api/rules/USA").get_json()["rules"][0]["trigger"], "!ping")
        self.assertEqual(self.send().json, self.send().json)
        self.assertEqual(self.send(body="changed").status_code, 409)
        self.assertNotEqual(self.send("Philly").json["id"], self.send().json["id"])
        self.assertEqual(len(self.sync("Philly")["outgoing"]), 1)
        self.assertEqual(self.send(body="é" * 61).status_code, 400)

    def test_private_ack_timeout_early_ack_and_recovery(self):
        self.send(kind="direct", target="ab" * 32)
        job = collector.claim("USA")
        response = Event(EventType.MSG_SENT, {"expected_ack": b"mesh", "suggested_timeout": 15_000})
        commands = SimpleNamespace(send_msg=AsyncMock(return_value=response))
        radio = SimpleNamespace(commands=commands)
        asyncio.run(collector.dispatch(radio, "USA", job))
        commands.send_msg.assert_awaited_once_with(bytes.fromhex("ab" * 32), "Hello")
        collector.record("Philly", Event(EventType.ACK, {"code": b"mesh".hex()}))
        collector.record("USA", Event(EventType.ACK, {"code": "deadbeef"}))
        self.assertEqual(self.sync()["outgoing"][0]["status"], "awaiting ACK")
        collector.record("USA", Event(EventType.ACK, {"code": b"mesh".hex()}))
        self.assertEqual(self.sync()["outgoing"][0]["status"], "acknowledged")

        self.send(kind="direct", target="ab" * 32, request_id="early")
        async def early(*args):
            collector.record("USA", Event(EventType.ACK, {"code": b"mesh".hex()}))
            return response
        commands.send_msg.side_effect = early
        asyncio.run(collector.dispatch(radio, "USA", collector.claim("USA")))
        self.assertEqual(self.sync()["outgoing"][0]["status"], "acknowledged")

        self.send(kind="direct", target="ab" * 32, request_id="timeout")
        commands.send_msg.side_effect = None
        asyncio.run(collector.dispatch(radio, "USA", collector.claim("USA")))
        with messaging.connect() as db:
            db.execute("UPDATE outbox SET deadline=0 WHERE status='awaiting ACK'")
        self.send(request_id="interrupted")
        collector.claim("USA")
        collector.recover()
        self.assertEqual([row["status"] for row in self.sync()["outgoing"][:2]], ["unconfirmed","ACK timed out"])

    def test_serial_worker_retries_only_its_usb_assignment(self):
        async def scenario():
            mock = AsyncMock(side_effect=[OSError("unplugged"), asyncio.CancelledError()])
            with patch.object(collector.MeshCore, "create_serial", mock), patch.object(collector.asyncio, "sleep", AsyncMock()):
                with self.assertRaises(asyncio.CancelledError):
                    await collector.monitor("USA", "/dev/serial/by-id/usa",
                                            {"USA":"/dev/serial/by-id/usa","Philly":"/dev/serial/by-id/philly"})
            self.assertEqual(mock.await_count, 2)
            for call in mock.await_args_list:
                self.assertEqual(call.args, ("/dev/serial/by-id/usa", 115200))
            self.assertFalse(self.sync()["online"])
        asyncio.run(scenario())

    def test_channel_bots_and_contacts(self):
        result = self.client.post("/api/rules/USA", json={"rules":[{"enabled":True,"trigger":"!ping","reply":"pong","channel":2}]})
        self.assertEqual(result.status_code, 200)
        with messaging.connect() as db:
            db.execute("INSERT INTO radio_channels(radio,slot,name) VALUES('USA',2,'#bot')")
        ping = lambda index: Event(EventType.CHANNEL_MSG_RECV, {"text":"Sender: !ping","channel_idx":index,"sender_timestamp":42})
        collector.record("USA", ping(0))
        collector.record("USA", ping(2))
        collector.record("USA", ping(2))
        collector.record("Philly", ping(2))
        self.assertEqual([row["body"] for row in self.sync()["outgoing"]], ["pong"])
        self.assertEqual(self.sync("Philly")["outgoing"], [])
        self.assertEqual(len(self.sync(query="?after=1")["events"]), 2)
        radio = SimpleNamespace(commands=SimpleNamespace(send_chan_msg=AsyncMock(return_value=Event(EventType.OK, {}))))
        asyncio.run(collector.dispatch(radio, "USA", collector.claim("USA")))
        radio.commands.send_chan_msg.assert_awaited_once_with(2, "pong")
        self.assertEqual(self.sync()["outgoing"][0]["status"], "submitted")

        key = "ab" * 32
        with messaging.connect() as db:
            collector.save_contact(db, "USA", key, "Original")
            collector.save_contact(db, "Philly", key, "Philly contact")
        self.assertEqual(self.client.post(f"/api/contacts/USA/{key}", json={"alias":"Friend","hidden":True}).status_code, 200)
        with messaging.connect() as db:
            collector.save_contact(db, "USA", key, "Updated")
        self.assertEqual(self.sync()["contacts"][0], dict(key=key, name="Updated", alias="Friend", hidden=1))
        self.assertEqual(self.sync("Philly")["contacts"][0]["alias"], "")

    def test_monitor_reports_observed_statistics_and_hides_stale_samples(self):
        collector.set_online("USA",True)
        collector.record("USA", Event(EventType.SELF_INFO, {"name":"Field radio","radio_freq":910.525}))
        collector.record("USA", Event(EventType.STATS_CORE, {"battery_mv":4100,"uptime_secs":180}))
        radios = self.client.get("/api/monitor").json["radios"]
        self.assertEqual(radios["USA"]["info"]["name"],"Field radio")
        self.assertEqual(radios["USA"]["core"]["battery_mv"],4100)
        self.assertNotIn("core",radios["Philly"])
        collector.set_online("USA",False)
        self.assertNotIn("core",self.client.get("/api/monitor").json["radios"]["USA"])

    def test_radio_configuration_requires_token_and_confirmation_and_stays_scoped(self):
        fields = dict(action="radio",freq=910.525,bw=125,sf=7,cr=5)
        key = self.db.with_name("radio-admin.token")
        key.write_text("x"*48)
        collector.set_online("USA",True)
        with patch.object(monitoring,"TOKEN_FILE",key):
            view = "/api/radio/USA"
            headers = {"Authorization":"Bearer "+"x"*48}
            self.assertEqual(self.client.post(view,json=fields).status_code,403)
            self.assertEqual(self.client.post(view,json=fields,headers=headers).status_code,400)
            self.assertEqual(self.client.post(view,json={**fields,"confirm":True,"freq":875},headers=headers).status_code,400)
            self.assertEqual(self.client.post(view,json={**fields,"confirm":True},headers=headers).status_code,202)
        radio = SimpleNamespace(commands=SimpleNamespace(set_radio=AsyncMock(return_value=Event(EventType.OK,{})),send_appstart=AsyncMock(
            return_value=Event(EventType.SELF_INFO,dict(radio_freq=910.525,radio_bw=125,radio_sf=7,radio_cr=5)))))
        asyncio.run(collector.configure(radio,"Philly"))
        radio.commands.set_radio.assert_not_awaited()
        asyncio.run(collector.configure(radio,"USA"))
        radio.commands.set_radio.assert_awaited_once_with(freq=910.525,bw=125,sf=7,cr=5)
        self.assertEqual(self.client.get(view).json["commands"][0]["state"],"applied")

    def test_bot_activity_is_scoped_and_labels_outbox(self):
        self.client.post("/api/rules/USA",json={"rules":[{"enabled":True,"trigger":"!ping","reply":"pong"}]})
        collector.record("USA",Event(EventType.CHANNEL_MSG_RECV,{"text":"Peer: !ping","channel_idx":0,"sender_timestamp":123}))
        self.assertEqual(self.sync()["outgoing"][0]["bot_trigger"],"!ping")
        self.assertEqual(self.client.get("/api/bot-activity/USA").json["totals"][0]["count"],1)
        self.assertEqual(self.client.get("/api/bot-activity/Philly").json["recent"],[])

    def test_private_channel_key_is_sealed_and_never_returned(self):
        token = self.db.with_name("radio-admin.token")
        token.write_text("s"*48)
        collector.set_online("USA",True)
        key = "9f"*16
        with patch.object(monitoring,"TOKEN_FILE",token):
            response = self.client.post("/api/radio/USA",headers={"Authorization":"Bearer "+"s"*48},
                json=dict(action="channel",slot=2,name="Private",secret=key,confirm=True))
            self.assertEqual(response.status_code,202)
            with messaging.connect() as db:
                self.assertNotIn(key,db.execute("SELECT payload FROM radio_commands").fetchone()[0])
            commands = SimpleNamespace(set_channel=AsyncMock(return_value=Event(EventType.OK,{})),
                get_channel=AsyncMock(return_value=Event(EventType.CHANNEL_INFO,dict(channel_idx=2,channel_name="Private",channel_secret=bytes.fromhex(key)))))
            asyncio.run(collector.configure(SimpleNamespace(commands=commands),"USA"))
            commands.set_channel.assert_awaited_once_with(2,"Private",bytes.fromhex(key))
            info = self.client.get("/api/radio/USA").json
            self.assertNotIn(key,json.dumps(info))
            self.assertEqual(info["channels"],[dict(slot=2,name="Private",generation=0)])

    def test_original_rules_writer_still_works_after_rollback(self):
        with messaging.connect() as db:
            db.execute("INSERT INTO bot_rules VALUES('USA','!old','reply',1)")
        self.assertEqual(self.client.get("/api/rules/USA").json["rules"][0]["trigger"], "!old")

    def test_gps_rejects_malformed_optional_fields(self):
        with messaging.connect() as db:
            db.execute("""CREATE TABLE gps_positions(timestamp REAL, latitude REAL, longitude REAL,
                accuracy REAL, speed REAL, heading REAL)""")
        fix = dict(timestamp=time.time() * 1000, latitude=39, longitude=-75, accuracy=10)
        self.assertEqual(self.client.post("/api/gps", json={**fix, "speed": "fast"}).status_code, 400)
        self.assertEqual(self.client.post("/api/gps", json={**fix, "heading": 420}).status_code, 400)
        self.assertEqual(self.client.post("/api/gps", json={**fix, "speed": -1}).status_code, 400)
        self.assertEqual(self.client.post("/api/gps", json={**fix, "speed": 4.5, "heading": 180}).status_code, 200)
        with messaging.connect() as db:
            row = db.execute("SELECT speed, heading FROM gps_positions").fetchone()
        self.assertEqual(tuple(row), (4.5, 180))

    def test_live_map_gps_and_history_paging(self):
        with messaging.connect() as db:
            db.executescript("""CREATE TABLE gps_positions(timestamp REAL, latitude REAL, longitude REAL, accuracy REAL, speed REAL, heading REAL);
                CREATE TABLE mapped_packets(packet_id INTEGER, timestamp REAL, radio TEXT, packet_type TEXT, node_name TEXT, latitude REAL,
                longitude REAL, accuracy REAL, gps_age REAL, rssi REAL, snr REAL, path TEXT);""")
            db.executemany("INSERT INTO events(timestamp,radio,event_type,payload) VALUES('2026-11-28T00:00:00Z','USA','channel_message',?)",
                           [(json.dumps({"channel_idx": 0, "text": str(i)}),) for i in range(130)])
        self.assertEqual(self.client.post("/api/gps", json=dict(timestamp=time.time()*1000,latitude=39,longitude=-75,accuracy=10)).status_code, 200)
        self.assertEqual(self.client.get("/api/map").json["gps"]["latitude"], 39)
        self.assertEqual(self.client.get("/map").status_code, 200)
        self.assertEqual(self.client.get("/messages").status_code, 200)
        latest = self.sync()
        self.assertTrue(latest["more"])
        self.assertEqual(latest["events"][0]["id"], 130)
        self.assertEqual(len(self.sync(query="?before=31")["events"]), 30)
        forward = self.sync(query="?after=0")
        self.assertEqual(forward["events"][0]["id"], 1)
        self.assertEqual(forward["events"][-1]["id"], 100)


if __name__ == "__main__":
    unittest.main()
