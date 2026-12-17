#!/usr/bin/env python3
"""Build a versioned offline FTS4 index from the already mirrored official PDFs."""
import gzip
import hashlib
import json
import os
import re
import shutil
import sqlite3
import subprocess
import tempfile
from pathlib import Path
from urllib.parse import urlsplit
import requests

WORD = re.compile(r"[a-zа-я0-9]+")
VOWEL = re.compile(r"[аеиоуыэюя]")

def stem(word):
    word = word.lower().replace("ё", "е")
    m = VOWEL.search(word)
    if len(word) < 4 or not m:
        return word
    pre, rv = word[:m.end()], word[m.end():]
    old = rv
    rv = re.sub(r"(ив|ивши|ившись|ыв|ывши|ывшись|(?<=[ая])(в|вши|вшись))$", "", rv)
    if rv == old:
        rv = re.sub(r"(ся|сь)$", "", rv)
        old = rv
        rv = re.sub(r"(ее|ие|ые|ое|ими|ыми|ей|ий|ый|ой|ем|им|ым|ом|его|ого|ему|ому|их|ых|ую|юю|ая|яя|ою|ею)$", "", rv)
        if rv != old:
            rv = re.sub(r"(ивш|ывш|ующ|(?<=[ая])(ем|нн|вш|ющ|щ))$", "", rv)
        else:
            old = rv
            rv = re.sub(r"(ила|ыла|ена|ейте|уйте|ите|или|ыли|ей|уй|ил|ыл|им|ым|ен|ило|ыло|ено|ят|ует|уют|ит|ыт|ены|ить|ыть|ишь|ую|ю|(?<=[ая])(ла|на|ете|йте|ли|й|л|ем|н|ло|но|ет|ны|ть|ешь|нно))$", "", rv)
            if rv == old:
                rv = re.sub(r"(а|ев|ов|ие|ье|е|иями|ями|ами|еи|ии|и|ией|ей|ой|ий|й|иям|ям|ием|ем|ам|ом|о|у|ах|иях|ях|ы|ь|ию|ью|ю|ия|ья|я)$", "", rv)
    rv = re.sub(r"и$", "", rv)
    joined = pre + rv
    regions = re.search(r"[аеиоуыэюя][^аеиоуыэюя]+[аеиоуыэюя][^аеиоуыэюя]", joined)
    if regions and re.fullmatch(r".*ость?$|.*ост$", joined[regions.end():]):
        rv = re.sub(r"ость?$|ост$", "", rv)
    if rv.endswith("ь"):
        rv = rv[:-1]
    else:
        rv = re.sub(r"(ейше|ейш)$", "", rv)
        rv = re.sub(r"нн$", "н", rv)
    return pre + rv

def terms(text):
    return " ".join(stem(w) for w in WORD.findall(text.lower().replace("ё", "е")))

def clean(text):
    text = re.sub(r"(?<=[а-яА-Я])[-‐]\s*\n\s*(?=[а-яА-Я])", "", text)
    return re.sub(r"\s+", " ", text).strip()

def init(db):
    db.executescript("""
    PRAGMA user_version=1;
    CREATE TABLE documents(id TEXT PRIMARY KEY, hash TEXT NOT NULL, page_count INTEGER, text_pages INTEGER);
    CREATE VIRTUAL TABLE pages USING fts4(doc_id, page, body, terms, notindexed=doc_id, notindexed=page, notindexed=body, tokenize=unicode61);
    """)

def extract(pdf):
    import pypdfium2 as pdfium
    with pdfium.PdfDocument(pdf,password="") as doc:
        for i in range(len(doc)):
            page=doc[i]
            try:
                tp=page.get_textpage()
                try: original=tp.get_text_range()
                finally: tp.close()
                if len(WORD.findall(original.lower())) < 12:
                    try:
                        with tempfile.TemporaryDirectory() as tmp:
                            png=Path(tmp)/"page.png"
                            bitmap=page.render(scale=2.3)
                            try: bitmap.to_pil().save(png)
                            finally: bitmap.close()
                            result=subprocess.run(["tesseract",str(png),"stdout","-l","rus+eng","--psm","3"],capture_output=True,timeout=60,check=True)
                            candidate=result.stdout.decode("utf-8",errors="replace")
                            if len(candidate)>len(original):original=candidate
                    except (OSError,subprocess.SubprocessError): pass
                yield i,clean(original)
            finally:page.close()

BASE="https://cloud-api.yandex.net/v1/disk"
PATH="app:/search-v1/index.sqlite.gz"
MAX_PDF=100*1024*1024
MAX_COMP=600*1024*1024
MAX_DB=1500*1024*1024

def api(method, endpoint, params, allowed=(200,)):
    auth={"Authorization":"OAuth "+os.environ["YANDEX_DISK_TOKEN"]}
    with requests.request(method,BASE+endpoint,params=params,headers=auth,timeout=(15,60),allow_redirects=False) as r:
        if r.status_code not in allowed: raise RuntimeError(f"Disk {endpoint}: HTTP {r.status_code}")
        return r.status_code,r.json() if r.content else {}

def fetch(path, target, limit):
    _,link=api("GET","/resources/download",{"path":path})
    href=link["href"]
    if urlsplit(href).scheme!="https":raise RuntimeError("Invalid download URL")
    sha=hashlib.sha256();count=0
    with requests.get(href,stream=True,timeout=(15,90)) as r:
        r.raise_for_status()
        with open(target,"wb") as out:
            for block in r.iter_content(65536):
                count+=len(block)
                if count>limit:raise RuntimeError("File too large")
                sha.update(block);out.write(block)
    return sha.hexdigest()

