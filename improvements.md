# CineCircle — Planned Improvements & TMDB Metadata Roadmap (Ayman & Obdhi)

Actionable backlog for upgrading already-completed features (**F02, F03, F04, F06, F07, F10, F15, F16**) and powering **F17 (Community Spoiler Shield & Trust Center)** using the metadata introduced in F20 plus zero-extra-call TMDB fields. Built for unified execution so one single TMDB backfill powers F17 and every planned upgrade together.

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
| `release_date DATE` | `release_date` (base `YYYY-MM-DD`) | `first_air_date` (base `YYYY-MM-DD`) | **F17** (*Premiere High-Alert Shield* for recent releases `<= 60d`), **F02 & F03** (*"New This Month"* badge & recency sort) |
| `last_air_date DATE` | `NULL` | `last_air_date` (base `YYYY-MM-DD`) | **F17** (*Airing-Now High-Alert Shield* for multi-year series airing new episodes `<= 45d`), **F07** (latest aired indicator) |
| `top_characters VARCHAR(300)` | `credits.cast[0..5].character` *(cleaned)* | `credits.cast[0..5].character` *(cleaned)* | **F17** (*Smart Spoiler-Risk Radar* matching character names + fate/twist phrases in untagged reviews & `Spoiler-Free` rooms) |
| `tmdb_rating DOUBLE PRECISION` | `vote_average` (base) | `vote_average` (base) | **F03 & F04** (eliminates monotonous neutral scores), **F02** (TMDB rating sort) |
| `tmdb_vote_count INT` | `vote_count` (base) | `vote_count` (base) | **F03 & F04** (Bayesian confidence prior; hidden-gem vs. crowd-pleaser signal) |
| `popularity DOUBLE PRECISION` | `popularity` (base) | `popularity` (base) | **F03 & F04** (natural tie-breaker so classics/trending beat obscure filler), **F17** (High-Alert spotlight sorting) |
| `top_cast VARCHAR(255)` | `credits.cast[0..3].name` | `credits.cast[0..3].name` | **F03** (actor affinity), **F10** (Top Actor of the Year), **F02/F04/F06/F16** (cast search) |
| `certification VARCHAR(20)` | `release_dates.results[US→IN→GB].release_dates[].certification` | `content_ratings.results[US→IN→GB].rating` | **F15 & F03** (replaces fragile `Animation` family-safe guess with real `G`/`PG`/`PG-13`/`R`/`TV-MA` ratings) |
| `keywords VARCHAR(255)` | `keywords.keywords[0..7].name` *(note key!)* | `keywords.results[0..7].name` *(note key!)* | **F03** (thematic multi-mood matching like `heist`, `time travel`, `slow burn`), **F17** (plot-twist keyword context for *Spoiler-Risk Radar*) |
| `backdrop_path VARCHAR(255)` | `backdrop_path` (base) | `backdrop_path` (base) | **F02, F03, F06, F07, F15, F16, F17** (cinematic 16:9 widescreen hero banners via `/t/p/w1280` behind dark obsidian scrim) |
| `tagline VARCHAR(255)` | `tagline` (base) | `tagline` (base) | **F03** (punchy pick hook instead of truncated synopsis), **F02/F06/F15** detail headers |
| `trailer_key VARCHAR(32)` | `videos.results[]` (`site=YouTube`, `type=Trailer`, prefer `official=true`) | Same | **F03, F04, F02, F20** (1-click `"Watch Trailer"` button while deciding what to watch tonight) |
| `collection_name VARCHAR(150)` | `belongs_to_collection.name` (base) | `NULL` | **F03** (warns `"Part of The Dark Knight Collection"`), **F05** (franchise suggestions), **F20** (trilogy challenges) |
| `series_status VARCHAR(30)` | `NULL` | `status` (base: `Ended`, `Returning Series`, `Miniseries`) | **F17** (`Returning Series` High-Alert spoiler sensitivity), **F03 & F07** (`"Completed Run / Miniseries"` filter & badge) |
| `season_count INT` | `NULL` | `number_of_seasons` (base) | **F03 & F07** (commitment indicator before syncing episodes) |
| `episode_count INT` | `NULL` | `number_of_episodes` (base) | **F03** (`"Weekend Miniseries <= 10 eps"` vs 100-ep show), **F07** (total count pre-sync) |

