#!/usr/bin/env python3
"""Multi-core converter: app/src/main/assets/books/*.pdf -> 300 DPI Maximum-Quality WebP pages in web/pages/<bookId>/001.webp"""
import argparse
import json
import os
import subprocess
import sys
from concurrent.futures import ProcessPoolExecutor

def ensure_deps():
    try:
        import fitz  # PyMuPDF
        from PIL import Image
        return True
    except ImportError:
        print("Installing PyMuPDF & Pillow for 300 DPI PDF->WebP conversion...")
        subprocess.run([sys.executable, "-m", "pip", "install", "-q", "pymupdf", "Pillow"], check=False)
        try:
            import fitz
            from PIL import Image
            return True
        except ImportError:
            return False

def _render_chunk(args):
    pdf_path, out_dir, page_indices, dpi, quality, lossy, force = args
    import fitz
    from PIL import Image
    doc = fitz.open(pdf_path)
    mat = fitz.Matrix(dpi / 72.0, dpi / 72.0)
    done = 0
    for i in page_indices:
        out_file = os.path.join(out_dir, f"{i+1:03d}.webp")
        if not force and os.path.exists(out_file) and os.path.getsize(out_file) > 1000:
            continue
        pix = doc[i].get_pixmap(matrix=mat, alpha=False)
        img = Image.frombytes("RGB", [pix.width, pix.height], pix.samples)
        if not lossy:
            img.save(out_file, "WEBP", lossless=True, quality=100, method=6)
        else:
            img.save(out_file, "WEBP", quality=quality, method=6)
        done += 1
    doc.close()
    return done

def main():
    parser = argparse.ArgumentParser(description="Multi-core 300 DPI Maximum-Quality PDF to WebP converter")
    parser.add_argument("--dpi", type=int, default=300, help="Render DPI (default: 300 print-master)")
    parser.add_argument("--quality", type=int, default=95, help="WebP quality 1-100 (default: 95)")
    parser.add_argument("--lossy", action="store_true", help="Use lossy q=95 WebP instead of default 100% lossless")
    parser.add_argument("--force", action="store_true", help="Overwrite existing WebP files")
    args = parser.parse_args()

    if not ensure_deps():
        print("WARN: PyMuPDF/Pillow unavailable, Website will use high-DPI PDF.js fallback.")
        return 0
    import fitz

    toc_path = "app/src/main/assets/toc.json"
    if not os.path.exists(toc_path):
        print("toc.json not found, skipping WebP generation.")
        return 0

    toc = json.load(open(toc_path, encoding="utf-8"))
    manifest = {}
    workers = max(1, min(os.cpu_count() or 2, 4))

    for book in toc.get("books", []):
        book_id = book["id"]
        pdf_path = os.path.join("app/src/main/assets", book["assetFile"])
        if not os.path.exists(pdf_path):
            print(f"Missing {pdf_path}, skipping.")
            continue
        out_dir = os.path.join("web/pages", book_id)
        os.makedirs(out_dir, exist_ok=True)

        doc = fitz.open(pdf_path)
        n_pages = len(doc)
        doc.close()
        manifest[book_id] = n_pages
        mode_lbl = f"q={args.quality}" if args.lossy else "100% LOSSLESS"
        print(f"Converting {book_id}: {n_pages} pages -> Ultra-HD WebP ({args.dpi} DPI, {mode_lbl}) on {workers} cores...")

        indices = list(range(n_pages))
        chunks = [indices[w::workers] for w in range(workers) if indices[w::workers]]
        tasks = [(pdf_path, out_dir, ch, args.dpi, args.quality, args.lossy, args.force) for ch in chunks]
        with ProcessPoolExecutor(max_workers=workers) as ex:
            list(ex.map(_render_chunk, tasks))

    os.makedirs("web/pages", exist_ok=True)
    with open("web/pages/manifest.json", "w", encoding="utf-8") as f:
        json.dump(manifest, f)
    print("Ultra-HD 300 DPI WebP Image Mode ready:", manifest)
    return 0

if __name__ == "__main__":
    sys.exit(main())
