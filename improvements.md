# CineCircle — Planned Improvements & TMDB Metadata Roadmap (Ayman & Obdhi)

Actionable backlog strictly scoped to **Ayman & Obdhi's features** (**F02, F03, F04, F06, F07, F10, F15, F16, F17, F20**). Teammates' features (Amir & Noshin) are explicitly out of scope and untouched.

---

## 1. Metadata & Features Already Live (`DONE`)

### A. Shipped Features & Cross-Feature Integrations (`DONE`)
- **Unified 18-Column TMDB Metadata Rollout:** Additive `ALTER TABLE media_items` migration (`schema.sql` & `sql/f17_moderation.sql`), `MediaItem.java` getters/setters, 0-extra-call 5-sub-resource `append_to_response` extraction in `TmdbService.java`, and chunked 4-worker `UNNEST` batch sync in `TmdbCatalogRepository.java` & `TmdbCatalogController.java` (`POST /tmdb/sync-metadata` & `POST /tmdb/import`).
- **F17 — Community Spoiler Shield & Trust Center (`/spoiler-shield`, `/moderation`):** App-wide spoiler reporting & quarantine across `discussion_posts`, `reviews`, and `episode_reviews`; Premiere & Airing-Now High-Alert Shield; Smart Spoiler-Risk Radar; 4-tier Trust Score (`0..150` + `trust_events`); Member Quick-Fix inbox; and 3-verdict Moderator Triage Desk.
- **F06 — Review Spoiler Shield:** `contains_spoilers` toggle auto-masked for unwatched viewers (keeping 1–10 scores open), inline `Report Untagged Spoiler`, and text-only moderator redaction preserving Watch Diary / Wrapped / Challenge logs.
- **F16 — F17 Moderation Hooks:** Inline 1-tap `Report Spoiler` with suggested checkpoint picker, `moderation_status = 'MOD_HIDDEN'` filtering, pre-post Smart Spoiler-Risk Radar nudges, and Probation-tier (`trust_score < 40`) untagged `S00E00` pre-shielding.

### B. F20 Baseline Columns Already Live
| Column | Table | Contents |
| :--- | :--- | :--- |
| `genre` (upgraded) | `media_items` | Up to **3 canonical comma-separated genres** (`Anime` auto-tagged for Japanese animation; compound TV genres split cleanly) |
| `country` (normalized) | `media_items` | Canonical names (`USA`, `UK`, `Bangladesh`, `India`, `Japan`, `South Korea`, etc.) |
| `original_language` | `media_items` | Lowercase ISO-639-1 (`bn`, `en`, `ja`, `ko`, `hi`, `fr`, `es`, `fa`) |
| `director` | `media_items` | Movie directors (up to 2) or TV show creators (`created_by`) |
| `completed_at`, `updated_at` | `episode_progress` | Exact completion & last-activity timestamps already maintained and hydrated by F07 `EpisodeRepository` |

### C. Zero-Extra-Call TMDB Fields Already Live (`schema.sql` + `TmdbService`)
Fetched in a single HTTP request per title via TMDB v3 `append_to_response`:
- **Movies:** `/movie/{id}?append_to_response=watch/providers,credits,release_dates,keywords,videos`
- **TV Series:** `/tv/{id}?append_to_response=watch/providers,credits,content_ratings,keywords,videos`

