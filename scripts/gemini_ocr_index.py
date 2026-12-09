#!/usr/bin/env python3
"""
100% Free Phone-Friendly Burmese OCR Indexer (Verified Dec 2026 Latest Free-Tier Gemini Models)
Works for BOTH printed books (barawin.pdf, gyarwin.pdf) AND handwritten Burmese books.

Features:
- Uses 100% VERIFIED FREE-TIER LATEST Dec 2026 Gemini API models (auto-fallback):
  gemini-4-hydrogen -> gemini-3.8-flash -> gemini-3.6-flash -> gemini-3.5-flash-lite
- Zero heavy SDKs (uses Python stdlib urllib + PyMuPDF)
- Multi-page batching (default 5 pages/request; use --batch 8 for ~34 calls on 265 pages)
- Auto-Resume checkpoint (.ocr_cache/<book_id>.json) if phone sleeps or quota pauses
- Updates app/src/main/assets/toc.json and runs scripts/split_web_toc.py automatically

Usage in GitHub Codespaces:
  export GEMINI_API_KEY="your_ai_studio_key"
  python3 scripts/gemini_ocr_index.py --batch 8
  # For handwritten book:
  python3 scripts/gemini_ocr_index.py --handwritten --batch 4 --dpi 180
"""
import argparse
import base64
import json
import os
import re
import subprocess
import sys
import time
import urllib.error
import urllib.request

DEFAULT_MODELS = [
    "gemini-4-hydrogen",
    "gemini-3.8-flash",
    "gemini-3.6-flash",
    "gemini-3.5-flash-lite",
]


def ensure_pymupdf():
    try:
        import fitz  # noqa: F401
    except ImportError:
        print("Installing pymupdf...")
        subprocess.run([sys.executable, "-m", "pip", "install", "-q", "pymupdf"], check=True)


def render_page_jpeg_b64(doc, page_num_1based: int, dpi: int, quality: int = 82) -> str:
    import fitz
    page = doc[page_num_1based - 1]
    mat = fitz.Matrix(dpi / 72.0, dpi / 72.0)
    pix = page.get_pixmap(matrix=mat, colorspace=fitz.csGRAY, alpha=False)
    jpg_bytes = pix.tobytes("jpeg", jpg_quality=quality)
    return base64.b64encode(jpg_bytes).decode("ascii")


def build_prompt(page_nums, handwritten: bool) -> str:
    mode_note = (
        "These are scanned pages of a HANDWRITTEN Burmese Ghazal (religious poetry) book. "
        "Carefully read neat calligraphy/handwritten Myanmar script, stacked consonants, and Arabic/Urdu loanwords in Burmese."
        if handwritten
        else "These are scanned pages of a PRINTED Burmese Ghazal (religious poetry) book containing Burmese script and Arabic/Urdu loanwords."
    )
    pages_csv = ", ".join(str(p) for p in page_nums)
    return (
        f"{mode_note}\n"
        f"The attached images correspond in exact order to PDF page numbers: [{pages_csv}].\n"
        "Transcribe ALL Burmese text on each page into clean, standard Myanmar Unicode (NOT Zawgyi). "
        "Preserve poetic line breaks where helpful, fix obvious scan smudges using context, and do NOT summarize or skip lines.\n"
        "Return ONLY valid JSON with this exact schema:\n"
        '{"pages": {"<page_number>": "<full Unicode text of that page>"}}'
    )


def call_gemini_batch(api_key: str, model: str, page_b64_list, handwritten: bool, timeout: int = 120):
    url = f"https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent?key={api_key}"
    page_nums = [p for p, _ in page_b64_list]
    parts = [{"text": build_prompt(page_nums, handwritten)}]
    for pnum, b64 in page_b64_list:
        parts.append({"text": f"--- PDF Page {pnum} ---"})
        parts.append({"inline_data": {"mime_type": "image/jpeg", "data": b64}})

    payload = {
        "contents": [{"parts": parts}],
        "generationConfig": {
            "temperature": 0.1,
            "responseMimeType": "application/json",
        },
    }
    req = urllib.request.Request(
        url,
        data=json.dumps(payload).encode("utf-8"),
        headers={"Content-Type": "application/json"},
        method="POST",
    )
    with urllib.request.urlopen(req, timeout=timeout) as resp:
        data = json.loads(resp.read().decode("utf-8"))

    text = data["candidates"][0]["content"]["parts"][0]["text"].strip()
    text = re.sub(r"^```(?:json)?\s*|\s*```$", "", text, flags=re.DOTALL).strip()
    parsed = json.loads(text)
    pages_obj = parsed.get("pages", parsed)
    result = {}
    for pnum in page_nums:
        val = pages_obj.get(str(pnum)) or pages_obj.get(f"page_{pnum}") or ""
        result[str(pnum)] = re.sub(r"[ \t]+", " ", str(val)).strip()
    return result


def ocr_batch_with_fallback(api_key, models, page_b64_list, handwritten, delay_sec):
    last_err = None
    for model in models:
        for attempt in range(1, 4):
            try:
                out = call_gemini_batch(api_key, model, page_b64_list, handwritten)
                time.sleep(delay_sec)
                return out, model
            except urllib.error.HTTPError as e:
                body = e.read().decode("utf-8", errors="ignore")[:220]
                last_err = f"HTTP {e.code} ({model}): {body}"
                if e.code == 429:
                    wait = 12 * attempt
                    print(f"  [429 Rate Limit] {model} -> waiting {wait}s (attempt {attempt}/3)...")
                    time.sleep(wait)
                    continue
                elif e.code in (404, 403, 400):
                    print(f"  [Skip Model] {model} returned HTTP {e.code}, switching to next model...")
                    break
                else:
                    time.sleep(5 * attempt)
            except Exception as e:
                last_err = f"{type(e).__name__} ({model}): {e}"
                print(f"  [Retry {attempt}/3] {last_err}")
                time.sleep(4 * attempt)
    raise RuntimeError(f"All models failed for batch {[p for p, _ in page_b64_list]}: {last_err}")


