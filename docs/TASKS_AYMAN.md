# Personal Task Guide — Hossain Ayman (24101407)

## 1. Feature Status Overview (5 Assigned Features)

| Feature ID | Sprint | Feature Name | Status | Primary URL Prefix |
| :--- | :--- | :--- | :--- | :--- |
| **F07** | Sprint 1 (Module 2) | TV Series Episode Tracker & Binge-Pace Calculator | **DONE (Merged to `main`)** | `/episodes/**` |
| **F03** | Sprint 2–4 (Module 1) | "What Should I Watch Tonight?" Personal Recommender | **DONE** | `/tonights-pick/**` |
| **F04** | Sprint 2–4 (Module 1) | Smart Watchlist & Priority Queue | **DONE** | `/watchlist/**` |
| **F16** | Sprint 2–4 (Module 4) | Spoiler-Locked Episode & Ending Discussion Threads | **DONE** | `/discussions/**` |
| **F20** | Sprint 2–4 (Module 4) | Seasonal Watch Challenges & Milestone Badges | **DONE** | `/challenges/**` |

---

## 2. Completed Feature Details & Live File Inventory (Agent Handoff Notes)

### F07 — TV Series Episode Tracker & Binge-Pace Calculator (`DONE`)
- **What Is Live:**
  - Per-user episode tracking dashboard (`GET /episodes`) with watch-status filter pills (`ALL`, `WATCHING`, `ON_HOLD`, `COMPLETED`, `DROPPED`), live status counts, tracked show cards (`completed_at` / `updated_at` activity stamps, 30-day stale `WATCHING` nudges, Show Creator, language, `series_status`, and `Returning Series` new-episode re-sync hints), and untracked catalog browsing (`Start Tracking`, creator/language search, and pre-sync TMDB season/episode counts).
  - Series detail tracker (`GET /episodes/{seriesId}`) with optional dark-scrim `backdrop_path` hero banner, creator/language/`series_status`/`last_air_date` metadata, new-episode re-sync callout, season-grouped episode checklists, sequential checkpoint checkoffs, step-back undo when toggling the current checkpoint, auto-completion (`COMPLETED`) on the final episode (and auto-revert to `WATCHING` when stepping back), plus one-click `+1 Next Episode` advancement.
  - Remaining-time and daily binge-pace calculator (zero-division safe across empty episode lists, completed series, unset target dates, overdue targets, finish-today targets, and multi-day targets).
  - Live TMDB v3 season/episode sync (`EpisodeTmdbSyncService`) fetching `/tv/{tmdbId}` and `/tv/{tmdbId}/season/{seasonNumber}` while strictly excluding `season_number == 0` (Specials) so F16's `(0, 0)` spoiler-free baseline stays clean.
  - Neon PostgreSQL query optimization: `GET /episodes` executes at most 3 feature queries total (`findAllSeriesWithEpisodeCounts` via `LEFT JOIN`, `findAllProgressByUserId`, and bulk `findEpisodesBySeriesIds` via `ANY(?)` when tracked series exist); `upsertEpisodes` uses a single PostgreSQL `UNNEST(...)` round-trip; `startTracking`, `updateSettingsIfSeriesExists`, and `resetProgressIfSeriesExists` run single-query `INSERT ... ON CONFLICT` statements.
  - Idempotent fallback seed SQL seeding Seasons 1 & 2 episodes for starter TV series in `data.sql` (`You`, `Jujutsu Kaisen`).
- **Live HTTP Routes (`EpisodeController` — `@RequestMapping("/episodes")`):**
  - `GET /episodes` (`?status=ALL|WATCHING|ON_HOLD|COMPLETED|DROPPED`)
  - `GET /episodes/{seriesId}`
  - `POST /episodes/{seriesId}/track`
  - `POST /episodes/{seriesId}/check` (`seasonNumber`, `episodeNumber`, optional `returnTo`)
  - `POST /episodes/{seriesId}/next` (optional `returnTo`)
  - `POST /episodes/{seriesId}/settings` (`watchStatus`, optional `targetFinishDate`)
  - `POST /episodes/{seriesId}/sync`
  - `POST /episodes/{seriesId}/reset`
  - `POST /episodes/{seriesId}/remove`
