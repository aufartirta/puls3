#!/usr/bin/env python3
"""Puls3 cloud pipeline: fetch AI & Tech sources, deduplicate, summarize via Gemini, embed, and emit static JSON."""

from __future__ import annotations

import argparse
import base64
import hashlib
import json
import math
import os
import re
import struct
import sys
import time
from datetime import datetime, timedelta, timezone
from email.utils import parsedate_to_datetime
from pathlib import Path
from typing import Any
from urllib.parse import parse_qsl, urlencode, urlsplit, urlunsplit

import feedparser
import httpx
from bs4 import BeautifulSoup

ALLOWED_TAGS = [
    "LLM",
    "Agents",
    "Open Source",
    "Hardware",
    "Research",
    "Business",
    "Tools",
    "Security",
]
RETENTION_DAYS = 30
DEFAULT_MAX_NEW = 25
EMBED_DIM = 256
USER_AGENT = "Puls3NewsBot/1.0 (+https://github.com/puls3; personal news aggregator)"
TRACKING_PARAMS = {"utm_source", "utm_medium", "utm_campaign", "utm_term", "utm_content", "ref", "fbclid", "gclid"}


def utc_now() -> datetime:
    return datetime.now(timezone.utc)


def canonicalize_url(raw_url: str) -> str:
    raw_url = (raw_url or "").strip()
    if not raw_url:
        return ""
    parts = urlsplit(raw_url)
    query = [(k, v) for k, v in parse_qsl(parts.query) if k.lower() not in TRACKING_PARAMS]
    clean = urlunsplit((parts.scheme.lower(), parts.netloc.lower(), parts.path.rstrip("/"), urlencode(query), ""))
    return clean


def make_id(url: str) -> str:
    return hashlib.sha256(canonicalize_url(url).encode("utf-8")).hexdigest()[:16]


def strip_html(text: str) -> str:
    if not text:
        return ""
    soup = BeautifulSoup(text, "html.parser")
    cleaned = re.sub(r"\s+", " ", soup.get_text(" ")).strip()
    return cleaned


def parse_iso_or_rss_date(value: Any) -> datetime:
    if not value:
        return utc_now()
    if isinstance(value, str):
        try:
            dt = datetime.fromisoformat(value.replace("Z", "+00:00"))
            return dt.astimezone(timezone.utc) if dt.tzinfo else dt.replace(tzinfo=timezone.utc)
        except ValueError:
            pass
        try:
            dt = parsedate_to_datetime(value)
            return dt.astimezone(timezone.utc) if dt.tzinfo else dt.replace(tzinfo=timezone.utc)
        except (TypeError, ValueError):
            pass
    if isinstance(value, time.struct_time):
        return datetime(*value[:6], tzinfo=timezone.utc)
    return utc_now()


def tokenize_title(title: str) -> set[str]:
    stop = {"the", "a", "an", "to", "of", "in", "on", "for", "with", "and", "or", "is", "are", "at", "by", "from", "new", "how", "why", "its"}
    words = re.findall(r"[a-z0-9]{3,}", title.lower())
    return {w for w in words if w not in stop}


def jaccard_similarity(a: str, b: str) -> float:
    ta, tb = tokenize_title(a), tokenize_title(b)
    if not ta or not tb:
        return 0.0
    return len(ta & tb) / len(ta | tb)


def fetch_rss(client: httpx.Client, source: dict[str, Any], limit_per_source: int = 8) -> list[dict[str, Any]]:
    resp = client.get(source["url"], follow_redirects=True)
    resp.raise_for_status()
    parsed = feedparser.parse(resp.text)
    items: list[dict[str, Any]] = []
    for entry in parsed.entries[:limit_per_source]:
        url = canonicalize_url(entry.get("link", ""))
        title = strip_html(entry.get("title", ""))
        if not url or not title:
            continue
        snippet = strip_html(entry.get("summary") or entry.get("description") or "")[:1200]
        pub = parse_iso_or_rss_date(entry.get("published") or entry.get("updated") or entry.get("published_parsed"))
        items.append({
            "id": make_id(url),
            "title": title,
            "url": url,
            "source_name": source["name"],
            "source_category": source["category"],
            "published_at": pub.isoformat().replace("+00:00", "Z"),
            "snippet": snippet,
        })
    return items


