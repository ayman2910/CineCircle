# Personal Task Guide — Noshin Noor (24101154)

## Assigned Features (5)
1. **F01 (Module 1):** Movie & Series Catalog with "Vibe" & Runtime Filters — **DONE** (`feat-noshin-f1`)
   - Browse/search `media_items` by keyword, custom `vibe_tags`, media type (`ALL`, `MOVIE`, `SERIES`), and `runtime_minutes <= maxRuntime`.
   - Admin/Curator option to import new titles via `TmdbService` and attach custom vibe tags (future phase/route; not added in F1 Phases 1–3).
2. **F09 (Module 2):** Custom Ranked Lists & Tier-List Builder
   - Create ordered Top-10 or S/A/B/C/D tier lists (`custom_lists`, `custom_list_items`).
   - Show "You have seen X% of this list" by checking viewer's `reviews` and support 1-click Fork/Clone.
3. **F11 (Module 3):** Friend "Taste-Match" Compatibility Engine
   - Compare two users' 5-category ratings in `reviews` to compute a 0-100% Taste Match score.
   - Highlight "Movies You Both Loved" (both >= 8) and "Biggest Disagreements" (gap >= 4).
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
- **Models:** `CatalogFilter.java`, `CatalogPage.java`
- **Controllers:** `CatalogController.java`, `TierListController.java`, `TasteMatchController.java`, `LobbyController.java`, `MovieClubController.java`
- **Services:** `CatalogService.java`, `TierListService.java`, `TasteMatchService.java`, `LobbyService.java`, `MovieClubService.java`
- **Repositories:** `CatalogRepository.java`, `TierListRepository.java`, `LobbyRepository.java`, `MovieClubRepository.java` (plus inject shared `MediaItemRepository`, `ReviewRepository`, `UserRepository`)
- **Templates & Static Assets:** `templates/catalog/index.html`, `static/css/f1-catalog.css`, `static/js/f1-catalog.js`, `src/main/resources/sql/f1_seed.sql`, `templates/lists/*.html`, `templates/tastematch/*.html`, `templates/lobby/*.html`, `templates/clubs/*.html`