def inventory():
    out={}; offset=0
    while True:
        _,d=api("GET","/resources",{"path":"app:/pdf","limit":100,"offset":offset})
        entries=d["_embedded"]["items"]
        out.update((x["name"],x) for x in entries if x["type"]=="file")
        offset+=len(entries)
        if not entries or offset>=d["_embedded"]["total"]: return out

def publish(file):
    api("PUT","/resources",{"path":"app:/search-v1"},(201,409))
    _,link=api("GET","/resources/upload",{"path":PATH,"overwrite":"true"})
    href=link["href"]
    if urlsplit(href).scheme!="https":raise RuntimeError("Invalid upload URL")
    with open(file,"rb") as f, requests.put(href,data=f,timeout=(15,300),allow_redirects=False) as r:
        if r.status_code not in (200,201,202,204):raise RuntimeError(f"Upload: HTTP {r.status_code}")
    _,meta=api("GET","/resources",{"path":PATH})
    with open(file,"rb") as f: hash=hashlib.file_digest(f,"sha256").hexdigest()
    if meta.get("sha256")!=hash or meta.get("size")!=file.stat().st_size:raise RuntimeError("Uploaded index verification failed")

def build():
    ids=[str(r["id"]) for r in json.loads(Path("data/catalog.json").read_text())]
    assert len(ids)>=500 and len(set(ids))==len(ids) and all(re.fullmatch(r"\d+_\d+",i) for i in ids)
    files=inventory()
    with tempfile.TemporaryDirectory() as temp:
        t=Path(temp); old=t/"old.sqlite"; previous=None
        code,meta=api("GET","/resources",{"path":PATH},(200,404))
        if code==200:
            previous_gz=t/"old.gz"
            if fetch(PATH,previous_gz,MAX_COMP)!=meta.get("sha256"):raise RuntimeError("Previous checksum mismatch")
            with gzip.open(previous_gz,"rb") as src,open(old,"wb") as dst:
                count=0
                while chunk:=src.read(65536):
                    count+=len(chunk)
                    if count>MAX_DB:raise RuntimeError("Previous index too large")
                    dst.write(chunk)
            previous=sqlite3.connect(old)
            if previous.execute("PRAGMA user_version").fetchone()[0]!=1:raise RuntimeError("Wrong previous index version")
        new=t/"index.sqlite"; db=sqlite3.connect(new);init(db)
        errors=[]; total_text=0
        for cid in ids:
            meta=files.get(cid+".pdf",{})
            hash=meta.get("sha256","")
            if not re.fullmatch(r"[a-fA-F0-9]{64}",hash):errors.append(cid);continue
            try:
                with db:
                    old_doc=previous.execute("SELECT id,hash,page_count,text_pages FROM documents WHERE id=? AND hash=?",(cid,hash)).fetchone() if previous else None
                    if old_doc and old_doc[2]==old_doc[3]:
                        db.execute("INSERT INTO documents VALUES(?,?,?,?)",old_doc)
                        db.executemany("INSERT INTO pages VALUES(?,?,?,?)",previous.execute("SELECT doc_id,page,body,terms FROM pages WHERE doc_id=?",(cid,)))
                        total_text+=int(old_doc[3]>0);continue
                    pdf=t/"source.pdf"
                    if fetch("app:/pdf/"+cid+".pdf",pdf,MAX_PDF)!=hash:raise RuntimeError("PDF hash mismatch")
                    n=0;text_pages=0
                    for i,body in extract(pdf):
                        n+=1
                        if not body:continue
                        text_pages+=1
                        db.execute("INSERT INTO pages VALUES(?,?,?,?)",(cid,i,body,terms(body)))
                    if n==0:raise RuntimeError("Empty PDF")
                    db.execute("INSERT INTO documents VALUES(?,?,?,?)",(cid,hash,n,text_pages))
                    total_text+=int(text_pages>0)
                print(f"{cid}: indexed",flush=True)
            except Exception as exc:
                errors.append(cid)
                print(f"{cid}: {type(exc).__name__}",flush=True)
        if previous:previous.close()
        if total_text<len(ids)*0.9:raise RuntimeError(f"Coverage too low: {total_text}/{len(ids)}. Kept previous index.")
        db.execute("INSERT INTO pages(pages) VALUES('optimize')"); db.commit()
        assert db.execute("PRAGMA quick_check").fetchone()[0]=="ok"
        print(f"Coverage: {total_text}/{len(ids)}; failures: {errors}",flush=True)
        db.close()
        if new.stat().st_size>MAX_DB:raise RuntimeError("DB exceeds client limit")
        packed=t/"index.sqlite.gz"
        with open(new,"rb") as src,gzip.open(packed,"wb",compresslevel=5) as dst:shutil.copyfileobj(src,dst)
        if packed.stat().st_size>MAX_COMP:raise RuntimeError("Index exceeds client limit")
        publish(packed)

def test():
    assert stem("тромбозом")==stem("тромбоза")==stem("тромбоз")
    assert stem("пневмония")==stem("пневмонии")
    db=sqlite3.connect(":memory:");init(db)
    text="Профилактика тромбозов и пневмонии"
    db.execute("INSERT INTO documents VALUES('123_1','hash',5,1)")
    db.execute("INSERT INTO pages VALUES(?,?,?,?)",("123_1",4,text,terms(text)))
    assert db.execute("SELECT doc_id,page FROM pages WHERE pages MATCH ?",(f'"{stem("тромбоз")}" AND "{stem("пневмония")}"',)).fetchone()==("123_1",4)
    print("Index tests passed")

if __name__=="__main__":
    import sys
    if "--test" in sys.argv:test()
    else:build()
