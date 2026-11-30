import asyncio
import tempfile
import unittest
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import AsyncMock, patch

from meshcore.events import Event, EventType

import collector
import messaging
import monitoring
import traffic


class Build6(unittest.TestCase):
    def test_channel_readback_reuse_and_queued_message_isolation(self):
        with tempfile.TemporaryDirectory() as folder, patch.object(messaging,"DB",Path(folder)/"dualmesh.db"):
            messaging.initialize()
            original=Event(EventType.CHANNEL_INFO,dict(channel_idx=1,channel_name="#test",channel_secret=b"a"*16))
            changed=Event(EventType.CHANNEL_INFO,dict(channel_idx=1,channel_name="#weather",channel_secret=b"b"*16))
            radio=SimpleNamespace(commands=SimpleNamespace(get_channel=AsyncMock(side_effect=[original,changed,changed])))
            asyncio.run(collector.read_channel(radio,"USA",1))
            with messaging.connect() as db:
                self.assertEqual(monitoring.channel_snapshot(db,"USA",1),("#test",0))
                original_id=messaging.enqueue(db,"USA","channel","1","old")
            asyncio.run(collector.read_channel(radio,"USA",1))
            asyncio.run(collector.read_channel(radio,"USA",1))
            with messaging.connect() as db:
                self.assertEqual(monitoring.channel_snapshot(db,"USA",1),("#weather",1))
                self.assertEqual(monitoring.channel_snapshot(db,"Philly",1),(None,0))
            self.assertIsNone(collector.claim("USA"))
            with messaging.connect() as db:
                row=db.execute("SELECT status,channel_name FROM outbox WHERE id=?",(original_id,)).fetchone()
                self.assertEqual(tuple(row),("failed","#test"))

    def test_unconfirmed_channel_job_fails_before_claim(self):
        with tempfile.TemporaryDirectory() as folder, patch.object(messaging,"DB",Path(folder)/"dualmesh.db"):
            messaging.initialize()
            with messaging.connect() as db:
                ident=messaging.enqueue(db,"USA","channel","1","old")
            self.assertIsNone(collector.claim("USA"))
            with messaging.connect() as db:
                row=db.execute("SELECT status,detail,channel_name FROM outbox WHERE id=?",(ident,)).fetchone()
                self.assertEqual(tuple(row),("failed","Channel slot changed",None))

    def test_last_hop_uses_only_ordered_flood_path(self):
        known={"ab11":"Original","ff11":"Relay A","ff22":"Relay B"}
        flood=dict(raw="1502abff",route="FLOOD",path="abff",hops=2,decoded="Someone: Hi")
        packet=traffic.enrich(flood,known)
        self.assertEqual(packet["sender"],"Someone")
        self.assertEqual(packet["transmitter"],dict(identifier="ff",state="ambiguous",name=None))
        self.assertIsNone(traffic.enrich(dict(flood,route="DIRECT"),known)["transmitter"])
        self.assertIsNone(traffic.enrich(dict(flood,path="ab"),known)["transmitter"])

    def test_zero_hop_advert_requires_valid_signature(self):
        from Crypto.PublicKey import ECC
        from Crypto.Signature import eddsa
        key=ECC.generate(curve="Ed25519")
        public=key.public_key().export_key(format="raw")
        tag=public+(1).to_bytes(4,"little")
        data=b"\x82Fixture"
        signature=eddsa.new(key,"rfc8032").sign(tag+data)
        packet=dict(raw=(b"\x11\x00"+tag+signature+data).hex(),kind="ADVERT",route="FLOOD",hops=0,path="")
        self.assertEqual(traffic.enrich(packet,{public.hex():"Known repeater"})["transmitter"]["name"],"Known repeater")
        self.assertEqual(traffic.enrich(packet,{})["transmitter"]["name"],"Fixture")
        relayed=dict(packet,hops=1,path="ab",raw=(b"\x11\x01\xab"+tag+signature+data).hex())
        enriched=traffic.enrich(relayed,{"ab"+"11"*31:"Relay"})
        self.assertEqual(enriched["sender"],"Fixture")
        self.assertEqual(enriched["transmitter"]["name"],"Relay")
        tampered=dict(packet,raw=packet["raw"][:-2]+"00")
        self.assertIsNone(traffic.enrich(tampered,{})["transmitter"])

    def test_public_slot_and_unsupported_commands(self):
        with self.assertRaises(ValueError):
            monitoring.parse_command(dict(action="remove_channel",slot=0,confirm=True))
        self.assertEqual(monitoring.parse_command(dict(action="remove_channel",slot=2,confirm=True)),
                         ("remove_channel",dict(slot=2)))
        with self.assertRaises(ValueError):
            monitoring.parse_command(dict(action="local_power",value=100,confirm=True))
