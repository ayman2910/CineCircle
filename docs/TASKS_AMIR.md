# Personal Task Guide — Amir Abrar Akib (24101163)

## 1. Feature Status Overview (5 Assigned Features)

| Feature ID | Sprint | Feature Name | Status | Primary URL Prefix |
| :--- | :--- | :--- | :--- | :--- |
| **F05** | Sprint 1–2 (Module 1) | Franchise & Watch-Order Guide Builder | **DONE** | `/franchises/**` |
| **F08** | Sprint 1–2 (Module 2) | Personal Watch Diary, Rewatch Logger & Calendar Timeline | **DONE** | `/diary/**` |
| **F13** | Sprint 2–4 (Module 3) | Friend Activity Feed & "Ask for a Recommendation" Inbox | **PLANNED** | `/social/**` |
| **F14** | Sprint 2–4 (Module 3) | Direct "Watch-Dare" / Buddy-Watch Tracker | **PLANNED** | `/buddy-watch/**` |
| **F19** | Sprint 2–4 (Module 4) | Head-to-Head Movie Showdowns & Community Awards Brackets | **PLANNED** | `/brackets/**` |

---

## 2. Completed Feature Details & Live File Inventory

### F05 — Franchise & Watch-Order Guide Builder (`DONE`)
- **What Is Live:**
  - Full franchise guide index (`GET /franchises`) listing all multi-part guides sorted alphabetically with per-user title count, watched count (from `reviews`), and automatic completion percentage.
  - Guide detail workspace (`GET /franchises/{id}`) supporting live toggling between **Release Order** (`?order=release`) and **Chronological Order** (`?order=chronological`), inline catalog title search (`?query=...`, excluding titles already in the guide, up to 24 results), batch adding titles (up to 50 per request), up/down manual reordering within the active order (`POST /franchises/{id}/order`), and item removal with gap-free renumbering.
  - Full guide CRUD (`GET /franchises/new`, `POST /franchises`, `GET /franchises/{id}/edit`, `POST /franchises/{id}`, `POST /franchises/{id}/delete`) with `ON DELETE CASCADE` on `franchise_guide_items` and graceful flash-message handling for invalid IDs or inputs.
  - *Known Scope Note:* Because `franchise_guides` has no `creator_id` column in `schema.sql`, guide edits/deletes are currently available to any authenticated user.
- **Live HTTP Routes (`FranchiseController` — `@RequestMapping("/franchises")`):**
  - `GET /franchises`
  - `GET /franchises/new` · `POST /franchises`
  - `GET /franchises/{id}` (`?order=release|chronological&query=...`)
  - `GET /franchises/{id}/edit` · `POST /franchises/{id}`
  - `POST /franchises/{id}/delete`
  - `POST /franchises/{id}/items` (`mediaIds`, `order`)
  - `POST /franchises/{id}/items/{itemId}/delete` (`order`)
  - `POST /franchises/{id}/order` (`itemId`, `direction=up|down`, `order`)
- **Live Files:**
  - `src/main/java/com/cinecircle/model/FranchiseGuide.java`
  - `src/main/java/com/cinecircle/model/FranchiseGuideItem.java`
  - `src/main/java/com/cinecircle/repository/FranchiseRepository.java`
  - `src/main/java/com/cinecircle/service/FranchiseService.java`
  - `src/main/java/com/cinecircle/controller/FranchiseController.java`
  - `src/main/resources/templates/franchises/list.html`
  - `src/main/resources/templates/franchises/detail.html`
  - `src/main/resources/templates/franchises/form.html`
  - `src/main/resources/static/css/f5-franchises.css`
  - `src/test/java/com/cinecircle/FranchiseServiceTest.java`

### F08 — Personal Watch Diary, Rewatch Logger & Calendar Timeline (`DONE`)
- **What Is Live:**
  - Monthly calendar timeline (`GET /diary`, optional `?month=YYYY-MM`) rendering a Monday-first calendar grid with per-day watch/rewatch entries, monthly KPIs (entry count, unique titles, rewatches), previous/next month navigation, and the 8 most recent diary entries.
  - Dedicated watch & rewatch logger (`GET /diary/new` with optional `?mediaId=...&rewatch=true`, `POST /diary`) inserting a new dated row into `reviews` (`watched_date`, `is_rewatch`) using the exact F06 5-category weighted formula (`story*0.30 + acting*0.20 + visuals*0.20 + music*0.15 + rewatch*0.15`) without overwriting prior watches.
  - Per-title watch history & rewatch rating delta view (`GET /diary/title/{mediaId}`) displaying chronological first-watch vs. latest-rewatch entries and the computed score delta.
- **Live HTTP Routes (`DiaryController` — `@RequestMapping("/diary")`):**
  - `GET /diary` (`?month=YYYY-MM`)
  - `GET /diary/new` (`?mediaId=...&rewatch=true|false`) · `POST /diary`
  - `GET /diary/title/{mediaId}`
- **Live Files:**
  - `src/main/java/com/cinecircle/service/DiaryService.java`
  - `src/main/java/com/cinecircle/controller/DiaryController.java`
  - `src/main/resources/templates/diary/index.html`
  - `src/main/resources/templates/diary/form.html`
  - `src/main/resources/templates/diary/title.html`
  - `src/main/resources/static/css/f8-diary.css`

---

## 3. Remaining Assigned Features (Planned)

1. **F13 (Module 3 — `/social/**`):** Friend Activity Feed & "Ask for a Recommendation" Inbox
   - Display recent reviews from other users and allow posting recommendation requests (`recommendation_prompts`).
   - Friends attach catalog movies as replies (`recommendation_replies`) and upvote suggestions.
2. **F14 (Module 3 — `/buddy-watch/**`):** Direct "Watch-Dare" / Buddy-Watch Tracker
   - Two users pair up on a movie (`buddy_watches`). Keep individual reviews hidden until both submit ratings, then unlock a side-by-side comparison card.
3. **F19 (Module 4 — `/brackets/**`):** Head-to-Head Movie Showdowns & Community Awards Brackets
   - Knockout tournament brackets (`tournament_brackets`, `bracket_matchups`) advancing winners from Quarterfinals -> Semifinals -> Winner.

---

## 4. Files Owned by Amir (Updated & Accurate)

- **Controllers:**
  - Live (`DONE`): `FranchiseController.java`, `DiaryController.java`
  - Planned: `FeedController.java`, `BuddyWatchController.java`, `BracketController.java`
- **Models:**
  - Live (`DONE`): `FranchiseGuide.java`, `FranchiseGuideItem.java`
- **Services:**
  - Live (`DONE`): `FranchiseService.java`, `DiaryService.java`
  - Planned: `FeedService.java`, `BuddyWatchService.java`, `BracketService.java`
- **Repositories:**
  - Live (`DONE`): `FranchiseRepository.java` (plus injects shared `MediaItemRepository`, `ReviewRepository`, `UserRepository`)
  - Planned: `FeedRepository.java`, `BuddyWatchRepository.java`, `BracketRepository.java`
- **Templates, Static Assets & Tests:**
  - Live (`DONE`): `templates/franchises/*.html`, `static/css/f5-franchises.css`, `templates/diary/*.html`, `static/css/f8-diary.css`, `src/test/java/com/cinecircle/FranchiseServiceTest.java`
  - Planned: `templates/feed/*.html`, `templates/buddy/*.html`, `templates/brackets/*.html`
