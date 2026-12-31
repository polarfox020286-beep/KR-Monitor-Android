"""Nonmedical synthetic PDF trial. Does not publish or use secrets."""
from pathlib import Path
import tempfile
import os
import subprocess
import time
import json
from kr_ai_summary import record
from reportlab.pdfgen import canvas
from reportlab.pdfbase import pdfmetrics
from reportlab.pdfbase.ttfonts import TTFont

def make(path, lines):
    pdfmetrics.registerFont(TTFont("DejaVu", "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf"))
    c=canvas.Canvas(str(path))
    c.setFont("DejaVu",12)
    for i,line in enumerate(lines):
        c.drawString(40,780-i*25,line)
    c.save()

with tempfile.TemporaryDirectory() as folder:
    root=Path(folder)
    old=root/"old.pdf"; new=root/"new.pdf"
    common=["Вымышленный тестовый регламент. Не медицинский документ.","Порядок регистрации заявок."]
    make(old,common+["Регистрация бумажная.","Срок ответа 10 рабочих дней.","Ответственный — секретарь."])
    make(new,common+["Регистрация электронная.","Срок ответа 5 рабочих дней.","Ответственный — секретарь."])
    started=time.monotonic()
    report=record("999999_1","999999_2",old,new,"ai-smoke-output",model_sha=os.environ["MODEL_SHA"])
    result=json.loads(report.read_text())
    assert result["status"]=="review_required"
    assert result["schema"]==3
    known={x["id"] for x in result["evidence"]}
    assert result["summary_sections"]
    for section in result["summary_sections"]:
        assert section["ids"] and set(section["ids"])<=known
        assert "[" not in section["text"]
        assert all("["+i+"]" in result["summary"] for i in section["ids"])
    print("Elapsed seconds:",round(time.monotonic()-started,1),flush=True)
    print("Synthetic test only, not medical guidance:",result["summary"],flush=True)
    print("Evidence:",json.dumps(result["evidence"],ensure_ascii=False),flush=True)
    print("SHA256, input:",result["old_sha256"],result["new_sha256"],flush=True)
    # These are smoke expectations only; clinical correctness requires separate evaluation.
    summary=result["summary"].lower()
    assert "электрон" in summary and "бумаж" in summary and "10" in summary and "5" in summary, "Missing expected synthetic changes"
