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
import time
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
    CREATE TABLE documents(id TEXT PRIMARY KEY, hash TEXT NOT NULL, page_count INTEGER, text_pages INTEGER, blank_pages INTEGER NOT NULL DEFAULT 0, unreadable_pages INTEGER NOT NULL DEFAULT 0);
    CREATE VIRTUAL TABLE pages USING fts4(doc_id, page, body, terms, notindexed=doc_id, notindexed=page, notindexed=body, tokenize=unicode61);
    """)

def is_blank(image):
    return image.convert("L").getextrema()[0] >= 250

def words(value):
    return len(WORD.findall(value.lower().replace("ё","е")))

def extract(pdf):
    import pypdfium2 as pdfium
    with pdfium.PdfDocument(pdf,password="") as doc:
        for i in range(len(doc)):
            page=doc[i]
            try:
                tp=page.get_textpage()
                try: original=tp.get_text_range()
                finally: tp.close()
                original=clean(original)
                blank=False
                if words(original)<12:
                    try:
                        with tempfile.TemporaryDirectory() as tmp:
                            png=Path(tmp)/"page.png"
                            bitmap=page.render(scale=2.3)
                            try:
                                image=bitmap.to_pil()
                                blank=not original and is_blank(image)
                                if not blank:image.save(png)
                            finally: bitmap.close()
                            if not blank:
                                for mode in ("3","11","6"):
                                    try:
                                        result=subprocess.run(["tesseract",str(png),"stdout","-l","rus+eng","--psm",mode],capture_output=True,timeout=60,check=True)
                                        candidate=clean(result.stdout.decode("utf-8",errors="replace"))
                                        if words(candidate)>words(original):original=candidate
                                        if words(original)>=12:break
                                    except (OSError,subprocess.SubprocessError):pass
                    except Exception: pass
                yield i,original,blank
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

def fetch_once(path, target, limit):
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

def fetch(path, target, limit, expected=None):
    for attempt in range(1,5):
        try:
            actual=fetch_once(path,target,limit)
            if expected and actual!=expected:
                raise RuntimeError("Download checksum mismatch")
            return actual
        except (requests.RequestException,RuntimeError) as exc:
            if attempt==4:raise
            print(f"Download retry {attempt}/4: {Path(path).name} ({type(exc).__name__})",flush=True)
            time.sleep(5*attempt)
    raise RuntimeError("Download exhausted")

def inventory():
    out={}; offset=0
    while True:
        _,d=api("GET","/resources",{"path":"app:/pdf","limit":100,"offset":offset})
        entries=d["_embedded"]["items"]
        out.update((x["name"],x) for x in entries if x["type"]=="file")
        offset+=len(entries)
        if not entries or offset>=d["_embedded"]["total"]: return out

def sha256(file):
    with open(file,"rb") as f:return hashlib.file_digest(f,"sha256").hexdigest()

def verified(path, hash, size):
    code,meta=api("GET","/resources",{"path":path},(200,404))
    return code==200 and meta.get("sha256")==hash and meta.get("size")==size

def wait_verified(path, hash, size, seconds=90):
    for _ in range(max(1,seconds//5)):
        try:
            if verified(path,hash,size):return True
        except (requests.RequestException,RuntimeError):pass
        time.sleep(5)
    return False

def publish(file):
    file=Path(file)
    if not file.is_file() or file.stat().st_size>MAX_COMP:
        raise RuntimeError("Missing or oversized index")
    size=file.stat().st_size;hash=sha256(file)
    print(f"Publishing verified index: {size:,} bytes, SHA-256 {hash}",flush=True)
    api("PUT","/resources",{"path":"app:/search-v1"},(201,409))
    if wait_verified(PATH,hash,size,5):
        print("Index already published and verified",flush=True);return
    stage=PATH+".uploading"
    for attempt in range(1,5):
        try:
            if not wait_verified(stage,hash,size,5):
                _,link=api("GET","/resources/upload",{"path":stage,"overwrite":"true"})
                href=link["href"]
                if urlsplit(href).scheme!="https":raise RuntimeError("Invalid upload URL")
                print(f"Upload attempt {attempt}/4",flush=True)
                # requests/urllib3 use the connect timeout for socket writes too.
                with open(file,"rb") as f, requests.put(href,data=f,timeout=(180,300),allow_redirects=False) as r:
                    if r.status_code not in (200,201,202,204):raise RuntimeError(f"Upload: HTTP {r.status_code}")
            if not wait_verified(stage,hash,size):raise RuntimeError("Staging checksum/size not confirmed")
            break
        except (requests.RequestException,RuntimeError) as exc:
            print(f"Upload attempt {attempt}/4 failed ({type(exc).__name__})",flush=True)
            if attempt==4:raise RuntimeError("Upload exhausted; recover index from workflow artifact") from None
            time.sleep(15*attempt)
    # Never overwrite the live file until the staged upload is fully verified.
    for attempt in range(1,4):
        try:
            if wait_verified(PATH,hash,size,5):break
            api("POST","/resources/move",{"from":stage,"path":PATH,"overwrite":"true"},(201,202))
            if wait_verified(PATH,hash,size,180):break
        except (requests.RequestException,RuntimeError):
            if wait_verified(PATH,hash,size,30):break
        if attempt==3:raise RuntimeError("Could not verify published index; artifact retained")
        time.sleep(10*attempt)
    if not wait_verified(PATH,hash,size,30):raise RuntimeError("Published index checksum/size not confirmed")
    print("Index published successfully (SHA-256 and size verified)",flush=True)

def build(output):
    ids=[str(r["id"]) for r in json.loads(Path("data/catalog.json").read_text())]
    assert len(ids)>=500 and len(set(ids))==len(ids) and all(re.fullmatch(r"\d+_\d+",i) for i in ids)
    files=inventory()
    current_ids=set(ids)
    # The Android catalog intentionally retains older records. Include backed-up exact versions too.
    ids.extend(sorted(name[:-4] for name in files if re.fullmatch(r'\d+_\d+\.pdf',name) and name[:-4] not in current_ids))
    print(f'Current registry: {len(current_ids)}; additional backed-up versions: {len(ids)-len(current_ids)}',flush=True)
    with tempfile.TemporaryDirectory() as temp:
        t=Path(temp); old=t/"old.sqlite"; previous=None
        code,meta=api("GET","/resources",{"path":PATH},(200,404))
        if code==200:
            previous_gz=t/"old.gz"
            fetch(PATH,previous_gz,MAX_COMP,meta.get("sha256"))
            with gzip.open(previous_gz,"rb") as src,open(old,"wb") as dst:
                count=0
                while chunk:=src.read(65536):
                    count+=len(chunk)
                    if count>MAX_DB:raise RuntimeError("Previous index too large")
                    dst.write(chunk)
            previous=sqlite3.connect(old)
            if previous.execute("PRAGMA user_version").fetchone()[0]!=1:raise RuntimeError("Wrong previous index version")
        enhanced=previous is not None and "blank_pages" in {r[1] for r in previous.execute("PRAGMA table_info(documents)")}
        if enhanced:
            prior={r[0]:r[1] for r in previous.execute("SELECT id,hash FROM documents")}
            if set(prior)==set(ids) and all(prior[cid]==files.get(cid+".pdf",{}).get("sha256") for cid in ids):
                previous.close()
                output=Path(output); output.parent.mkdir(parents=True,exist_ok=True)
                shutil.copyfile(previous_gz,output)
                print("Index unchanged; no OCR or upload required",flush=True)
                return
        new=t/"index.sqlite"; db=sqlite3.connect(new);init(db)
        errors=[]; total_text=0; current_text=0; blank_total=0; unreadable_total=0
        for cid in ids:
            meta=files.get(cid+".pdf",{})
            hash=meta.get("sha256","")
            if not re.fullmatch(r"[a-fA-F0-9]{64}",hash):errors.append(cid);continue
            old_doc=None
            try:
                with db:
                    old_doc=previous.execute("SELECT id,hash,page_count,text_pages FROM documents WHERE id=? AND hash=?",(cid,hash)).fetchone() if previous else None
                    if old_doc and (enhanced or old_doc[2]==old_doc[3]):
                        diagnostics=previous.execute("SELECT blank_pages,unreadable_pages FROM documents WHERE id=?",(cid,)).fetchone() if enhanced else (0,0)
                        db.execute("INSERT INTO documents VALUES(?,?,?,?,?,?)",old_doc+diagnostics)
                        blank_total+=diagnostics[0]; unreadable_total+=diagnostics[1]
                        db.executemany("INSERT INTO pages VALUES(?,?,?,?)",previous.execute("SELECT doc_id,page,body,terms FROM pages WHERE doc_id=?",(cid,)))
                        total_text+=int(old_doc[3]>0);current_text+=int(cid in current_ids and old_doc[3]>0);continue
                    pdf=t/"source.pdf"
                    fetch("app:/pdf/"+cid+".pdf",pdf,MAX_PDF,hash)
                    n=0;text_pages=0;blank_pages=0;unreadable_pages=0
                    for i,body,blank in extract(pdf):
                        n+=1
                        if not body:
                            if blank:blank_pages+=1
                            else:unreadable_pages+=1
                            continue
                        text_pages+=1
                        db.execute("INSERT INTO pages VALUES(?,?,?,?)",(cid,i,body,terms(body)))
                    if n==0:raise RuntimeError("Empty PDF")
                    if old_doc and text_pages<old_doc[3]:raise RuntimeError("OCR would reduce searchable coverage")
                    db.execute("INSERT INTO documents VALUES(?,?,?,?,?,?)",(cid,hash,n,text_pages,blank_pages,unreadable_pages))
                    total_text+=int(text_pages>0);current_text+=int(cid in current_ids and text_pages>0)
                    blank_total+=blank_pages;unreadable_total+=unreadable_pages
                print(f"{cid}: indexed",flush=True)
            except Exception as exc:
                errors.append(cid)
                print(f"{cid}: {type(exc).__name__}",flush=True)
                # Retain exact-version text if reprocessing fails.
                if old_doc:
                    with db:
                        diagnostics=(0,old_doc[2]-old_doc[3])
                        db.execute("INSERT INTO documents VALUES(?,?,?,?,?,?)",old_doc+diagnostics)
                        db.executemany("INSERT INTO pages VALUES(?,?,?,?)",previous.execute("SELECT doc_id,page,body,terms FROM pages WHERE doc_id=?",(cid,)))
                    total_text+=int(old_doc[3]>0);current_text+=int(cid in current_ids and old_doc[3]>0)
                    unreadable_total+=diagnostics[1]
        if previous:previous.close()
        if current_text<len(current_ids)*0.9:raise RuntimeError(f"Coverage too low: {current_text}/{len(current_ids)}. Kept previous index.")
        db.execute("INSERT INTO pages(pages) VALUES('optimize')"); db.commit()
        assert db.execute("PRAGMA quick_check").fetchone()[0]=="ok"
        print(f"Coverage: {current_text}/{len(current_ids)} current; {total_text}/{len(ids)} including retained versions; blank pages: {blank_total}; unrecognized pages: {unreadable_total}; failures: {errors}",flush=True)
        db.close()
        if new.stat().st_size>MAX_DB:raise RuntimeError("DB exceeds client limit")
        packed=t/"index.sqlite.gz"
        with open(new,"rb") as src,gzip.open(packed,"wb",compresslevel=5) as dst:shutil.copyfileobj(src,dst)
        if packed.stat().st_size>MAX_COMP:raise RuntimeError("Index exceeds client limit")
        output=Path(output); output.parent.mkdir(parents=True,exist_ok=True)
        os.replace(packed,output) if packed.stat().st_dev==output.parent.stat().st_dev else shutil.move(packed,output)
        print(f"Saved verified index: {output.stat().st_size:,} bytes",flush=True)

def test():
    assert stem("тромбозом")==stem("тромбоза")==stem("тромбоз")
    assert stem("пневмония")==stem("пневмонии")
    db=sqlite3.connect(":memory:");init(db)
    text="Профилактика тромбозов и пневмонии"
    db.execute("INSERT INTO documents VALUES('123_1','hash',5,1,2,2)")
    db.execute("INSERT INTO pages VALUES(?,?,?,?)",("123_1",4,text,terms(text)))
    assert db.execute("SELECT doc_id,page FROM pages WHERE pages MATCH ?",(f'"{stem("тромбоз")}" AND "{stem("пневмония")}"',)).fetchone()==("123_1",4)
    assert db.execute("SELECT page_count=text_pages+blank_pages+unreadable_pages FROM documents").fetchone()==(1,)
    assert words("Лактат, лактата, лактатом") == 3
    from PIL import Image
    white=Image.new("RGB",(30,30),"white")
    assert is_blank(white)
    white.putpixel((15,15),(0,0,0))
    assert not is_blank(white)
    # Simulate transient read/write failures without live credentials.
    from unittest.mock import patch
    with tempfile.TemporaryDirectory() as tmp:
        target=Path(tmp)/"source.pdf"
        with patch(__name__+".fetch_once",side_effect=[requests.ConnectionError("timeout"),"abc"]) as fetch_mock, patch("time.sleep"):
            assert fetch("app:/pdf/123_1.pdf",target,100,"abc")=="abc"
            assert fetch_mock.call_count==2
        target.write_bytes(b"index")
        state={"stage":False,"live":False,"uploads":0}
        class Response:
            status_code=201
            def __enter__(self):return self
            def __exit__(self,*args):pass
        def fake_api(method,endpoint,params,allowed=(200,)):
            if endpoint=="/resources/upload":
                return 200,{"href":"https://example.invalid/upload"}
            if endpoint=="/resources/move":
                assert state["stage"]
                state["live"]=True
            return 201,{}
        def fake_put(*args,**kwargs):
            state["uploads"]+=1
            if state["uploads"]==1:raise requests.ConnectionError("timeout")
            state["stage"]=True
            return Response()
        def fake_verify(path,*args):
            return state["live"] if path==PATH else state["stage"]
        with patch(__name__+".api",side_effect=fake_api),patch("requests.put",side_effect=fake_put),patch(__name__+".wait_verified",side_effect=fake_verify),patch("time.sleep"):
            publish(target)
        assert state["uploads"]==2 and state["live"]
    print("Index and retry tests passed")

if __name__=="__main__":
    import argparse
    parser=argparse.ArgumentParser()
    parser.add_argument("--test",action="store_true")
    parser.add_argument("--build-only",type=Path)
    parser.add_argument("--publish-only",type=Path)
    args=parser.parse_args()
    if args.test:test()
    elif args.publish_only:publish(args.publish_only)
    elif args.build_only:build(args.build_only)
    else:
        with tempfile.TemporaryDirectory() as temp:
            path=Path(temp)/"index.sqlite.gz"
            build(path);publish(path)
