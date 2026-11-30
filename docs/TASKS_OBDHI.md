# Personal Task Guide — Suhaila Obdhi (24101193)

## Assigned Features (5)
1. **F02 (Module 1):** "Where to Watch" Streaming Availability & Price Tracker — **DONE**
   - Show platforms (`streaming_availability`) on catalog cards and dedicated title detail pages (`/platforms/media/{mediaId}`), with `Cheapest Rent/Buy` pricing and `Leaving Soon` countdown warnings.
   - Let users toggle owned platforms in `user_subscriptions` (`Netflix`, `Prime Video`, `Chorki`, `Hoichoi`, `Disney+`, `Apple TV+`, `Bongo`, `YouTube`), filter by service/access type/max price/leaving soon/owned subscriptions, and sort by owned services first, cheapest price, leaving soonest, or title.
2. **F06 (Module 2):** 5-Category Breakdown Rating & Review System
   - Form with 5 sliders (1-10): Story/Pacing, Acting, Visuals, Music, Rewatch Value + written review.
   - Service computes weighted `overall_score = (story*0.30) + (acting*0.25) + (visuals*0.15) + (music*0.15) + (rewatch*0.15)` and displays community category averages via `SELECT AVG(...)`.
3. **F10 (Module 2):** Personal "Watch-Wrapped" Stats & Habit Dashboard
   - Read-only dashboard querying `reviews` + `media_items` via SQL `COUNT`, `SUM`, `AVG`, `GROUP BY`.
   - Shows total movies/hours watched, top 3 genres, and user's average rating vs. global community average.
4. **F15 (Module 3):** Parent / Family Content & Trigger-Warning Filter
   - Users vote on advisories (`FAMILY_SAFE`, `AWKWARD_SCENES`, `JUMP_SCARES`, `EXTREME_VIOLENCE`) in `content_advisory_votes`.
   - If >75% vote safe, update `media_items.is_family_safe = true` and provide a "Family-Safe Only" filter.
5. **F17 (Module 4):** Community Spoiler Reporting & Auto-Quarantine Moderation
   - Users click "Report Spoiler" on a `discussion_posts` entry -> inserts into `spoiler_reports` and increments `report_count`.
   - If `report_count >= 3`, auto-set `is_quarantined = true` (blurred).
   - Moderator dashboard to Confirm Spoiler (delete/hide + decrease author `trust_score`) or Dismiss Report (un-blur).

---

## Completed Feature Details — F02 (`DONE`)

- **Live HTTP Routes (`PlatformController` — `@RequestMapping("/platforms")`):**
  - `GET /platforms` (filters: `search`, `mediaType`, `platform`, `accessType`, `maxPrice`, `onlyOwned`, `leavingSoon`, `sortBy`)
  - `POST /platforms/subscriptions` (`platforms` checkbox list; replaces `user_subscriptions` atomically)
  - `GET /platforms/media/{mediaId}` (title streaming availability & price comparison detail page)
  - `POST /platforms/media/{mediaId}/availability` (`platformName`, `accessType`, `price`, optional `leavingDate`)
  - `POST /platforms/media/{mediaId}/availability/{availabilityId}/delete`
- **Created / Updated Files (10 files across Phases 1–3):**
  1. `src/main/java/com/cinecircle/model/StreamingAvailability.java`
  2. `src/main/java/com/cinecircle/model/MediaPlatformSummary.java`
  3. `src/main/java/com/cinecircle/repository/PlatformRepository.java`
  4. `src/main/java/com/cinecircle/service/PlatformService.java`
  5. `src/main/java/com/cinecircle/controller/PlatformController.java`
  6. `src/main/resources/templates/platforms/index.html`
  7. `src/main/resources/templates/platforms/detail.html`
  8. `src/main/resources/static/css/f2-platforms.css`
  9. `src/main/resources/sql/f2_seed.sql`
  10. `docs/TASKS_OBDHI.md`
- **Seed Script Instructions:**
  - Execute `src/main/resources/sql/f2_seed.sql` directly in the **Neon SQL Editor** (standalone and idempotent; uses a `ROW_NUMBER()` CTE + `WHERE NOT EXISTS` across existing `media_items` and resolves starter user emails with `ON CONFLICT (user_id, platform_name) DO NOTHING`).
- **Data Contract Notes for Teammates (F3, F4, F12):**
  - **Canonical `platform_name` values:** `Netflix`, `Prime Video`, `Chorki`, `Hoichoi`, `Disney+`, `Apple TV+`, `Bongo`, `YouTube`.
  - **Matching rule:** Always compare/join `user_subscriptions.platform_name` and `streaming_availability.platform_name` using `LOWER(platform_name)`.
  - **`access_type` values:** `SUBSCRIPTION`, `RENT`, `BUY`, `FREE`.
  - **Leaving Soon data (`F04`):** `streaming_availability.leaving_date` is populated on a subset of `SUBSCRIPTION` listings (`+5 days`, `+14 days`, `+25 days`) for F4's "Leaving Soon" priority boost.

---

## Files You Own (Create/Edit Only These)
- **Models / ViewModels:**
  - Live (`DONE`): `StreamingAvailability.java`, `MediaPlatformSummary.java`
- **Controllers:**
  - Live (`DONE`): `PlatformController.java`
  - Planned: `ReviewController.java`, `StatsController.java`, `AdvisoryController.java`, `ModerationController.java`
- **Services:**
  - Live (`DONE`): `PlatformService.java`
  - Planned: `ReviewService.java`, `WatchWrappedService.java`, `ContentAdvisoryService.java`, `SpoilerModerationService.java`
- **Repositories:**
  - Live (`DONE`): `PlatformRepository.java`
  - Planned: `AdvisoryRepository.java`, `SpoilerReportRepository.java` (plus inject shared `ReviewRepository`, `MediaItemRepository`, `DiscussionPostRepository`, `UserRepository`)
- **Templates, Static Assets & SQL:**
  - Live (`DONE`): `templates/platforms/index.html`, `templates/platforms/detail.html`, `static/css/f2-platforms.css`, `src/main/resources/sql/f2_seed.sql`
  - Planned: `templates/reviews/*.html`, `templates/stats/*.html`, `templates/advisory/*.html`, `templates/moderation/*.html`
