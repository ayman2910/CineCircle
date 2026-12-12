# CineCircle — Planned Improvements & TMDB Metadata Roadmap (Ayman & Obdhi)

Actionable backlog for upgrading already-completed features (**F02, F03, F04, F06, F07, F10, F15, F16**) using the metadata introduced in F20 plus zero-extra-call TMDB fields. Built for later sprint execution while respecting `AGENTS.md` file ownership.

---

## 1. Metadata Already Live (After Running `f20_challenges.sql` + `Sync Enriched Metadata`)

No new schema changes needed to start using these across existing features:

| Column | Table | Contents |
| :--- | :--- | :--- |
| `genre` (upgraded) | `media_items` | Up to **3 canonical comma-separated genres** (`Anime` auto-tagged for Japanese animation; compound TV genres split cleanly) |
| `country` (normalized) | `media_items` | Canonical names (`USA`, `UK`, `Bangladesh`, `India`, `Japan`, `South Korea`, etc.) |
| `original_language` | `media_items` | Lowercase ISO-639-1 (`bn`, `en`, `ja`, `ko`, `hi`, `fr`, `es`, `fa`) |
| `director` | `media_items` | Movie directors (up to 2) or TV show creators (`created_by`) |
| `completed_at`, `updated_at` | `episode_progress` | Exact completion & last-activity timestamps maintained by F07 `EpisodeRepository` |

---

## 2. Complete Next-Wave TMDB Metadata — "Sync Once, Never Backfill Again" (0 Extra HTTP Calls)

TMDB API v3 `append_to_response` supports up to **20** sub-resources in a **single HTTP request**. Using **5** sub-resources per title costs **zero extra TMDB API calls**:
- **Movies:** `/movie/{id}?append_to_response=watch/providers,credits,release_dates,keywords,videos`
- **TV Series:** `/tv/{id}?append_to_response=watch/providers,credits,content_ratings,keywords,videos`

### Verified Field Matrix (Movie vs. TV JSON Paths)

| New Column on `media_items` | Movie JSON Path | TV JSON Path | Features Upgraded |
| :--- | :--- | :--- | :--- |
| `tmdb_rating DOUBLE PRECISION` | `vote_average` (base) | `vote_average` (base) | **F03 & F04** (eliminates monotonous neutral scores), **F02** (TMDB rating sort) |
| `tmdb_vote_count INT` | `vote_count` (base) | `vote_count` (base) | **F03 & F04** (Bayesian confidence prior; hidden-gem vs. crowd-pleaser signal) |
| `popularity DOUBLE PRECISION` | `popularity` (base) | `popularity` (base) | **F03 & F04** (natural tie-breaker so classics/trending beat obscure filler) |
| `top_cast VARCHAR(255)` | `credits.cast[0..3].name` | `credits.cast[0..3].name` | **F03** (actor affinity), **F10** (Top Actor of the Year), **F02/F04/F06/F16** (cast search) |
| `certification VARCHAR(20)` | `release_dates.results[US→IN→GB].release_dates[].certification` | `content_ratings.results[US→IN→GB].rating` | **F15 & F03** (replaces fragile `Animation` family-safe guess with real `G`/`PG`/`PG-13`/`R`/`TV-MA` ratings) |
| `keywords VARCHAR(255)` | `keywords.keywords[0..7].name` *(note key!)* | `keywords.results[0..7].name` *(note key!)* | **F03** (real thematic multi-mood matching like `heist`, `time travel`, `plot twist`, `slow burn` without polluting curated `vibe_tags`) |
| `backdrop_path VARCHAR(255)` | `backdrop_path` (base) | `backdrop_path` (base) | **F02, F03, F06, F07, F15, F16** (cinematic 16:9 widescreen hero banners via `/t/p/w1280` behind dark obsidian scrim) |
| `tagline VARCHAR(255)` | `tagline` (base) | `tagline` (base) | **F03** (punchy pick hook instead of truncated synopsis), **F02/F06/F15** detail headers |
| `trailer_key VARCHAR(32)` | `videos.results[]` (`site=YouTube`, `type=Trailer`, prefer `official=true`) | Same | **F03, F04, F02, F20** (1-click `"Watch Trailer"` button while deciding what to watch tonight) |
| `collection_name VARCHAR(150)` | `belongs_to_collection.name` (base) | `NULL` | **F03** (warns `"Part of The Dark Knight Collection"`), **F05** (franchise suggestions), **F20** (trilogy challenges) |
| `series_status VARCHAR(30)` | `NULL` | `status` (base: `Ended`, `Returning Series`, `Miniseries`) | **F03 & F07** (`"Completed Run / Miniseries"` filter & badge) |
| `season_count INT` | `NULL` | `number_of_seasons` (base) | **F03 & F07** (commitment indicator before syncing episodes) |
| `episode_count INT` | `NULL` | `number_of_episodes` (base) | **F03** (`"Weekend Miniseries <= 10 eps"` vs 100-ep show), **F07** (total count pre-sync) |

