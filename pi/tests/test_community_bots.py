import json
import os
import tempfile
import unittest
from datetime import datetime, timezone
from pathlib import Path
from unittest.mock import patch

from flask import Flask

import bot_library
import collector
import messaging
import monitoring


class CommunityBots(unittest.TestCase):
    def setUp(self):
        scratch = tempfile.TemporaryDirectory()
        self.addCleanup(scratch.cleanup)
        db = patch.object(messaging, "DB", Path(scratch.name) / "dualmesh.db")
        db.start()
        self.addCleanup(db.stop)
        environment = patch.dict(os.environ, {
            "DUALMESH_WEATHER_STATION_USA": "KPHL",
            "DUALMESH_WEATHER_STATION_PHILLY": "",
            "DUALMESH_WEATHER_FORECAST_URL_USA": "https://api.weather.gov/gridpoints/PHI/50,75/forecast",
            "DUALMESH_WEATHER_FORECAST_URL_PHILLY": "",
            "DUALMESH_WEATHER_PLACES_USA": "{}",
            "DUALMESH_WEATHER_PLACES_PHILLY": "{}",
            "DUALMESH_BOT_LOCATION_USA": "39.95,-75.16",
            "DUALMESH_BOT_LOCATION_PHILLY": "",
            "DUALMESH_BOT_INFO_USA": "TEST radio",
        })
        environment.start()
        self.addCleanup(environment.stop)
        admin = patch.object(bot_library, "admin_token", return_value="a" * 40)
        admin.start()
        self.addCleanup(admin.stop)
        self.headers = {"Authorization": "Bearer " + "a" * 40}
        app = Flask(__name__)
        messaging.install(app)
        self.client = app.test_client()
        self.now = 1_800_000_000

    def test_all_community_commands_queue_only_on_the_selected_network_and_slot(self):
        expected = {
            "status": "USB online",
            "battery": "battery_mv 4200",
            "help": "!alerts",
            "info": "USA: TEST radio",
            "checkin": "check-in received",
            "repeater": "TEST repeater",
            "sun": "rise 11:22",
            "moon": "Waxing Crescent",
            "weather": "NWS KPHL: 12°C",
            "dice": "2d6: 4, 4 = 8",
            "trace": "2 observed hops",
            "ping": "SNR 7 dB",
            "uptime": "1d 1h 2m",
            "nodes": "1 known nodes",
            "heard": "TEST repeater",
            "forecast": "NWS forecast fixture",
            "alerts": "Wind Advisory",
            "temp": "12°C",
            "stats": "recv 42",
            "time": datetime.fromtimestamp(self.now, timezone.utc).strftime("%Y-%m-%d %H:%M UTC"),
        }
        library = self.client.get("/api/bot-library?radio=USA").json
        self.assertEqual(set(library["community_commands"]), set(expected))
        for command in expected:
            response = self.client.post("/api/bot-library/USA", headers=self.headers,
                                        json={"id": command, "trigger": f"!{command}", "channel": 1})
            self.assertEqual(response.json, {"ok": True, "enabled": False})
        with messaging.connect() as db:
            db.execute("INSERT INTO radio_channels VALUES ('USA',1,'#fixture')")
            collector.run_bot(db, "USA", {"channel_idx": 1, "text": "!ping"}, self.now)
            self.assertEqual(db.execute("SELECT COUNT(*) FROM outbox").fetchone()[0], 0)
            db.execute("UPDATE bot_rules SET enabled=1")
            db.execute("INSERT INTO radio_state VALUES('USA',1,?)", (self.now,))
            key = "ab" * 32
            db.execute("INSERT INTO contacts(radio,key,name) VALUES('USA',?,'TEST repeater')", (key,))
            monitoring.save_node(db, "USA", key, {"type": 2, "last_advert": self.now})
            db.execute("""INSERT INTO rx_packets(radio,at,kind,raw,signature,duplicate,rssi,snr,path,hops,route)
                        VALUES('USA',?,'TXT','1501ab','fixture',0,-80,7,'ab',1,'FLOOD')""", (self.now,))
            instant = datetime.fromtimestamp(self.now, timezone.utc).isoformat()
            for kind, data in (("stats_core", {"battery_mv": 4200}), ("stats_packets", {"recv": 42})):
                db.execute("INSERT INTO events(timestamp,radio,event_type,payload) VALUES(?,'USA',?,?)",
                           (instant, kind, json.dumps(data)))
            db.execute("INSERT INTO bot_observations VALUES('USA','KPHL',?,'NWS KPHL: 12°C')", (self.now,))
            source = bot_library.astronomy_source(bot_library.location("USA"), self.now)
            for kind, report, provider in (
                ("sun", "USNO sun: rise 11:22 UTC", source),
                ("moon", "USNO moon: set 21:17 UTC · Waxing Crescent", source),
                ("forecast", "NWS forecast fixture", bot_library.forecast_url("USA")),
                ("alerts", "NWS active: Wind Advisory", bot_library.location("USA")),
                ("temp", "NWS KPHL: 12°C", "KPHL"),
            ):
                bot_library.store_report(db, "USA", "", kind, self.now, report, provider)
            with patch.object(bot_library, "pi_uptime", return_value=90120), patch.object(bot_library.secrets, "randbelow", return_value=3):
                for command, fragment in expected.items():
                    with self.subTest(command=command):
                        # Reset response budgets inside the simulation without advancing cached observations.
                        db.execute("DELETE FROM bot_activity")
                        db.execute("DELETE FROM bot_last")
                        text = f"TEST sender: !{command}" + (" 2d6" if command == "dice" else "")
                        packet = {"channel_idx": 1, "text": text, "SNR": 7, "path_len": 2}
                        before = db.execute("SELECT COUNT(*) FROM outbox").fetchone()[0]
                        collector.run_bot(db, "Philly", packet, self.now)
                        collector.run_bot(db, "USA", dict(packet, channel_idx=2), self.now)
                        self.assertEqual(db.execute("SELECT COUNT(*) FROM outbox").fetchone()[0], before)
                        collector.run_bot(db, "USA", packet, self.now)
                        row = db.execute("SELECT radio,target,body,status FROM outbox ORDER BY id DESC LIMIT 1").fetchone()
                        self.assertEqual((row["radio"], row["target"], row["status"]), ("USA", "1", "queued"))
                        self.assertIn(fragment, row["body"])
                        self.assertLessEqual(len(row["body"].encode()), 120)
        entries = self.client.get("/api/rules/USA").json["rules"]
        self.assertEqual({row["template_id"] for row in entries}, set(expected))

    def test_help_lists_every_enabled_command_without_packet_truncation(self):
        with messaging.connect() as db:
            db.executemany("INSERT INTO bot_templates VALUES('USA',?,?)",
                           (("!" + command, command) for command in bot_library.COMMUNITY_COMMANDS))
            db.executemany("INSERT INTO bot_rules VALUES('USA',?,'Fixture',1)",
                           (("!" + command,) for command in bot_library.COMMUNITY_COMMANDS))
            pages = [bot_library.render(db, "USA", "!help", "", self.now, argument=str(page)) for page in (1, 2)]
            self.assertIn("Commands 1/2", pages[0])
            self.assertIn("Commands 2/2", pages[1])
            self.assertTrue(all(len(page.encode()) <= 120 for page in pages))
            listed = set("\n".join(pages).replace(",", "").split())
            self.assertTrue({"!" + cmd for cmd in bot_library.COMMUNITY_COMMANDS}.issubset(listed))
            self.assertIn("Acknowledge a check-in", bot_library.render(db, "USA", "!help", "", self.now, argument="checkin"))

    def test_location_provider_parsing_and_per_network_cache_validation(self):
        point = bot_library.location("USA")
        astronomy = {"properties": {"data": {
            "sundata": [{"phen": "Rise", "time": "11:22"}, {"phen": "Set", "time": "21:17"}],
            "moondata": [{"phen": "Set", "time": "20:19"}], "curphase": "Waning Crescent",
        }}}
        with patch.object(bot_library, "fetch_json", return_value=astronomy) as provider:
            details = bot_library.fetch_astronomy(point, self.now)
            self.assertEqual(details["sun"], "USNO sun: rise 11:22, set 21:17 UTC")
            self.assertIn("Waning Crescent", details["moon"])
            self.assertIn("tz=0", provider.call_args.args[0])
        with patch.object(bot_library, "fetch_json", return_value={"features": [
            {"properties": {"event": "High Wind Warning"}}, {"properties": {"event": "High Wind Warning"}},
        ]}) as provider:
            self.assertEqual(bot_library.fetch_alerts(point), "NWS active: High Wind Warning")
            self.assertIn("point=", provider.call_args.args[0])
        templates = self.client.get("/api/bot-library?radio=Philly").json["templates"]
        self.assertFalse(next(item for item in templates if item["id"] == "alerts")["available"])
        self.assertEqual(self.client.post("/api/bot-library/Philly", headers=self.headers,
                         json={"id": "alerts", "trigger": "!alerts"}).status_code, 409)
        with messaging.connect() as db:
            db.execute("INSERT INTO bot_templates VALUES('USA','!alerts','alerts')")
            bot_library.store_report(db, "USA", "", "alerts", self.now, "NWS: clear", point)
            self.assertEqual(bot_library.render(db, "USA", "!alerts", "", self.now), "NWS: clear")
            self.assertIn("unavailable", bot_library.render(db, "USA", "!alerts", "", self.now + 1800))
            with patch.dict(os.environ, {"DUALMESH_BOT_LOCATION_USA": "40,-70"}):
                self.assertIn("unavailable", bot_library.render(db, "USA", "!alerts", "", self.now))
