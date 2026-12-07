#!/usr/bin/env python3
"""Splits app/src/main/assets/toc.json into lightweight ~60KB web/toc.json + background web/body.json."""
import os, json

src = "app/src/main/assets/toc.json"
if not os.path.exists(src):
    raise SystemExit("toc.json not found")

data = json.load(open(src, encoding="utf-8"))
body_map = {}
lite = {"books": []}

for b in data.get("books", []):
    lite_items = []
    for it in b.get("items", []):
        btxt = (it.get("body") or "").strip()
        if btxt:
            body_map[it["id"]] = btxt
        copy_it = {k: v for k, v in it.items() if k != "body"}
        lite_items.append(copy_it)
    lite["books"].append({**b, "items": lite_items})

os.makedirs("web", exist_ok=True)
with open("web/toc.json", "w", encoding="utf-8") as f:
    json.dump(lite, f, ensure_ascii=False, separators=(",", ":"))
with open("web/body.json", "w", encoding="utf-8") as f:
    json.dump(body_map, f, ensure_ascii=False, separators=(",", ":"))

print(f"Split OK -> web/toc.json: {os.path.getsize('web/toc.json')//1024} KB | web/body.json: {os.path.getsize('web/body.json')//1024} KB ({len(body_map)} bodies)")
