import sqlite3
import json
import subprocess
from pathlib import Path
from flask import Flask, jsonify, request

app = Flask(__name__)
app.config["DUALMESH_REQUIRE_PAIRING"] = True
DB = Path(__file__).parent / "dualmesh.db"

@app.route("/api/status")
def status():
    active = subprocess.run(
        ["systemctl", "is-active", "dualmesh.service"],
        capture_output=True, text=True
    ).stdout.strip()

    radios = {}
    with sqlite3.connect(DB) as db:
        db.row_factory = sqlite3.Row
        for name in ["USA", "Philly"]:
            info = db.execute(
                """SELECT payload, timestamp FROM events
                WHERE radio=? AND event_type='self_info'
                ORDER BY id DESC LIMIT 1""",
                (name,)
            ).fetchone()

            count = db.execute(
                """SELECT COUNT(*) FROM events
                WHERE radio=? AND event_type='rx_log_data'""",
                (name,)
            ).fetchone()[0]

            radios[name] = {
                "info": json.loads(info["payload"]) if info else {},
                "last_seen": info["timestamp"] if info else None,
                "packets": count
            }

        events = db.execute(
            """SELECT timestamp, radio, event_type, payload
            FROM events ORDER BY id DESC LIMIT 50"""
        ).fetchall()

    return jsonify(
        service=active,
        radios=radios,
        events=[dict(e) for e in events]
    )

@app.route("/")
def home():
    return """
<!DOCTYPE html>
<html>
<head>
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>DualMesh HUB</title>
<style>
*{box-sizing:border-box}
body{background:#10151d;color:#eee;font-family:Arial;margin:0;padding:16px}
h1{color:#69b7ff;margin-bottom:5px}
.card{background:#1b2533;border:1px solid #344255;border-radius:14px;padding:16px;margin:12px 0}
.green{color:#49dc91}
.blue{color:#69b7ff}
.muted{color:#9daaba}
.big{font-size:28px;font-weight:bold}
.event{padding:10px 0;border-bottom:1px solid #344255;font-size:12px;overflow-wrap:anywhere}
button{background:#69b7ff;color:#10151d;border:0;padding:12px;border-radius:8px;width:100%;font-weight:bold}
</style>
</head>
<body>
<h1>DualMesh HUB</h1>
<a style="color:#69b7ff" href="/messages">Open Messaging & Bots</a>
<div class="muted">Dual Radio MeshCore Server</div>
<div class="card" id="status">Connecting...</div>
<div id="radios"></div>
<button onclick="refresh()">Refresh Dashboard</button>
<h2>Live Activity</h2>
<div class="card" id="events"></div>
<script>
function el(tag,text,cls){
  const e=document.createElement(tag);
  e.textContent=text;
  if(cls)e.className=cls;
  return e;
}
async function refresh(){
  try{
    const r=await fetch('/api/status');
    const d=await r.json();
    const s=document.getElementById('status');
    s.textContent='Collector: '+d.service;
    s.className='card '+(d.service==='active'?'green':'muted');
    const root=document.getElementById('radios');
    root.replaceChildren();
    for(const [name,radio] of Object.entries(d.radios)){
      const i=radio.info;
      const c=el('div','','card');
      c.append(
        el('h2',name+' Mesh','blue'),
        el('div',i.name||'Not detected'),
        el('p',(i.radio_freq??'--')+' MHz','big'),
        el('p','Bandwidth: '+(i.radio_bw??'--')+' kHz'),
        el('p','Spreading factor: '+(i.radio_sf??'--')),
        el('p','Coding rate: 4/'+(i.radio_cr??'--')),
        el('p','TX power: '+(i.tx_power??'--')+' dBm'),
        el('p','Received packets: '+radio.packets,'green'),
        el('small','Last identification: '+(radio.last_seen||'Never'),'muted')
      );
      root.append(c);
    }
    const events=document.getElementById('events');
    events.replaceChildren();
    for(const e of d.events){
      events.append(el('div',e.timestamp+' | '+e.radio+' | '+e.event_type+' | '+e.payload,'event'));
    }
  }catch(e){
    document.getElementById('status').textContent='Dashboard connection lost';
  }
}
refresh();
setInterval(refresh,3000);
</script>
</body>
</html>
"""


