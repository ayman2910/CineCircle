# Personal Task Guide — Amir Abrar Akib (24101163)

## 1. Feature Status Overview (5 Assigned Features)

| Feature ID | Sprint | Feature Name | Status | Primary URL Prefix |
| :--- | :--- | :--- | :--- | :--- |
| **F05** | Sprint 1–2 (Module 1) | Franchise & Watch-Order Guide Builder | **DONE** | `/franchises/**` |
| **F08** | Sprint 1–2 (Module 2) | Personal Watch Diary, Rewatch Logger & Calendar Timeline | **DONE** | `/diary/**` |
| **F13** | Sprint 2–4 (Module 3) | Friend Activity Feed & "Ask for a Recommendation" Inbox | **DONE (Merged to `main` — Known Issues Open)** | `/social/**` |
| **F14** | Sprint 2–4 (Module 3) | Direct "Watch-Dare" / Buddy-Watch Tracker | **DONE (Merged to `main` — Known Issues Open)** | `/buddy-watch/**` |
| **F19** | Sprint 2–4 (Module 4) | Head-to-Head Movie Showdowns & Community Awards Brackets | **DONE (Merged to `main` — Known Issues Open)** | `/brackets/**` |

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

### F13 — Friend Activity Feed & "Ask for a Recommendation" Inbox (`DONE` — Known Issues Open)
- **What Is Live:**
  - Friend activity feed (`GET /social`) displaying the 20 newest reviews written by other members (`r.user_id <> ?`) with posters, scores, watched dates, and 140-character review note previews.
  - Recommendation inbox on `/social` listing open recommendation requests (`recommendation_prompts`) with reply counts and top-upvoted suggestion previews.
  - Request creation (`GET /social/prompts/new`, `POST /social/prompts`) with curated vibe tags (`Any`, `Funny`, `Sad`, `Scary`, `Thrilling`, `Cozy`, `Mind-bending`, `Epic`) and 500-character validation.
  - Prompt detail page (`GET /social/prompts/{promptId}`) supporting catalog-linked replies (`POST /social/prompts/{promptId}/replies` into `recommendation_replies`) and session-scoped upvotes (`POST /social/replies/{replyId}/upvote`).
- **Live HTTP Routes (`FeedController` — `@RequestMapping("/social")`):**
  - `GET /social`
  - `GET /social/prompts/new` · `POST /social/prompts` (`promptText`, `vibe`)
  - `GET /social/prompts/{promptId}`
  - `POST /social/prompts/{promptId}/replies` (`mediaId`, `comment`)
  - `POST /social/replies/{replyId}/upvote`
- **Live Files (8 files):**
  - `src/main/java/com/cinecircle/repository/FeedRepository.java` (inner DTOs: `FeedItem`, `PromptRow`, `ReplyItem`)
  - `src/main/java/com/cinecircle/service/FeedService.java` (inner view models: `FeedPage`, `PromptCard`)
  - `src/main/java/com/cinecircle/controller/FeedController.java`
  - `src/main/resources/templates/feed/index.html`
  - `src/main/resources/templates/feed/prompt-form.html`
  - `src/main/resources/templates/feed/prompt-detail.html`
  - `src/main/resources/static/css/f13-feed.css`
  - `src/test/java/com/cinecircle/FeedServiceTest.java`
- **Known Issues & PR Review Findings:**
  - **[Blocker] F17 Spoiler Shield & Quarantine Leak on `/social` (`FeedRepository.findRecentFeedItems()`, `FeedService.getFeed()`, `templates/feed/index.html`):** Selects raw `r.review_text` for `r.user_id <> ?` without checking `r.is_quarantined`, `r.contains_spoilers`, or `r.moderation_status`. Because `QUARANTINED`, `PRE_SHIELDED`, and `contains_spoilers = TRUE` reviews keep their text in `reviews.review_text`, `/social` exposes up to 140 characters of shielded spoilers to every user. *Fix:* Select `r.is_quarantined`, `r.contains_spoilers`, and `r.moderation_status` in `FeedRepository.findRecentFeedItems()` and mask/strip `shortNote` in `FeedService.getFeed()` before rendering.
  - **[Should Fix] Broken Thymeleaf Pluralization (`templates/feed/index.html` lines 41 & 93):** `page.feedCount` and `page.promptCount` inside the ternary expressions are missing `${...}`, so Thymeleaf evaluates them as literals (`false`) and always renders `"1 recent reviews from other members"` and `"1 open requests"`. *Fix:* Wrap the full expression inside one `${...}` (e.g., `th:text="${page.feedCount + (page.feedCount == 1 ? ' recent review from other members' : ' recent reviews from other members')}"`).
  - **[Should Fix] N+1 SQL Queries & Unbounded Prompts Fetch (`FeedRepository.findPrompts()`, `FeedService.getPromptCards()`):** `findPrompts()` has no `LIMIT`, and `getPromptCards()` calls `findRepliesByPromptId()` inside a loop (`1 + N` Neon PostgreSQL round-trips per `GET /social`). *Fix:* Add a `LIMIT` and aggregate reply count + top reply in one SQL query (or batch-fetch replies for the returned prompt IDs).
  - **[Should Fix] Session Upvote Guard Edge Cases (`FeedController.upvote()`, `templates/feed/prompt-detail.html`):** Uses a non-thread-safe `HashSet` in `HttpSession`, mutates it before `feedService.upvote(replyId)` (which is not wrapped in `try/catch`), and does not pass `f13UpvotedReplies` to `prompt-detail.html` to disable/mark already-upvoted buttons.
  - **[Minor] Trailing-Slash Route (`FeedController`):** `@GetMapping` omits `{"", "/"}`, so `/social/` returns `404` in Spring Boot 3 (sidebar link uses `/social`).

