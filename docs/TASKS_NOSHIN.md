# Personal Task Guide — Noshin Noor (24101154)

## Assigned Features (5)
1. **F01 (Module 1):** Movie & Series Catalog with "Vibe" & Runtime Filters — **DONE** (`feat-noshin-f1`)
   - Browse/search `media_items` by keyword, custom `vibe_tags`, media type (`ALL`, `MOVIE`, `SERIES`), and `runtime_minutes <= maxRuntime`.
   - Admin/Curator option to import new titles via `TmdbService` and attach custom vibe tags (future phase/route; not added in F1 Phases 1–3).
2. **F09 (Module 2):** Custom Ranked Lists & Tier-List Builder
   - Create ordered Top-10 or S/A/B/C/D tier lists (`custom_lists`, `custom_list_items`).
   - Show "You have seen X% of this list" by checking viewer's `reviews` and support 1-click Fork/Clone.
3. **F11 (Module 3):** Friend "Taste-Match" Compatibility Engine — **DONE**
   - Compare two users' 5-category ratings in `reviews` to compute a 0-100% Taste Match score.
   - Highlight "Movies You Both Loved" (both >= 8) and "Biggest Disagreements" (gap >= 4).
   - **Live Route:** `GET /taste-match` (and `/taste-match/`, optional `?friendId=`).
   - **Scoring Formula:**
     - Shared titles = `media_id`s rated by both users (deduplicated to each user's latest review via PostgreSQL `DISTINCT ON (r.user_id, r.media_id)` ordered by `r.watched_date DESC, r.created_at DESC, r.id DESC`).
     - Per shared title: `d` = mean of the 5 absolute category differences; `similarity = 1 - d / 9`; `ratingScore = 100 * mean(similarity)`.
     - Genre profile per user: comma-separated genres (trimmed, case-insensitive, blanks ignored) over all rated titles with `overallPoints >= 700` (`30*story + 20*acting + 20*visuals + 15*music + 15*rewatch`); `genreScore = 100 * cosineSimilarity` (`null` if either profile is empty).
     - Final score: `round(0.75 * ratingScore + 0.25 * genreScore)` computed in unrounded `double` precision (or `round(ratingScore)` if `genreScore` is `null`; `null` if no shared titles), clamped to `0..100` and rounded only when storing into `Integer` fields.
     - Highlights: `lowConfidence` when `sharedCount` is 1 or 2; `bothLoved` (`overallPoints >= 800`, max 8); `disagreements` (`abs diff >= 400`, max 8); ordered 5-category averages (`Story`, `Acting`, `Visuals`, `Music`, `Rewatch Value`); top 3 `sharedGenres`.
   - **Database Access:** Strictly read-only — reads ONLY `users` (`id`, `name`), `reviews` (5 category scores + timestamps/IDs, never `review_text`), and `media_items` (`title`, `media_type`, `release_year`, `poster_path`, `genre`). Executes at most 3 SQL queries per request (including user lookup).
   - **Live F11 Files:**
     - `src/main/java/com/cinecircle/model/TasteMatchViewModels.java`
     - `src/main/java/com/cinecircle/repository/TasteMatchRepository.java`
     - `src/main/java/com/cinecircle/service/TasteMatchService.java`
     - `src/main/java/com/cinecircle/controller/TasteMatchController.java`
     - `src/main/resources/templates/tastematch/index.html`
     - `src/main/resources/static/css/f11-tastematch.css`
     - `src/test/java/com/cinecircle/TasteMatchServiceTest.java`
   - **Pending Merge Note:** F1 and F9 branches are pushed to GitHub and not yet merged into `main`; Ayman must merge **F1 first**, followed by **F9**, preserving both feature documentation sections in `docs/TASKS_NOSHIN.md`.
4. **F12 (Module 3):** Pre-Watch Group "Movie Picker" Lobby
   - Host opens a room (`group_lobbies`, `lobby_members`), hides titles any member already reviewed, filters by shared subscriptions.
   - Members vote (`YES=2`, `OKAY=1`, `VETO=-999`) in `lobby_votes` to lock the winning movie.
5. **F18 (Module 4):** Weekly Movie Club & Poll Manager
   - Moderators create themed clubs (`movie_clubs`), run weekly nomination/voting polls, set Movie of the Week for 7 days, and open club discussion.

---

## Completed Feature Details — F01 (`DONE` — `feat-noshin-f1`)
- **Live HTTP Route (`CatalogController` — `@RequestMapping("/catalog")`):**
  - `GET /catalog` (and `GET /catalog/`)
  - Query parameters (all optional): `q` (keyword, max 100 chars), `vibe` (case-insensitive whitelisted vibe tag), `maxRuntime` (`Integer`, accepted between `30` and `400`; preset options: `90`, `110`, `130`, `150`, `180`), `type` (`ALL`, `MOVIE`, `SERIES`), `page` (0-based `int`, default `0`; out-of-range pages clamp once to `totalPages - 1`).
- **Files Created (Phases 1–3):**
  - Phase 1 (Data & SQL):
    - `src/main/java/com/cinecircle/model/CatalogFilter.java`
    - `src/main/java/com/cinecircle/model/CatalogPage.java`
    - `src/main/java/com/cinecircle/repository/CatalogRepository.java`
    - `src/main/resources/sql/f1_seed.sql`
  - Phase 2 (Service & Controller):
    - `src/main/java/com/cinecircle/service/CatalogService.java`
    - `src/main/java/com/cinecircle/controller/CatalogController.java`
  - Phase 3 (View, Assets & Docs):
    - `src/main/resources/templates/catalog/index.html`
    - `src/main/resources/static/css/f1-catalog.css`
    - `src/main/resources/static/js/f1-catalog.js`
- **Data-Contract Notes:**
  - Reads `media_items` only (at most 3 SQL queries per normal page load: 1 for `findAllVibeTags()`, 2 for `search()` + count; 1 extra query only when clamping an out-of-range page).
  - `media_items.vibe_tags` is a comma-separated string (split and trimmed in the template, capped at 3 pills per card).
  - `SERIES` and `TV` (case-insensitive) both count as **Series** in queries and UI badges.
  - `src/main/resources/sql/f1_seed.sql` only fills empty `vibe_tags` rows without overwriting existing tags.

---

## Files You Own (Create/Edit Only These)
- **Models / ViewModels:** `TasteMatchViewModels.java`
- **Models:** `CatalogFilter.java`, `CatalogPage.java`
- **Controllers:** `CatalogController.java`, `TierListController.java`, `TasteMatchController.java`, `LobbyController.java`, `MovieClubController.java`
- **Services:** `CatalogService.java`, `TierListService.java`, `TasteMatchService.java`, `LobbyService.java`, `MovieClubService.java`
- **Repositories:** `TierListRepository.java`, `TasteMatchRepository.java`, `LobbyRepository.java`, `MovieClubRepository.java` (plus inject shared `MediaItemRepository`, `ReviewRepository`, `UserRepository`)
- **Templates:** `templates/catalog/*.html`, `templates/lists/*.html`, `templates/tastematch/*.html`, `templates/lobby/*.html`, `templates/clubs/*.html`
- **Static Assets & Tests:** `static/css/f11-tastematch.css`, `src/test/java/com/cinecircle/TasteMatchServiceTest.java`

---

## Completed Feature Details — F09 (`DONE` — `feat-noshin-f9`)

- **Live HTTP Routes (`TierListController` — `@RequestMapping("/lists")`):**
  - `GET /lists` and `GET /lists/` — lists dashboard (`myLists`, `communityLists`)
  - `GET /lists/{id}` (optional `?q=...`) — list detail, ranked/tier board, and owner-only title search
  - `POST /lists/create` (`title`, `listType`) — create a new `RANKED` or `TIER` list
  - `POST /lists/{id}/items` (`mediaId`, optional `q`) — add a catalog title to an owned list
  - `POST /lists/{id}/items/{itemId}/remove` — remove an item and re-pack rank positions
  - `POST /lists/{id}/items/{itemId}/move` (`direction=up|down`) — reorder a `RANKED` list item
  - `POST /lists/{id}/items/{itemId}/tier` (`tier=S|A|B|C|D|NONE`) — assign or clear a `TIER` list item bucket
  - `POST /lists/{id}/clone` — copy any list and its items to the current user's lists
  - `POST /lists/{id}/delete` — delete an owned list
- **Files Created Across All Three Phases:**
  - Phase 1: `src/main/java/com/cinecircle/model/TierListViewModels.java`, `src/main/java/com/cinecircle/repository/TierListRepository.java`
  - Phase 2: `src/main/java/com/cinecircle/service/TierListService.java`, `src/main/java/com/cinecircle/controller/TierListController.java`
  - Phase 3: `src/main/resources/templates/tierlists/index.html`, `src/main/resources/templates/tierlists/detail.html`, `src/main/resources/static/css/f9-tierlists.css`, `src/main/resources/static/js/f9-tierlists.js`, `docs/TASKS_NOSHIN.md`
- **Data-Contract Notes:**
  - Reads and writes `custom_lists` and `custom_list_items` (read-only joins against `users`, `media_items`, `reviews`, and `episode_progress`).
  - `"watched"` means a `reviews` row for the viewer OR an `episode_progress` row with `watch_status = 'COMPLETED'`.
  - `list_type` values are `RANKED` and `TIER`.
  - `tier_label` is `S`, `A`, `B`, `C`, `D`, or `NULL` (unranked).
  - There is no `UNIQUE` constraint on `custom_list_items`, so uniqueness per `(list_id, media_id)` is enforced in the add SQL (`WHERE NOT EXISTS (...)`).
  - Limits are `30` lists per user and `50` titles per list.
- **Repositories:** `CatalogRepository.java`, `TierListRepository.java`, `LobbyRepository.java`, `MovieClubRepository.java` (plus inject shared `MediaItemRepository`, `ReviewRepository`, `UserRepository`)
- **Templates & Static Assets:** `templates/catalog/index.html`, `static/css/f1-catalog.css`, `static/js/f1-catalog.js`, `src/main/resources/sql/f1_seed.sql`, `templates/lists/*.html`, `templates/tastematch/*.html`, `templates/lobby/*.html`, `templates/clubs/*.html`