**Intentionally Skipped (Not Worth Storing):** `budget`/`revenue` (mostly `0` or inaccurate for streaming/Bangladeshi/indie titles), `production_companies`, `homepage`, `imdb_id`, full 50-person cast lists, and TMDB `recommendations`/`similar` sub-endpoints (point to uncached TMDB IDs; local similarity via genres + keywords + director + cast is faster and always in-catalog).

### Proposed Additive Migration (`ALTER TABLE media_items` — Bundled With F17 Rollout)
```sql
ALTER TABLE media_items
    ADD COLUMN IF NOT EXISTS release_date        DATE,
    ADD COLUMN IF NOT EXISTS last_air_date       DATE,
    ADD COLUMN IF NOT EXISTS top_characters      VARCHAR(300),
    ADD COLUMN IF NOT EXISTS tmdb_rating         DOUBLE PRECISION,
    ADD COLUMN IF NOT EXISTS tmdb_vote_count     INT,
    ADD COLUMN IF NOT EXISTS popularity          DOUBLE PRECISION,
    ADD COLUMN IF NOT EXISTS top_cast            VARCHAR(255),
    ADD COLUMN IF NOT EXISTS certification       VARCHAR(20),
    ADD COLUMN IF NOT EXISTS keywords            VARCHAR(255),
    ADD COLUMN IF NOT EXISTS backdrop_path       VARCHAR(255),
    ADD COLUMN IF NOT EXISTS tagline             VARCHAR(255),
    ADD COLUMN IF NOT EXISTS trailer_key         VARCHAR(32),
    ADD COLUMN IF NOT EXISTS collection_name     VARCHAR(150),
    ADD COLUMN IF NOT EXISTS series_status       VARCHAR(30),
    ADD COLUMN IF NOT EXISTS season_count        INT,
    ADD COLUMN IF NOT EXISTS episode_count       INT,
    ADD COLUMN IF NOT EXISTS spoiler_alert_mode  VARCHAR(20) NOT NULL DEFAULT 'AUTO',
    ADD COLUMN IF NOT EXISTS spoiler_alert_until DATE;
```
- Extend `MediaItem.java` with nullable getters/setters and extend `TmdbCatalogController` `POST /tmdb/sync-metadata` (`UNNEST` batch update) to backfill rows where `tmdb_rating IS NULL OR top_characters IS NULL` in **one single pass** for the whole project (powering F17 immediately while pre-populating every column needed by F02, F03, F04, F06, F07, F10, F15, and F16).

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
- **F16 (`DiscussionRepository`, `SpoilerGuardService`, `discussions/thread.html`):**
  - Extend hub search (`q`) to match `director`, `original_language`, and `top_cast`.
  - Integrate with **F17 (`SpoilerModerationService`)**: surface inline 1-tap `Report Spoiler` actions (with suggested checkpoint picker), filter `moderation_status = 'MOD_HIDDEN'` posts from threads/counts while preserving `spoiler_reports` audit rows, apply pre-post *Smart Spoiler-Risk Radar* nudges on `S00E00` posts, and pre-shield untagged `S00E00` posts from Probation-tier (`trust_score < 40`) accounts.

---

## 4. Obdhi's Feature Upgrades & F17 Integration

