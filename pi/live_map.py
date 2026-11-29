import json
import os
import threading
import time
import urllib.error
import urllib.request
import sqlite3
from pathlib import Path
from flask import abort, jsonify, send_from_directory
from monitoring import admin_token, authorize

DB = Path(__file__).parent / "dualmesh.db"

COVERAGE_ENDPOINT="https://meshmapper.net/coverage.php"
COVERAGE_KEYS={"USA":"DUALMESH_MESHMAPPER_USA_KEY","Philly":"DUALMESH_MESHMAPPER_PHILLY_KEY"}


def fetch_coverage(key):
    request=urllib.request.Request(COVERAGE_ENDPOINT,headers={"X-API-Key":key,"Accept":"application/json"})
    # Avoid forwarding the integration key if the server redirects.
    class NoRedirect(urllib.request.HTTPRedirectHandler):
        def redirect_request(self,req,fp,code,msg,headers,newurl):
            return None

    with urllib.request.build_opener(NoRedirect()).open(request,timeout=10) as response:
        raw=response.read(16*1024*1024+1)
    if len(raw)>16*1024*1024:
        raise ValueError("Coverage response too large")
    data=json.loads(raw)
    if data.get("success") is not True:
        raise ValueError("Coverage request rejected")
    return {field:data.get(field) for field in ("region","region_name","generated_at","data_age_seconds",
                                                 "total_squares","point_count","coverage_type_counts")}


def map_routes(db,nodes):
    from traffic import enrich, identities
    networks=("USA","Philly")
    names=identities(db,networks)
    locations={(node["radio"],node["key"]):node for node in nodes}
    routes,receptions=[],{}
    for radio in networks:
        rows=db.execute("""SELECT * FROM rx_packets WHERE radio=? AND
                           (kind='ADVERT' OR route IN ('FLOOD','TC_FLOOD'))
                           ORDER BY id DESC LIMIT 100""",(radio,))
        for row in rows:
            packet=enrich(dict(row),names[radio])
            def location(hop):
                if hop is None or hop["state"] not in ("resolved","signed advert"):
                    return None
                keys=[key for key in names[radio] if key.startswith(hop["identifier"])]
                return locations.get((radio,keys[0])) if len(keys)==1 else None
            node=location(packet["transmitter"])
            if node:
                receptions.setdefault((radio,node["key"]),dict(node,at=packet["at"],rssi=packet["rssi"],snr=packet["snr"]))
            segment=[]
            segments=[]
            for index,hop in enumerate(packet["observed_path"],1):
                node=location(hop)
                if node is None or node["type"]!=2:
                    if len(segment)>1:segments.append(segment)
                    segment=[]
                else:
                    segment.append(dict(node,hop=index))
            if len(segment)>1:segments.append(segment)
            if segments:
                routes.append(dict(id=packet["id"],radio=radio,at=packet["at"],segments=segments))
    return routes,list(receptions.values())


