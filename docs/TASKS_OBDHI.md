# Personal Task Guide — Suhaila Obdhi (24101193)

## Assigned Features (5)
1. **F02 (Module 1):** "Where to Watch" Streaming Availability & Price Tracker — **DONE**
   - Show platforms (`streaming_availability`) across a 24-card paginated catalog grid and dedicated title detail pages (`/platforms/media/{mediaId}`) with `Best Way to Watch` guidance, `Cheapest Rent/Buy` pricing, `Plan Status`, cross-feature Watchlist/Review/Episodes actions, and Moderator/Admin single-title live TMDB provider refresh.
   - Let users toggle owned platforms in `user_subscriptions` across 16 canonical services (`Netflix`, `Prime Video`, `Chorki`, `Hoichoi`, `Disney+`, `Apple TV+`, `Bongo`, `YouTube`, `Max`, `Crunchyroll`, `Hulu`, `Paramount+`, `MUBI`, `ZEE5`, `SonyLIV`, `JioCinema`), view Subscription Value & Coverage insights (live per-platform counts, catalog coverage %, and "Best next add"), filter by dynamic catalog platforms/access type/max price/`onlyOwned`/`freeOnly`, and sort by owned plans first, most platforms, cheapest price, newest releases, or title.
2. **F06 (Module 2):** 5-Category Breakdown Rating & Review System — **DONE**
   - Form with 5 sliders (1-10): Story/Pacing, Acting, Visuals, Music, Rewatch Value + written review + watched date + rewatch logging.
   - Service computes weighted `overall_score = (story*0.30) + (acting*0.20) + (visuals*0.20) + (music*0.15) + (rewatch*0.15)` (rounded to 2 decimals) and displays community category averages via PostgreSQL `DISTINCT ON (user_id, media_id)` latest-review CTEs.
3. **F10 (Module 2):** Personal "Watch-Wrapped" Stats & Habit Dashboard — **DONE**
   - Read-only editorial dashboard at `/watch-wrapped` (with `/stats` redirect) querying `reviews` + `media_items` via explicit PostgreSQL `COUNT`, `SUM`, `AVG`, `GROUP BY`, `EXTRACT(ISODOW ...)`, and `DISTINCT ON` CTEs (plus an all-time F07 `episode_progress` + `episodes` companion summary).
   - Shows total watches/movies/series & hours watched with witty cinema runtime equivalents, dynamic `All Time` / `Last 30 Days` / per-year switching, Top 3 Genres podium & genre-mix distribution, user avg vs. global & same-titles community benchmarks, 5-category inline SVG pentagon taste fingerprint, inline SVG watching cadence chart, Cinematic Wrapped Archetype persona, Signature Mood Aura (`vibe_tags`), Peak Cinema Night habits, "Your Spicy Take" Circle divergence spotlight, deduplicated Personal Hall of Fame cards, and a toggleable Projector-Gold Cinema Ticket Receipt with 1-click copy.
4. **F15 (Module 3):** Parent / Family Content & Trigger-Warning Filter — **DONE**
   - Living-Room & Trigger-Safety Guide at `/advisories` and `/advisories/media/{mediaId}` with 1-click audience room presets (`All Titles`, `With Parents`, `With Kids`, `Late-Night Chill`, `Needs Votes`), context scopes (`All Catalog`, `My Watchlist Check`, `Watched by Me`), granular trigger exclusions (`AWKWARD_SCENES`, `JUMP_SCARES`, `EXTREME_VIOLENCE`) plus `Family-Safe Only`, `Verified Clear Only`, and `Streamable on My Plans`.
   - 4-question Advisory Scorecard writes to `content_advisory_votes` and atomically updates `media_items.is_family_safe = true` iff `FAMILY_SAFE` safe votes are strictly `>75%` (`safeVotes * 4 > totalVotes * 3`, resetting to `false` if the final vote is cleared), leaving `is_family_safe` untouched when only trigger warnings are voted on. Cross-linked from F02 (`/platforms/media/{id}`) and F06 (`/reviews/media/{id}`).
5. **F17 (Module 4):** Community Spoiler Shield & Trust Center — **DONE**
   - App-wide proactive & community-driven spoiler defense across `discussion_posts`, `reviews`, and `episode_reviews`: 1-tap inline reporting (`/spoiler-shield/report`), Premiere & Airing-Now High-Alert thresholds (`2.0` wt / `1.0` wt High-Risk using TMDB `release_date`, `last_air_date`, `series_status`, and Mod pins), Smart Spoiler-Risk Radar (`top_characters`, `keywords`, twist/fate/finale lexicon + forward-episode mentions), 4-tier Trust Score engine (`0..150` + `trust_events` ledger), all-member Trust & Quick-Fix Hub (`/spoiler-shield`), and 3-verdict Moderator Triage Desk (`/moderation`).