def fetch_hn_algolia(client: httpx.Client, source: dict[str, Any], limit_per_source: int = 10) -> list[dict[str, Any]]:
    resp = client.get(source["url"], follow_redirects=True)
    resp.raise_for_status()
    data = resp.json()
    items: list[dict[str, Any]] = []
    for hit in data.get("hits", [])[:limit_per_source]:
        title = strip_html(hit.get("title", ""))
        url = canonicalize_url(hit.get("url") or f"https://news.ycombinator.com/item?id={hit.get('objectID')}")
        if not title or not url:
            continue
        pts = hit.get("points", 0)
        comments = hit.get("num_comments", 0)
        pub = parse_iso_or_rss_date(hit.get("created_at"))
        items.append({
            "id": make_id(url),
            "title": title,
            "url": url,
            "source_name": source["name"],
            "source_category": source["category"],
            "published_at": pub.isoformat().replace("+00:00", "Z"),
            "snippet": f"Hacker News front-page discussion with {pts} points and {comments} comments. Link: {url}",
        })
    return items


def fetch_hf_papers(client: httpx.Client, source: dict[str, Any], limit_per_source: int = 8) -> list[dict[str, Any]]:
    resp = client.get(source["url"], follow_redirects=True)
    resp.raise_for_status()
    papers = resp.json()
    items: list[dict[str, Any]] = []
    for entry in papers[:limit_per_source]:
        paper = entry.get("paper") or entry
        paper_id = paper.get("id", "")
        title = strip_html(paper.get("title", ""))
        if not paper_id or not title:
            continue
        url = canonicalize_url(f"https://huggingface.co/papers/{paper_id}")
        summary = strip_html(paper.get("summary", ""))[:1200]
        upvotes = entry.get("paper", {}).get("upvotes", entry.get("numComments", 0))
        pub = parse_iso_or_rss_date(paper.get("publishedAt"))
        items.append({
            "id": make_id(url),
            "title": title,
            "url": url,
            "source_name": source["name"],
            "source_category": source["category"],
            "published_at": pub.isoformat().replace("+00:00", "Z"),
            "snippet": f"Hugging Face Daily Paper (upvotes: {upvotes}). Abstract: {summary}",
        })
    return items


def fetch_github_trending(client: httpx.Client, source: dict[str, Any], limit_per_source: int = 6) -> list[dict[str, Any]]:
    resp = client.get(source["url"], follow_redirects=True)
    resp.raise_for_status()
    soup = BeautifulSoup(resp.text, "html.parser")
    items: list[dict[str, Any]] = []
    for row in soup.select("article.Box-row")[:limit_per_source]:
        link_el = row.select_one("h2 a")
        if not link_el:
            continue
        repo_path = link_el.get("href", "").strip()
        if not repo_path:
            continue
        repo_name = re.sub(r"\s+", "", repo_path.strip("/"))
        url = canonicalize_url(f"https://github.com{repo_path}")
        desc_el = row.select_one("p")
        desc = strip_html(desc_el.get_text(" ")) if desc_el else "Trending open-source repository on GitHub."
        lang_el = row.select_one('[itemprop="programmingLanguage"]')
        lang = lang_el.get_text(strip=True) if lang_el else "Code"
        stars_el = row.select_one("span.d-inline-block.float-sm-right")
        stars = strip_html(stars_el.get_text(" ")) if stars_el else ""
        items.append({
            "id": make_id(url),
            "title": f"GitHub Trending: {repo_name} ({lang})",
            "url": url,
            "source_name": source["name"],
            "source_category": source["category"],
            "published_at": utc_now().isoformat().replace("+00:00", "Z"),
            "snippet": f"{desc} Language: {lang}. {stars}".strip(),
        })
    return items


