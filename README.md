# Puls3

**AI & Tech news at a glance** — 3 bullet points first, deep dive when you want.
Built as a personal Android app (Kotlin, Jetpack Compose, Material 3 Dynamic Color, Jetpack Glance widget, Room DB) paired with a free **GitHub Actions** cloud pipeline powered by the **Google Gemini API**.

## Architecture

- **Cloud pipeline (`pipeline/` + `update-feed.yml`)**: Runs 3× daily (`06:00`, `13:00`, `20:00` WIB). Fetches ~18 curated AI & tech sources, deduplicates stories, summarizes up to 30 new articles per run into 3 concise English bullet points, assigns topic tags & importance score (`1–10`), generates 256-dim Gemini embeddings, retains 30 days of archive, and publishes static `feed.json` + `embeddings.json` to GitHub Pages (`gh-pages`).
- **Android app (`android/` + `build-apk.yml`)**: Clean text-first UI for Galaxy S25 (`Feed`, `Search`, `Saved`, `Settings`). Supports:
  - Offline bookmarks (permanent in Room DB)
  - AI-deduplicated story clusters (`Also covered by N sources`)
  - Semantic AI vector search (when optional Gemini API key is set in Settings) with automatic local FTS4 keyword fallback
  - Hybrid Custom RSS (fetched & summarized on-device when optional Gemini API key is set)
  - Chrome Custom Tabs reader & Share sheet
  - Jetpack Glance Home Screen Widget (3–5 headlines, resizable)
  - Breaking News local notifications (`importance_score > 8`, default scores `9–10`) with Quiet Hours (`22:00–06:30 WIB`)

## Quick Setup (100% Pure Phone)

1. Push this repo as a **public** GitHub repository named `puls3`.
2. In GitHub **Settings → Secrets and variables → Actions**, add:
   - `GEMINI_API_KEY` — your free API key from [Google AI Studio](https://aistudio.google.com/).
3. In GitHub **Settings → Pages**, set Source to **Deploy from a branch** → `gh-pages` / `(root)`.
4. Run the **Update Feed** workflow manually once (or wait for `06:00 / 13:00 / 20:00 WIB`).
5. Run the **Build APK** workflow (or push to `main`), then download `Puls3.apk` from **Actions → Artifacts** (or **Releases**) directly on your Galaxy S25 and install it.
6. Inside **Puls3 → Settings**, verify the **Cloud Feed URL** matches `https://<your-github-username>.github.io/puls3/feed.json`.
   *(Optional)* Add your own Gemini API key in Settings to unlock live Semantic AI Search queries and Hybrid Custom RSS summaries.

## Local Pipeline Dry Run

```bash
pip install -r pipeline/requirements.txt
python3 pipeline/fetch_and_summarize.py --dry-run --limit 10 --output-dir /tmp/puls3-out
```
