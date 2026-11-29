#!/usr/bin/env python3
"""Stage, validate and explicitly apply an official DualMesh Pi release."""
import argparse
import hashlib
import io
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import tarfile
import tempfile
import urllib.parse
import urllib.request

REPO="BlackRabbitMesh/DualMesh-Android"
API="https://api.github.com/repos/"+REPO
TAG=re.compile(r"dualmesh-hub-build-[1-9][0-9]{0,5}\Z")
PACKAGE="dualmesh-pi-update.tar.gz"
ALLOWED={"collector.py","messaging.py","pairing.py","monitoring.py","traffic.py","presets.py","radio-presets.json",
         "repeater.py","bot_library.py","release_update.py","dashboard.py","messages.html","live_map.py",
         "requirements.txt","update.py","DEPLOY.md","leaflet.js","leaflet.css","LEAFLET-LICENSE"}
REQUIRED={"collector.py","messaging.py","dashboard.py","live_map.py","update.py","requirements.txt"}
MAX_DOWNLOAD=16*1024*1024


class TrustedRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self,request,fp,code,msg,headers,newurl):
        parsed=urllib.parse.urlsplit(newurl)
        if parsed.scheme!="https" or parsed.hostname not in (
                "api.github.com","github.com","release-assets.githubusercontent.com","objects.githubusercontent.com"):
            raise ValueError("Untrusted release redirect")
        return super().redirect_request(request,fp,code,msg,headers,newurl)


def fetch(url,limit):
    request=urllib.request.Request(url,headers={"User-Agent":"DualMesh-HUB release updater"})
    with urllib.request.build_opener(TrustedRedirect()).open(request,timeout=15) as response:
        data=response.read(limit+1)
    if len(data)>limit:
        raise ValueError("Release file exceeds the download limit")
    return data


def resolve_release(tag=None):
    if tag is not None and not TAG.fullmatch(tag):
        raise ValueError("Invalid official release tag")
    if tag is None:
        rows=json.loads(fetch(API+"/releases?per_page=30",2*1024*1024))
        rows=[row for row in rows if not row.get("draft") and TAG.fullmatch(row.get("tag_name",""))]
        if not rows:
            raise ValueError("No official DualMesh builds found")
        return max(rows,key=lambda row:int(row["tag_name"].rsplit("-",1)[1]))
    row=json.loads(fetch(API+"/releases/tags/"+tag,2*1024*1024))
    if row.get("draft") or row.get("tag_name")!=tag:
        raise ValueError("Unpublished or unexpected release")
    return row


def checked_tar(payload, manifest):
    checks=re.findall(r"(?m)^([a-fA-F0-9]{64}) [ *]"+re.escape(PACKAGE)+r"\r?$",manifest)
    if len(checks)!=1 or hashlib.sha256(payload).hexdigest()!=checks[0].lower():
        raise ValueError("Pi package checksum mismatch")


def unpack(payload,destination):
    files={}
    total=0
    with tarfile.open(fileobj=io.BytesIO(payload),mode="r:gz") as archive:
        for entry in archive:
            if not entry.isfile() or entry.name not in ALLOWED or entry.name in files:
                raise ValueError("Unexpected archive entry: "+entry.name)
            total+=entry.size
            if total>32*1024*1024:
                raise ValueError("Extracted package exceeds size limit")
            stream=archive.extractfile(entry)
            if stream is None:
                raise ValueError("Missing archive data")
            files[entry.name]=stream.read()
    if not REQUIRED.issubset(files):
        raise ValueError("Incomplete Pi package")
    for name,content in files.items():
        with (destination/name).open("xb") as output:
            output.write(content)


def stage(release,destination):
    tag=release["tag_name"]
    if not TAG.fullmatch(tag):
        raise ValueError("Invalid release tag")
    assets={asset["name"]:asset for asset in release["assets"]}
    for name in (PACKAGE,"SHA256SUMS"):
        if name not in assets or assets[name]["browser_download_url"]!=f"https://github.com/{REPO}/releases/download/{tag}/{name}":
            raise ValueError("Unexpected asset origin")
    payload=fetch(assets[PACKAGE]["browser_download_url"],MAX_DOWNLOAD)
    manifest=fetch(assets["SHA256SUMS"]["browser_download_url"],4096).decode("ascii")
    checked_tar(payload,manifest)
    unpack(payload,destination)


def main():
    args=argparse.ArgumentParser(description=__doc__)
    args.add_argument("--tag")
    args.add_argument("--root",default="/home/pi/dualmesh")
    modes=args.add_mutually_exclusive_group(required=True)
    modes.add_argument("--check",action="store_true")
    modes.add_argument("--apply",action="store_true")
    modes.add_argument("--rollback",type=Path)
    options=args.parse_args()
    if options.rollback:
        subprocess.run([sys.executable,str(Path(__file__).with_name("update.py")),"--root",options.root,
                       "--rollback",str(options.rollback)],check=True)
        return
    release=resolve_release(options.tag)
    print("Official release:",release["tag_name"],flush=True)
    with tempfile.TemporaryDirectory(prefix="dualmesh-update-") as staging:
        destination=Path(staging)
        stage(release,destination)
        updater=[sys.executable,str(destination/"update.py"),"--root",options.root]
        subprocess.run([*updater,"--check"],check=True)
        if options.apply:
            if os.geteuid()!=0:
                raise PermissionError("Run with sudo after explicit approval")
            if input("Type INSTALL to confirm the verified Pi update: ")!="INSTALL":
                print("Installation cancelled.")
                return
            subprocess.run([*updater,"--apply"],check=True)


if __name__=="__main__":
    main()