def fetch_meta_ai_blog(client: httpx.Client, source: dict[str, Any], limit_per_source: int = 5) -> list[dict[str, Any]]:
    resp = client.get(source["url"], follow_redirects=True)
    resp.raise_for_status()
    soup = BeautifulSoup(resp.text, "html.parser")
    seen: set[str] = set()
    items: list[dict[str, Any]] = []
    for anchor in soup.select("a[href*='/blog/']"):
        href = anchor.get("href", "").strip()
        if not href or href.rstrip("/").endswith("/blog"):
            continue
        full_url = canonicalize_url(href if href.startswith("http") else f"https://ai.meta.com{href}")
        if full_url in seen:
            continue
        title = strip_html(anchor.get_text(" "))
        if len(title) < 18 or len(title) > 160:
            continue
        seen.add(full_url)
        items.append({
            "id": make_id(full_url),
            "title": title,
            "url": full_url,
            "source_name": source["name"],
            "source_category": source["category"],
            "published_at": utc_now().isoformat().replace("+00:00", "Z"),
            "snippet": f"Meta AI Blog post: {title}",
        })
        if len(items) >= limit_per_source:
            break
    return items


def fetch_all_sources(sources: list[dict[str, Any]]) -> list[dict[str, Any]]:
    handlers = {
        "rss": fetch_rss,
        "hn_algolia": fetch_hn_algolia,
        "hf_papers": fetch_hf_papers,
        "github_trending": fetch_github_trending,
        "html_meta_ai": fetch_meta_ai_blog,
    }
    collected: list[dict[str, Any]] = []
    headers = {"User-Agent": USER_AGENT, "Accept": "application/rss+xml, application/xml, text/html, application/json;q=0.9, */*;q=0.8"}
    with httpx.Client(headers=headers, timeout=18.0) as client:
        for src in sources:
            if not src.get("enabled", True):
                continue
            handler = handlers.get(src.get("type", "rss"))
            if not handler:
                continue
            try:
                rows = handler(client, src)
                print(f"[fetch] {src['name']}: {len(rows)} items")
                collected.extend(rows)
            except Exception as exc:
                print(f"[warn] {src['name']} failed: {exc}", file=sys.stderr)
    return collected


def deduplicate_candidates(
    candidates: list[dict[str, Any]],
    existing_items: dict[str, dict[str, Any]],
) -> tuple[list[dict[str, Any]], int]:
    """Attach near-duplicate candidates to existing or earlier candidate items."""
    new_items: list[dict[str, Any]] = []
    merged_count = 0
    existing_list = list(existing_items.values())

    for cand in candidates:
        cid = cand["id"]
        if cid in existing_items:
            continue

        matched_existing = None
        for ex in existing_list:
            if jaccard_similarity(cand["title"], ex["title"]) >= 0.62:
                matched_existing = ex
                break
        if matched_existing is not None:
            cs = matched_existing.setdefault("cluster_sources", [])
            if all(s["url"] != cand["url"] for s in cs) and cand["url"] != matched_existing["url"]:
                cs.append({"source_name": cand["source_name"], "url": cand["url"]})
                merged_count += 1
            continue

        matched_new = None
        for ni in new_items:
            if ni["id"] == cid or jaccard_similarity(cand["title"], ni["title"]) >= 0.62:
                matched_new = ni
                break
        if matched_new is not None:
            cs = matched_new.setdefault("cluster_sources", [])
            if all(s["url"] != cand["url"] for s in cs) and cand["url"] != matched_new["url"]:
                cs.append({"source_name": cand["source_name"], "url": cand["url"]})
                merged_count += 1
            continue

        cand.setdefault("cluster_sources", [])
        new_items.append(cand)

    new_items.sort(key=lambda x: x["published_at"], reverse=True)
    return new_items, merged_count


