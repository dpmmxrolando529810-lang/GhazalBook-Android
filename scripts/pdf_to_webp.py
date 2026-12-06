#!/usr/bin/env python3
"""Converts app/src/main/assets/books/*.pdf into 0.1s instant-load WebP pages in web/pages/<bookId>/001.webp"""
import os, sys, json, subprocess

def ensure_deps():
    try:
        import fitz  # PyMuPDF
        from PIL import Image
        return True
    except ImportError:
        print("Installing PyMuPDF & Pillow for fast PDF->WebP conversion...")
        subprocess.run([sys.executable, "-m", "pip", "install", "-q", "pymupdf", "Pillow"], check=False)
        try:
            import fitz
            from PIL import Image
            return True
        except ImportError:
            return False

def main():
    if not ensure_deps():
        print("WARN: PyMuPDF/Pillow unavailable, Website will use fast PDF.js Range fallback.")
        return 0
    import fitz
    from PIL import Image

    toc_path = "app/src/main/assets/toc.json"
    if not os.path.exists(toc_path):
        print("toc.json not found, skipping WebP generation.")
        return 0

    toc = json.load(open(toc_path, encoding="utf-8"))
    manifest = {}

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
        manifest[book_id] = n_pages
        print(f"Converting {book_id}: {n_pages} pages -> WebP (150 DPI, q=80)...")

        mat = fitz.Matrix(150 / 72.0, 150 / 72.0)
        for i in range(n_pages):
            out_file = os.path.join(out_dir, f"{i+1:03d}.webp")
            if os.path.exists(out_file) and os.path.getsize(out_file) > 1000:
                continue
            pix = doc[i].get_pixmap(matrix=mat, alpha=False)
            img = Image.frombytes("RGB", [pix.width, pix.height], pix.samples)
            img.save(out_file, "WEBP", quality=80, method=4)
        doc.close()

    os.makedirs("web/pages", exist_ok=True)
    with open("web/pages/manifest.json", "w", encoding="utf-8") as f:
        json.dump(manifest, f)
    print("WebP 0.1s Image Mode ready:", manifest)
    return 0

if __name__ == "__main__":
    sys.exit(main())
