-- ============================================================
-- Feature F17 Demo Seed Data (Neon PostgreSQL Idempotent)
-- Execute AFTER schema.sql / f17_moderation.sql, data.sql, f6_seed.sql, and f16_seed.sql.
-- Preserves F06 unrated Titles #4-#6 invariant for obdhi@cinecircle.com.
-- ============================================================

-- 1. Enrich starter 8 titles with release dates, characters, keywords, and High-Alert showcases
UPDATE media_items SET
    release_date = COALESCE(release_date, DATE '2018-08-24'),
    top_characters = COALESCE(top_characters, 'David Kim, Margot Kim, Detective Rosemary Vick, Peter Kim'),
    keywords = COALESCE(keywords, 'plot twist, disappearance, missing daughter, screenlife'),
    spoiler_alert_mode = 'FORCE_HIGH',
    spoiler_alert_until = CURRENT_DATE + INTERVAL '14 days'
WHERE LOWER(TRIM(title)) = 'searching' AND UPPER(media_type) = 'MOVIE';

UPDATE media_items SET
    release_date = COALESCE(release_date, DATE '2018-09-09'),
    last_air_date = COALESCE(last_air_date, CURRENT_DATE - INTERVAL '12 days'),
    series_status = COALESCE(series_status, 'Returning Series'),
    top_characters = COALESCE(top_characters, 'Joe Goldberg, Guinevere Beck, Peach Salinger, Benji Ashby'),
    keywords = COALESCE(keywords, 'stalker, obsession, murder, betrayal'),
    spoiler_alert_mode = 'FORCE_HIGH',
    spoiler_alert_until = CURRENT_DATE + INTERVAL '14 days'
WHERE LOWER(TRIM(title)) = 'you' AND UPPER(media_type) IN ('SERIES', 'TV');

UPDATE media_items SET
    release_date = COALESCE(release_date, DATE '2015-07-31'),
    top_characters = COALESCE(top_characters, 'Vijay Salgaonkar, Nandini Salgaonkar, IG Meera Deshmukh'),
    keywords = COALESCE(keywords, 'plot twist, murder mystery, alibi, family')
WHERE LOWER(TRIM(title)) = 'drishyam' AND UPPER(media_type) = 'MOVIE';

UPDATE media_items SET
    release_date = COALESCE(release_date, DATE '2020-10-03'),
    last_air_date = COALESCE(last_air_date, CURRENT_DATE - INTERVAL '18 days'),
    series_status = COALESCE(series_status, 'Returning Series'),
    top_characters = COALESCE(top_characters, 'Yuji Itadori, Megumi Fushiguro, Nobara Kugisaki, Satoru Gojo'),
    keywords = COALESCE(keywords, 'curse, sorcerer, supernatural, battle')
WHERE LOWER(TRIM(title)) = 'jujutsu kaisen' AND UPPER(media_type) IN ('SERIES', 'TV');

-- 2. Seed a realistic Quarantined Discussion Post on 'You' (3 reports -> 3.0 wt, ready for Mod Triage & Author Quick-Fix)
INSERT INTO discussion_posts (author_id, media_id, checkpoint_season, checkpoint_episode, content, report_count, report_weight_sum, is_quarantined, moderation_status, risk_score, risk_clues, created_at)
SELECT u.id, m.id, 0, 0,
       'Wait until the season finale when Beck finds Joe''s hidden box above the bathroom ceiling tiles!',
       3, 3.0, TRUE, 'QUARANTINED', 85, 'Character: Beck | Ending: ''season finale''',
       CURRENT_TIMESTAMP - INTERVAL '2 hours'
FROM users u
JOIN media_items m ON LOWER(TRIM(m.title)) = 'you' AND UPPER(m.media_type) IN ('SERIES', 'TV')
WHERE LOWER(TRIM(u.email)) = 'amir@cinecircle.com'
  AND NOT EXISTS (
      SELECT 1 FROM discussion_posts dp
      WHERE dp.author_id = u.id AND dp.media_id = m.id
        AND dp.content LIKE 'Wait until the season finale when Beck finds%'
  );