| Column on `media_items` | Movie JSON Path | TV JSON Path | Target Features (Ayman & Obdhi Only) |
| :--- | :--- | :--- | :--- |
| `release_date DATE` | `release_date` (`YYYY-MM-DD`) | `first_air_date` (`YYYY-MM-DD`) | **F17** (`DONE`: Premiere High-Alert `<= 60d`), **F02 & F03** (*"New Release"* badge & exact date sort) |
| `last_air_date DATE` | `NULL` | `last_air_date` (`YYYY-MM-DD`) | **F17** (`DONE`: Airing-Now High-Alert `<= 45d`), **F07** (latest aired indicator & re-sync context) |
| `top_characters VARCHAR(300)` | `credits.cast[0..5].character` *(cleaned)* | `credits.cast[0..5].character` *(cleaned)* | **F17** (`DONE`: Smart Spoiler-Risk Radar) |
| `tmdb_rating DOUBLE PRECISION` | `vote_average` (base) | `vote_average` (base) | **F03, F04, F20** (Bayesian quality prior breaking unrated ties), **F02** (TMDB rating sort) |
| `tmdb_vote_count INT` | `vote_count` (base) | `vote_count` (base) | **F03, F04, F20** (Bayesian confidence prior; hidden-gem vs. crowd-pleaser signal) |
| `popularity DOUBLE PRECISION` | `popularity` (base) | `popularity` (base) | **F03 & F04** (natural tie-breaker), **F17** (`DONE`: High-Alert spotlight sorting) |
| `top_cast VARCHAR(255)` | `credits.cast[0..3].name` | `credits.cast[0..3].name` | **F03** (shrunk actor affinity), **F10** (Top Actor), **F02 / F04 / F06 / F16** (cast search) |
| `certification VARCHAR(20)` | `release_dates.results[US→IN→GB].release_dates[].certification` | `content_ratings.results[US→IN→GB].rating` | **F15 & F03** (replaces fragile `Animation` family-safe guess with real `G`/`PG`/`PG-13`/`R`/`TV-MA` ratings), **F06** (detail header badge) |
| `keywords VARCHAR(255)` | `keywords.keywords[0..7].name` *(note key!)* | `keywords.results[0..7].name` *(note key!)* | **F03** (multi-mood matching like `heist`, `time travel`, `slow burn`), **F17** (`DONE`: Spoiler-Risk Radar context) |
| `backdrop_path VARCHAR(255)` | `backdrop_path` (base) | `backdrop_path` (base) | **Single-title detail headers ONLY** (`/reviews/media/{id}`, `/platforms/media/{id}`, `/episodes/{seriesId}`, `/discussions/media/{id}`) behind a heavy dark obsidian gradient scrim — **NOT** on hub grids, F03 pick cards, F15, or F17 |
| `tagline VARCHAR(255)` | `tagline` (base) | `tagline` (base) | **F03** (punchy pick hook instead of truncated synopsis), **F02 & F06** detail headers |
| `trailer_key VARCHAR(32)` | `videos.results[]` (`YouTube`, `Trailer`, prefer `official=true`) | Same | **F03, F04, F02, F06, F20** (1-click `"Watch Trailer"` button on pick/detail views) |
| `collection_name VARCHAR(150)` | `belongs_to_collection.name` (base) | `NULL` | **F03** (optional passive subtitle badge `"Part of <Collection>"`), future **F20** trilogy challenges |
| `series_status VARCHAR(30)` | `NULL` | `status` (`Ended`, `Returning Series`, `Miniseries`) | **F17** (`DONE`: `Returning Series` sensitivity), **F03 & F07** (`"Finished Series / Miniseries"` filter, badge & re-sync hint) |
| `season_count INT` | `NULL` | `number_of_seasons` (base) | **F03 & F07** (commitment indicator before syncing episodes) |
| `episode_count INT` | `NULL` | `number_of_episodes` (base) | **F03** (`"Miniseries • N eps"` badge), **F07** (pre-sync total count & `"New episodes available — Re-sync"` check) |
| `spoiler_alert_mode`, `spoiler_alert_until` | Default `'AUTO'` / `NULL` | Default `'AUTO'` / `NULL` | **F17** (`DONE`: Moderator High-Alert pin/override) |

**Intentionally Skipped (Not Worth Storing):** `budget`/`revenue`, `production_companies`, `homepage`, `imdb_id`, full 50-person cast lists, and TMDB `recommendations`/`similar` sub-endpoints.

---

## 2. Prerequisite Step 0 — Two TMDB Sync Fixes (Before Feature Upgrades)

