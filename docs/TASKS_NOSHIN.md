# Personal Task Guide — Noshin Noor (24101154)

## Assigned Features (5)
1. **F01 (Module 1):** Movie & Series Catalog with "Vibe" & Runtime Filters
   - Browse/search `media_items` by keyword, genre, custom `vibe_tags`, and `runtime_minutes <= maxRuntime`.
   - Admin/Curator option to import new titles via `TmdbService` and attach custom vibe tags.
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

## Files You Own (Create/Edit Only These)
- **Models / ViewModels:** `TasteMatchViewModels.java`
- **Controllers:** `CatalogController.java`, `TierListController.java`, `TasteMatchController.java`, `LobbyController.java`, `MovieClubController.java`
- **Services:** `CatalogService.java`, `TierListService.java`, `TasteMatchService.java`, `LobbyService.java`, `MovieClubService.java`
- **Repositories:** `TierListRepository.java`, `TasteMatchRepository.java`, `LobbyRepository.java`, `MovieClubRepository.java` (plus inject shared `MediaItemRepository`, `ReviewRepository`, `UserRepository`)
- **Templates:** `templates/catalog/*.html`, `templates/lists/*.html`, `templates/tastematch/*.html`, `templates/lobby/*.html`, `templates/clubs/*.html`
- **Static Assets & Tests:** `static/css/f11-tastematch.css`, `src/test/java/com/cinecircle/TasteMatchServiceTest.java`
