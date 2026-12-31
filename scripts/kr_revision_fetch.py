#!/usr/bin/env python3
"""Read exact archived revision bytes from existing sources, never write to Disk."""
import argparse
import hashlib
import json
from pathlib import Path
import urllib.parse
import urllib.request
from kr_ai_summary import version, MAX_PDF, extract

BACKUP="https://disk.yandex.ru/d/JKY2MNQV9lE33Q"
API="https://cloud-api.yandex.net/v1/disk/public/resources"
OFFICIAL="https://apicr.minzdrav.gov.ru/API.ashx"
def get(url,limit):
    if urllib.parse.urlsplit(url).scheme!="https":
        raise ValueError("HTTPS required")
    req=urllib.request.Request(url,headers={"User-Agent":"KR-Navigator-AI-Lab/1.0"})
    with urllib.request.urlopen(req,timeout=60) as response:
        if urllib.parse.urlsplit(response.geturl()).scheme!="https":
            raise ValueError("Insecure final URL")
        body=response.read(limit+1)
        if len(body)>limit:
            raise ValueError("Download exceeds limit")
        return body

def disk(cid):
    query=urllib.parse.urlencode({"public_key":BACKUP,"path":"/pdf/"+cid+".pdf"})
    meta=json.loads(get(API+"?"+query,1024*1024))
    if meta.get("name")!=cid+".pdf" or meta.get("type")!="file" or not 1024<=meta.get("size",0)<=MAX_PDF:
        raise ValueError("Archive metadata does not identify exact PDF")
    link=json.loads(get(API+"/download?"+query,1024*1024))["href"]
    body=get(link,MAX_PDF)
    if len(body)!=meta["size"] or not meta.get("sha256") or hashlib.sha256(body).hexdigest()!=meta["sha256"].lower():
        raise ValueError("Archive checksum mismatch or unavailable")
    return body

def official(cid):
    return get(OFFICIAL+"?"+urllib.parse.urlencode({"op":"GetClinrecPdf","id":cid}),MAX_PDF)

def fetch(cid,destination,archive_only=False):
    version(cid)
    target=Path(destination)
    if target.exists():
        raise ValueError("Refuse to replace an existing PDF")
    providers=[("yandex_archive",disk)] if archive_only else [("official",official),("yandex_archive",disk)]
    for name,provider in providers:
        try:
            body=provider(cid)
            with target.open("xb") as file:
                file.write(body)
            extract(target)
            print(f"{cid}: {name}, {len(body)} bytes, SHA256={hashlib.sha256(body).hexdigest()}",flush=True)
            return
        except Exception as exc:
            if target.exists():
                target.unlink()
            print(f"{cid}: {name} failed ({type(exc).__name__})",flush=True)
    raise RuntimeError("No verified PDF for "+cid)

if __name__=="__main__":
    p=argparse.ArgumentParser()
    p.add_argument("id");p.add_argument("output")
    p.add_argument("--archive-only",action="store_true")
    args=p.parse_args()
    fetch(args.id,args.output,args.archive_only)
