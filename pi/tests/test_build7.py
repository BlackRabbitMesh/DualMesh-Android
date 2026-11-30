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


class Build7Preview(unittest.TestCase):
    def test_live_uptime_preview_requires_admin_and_does_not_transmit(self):
        from flask import Flask
        with tempfile.TemporaryDirectory() as folder, patch.object(messaging, "DB", Path(folder) / "dualmesh.db"):
            messaging.initialize()
            with messaging.connect() as db:
                db.execute("INSERT INTO bot_templates VALUES('USA','!uptime','uptime')")
            app = Flask(__name__)
            bot_library.install(app, messaging.connect, ("USA", "Philly"))
            client = app.test_client()
            request = dict(trigger="!uptime", reply="System uptime")
            with patch.object(bot_library, "admin_token", return_value="a"*32), patch.object(bot_library, "pi_uptime", return_value=90120):
                self.assertEqual(client.post("/api/bot-preview/USA", json=request).status_code, 403)
                response=client.post("/api/bot-preview/USA", json=request, headers={"Authorization":"Bearer "+"a"*32})
                self.assertEqual(response.json, {"reply":"Pi uptime: 1d 1h 2m"})
            with messaging.connect() as db:
                self.assertEqual(db.execute("SELECT COUNT(*) FROM outbox").fetchone()[0], 0)

    def test_response_limits_are_authorized_bounded_and_network_scoped(self):
        from flask import Flask
        with tempfile.TemporaryDirectory() as folder, patch.object(messaging, "DB", Path(folder) / "dualmesh.db"):
            messaging.initialize()
            app = Flask(__name__)
            bot_library.install(app, messaging.connect, ("USA", "Philly"))
            client = app.test_client()
            headers = {"Authorization":"Bearer "+"a"*32}
            with patch.object(bot_library, "admin_token", return_value="a"*32):
                self.assertEqual(client.post("/api/bot-policy/USA",json={"cooldown":60,"burst":2}).status_code,403)
                self.assertEqual(client.post("/api/bot-policy/USA",headers=headers,json={"cooldown":1,"burst":2}).status_code,400)
                self.assertEqual(client.post("/api/bot-policy/USA",headers=headers,json={"cooldown":60,"burst":2}).status_code,200)
            with messaging.connect() as db:
                self.assertEqual(bot_library.rate_limits(db,"USA"),(60,2))
                self.assertEqual(bot_library.rate_limits(db,"Philly"),(30,8))


class Build7TrafficSearch(unittest.TestCase):
    def test_search_resolves_names_and_matches_packet_ids(self):
        from flask import Flask
        import traffic
        with tempfile.TemporaryDirectory() as folder, patch.object(messaging, "DB", Path(folder) / "dualmesh.db"):
            messaging.initialize()
            app = Flask(__name__)
            traffic.install(app, messaging.connect, ("USA","Philly"))
            with messaging.connect() as db:
                db.execute("INSERT INTO contacts(radio,key,name,alias) VALUES(?,?,?,?)",
                           ("USA","ab"+"1"*62,"Actual name","Station alias"))
                db.execute("""INSERT INTO rx_packets(id,radio,at,kind,raw,signature,duplicate,path,hops,route)
                              VALUES(42,'USA',100,'GRP_TXT','1501ab','signature',0,'ab',1,'FLOOD')""")
                db.execute("""INSERT INTO rx_packets(id,radio,at,kind,raw,signature,duplicate,path,hops,route)
                              VALUES(43,'Philly',100,'GRP_TXT','1501ab','another',0,'ab',1,'FLOOD')""")
            client = app.test_client()
            self.assertEqual([p["id"] for p in client.get("/api/traffic?q=Station+alias").json["packets"]],[42])
            self.assertEqual([p["id"] for p in client.get("/api/traffic?q=42").json["packets"]],[42])