@app.route("/gps")
def gps():
    return """
<!DOCTYPE html>
<html>
<head>
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>DualMesh GPS</title>
<style>
body{background:#10151d;color:white;font-family:Arial;padding:20px}
h1{color:#69b7ff}
button{padding:15px;width:100%;background:#69b7ff;border:0;border-radius:8px;font-size:18px}
pre{white-space:pre-wrap;font-size:16px}
</style>
</head>
<body>
<h1>DualMesh GPS</h1>
<button onclick="startGPS()">Start GPS</button>
<p id="saved"></p><pre id="status">Waiting for GPS...</pre>
<script>
let watch = null;
function startGPS(){
 const out = document.getElementById('status');
 if(!window.isSecureContext){
  out.textContent='HTTPS connection is not trusted';
  return;
 }
 if(!navigator.geolocation){
  out.textContent='GPS unavailable';
  return;
 }
 if(watch !== null) navigator.geolocation.clearWatch(watch);
 watch = navigator.geolocation.watchPosition(
 p => {
  const c = p.coords;
  fetch('/api/gps', {
   method:'POST',
   headers:{'Content-Type':'application/json'},
   body:JSON.stringify({
    timestamp:p.timestamp,
    latitude:c.latitude,
    longitude:c.longitude,
    accuracy:c.accuracy,
    speed:c.speed,
    heading:c.heading
   })
  }).then(r => {
   if(!r.ok) throw Error('GPS rejected');
   document.getElementById('saved').textContent =
    'GPS saved to Raspberry Pi';
  }).catch(() => {
   document.getElementById('saved').textContent =
    'GPS upload failed';
  });

  out.textContent = [
   'GPS ACTIVE',
   'Latitude: '+c.latitude,
   'Longitude: '+c.longitude,
   'Accuracy: '+c.accuracy+' meters',
   'Speed: '+(c.speed === null ? 'Unavailable' : (c.speed*2.23694).toFixed(1)+' mph'),
   'Heading: '+(c.heading ?? 'Unavailable'),
   'Updated: '+new Date(p.timestamp).toLocaleTimeString()
  ].join(String.fromCharCode(10));
 },
 e => out.textContent='GPS ERROR: '+e.message,
 {enableHighAccuracy:true,maximumAge:0,timeout:20000}
 );
}
</script>
</body>
</html>
"""


@app.route("/api/gps", methods=["POST"])
def save_gps():
    import math
    import time
    try:
        d = request.get_json()
        lat = float(d["latitude"])
        lon = float(d["longitude"])
        acc = float(d["accuracy"])
        ts = float(d["timestamp"]) / 1000
        if not all(map(math.isfinite, [lat, lon, acc, ts])):
            raise ValueError()
        if not (-90 <= lat <= 90 and -180 <= lon <= 180):
            raise ValueError()
        if acc < 0 or abs(time.time() - ts) > 30:
            raise ValueError()
        speed = None if d.get("speed") is None else float(d["speed"])
        heading = None if d.get("heading") is None else float(d["heading"])
        if not all(value is None or math.isfinite(value) for value in (speed, heading)):
            raise ValueError()
        if speed is not None and not 0 <= speed <= 1000:
            raise ValueError()
        if heading is not None and not 0 <= heading <= 360:
            raise ValueError()
    except (ValueError, TypeError, KeyError):
        return jsonify(ok=False), 400

    with sqlite3.connect(DB, timeout=10) as db:
        db.execute(
            """INSERT INTO gps_positions
            (timestamp, latitude, longitude,
            accuracy, speed, heading)
            VALUES (?, ?, ?, ?, ?, ?)""",
            (ts, lat, lon, acc, speed, heading)
        )
    return jsonify(ok=True)

from messaging import install
install(app)
try:
    from live_map import install_map
except ModuleNotFoundError as exc:
    if exc.name != "live_map": raise
else:
    install_map(app)

if __name__ == "__main__":
    app.run(host="0.0.0.0", port=8080, ssl_context=("certs/server.crt", "certs/server.key"))