### F14 — Direct "Watch-Dare" / Buddy-Watch Tracker (`DONE` — Known Issues Open)
- **What Is Live:**
  - Buddy-watch dashboard (`GET /buddy-watch`) separating requests into Received and Sent columns with status pills (`Waiting for reply` / `PROPOSED`, `Watching together` / `ACCEPTED`, `Declined` / `DECLINED`) and optional watch-by dates.
  - Invite creation form (`GET /buddy-watch/new` with optional `?receiverId=...&mediaId=...`, `POST /buddy-watch`) with member dropdown, catalog dropdown, optional deadline, duplicate-pair check, and self-invite validation.
  - Receiver-only Accept (`POST /buddy-watch/{watchId}/accept`) and Decline (`POST /buddy-watch/{watchId}/decline`) actions.
- **Live HTTP Routes (`BuddyWatchController` — `@RequestMapping("/buddy-watch")`):**
  - `GET /buddy-watch`
  - `GET /buddy-watch/new` (`?receiverId=...&mediaId=...`) · `POST /buddy-watch` (`receiverId`, `mediaId`, `deadline`)
  - `POST /buddy-watch/{watchId}/accept`
  - `POST /buddy-watch/{watchId}/decline`
- **Live Files (7 files):**
  - `src/main/java/com/cinecircle/repository/BuddyWatchRepository.java` (inner DTO: `BuddyWatchRow`)
  - `src/main/java/com/cinecircle/service/BuddyWatchService.java` (inner view model: `BuddyWatchPage`)
  - `src/main/java/com/cinecircle/controller/BuddyWatchController.java`
  - `src/main/resources/templates/buddy-watch/index.html`
  - `src/main/resources/templates/buddy-watch/form.html`
  - `src/main/resources/static/css/f14-buddy-watch.css`
  - `src/test/java/com/cinecircle/BuddyWatchServiceTest.java`
- **Known Issues & PR Review Findings:**
  - **[Blocker — Spec Completeness] Blind-Review Hiding & Side-by-Side Comparison Missing (`BuddyWatchRepository`, `BuddyWatchService`):** Never reads/updates `buddy_watches.is_comparison_unlocked` and never injects `ReviewRepository`. Accepted watches only display a static `"Watching together"` badge with no blind-review hiding or unlocked side-by-side comparison card once both buddies submit ratings.
  - **[Bug] Declined Invites Permanently Block Re-Inviting (`BuddyWatchRepository.existsForPair()`):** Checks across all statuses without excluding `DECLINED`, so once a buddy declines a title, that pair can never buddy-watch that title again.
  - **[Concurrency] Non-Atomic Accept/Decline Update (`BuddyWatchRepository.updateStatus()`):** Updates `WHERE id = ?` without `AND receiver_id = ? AND status = 'PROPOSED'`, allowing a double-click race to overwrite status.
  - **[Minor UX] Past Deadlines & Form Reset (`BuddyWatchService.parseDeadline()`, `BuddyWatchController.sendRequest()`):** Past watch-by dates are accepted, and validation errors redirect to `/buddy-watch/new` without preserving the user's selected member, title, or deadline.