class Build7DirectBots(unittest.TestCase):
    def test_direct_replies_require_opt_in_plain_text_and_unique_contact(self):
        from types import SimpleNamespace
        import collector
        with tempfile.TemporaryDirectory() as folder, patch.object(messaging, "DB", Path(folder) / "dualmesh.db"):
            messaging.initialize()
            key="ab"*32
            with messaging.connect() as db:
                for network in ("USA","Philly"):
                    db.execute("INSERT INTO contacts(radio,key,name) VALUES(?,?,?)",(network,key,"Peer"))
                    db.execute("INSERT INTO bot_rules VALUES(?,'!health','OK',1)",(network,))
                db.execute("INSERT INTO contacts(radio,key,name) VALUES('Philly',?,'Other')",(key[:12]+"cd"*26,))
            def receive(network,kind=0):
                collector.record(network,SimpleNamespace(type=collector.DIRECT,payload={
                    "text":"!health","pubkey_prefix":key[:12],"txt_type":kind,"sender_timestamp":1}))
            receive("USA")
            with messaging.connect() as db:
                self.assertEqual(db.execute("SELECT COUNT(*) FROM outbox").fetchone()[0],0)
                db.executemany("INSERT INTO bot_direct_policy VALUES(?)",[("USA",),("Philly",)])
            receive("USA",1)
            receive("Philly")
            receive("USA")
            receive("USA")
            with messaging.connect() as db:
                self.assertEqual([tuple(row) for row in db.execute("SELECT radio,kind,target,body FROM outbox")],
                                 [("USA","direct",key,"OK")])


class Build7LocalIdentity(unittest.TestCase):
    def test_name_and_position_require_confirmation_and_valid_values(self):
        import monitoring
        for action in (dict(action="local_name",name="Desk"),dict(action="local_position",lat=40,lon=-75)):
            with self.assertRaises(ValueError):
                monitoring.parse_command(action)
        with self.assertRaises(ValueError):
            monitoring.parse_command(dict(action="local_name",name="x"*24,confirm=True))
        with self.assertRaises(ValueError):
            monitoring.parse_command(dict(action="local_position",lat=float("nan"),lon=0,confirm=True))
        self.assertEqual(monitoring.parse_command(dict(action="local_name",name="Desk",confirm=True)),
                         ("local_name",{"name":"Desk"}))

    def test_local_name_update_checks_readback_and_flood_uses_firmware_flag(self):
        import asyncio
        import json
        import time
        from types import SimpleNamespace
        from unittest.mock import AsyncMock
        import collector
        from meshcore import EventType
        with tempfile.TemporaryDirectory() as folder, patch.object(messaging, "DB", Path(folder) / "dualmesh.db"):
            messaging.initialize()
            commands=SimpleNamespace(
                set_name=AsyncMock(return_value=SimpleNamespace(type=EventType.OK)),
                send_appstart=AsyncMock(return_value=SimpleNamespace(type=EventType.SELF_INFO,payload={"name":"Wrong"})),
                send_advert=AsyncMock(return_value=SimpleNamespace(type=EventType.OK)),
            )
            with messaging.connect() as db:
                db.execute("INSERT INTO radio_commands(radio,action,payload,state,created) VALUES(?,?,?,?,?)",
                           ("Philly","local_name",json.dumps({"name":"Desk"}),"queued",time.time()))
                db.execute("INSERT INTO radio_commands(radio,action,payload,state,created) VALUES(?,?,?,?,?)",
                           ("USA","local_flood_advert","{}","queued",time.time()))
            for network in ("Philly","USA"):
                asyncio.run(collector.configure(SimpleNamespace(commands=commands),network))
            commands.set_name.assert_awaited_once_with("Desk")
            commands.send_advert.assert_awaited_once_with(flood=True)
            with messaging.connect() as db:
                self.assertEqual([row[0] for row in db.execute("SELECT state FROM radio_commands ORDER BY id")],
                                 ["unconfirmed","submitted"])


class Build7ChannelSafety(unittest.TestCase):
    def test_discovered_channel_cannot_replace_a_slot_filled_after_queueing(self):
        import asyncio
        from types import SimpleNamespace
        from unittest.mock import AsyncMock, patch
        import collector
        cmd=SimpleNamespace(set_channel=AsyncMock())
        with patch.object(collector,"read_channel",AsyncMock(return_value={"channel_name":"Occupied"})):
            state=asyncio.run(collector.configure_channels_or_radio(SimpleNamespace(commands=cmd),"USA",
                               {"action":"channel"},{"slot":2,"name":"#new","require_empty":True}))
        self.assertEqual(state,"rejected")
        cmd.set_channel.assert_not_awaited()

    def test_malformed_retained_advert_is_not_attributed(self):
        import traffic
        for raw in ("","non-hex","15"):
            packet={"kind":"ADVERT","route":"FLOOD","hops":0,"raw":raw}
            self.assertIsNone(traffic.verified_advert(packet,{}))


