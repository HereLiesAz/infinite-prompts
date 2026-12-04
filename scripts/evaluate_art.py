"""Local blind art evaluation: review, optional CLIP measurement, unblinding.

No image generation calls, uploads, or provider credentials. Input files are
the PWA study packet, manually collected seed-matched images and private key.
"""
import argparse
import hashlib
import html
import itertools
import json
import math
from pathlib import Path
import re
from statistics import mean

ARMS = ("grammar", "lfm", "graph", "graph-preferences")
CRITERIA = ("diversity", "coherence", "emotional_specificity", "unpredictability", "painting_potential")
EXTENSIONS = (".png", ".jpg", ".jpeg", ".webp")


def read_json(path):
    return json.loads(Path(path).read_text(encoding="utf-8"))


def write_json(path, value):
    Path(path).write_text(json.dumps(value, indent=2, allow_nan=False) + "\n", encoding="utf-8")


def validate_packet(packet):
    """Reject malformed packets and unsafe path components before reading local files."""
    if packet.get("schema") != 1 or not isinstance(packet.get("study"), str):
        raise ValueError("Invalid study packet")
    seeds = packet["seeds"]
    if not 2 <= len(seeds) <= 8 or len(set(seeds)) != len(seeds) or any(type(x) is not int or not 0 <= x <= 0xffffffff for x in seeds):
        raise ValueError("Invalid matched seeds")
    ids = set()
    for row in packet["prompts"]:
        pid = row["id"]
        if not isinstance(pid, str) or not re.fullmatch(r"[A-Za-z0-9-]{1,100}", pid) or pid in ids:
            raise ValueError("Invalid or duplicate prompt ID")
        ids.add(pid)
        if row["prompt"] != row["core"] + " " + packet["suffix"]:
            raise ValueError("Prompt suffix mismatch")
    return ids


def image_inventory(packet, root):
    """Require exactly one file for each declared prompt/seed. Never choose the best of a grid."""
    validate_packet(packet)
    root = Path(root).resolve()
    rows = {}
    for item in packet["prompts"]:
        pid = item["id"]
        files = []
        for seed in packet["seeds"]:
            matches = [root / pid / f"{seed}{ext}" for ext in EXTENSIONS]
            matches = [p for p in matches if p.is_file()]
            if len(matches) != 1 or not matches[0].resolve().is_relative_to(root):
                raise ValueError(f"Expected exactly one image for {pid}/{seed}; found {len(matches)}")
            path = matches[0].resolve()
            if not path.stat().st_size:
                raise ValueError(f"Empty image: {pid}/{seed}")
            with path.open("rb") as stream:
                digest = hashlib.file_digest(stream, "sha256").hexdigest()
            files.append({"seed": seed, "path": path, "sha256": digest})
        rows[pid] = files
    return rows