def install_map(app):
    coverage_cache={}
    coverage_lock=threading.Lock()

    @app.get("/api/meshmapper/coverage/<radio>")
    def mapper_coverage(radio):
        if not authorize(admin_token()):
            return jsonify(error="Valid Pi radio admin token required"),403
        if radio not in COVERAGE_KEYS:
            abort(404)
        key=os.environ.get(COVERAGE_KEYS[radio],"").strip()
        if not key:
            return jsonify(configured=False)
        now=time.monotonic()
        with coverage_lock:
            cached=coverage_cache.get(radio)
            if cached and cached[0]==key and now-cached[1]<900:
                return jsonify(configured=True,**cached[2]),cached[3]
            try:
                coverage=fetch_coverage(key)
                result,status=dict(coverage=coverage),200
            except urllib.error.HTTPError as error:
                reason={401:"Integration key rejected",403:"Integration key rejected",429:"MeshMapper rate limit reached"}
                result,status=dict(error=reason.get(error.code,"MeshMapper request failed")),502
            except (OSError,ValueError,AttributeError):
                result,status=dict(error="MeshMapper returned no usable coverage"),502
            coverage_cache[radio]=(key,now,result,status)
            return jsonify(configured=True,**result),status


    @app.route("/api/map")
    def map_data():
        with sqlite3.connect(DB) as db:
            db.row_factory = sqlite3.Row

            packets = db.execute("""
                SELECT packet_id, timestamp, radio,
                packet_type, node_name,
                CASE WHEN gps_age>=0 AND gps_age<30 AND latitude BETWEEN -90 AND 90
                                                    AND longitude BETWEEN -180 AND 180 THEN latitude END AS latitude,
                CASE WHEN gps_age>=0 AND gps_age<30 AND latitude BETWEEN -90 AND 90
                                                    AND longitude BETWEEN -180 AND 180 THEN longitude END AS longitude,
                accuracy, gps_age,
                NULLIF(rssi,0) AS rssi, snr, path
                FROM mapped_packets
                ORDER BY packet_id DESC LIMIT 1000
            """).fetchall()

            gps = db.execute("""
                SELECT * FROM gps_positions
                ORDER BY timestamp DESC LIMIT 1
            """).fetchone()

            rows = db.execute("""SELECT c.radio,c.key,c.name,c.alias,n.payload FROM node_observations n
                JOIN contacts c USING(radio,key) WHERE c.hidden=0""").fetchall()
            nodes = []
            for row in rows:
                observation = json.loads(row["payload"])
                lat,lon = observation.get("adv_lat"),observation.get("adv_lon")
                if lat is not None and lon is not None and (lat or lon) and -90<=lat<=90 and -180<=lon<=180:
                    nodes.append(dict(radio=row["radio"], key=row["key"], name=row["alias"] or row["name"],
                                      latitude=lat,longitude=lon,type=observation.get("type"),
                                      last_advert=observation.get("last_advert")))

            routes,receptions=map_routes(db,nodes)

        return jsonify(
            nodes=nodes,
            routes=routes, receptions=receptions,
            packets=[dict(p) for p in packets],
            gps=dict(gps) if gps else None,
            upload=dict(supported=False)
        )

    @app.get("/tiles/<int:z>/<int:x>/<int:y>.png")
    def offline_tile(z,x,y):
        if not 0<=z<=19 or not 0<=x<2**z or not 0<=y<2**z:
            abort(404)
        return send_from_directory(Path(__file__).with_name("tiles"),f"{z}/{x}/{y}.png")

    @app.get("/map-assets/<filename>")
    def bundled_map_asset(filename):
        if filename not in ("leaflet.js","leaflet.css"):
            abort(404)
        return send_from_directory(Path(__file__).parent,filename)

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
href="/map-assets/leaflet.css">
<script src="/map-assets/leaflet.js"></script>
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