### F19 — Head-to-Head Movie Showdowns & Community Awards Brackets (`DONE` — Known Issues Open)
- **What Is Live:**
  - Single 8-film knockout showdown (`GET /brackets`) auto-seeded from the first 8 catalog titles with non-blank `poster_path` (`tournament_brackets`, `bracket_matchups`).
  - Matchup voting (`POST /brackets/{matchupId}/vote` with `side=a|b`) where 3 total votes decide a matchup and automatically advance round winners (`Round 1 (4) -> Round 2 (2) -> Final (1) -> Champion`).
  - Last-voted match breakdown with percentage bars and a bracket reset endpoint (`POST /brackets/start-over`).
- **Live HTTP Routes (`BracketController` — `@RequestMapping("/brackets")`):**
  - `GET /brackets`
  - `POST /brackets/{matchupId}/vote` (`side=a|b`)
  - `POST /brackets/start-over`
- **Live Files (6 files):**
  - `src/main/java/com/cinecircle/repository/BracketRepository.java` (inner DTOs: `BracketRow`, `MatchupRow`, `FilmRow`)
  - `src/main/java/com/cinecircle/service/BracketService.java` (inner view models: `BracketPage`, `MatchupView`)
  - `src/main/java/com/cinecircle/controller/BracketController.java`
  - `src/main/resources/templates/brackets/index.html`
  - `src/main/resources/static/css/f19-brackets.css`
  - `src/test/java/com/cinecircle/BracketServiceTest.java`
- **Known Issues & PR Review Findings:**
  - **[Concurrency] Non-Transactional Voting & Round Advancement Race (`BracketService.vote()` / `advance()`, `BracketRepository.addVote()` / `setWinner()`):** Has no `@Transactional` boundary and no `AND winner_media_id IS NULL` guard, so simultaneous votes or double-clicks on the 3rd vote can exceed 3 votes or insert duplicate next-round matchups.
  - **[Security & Destructive Reset Bug] Unprotected Reset + Premature Delete (`BracketController.startOver()`, `BracketService.startOver()`):** Any logged-in `VIEWER` can wipe the tournament via `POST /brackets/start-over` (no `ADMIN`/`MODERATOR` role check); furthermore, `BracketService.startOver()` deletes all matchups *before* checking `films.size() < 8`, leaving a blank broken bracket if fewer than 8 poster-bearing films exist.
  - **[UI Gap] No Bracket Tree / Round Overview (`templates/brackets/index.html`):** Only renders the single active duel and the single `"Last match voted"` card instead of showing the full Quarterfinals -> Semifinals -> Final progression.
  - **[UI Copy Bug] Hardcoded Vote-Countdown Text (`templates/brackets/index.html` line 150):** Always renders `"The match is still open. Two more votes can change this."` even after 2 votes have already been cast (when only 1 vote remains).

---

## 3. Assigned Feature Completion Summary

All **5 assigned features (`F05`, `F08`, `F13`, `F14`, `F19`)** are implemented and merged on `main`. Open PR review blockers and follow-up fixes for **F13**, **F14**, and **F19** are tracked under their respective **Known Issues & PR Review Findings** sections above.

---

## 4. Files Owned by Amir (Updated & Accurate)

- **Controllers:**
  - Live (`DONE`): `FranchiseController.java`, `DiaryController.java`, `FeedController.java`, `BuddyWatchController.java`, `BracketController.java`
- **Models:**
  - Live (`DONE`): `FranchiseGuide.java`, `FranchiseGuideItem.java` *(F13/F14/F19 DTOs & view models live as static inner classes in their respective repositories and services)*
- **Services:**
  - Live (`DONE`): `FranchiseService.java`, `DiaryService.java`, `FeedService.java`, `BuddyWatchService.java`, `BracketService.java`
- **Repositories:**
  - Live (`DONE`): `FranchiseRepository.java`, `FeedRepository.java`, `BuddyWatchRepository.java`, `BracketRepository.java` (plus injects shared `MediaItemRepository`, `ReviewRepository`, `UserRepository`)
- **Templates, Static Assets & Tests:**
  - Live (`DONE`): `templates/franchises/*.html`, `static/css/f5-franchises.css`, `templates/diary/*.html`, `static/css/f8-diary.css`, `templates/feed/*.html`, `static/css/f13-feed.css`, `templates/buddy-watch/*.html`, `static/css/f14-buddy-watch.css`, `templates/brackets/index.html`, `static/css/f19-brackets.css`, `src/test/java/com/cinecircle/FranchiseServiceTest.java`, `src/test/java/com/cinecircle/FeedServiceTest.java`, `src/test/java/com/cinecircle/BuddyWatchServiceTest.java`, `src/test/java/com/cinecircle/BracketServiceTest.java`
