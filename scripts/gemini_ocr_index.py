#!/usr/bin/env python3
"""
100% Free Phone-Friendly Burmese OCR Indexer (v2 — Zero-Timeout, Live % Bar, Safe Parts + Auto-Split)
Works for BOTH printed books (barawin.pdf, gyarwin.pdf) AND handwritten Burmese books.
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
    "gemini-3.5-flash-lite",
    "gemini-4-hydrogen",
    "gemini-3.8-flash",
    "gemini-3.6-flash",
]

SAFETY_SETTINGS = [
    {"category": "HARM_CATEGORY_HARASSMENT", "threshold": "BLOCK_NONE"},
    {"category": "HARM_CATEGORY_HATE_SPEECH", "threshold": "BLOCK_NONE"},
    {"category": "HARM_CATEGORY_SEXUALLY_EXPLICIT", "threshold": "BLOCK_NONE"},
    {"category": "HARM_CATEGORY_DANGEROUS_CONTENT", "threshold": "BLOCK_NONE"},
]


def log(msg: str):
    print(msg, flush=True)


def ensure_pymupdf():
    try:
        import pymupdf  # noqa: F401
    except ImportError:
        log("Installing pymupdf...")
        subprocess.run([sys.executable, "-m", "pip", "install", "-q", "pymupdf"], check=True)


def render_page_jpeg_b64(doc, page_num_1based: int, dpi: int, quality: int = 80) -> str:
    import pymupdf
    page = doc[page_num_1based - 1]
    mat = pymupdf.Matrix(dpi / 72.0, dpi / 72.0)
    pix = page.get_pixmap(matrix=mat, colorspace=pymupdf.csGRAY, alpha=False)
    jpg_bytes = pix.tobytes("jpeg", jpg_quality=quality)
    return base64.b64encode(jpg_bytes).decode("ascii")


def build_prompt(page_nums, handwritten: bool) -> str:
    mode_note = (
        "These are scanned pages of a HANDWRITTEN Burmese Ghazal (religious poetry) book. "
        "Carefully transcribe neat handwritten Myanmar script and Arabic/Urdu loanwords in Burmese."
        if handwritten
        else "These are scanned pages of a PRINTED Burmese Ghazal (religious poetry) book."
    )
    pages_csv = ", ".join(str(p) for p in page_nums)
    return (
        f"{mode_note}\n"
        f"Attached images correspond in exact order to PDF page numbers: [{pages_csv}].\n"
        "Transcribe ALL Burmese text on each page into clean Myanmar Unicode (NOT Zawgyi). "
        "Do NOT summarize or skip lines.\n"
        "Return ONLY valid JSON with this exact schema:\n"
        '{"pages": {"<page_number>": "<full Unicode text of that page>"}}'
    )


def call_gemini_batch(api_key: str, model: str, page_b64_list, handwritten: bool, timeout: int = 180):
    url = f"https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent?key={api_key}"
    page_nums = [p for p, _ in page_b64_list]
    parts = [{"text": build_prompt(page_nums, handwritten)}]
    for pnum, b64 in page_b64_list:
        parts.append({"text": f"--- PDF Page {pnum} ---"})
        parts.append({"inline_data": {"mime_type": "image/jpeg", "data": b64}})

    gen_cfg = {
        "temperature": 0.1,
        "maxOutputTokens": 8192,
        "responseMimeType": "application/json",
    }
    # Keep thinking minimal on Gemini 3/4 so OCR responds in ~8-20s instead of timing out
    if model.startswith(("gemini-3", "gemini-4")):
        gen_cfg["thinkingConfig"] = {"thinkingLevel": "MINIMAL"}

    payload = {
        "contents": [{"parts": parts}],
        "generationConfig": gen_cfg,
        "safetySettings": SAFETY_SETTINGS,
    }
    req = urllib.request.Request(
        url,
        data=json.dumps(payload).encode("utf-8"),
        headers={"Content-Type": "application/json"},
        method="POST",
    )
    with urllib.request.urlopen(req, timeout=timeout) as resp:
        data = json.loads(resp.read().decode("utf-8"))

    cands = data.get("candidates") or []
    if not cands:
        raise ValueError(f"Empty candidates: {str(data)[:160]}")
    content = cands[0].get("content") or {}
    out_parts = content.get("parts") or []
    text_chunks = [p.get("text", "") for p in out_parts if isinstance(p, dict) and p.get("text") and not p.get("thought")]
    text = "\n".join(text_chunks).strip()
    if not text:
        reason = cands[0].get("finishReason", "UNKNOWN")
        raise ValueError(f"No text parts returned (finishReason={reason})")

    text = re.sub(r"^```(?:json)?\s*|\s*```$", "", text, flags=re.DOTALL).strip()
    parsed = json.loads(text)
    pages_obj = parsed.get("pages", parsed) if isinstance(parsed, dict) else {}
    result = {}
    for pnum in page_nums:
        val = pages_obj.get(str(pnum)) or pages_obj.get(f"page_{pnum}") or ""
        result[str(pnum)] = re.sub(r"[ \t]+", " ", str(val)).strip()
    return result


def ocr_batch_with_fallback(api_key, models, page_b64_list, handwritten, delay_sec):
    last_err = None
    for model in models:
        for attempt in range(1, 3):
            try:
                out = call_gemini_batch(api_key, model, page_b64_list, handwritten)
                time.sleep(delay_sec)
                return out, model
            except urllib.error.HTTPError as e:
                body = e.read().decode("utf-8", errors="ignore")[:220]
                last_err = f"HTTP {e.code} ({model}): {body}"
                if e.code == 429:
                    wait = 15 * attempt
                    log(f"  [429 Rate Limit] {model} -> waiting {wait}s...")
                    time.sleep(wait)
                    continue
                elif e.code in (404, 403, 400):
                    log(f"  [Skip {model}] HTTP {e.code} -> trying next model")
                    break
                else:
                    time.sleep(5 * attempt)
            except Exception as e:
                last_err = f"{type(e).__name__} ({model}): {e}"
                log(f"  [Retry {attempt}/2] {last_err}")
                time.sleep(4 * attempt)
    raise RuntimeError(f"All models failed for batch {[p for p, _ in page_b64_list]}: {last_err}")


def main():
    parser = argparse.ArgumentParser(description="Gemini Vision Free-Tier Burmese OCR Indexer v2")
    parser.add_argument("--toc", default="app/src/main/assets/toc.json")
    parser.add_argument("--assets-dir", default="app/src/main/assets")
    parser.add_argument("--cache-dir", default=".ocr_cache")
    parser.add_argument("--book", default="")
    parser.add_argument("--batch", type=int, default=2, help="Pages per request (default: 2 for fast zero-timeout)")
    parser.add_argument("--dpi", type=int, default=150, help="Render DPI (150 printed, 180 handwritten)")
    parser.add_argument("--delay", type=float, default=4.5)
    parser.add_argument("--max-chars", type=int, default=3500)
    parser.add_argument("--handwritten", action="store_true")
    parser.add_argument("--model", default="")
    args = parser.parse_args()

    api_key = os.environ.get("GEMINI_API_KEY", "").strip()
    if not api_key:
        log('ERROR: Run export GEMINI_API_KEY="AIzaSy..." first!')
        return 1

    if not os.path.exists(args.toc):
        log(f"ERROR: {args.toc} not found.")
        return 1

    ensure_pymupdf()
    import pymupdf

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
            log(f"WARN: Missing PDF {pdf_path}, skipping.")
            continue

        items = book.get("items", [])
        doc = pymupdf.open(pdf_path)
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
        log(f"\n=== {book_id}: {len(page_cache)}/{len(needed_pages)} cached | {len(remaining)} left ===")

        for i in range(0, len(remaining), args.batch):
            chunk = remaining[i : i + args.batch]
            page_b64_list = [(p, render_page_jpeg_b64(doc, p, args.dpi)) for p in chunk]
            try:
                batch_out, used_model = ocr_batch_with_fallback(
                    api_key, models, page_b64_list, args.handwritten, args.delay
                )
            except Exception as e:
                if len(chunk) > 1:
                    log(f"  [Auto-Split] Retrying pages {chunk} one by one...")
                    batch_out = {}
                    used_model = "split"
                    for p, b64 in page_b64_list:
                        single_out, used_model = ocr_batch_with_fallback(
                            api_key, models, [(p, b64)], args.handwritten, args.delay
                        )
                        batch_out.update(single_out)
                else:
                    log(f"\nSTOPPED (saved in {cache_path}): {e}")
                    log("Re-run the same command later to auto-resume!")
                    doc.close()
                    return 2

            page_cache.update(batch_out)
            with open(cache_path, "w", encoding="utf-8") as cf:
                json.dump(page_cache, cf, ensure_ascii=False, indent=2)
            done = sum(1 for p in needed_pages if page_cache.get(str(p)))
            pct = done * 100.0 / max(1, len(needed_pages))
            bar = "#" * int(pct // 5) + "-" * (20 - int(pct // 5))
            log(f"[{book_id}] [{bar}] {pct:5.1f}% ({done}/{len(needed_pages)}) | pages {chunk[0]}..{chunk[-1]} OK ({used_model})")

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
    log(f"\nUpdated {args.toc} successfully!")

    if os.path.exists("scripts/split_web_toc.py"):
        subprocess.run([sys.executable, "scripts/split_web_toc.py"], check=True)

    log("ALL DONE!")
    return 0


if __name__ == "__main__":
    sys.exit(main())