- **Live Files:**
  - `src/main/java/com/cinecircle/model/Episode.java`
  - `src/main/java/com/cinecircle/model/EpisodeProgress.java`
  - `src/main/java/com/cinecircle/model/EpisodeViewModels.java`
  - `src/main/java/com/cinecircle/repository/EpisodeRepository.java`
  - `src/main/java/com/cinecircle/service/EpisodeService.java`
  - `src/main/java/com/cinecircle/service/EpisodeTmdbSyncService.java`
  - `src/main/java/com/cinecircle/controller/EpisodeController.java`
  - `src/main/resources/templates/episodes/dashboard.html`
  - `src/main/resources/templates/episodes/tracker.html`
  - `src/main/resources/static/css/f7-episodes.css`
  - `src/main/resources/static/js/f7-episodes.js`
  - `src/main/resources/sql/f7_seed.sql`
- **Data Contract Note for Teammates / Agents:**
  - `episodes` is shared catalog data (`UNIQUE (series_media_id, season_number, episode_number)`), with Season 0 Specials excluded during TMDB sync.
  - `episode_progress` is per-user (`UNIQUE (user_id, series_media_id)`) storing `highest_season`, `highest_episode`, `watch_status` (`WATCHING`, `ON_HOLD`, `DROPPED`, `COMPLETED`), and `target_finish_date` — this is the checkpoint source consumed later by F16 spoiler-locking.
  - `EpisodeProgress.java` preserves full backward compatibility (all original fields, getters, and setters plus an explicit default constructor and `getCheckpointLabel()`) with the existing shared `EpisodeProgressRepository.java`.

