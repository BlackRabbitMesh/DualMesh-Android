import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

import bot_library
import messaging


class Build7Bots(unittest.TestCase):
    def test_solar_uses_observation_timestamp_and_suppresses_stale_data(self):
        now = 1_800_000_000
        with tempfile.TemporaryDirectory() as folder, patch.object(messaging, "DB", Path(folder) / "dualmesh.db"):
            messaging.initialize()
            with messaging.connect() as db:
                db.execute("INSERT INTO bot_templates VALUES('USA','!solar','solar')")
                db.execute("INSERT INTO bot_solar VALUES(1,?,?)", (now - 300, 101))
                self.assertIn("101 sfu", bot_library.render(db, "USA", "!solar", "", now))
                self.assertEqual(bot_library.render(db, "USA", "!solar", "", now + 172800),
                                 "NOAA solar flux unavailable")

    def test_healthcheck_distinguishes_fresh_offline_and_stale(self):
        now = 1_800_000_000
        with tempfile.TemporaryDirectory() as folder, patch.object(messaging, "DB", Path(folder) / "dualmesh.db"):
            messaging.initialize()
            with messaging.connect() as db:
                db.execute("INSERT INTO bot_templates VALUES('Philly','!healthcheck','healthcheck')")
                db.execute("INSERT INTO radio_state VALUES('Philly',0,?)", (now - 2,))
                self.assertIn("USB offline", bot_library.render(db, "Philly", "!healthcheck", "", now))
                self.assertIn("stale", bot_library.render(db, "Philly", "!healthcheck", "", now + 30))


class Build7Coverage(unittest.TestCase):
    def test_separate_authorized_keys_and_cached_reads(self):
        import os
        from flask import Flask
        import live_map
        app = Flask(__name__)
        live_map.install_map(app)
        client = app.test_client()
        with patch.object(live_map, "authorize", return_value=False):
            self.assertEqual(client.get("/api/meshmapper/coverage/USA").status_code, 403)
        with patch.object(live_map, "authorize", return_value=True), patch.dict(os.environ, {
            "DUALMESH_MESHMAPPER_USA_KEY": "usa-fixture", "DUALMESH_MESHMAPPER_PHILLY_KEY": "philly-fixture",
        }), patch.object(live_map, "fetch_coverage", side_effect=lambda key: {"region": key}) as fetch:
            self.assertEqual(client.get("/api/meshmapper/coverage/USA").json["coverage"]["region"], "usa-fixture")
            self.assertEqual(client.get("/api/meshmapper/coverage/Philly").json["coverage"]["region"], "philly-fixture")
            client.get("/api/meshmapper/coverage/USA")
            self.assertEqual(fetch.call_count, 2)