INSERT INTO spoiler_reports (post_id, target_type, reporter_id, reason, reason_category, suggested_season, suggested_episode, report_weight, resolution_status)
SELECT dp.id, 'DISCUSSION_POST', rep.id, 'Wrong Episode', 'WRONG_CHECKPOINT', 1, 8, 1.0, 'PENDING'
FROM discussion_posts dp
JOIN media_items m ON m.id = dp.media_id AND LOWER(TRIM(m.title)) = 'you'
JOIN users rep ON LOWER(TRIM(rep.email)) IN ('ayman@cinecircle.com', 'obdhi@cinecircle.com', 'noshin@cinecircle.com')
WHERE dp.content LIKE 'Wait until the season finale when Beck finds%'
ON CONFLICT (post_id, reporter_id) DO NOTHING;

-- 3. Mark one existing review on 'Searching' as honest 'Contains Spoilers' so unwatched viewers see the F17 Review Shield
UPDATE reviews r
SET contains_spoilers = TRUE
FROM media_items m, users u
WHERE r.media_id = m.id
  AND r.user_id = u.id
  AND LOWER(TRIM(m.title)) = 'searching'
  AND LOWER(TRIM(u.email)) = 'noshin@cinecircle.com';

-- 4. Seed a Pending Reported Untagged Review on 'Searching' (High-Risk Radar hit)
UPDATE reviews r
SET report_count = GREATEST(r.report_count, 1),
    report_weight_sum = GREATEST(r.report_weight_sum, 1.0),
    risk_score = GREATEST(r.risk_score, 75),
    risk_clues = COALESCE(NULLIF(r.risk_clues, ''), 'Character: Detective Vick | Twist: ''plot twist''')
FROM media_items m, users u
WHERE r.media_id = m.id
  AND r.user_id = u.id
  AND LOWER(TRIM(m.title)) = 'searching'
  AND LOWER(TRIM(u.email)) = 'ayman@cinecircle.com';

INSERT INTO spoiler_reports (review_id, target_type, reporter_id, reason, reason_category, report_weight, resolution_status)
SELECT r.id, 'MEDIA_REVIEW', rep.id, 'Ending / Twist', 'ENDING_TWIST', 1.0, 'PENDING'
FROM reviews r
JOIN media_items m ON m.id = r.media_id AND LOWER(TRIM(m.title)) = 'searching'
JOIN users author ON author.id = r.user_id AND LOWER(TRIM(author.email)) = 'ayman@cinecircle.com'
JOIN users rep ON LOWER(TRIM(rep.email)) = 'amir@cinecircle.com'
WHERE NOT EXISTS (
    SELECT 1 FROM spoiler_reports sr WHERE sr.review_id = r.id AND sr.reporter_id = rep.id
)
LIMIT 1;

-- 5. Seed Starter Trust Events so /spoiler-shield renders a crisp Trust Ledger immediately
INSERT INTO trust_events (user_id, actor_id, delta, resulting_score, event_type, summary, related_media_id, created_at)
SELECT u.id, u.id, 3, u.trust_score, 'HELPFUL_REPORT_CONFIRMED',
       'Confirmed spoiler catch on Drishyam (Moved to Ending & Plot Twists)', m.id,
       CURRENT_TIMESTAMP - INTERVAL '1 day'
FROM users u
JOIN media_items m ON LOWER(TRIM(m.title)) = 'drishyam' AND UPPER(m.media_type) = 'MOVIE'
WHERE LOWER(TRIM(u.email)) IN ('ayman@cinecircle.com', 'obdhi@cinecircle.com')
  AND NOT EXISTS (
      SELECT 1 FROM trust_events te
      WHERE te.user_id = u.id AND te.event_type = 'HELPFUL_REPORT_CONFIRMED'
  );
