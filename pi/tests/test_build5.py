import asyncio
import hashlib
import hmac
import io
import json
from pathlib import Path
import tarfile
import tempfile
import time
import unittest
from types import SimpleNamespace
from unittest.mock import AsyncMock, patch

from Crypto.Cipher import AES
from flask import Flask

import bot_library
import messaging
import monitoring
import release_update
import repeater
import traffic


def group_packet(name, body, path=b""):
    key=traffic.public_key(name)
    plain=int(time.time()).to_bytes(4,"little")+b"\0"+body.encode()
    plain=plain.ljust((len(plain)+15)//16*16,b"\0")
    encrypted=AES.new(key,AES.MODE_ECB).encrypt(plain)
    return (bytes([(5<<2)|1,len(path)])+path+hashlib.sha256(key).digest()[:1]+
            hmac.new(key,encrypted,hashlib.sha256).digest()[:2]+encrypted).hex()


class Build5(unittest.TestCase):
    def setUp(self):
        temp=tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        folder=Path(temp.name)
        self.token="test-token-"+"x"*40
        token=folder/"radio-admin.token"
        token.write_text(self.token)
        for module,attribute,value in [(messaging,"DB",folder/"dualmesh.db"),(monitoring,"TOKEN_FILE",token)]:
            patcher=patch.object(module,attribute,value)
            patcher.start();self.addCleanup(patcher.stop)
        app=Flask(__name__)
        messaging.install(app)
        self.client=app.test_client()
        self.headers={"Authorization":"Bearer "+self.token}

    def record(self,radio,raw):
        async def decode():
            with messaging.connect() as db:
                decoder=await traffic.parser(traffic.candidates(db))
            return await traffic.decode(raw,decoder)
        values=asyncio.run(decode())
        with messaging.connect() as db:
            traffic.record(db,radio,dict(payload=raw,rssi=-70,snr=2.5,recv_time=int(time.time())),values)
        return values

    def test_packet_decode_duplicate_and_network_isolation(self):
        packet=group_packet("#testing","Unit: testing on air")
        self.assertEqual(self.record("USA",packet)["message"],"Unit: testing on air")
        self.record("USA","1501aa"+packet[4:])
        self.record("Philly",packet)
        response=self.client.get("/api/traffic?radio=USA&unique=1").json
        self.assertEqual(len(response["packets"]),1)
        self.assertEqual(response["packets"][0]["raw"],packet)
        with self.subTest("discovery history and default mute"):
            for radio in ("USA","Philly"):
                channel=self.client.get("/api/discovery/"+radio).json["channels"][0]
                self.assertEqual((channel["name"],channel["muted"],channel["messages"]),("#testing",1,1))
        self.assertEqual(self.client.post("/api/traffic/retention",json={"limit":100}).status_code,403)
        self.assertEqual(self.client.post("/api/traffic/retention",json={"limit":100},headers=self.headers).json["retention"],100)

    def test_reprocess_unknown_and_reject_tampering(self):
        packet=group_packet("#fixture","A: hello")
        self.assertNotIn("message", self.record("USA",packet))
        bad=packet[:-2]+("ff" if packet[-2:]!="ff" else "ee")
        self.assertNotIn("message",self.record("USA",bad))
        self.assertEqual(self.client.post("/api/discovery/USA",json={"name":"#fixture"},headers=self.headers).json["observations"],1)
        history=self.client.get("/api/discovery/USA/messages?channel=%23fixture").json
        self.assertEqual([row["body"] for row in history["messages"]],["A: hello"])

    def test_presets_import_edit_and_source_values(self):
        values=self.client.get("/api/presets").json["presets"]
        self.assertTrue(any(item["name"]=="PhillyMesh" and [item[k] for k in ("freq","bw","sf","cr")]==[919.5,500,10,5] for item in values))
        self.assertTrue(any(item["name"]=="EU 433MHz (Narrow)" and not item["applicable"] for item in values))
        created=self.client.post("/api/presets",headers=self.headers,json={"action":"save","preset":{
            "name":"Home","freq":910.525,"bw":62.5,"sf":7,"cr":5}})
        key=created.json["id"]
        result=self.client.post("/api/presets",headers=self.headers,json={"action":"favorite","id":key,"enabled":True})
        self.assertEqual(result.status_code,200)
        self.assertTrue(any(preset["id"]==key and preset["favorite"] for preset in self.client.get("/api/presets").json["presets"]))
        exported=self.client.get("/api/presets").json["presets"]
        before=[item["id"] for item in exported if item.get("custom")]
        self.assertEqual(200,self.client.post("/api/presets",headers=self.headers,
                                              json={"action":"import","presets":exported}).status_code)
        after=self.client.get("/api/presets").json["presets"]
        self.assertEqual(before,[item["id"] for item in after if item.get("custom")])
        added=self.client.post("/api/presets",headers=self.headers,json={"action":"import","presets":[{
            "name":"Imported field preset","freq":910.525,"bw":62.5,"sf":7,"cr":5}]})
        self.assertEqual(200,added.status_code)
        self.assertEqual(len(before)+1,len([item for item in self.client.get("/api/presets").json["presets"]
                                            if item.get("custom")]))

    def test_repeater_guest_readback_and_no_unauthenticated_changes(self):
        key="ab"*32
        with messaging.connect() as db:
            monitoring.save_node(db,"USA",key,{"type":2})
        request={"key":key,"password":"fixture-only","command":"set radio 910.525,62.5,7,5"}
        self.assertEqual(self.client.post("/api/repeater/USA",json=request).status_code,403)
        self.assertEqual(self.client.post("/api/repeater/USA",json=request,headers=self.headers).status_code,400)
        body=self.client.post("/api/repeater/USA",json=dict(request,confirm=True),headers=self.headers).json
        with messaging.connect() as db:
            self.assertNotIn("fixture-only",db.execute("SELECT sealed_secret FROM repeater_jobs").fetchone()[0])
        radio=SimpleNamespace(contacts={key:{"public_key":key}})
        with patch.object(repeater,"login",AsyncMock(return_value={"is_admin":True})),                  patch.object(repeater,"cli",AsyncMock(side_effect=[("response","OK"),("response","910.525,62.5,7,5")])) as cli:
            asyncio.run(repeater.run(radio,"Philly",messaging.connect))
            cli.assert_not_awaited()
            asyncio.run(repeater.run(radio,"USA",messaging.connect))
            self.assertEqual([item.args[2] for item in cli.await_args_list],[request["command"],"get radio"])
        readback=self.client.get("/api/repeater/USA/"+str(body["id"]),headers=self.headers).json
        self.assertEqual(readback["result"]["readback"],"910.525,62.5,7,5")
        with messaging.connect() as db:
            self.assertIsNone(db.execute("SELECT sealed_secret FROM repeater_jobs").fetchone()[0])

    def test_repeater_login_reports_guest_without_sending_cli(self):
        key="ab"*32
        with messaging.connect() as db:
            monitoring.save_node(db,"USA",key,{"type":2})
        result=self.client.post("/api/repeater/USA",headers=self.headers,
                                json={"key":key,"password":"fixture","command":"login"})
        ident=result.json["id"]
        radio=SimpleNamespace(contacts={key:{}})
        with patch.object(repeater,"login",AsyncMock(return_value={"is_admin":False})), patch.object(repeater,"cli",AsyncMock()) as cli:
            asyncio.run(repeater.run(radio,"USA",messaging.connect))
            cli.assert_not_awaited()
        reply=self.client.get("/api/repeater/USA/"+str(ident),headers=self.headers).json
        self.assertEqual(reply["state"],"authenticated")
        self.assertEqual(reply["result"],{"access":"guest"})

    def test_repeater_telemetry_preserves_sensor_values_in_retained_history(self):
        key="ab"*32
        with messaging.connect() as db:
            monitoring.save_node(db,"USA",key,{"type":2})
        accepted=self.client.post("/api/repeater/USA",headers=self.headers,
                                json={"key":key,"password":"fixture","command":"telemetry"})
        self.assertEqual(accepted.status_code,202)
        sensors=[{"channel":5,"type":"temperature","value":18.4}]
        commands=SimpleNamespace(req_telemetry_sync=AsyncMock(return_value=sensors))
        radio=SimpleNamespace(contacts={key:{}},commands=commands)
        with patch.object(repeater,"login",AsyncMock(return_value={"is_admin":False})):
            asyncio.run(repeater.run(radio,"USA",messaging.connect))
        response=self.client.get("/api/repeater/USA/history/"+key,headers=self.headers).json
        self.assertEqual(response["samples"][0]["payload"],{"sensors":sensors})
        self.assertEqual(response["samples"][0]["kind"],"telemetry")

    def test_disabled_bot_templates_preserve_existing_rules(self):
        with messaging.connect() as db:
            db.execute("INSERT INTO bot_rules VALUES('USA','!existing','Existing reply',1)")
        result=self.client.post("/api/bot-library/USA",headers=self.headers,json={"id":"nodes","trigger":"!nodes"})
        self.assertEqual(result.json,{"ok":True,"enabled":False})
        with messaging.connect() as db:
            self.assertEqual(bot_library.render(db,"USA","!existing","Existing reply",time.time()),"Existing reply")
            self.assertEqual(bot_library.render(db,"USA","!nodes","none",time.time()),"USA: 0 known nodes")
            self.assertEqual(db.execute("SELECT enabled FROM bot_rules WHERE trigger='!nodes'").fetchone()[0],0)

    def test_update_rejects_traversal_links_untrusted_manifest_and_duplicate_entries(self):
        def payload(entries):
            buf=io.BytesIO()
            with tarfile.open(fileobj=buf,mode="w:gz") as archive:
                for filename,kind in entries:
                    info=tarfile.TarInfo(filename);info.type=kind
                    if info.isfile():
                        info.size=2;archive.addfile(info,io.BytesIO(b"ok"))
                    else:
                        info.linkname="../escape";archive.addfile(info)
            return buf.getvalue()
        with tempfile.TemporaryDirectory() as root:
            destination=Path(root)
            for entries in [[("../escape",tarfile.REGTYPE)],[("update.py",tarfile.SYMTYPE)],
                            [("update.py",tarfile.REGTYPE),("update.py",tarfile.REGTYPE)]]:
                with self.assertRaises(ValueError):release_update.unpack(payload(entries),destination)
            valid=payload([(name,tarfile.REGTYPE) for name in release_update.REQUIRED])
            manifest=hashlib.sha256(valid).hexdigest()+"  "+release_update.PACKAGE+"\n"
            release_update.checked_tar(valid,manifest)
            with self.assertRaises(ValueError):release_update.checked_tar(valid+b"x",manifest)
            release_update.unpack(valid,destination)
            self.assertEqual({directory.name for directory in destination.iterdir()},release_update.REQUIRED)