| Feature | Zero-Code Win (Already Live) | High-Impact Upgrades Using New Metadata & F17 |
| :--- | :--- | :--- |
| **F17 — Spoiler Shield & Trust Center (`/spoiler-shield`, `/moderation`)** | — | **New full-scope feature:** App-wide spoiler defense across `discussion_posts`, `reviews`, and `episode_reviews`; *Premiere & Airing-Now High-Alert Shield* (`release_date <= 60d`, `last_air_date <= 45d`, `series_status = 'Returning Series'`, or Mod pin -> `2.0` weight auto-quarantine); *Smart Spoiler-Risk Radar* (`top_characters` + `keywords` + fate/twist lexicon -> gentle pre-post author nudge & Mod clue chips); 4-tier Trust Score (`0..150`, `2.0x` Sentinel weight, low-trust untagged pre-shielding, clean-post recovery, `trust_events` ledger); Member *Quick-Fix* inbox + 3-verdict Moderator Triage Desk (`Move/Lock`, `Remove/Redact`, `Dismiss` / `Flag Abusive`) |
| **F06 — Ratings & Reviews (`/reviews`)** | Multi-genre search improves immediately | Add **Review Spoiler Shield** (`contains_spoilers` toggle auto-masked for unwatched viewers while keeping numeric 1–10 scores open + inline `Report Untagged Spoiler` + text-only redaction preserving Watch Diary/Wrapped/Challenge logs); display `director`, `top_cast`, and `original_language` in `/reviews/media/{id}` headers, allow searching `/reviews` by director/actor, and optionally show `"Counts toward: ..."` F20 challenge chips *(Note for F13 Friend Feed: mask `reviews.review_text` whenever `contains_spoilers = TRUE` or `is_quarantined = TRUE`)* |
| **F10 — Watch-Wrapped (`/watch-wrapped`)** | `WatchWrappedRepository` already splits `media_items.genre` on commas — running `Sync Enriched Metadata` immediately improves genre mix accuracy | Add **Top Director & Top Actor of the Year** (`director`, `top_cast`), **Language Breakdown / Subtitles-On %** (`original_language`), and a compact **"Seasonal Badges, Milestones & Trust Standing"** strip from `user_challenges`, `user_milestones`, and `users.trust_score` |
| **F15 — Family Advisories (`/advisories`)** | — | Replace the unvoted `TMDB Estimate` (`Animation` genre guess that falsely flags adult anime) with official **`certification`** (`G`/`PG`/`TV-PG` vs `R`/`TV-MA`), plus add a **Language** filter for family movie nights |
| **F02 — Where to Watch (`/platforms`)** | Multi-genre `ILIKE` search works better immediately | Add a **Language filter** (`Bangla`, `Hindi`, `English`, `Japanese`, `Korean`), show `director`/`top_cast` and *"New Release"* (`release_date`) badges on detail pages, and add a **TMDB Rating sort** |

---

## 5. Recommended Implementation Sequence (Unified Rollout)

1. **Unified TMDB Metadata Migration & Sync (Shipped with F17 Phase 1):** Run the 18-column additive `ALTER TABLE media_items` migration (Neon + `schema.sql`), extend `MediaItem.java`, and upgrade `TmdbService` + `TmdbCatalogRepository` (`POST /tmdb/sync-metadata` & `POST /tmdb/import`) so **one single ~1–2 min `Sync Enriched Metadata` run** populates `release_date`, `last_air_date`, `top_characters`, `keywords`, `series_status`, `tmdb_rating`, `top_cast`, `certification`, etc. across the entire cached catalog.
2. **Ship F17 (`Community Spoiler Shield & Trust Center`) + F06 Review Spoiler Shield + F16 Inline Reporting:** Deliver `/spoiler-shield` (all members), `/moderation` (Moderators/Admins), sidebar navigation links, `trust_events` reputation engine, Premiere High-Alert thresholds, and Smart Spoiler-Risk Radar.
3. **Upgrade F03 & F04 (Ayman):** Multi-select discovery filters + continuous non-monotonous Bayesian `tmdb_rating` & director/cast/language affinity scoring on `/tonights-pick`, plus quality prior & active F20 challenge tie-breakers on `/watchlist`.
4. **Polish F07, F16, F10, F15, F02 & F06:** Surface F07 `completed_at` / `series_status` badges, extend F16/F06 director & cast search, replace F15's `Animation` fallback with real `certification`, and add Top Director/Actor & Language breakdown to F10 `/watch-wrapped`.