---

## Completed Feature Details — F02 (`DONE`)

- **Live HTTP Routes (`PlatformController` — `@RequestMapping("/platforms")`):**
  - `GET /platforms` (filters: `search`, `mediaType`, `platform`, `accessType`, `maxPrice`, `onlyOwned`, `freeOnly`, `sortBy`, `page`)
  - `POST /platforms/subscriptions` (`platforms` checkbox list; replaces `user_subscriptions` atomically)
  - `GET /platforms/media/{mediaId}` (title streaming availability & price comparison detail page with active watchlist status)
  - `POST /platforms/media/{mediaId}/availability` (`platformName`, `accessType`, `price`)
  - `POST /platforms/media/{mediaId}/availability/{availabilityId}/delete`
  - `POST /platforms/media/{mediaId}/sync-providers` (`ADMIN`/`MODERATOR`-gated single-title live TMDB Watch Providers refresh)
- **Created / Updated Files (11 files across Phases 1–4):**
  1. `src/main/java/com/cinecircle/model/StreamingAvailability.java`
  2. `src/main/java/com/cinecircle/model/MediaPlatformSummary.java`
  3. `src/main/java/com/cinecircle/repository/PlatformRepository.java`
  4. `src/main/java/com/cinecircle/service/PlatformService.java`
  5. `src/main/java/com/cinecircle/controller/PlatformController.java`
  6. `src/main/resources/templates/platforms/index.html`
  7. `src/main/resources/templates/platforms/detail.html`
  8. `src/main/resources/static/css/f2-platforms.css`
  9. `src/main/resources/sql/f2_seed.sql`
  10. `src/test/java/com/cinecircle/PlatformServiceTest.java`
  11. `docs/TASKS_OBDHI.md`
- **Bug Fixes & UI/UX Polish (Phase 4):**
  - **Duplicate `(platform, access_type)` deduplication:** `PlatformRepository` read queries now deduplicate via PostgreSQL `DISTINCT ON (sa.media_id, LOWER(TRIM(sa.platform_name)), UPPER(TRIM(sa.access_type)))` ordered by `sa.price ASC NULLS LAST, sa.id ASC`; `PlatformService` adds defense-in-depth deduplication keeping priced/cheapest canonical rows; `upsertAvailability` collapses any duplicate rows when multiple rows match, and `deleteAvailability` removes all duplicate rows for the deleted `(media_id, platform_name, access_type)` pair so removed listings do not reappear.
  - **Compact catalog cards (`MAX_CARD_LISTINGS = 3`):** `/platforms` cards render up to 3 prioritized listings via `MediaPlatformSummary.getCardAvailabilities()` plus a clickable `+N more` link (`getExtraCardAvailabilityCount()`) to `/platforms/media/{mediaId}`, while detail pages and `most_platforms` sorting use the full deduplicated list.
  - **Accurate owned-plan highlighting:** `StreamingAvailability.isIncludedInOwnedPlan()` restricts green owned-plan card/row highlights and the `Owned` chip strictly to `SUBSCRIPTION` and `FREE` listings on owned platforms (never pay-per-title `RENT`/`BUY` rows).
  - **Non-redundant price labels:** `StreamingAvailability.getCardPriceLabel()` and `getTablePriceLabel()` eliminate redundant `[RENT] Rent`, `[BUY] Buy`, `[FREE] Free`, and `[SUBSCRIPTION] Sub` labels — cards show only the access chip when unpriced (`[RENT]`, `[BUY]`, `[FREE]`, `[SUBSCRIPTION]`) and show `$X.XX` or `Included` when informative; detail tables show `$0.00` for `FREE`, `Included` for owned `SUBSCRIPTION`, `$X.XX` when priced, and muted `—` when unpriced.
  - **Formatted mood tags on detail headers:** `PlatformService` parses and deduplicates comma-separated `vibe_tags` into `MediaPlatformSummary.vibeTagList` (plus spaced `formattedVibeTags`), rendered as spaced mood tag chips on `/platforms/media/{mediaId}`.
  - **Unit test coverage:** Added 9 unit tests in `PlatformServiceTest.java` covering SQL/service deduplication, duplicate-safe upsert/delete, card capping, owned-plan highlighting, non-redundant labels, mood tag parsing, and cheapest paid platform selection.
