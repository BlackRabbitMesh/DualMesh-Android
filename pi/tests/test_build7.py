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


class Build7Repeater(unittest.TestCase):
    def test_radio_reply_uses_documented_comma_separated_shape(self):
        import repeater
        self.assertEqual(repeater.read_radio("> 906.875,250.000,10,5"),
                         dict(radio_freq=906.875, radio_bw=250, radio_sf=10, radio_cr=5))
        self.assertIsNone(repeater.read_radio("OK - reboot to apply"))
        self.assertIsNone(repeater.read_radio("> 906.875,250,10"))


class Build7Presets(unittest.TestCase):
    def test_build6_cached_catalog_receives_offband_presets_without_losing_rows(self):
        import json
        import presets
        with tempfile.TemporaryDirectory() as folder, patch.object(messaging, "DB", Path(folder) / "dualmesh.db"):
            messaging.initialize()
            with messaging.connect() as db:
                legacy = [{"id": "legacy", "source": "https://example.com/legacy"}]
                db.execute("INSERT INTO preset_catalog VALUES(1,?)", (json.dumps(legacy),))
                catalog = presets.published_catalog(db)
                self.assertEqual(catalog[0], legacy[0])
                by_id = {row["id"]: row for row in catalog}
                self.assertEqual(by_id["offband-usa-queencitycon"]["freq"], 919.5)
                self.assertIn("offband-usa-arizona", by_id)