1. **Fix `is_family_safe` Derivation (`TmdbService.mapDetailToMediaItem` + Safe Unvoted Backfill):**
   - Currently `TmdbService` still computes `is_family_safe = !isAdult && containsFamilyOrAnimation(genreNames)` even though `certification` is extracted, falsely flagging adult anime (`TV-MA`) as Family-Safe across both **F15** and **F03** (`m.is_family_safe = TRUE`).
   - Derive initial `is_family_safe` from `certification` first:
     - **Safe (`TRUE`):** `G`, `PG`, `TV-Y`, `TV-Y7`, `TV-G`, `TV-PG`, `U`, `UA 7+`
     - **Not Safe (`FALSE`):** `R`, `NC-17`, `TV-MA`, `A`, `18`
     - **Missing / `NULL` / `NR` / `Not Rated` (common on BD/indie titles):** Fall back **only** to `Family` genre (excluding `Horror`, `Crime`, `Thriller`, and `Anime`) — **never** raw `Animation`.
   - Run a one-time idempotent SQL backfill updating `media_items.is_family_safe` **strictly for rows with zero community `FAMILY_SAFE` votes** (`WHERE NOT EXISTS (SELECT 1 FROM content_advisory_votes v WHERE v.media_id = m.id AND v.warning_category = 'FAMILY_SAFE')`) so human community verdicts are never overwritten.
2. **Prevent Endless Re-Sync Loops on Credit-Less Titles (`TmdbCatalogRepository.findMediaMissingEnrichedMetadata`):**
   - Currently the query checks `OR top_characters IS NULL`, which causes documentaries, shorts, and obscure entries without character credits on TMDB to be re-fetched on every `Sync Enriched Metadata` click.
   - Gate the missing check on `tmdb_rating IS NULL OR (release_date IS NULL AND release_year IS NULL)` (plus existing `original_language`/`director`/`poster_path` blank checks only where appropriate, or an explicit enriched condition) so synced credit-less titles are skipped cleanly. Also align legacy `insertIfNotExists` with the full 29-column insert if still referenced.

---

## 3. Ayman's Remaining Feature Upgrades (Priority Order)

### Priority 1 — F03: "What Should I Watch Tonight?" (`/tonights-pick`)
**Root Cause of Current Weakness:**
1. Only one `mood` radio can be chosen at a time.
2. Because 95%+ of the cached catalog has `0` Circle reviews, unrated matching titles receive identical constants (flat `0.62` neutral community score + single `max` genre affinity), causing dozens of unrelated titles to tie.