class Build7Weather(unittest.TestCase):
    def test_current_observations_are_network_scoped_and_expire(self):
        import os
        now=1_800_000_000
        with tempfile.TemporaryDirectory() as folder, patch.object(messaging,"DB",Path(folder)/"dualmesh.db"):
            messaging.initialize()
            with patch.dict(os.environ,{"DUALMESH_WEATHER_STATION_USA":"KPHL","DUALMESH_WEATHER_STATION_PHILLY":"KTTN"}), messaging.connect() as db:
                db.executemany("INSERT INTO bot_templates VALUES(?,'!weather','weather')",[("USA",),("Philly",)])
                db.execute("INSERT INTO bot_observations VALUES('USA','KPHL',?,'NWS KPHL: 12°C')",(now-60,))
                self.assertEqual(bot_library.render(db,"USA","!weather","",now),"NWS KPHL: 12°C")
                self.assertIn("unavailable",bot_library.render(db,"Philly","!weather","",now))
                self.assertIn("unavailable",bot_library.render(db,"USA","!weather","",now+7200))


class Build7MapTiming(unittest.TestCase):
    def test_packet_markers_require_gps_fix_near_actual_reception(self):
        from flask import Flask
        import live_map
        import sqlite3
        with tempfile.TemporaryDirectory() as folder:
            db_path=Path(folder)/"dualmesh.db"
            with patch.object(messaging,"DB",db_path), patch.object(live_map,"DB",db_path):
                messaging.initialize()
                with sqlite3.connect(db_path) as db:
                    db.executescript("""
                        CREATE TABLE mapped_packets(packet_id INTEGER, timestamp REAL, radio TEXT, packet_type TEXT,
                            node_name TEXT, latitude REAL, longitude REAL, accuracy REAL, gps_age REAL, rssi REAL, snr REAL, path TEXT);
                        CREATE TABLE gps_positions(timestamp REAL);
                    """)
                    for index,age in enumerate((2,30,None,-1)):
                        db.execute("INSERT INTO mapped_packets VALUES(?,100,'USA','ADVERT','Node',40,-75,5,?,NULL,NULL,NULL)",(index,age))
                app=Flask(__name__);live_map.install_map(app)
                packets=app.test_client().get("/api/map").json["packets"]
                by_id={packet["packet_id"]:packet for packet in packets}
                self.assertEqual((by_id[0]["latitude"],by_id[0]["longitude"]),(40,-75))
                self.assertTrue(all(by_id[index]["latitude"] is None and by_id[index]["longitude"] is None for index in (1,2,3)))


class Build7RepeaterClock(unittest.TestCase):
    def test_remote_clock_sync_is_a_confirmed_admin_change(self):
        import repeater
        repeater.validate("clock",False)
        repeater.validate("region",False)
        self.assertTrue(repeater.changes("clock sync"))
        with self.assertRaises(ValueError):
            repeater.validate("clock sync",False)
        repeater.validate("clock sync",True)


class Build7GeographicRoutes(unittest.TestCase):
    def test_geographic_route_never_bridges_unknown_hop_or_network(self):
        import live_map
        with tempfile.TemporaryDirectory() as folder, patch.object(messaging,"DB",Path(folder)/"dualmesh.db"):
            messaging.initialize()
            nodes=[]
            with messaging.connect() as db:
                for network,prefix in (("USA","ab"),("USA","bc"),("USA","de"),("Philly","cd")):
                    key=prefix+"1"*62
                    node=dict(radio=network,key=key,name=prefix,type=2,latitude=40,longitude=-75)
                    nodes.append(node)
                    db.execute("INSERT INTO contacts(radio,key,name) VALUES(?,?,?)",(network,key,prefix))
                db.execute("""INSERT INTO rx_packets(id,radio,at,kind,raw,signature,duplicate,path,hops,route)
                              VALUES(42,'USA',100,'GRP_TXT','1504abbccdde','sig',0,'abbccdde',4,'FLOOD')""")
                routes,reception=live_map.map_routes(db,nodes)
            self.assertEqual([[hop["hop"] for hop in part] for part in routes[0]["segments"]],[[1,2]])
            self.assertEqual([node["name"] for node in reception],["de"])


class Build7WeatherArguments(unittest.TestCase):
    def test_args_use_only_configured_recent_network_cache(self):
        now=1_800_000_000
        import os
        with tempfile.TemporaryDirectory() as folder, patch.object(messaging,"DB",Path(folder)/"dualmesh.db"):
            messaging.initialize()
            env={"DUALMESH_WEATHER_PLACES_USA":'{"Airport":{"station":"KPHL"}}'}
            with patch.dict(os.environ,env,clear=True), messaging.connect() as db:
                db.execute("INSERT INTO bot_templates VALUES('USA','!local','weather')")
                db.execute("INSERT INTO bot_templates VALUES('USA','!forecast','forecast')")
                db.execute("INSERT INTO bot_weather_places VALUES('USA','airport','weather',?,'Clear air','KPHL')",(now-1,))
                self.assertEqual(bot_library.render(db,"USA","!local","",now,argument="Airport"),"airport: Clear air")
                self.assertIn("none configured",bot_library.render(db,"USA","!forecast","",now,argument="Airport"))
                self.assertIn("Locations: airport",bot_library.render(db,"USA","!local","",now,argument="another"))
                with patch.dict(os.environ,{"DUALMESH_WEATHER_PLACES_USA":'{"Airport":{"station":"KTTN"}}'}):
                    self.assertIn("unavailable",bot_library.render(db,"USA","!local","",now,argument="Airport"))


