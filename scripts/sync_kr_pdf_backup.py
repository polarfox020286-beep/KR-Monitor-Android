#!/usr/bin/env python3
"""Mirror exact version IDs from the existing KR catalog to the app folder."""
import hashlib
import io
import json
import os
import re
import sys
import time
from pathlib import Path
from urllib.parse import urlsplit

import requests
from pypdf import PdfReader

BASE = "https://cloud-api.yandex.net/v1/disk"
OFFICIAL = "https://apicr.minzdrav.gov.ru/API.ashx"
MAX_BYTES = 100 * 1024 * 1024
TOKEN = os.environ.get("YANDEX_DISK_TOKEN", "").strip()
MODE = os.environ.get("MODE", "inventory")
BATCH = int(os.environ.get("BATCH", "50"))
if not TOKEN:
    sys.exit("Missing YANDEX_DISK_TOKEN")
if MODE not in ("inventory", "sync") or not 1 <= BATCH <= 1000:
    sys.exit("Invalid mode or batch size")
AUTH = {"Authorization": "OAuth " + TOKEN}

def api(method, endpoint, params, allowed=(200,)):
    with requests.request(method, BASE + endpoint, params=params, headers=AUTH,
                          timeout=(15, 45), allow_redirects=False) as response:
        if response.status_code not in allowed:
            raise RuntimeError(f"Yandex {endpoint}: HTTP {response.status_code}")
        return response.status_code, response.json() if response.content else {}

def catalog_ids():
    rows = json.loads(Path("data/catalog.json").read_text(encoding="utf-8"))
    ids = [str(x["id"]) for x in rows]
    if len(ids) < 500 or len(set(ids)) != len(ids) or any(
        not re.fullmatch(r"[0-9]+_[0-9]+", cid) for cid in ids
    ):
        sys.exit("Unexpected catalog format; nothing uploaded")
    return ids

def disk_files():
    offset = 0
    found = {}
    while True:
        _, data = api("GET", "/resources", {"path":"app:/pdf", "limit":100, "offset":offset})
        if data.get("type") != "dir":
            raise RuntimeError("Backup path is not a directory")
        embedded = data.get("_embedded", {})
        items = embedded.get("items")
        if not isinstance(items, list):
            raise RuntimeError("Unexpected listing response")
        for item in items:
            if item.get("type") == "file":
                found[item["name"]] = item
        offset += len(items)
        if not items or offset >= embedded.get("total", offset if len(items) < 100 else offset+1):
            break
        if offset > 20000:
            raise RuntimeError("Unexpectedly large backup folder")
    return found

def valid_metadata(meta):
    return int(meta.get("size", 0)) >= 1024 and bool(meta.get("sha256") or meta.get("md5"))

def download(cid):
    with requests.get(OFFICIAL, params={"op":"GetClinrecPdf", "id":cid},
                      headers={"User-Agent":"KR-Navigator-Backup/1.0", "Accept":"application/pdf,*/*"},
                      stream=True, timeout=(15, 60)) as response:
        if response.status_code != 200:
            raise RuntimeError(f"Official PDF: HTTP {response.status_code}")
        data = bytearray()
        for block in response.iter_content(65536):
            data.extend(block)
            if len(data) > MAX_BYTES:
                raise RuntimeError("PDF exceeds size limit")
    data = bytes(data)
    if len(data) < 1024 or not data.startswith(b"%PDF-") or b"%%EOF" not in data[-4096:]:
        raise RuntimeError("Invalid or incomplete PDF")
    reader = PdfReader(io.BytesIO(data), strict=False)
    if reader.is_encrypted:
        # Some official PDFs restrict editing but permit reading without a password.
        # Verify every page using an independent renderer; preserve original bytes.
        import pypdfium2 as pdfium
        try:
            with pdfium.PdfDocument(data, password="") as doc:
                if len(doc) < 1:
                    raise RuntimeError("PDF has no pages")
                for index in range(len(doc)):
                    page = doc[index]
                    try:
                        bitmap = page.render(scale=0.5)
                        bitmap.close()
                    finally:
                        page.close()
                print(f"Protected PDF {cid}: {len(doc)} pages rendered without a password", flush=True)
        except Exception as exc:
            raise RuntimeError("Protected PDF cannot be rendered without a password") from exc
    elif len(reader.pages) < 1:
        raise RuntimeError("Unreadable PDF")
    return data

def upload(cid, data):
    path = "app:/pdf/" + cid + ".pdf"
    _, link = api("GET", "/resources/upload", {"path":path, "overwrite":"false"})
    href = link["href"]
    if urlsplit(href).scheme != "https":
        raise RuntimeError("Invalid upload URL")
    with requests.put(href, data=data, timeout=(15, 90), allow_redirects=False) as response:
        if response.status_code not in (200, 201, 202, 204):
            raise RuntimeError(f"Upload HTTP {response.status_code}")
    sha = hashlib.sha256(data).hexdigest()
    md5 = hashlib.md5(data).hexdigest()
    for _ in range(5):
        code, meta = api("GET", "/resources", {"path":path}, allowed=(200,404))
        if code == 200 and meta.get("size") == len(data):
            if meta.get("sha256") == sha or (not meta.get("sha256") and meta.get("md5") == md5):
                return
        time.sleep(3)
    raise RuntimeError("Uploaded file checksum not confirmed; file retained for inspection")

def main():
    ids = catalog_ids()
    files = disk_files()
    missing = [cid for cid in ids if cid + ".pdf" not in files]
    questionable = [cid for cid in ids if cid + ".pdf" in files and not valid_metadata(files[cid+".pdf"])]
    present = len(ids) - len(missing) - len(questionable)
    print(f"Catalog={len(ids)}; existing with metadata={present}; missing={len(missing)}; questionable={len(questionable)}", flush=True)
    if questionable:
        print("Review existing questionable files (not overwritten): " + ", ".join(questionable), flush=True)
    if MODE == "inventory":
        print("Inventory only; no files uploaded or deleted", flush=True)
        return
    targets = os.environ.get("TARGET_IDS", "").strip()
    if targets:
        target_ids = set(targets.split(","))
        if not target_ids.issubset(set(ids)):
            sys.exit("Requested target not in current catalog")
        missing = [cid for cid in missing if cid in target_ids]
        print(f"Targeted retry: {len(missing)} missing requested versions", flush=True)
    successful = 0
    failed = []
    consecutive = 0
    for cid in missing[:BATCH]:
        try:
            data = download(cid)
        except Exception as e:
            failed.append(cid)
            consecutive += 1
            print(f"Source failure {cid}: {type(e).__name__}" + (f": {e}" if isinstance(e, RuntimeError) else ""), flush=True)
            if consecutive >= 3:
                print("Stopping after three consecutive source failures; existing files untouched", flush=True)
                break
            time.sleep(5)
            continue
        try:
            upload(cid, data)
        except Exception as e:
            failed.append(cid)
            print(f"Storage failure {cid}: {type(e).__name__}" + (f": {e}" if isinstance(e, RuntimeError) else ""), flush=True)
            print("Stopping to avoid unnecessary transfers; existing files untouched", flush=True)
            break
        successful += 1
        consecutive = 0
        print(f"Verified {cid}: {len(data)} bytes", flush=True)
        time.sleep(2)
    print(f"New verified={successful}; not yet mirrored (estimated)={len(missing)-successful}; failed={len(failed)}", flush=True)
    if failed or questionable:
        sys.exit(1)

if __name__ == "__main__":
    main()