const street='https://tile.openstreetmap.org/{z}/{x}/{y}.png';
const osm='&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap contributors</a>';
const topo='&copy; OpenStreetMap contributors, SRTM · <a href="https://opentopomap.org">OpenTopoMap (CC-BY-SA)</a>';
let baseLayer=null, baseChoice='Street', baseStatus='', tileErrors=0;
function selectBasemap(name,customUrl='',customAttribution='',cartoKey=''){
 let url=street, attribution=osm, maxNativeZoom=19;
 if(name==='Terrain'){
   url='https://{s}.tile.opentopomap.org/{z}/{x}/{y}.png'; attribution=topo; maxNativeZoom=17;
 }else if(name==='Offline'){
   url='/tiles/{z}/{x}/{y}.png'; attribution=escapeLabel(customAttribution||'Locally installed tiles');
 }else if(name==='Custom'){
   if(!customUrl.toLowerCase().startsWith('https://')||!['{z}','{x}','{y}'].every(x=>customUrl.includes(x))||!customAttribution.trim())return false;
   url=customUrl; attribution=escapeLabel(customAttribution);
 }else if(name==='CARTO'){
   if(!cartoKey)return false;
   url='https://basemaps.cartocdn.com/dark_all/{z}/{x}/{y}.png?api_key='+encodeURIComponent(cartoKey);
   attribution=osm+' &copy; CARTO';
 }
 if(baseLayer)map.removeLayer(baseLayer);
 baseChoice=name;
 tileErrors=0;
 const pane=map.getPane('tilePane');
 pane.style.filter=name==='Dark'?'invert(0.88) hue-rotate(175deg) saturate(0.72)':name==='Light'?'grayscale(0.7) brightness(1.07)':'';
 baseLayer=L.tileLayer(url,{maxZoom:19,maxNativeZoom,attribution,noWrap:true});
 baseLayer.on('tileerror',()=>{
   if(++tileErrors<3)return;
   if(name!=='Street'&&name!=='Light'&&name!=='Dark'&&name!=='Offline'){
     selectBasemap('Street');baseStatus=name+' unavailable · using Street';
   }else baseStatus=name+' tiles unavailable';
 });
 baseLayer.on('tileload',()=>{tileErrors=0;});
 baseStatus='';
 baseLayer.addTo(map);
 return true;
}
function escapeLabel(value){ const element=document.createElement('span');element.textContent=value;return element.innerHTML; }
selectBasemap('Street');
const nodes=(L.markerClusterGroup?L.markerClusterGroup({showCoverageOnHover:false,maxClusterRadius:35}):L.layerGroup()).addTo(map);
let visibleTypes=new Set([0,1,2,3,4]);
function setNodeTypes(values){visibleTypes=new Set(values);refresh();}
let nodeQuery='', follow=false, traffic=true, pendingNode=null, activeNode=null, activePacket=null;
function setMapDark(dark){ selectBasemap(dark?'Dark':'Street'); }
function findNodes(text){nodeQuery=text.trim().toLowerCase();refresh();}
function followGPS(enabled){follow=enabled;if(enabled)centerGPS();}
function showTraffic(enabled){traffic=enabled;refresh();}
function fitMesh(){
 const positions=[...nodes.getLayers(),...packets.getLayers(),...gpsLayer.getLayers()].filter(x=>x.getLatLng).map(x=>x.getLatLng());
 if(positions.length)map.fitBounds(L.latLngBounds(positions),{padding:[32,34],maxZoom:16});
}
function locateNode(key,radio){pendingNode={key,radio};refresh();}
map.on('click',()=>{activeNode=null;activePacket=null;});
const packets=L.layerGroup().addTo(map);
const gpsLayer=L.layerGroup().addTo(map);
let latestGPS=null;
let centered=false;