def pack_embedding_b64(values: list[float]) -> str:
    vec = values[:EMBED_DIM]
    if len(vec) < EMBED_DIM:
        vec = vec + [0.0] * (EMBED_DIM - len(vec))
    norm = math.sqrt(sum(v * v for v in vec)) or 1.0
    normalized = [v / norm for v in vec]
    raw = struct.pack(f"<{EMBED_DIM}f", *normalized)
    return base64.b64encode(raw).decode("ascii")


def dry_run_enrich(items: list[dict[str, Any]]) -> tuple[list[dict[str, Any]], dict[str, str]]:
    enriched: list[dict[str, Any]] = []
    for item in items:
        snippet = item.get("snippet") or item["title"]
        sentences = [s.strip() for s in re.split(r"(?<=[.!?])\s+", snippet) if s.strip()]
        b1 = (sentences[0] if sentences else item["title"])[:160]
        b2 = (sentences[1] if len(sentences) > 1 else f"Published by {item['source_name']} under {item['source_category']}.")[:160]
        b3 = "Dry-run placeholder bullet; configure GEMINI_API_KEY in GitHub Secrets for live AI summaries."
        tag_map = {"portal": "Business", "lab": "LLM", "community": "Tools", "research": "Research"}
        enriched.append({
            "id": item["id"],
            "title": item["title"],
            "url": item["url"],
            "source_name": item["source_name"],
            "source_category": item["source_category"],
            "published_at": item["published_at"],
            "summary_bullets": [b1, b2, b3],
            "tags": [tag_map.get(item["source_category"], "LLM")],
            "importance_score": 7,
            "cluster_sources": item.get("cluster_sources", []),
            "has_embedding": False,
        })
    return enriched, {}


