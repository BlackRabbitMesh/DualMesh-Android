"""Seed real Pi endpoints for an isolated HTTPS Android test. No radio is started."""
import json
import os
from datetime import datetime, timezone
from pathlib import Path
import time

import live_map
import messaging
import monitoring

root = Path(os.environ["RUNNER_TEMP"]) / "dualmesh-pi-fixture"
messaging.DB = live_map.DB = root / "fixture.db"
import dashboard
dashboard.DB = messaging.DB
app = dashboard.app
now = int(time.time())
stamp = datetime.fromtimestamp(now, timezone.utc).isoformat()

with messaging.connect() as db:
    db.executescript("""
        CREATE TABLE gps_positions(timestamp REAL, latitude REAL, longitude REAL,
             accuracy REAL, speed REAL, heading REAL);
        CREATE TABLE mapped_packets(packet_id INTEGER, timestamp REAL, radio TEXT, packet_type TEXT,
             node_name TEXT, latitude REAL, longitude REAL, accuracy REAL, gps_age REAL, rssi REAL, snr REAL, path TEXT);
    """)
    for network, frequency, prefix, latitude in (("USA", 910.525, "ab", 40.0), ("Philly", 919.5, "ef", 39.9)):
        db.execute("INSERT INTO radio_state VALUES(?,1,?)", (network, now))
        for slot, name in ((0, "Public"), (1, "#fixture"), (2, "")):
            db.execute("INSERT INTO radio_channels VALUES(?,?,?)", (network, slot, name))
        for index, role in enumerate(("Repeater", "Room", "Sensor"), 2):
            key = (prefix if index == 2 else f"{index}a") + ("1" if network == "USA" else "2") * 62
            name = f"TEST {network} {role}"
            db.execute("INSERT INTO contacts(radio,key,name) VALUES(?,?,?)", (network, key, name))
            monitoring.save_node(db, network, key, dict(type=index,last_advert=now,adv_lat=latitude+.001*index,adv_lon=-75,observed_hops=1,observed_snr=8))
        next_hop="cd" if network=="USA" else "fa"
        next_key=next_hop+"8"*62
        db.execute("INSERT INTO contacts(radio,key,name) VALUES(?,?,?)",(network,next_key,f"TEST {network} Second Hop"))
        monitoring.save_node(db,network,next_key,dict(type=2,last_advert=now,adv_lat=latitude+.02,adv_lon=-74.98))
        for kind, payload in (
            ("self_info",dict(name=f"TEST {network} radio",radio_freq=frequency,radio_bw=62.5,radio_sf=7,radio_cr=5)),
            ("channel_message",dict(channel_idx=0,text=f"TEST {network}: Connected fixture message")),
        ):
            db.execute("INSERT INTO events(timestamp,radio,event_type,payload) VALUES(?,?,?,?)",
                       (stamp,network,kind,json.dumps(payload)))
        db.execute("INSERT INTO bot_rules VALUES(?,'!fixture','TEST response',0)", (network,))
        db.execute("""INSERT INTO rx_packets(radio,at,kind,raw,signature,duplicate,rssi,snr,path,hops,route,channel,decoded)
                      VALUES(?,?,'GRP_TXT',?,?,0,-72,8,?,2,'FLOOD','Public','TEST: Synthetic reception')""",
                   (network,now,"1502"+prefix+next_hop,"test-packet-"+network,prefix+next_hop))

@app.before_request
def fixture_heartbeat():
    with messaging.connect() as db:
        db.execute("UPDATE radio_state SET updated=?",(time.time(),))


app.run(host="127.0.0.1",port=8443,ssl_context=(root/"server.crt",root/"server.key"))