**Intentionally Skipped (Not Worth Storing):** `budget`/`revenue` (mostly `0` or inaccurate for streaming/Bangladeshi/indie titles), `production_companies`, `homepage`, `imdb_id`, full 50-person cast lists, and TMDB `recommendations`/`similar` sub-endpoints (point to uncached TMDB IDs; local similarity via genres + keywords + director + cast is faster and always in-catalog).

### Proposed Additive Migration (`ALTER TABLE media_items`)
```sql
ALTER TABLE media_items
    ADD COLUMN IF NOT EXISTS tmdb_rating     DOUBLE PRECISION,
    ADD COLUMN IF NOT EXISTS tmdb_vote_count INT,
    ADD COLUMN IF NOT EXISTS popularity      DOUBLE PRECISION,
    ADD COLUMN IF NOT EXISTS top_cast        VARCHAR(255),
    ADD COLUMN IF NOT EXISTS certification   VARCHAR(20),
    ADD COLUMN IF NOT EXISTS keywords        VARCHAR(255),
    ADD COLUMN IF NOT EXISTS backdrop_path   VARCHAR(255),
    ADD COLUMN IF NOT EXISTS tagline         VARCHAR(255),
    ADD COLUMN IF NOT EXISTS trailer_key     VARCHAR(32),
    ADD COLUMN IF NOT EXISTS collection_name VARCHAR(150),
    ADD COLUMN IF NOT EXISTS series_status   VARCHAR(30),
    ADD COLUMN IF NOT EXISTS season_count    INT,
    ADD COLUMN IF NOT EXISTS episode_count   INT;
```
- Extend `MediaItem.java` with nullable getters/setters and extend `TmdbCatalogController` `POST /tmdb/sync-metadata` (`UNNEST` batch update) to backfill rows where `tmdb_rating IS NULL` in **one single pass** for the whole project.

---

## 3. Ayman's Feature Upgrades (Priority Order)

### Priority 1 — F03: "What Should I Watch Tonight?" (`/tonights-pick`)
**Root Cause of Current Dissatisfaction:**
1. Only one mood/genre pill can be selected at a time (`?mood=...`).
2. Because 95%+ of the 350–500 cached catalog has `0` Circle reviews, every matching unwatched Netflix title receives identical constants (`mood 30 + owned platform 25 + single bestMatch genre + flat 0.62 neutral community = 90%` across dozens of totally different titles).

**Planned Fixes (`RecommendationService`, `RecommendRepository`, `RecommendController`, `recommender/index.html`):**
- **Multi-Select Discovery Filters:** Replace single `mood` radio with multi-select chips for `moods` + `genres`, plus optional `language` (*Any / Bangla / English / Korean / Japanese / Hindi*) and `era` (*Classic <= 1999 / 2000s–2010s / Recent 2020+*), plus optional `"Finished Series Only"` toggle when `mediaType != MOVIE`.
- **Overlap-Ratio Mood Scoring (instead of binary `1.0 / 0.0`):** Score `matchedSelected / totalSelected` with a combo bonus when a title satisfies *every* chosen filter (e.g., `Thriller` + `Smart Plot` + `Bangla`).
- **Continuous, Non-Monotonous 0–100% Scoring Formula:**
  - **Quality (`20 pts`):** Bayesian blend of Circle rating (dominates once peers review) + `tmdb_rating` weighted by `tmdb_vote_count` prior when Circle count is `0` — replaces the flat `0.62` neutral constant.
  - **Multi-Dimensional Personal Taste (`25 pts`):** Weighted blend across **all 2–3 genres** (instead of `max` of 1 genre) + **Director affinity** (`director`, e.g., *"Directed by Nolan — you avg 9.3/10"*) + **Actor affinity** (`top_cast`) + **Language affinity** (`original_language`).
  - **Runtime Fit Curve (`0–4 pts`):** Mild preference for titles fitting comfortably inside `maxRuntime` rather than treating 65m and 119m identically.
  - **Active F20 Challenge Synergy (`+5 pts`):** Read-only check via `ChallengeRepository` surfacing `"Advances Winter Bingo (Square B2)"` alongside the existing `+6 pts` Watchlist bonus.