class Build7RepeaterRouting(unittest.TestCase):
    def test_manual_route_requires_confirmation_and_correct_hash_width(self):
        import repeater
        repeater.validate("route show",False)
        with self.assertRaises(ValueError):
            repeater.validate("route set 2:abcd",False)
        with self.assertRaises(ValueError):
            repeater.validate("route set 3:abcd",True)
        repeater.validate("route set 2:abcd",True)
        self.assertTrue(repeater.changes("route set 2:abcd"))
        self.assertTrue(repeater.changes("region denyf #example"))

    def test_manual_path_is_only_verified_by_matching_device_readback(self):
        import asyncio
        import repeater
        from meshcore import EventType
        from types import SimpleNamespace
        from unittest.mock import AsyncMock
        key="ab"*32
        before=SimpleNamespace(type=EventType.NEXT_CONTACT,payload={"public_key":key,"out_path_len":-1})
        after=SimpleNamespace(type=EventType.NEXT_CONTACT,payload={
            "public_key":key,"out_path_len":1,"out_path_hash_mode":1,"out_path":"abcd"})
        commands=SimpleNamespace(get_contact_by_key=AsyncMock(side_effect=[before,after]),
                                 change_contact_path=AsyncMock(return_value=SimpleNamespace(type=EventType.OK)))
        state,route=asyncio.run(repeater.local_route(SimpleNamespace(commands=commands),key,"route set 2:abcd"))
        self.assertEqual((state,route["path"]),("route verified","abcd"))
        commands.change_contact_path.assert_awaited_once_with(before.payload,"abcd",path_hash_mode=1)

    def test_acl_group_reads_are_unconfirmed_diagnostics(self):
        import repeater
        for command in ("get acl", "get acl a", "get acl b"):
            repeater.validate(command, False)
            self.assertFalse(repeater.changes(command))

    def test_permission_write_and_region_configuration_are_admin_changes(self):
        import repeater
        for command in ("setperm "+"ab"*32+" 1","setperm "+"ab"*32,"region home #field","region save"):
            self.assertTrue(repeater.changes(command))
            with self.assertRaises(ValueError):
                repeater.validate(command,False)
            repeater.validate(command,True)
        with self.assertRaises(ValueError):
            repeater.validate("setperm "+"ab"*32+" 9",True)

    def test_region_mutation_rejects_prefix_and_verifies_flood_flag(self):
        import asyncio
        import repeater
        from unittest.mock import AsyncMock
        command="region denyf #field"
        operation=repeater.REGION_WRITE.fullmatch(command)
        with patch.object(repeater,"cli",AsyncMock(return_value=("response"," #field-extra F"))) as cli:
            state,_=asyncio.run(repeater.update_region(None,"key",command,operation))
            self.assertIn("no change sent",state)
            cli.assert_awaited_once()
        with patch.object(repeater,"cli",AsyncMock(side_effect=[("response"," #field F"),("response","OK"),("response"," #field ")])) as cli:
            state,_=asyncio.run(repeater.update_region(None,"key",command,operation))
            self.assertEqual(state,"region verified")
            self.assertEqual([call.args[2] for call in cli.await_args_list],["region get #field",command,"region get #field"])

    def test_create_never_overwrites_existing_region(self):
        import asyncio
        import repeater
        from unittest.mock import AsyncMock
        command="region put #field"
        repeater.validate(command,True)
        match=repeater.REGION_CREATE.fullmatch(command)
        with patch.object(repeater,"cli",AsyncMock(return_value=("response"," #field F"))) as cli:
            state,_=asyncio.run(repeater.create_or_remove_region(None,"key",command,match,True))
            self.assertIn("no change sent",state)
            cli.assert_awaited_once()
        with patch.object(repeater,"cli",AsyncMock(side_effect=[("response","Err - unknown region"),("response","OK"),("response"," #field F")])):
            state,_=asyncio.run(repeater.create_or_remove_region(None,"key",command,match,True))
            self.assertEqual(state,"region verified")
