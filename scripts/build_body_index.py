#!/usr/bin/env python3
"""Indexes full-text body of every Ghazal page into app/src/main/assets/toc.json using direct text or multi-core Burmese OCR (tesseract mya)."""
import os, sys, json, re, shutil, subprocess
from concurrent.futures import ProcessPoolExecutor

def ensure_ocr_tools():
    has_tess = shutil.which("tesseract") is not None
    if not has_tess:
        print("Installing tesseract-ocr + Myanmar language pack (mya)...")
        subprocess.run("sudo apt-get update -qq && sudo apt-get install -y -qq tesseract-ocr tesseract-ocr-mya", shell=True, check=False)
    else:
        langs = subprocess.run(["tesseract", "--list-langs"], capture_output=True, text=True).stdout
        if "mya" not in langs:
            subprocess.run("sudo apt-get update -qq && sudo apt-get install -y -qq tesseract-ocr-mya", shell=True, check=False)
    try:
        import fitz
    except ImportError:
        subprocess.run([sys.executable, "-m", "pip", "install", "-q", "pymupdf"], check=False)

def ocr_single_page(args):
    pdf_path, page_idx = args
    import fitz
    doc = fitz.open(pdf_path)
    page = doc[page_idx]
    txt = (page.get_text("text") or "").strip()
    if len(txt) < 30 and shutil.which("tesseract"):
        mat = fitz.Matrix(180 / 72.0, 180 / 72.0)
        pix = page.get_pixmap(matrix=mat, alpha=False)
        png_bytes = pix.tobytes("png")
        proc = subprocess.run(
            ["tesseract", "stdin", "stdout", "-l", "mya+eng", "--psm", "6"],
            input=png_bytes, capture_output=True
        )
        if proc.returncode == 0:
            txt = proc.stdout.decode("utf-8", errors="ignore")
    doc.close()
    txt = re.sub(r"\s+", " ", txt).strip()
    return page_idx + 1, txt[:900]

def main():
    toc_path = "app/src/main/assets/toc.json"
    if not os.path.exists(toc_path):
        print("toc.json not found.")
        return 0
    ensure_ocr_tools()
    try:
        import fitz
    except ImportError:
        print("WARN: PyMuPDF unavailable, skipping body OCR indexing.")
        return 0

    toc = json.load(open(toc_path, encoding="utf-8"))
    workers = max(1, min(os.cpu_count() or 2, 4))

    for book in toc.get("books", []):
        items = book.get("items", [])
        if items and all(it.get("body") for it in items[:5]):
            print(f"Book {book['id']} already has body text indexed, skipping.")
            continue
        pdf_path = os.path.join("app/src/main/assets", book["assetFile"])
        if not os.path.exists(pdf_path):
            continue
        doc = fitz.open(pdf_path)
        n_pages = len(doc)
        doc.close()

        # Only OCR pages referenced by Ghazals (skip cover/TOC pages 1..10!)
        needed_pages = sorted(set(
            p for it in items
            for p in range(max(1, it["pdfPage"]), min(n_pages, it["pdfPage"] + 1) + 1)
        ))
        print(f"Indexing body text for {book['id']} ({len(needed_pages)} pages on {workers} cores)...")
        page_text = {}
        with ProcessPoolExecutor(max_workers=workers) as ex:
            for pnum, txt in ex.map(ocr_single_page, [(pdf_path, p - 1) for p in needed_pages]):
                page_text[pnum] = txt

        for it in items:
            p = it["pdfPage"]
            combined = (page_text.get(p, "") + " " + page_text.get(p + 1, "")).strip()
            it["body"] = combined[:1000]

    with open(toc_path, "w", encoding="utf-8") as f:
        json.dump(toc, f, ensure_ascii=False, separators=(",", ":"))
    print("Full-text body search index saved to", toc_path)
    return 0

if __name__ == "__main__":
    sys.exit(main())