### Priority 2 — F04: Smart Watchlist & Priority Queue (`/watchlist`)
**Root Cause of Slight Monotony:** Unreviewed newly added Netflix items tie at `20.0 (neutral rating) + 0 (buzz) + 30 (owned) + 15 (freshness) = 65.0`.

**Planned Fixes (`WatchlistPriorityService`, `WatchlistRepository`, `watchlist/index.html`):**
- **TMDB Quality Prior (`10–26 pts`):** Replace the flat `20.0` unrated baseline with a Bayesian `tmdb_rating` curve when `circleReviewerCount == 0` (Circle peer ratings still unlock the full `40 pts` ceiling).
- **Personal Taste & Active Challenge Tie-Breaker (`0–8 pts`):** Slight boost + reason pill for queued titles that qualify for an active F20 seasonal challenge or match a high-affinity director/genre.
- **Richer Inline Queue Search (`q`):** Search `director`, `original_language`, and `top_cast` alongside title/genre/platform.

### Priority 3 — F07: Episode Tracker (`/episodes`) & F16: Discussions (`/discussions`)
- **F07 (`EpisodeService`, `episodes/*.html`):**
  - Surface `episode_progress.completed_at` (`"Finished Dec 10"`) and `updated_at` (`"Last logged 3d ago"` + stale `WATCHING` nudge after 30+ idle days).
  - Display `director` (Show Creator), `original_language`, and `"Completed Run / Miniseries"` badge (`series_status`).
- **F16 (`DiscussionRepository`, `SpoilerGuardService`):**
  - Extend hub search (`q`) to match `director`, `original_language`, and `top_cast`.

---

## 4. Obdhi's Feature Upgrades (Coordinate With Obdhi — Do Not Edit Her Files Directly)

| Feature | Zero-Code Win (Already Live) | High-Impact Upgrades Using New Metadata |
| :--- | :--- | :--- |
| **F10 — Watch-Wrapped (`/watch-wrapped`)** | `WatchWrappedRepository` already splits `media_items.genre` on commas — running `Sync Enriched Metadata` immediately improves genre mix accuracy | Add **Top Director & Top Actor of the Year** (`director`, `top_cast`), **Language Breakdown / Subtitles-On %** (`original_language`), and a compact **"Seasonal Badges & Milestones Earned"** strip from `user_challenges` + `user_milestones` |
| **F15 — Family Advisories (`/advisories`)** | — | Replace the unvoted `TMDB Estimate` (`Animation` genre guess that falsely flags adult anime) with official **`certification`** (`G`/`PG`/`TV-PG` vs `R`/`TV-MA`), plus add a **Language** filter for family movie nights |
| **F02 — Where to Watch (`/platforms`)** | Multi-genre `ILIKE` search works better immediately | Add a **Language filter** (`Bangla`, `Hindi`, `English`, `Japanese`, `Korean`), show `director`/`top_cast` on detail pages, and add a **TMDB Rating sort** |
| **F06 — Ratings & Reviews (`/reviews`)** | Multi-genre search improves immediately | Display `director`, `top_cast`, and `original_language` in `/reviews/media/{id}` headers, allow searching `/reviews` by director/actor, and optionally show a read-only `"Counts toward: ..."` F20 challenge chip after logging |

---

## 5. Recommended Implementation Sequence (When Ready)

1. Run additive `ALTER TABLE media_items` migration (Neon + `schema.sql`), add nullable fields to `MediaItem.java`, and update `TmdbService` + `TmdbCatalogRepository` (`sync-metadata`).
2. Run **Sync Enriched Metadata** once on `/tmdb/search` (~1–2 min for 350 titles due to TMDB pacing).
3. Upgrade **F03** (multi-select UI + non-monotonous scoring) and **F04** (quality prior + challenge tie-breaker + search).
4. Polish **F07** timestamps/status badges and **F16** search, then hand off Section 4 to Obdhi for F10/F15/F02/F06.
