# Personal Task Guide — Noshin Noor (24101154)

## Assigned Features (5)
1. **F01 (Module 1):** Movie & Series Catalog with "Vibe" & Runtime Filters
   - Browse/search `media_items` by keyword, genre, custom `vibe_tags`, and `runtime_minutes <= maxRuntime`.
   - Admin/Curator option to import new titles via `TmdbService` and attach custom vibe tags.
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

## Files You Own (Create/Edit Only These)
- **Controllers:** `CatalogController.java`, `TierListController.java`, `TasteMatchController.java`, `LobbyController.java`, `MovieClubController.java`
- **Services:** `CatalogService.java`, `TierListService.java`, `TasteMatchService.java`, `LobbyService.java`, `MovieClubService.java`
- **Repositories:** `TierListRepository.java`, `LobbyRepository.java`, `MovieClubRepository.java` (plus inject shared `MediaItemRepository`, `ReviewRepository`, `UserRepository`)
- **Templates:** `templates/catalog/*.html`, `templates/lists/*.html`, `templates/tastematch/*.html`, `templates/lobby/*.html`, `templates/clubs/*.html`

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
