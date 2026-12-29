-- ============================================================
-- Feature F16 Seed Data (Neon PostgreSQL Idempotent)
-- Populates Spoiler-Free, Episode-Locked (TV Series),
-- Ending-Locked (Movies), and Quarantined discussion_posts
-- resolving starter users by LOWER(email) and titles by LOWER(title).
-- ============================================================

WITH seed_defs(author_email, media_title, media_kind, cp_season, cp_episode, body, rep_count, quarantined, mins_ago) AS (
    VALUES
    -- 1. You (SERIES) — Ayman is seeded at S01E02, Obdhi at S01E04 in data.sql
    ('noshin@cinecircle.com', 'You', 'SERIES', 0, 0,
     'Thinking of starting this tonight — is Season 1 fast-paced from the pilot or a slow burn?', 0, FALSE, 240),
    ('ayman@cinecircle.com', 'You', 'SERIES', 0, 0,
     '@Noshin Noor Hooks you in the first ten minutes. Definitely start with headphones on for the narration.', 0, FALSE, 215),
    ('obdhi@cinecircle.com', 'You', 'SERIES', 1, 1,
     'That final shot outside Beck''s apartment window in the Pilot immediately flips the rom-com tone upside down.', 0, FALSE, 185),
    ('ayman@cinecircle.com', 'You', 'SERIES', 1, 2,
     'How Joe casually hosts a normal bookstore shift while Benji is locked in the glass cage downstairs is insane tension.', 0, FALSE, 140),
    ('amir@cinecircle.com', 'You', 'SERIES', 1, 2,
     'And Peach already side-eyeing Joe at the party! You can tell she does not buy his nice-guy act at all.', 1, TRUE, 130),
    ('obdhi@cinecircle.com', 'You', 'SERIES', 1, 3,
     'Beck''s writing workshop critique stung, and Joe trying to "fix" her circle one person at a time is getting creepier.', 0, FALSE, 95),
    ('obdhi@cinecircle.com', 'You', 'SERIES', 1, 4,
     'The Captain turning out to be her estranged dad in Nantucket completely threw me off! Did not expect that misdirect.', 0, FALSE, 60),
    ('noshin@cinecircle.com', 'You', 'SERIES', 1, 8,
     'Wait—that box above the bathroom ceiling tiles in the Season 1 finale?! My jaw hit the floor.', 0, FALSE, 25),

    -- 2. Jujutsu Kaisen (SERIES)
    ('amir@cinecircle.com', 'Jujutsu Kaisen', 'SERIES', 0, 0,
     'MAPPA''s fight choreography and soundtrack make this one of the easiest anime recommendations in the catalog.', 0, FALSE, 310),
    ('ayman@cinecircle.com', 'Jujutsu Kaisen', 'SERIES', 1, 1,
     'Yuji casually breaking school track records before swallowing Sukuna''s finger was hilarious setup.', 0, FALSE, 200),
    ('obdhi@cinecircle.com', 'Jujutsu Kaisen', 'SERIES', 1, 4,
     'First real Domain Expansion appearance in the juvenile detention center! The tone went from shonen fun to pure horror.', 0, FALSE, 85),

    -- 3. Searching (MOVIE) — Reviewed by Ayman, Obdhi, Noshin in data.sql; unreviewed by Amir
    ('amir@cinecircle.com', 'Searching', 'MOVIE', 0, 0,
     'Does the entire movie really take place on computer and phone screens without feeling gimmicky?', 0, FALSE, 300),
    ('noshin@cinecircle.com', 'Searching', 'MOVIE', 0, 0,
     '@Amir Abrar Akib Zero gimmick—the cursor hesitations and deleted text messages tell more story than dialogue.', 0, FALSE, 275),
    ('ayman@cinecircle.com', 'Searching', 'MOVIE', 1, 1,
     'When David recognizes the stock model photo as "fish_n_chips" from Margot''s livestream, every tiny background clue pays off!', 0, FALSE, 110),
    ('obdhi@cinecircle.com', 'Searching', 'MOVIE', 1, 1,
     '@Hossain Ayman And Detective Vick volunteering for the case specifically to steer him away from her son—brilliant twist.', 0, FALSE, 75),

    -- 4. Drishyam (MOVIE) — Unreviewed in starter data.sql so Ending starts locked!
    ('noshin@cinecircle.com', 'Drishyam', 'MOVIE', 0, 0,
     'Perfect family crime thriller—starts warm and domestic, then turns into a chess match in the second half.', 0, FALSE, 420),
    ('obdhi@cinecircle.com', 'Drishyam', 'MOVIE', 1, 1,
     'Rebuilding the entire October 2nd–3rd alibi with real bus tickets, cinema stubs, and the Swami''s satsang was pure genius—and THAT final burial spot under the new police station!', 0, FALSE, 50),

    -- 5. About Time (MOVIE) — Reviewed by Obdhi, unreviewed by Ayman in starter data.sql
    ('obdhi@cinecircle.com', 'About Time', 'MOVIE', 0, 0,
     'Come for the Rachel McAdams romance, stay for one of the warmest father-son stories ever filmed.', 0, FALSE, 500),
    ('obdhi@cinecircle.com', 'About Time', 'MOVIE', 1, 1,
     'That final ping-pong game and beach walk with his dad before his third child is born wrecks me every single rewatch.', 0, FALSE, 150)
)
INSERT INTO discussion_posts (
    author_id,
    media_id,
    checkpoint_season,
    checkpoint_episode,
    content,
    report_count,
    is_quarantined,
    created_at
)
SELECT
    u.id,
    m.id,
    sd.cp_season,
    sd.cp_episode,
    sd.body,
    sd.rep_count,
    sd.quarantined,
    CURRENT_TIMESTAMP - (sd.mins_ago * INTERVAL '1 minute')
FROM seed_defs sd
JOIN users u
  ON LOWER(TRIM(u.email)) = LOWER(sd.author_email)
JOIN LATERAL (
    SELECT mi.id
    FROM media_items mi
    WHERE LOWER(TRIM(mi.title)) = LOWER(sd.media_title)
      AND (
          (sd.media_kind = 'SERIES' AND UPPER(mi.media_type) IN ('SERIES', 'TV'))
          OR (sd.media_kind = 'MOVIE' AND UPPER(mi.media_type) = 'MOVIE')
      )
    ORDER BY mi.id ASC
    LIMIT 1
) m ON TRUE
WHERE NOT EXISTS (
    SELECT 1
    FROM discussion_posts dp
    WHERE dp.media_id = m.id
      AND dp.author_id = u.id
      AND dp.checkpoint_season = sd.cp_season
      AND dp.checkpoint_episode = sd.cp_episode
      AND dp.content = sd.body
);
