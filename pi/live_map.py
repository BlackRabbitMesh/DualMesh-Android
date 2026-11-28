import sqlite3
from pathlib import Path
from flask import jsonify

DB = Path(__file__).parent / "dualmesh.db"

def install_map(app):

    @app.route("/api/map")
    def map_data():
        with sqlite3.connect(DB) as db:
            db.row_factory = sqlite3.Row

            packets = db.execute("""
                SELECT packet_id, timestamp, radio,
                packet_type, node_name, latitude,
                longitude, accuracy, gps_age,
                NULLIF(rssi,0) AS rssi, snr, path
                FROM mapped_packets
                ORDER BY packet_id DESC LIMIT 1000
            """).fetchall()

            gps = db.execute("""
                SELECT * FROM gps_positions
                ORDER BY timestamp DESC LIMIT 1
            """).fetchone()

        return jsonify(
            packets=[dict(p) for p in packets],
            gps=dict(gps) if gps else None
        )

    @app.route("/map")
    def live_map():
        return """
<!DOCTYPE html>
<html>
<head>
<meta name="viewport"
content="width=device-width, initial-scale=1">
<title>DualMesh Live Map</title>
<link rel="stylesheet"
href="https://unpkg.com/leaflet@1.9.4/dist/leaflet.css">
<script src="https://unpkg.com/leaflet@1.9.4/dist/leaflet.js"></script>
<style>
body {
 margin:0;background:#10151d;
 color:white;font-family:Arial;
}
header {padding:12px;}
h2 {margin:0 0 10px;color:#69b7ff;}
#map {height:65dvh;width:100%;}
button {
 padding:10px;background:#263649;
 color:white;border:0;border-radius:6px;
}
a {color:#69b7ff;}
#status {padding:12px;}
</style>
</head>
<body>
<header>
<h2>DualMesh Live Map</h2>
<label>
<input type="checkbox" id="usa" checked>
USA
</label>
<label>
<input type="checkbox" id="philly" checked>
Philly
</label>
<button onclick="centerGPS()">Center GPS</button>
<p><a href="/">Dashboard</a> |
<a href="/gps">GPS Tracking</a></p>
</header>
<div id="map"></div>
<div id="status">Loading...</div>
<script>
const map=L.map('map').setView([39.74,-75.55],13);

L.tileLayer(
'https://tile.openstreetmap.org/{z}/{x}/{y}.png',
{maxZoom:19,attribution:'&copy; OpenStreetMap contributors'}
).addTo(map);

const packets=L.layerGroup().addTo(map);
const gpsLayer=L.layerGroup().addTo(map);
let latestGPS=null;
let centered=false;

function centerGPS(){
 if(latestGPS){
  map.setView(
   [latestGPS.latitude,latestGPS.longitude],16
  );
 }
}

async function refresh(){
 try{
  const response=await fetch('/api/map');
  if(!response.ok) throw Error('API error');
  const data=await response.json();

  packets.clearLayers();
  gpsLayer.clearLayers();

  let usa=0,philly=0;

  for(const p of data.packets){
   if(p.radio==='USA') usa++;
   if(p.radio==='Philly') philly++;

   if(p.radio==='USA' &&
      !document.getElementById('usa').checked) continue;

   if(p.radio==='Philly' &&
      !document.getElementById('philly').checked) continue;

   const color=p.radio==='USA'?'#268cff':'#ff9d32';

   const marker=L.circleMarker(
    [p.latitude,p.longitude],
    {radius:7,color:color,fillOpacity:0.7}
   ).addTo(packets);

   const popup=document.createElement('div');
   popup.style.whiteSpace='pre-line';
   popup.textContent=[
    p.radio+' Mesh',
    p.node_name||p.packet_type,
    'RSSI: '+(p.rssi??'Unavailable'),
    'SNR: '+(p.snr??'Unavailable'),
    'GPS accuracy: '+p.accuracy.toFixed(1)+' m',
    'Path: '+(p.path||'Direct/empty')
   ].join('\\n');

   marker.bindPopup(popup);
  }

  if(data.gps){
   latestGPS=data.gps;

   L.circle(
    [latestGPS.latitude,latestGPS.longitude],
    {radius:latestGPS.accuracy,color:'#39dc91'}
   ).addTo(gpsLayer);

   L.circleMarker(
    [latestGPS.latitude,latestGPS.longitude],
    {radius:8,color:'#39dc91',fillOpacity:1}
   ).addTo(gpsLayer).bindPopup('Last phone GPS position');

   if(!centered){
    centerGPS();
    centered=true;
   }
  }

  document.getElementById('status').textContent=
   'USA: '+usa+' | Philly: '+philly+
   ' | Last GPS: '+(latestGPS?
   new Date(latestGPS.timestamp*1000).toLocaleTimeString():
   'Unavailable');

 }catch(e){
  document.getElementById('status').textContent=
   'Map connection error: '+e.message;
 }
}

document.getElementById('usa').onchange=refresh;
document.getElementById('philly').onchange=refresh;

refresh();
setInterval(refresh,3000);
</script>
</body>
</html>
"""