- **Metadata & Option A Links / Entry-Plan Pricing Upgrade (Phase 5):**
  - **Enriched Discovery & Detail Hero:** Projected 10 already-live `media_items` columns in `PlatformRepository` (0 extra queries, 0 schema changes), extended `search` to `director` & `top_cast`, added **Language** filter (`Bangla`, `English`, `Hindi`, `Japanese`, `Korean`, `French`, `Spanish`) & **Highest TMDB Rating** sort, upgraded **Newest Releases** to exact `release_date` (fallback `release_year`), and added a dark-scrim `backdrop_path` hero banner on `/platforms/media/{id}` (detail page only) with `"New Release"` (`<= 60d`), `certification`, `tmdb_rating`, `tagline`, `Director`/`Creator`, `Starring`, and 1-click **Watch Trailer**.
  - **Option A Links & Pricing (0 Extra APIs):** Added deterministic per-platform watch/search URLs for 100% of titles & platforms (clickable on both `/platforms` cards and `/platforms/media/{id}` `Watch` column) plus derived TMDB/JustWatch Watch Hub links (`themoviedb.org/{movie|tv}/{id}/watch`); added curated USD entry-level monthly plan estimates (`From $X.XX/mo` on unowned `SUBSCRIPTION` rows, per-plan prices + estimated monthly spend + cost-aware `"Best next add"` in the Subscriptions drawer, kept strictly separate from `streaming_availability.price`); and replaced dead `—` cells on unpriced `RENT`/`BUY` rows with clickable **Check price** storefront links.
  - **Unit test coverage:** Expanded `PlatformServiceTest.java` to 15 passing tests (full suite: 93/93 passing).
- **Seed Script Instructions:**
  - Execute `src/main/resources/sql/f2_seed.sql` directly in the **Neon SQL Editor** (standalone and idempotent; removes pre-existing duplicate `(media_id, LOWER(TRIM(platform_name)), UPPER(TRIM(access_type)))` rows keeping lowest price/id, seeds varied listings across existing `media_items` using `ROW_NUMBER()` + `WHERE NOT EXISTS`, and resolves starter user emails with `ON CONFLICT (user_id, platform_name) DO NOTHING`).
- **Data Contract Notes for Teammates (F3, F4, F12):**
  - **Canonical `platform_name` values (`SUPPORTED_PLATFORMS`):** `Netflix`, `Prime Video`, `Chorki`, `Hoichoi`, `Disney+`, `Apple TV+`, `Bongo`, `YouTube`, `Max`, `Crunchyroll`, `Hulu`, `Paramount+`, `MUBI`, `ZEE5`, `SonyLIV`, `JioCinema` (plus dynamic `Platform` filter support for any additional TMDB provider stored in `streaming_availability`).
  - **Matching rule:** Always compare/join `user_subscriptions.platform_name` and `streaming_availability.platform_name` using `LOWER(platform_name)`.
  - **`access_type` values:** `SUBSCRIPTION`, `RENT`, `BUY`, `FREE` (with zero `leaving_date` dependency; `leaving_date` removed from `streaming_availability`).

---

## Completed Feature Details — F06 (`DONE`)