def review(packet, inventory, output):
    """Write a local blind review page; assignment key is never read in this phase."""
    cards = []
    for row in packet["prompts"]:
        pid = row["id"]
        images = "".join(
            '<figure><img loading="lazy" src="' + html.escape(item["path"].as_uri(), quote=True) +
            '" alt="Seed ' + str(item["seed"]) + '"><figcaption>Seed ' + str(item["seed"]) +
            ' <label><input type="checkbox" data-seed="' + str(item["seed"]) +
            '"> Would download for painting</label></figcaption></figure>' for item in inventory[pid])
        ratings = "".join('<label>' + name.replace("_", " ").capitalize() +
                          '<select required data-criterion="' + name +
                          '"><option value="">Unrated</option>' +
                          "".join(f'<option value="{i}">{i}</option>' for i in range(1, 6)) +
                          '</select></label>' for name in CRITERIA)
        cards.append('<section data-id="' + html.escape(pid, quote=True) +
                     '"><h2>' + html.escape(pid) + '</h2><p>' + html.escape(row["core"]) +
                     '</p><div class="images">' + images + '</div><div class="ratings">' + ratings + '</div></section>')
    metadata = json.dumps({"schema": 1, "study": packet["study"], "seeds": packet["seeds"],
                           "hashes": {pid: {str(i["seed"]): i["sha256"] for i in imgs} for pid, imgs in inventory.items()}}).replace("<", "\\u003c")
    page = """<!doctype html><html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
<title>Blind artistic review</title><style>body{background:#191919;color:#eee;font:16px system-ui;max-width:1100px;margin:auto;padding:20px}section{border-top:1px solid #666;padding:22px 0}.images{display:grid;grid-template-columns:repeat(auto-fit,minmax(180px,1fr));gap:8px}figure{margin:0}img{display:block;width:100%;height:auto}figcaption{font-size:13px;margin-top:6px}.ratings{display:flex;flex-wrap:wrap;gap:10px;margin:18px 0}label{display:block}select,button{font:inherit;padding:8px}button{position:sticky;bottom:10px}p{line-height:1.6}</style>
<h1>Blind artistic review</h1><p>Rate each set from 1 (poor) to 5 (excellent). Diversity means genuinely different interpretations, coherence means shared underlying meaning, emotional specificity means a recognizable specific feeling, unpredictability means avoiding clichés, and painting potential means you would use the result as a painting reference. Keep choices are stated intent, not verified downloads. Do not inspect the assignment key until export.</p><form id="review">""" + "".join(cards) + """<button type="submit">Export completed ratings</button></form><script>
const meta=""" + metadata + """;
document.getElementById('review').onsubmit=event=>{
 event.preventDefault();
 const rows=[...document.querySelectorAll('section[data-id]')].map(s=>({
 id:s.dataset.id,ratings:Object.fromEntries([...s.querySelectorAll('select')].map(e=>[e.dataset.criterion,Number(e.value)])),
 wouldDownload:[...s.querySelectorAll('input:checked')].map(e=>Number(e.dataset.seed))
 }));
 const url=URL.createObjectURL(new Blob([JSON.stringify({...meta,reviewerKind:'human',rows},null,2)],{type:'application/json'}));
 const a=document.createElement('a');a.href=url;a.download='ratings.json';a.click();setTimeout(()=>URL.revokeObjectURL(url),1000);
};</script></html>"""
    Path(output).write_text(page, encoding="utf-8")


def cosine(a, b):
    """Cosine of finite nonzero vectors; no fake vectors or silent zero substitution."""
    if not a or len(a) != len(b) or any(not math.isfinite(x) for x in [*a, *b]):
        raise ValueError("Invalid vectors")
    norms = math.hypot(*a) * math.hypot(*b)
    if not norms:
        raise ValueError("Zero vector")
    return max(-1.0, min(1.0, math.fsum(x * y for x, y in zip(a, b)) / norms))


def embedding_metrics(images, text):
    """Set-level mean pairwise cosine distance and mean text-image cosine alignment."""
    pairs = [1 - cosine(a, b) for a, b in itertools.combinations(images, 2)]
    if not pairs:
        raise ValueError("Need at least two images")
    return {"imageCosineDistance": mean(pairs), "textImageCosine": mean(cosine(v, text) for v in images)}


def measure(packet, inventory, checkpoint, output):
    """Run an explicitly supplied local CLIP checkpoint; no network model resolution."""
    from PIL import Image
    import torch
    from transformers import CLIPModel, CLIPProcessor

    checkpoint = Path(checkpoint).resolve(strict=True)
    if not checkpoint.is_dir():
        raise ValueError("Supply a local CLIP model directory")
    model = CLIPModel.from_pretrained(str(checkpoint), local_files_only=True).eval()
    processor = CLIPProcessor.from_pretrained(str(checkpoint), local_files_only=True)
    rows = []
    for item in packet["prompts"]:
        pid = item["id"]
        images = []
        for record in inventory[pid]:
            with Image.open(record["path"]) as image:
                images.append(image.convert("RGB"))
        inputs = processor(text=[item["core"]], images=images, return_tensors="pt", padding=True, truncation=True)
        with torch.inference_mode():
            result = model(**inputs)
        rows.append({"id": pid, **embedding_metrics(result.image_embeds.tolist(), result.text_embeds[0].tolist())})
    # Fingerprint checkpoint files, without embedding paths in the report.
    digests = {}
    for path in sorted(checkpoint.rglob("*")):
        if path.is_file():
            with path.open("rb") as stream:
                digests[str(path.relative_to(checkpoint))] = hashlib.file_digest(stream, "sha256").hexdigest()
    write_json(output, {"schema": 1, "study": packet["study"], "modelFiles": digests,
                        "hashes": hashes(inventory), "rows": rows})


def hashes(inventory):
    return {pid: {str(i["seed"]): i["sha256"] for i in files} for pid, files in inventory.items()}