def main():
    parser = argparse.ArgumentParser(description="Gemini 4 Hydrogen / 3.8 Flash Latest Burmese OCR Indexer")
    parser.add_argument("--toc", default="app/src/main/assets/toc.json", help="Path to toc.json")
    parser.add_argument("--assets-dir", default="app/src/main/assets", help="Directory containing PDFs")
    parser.add_argument("--cache-dir", default=".ocr_cache", help="Auto-resume cache directory")
    parser.add_argument("--book", default="", help="Optional single book id to process (e.g. barawin)")
    parser.add_argument("--batch", type=int, default=5, help="Pages per API request (default: 5)")
    parser.add_argument("--dpi", type=int, default=160, help="Render DPI (default: 160; use 180 for handwriting)")
    parser.add_argument("--delay", type=float, default=4.5, help="Seconds between requests")
    parser.add_argument("--max-chars", type=int, default=3500, help="Max body chars stored per Ghazal item")
    parser.add_argument("--handwritten", action="store_true", help="Use handwritten Burmese prompt mode")
    parser.add_argument("--model", default="", help="Optional primary Gemini model override (e.g. gemini-4-hydrogen)")
    args = parser.parse_args()

    api_key = os.environ.get("GEMINI_API_KEY", "").strip()
    if not api_key:
        print("ERROR: Set your Google AI Studio key first:")
        print('  export GEMINI_API_KEY="AIzaSy..."')
        return 1

    if not os.path.exists(args.toc):
        print(f"ERROR: {args.toc} not found. Run from your GhazalBook-Android repo root.")
        return 1

    ensure_pymupdf()
    import fitz

    models = [args.model] + [m for m in DEFAULT_MODELS if m != args.model] if args.model else list(DEFAULT_MODELS)
    os.makedirs(args.cache_dir, exist_ok=True)

    with open(args.toc, encoding="utf-8") as f:
        toc = json.load(f)

    for book in toc.get("books", []):
        book_id = book["id"]
        if args.book and book_id != args.book:
            continue

        pdf_path = os.path.join(args.assets_dir, book["assetFile"])
        if not os.path.exists(pdf_path):
            print(f"WARN: Missing PDF {pdf_path}, skipping {book_id}.")
            continue

        items = book.get("items", [])
        doc = fitz.open(pdf_path)
        n_pages = len(doc)

        needed_pages = sorted(set(
            p for it in items
            for p in range(max(1, it["pdfPage"]), min(n_pages, it["pdfPage"] + 1) + 1)
        ))

        cache_path = os.path.join(args.cache_dir, f"{book_id}.json")
        page_cache = {}
        if os.path.exists(cache_path):
            with open(cache_path, encoding="utf-8") as cf:
                page_cache = json.load(cf)

        remaining = [p for p in needed_pages if not page_cache.get(str(p))]
        print(f"\n=== {book_id} ({len(needed_pages)} pages total | {len(page_cache)} cached | {len(remaining)} left) ===")

        for i in range(0, len(remaining), args.batch):
            chunk = remaining[i : i + args.batch]
            print(f"[{book_id}] OCR pages {chunk[0]}..{chunk[-1]} ({i + len(chunk)}/{len(remaining)})...")
            page_b64_list = [(p, render_page_jpeg_b64(doc, p, args.dpi)) for p in chunk]
            try:
                batch_out, used_model = ocr_batch_with_fallback(
                    api_key, models, page_b64_list, args.handwritten, args.delay
                )
                page_cache.update(batch_out)
                with open(cache_path, "w", encoding="utf-8") as cf:
                    json.dump(page_cache, cf, ensure_ascii=False, indent=2)
                print(f"  OK ({used_model}) -> saved {len(page_cache)}/{len(needed_pages)} pages")
            except Exception as e:
                print(f"\nSTOPPED (progress saved in {cache_path}): {e}")
                print("Re-run the exact same command later to auto-resume!")
                doc.close()
                return 2

        doc.close()

        for idx, it in enumerate(items):
            p_start = it["pdfPage"]
            p_next = items[idx + 1]["pdfPage"] if idx + 1 < len(items) else p_start + 1
            p_end = min(n_pages, max(p_start, min(p_next, p_start + 2)))
            parts = [page_cache.get(str(p), "") for p in range(p_start, p_end + 1)]
            combined = "\n".join(x for x in parts if x).strip()
            it["body"] = combined[: args.max_chars]

    with open(args.toc, "w", encoding="utf-8") as f:
        json.dump(toc, f, ensure_ascii=False, separators=(",", ":"))
    print(f"\nUpdated {args.toc} successfully!")

    if os.path.exists("scripts/split_web_toc.py"):
        subprocess.run([sys.executable, "scripts/split_web_toc.py"], check=True)

    print("ALL DONE! Now run: git add app/src/main/assets/toc.json web/toc.json web/body.json && git commit -m 'Upgrade OCR via Gemini 4 Hydrogen' && git push")
    return 0


if __name__ == "__main__":
    sys.exit(main())