- **Live HTTP Routes (`ReviewController` — `@RequestMapping("/reviews")`):**
  - `GET /reviews` (`?tab=catalog|my-reviews&q=...&type=ALL|MOVIE|SERIES&sort=highest|most_reviewed|unrated&page=1`; 24-card paginated catalog grid)
  - `GET /reviews/media/{mediaId}` (optional `?editId={reviewId}`; renders cross-feature links to Where to Watch, Watchlist, and Episode Tracker plus optional `Individual Episode Ratings` section for TV series)
  - `POST /reviews/media/{mediaId}` (`ReviewForm`: 5 sliders `1..10`, `watchedDate`, `reviewText`, `editingReviewId`, `logAsRewatch`)
  - `POST /reviews/{reviewId}/delete` (optional `mediaId`, `returnTo`)
  - `POST /reviews/media/{mediaId}/sync-episodes` (caches missing regular seasons `season_number > 0` from TMDB into `episodes` via `EpisodeTmdbSyncService`)
  - `GET /reviews/media/{mediaId}/episodes/{episodeId}` (per-episode 5-category rating & community breakdown view with Prev/Next navigation)
  - `POST /reviews/media/{mediaId}/episodes/{episodeId}` (upserts user's per-episode review in `episode_reviews`)
  - `POST /reviews/episodes/{episodeReviewId}/delete` (deletes user-owned episode review from `episode_reviews`)
- **Created / Updated Files (18 files across Phases 1–7):**
  1. `src/main/java/com/cinecircle/model/Review.java`
  2. `src/main/java/com/cinecircle/model/MediaReviewSummary.java`
  3. `src/main/java/com/cinecircle/model/ReviewForm.java`
  4. `src/main/java/com/cinecircle/model/EpisodeReview.java`
  5. `src/main/java/com/cinecircle/model/EpisodeReviewSummary.java`
  6. `src/main/java/com/cinecircle/repository/ReviewRepository.java`
  7. `src/main/java/com/cinecircle/repository/EpisodeReviewRepository.java`
  8. `src/main/java/com/cinecircle/service/ReviewService.java`
  9. `src/main/java/com/cinecircle/service/EpisodeReviewService.java`
  10. `src/main/java/com/cinecircle/controller/ReviewController.java`
  11. `src/main/resources/templates/reviews/hub.html`
  12. `src/main/resources/templates/reviews/detail.html`
  13. `src/main/resources/templates/reviews/episode-detail.html`
  14. `src/main/resources/static/css/f6-reviews.css`
  15. `src/main/resources/static/js/f6-reviews.js`
  16. `src/main/resources/sql/f6_seed.sql`
  17. `src/main/resources/sql/f6_episode_reviews.sql`
  18. `src/test/java/com/cinecircle/ReviewServiceTest.java`
- **Bug Fixes & UI/UX Polish (Phase 7):**
  - **Canonical weighted `overall_score` reconciliation:** `ReviewRepository` read queries now compute `ROUND((r.story_score * 0.30 + r.acting_score * 0.20 + r.visuals_score * 0.20 + r.music_score * 0.15 + r.rewatch_score * 0.15)::numeric, 2)::double precision` from the 5 category columns and `ReviewService` reconciles read reviews in memory, preventing drifted `data.sql` seed scores (e.g., Piku `9.25` vs exact `9.15`) from mismatching the live calculator across `/reviews`, My Reviews, and `/reviews/media/{mediaId}`. `f6_seed.sql` also includes an idempotent Step 0 `UPDATE reviews` to repair stored scores in Neon.
  - **24-card catalog pagination:** `ReviewService.getHubCatalogPage(...)` (`CATALOG_PAGE_SIZE = 24`) and `ReviewController` paginate `/reviews?tab=catalog` with `.f6-pager` Previous/Next navigation while keeping hero `HubCatalogStats` computed over the full filtered result set.
  - **Deduplicated My Reviews KPIs & cleaner metadata:** Removed the duplicate 3-metric block from the `Your Reviewing Ledger` bar (keeping the hero KPI strip once) and added a `•` separator between release year and watched date (`1974 • Watched Dec 3, 2026`) on My Reviews cards.
  - **High-contrast poster score badges:** Applied `.f6-user-badge` (`rgba(9, 9, 11, 0.92)` backdrop, gold border, shadow, and stronger top poster scrim) across catalog cards, title detail posters, and episode detail posters so `Yours: 9.15` stays clearly legible over bright poster artwork.
  - **Cross-feature navigation & mood tag chips on `/reviews/media/{id}`:** Added `Where to Watch` (`/platforms/media/{id}`), live `+ Save to Watchlist` / `In Watchlist` (via `ReviewRepository.isMediaInActiveWatchlist`), and series-only `Episode Tracker` (`/episodes/{id}`), plus parsed `.f6-vibe-chip` mood tags and `warningMessage` flash display.
  - **Unit test coverage:** Added 7 unit tests in `ReviewServiceTest.java` covering drifted score reconciliation, SQL weighted score expressions, exact formula rounding, 24-card pagination & clamping, controller pagination model attributes, cross-feature URLs/watchlist state/mood tags, and active watchlist lookup.
- **Cinema Detail Header, Cast/Director Search & Joined Challenge Chips (Phase 8):**
  - Projected 7 already-live `media_items` columns (`director`, `top_cast`, `original_language`, `tagline`, `certification`, `trailer_key`, `backdrop_path`) in `ReviewRepository` (0 extra queries, 0 schema changes) and extended `/reviews` hub search (`q`) to `director` & `top_cast`.
  - Upgraded `/reviews/media/{id}` `.f6-hero-panel` with a dark-scrim `backdrop_path` backdrop (detail page only), italic `tagline`, `certification` pill, `languageLabel`, `Director`/`Creator` + `Starring` credits, 1-click **Watch Trailer** button, and clickable **`Counts toward:`** chips strictly for the viewer's joined active F20 challenges (1 lightweight query reusing `ChallengeService.checkMediaMetadataConstraints` directly).
  - Expanded `ReviewServiceTest.java` to 10 passing tests (full suite: 97/97 passing).
- **Seed & Schema Script Instructions:**
  - Execute `src/main/resources/sql/f6_episode_reviews.sql` in the **Neon SQL Editor** to create the isolated `episode_reviews` table and indexes idempotently.
  - Execute `src/main/resources/sql/f6_seed.sql` directly in the **Neon SQL Editor** (idempotent; reconciles any drifted stored `overall_score` rows via Step 0 `UPDATE`, selects the first 6 `media_items` via `ROW_NUMBER() OVER (ORDER BY id ASC)`, resolves starter accounts by `LOWER(email)`, seeds 15 reviews including an `is_rewatch = TRUE` entry for `obdhi@cinecircle.com`, and guards inserts with `WHERE NOT EXISTS`).
- **Data Contract Note for Teammates (F3, F4, F7, F8, F10, F11, F12, F13, F14, F20):**
  - **Exact Weighted Formula (`ReviewService` constants):** `overall_score = (story*0.30) + (acting*0.20) + (visuals*0.20) + (music*0.15) + (rewatch*0.15)`, rounded server-side to 2 decimal places (`Math.round(raw * 100.0) / 100.0`).
  - **Rewatch Support (`is_rewatch = TRUE`):** Logging a rewatch inserts an additional row into `reviews` with `is_rewatch = TRUE` rather than overwriting the initial review, preserving full watch history for F8 (Watch Diary) and F10 (Watch-Wrapped).
  - **Latest-Review Deduplication Convention:** Community averages and per-user title ratings in `ReviewRepository` use PostgreSQL `DISTINCT ON (user_id, media_id)` ordered by `watched_date DESC, created_at DESC, id DESC` so multiple rewatches by one user never double-weight community stats or break F11/F14 comparisons; use `COUNT(*)` over `reviews` directly when counting total watch logs.
  - **Isolated Episode Ratings (`episode_reviews`):** Optional per-episode 5-category ratings are stored exclusively in `episode_reviews` (`UNIQUE (user_id, episode_id)`) and NEVER read, write, or alter `reviews` or overall series scores (zero impact on teammates' features). Syncing missing episodes populates the shared `episodes` table (`season_number > 0`, compatible with F7 via `EpisodeTmdbSyncService`).

---

## Completed Feature Details — F10 (`DONE`)

- **Live HTTP Routes (`StatsController`):**
  - `GET /watch-wrapped` (and `/watch-wrapped/`, pre-wired in `fragments/navbar.html`; optional `?period=all|30d` or `?year=YYYY`, gracefully falling back to `All Time` on invalid or out-of-range params)
  - `GET /stats` (and `/stats/`, redirects cleanly to `/watch-wrapped`)
- **Created / Updated Files (9 F10 files + `.gitignore` & `TASKS_OBDHI.md`):**
  1. `src/main/java/com/cinecircle/model/WatchWrappedViewModels.java`
  2. `src/main/java/com/cinecircle/repository/WatchWrappedRepository.java`
  3. `src/main/java/com/cinecircle/service/WatchWrappedService.java`
  4. `src/main/java/com/cinecircle/controller/StatsController.java`
  5. `src/main/resources/templates/stats/wrapped.html`
  6. `src/main/resources/static/css/f10-stats.css`
  7. `src/main/resources/static/js/f10-stats.js`
  8. `src/main/resources/sql/f10_seed.sql`
  9. `src/test/java/com/cinecircle/WatchWrappedServiceTest.java`
- **Neon PostgreSQL Query Efficiency & Contracts:**
  - Executes at most **6 read-only SQL queries** per `GET /watch-wrapped` request (only **3** when the selected window has 0 watch logs) with zero SQL inside Java loops.
  - Strictly honors F06's canonical weighted score formula (`story*0.30 + acting*0.20 + visuals*0.20 + music*0.15 + rewatch*0.15`) and `DISTINCT ON (user_id, media_id)` latest-review deduplication for user & community rating averages, while counting every watch/rewatch row for total watch sessions and runtime hours.
  - Computes both the required all-time **Global Community Avg** and a fair secondary **Circle Avg on Your Watched Titles** (`sameTitlesCommunityAvg`), splits comma-separated genres/vibes case-insensitively (`unnest(string_to_array(...))`) normalizing genre share by total genre mentions, prioritizes movies in `LONGEST_FEATURE`, and reads F07's `episode_progress` + `episodes` (`season_number > 0`) strictly read-only for the all-time TV Series Progress companion panel.
- **Cinema DNA, World Cinema Mix & Lifetime Trophies Upgrade (Phase 2):**
  - Piggybacked **Top Director**, **Top Actor** (`top_cast`), and **Languages Watched / World Cinema Mix** (`original_language`) inside `WatchWrappedRepository.findHabitHighlights` (**0 extra Neon round-trips**), with clickable `/platforms?search=...` links and proportional language share bars (no `"Subtitles-On %"` label).
  - Added a read-only **Current Standing & Lifetime Trophies** strip (`findLifetimeStanding`, 1 indexed row across `users.trust_score`, `user_challenges`, and `user_milestones`) explicitly labeled as current/lifetime below TV Series Episode Progress, linking to `/challenges/badges` and `/spoiler-shield`.
  - Expanded `WatchWrappedServiceTest.java` to 12 passing tests (full suite: 94/94 passing).
- **Seed Script Instructions (`f10_seed.sql` — Optional for Rich Multi-Month Demos):**
  - Execute `src/main/resources/sql/f10_seed.sql` directly in the **Neon SQL Editor** after `data.sql` and `f6_seed.sql` (standalone and idempotent; strictly targets `rn >= 7` so F06's intentionally unrated Titles #4–#6 for `obdhi@cinecircle.com` remain untouched, pairs `obdhi@cinecircle.com`'s rewatch on `rn = 7` with an earlier first-watch for F08 Watch Diary compatibility, and adds contrasting peer ratings on `rn = 7` so "Your Spicy Take" lights up immediately).

---

## Completed Feature Details — F15 (`DONE`)

- **Live HTTP Routes (`AdvisoryController` — `@RequestMapping("/advisories")`):**
  - `GET /advisories` (and `/advisories/`, pre-wired in `fragments/navbar.html`; supports `preset=all|parents|kids|late-night|needs-votes`, `scope=all|watchlist|watched`, `search`, `mediaType`, `genre`, `language`, `familySafeOnly`, `excludeAwkward`, `excludeJumpScares`, `excludeViolence`, `strictClearOnly`, `onlyOwnedPlans`, `sortBy`, `page`; 25-card pagination)
  - `GET /advisories/media/{mediaId}` (4-axis living-room safety profile, `>75%` threshold consensus meter, verified-watcher count, interactive 4-question Advisory Scorecard, and cross-feature deep links)
  - `POST /advisories/media/{mediaId}/vote` (CSRF-safe atomic 4-category ballot submission updating `content_advisory_votes` and syncing `media_items.is_family_safe` whenever `FAMILY_SAFE` is voted/updated/cleared)
- **Created / Updated Files:**
  1. `src/main/java/com/cinecircle/model/AdvisoryViewModels.java`
  2. `src/main/java/com/cinecircle/repository/AdvisoryRepository.java`
  3. `src/main/java/com/cinecircle/service/ContentAdvisoryService.java`
  4. `src/main/java/com/cinecircle/controller/AdvisoryController.java`
  5. `src/main/resources/templates/advisory/index.html`
  6. `src/main/resources/templates/advisory/detail.html`
  7. `src/main/resources/static/css/f15-advisories.css`
  8. `src/main/resources/static/js/f15-advisories.js`
  9. `src/main/resources/sql/f15_seed.sql`
  10. `src/test/java/com/cinecircle/ContentAdvisoryServiceTest.java`
  11. Cross-links in Obdhi's own `templates/platforms/detail.html`, `templates/reviews/detail.html`, `model/MediaReviewSummary.java`, and `repository/ReviewRepository.java`
- **Certification Badges, Unrated Parity & Language Filter Upgrade (Phase 2):**
  - Projected `media_items.certification` and `media_items.original_language` in `AdvisoryRepository` (**0 extra queries**, 0 schema changes) and paired F15 with Step 0's certification-first `is_family_safe` baseline (`G`/`PG`/`TV-Y`/`TV-Y7`/`TV-G`/`TV-PG`/`U`/`UA 7+` safe green, `PG-13`/`TV-14`/`12A`/`15` teen amber, `R`/`NC-17`/`TV-MA`/`A`/`18` mature red, `NULL`/`NR`/`Not Rated` cleanly `UNVERIFIED` falling back only to `Family` genre excluding `Horror`/`Crime`/`Thriller`/`Anime`, never raw `Animation`).
  - Added color-coded official rating pills on every card and detail sidebar/consensus panel (no `backdrop_path`), 1-click **Language** quick-pills (`Bangla`, `English`, `Hindi`, `Japanese`, `Korean`, `French`, `Spanish`) + synced Fine-Tune dropdown preserved across presets, scopes, pagination, and `"Family-Safe Tonight's Pick"`, and updated vote-clearing to revert cleanly to the Step 0 certification-first baseline.
  - Expanded `ContentAdvisoryServiceTest.java` to 11 passing tests (full suite: 112/112 passing).
- **Seed Script Instructions (`f15_seed.sql`):**
  - Execute `src/main/resources/sql/f15_seed.sql` directly in the **Neon SQL Editor** after `schema.sql` and `data.sql` (standalone and idempotent; showcases `100%` Verified Safe titles, exact `75.0%` `3/4` boundary on Title #4 `Drishyam`, unvoted `TMDB Estimate` on Title #5, and flagged triggers on Titles #6–#8, then syncs `media_items.is_family_safe` for voted titles).
- **Data Contract Notes for Teammates (F01, F03, F04, F12):**
  - **Canonical `warning_category` values:** `FAMILY_SAFE`, `AWKWARD_SCENES`, `JUMP_SCARES`, `EXTREME_VIOLENCE`.
  - **`is_safe_vote` polarity:** `TRUE` = Safe / Clear (no trigger); `FALSE` = Not Family-Safe / Trigger Present (warning).
  - **Strict `>75%` Sync Rule:** `media_items.is_family_safe` is updated strictly when `FAMILY_SAFE` votes exist (`safeVotes * 4 > totalVotes * 3`) or reverted to the Step 0 certification-first baseline (`FALSE` for unrated/mature titles, `TRUE` for `G`/`PG`/`TV-PG` or unrated `Family`) if all `FAMILY_SAFE` votes are cleared. Trigger-only votes never overwrite `media_items.is_family_safe`.

---

## Completed Feature Details — F17 (`DONE`)

- **Live HTTP Routes (`SpoilerShieldController` `/spoiler-shield` + `ModerationController` `/moderation`):**
  - `GET /spoiler-shield` (`?view=reports|history` — all authenticated roles: personal Trust Standing `0..150`, conditional Author Quick-Fix inbox, My Reports tracker, Trust History ledger, active Premiere High-Alert titles)
  - `POST /spoiler-shield/report` (`targetType=DISCUSSION_POST|MEDIA_REVIEW|EPISODE_REVIEW`, `targetId`, `reasonCategory`, optional `suggestedCheckpointKey`, validated relative `returnTo`)
  - `POST /spoiler-shield/quick-fix` (`targetType`, `targetId`, `newCheckpointKey`, `returnTo` — `0` author penalty when moving a flagged post forward or locking a flagged review as spoiler; `+2` to helpful reporters)
  - `GET /moderation` (`?tab=triage|resolved|high-alert&source=ALL|DISCUSSION_POST|MEDIA_REVIEW|EPISODE_REVIEW&q=...` — `MODERATOR`/`ADMIN` only)
  - `POST /moderation/resolve` (3 verdicts: `MOD_RETAGGED` `-5`/`+3`, `MOD_REMOVED` `-20`/`+3` text-only redaction preserving numeric ratings & watch logs, `MOD_DISMISSED` `0` or `abusiveReport=true` `-5` reporter)
  - `POST /moderation/high-alert/{mediaId}` (`mode=FORCE_HIGH|AUTO|NORMAL`, `days=14`)
- **Created / Updated Files:**
  - Core F17: `ModerationViewModels.java`, `SpoilerReportRepository.java`, `SpoilerModerationService.java`, `SpoilerShieldController.java`, `ModerationController.java`, `templates/moderation/shield.html`, `templates/moderation/dashboard.html`, `static/css/f17-moderation.css`, `static/js/f17-moderation.js`, `sql/f17_moderation.sql`, `sql/f17_seed.sql`, `SpoilerModerationServiceTest.java`
  - Cross-Feature & Metadata: F06 Review Spoiler Shield (`Review*`, `EpisodeReview*`, `reviews/detail.html`, `reviews/episode-detail.html`), F16 inline reporting & `MOD_HIDDEN` filtering (`Discussion*`, `SpoilerGuardService`, `discussions/thread.html`, `discussions/hub.html`), unified zero-extra-call TMDB metadata sync (`MediaItem.java`, `TmdbService.java`, `TmdbCatalogRepository.java`, `TmdbCatalogController.java`, `schema.sql`), and sidebar links (`fragments/navbar.html`).
- **Neon SQL Setup Order:**
  1. Execute `src/main/resources/sql/f17_moderation.sql` in the **Neon SQL Editor** (idempotent DDL adding unified TMDB columns, review/post moderation columns, polymorphic `spoiler_reports` FKs/partial unique indexes, `trust_events`, and partial triage indexes).
  2. Execute `src/main/resources/sql/f17_seed.sql` (idempotent demo showcases; preserves F06 unrated Titles `#4–#6` for `obdhi@cinecircle.com`).
  3. Optionally click **Sync Enriched Metadata** on `/tmdb/search` to backfill all cached catalog titles in one pass.
- **Data Contract Note for Teammates (F13 Friend Activity Feed & F20):**
  - Any feature reading `reviews.review_text` for other users (such as F13 Friend Activity Feed) should check `reviews.contains_spoilers`, `reviews.is_quarantined`, and `reviews.moderation_status = 'MOD_REDACTED'` (`review_text` is already set to `NULL` on `MOD_REDACTED`, keeping numeric scores and `watched_date` 100% intact for F08/F10/F11/F20).

---

## Files You Own (Create/Edit Only These)
- **Models / ViewModels:**
  - Live (`DONE`): `StreamingAvailability.java`, `MediaPlatformSummary.java`, `Review.java`, `MediaReviewSummary.java`, `ReviewForm.java`, `EpisodeReview.java`, `EpisodeReviewSummary.java`, `WatchWrappedViewModels.java`, `AdvisoryViewModels.java`, `ModerationViewModels.java`
- **Controllers:**
  - Live (`DONE`): `PlatformController.java`, `ReviewController.java`, `StatsController.java`, `AdvisoryController.java`, `SpoilerShieldController.java`, `ModerationController.java`
- **Services:**
  - Live (`DONE`): `PlatformService.java`, `ReviewService.java`, `EpisodeReviewService.java`, `WatchWrappedService.java`, `ContentAdvisoryService.java`, `SpoilerModerationService.java`
- **Repositories:**
  - Live (`DONE`): `PlatformRepository.java`, `ReviewRepository.java`, `EpisodeReviewRepository.java`, `WatchWrappedRepository.java`, `AdvisoryRepository.java`, `SpoilerReportRepository.java`
- **Templates, Static Assets, SQL & Tests:**
  - Live (`DONE`): `templates/platforms/index.html`, `templates/platforms/detail.html`, `static/css/f2-platforms.css`, `src/main/resources/sql/f2_seed.sql`, `src/test/java/com/cinecircle/PlatformServiceTest.java`, `templates/reviews/hub.html`, `templates/reviews/detail.html`, `templates/reviews/episode-detail.html`, `static/css/f6-reviews.css`, `static/js/f6-reviews.js`, `src/main/resources/sql/f6_seed.sql`, `src/main/resources/sql/f6_episode_reviews.sql`, `src/test/java/com/cinecircle/ReviewServiceTest.java`, `templates/stats/wrapped.html`, `static/css/f10-stats.css`, `static/js/f10-stats.js`, `src/main/resources/sql/f10_seed.sql`, `src/test/java/com/cinecircle/WatchWrappedServiceTest.java`, `templates/advisory/index.html`, `templates/advisory/detail.html`, `static/css/f15-advisories.css`, `static/js/f15-advisories.js`, `src/main/resources/sql/f15_seed.sql`, `src/test/java/com/cinecircle/ContentAdvisoryServiceTest.java`, `templates/moderation/shield.html`, `templates/moderation/dashboard.html`, `static/css/f17-moderation.css`, `static/js/f17-moderation.js`, `src/main/resources/sql/f17_moderation.sql`, `src/main/resources/sql/f17_seed.sql`, `src/test/java/com/cinecircle/SpoilerModerationServiceTest.java`