def gemini_enrich(
    items: list[dict[str, Any]],
    existing_items: dict[str, dict[str, Any]],
    api_key: str,
    text_model: str,
    embed_model: str,
) -> tuple[list[dict[str, Any]], dict[str, str]]:
    from google import genai
    from google.genai import types

    client = genai.Client(api_key=api_key)
    recent_titles = [
        {"id": it["id"], "title": it["title"]}
        for it in sorted(existing_items.values(), key=lambda x: x["published_at"], reverse=True)[:40]
    ]

    payload_items = [
        {
            "id": it["id"],
            "source": it["source_name"],
            "category": it["source_category"],
            "title": it["title"],
            "snippet": it.get("snippet", "")[:800],
        }
        for it in items
    ]

    prompt = f"""You are a senior AI & Tech editor for the Puls3 mobile news app (clean text-first, English).
For each article in NEW_ARTICLES, produce:
1. "id": exact id from input.
2. "summary_bullets": array of EXACTLY 3 crisp English bullet strings (max ~22 words each, no leading bullet characters):
   - Bullet 1: Core announcement or news.
   - Bullet 2: Why it matters technically or strategically.
   - Bullet 3: Key number, model size, pricing, benchmark, date, or practical impact.
3. "tags": array of 1 to 3 tags chosen STRICTLY from: {json.dumps(ALLOWED_TAGS)}.
4. "importance_score": integer 1 to 10 (9-10 ONLY for truly major industry-shifting breakthroughs, flagship model launches, or critical zero-days; most stories are 4-7).
5. "duplicate_of_id": if the article covers the exact same news event as an article in RECENT_EXISTING or an earlier entry in NEW_ARTICLES, return that canonical id; otherwise return null.

Return ONLY valid JSON: {{"results": [ ... ]}}

RECENT_EXISTING:
{json.dumps(recent_titles, ensure_ascii=False)}

NEW_ARTICLES:
{json.dumps(payload_items, ensure_ascii=False)}
"""

    response = client.models.generate_content(
        model=text_model,
        contents=prompt,
        config=types.GenerateContentConfig(
            response_mime_type="application/json",
            temperature=0.2,
        ),
    )

    raw_text = response.text or "{}"
    parsed = json.loads(raw_text)
    by_id = {r["id"]: r for r in parsed.get("results", []) if isinstance(r, dict) and "id" in r}

    new_enriched: list[dict[str, Any]] = []
    new_lookup: dict[str, dict[str, Any]] = {}
    embed_inputs: list[tuple[str, str]] = []

    for item in items:
        ai = by_id.get(item["id"])
        if not ai:
            continue

        dup_id = ai.get("duplicate_of_id")
        if dup_id and dup_id != item["id"]:
            target = existing_items.get(dup_id) or new_lookup.get(dup_id)
            if target is not None:
                cs = target.setdefault("cluster_sources", [])
                if all(s["url"] != item["url"] for s in cs) and item["url"] != target["url"]:
                    cs.append({"source_name": item["source_name"], "url": item["url"]})
                continue

        bullets = [str(b).strip().lstrip("•-* ").strip() for b in ai.get("summary_bullets", []) if str(b).strip()]
        while len(bullets) < 3:
            bullets.append(item["title"] if len(bullets) == 0 else f"Reported by {item['source_name']}.")
        bullets = bullets[:3]

        tags = [t for t in ai.get("tags", []) if t in ALLOWED_TAGS][:3] or ["LLM"]
        try:
            score = max(1, min(10, int(ai.get("importance_score", 5))))
        except (TypeError, ValueError):
            score = 5

        record = {
            "id": item["id"],
            "title": item["title"],
            "url": item["url"],
            "source_name": item["source_name"],
            "source_category": item["source_category"],
            "published_at": item["published_at"],
            "summary_bullets": bullets,
            "tags": tags,
            "importance_score": score,
            "cluster_sources": item.get("cluster_sources", []),
            "has_embedding": False,
        }
        new_enriched.append(record)
        new_lookup[item["id"]] = record
        embed_inputs.append((item["id"], f"{item['title']}\n{' '.join(bullets)}\nTags: {', '.join(tags)}"))

    new_embeddings: dict[str, str] = {}
    if embed_inputs:
        try:
            texts = [t for _, t in embed_inputs]
            emb_res = client.models.embed_content(
                model=embed_model,
                contents=texts,
                config=types.EmbedContentConfig(
                    task_type="RETRIEVAL_DOCUMENT",
                    output_dimensionality=EMBED_DIM,
                ),
            )
            vectors = emb_res.embeddings or []
            for (aid, _), emb in zip(embed_inputs, vectors):
                vals = list(emb.values or [])
                if vals:
                    new_embeddings[aid] = pack_embedding_b64(vals)
                    new_lookup[aid]["has_embedding"] = True
        except Exception as exc:
            print(f"[warn] embedding step failed (feed still saved): {exc}", file=sys.stderr)

    return new_enriched, new_embeddings


def load_existing(output_dir: Path) -> tuple[dict[str, dict[str, Any]], dict[str, str]]:
    feed_path = output_dir / "feed.json"
    emb_path = output_dir / "embeddings.json"
    existing_items: dict[str, dict[str, Any]] = {}
    existing_embs: dict[str, str] = {}

    if feed_path.exists():
        try:
            data = json.loads(feed_path.read_text(encoding="utf-8"))
            for item in data.get("items", []):
                if isinstance(item, dict) and "id" in item:
                    existing_items[item["id"]] = item
        except Exception as exc:
            print(f"[warn] could not load existing feed.json: {exc}", file=sys.stderr)

    if emb_path.exists():
        try:
            data = json.loads(emb_path.read_text(encoding="utf-8"))
            existing_embs = data.get("vectors", {})
        except Exception as exc:
            print(f"[warn] could not load existing embeddings.json: {exc}", file=sys.stderr)

    return existing_items, existing_embs