function centerGPS(){
 if(latestGPS && Date.now()/1000-latestGPS.timestamp<30){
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
  nodes.clearLayers();
  gpsLayer.clearLayers();

  let usa=0,philly=0;

  for(const p of data.packets){
   if(p.radio==='USA') usa++;
   if(p.radio==='Philly') philly++;

   if(p.radio==='USA' &&
      !document.getElementById('usa').checked) continue;

   if(p.radio==='Philly' &&
      !document.getElementById('philly').checked) continue;

   if(!traffic)continue;
   const color=p.radio==='USA'?'#268cff':'#ff9d32';

   if(!Number.isFinite(p.latitude)||!Number.isFinite(p.longitude))continue;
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
    'GPS accuracy: '+(Number.isFinite(p.accuracy)?p.accuracy.toFixed(1)+' m':'Unavailable'),
    'Path: '+(p.path||'Unavailable')
   ].join('\\n');

   marker.bindPopup(popup);
   marker.on('click',()=>{activeNode=null;activePacket=p.packet_id;});
   if(activePacket===p.packet_id)marker.openPopup();
  }

  function showNetwork(radio){
    return document.getElementById(radio==='USA'?'usa':'philly').checked;
  }
  if(traffic){
    for(const route of data.routes||[]){
      if(!showNetwork(route.radio))continue;
      for(const hops of route.segments){
        const points=hops.map(hop=>L.latLng(hop.latitude,hop.longitude));
        const km=points.slice(1).reduce((sum,point,i)=>sum+points[i].distanceTo(point)/1000,0);
        const line=L.polyline(points,{color:route.radio==='USA'?'#268cff':'#ff9d32',weight:3,opacity:.65}).addTo(packets);
        const description=document.createElement('span');
        description.textContent=route.radio+' · '+hops.map(hop=>hop.hop+'. '+(hop.name||hop.key.slice(0,12))).join(' → ')+' · '+km.toFixed(2)+' km';
        line.bindTooltip(description,{sticky:true});
      }
    }
    for(const fix of data.receptions||[]){
      if(!showNetwork(fix.radio))continue;
      const caption=document.createElement('span');
      caption.textContent=(fix.name||fix.key.slice(0,12))+' · '+fix.radio+' · Last hop · '+new Date(fix.at*1000).toLocaleString();
      L.circleMarker([fix.latitude,fix.longitude],{radius:10,fill:false,color:fix.radio==='USA'?'#268cff':'#ff9d32'})
        .addTo(packets).bindTooltip(caption);
    }
  }

  for(const node of data.nodes||[]){
   if(node.radio==='USA'&&!document.getElementById('usa').checked ||
      node.radio==='Philly'&&!document.getElementById('philly').checked)continue;
   if(!visibleTypes.has(node.type||0))continue;
   if(nodeQuery && !((node.name||'')+' '+node.key).toLowerCase().includes(nodeQuery))continue;
   const ageSeconds=node.last_advert?Math.max(0,Date.now()/1000-node.last_advert):null;
   const recent=ageSeconds!==null&&ageSeconds<900;
   const dot=L.marker([node.latitude,node.longitude],{icon:L.divIcon({className:'mesh-dot',
       html:'<span style="display:block;border-radius:100%;width:12px;height:12px;border:2px solid white;background:'
          +(node.radio==='USA'?'#268cff':'#ff9d32')+';opacity:'+(recent?'1':'0.55')+'"></span>',iconSize:[16,16]})}).addTo(nodes);
   const label=document.createElement('span');label.textContent=node.name||node.key.slice(0,12);
   dot.bindTooltip(label,{direction:'top'});
   const info=document.createElement('div');info.style.whiteSpace='pre-line';
   const fixAge=data.gps?Date.now()/1000-data.gps.timestamp:null;
   const distance=fixAge!==null&&fixAge>=0&&fixAge<30?
     (L.latLng(data.gps.latitude,data.gps.longitude).distanceTo(dot.getLatLng())/1000).toFixed(2)+' km from phone':
     'Distance unavailable without a recent phone fix';
   info.textContent=[label.textContent,node.radio,['Mesh node','Companion','Repeater','Room server','Sensor'][node.type]||'Mesh node',
     distance,'Advertised location',node.last_advert?new Date(node.last_advert*1000).toLocaleString():'Advert time unavailable'].join('\\n');
   if(node.type===2){
     const link=document.createElement('a');
     link.textContent='Repeater administration';
     link.href='dualmesh://repeater?radio='+encodeURIComponent(node.radio)+'&key='+encodeURIComponent(node.key);
     info.appendChild(document.createElement('br'));info.appendChild(link);
   }
   dot.bindPopup(info);
   const id=node.radio+':'+node.key;
   dot.on('click',()=>{activeNode=id;activePacket=null;});
   if(pendingNode?.key===node.key && pendingNode.radio===node.radio){map.setView(dot.getLatLng(),16);activeNode=id;activePacket=null;pendingNode=null;}
   if(activeNode===id){
     if(nodes.zoomToShowLayer&&pendingNode)nodes.zoomToShowLayer(dot,()=>dot.openPopup());
     else dot.openPopup();
   }
  }

  if(data.gps){
   latestGPS=data.gps;
   const gpsFresh=Date.now()/1000-latestGPS.timestamp<30;
   const gpsColor=gpsFresh?'#39dc91':'#ff9d32';

   L.circle(
    [latestGPS.latitude,latestGPS.longitude],
    {radius:latestGPS.accuracy,color:gpsColor}
   ).addTo(gpsLayer);

   L.circleMarker(
    [latestGPS.latitude,latestGPS.longitude],
    {radius:8,color:gpsColor,fillOpacity:1}
   ).addTo(gpsLayer).bindPopup(gpsFresh?'Phone GPS position':'Stale phone GPS position');

   if((!centered || follow) && !pendingNode && Date.now()/1000-latestGPS.timestamp<30){
    centerGPS();
    centered=true;
   }
  }

  document.getElementById('status').textContent=
   (baseStatus?baseStatus+' | ':'')+'USA: '+usa+' | Philly: '+philly+
   ' | Last GPS: '+(latestGPS?
   new Date(latestGPS.timestamp*1000).toLocaleTimeString()+(Date.now()/1000-latestGPS.timestamp>=30?' · Stale':''):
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