def checked_rows(document, packet, inventory):
    """Bind every score to the exact study and exact collected bytes."""
    if document.get("schema") != 1 or document.get("study") != packet["study"] or document.get("hashes") != hashes(inventory):
        raise ValueError("Study or image hashes differ")
    ids = {item["id"] for item in packet["prompts"]}
    rows = document["rows"]
    if len(rows) != len(ids) or {r["id"] for r in rows} != ids:
        raise ValueError("Scores must cover all successful prompt IDs exactly once")
    return {row["id"]: row for row in rows}


def summarize(packet, inventory, key, ratings, metrics=None):
    """Unblind only a complete review; report failed generation slots and separate metrics."""
    scores = checked_rows(ratings, packet, inventory)
    if ratings.get("reviewerKind") != "human" or ratings.get("seeds") != packet["seeds"]:
        raise ValueError("Expected completed human review")
    if key.get("schema") != 1 or key.get("study") != packet["study"]:
        raise ValueError("Assignment key mismatch")
    assignments, failures = key["assignments"], key["failures"]
    if len(assignments) != len(scores) or {a["id"] for a in assignments} != set(scores):
        raise ValueError("Assignments do not match blind packet")
    count = key["plannedPerArm"]
    if type(count) is not int or not 1 <= count <= 20:
        raise ValueError("Invalid planned slot count")
    all_slots = assignments + failures
    if len({r["id"] for r in all_slots}) != len(all_slots) or len(all_slots) != len(ARMS) * count or {(r["arm"], r["slot"]) for r in all_slots} != {(a, i) for a in ARMS for i in range(1, count + 1)}:
        raise ValueError("Incomplete or duplicate planned slots")
    for row in scores.values():
        if set(row["ratings"]) != set(CRITERIA) or any(type(v) is not int or not 1 <= v <= 5 for v in row["ratings"].values()):
            raise ValueError("Human ratings must be integers from 1 to 5")
        picks = row["wouldDownload"]
        if len(picks) != len(set(picks)) or any(type(x) is not int or x not in packet["seeds"] for x in picks):
            raise ValueError("Invalid keep choices")
    measures = checked_rows(metrics, packet, inventory) if metrics is not None else None
    if measures is not None:
        for row in measures.values():
            for name, low, high in (("imageCosineDistance", 0, 2), ("textImageCosine", -1, 1)):
                value = row[name]
                if type(value) not in (float, int) or not math.isfinite(value) or not low <= value <= high:
                    raise ValueError("Invalid measured cosine")
    result = {}
    for arm in ARMS:
        ids = [a["id"] for a in assignments if a["arm"] == arm]
        n = len(ids)
        entry = {"planned": count, "successful": n, "failed": count - n,
                 "humanMeans": {c: mean(scores[i]["ratings"][c] for i in ids) if n else None for c in CRITERIA},
                 "wouldDownload": sum(len(scores[i]["wouldDownload"]) for i in ids),
                 "reviewedImages": n * len(packet["seeds"]),
                 "keepIntentRate": (sum(len(scores[i]["wouldDownload"]) for i in ids) / (n * len(packet["seeds"]))) if n else None}
        if measures is not None:
            entry["embeddingMeans"] = {name: mean(measures[i][name] for i in ids) if n else None for name in ("imageCosineDistance", "textImageCosine")}
        result[arm] = entry
    return {"schema": 1, "study": packet["study"], "arms": result,
            "settings": {k: packet[k] for k in ("provider", "version", "settings", "seeds")},
            "failures": failures, "embeddingModelFiles": metrics.get("modelFiles") if metrics else None,
            "limitations": "Descriptive prompt-level means, not a significance test. Keep intent is not verified native download completion. CLIP distance and alignment are proxies, not aesthetic scores. Seeds/settings are operator-declared."}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("action", choices=["review", "measure", "summarize"])
    parser.add_argument("--blind", required=True)
    parser.add_argument("--images", required=True)
    parser.add_argument("--output", required=True)
    parser.add_argument("--checkpoint")
    parser.add_argument("--key")
    parser.add_argument("--ratings")
    parser.add_argument("--metrics")
    args = parser.parse_args()
    packet = read_json(args.blind)
    inventory = image_inventory(packet, args.images)
    if args.action == "review":
        review(packet, inventory, args.output)
    elif args.action == "measure":
        if not args.checkpoint:
            parser.error("measure needs --checkpoint")
        measure(packet, inventory, args.checkpoint, args.output)
    else:
        if not args.key or not args.ratings:
            parser.error("summarize needs --key and --ratings")
        write_json(args.output, summarize(packet, inventory, read_json(args.key), read_json(args.ratings),
                                         read_json(args.metrics) if args.metrics else None))


if __name__ == "__main__":
    main()
