#!/usr/bin/env python3
"""Detect real revision transitions from two observed official catalog snapshots.
Does not guess historical IDs, download PDFs, publish records or remove work."""
import argparse
import json
from pathlib import Path
from kr_ai_summary import version, pair

def catalog(rows):
    if not isinstance(rows,list) or not rows:
        raise ValueError("Invalid catalog")
    result={}
    for row in rows:
        cid=row["id"]
        base,rev=version(cid)
        if base in result:
            raise ValueError("Ambiguous base ID in catalog: "+str(base))
        result[base]=(rev,cid,row["title"])
    return result

def detect(previous,current):
    before,after=catalog(previous),catalog(current)
    # Catalog shrinkage can indicate upstream failure. Refuse mass disappearance.
    if len(after)<0.95*len(before):
        raise ValueError("Unexpected catalog shrinkage")
    transitions=[]
    for base,new in sorted(after.items()):
        old=before.get(base)
        if old is None or old[0]>=new[0]:
            continue
        transitions.append({"pair":pair(old[1],new[1]),"old_id":old[1],"new_id":new[1],
                            "title":new[2],"status":"pending"})
    return transitions

def merge(queue, transitions):
    by_key={}
    for item in queue:
        key=pair(item["old_id"],item["new_id"])
        if item["pair"]!=key or key in by_key:
            raise ValueError("Duplicate or corrupt queue key")
        by_key[key]=item
    for item in transitions:
        by_key.setdefault(item["pair"],item)
    return list(by_key.values())

def main():
    p=argparse.ArgumentParser()
    p.add_argument("previous",type=Path);p.add_argument("current",type=Path)
    p.add_argument("queue",type=Path)
    args=p.parse_args()
    def read(path):
        return json.loads(path.read_text(encoding="utf-8"))
    queue=read(args.queue) if args.queue.exists() else []
    result=merge(queue,detect(read(args.previous),read(args.current)))
    if result!=queue:
        tmp=args.queue.with_suffix(".tmp")
        tmp.write_text(json.dumps(result,ensure_ascii=False,indent=2),encoding="utf-8")
        tmp.replace(args.queue)
    print("New revision pairs:",len(result)-len(queue))
if __name__=="__main__": main()