### F03 — "What Should I Watch Tonight?" Personal Recommender (`DONE`)
- **What Is Live:**
  - Interactive **3-question cinema concierge** (`GET /tonights-pick`) with a progressive Step `1 → 2 → 3` flow plus a 1-click **"Surprise Me Now"** shortcut and an Answer Recap + Quick Tweaks bar (`Language`, `Era`, `Only on My Platforms`) on the results screen:
    - **Step 1 (Vibe & Genres):** 8 curated visual mood cards (pick up to 3) + mixable catalog Genre chips (pick up to 3) — users can select moods only, genres only, or **both together**.
    - **Step 2 (Time & Commitment):** 6 plain-English commitment cards (`Quick Movie <= 100m`, `Classic Movie Night <= 135m`, `Epic Movie`, `Finished Series / Miniseries`, `Any Bingeable Series`, `Open to Anything`) + optional exact minute cap.
    - **Step 3 (Who's Watching):** 5 living-room safety scenarios (`Just Me`, `Friends / Date Night`, `With Parents`, `Family & Kids`, `Late-Night Chill`) enforcing live `certification` + F15 `content_advisory_votes` trigger protection (`AWKWARD_SCENES`, `JUMP_SCARES`, `EXTREME_VIOLENCE`).
  - **Non-Monotonous 4-Pillar Scoring Engine** (`RecommendationService`) with clickable **`"Why X%?"`** 4-bar breakdown: Vibe/Genre combo & runtime/room fit, Bayesian TMDB quality prior blended with canonical F06 Circle ratings + log-popularity tie-breaker, multi-dimensional personal taste (all genres + `original_language` + shrunk/capped director & top-cast affinity), streaming readiness, and additive `+5` Watchlist / `+4` Active Joined F20 Challenge synergy (reusing `ChallengeService.checkMediaMetadataConstraints` read-only).
  - **Deterministic Curated Trio & Safe Fallback:** Orders picks in batches of 3 (`#1 Best Match`, `#2 Strong Runner-Up` avoiding duplicate franchise/director/genre-set, `#3 Hidden Gem` / `Wildcard`) with `← Previous 3` and `Not Feeling These? Show Next 3 →` cycling; strictly protects room safety & time/commitment in fallback (padding only mood/genre slots badged `Closest Fit`).
  - **Neon PostgreSQL Query Efficiency:** Quiz entry runs **2 lightweight RTTs** (0 candidate/availability scans); Results runs at most **3 RTTs** (single CTE excluding `reviews` + `episode_progress` with inline pre-deduped `streaming_availability` and F15 tallies, expanded `UNION ALL` taste profile, and 1 indexed active F20 criteria query).
  - **Step 0 Prerequisite (`TmdbService.deriveInitialFamilySafe` + `step0_family_safe_backfill.sql`):** Certification-first `is_family_safe` derivation (never raw `Animation`), fixed `findMediaMissingEnrichedMetadata()` (dropped `top_characters IS NULL` loop trap), and idempotent Neon backfill preserving all community `FAMILY_SAFE` votes.
- **Live HTTP Routes (`RecommendController` — `@RequestMapping("/tonights-pick")`):**
  - `GET /tonights-pick` (Quiz entry, `?surprise=1`, `?edit=1`, or `?submitted=1&moods=...&genres=...&commitment=...&customMaxRuntime=...&company=...&language=...&era=...&onlyOwned=...&offset=0`; legacy `?mood=...&maxRuntime=...&familySafe=...&mediaType=...` links remain supported)
- **Live Files:**
  - `src/main/java/com/cinecircle/model/RecommendationRequest.java`
  - `src/main/java/com/cinecircle/model/RecommendationCandidate.java`
  - `src/main/java/com/cinecircle/model/UserTasteProfile.java`
  - `src/main/java/com/cinecircle/model/CatalogMoodOptions.java`
  - `src/main/java/com/cinecircle/model/RecommendationPick.java`
  - `src/main/java/com/cinecircle/repository/RecommendRepository.java`
  - `src/main/java/com/cinecircle/service/RecommendationService.java`
  - `src/main/java/com/cinecircle/controller/RecommendController.java`
  - `src/main/resources/templates/recommender/index.html`
  - `src/main/resources/static/css/f3-recommend.css`
  - `src/main/resources/static/js/f3-recommend.js`
- **Data Contract Note for Teammates / Agents:**
  - F03 is strictly read-only across existing tables (`media_items`, `reviews`, `watchlist_items`, `user_subscriptions`, `streaming_availability`) with zero schema changes; the one-click `Save to Watchlist` action posts directly to F04's `POST /watchlist/add` endpoint with `returnTo`.
  - Excludes titles already reviewed by the current user (`reviews.user_id`), deduplicates rewatches via F6's `DISTINCT ON (user_id, media_id)` convention, and matches `user_subscriptions` against `streaming_availability` case-insensitively via `LOWER(platform_name)` per F2's contract.

### F04 — Smart Watchlist & Priority Queue (`DONE`)
- **What Is Live:**
  - Smart priority queue dashboard (`GET /watchlist`) with 4 segmented tabs (`active`, `ready`, `buzz`, `archived`), 5 sorts (`priority`, `streamable`, `rating`, `shortest`, `recent`), inline queue filtering (`q`), and a searchable quick-add catalog picker (`addQuery`, capped at `24` unqueued picks by default or `48` matching results when filtering + `POST /watchlist/add`).
  - Automatic 180-day stale-item archiving executed at dashboard load (`autoArchiveStaleItems`) with a live notification banner showing `autoArchivedCount` and direct navigation to Archived (`Restore & Refresh` resets `last_interacted_at`).
  - Rebalanced 0–100 priority engine (`WatchlistPriorityService`, zero artificial clamping, zero `leaving_date` dependency) rounded to 1 decimal and persisted via single-round-trip `UNNEST`: Circle / Quality Rating (`0–40` pts; full `40` ceiling when Circle peers rate it, or Bayesian `tmdb_rating` + `tmdb_vote_count` prior `10–26` pts when unrated to eliminate flat `65.0` ties), Streaming Readiness (`30` pts owned `SUBSCRIPTION`/`FREE`, `20` pts non-owned `FREE`, `10` pts `RENT`/`BUY` or non-owned `SUBSCRIPTION`, `0` pts unmapped), Circle Buzz (`0–13` pts: `3.5` pts/peer capped at `10.5` + `2.5` pts 14-day trending bonus), Freshness Decay (`12 -> 0` pts over 180 days), and Personal Taste & Active F20 Challenge tie-breaker (`0–5` pts: `+3.0` active joined challenge via `ChallengeService.checkMediaMetadataConstraints` + `0–2.5` genre/language affinity with clickable `Advances <Challenge>` and taste pills).
  - Richer inline queue & Quick-Add search across `director`, `original_language` (ISO code & display name), and `top_cast`, 1-click **Watch Trailer** (`trailer_key`) on queue cards, `TMDB` badge on unrated cards, and TMDB fallback in `sort=rating`.
  - Surfaces `"Watched — Remove?"` one-click removal callout whenever the user has already logged a row in `reviews` (without auto-deleting), plus cross-feature deep links to `/platforms/media/{id}`, `/reviews/media/{id}`, and `/episodes/{id}` (when `SERIES`/`TV`).
  - Neon PostgreSQL query efficiency: `autoArchiveStaleItems`, single-CTE `findUserWatchlistEntries` (including `MAX(watched_date)` for peer recency), single-round-trip `UNION ALL` + `ANY(?)` `findSubscriptionsAndAvailability`, single `UNNEST` `batchUpdatePriorityScores` (only when scores drift), and capped `findCatalogNotInWatchlist` with zero SQL queries inside Java loops.
  - Idempotent Neon seed SQL (`src/main/resources/sql/f4_seed.sql`): run in the **Neon SQL Editor** after `data.sql` and `f6_seed.sql` (and live TMDB provider sync / `f2_seed.sql`); dynamically resolves `ayman@cinecircle.com` and `obdhi@cinecircle.com` via `LOWER(email)` and seeds 3 Ready-on-Owned-Plans active titles, 3 Circle-Buzz / Watched / Unrated contrast active titles, and 2 backdated stale titles (`last_interacted_at = CURRENT_TIMESTAMP - INTERVAL '195 days'`, `is_archived = FALSE`) using `ON CONFLICT (user_id, media_id) DO NOTHING`.
- **Live HTTP Routes (`WatchlistController` — `@RequestMapping("/watchlist")`):**
  - `GET /watchlist` (`?tab=active|ready|buzz|archived&sort=priority|streamable|rating|shortest|recent&q=...&addQuery=...`)
  - `POST /watchlist/add` (`mediaId`, optional `returnTo`, `tab`, `sort`, `q`)
  - `POST /watchlist/{watchlistId}/bump` (`tab`, `sort`, `q`, optional `returnTo`)
  - `POST /watchlist/{watchlistId}/archive` (`tab`, `sort`, `q`, optional `returnTo`)
  - `POST /watchlist/{watchlistId}/restore` (`tab`, `sort`, `q`, optional `returnTo`)
  - `POST /watchlist/{watchlistId}/remove` (`tab`, `sort`, `q`, optional `returnTo`)
- **Live Files:**
  - `src/main/java/com/cinecircle/model/WatchlistItem.java`
  - `src/main/java/com/cinecircle/model/WatchlistEntry.java`
  - `src/main/java/com/cinecircle/model/WatchlistCatalogOption.java`
  - `src/main/java/com/cinecircle/repository/WatchlistRepository.java`
  - `src/main/java/com/cinecircle/service/WatchlistPriorityService.java`
  - `src/main/java/com/cinecircle/controller/WatchlistController.java`
  - `src/main/resources/templates/watchlist/index.html`
  - `src/main/resources/static/css/f4-watchlist.css`
  - `src/main/resources/static/js/f4-watchlist.js`
  - `src/main/resources/sql/f4_seed.sql`
- **Data Contract Note for Teammates / Agents:**
  - **Reusable Add-to-Watchlist Contract:** Any teammate view can submit a CSRF-safe `POST /watchlist/add` form with `mediaId` and a relative `returnTo` path (validated strictly to start with `/` and NOT `//`, otherwise falling back to `/watchlist`).
  - **Circle Peer & Subscription Matching:** Circle peer stats aggregate other registered users (`reviews.user_id <> currentUser.id`) deduplicated via F6's `DISTINCT ON (user_id, media_id)` convention, and `user_subscriptions` vs `streaming_availability` matches case-insensitively via `LOWER(platform_name)` per F2's contract.

### F16 — Spoiler-Locked Episode & Ending Discussion Threads (`DONE`)
- **What Is Live:**
  - Spoiler-safe discussion hub (`GET /discussions`) powered by a single Neon PostgreSQL CTE rollup query (`DiscussionRepository.findHubMediaRollups`), featuring a personalized `"Continue Discussing"` shelf (synced with `episode_progress` and `reviews`, displaying live safe vs. locked post counts), segmented scopes (`active`, `series`, `movies`, `all`), search (`q`, indexed across title, genre, vibe tags, director, top cast, and original language), 4 sorts (`recent`, `most_discussed`, `unlocked`, `title`), and 24-card pagination.
  - Unified TV Series & Movie discussion thread workspace (`GET /discussions/media/{mediaId}`) with optional dark-scrim `backdrop_path` detail hero, language pill, and director/creator credits (piggybacked on `findUserTitleContext` with 0 extra Neon RTTs): TV Series bind comments to `Spoiler-Free General` `(0, 0)` or per-episode checkpoints `S01E01..SnnEnn` gated against F07 `episode_progress` (honoring `watch_status = 'COMPLETED'`), while Movies bind comments to `Spoiler-Free / Pre-Watch` `(0, 0)` or `Ending & Plot Twists` `(1, 1)` gated against `reviews` watch status (or explicit session ending confirmation).
  - Server-side spoiler & quarantine stripping (`SpoilerGuardService`): locked and `is_quarantined = TRUE` posts return `visibleContent = null` on the server so zero spoiler text leaks into HTML source, rendering blurred shield cards with 1-click monotonic forward catch-up (`POST .../catch-up` / `+1 Unlock Next`) and a deliberate two-step `"Peek Anyway"` session override (`POST .../peek` / `unpeek`).
  - Smart auto-tag composer defaulting to the viewer's current checkpoint, optional automatic Episode Tracker advancement when posting on a newly watched TV episode, 1-click `@AuthorName` room reply pre-fill, author-scoped inline edit / spoiler-tag fix / delete, and inline `Load Episodes from TMDB` (`EpisodeTmdbSyncService`) for unsynced bulk-imported TV series without orphaning existing posts.
  - Cross-feature link (`Discuss Episodes`) added to F07 `templates/episodes/tracker.html`, plus idempotent starter seed `src/main/resources/sql/f16_seed.sql`.
- **Live HTTP Routes (`DiscussionController` — `@RequestMapping("/discussions")`):**
  - `GET /discussions` (`?scope=active|series|movies|all&sort=recent|most_discussed|unlocked|title&q=...&page=1`)
  - `GET /discussions/media/{mediaId}` (`?room=SAFE|S00E00|ENDING|S01E01...&editPostId=...`)
  - `POST /discussions/media/{mediaId}/posts` (`checkpointKey`, `content`, `autoUpdateProgress`, `confirmWatchedEnding`, `returnRoom`)
  - `POST /discussions/media/{mediaId}/posts/{postId}/edit` (`checkpointKey`, `content`, `returnRoom`)
  - `POST /discussions/media/{mediaId}/posts/{postId}/delete` (`returnRoom`)
  - `POST /discussions/media/{mediaId}/posts/{postId}/peek` (`returnRoom`)
  - `POST /discussions/media/{mediaId}/posts/{postId}/unpeek` (`returnRoom`)
  - `POST /discussions/media/{mediaId}/catch-up` (`seasonNumber`, `episodeNumber`, `returnRoom`)
  - `POST /discussions/media/{mediaId}/next-episode` (`returnRoom`)
  - `POST /discussions/media/{mediaId}/sync-episodes` (`returnRoom`)
- **Live Files:**
  - `src/main/java/com/cinecircle/model/DiscussionViewModels.java`
  - `src/main/java/com/cinecircle/repository/DiscussionRepository.java`
  - `src/main/java/com/cinecircle/service/SpoilerGuardService.java`
  - `src/main/java/com/cinecircle/controller/DiscussionController.java`
  - `src/main/resources/templates/discussions/hub.html`
  - `src/main/resources/templates/discussions/thread.html`
  - `src/main/resources/static/css/f16-discussions.css`
  - `src/main/resources/static/js/f16-discussions.js`
  - `src/main/resources/sql/f16_seed.sql`
  - `src/test/java/com/cinecircle/SpoilerGuardServiceTest.java`
- **Data Contract Note for Teammates / Agents (F17 Compatibility):**
  - Canonical `discussion_posts` coordinates: `(0, 0)` = Spoiler-Free across both Movies and TV Series; `(season >= 1, episode >= 1)` = TV Episode checkpoint; `(1, 1)` = Movie Ending & Plot Twists.
  - Shared `DiscussionPost.java` and `DiscussionPostRepository.java` remain untouched to guarantee zero merge conflict with F17 (`SpoilerModerationService` / `ModerationController`). `SpoilerGuardService` honors `discussion_posts.is_quarantined = TRUE` automatically by masking quarantined posts behind a community quarantine warning for all non-authors.

### Team Lead Shared Infrastructure Completed (`DONE` — Merged to `main`)
- **Logged-In Slide-Over Sidebar Navigation:**
  - **Live Files:**
    - `src/main/resources/templates/fragments/navbar.html`
    - `src/main/resources/static/css/style.css`
    - `src/main/resources/static/js/sidebar.js`
  - **Handoff Rule for Teammates / Agents:** Every page that includes `th:replace="~{fragments/navbar :: navbar}"` automatically receives the top navbar and the authenticated slide-over sidebar drawer (`#ccSidebar`) with pre-wired links for Home (`/`) and all 20 feature routes (`/tmdb/search`, `/catalog`, `/platforms`, `/tonights-pick`, `/watchlist`, `/franchises`, `/episodes`, `/reviews`, `/diary`, `/lists`, `/watch-wrapped`, `/taste-match`, `/lobby`, `/social`, `/buddy-watch`, `/advisories`, `/discussions`, `/clubs`, `/brackets`, `/challenges`), plus `Episodes` (`/episodes`) in the top bar for logged-in users. **Teammates and their AI agents must NOT edit `navbar.html` or `style.css` to add nav links.**
- **TMDB Catalog Search, Curated Bulk Import & Live Watch Providers Sync:**
  - **Live Files:**
    - `src/main/java/com/cinecircle/service/TmdbService.java`
    - `src/main/java/com/cinecircle/controller/TmdbCatalogController.java`
    - `src/main/java/com/cinecircle/repository/TmdbCatalogRepository.java`
    - `src/main/resources/templates/tmdb/search.html`
    - `src/main/resources/static/css/tmdb-search.css`
  - **Live Routes & Data Contract:**
    - `GET /tmdb/search`: Action-first TMDB search gateway showing collision-safe local catalog matching (`{mediaType}:{tmdbId}`), `+ Add to Watchlist` (`POST /watchlist/add` with `returnTo`), `Rate / Review` (`/reviews/media/{id}`), `Where to Watch` (`/platforms/media/{id}`), `Track Episodes` (`/episodes/{id}`), and an `ADMIN`/`MODERATOR`-only Catalog Curation strip.
    - `POST /tmdb/import`: Supports `nextAction` (`catalog`, `watchlist`, `review`, `platforms`, `episodes`), fetches full details plus `append_to_response=watch/providers,credits` in one HTTP call (capturing up to 3 canonical genres, canonical country, `original_language`, and `director`/creator), and stores real `streaming_availability` rows automatically.
    - `POST /tmdb/bulk-import` & `GET /tmdb/bulk-import`: `ADMIN`/`MODERATOR`-gated curated importer (`target=350` default, `10..500` clamped; legacy `pages` supported as `pages * 40`) drawing round-robin across popular, top-rated, dedicated Bangladesh (`BD`), `IN|BD` regional, Anime TV, Thriller/Mystery, Comedy/Romance, Family/Animation, and Drama/Crime feeds using batched PostgreSQL `UNNEST` inserts and collision-safe `movie-`/`tv-` prefixing on ID collisions.
    - `POST /tmdb/sync-providers` & `GET /tmdb/sync-providers`: `ADMIN`/`MODERATOR`-gated batch sync refreshing `streaming_availability` from live TMDB `watch/providers` (`BD -> IN -> US` region fallback), normalizing canonical platform names (`Netflix`, `Prime Video`, `Chorki`, `Hoichoi`, `Disney+`, `Apple TV+`, `Bongo`, `YouTube`, `Max`, `Crunchyroll`, `Hulu`, `Paramount+`, `MUBI`, `ZEE5`, `SonyLIV`, `JioCinema`), and mapping `flatrate` -> `SUBSCRIPTION` (`0.00`), `free`/`ads` -> `FREE` (`0.00`), `rent` -> `RENT` (`NULL`), `buy` -> `BUY` (`NULL`).
    - `POST /tmdb/sync-metadata` & `GET /tmdb/sync-metadata`: `ADMIN`/`MODERATOR`-gated 1-click batch enrichment backfilling multi-genre, canonical country, `original_language`, `director`, and missing `poster_path` values via a single `UNNEST` `UPDATE`.
    - Imported TV shows are saved in `media_items` with `media_type = 'SERIES'`; feature SQL queries should filter defensively using `UPPER(media_type) IN ('SERIES', 'TV')`.

### F20 — Seasonal Watch Challenges & Milestone Badges (`DONE`)
- **What Is Live:**
  - Seasonal Watch Challenges Hub (`GET /challenges` across `live`, `mine`, `upcoming`, and `ended` tabs) featuring Bronze / Silver / Gold medallion tiers, animated SVG progress rings, mini 3x3 Bingo previews, zero-division-safe pace readouts, one-time Projector-Gold Unlock Celebration banners, and a 3-slot Pinned Showcase & Milestone ribbon.
  - Interactive 3x3 Cinema Bingo (`GET /challenges/{id}` for `challenge_format = 'BINGO'`) powered by an exact 9-cell branch-and-bound solver (`< 0.05 ms`) guaranteeing 1 unique title fills at most 1 square while maximizing completed 3-in-a-row lines (`1 line = Bronze`, `3 lines = Silver`, `8 lines / Blackout = Gold`).
  - Rich normalized rule engine supporting genre/vibe, canonical country/region, `original_language` (`bn`, `ja`, `ko`, or `NON_ENGLISH`), `director`/creator, curated pools (`challenge_pool_items`), release year range, movie-only runtime limits, family-safe status, owned streaming subscriptions, critique length, `media_id` deduplication + rewatch policies, 24h UTC opening-night grace buffer (`Q3`), and windowed TV series completions via F07 `episode_progress.completed_at`.
  - `"Help Me Finish"` personalized unwatched picks ranked by owned subscriptions, active Watchlist queue, Circle rating, Bayesian TMDB rating + vote-count tie-breaker (`m = 250`, `C = 6.6`), and shortest runtime—with `"%.1f TMDB"` fallback badges, 1-click **Watch Trailer** (`trailer_key`) links, smart `"New Stamp: <Country>"` filtering on `Passport Season`, 1-click `+ Save to Watchlist` (`POST /watchlist/add` + `returnTo`), live catalog feasibility counts, 1-rule Near-Miss hints, Ended Season Finale Recaps, and an `ADMIN`/`MODERATOR` `"Duplicate for Next Season"` cloner.
  - Social Trophy Cabinet (`GET /challenges/badges` and `?user={friendId}`) showcasing seasonal medallions plus **20 always-on Lifetime Milestone Badges** across F04, F05, F06, F07, F15, and F16 (including *Polyglot Viewer* and *Auteur Devotee* naming your qualifying director), Circle rarity %, 3-slot Signature Showcase pinning, and shared badge comparisons with Circle friends.
  - Cloud Neon PostgreSQL efficiency: 8 B-Tree indexes in `f20_challenges.sql`, 3 read round-trips on `GET /challenges` (tagged `UNION ALL` cross-feature snapshot), zero loop queries, and zero steady-state writes (`UNNEST` upsert runs only when progress or tiers change).
- **Live HTTP Routes (`ChallengeController` — `@RequestMapping("/challenges")`):**
  - `GET /challenges` (`?tab=live|mine|upcoming|ended`)
  - `GET /challenges/{id}` (`?cell=0..8`)
  - `GET /challenges/badges` (`?user={optionalFriendUserId}`)
  - `POST /challenges/{id}/join` (optional `returnTo`)
  - `POST /challenges/{id}/leave` (soft-leave preserving permanent earned tiers)
  - `POST /challenges/celebrated` (optional `returnTo`)
  - `POST /challenges/badges/pin` (`slot` `1..3`, `badgeKey`)
  - `POST /challenges/badges/unpin` (`slot` `1..3`)
  - `POST /challenges/{id}/duplicate` (`title`, `seasonLabel`, `startDate`, `endDate` — `ADMIN`/`MODERATOR`)
- **Live Files:**
  - `src/main/java/com/cinecircle/model/ChallengeViewModels.java`
  - `src/main/java/com/cinecircle/repository/ChallengeRepository.java`
  - `src/main/java/com/cinecircle/service/ChallengeService.java`
  - `src/main/java/com/cinecircle/controller/ChallengeController.java`
  - `src/main/resources/templates/challenges/hub.html`
  - `src/main/resources/templates/challenges/detail.html`
  - `src/main/resources/templates/challenges/badges.html`
  - `src/main/resources/static/css/f20-challenges.css`
  - `src/main/resources/static/js/f20-challenges.js`
  - `src/main/resources/sql/f20_challenges.sql`
  - `src/main/resources/sql/f20_seed.sql`
  - `src/test/java/com/cinecircle/ChallengeServiceTest.java`
- **Neon SQL Setup Order:**
  - Execute `src/main/resources/sql/f20_challenges.sql` in the **Neon SQL Editor** first (idempotent DDL + 8 B-Tree indexes; also appended to `schema.sql`), followed by `src/main/resources/sql/f20_seed.sql` (preserves Obdhi's F06 unrated Titles `#4–#6` invariant).

---

## 3. Assigned Feature Completion Summary

All **5 assigned features (`F07`, `F03`, `F04`, `F16`, `F20`)** plus shared TMDB catalog & sidebar infrastructure are **`DONE`**.

---

## 4. Files Owned by Ayman (Updated & Accurate)

- **Controllers:**
  - Live (`DONE`): `EpisodeController.java`, `TmdbCatalogController.java` (shared TMDB catalog import), `RecommendController.java`, `WatchlistController.java`, `DiscussionController.java`, `ChallengeController.java`
- **Models / ViewModels:**
  - Live (`DONE`): `Episode.java`, `EpisodeProgress.java`, `EpisodeViewModels.java`, `RecommendationRequest.java`, `RecommendationCandidate.java`, `UserTasteProfile.java`, `CatalogMoodOptions.java`, `RecommendationPick.java`, `WatchlistItem.java`, `WatchlistEntry.java`, `WatchlistCatalogOption.java`, `DiscussionViewModels.java`, `ChallengeViewModels.java`
- **Services:**
  - Live (`DONE`): `EpisodeService.java`, `EpisodeTmdbSyncService.java`, `RecommendationService.java`, `WatchlistPriorityService.java`, `SpoilerGuardService.java`, `ChallengeService.java`
- **Repositories:**
  - Live (`DONE`): `EpisodeRepository.java`, `TmdbCatalogRepository.java` (shared TMDB catalog import), `RecommendRepository.java`, `WatchlistRepository.java`, `DiscussionRepository.java`, `ChallengeRepository.java`
- **Templates, Static Assets & SQL:**
  - Live (`DONE`): `templates/episodes/dashboard.html`, `templates/episodes/tracker.html`, `static/css/f7-episodes.css`, `static/js/f7-episodes.js`, `src/main/resources/sql/f7_seed.sql`, `templates/recommender/index.html`, `static/css/f3-recommend.css`, `static/js/f3-recommend.js`, `templates/watchlist/index.html`, `static/css/f4-watchlist.css`, `static/js/f4-watchlist.js`, `src/main/resources/sql/f4_seed.sql`, `templates/discussions/hub.html`, `templates/discussions/thread.html`, `static/css/f16-discussions.css`, `static/js/f16-discussions.js`, `src/main/resources/sql/f16_seed.sql`, `templates/challenges/hub.html`, `templates/challenges/detail.html`, `templates/challenges/badges.html`, `static/css/f20-challenges.css`, `static/js/f20-challenges.js`, `src/main/resources/sql/f20_challenges.sql`, `src/main/resources/sql/f20_seed.sql` (plus shared `templates/tmdb/search.html`, `static/css/tmdb-search.css`, `static/js/sidebar.js`)