def main() -> int:
    parser = argparse.ArgumentParser(description="Puls3 AI & Tech news cloud pipeline")
    parser.add_argument("--sources", default="pipeline/sources.json", help="Path to sources.json")
    parser.add_argument("--output-dir", default="out", help="Directory for feed.json and embeddings.json")
    parser.add_argument("--limit", type=int, default=DEFAULT_MAX_NEW, help="Max new articles summarized per run")
    parser.add_argument("--dry-run", action="store_true", help="Skip Gemini API calls and emit placeholder summaries")
    args = parser.parse_args()

    sources_path = Path(args.sources)
    output_dir = Path(args.output_dir)
    output_dir.mkdir(parents=True, exist_ok=True)

    sources = json.loads(sources_path.read_text(encoding="utf-8")).get("sources", [])
    existing_items, existing_embs = load_existing(output_dir)

    candidates = fetch_all_sources(sources)
    new_candidates, pre_merged = deduplicate_candidates(candidates, existing_items)
    batch = new_candidates[: max(0, args.limit)]
    print(f"[dedup] {len(candidates)} fetched -> {len(new_candidates)} unique new ({pre_merged} merged), processing {len(batch)}")

    api_key = os.getenv("GEMINI_API_KEY", "").strip()
    text_model = os.getenv("GEMINI_MODEL", "gemini-3.5-flash-lite").strip()
    embed_model = os.getenv("GEMINI_EMBED_MODEL", "gemini-embedding-001").strip()

    new_enriched: list[dict[str, Any]] = []
    new_embs: dict[str, str] = {}
    if batch:
        if args.dry_run:
            new_enriched, new_embs = dry_run_enrich(batch)
        else:
            if not api_key:
                print("[error] GEMINI_API_KEY is not set (use --dry-run for local testing).", file=sys.stderr)
                return 1
            new_enriched, new_embs = gemini_enrich(batch, existing_items, api_key, text_model, embed_model)

    for item in new_enriched:
        existing_items[item["id"]] = item
    existing_embs.update(new_embs)

    cutoff = utc_now() - timedelta(days=RETENTION_DAYS)
    retained_items = [
        item for item in existing_items.values()
        if parse_iso_or_rss_date(item.get("published_at")) >= cutoff
    ]
    retained_items.sort(key=lambda x: x.get("published_at", ""), reverse=True)
    retained_ids = {item["id"] for item in retained_items}
    retained_embs = {aid: vec for aid, vec in existing_embs.items() if aid in retained_ids}

    generated_at = utc_now().isoformat().replace("+00:00", "Z")
    feed_payload = {
        "generated_at": generated_at,
        "version": 1,
        "retention_days": RETENTION_DAYS,
        "article_count": len(retained_items),
        "items": retained_items,
    }
    emb_payload = {
        "generated_at": generated_at,
        "model": embed_model,
        "dimensions": EMBED_DIM,
        "encoding": "float32_le_base64",
        "vectors": retained_embs,
    }

    (output_dir / "feed.json").write_text(json.dumps(feed_payload, ensure_ascii=False, indent=2), encoding="utf-8")
    (output_dir / "embeddings.json").write_text(json.dumps(emb_payload, ensure_ascii=False), encoding="utf-8")

    # Simple landing page for GitHub Pages root so visiting the URL looks tidy
    (output_dir / "index.html").write_text(
        f"""<!doctype html><html><head><meta charset="utf-8"><title>Puls3 Cloud Feed</title></head>
<body style="font-family:system-ui,sans-serif;max-width:600px;margin:48px auto;padding:0 16px;">
<h1>Puls3 Cloud Feed</h1>
<p>Last generated: <code>{generated_at}</code> · Articles: <strong>{len(retained_items)}</strong></p>
<ul><li><a href="feed.json">feed.json</a></li><li><a href="embeddings.json">embeddings.json</a></li></ul>
</body></html>""",
        encoding="utf-8",
    )

    print(f"[done] saved {len(retained_items)} articles and {len(retained_embs)} embeddings to {output_dir}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