**Planned Upgrades (`RecommendationService`, `RecommendRepository`, `RecommendController`, `recommender/index.html`):**
- **Multi-Select Moods & Clean Collapsible `"More Filters"` Drawer:** Replace single `mood` radio with multi-select `moods` + `genres` chips, and tuck `language` (*Any / Bangla / English / Korean / Japanese / Hindi*), `era` (*Classic <= 1999 / 2000s–2010s / Recent 2020+*), and `"Finished Series Only"` (`series_status IN ('Ended', 'Miniseries')`) inside a compact collapsible `"More Filters"` drawer so the fast 3-prompt experience stays clean.
- **Overlap-Ratio Mood Matching (`vibe_tags` + `genre` + `keywords`):** Match selected moods/genres across `vibe_tags`, `genre`, **and `keywords`** (`heist`, `time travel`, `slow burn`, etc.), scoring `matchedSelected / totalSelected` with a combo bonus when a title satisfies every selected filter.
- **Continuous, Non-Monotonous 0–100% Scoring Formula:**
  - **Quality (`20 pts`):** Bayesian blend of Circle rating (dominates once peers review) + `tmdb_rating` weighted by `tmdb_vote_count` prior when Circle count is `0` — replaces the flat `0.62` constant.
  - **Multi-Dimensional Personal Taste (`25 pts`):** Weighted blend across all 2–3 genres + `original_language` affinity + **shrunk / capped** `director` and `top_cast` affinity (Bayesian shrinkage toward user mean, capped at `<= 4–5 pts` or requiring `>= 2` watched titles so a single 9/10 review never floods picks with one actor's filmography).
  - **Runtime Fit Curve (`0–4 pts`):** Mild preference for titles fitting comfortably inside `maxRuntime`.
  - **Lightweight Active F20 Challenge Synergy (`+5 pts`):** 1 fast read-only query against active joined challenges (without running the full `ChallengeService` Bingo solver) surfacing `"Advances <Challenge>"` alongside the existing `+6 pts` Watchlist bonus.
- **Richer Pick Cards:** Surface `tagline` as the pick hook, a 1-click `"Watch Trailer"` button (`trailer_key`), `"Miniseries • N eps"` commitment badges (`episode_count`/`series_status`), and an optional passive `"Part of <Collection>"` subtitle badge (`collection_name`).

### Priority 2 — F04: Smart Watchlist & Priority Queue (`/watchlist`)
**Root Cause of Current Weakness:** Unreviewed owned-plan items added on the same day all tie at `20.0 + 0 + 30 + 15 = 65.0`.

**Planned Upgrades (`WatchlistPriorityService`, `WatchlistRepository`, `watchlist/index.html`):**
- **TMDB Quality Prior (`10–26 pts`):** Replace the flat `20.0` unrated baseline with a Bayesian `tmdb_rating` + `tmdb_vote_count` curve when `circleReviewerCount == 0` (Circle peer ratings still unlock the full `40 pts` ceiling).
- **Rebalanced 100-Point Budget (No Artificial Clamping at 100.0):**
  - Circle / Quality Rating: `0–40 pts`
  - Streaming Readiness: `0–30 pts`
  - Circle Buzz: `0–13 pts` *(rebalanced from 15)*
  - Freshness Decay: `0–12 pts` *(rebalanced from 15)*
  - Personal Taste & Active F20 Challenge Tie-Breaker: `0–5 pts` *(with reason pill)*
- **Richer Inline Search & Trailer Preview:** Extend inline queue search (`q`) to `director`, `original_language`, and `top_cast`, and add a 1-click `"Watch Trailer"` (`trailer_key`) button on queue cards.

### Priority 3 — F07 (`/episodes`), F20 (`/challenges`), & F16 (`/discussions`)
- **F07 (`EpisodeService`, `EpisodeRepository`, `episodes/*.html`):**
  - Surface already-mapped `episode_progress.completed_at` (`"Finished Dec 10"`) and `updated_at` (`"Last logged 3d ago"` + stale `WATCHING` nudge after 30+ idle days).
  - Display `director` (Show Creator), `original_language`, `series_status` (`Ended` / `Returning Series` / `Miniseries`), and `last_air_date`.
  - **Pre-Sync Season/Episode Totals & New-Episode Hint:** Use `season_count` & `episode_count` on untracked/unsynced series cards (`"3 Seasons • 24 eps"`) instead of showing `0` episodes before sync; on `Returning Series` where `m.episode_count > syncedCount`, show a `"New episodes available — Re-sync"` hint.
  - Optional dark-scrim `backdrop_path` banner on `/episodes/{seriesId}` detail header only.
- **F20 (`ChallengeService`, `ChallengeRepository`, `challenges/detail.html`):**
  - Upgrade `"Help Me Finish"` candidate ranking with the same **Bayesian `tmdb_rating` tie-breaker** + 1-click `"Watch Trailer"` (`trailer_key`) button so unreviewed classics rank ahead of random filler.
- **F16 (`DiscussionRepository`, `SpoilerGuardService`, `discussions/thread.html`) — Remaining Polish Only (F17 Hooks `DONE`):**
  - Select and index `director`, `original_language`, and `top_cast` in `DiscussionRepository.findHubMediaRollups` and `SpoilerGuardService.matchesSearch` so users can search discussion threads by director, actor, or language.
  - Optional dark-scrim `backdrop_path` banner on `/discussions/media/{id}` detail header only.

---

## 4. Obdhi's Remaining Feature Upgrades

| Feature | Current Status | Remaining High-Impact Upgrades |
| :--- | :--- | :--- |
| **F17 — Spoiler Shield & Trust Center (`/spoiler-shield`, `/moderation`)** | **`DONE`** | Shipped & live across `discussion_posts`, `reviews`, and `episode_reviews`. No pending backlog items. |
| **F15 — Family Advisories (`/advisories`)** | Needs certification fix | Pair with **Step 0**'s `is_family_safe` certification fix so both F15 and F03 stay consistent; display official `certification` badges (`G`/`PG`/`TV-PG` vs `R`/`TV-MA`), treat `NULL`/`NR`/`Not Rated` cleanly as `UNVERIFIED` (falling back only to `Family` genre, never `Animation`), and add a **Language** filter for family movie nights. |
| **F10 — Watch-Wrapped (`/watch-wrapped`)** | Multi-genre split live | Piggyback **Top Director**, **Top Actor** (`top_cast`), and **Languages Watched / World Cinema Mix** (`original_language`, avoiding a misleading `"Subtitles-On %"` label for Bangla viewers) inside the existing `findHabitHighlights` `UNION ALL` query (**0 extra Neon round-trips**, splitting comma-separated `director` & `top_cast` via `unnest(string_to_array(...))`). Add a compact **"Current Standing & Lifetime Trophies"** strip (explicitly labeled as current/lifetime so `Year`/`30d` period filters stay clear) from `user_challenges`, `user_milestones`, and `users.trust_score`. |
| **F02 — Where to Watch (`/platforms`)** | Multi-genre `ILIKE` live | Add a **Language filter** (`Bangla`, `English`, `Hindi`, `Japanese`, `Korean`, `French`, `Spanish`), add **TMDB Rating sort**, upgrade `"Newest"` sort to use `release_date` (fallback `release_year`), extend search (`search`) to `director` & `top_cast`, and show `director`, `top_cast`, `tagline`, `certification`, `tmdb_rating`, `"New Release"` badge (`<= 60d`), `"Watch Trailer"` (`trailer_key`), and dark-scrim `backdrop_path` hero banner on `/platforms/media/{id}` detail page. **Option A Links & Pricing (0 extra APIs, 0 schema changes):** deterministic per-platform watch/search URLs for 100% of titles & platforms (clickable on both catalog cards and detail table) + derived TMDB/JustWatch Watch Hub button (`themoviedb.org/movie/{id}/watch` & `tv/{id}/watch`); curated entry-level monthly subscription price map (`From $X.XX/mo` on unowned `SUBSCRIPTION` listings, per-plan costs + estimated monthly spend in Subscriptions drawer, and cost-aware `"Best next add"`, kept strictly separate from `streaming_availability.price`); and clickable `"Check price"` storefront links replacing dead `—` cells on unpriced `RENT`/`BUY` rows. |
| **F06 — Ratings & Reviews (`/reviews`)** | Review Spoiler Shield **`DONE`** | Display `director`, `top_cast`, `original_language`, `tagline`, `certification`, `"Watch Trailer"` (`trailer_key`), and dark-scrim `backdrop_path` in `/reviews/media/{id}` header; extend `/reviews` search to `director` & `top_cast`; optionally show `"Counts toward: ..."` chips strictly for the viewer's **joined** active F20 challenges (1 lightweight query). *(Note for F13 Friend Feed later: mask `reviews.review_text` whenever `contains_spoilers = TRUE` or `is_quarantined = TRUE`.)* |

---

## 5. Updated Implementation Sequence

1. **`COMPLETED` — Unified 18-Column TMDB Metadata Rollout + F17 + F06 Review Spoiler Shield + F16 Reporting Hooks.**
2. **Step 1 (Prerequisite Fixes):** Fix `TmdbService` certification-first `is_family_safe` + run safe unvoted-rows SQL backfill, and fix `TmdbCatalogRepository.findMediaMissingEnrichedMetadata()` so credit-less titles don't re-sync endlessly.
3. **Step 2 (Core Recommendation & Queue Upgrades — Ayman):** Ship **F03** (`/tonights-pick`), **F04** (`/watchlist`), and **F20** (`"Help Me Finish"`) scoring + filter + trailer upgrades.
4. **Step 3 (Discovery, Stats & Editorial Polish — Obdhi & Ayman):** Ship **F15** (certification display + Language filter), **F10** (Top Director/Actor, Languages Watched & Current Standing strip), **F02** (Language filter, TMDB Rating / `release_date` sort, cast/director search, detail hero polish, Option A per-platform & TMDB/JustWatch watch links, curated starting monthly subscription prices & `"Check price"` rent/buy CTAs), **F06** (detail header metadata, cast/director search & joined-challenge chips), **F07** (timestamps, pre-sync counts, new-episode re-sync hints), and **F16** (director/cast/language hub search).
