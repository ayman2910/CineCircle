-- ============================================================
-- Feature F6 Seed Data (Neon PostgreSQL Idempotent)
-- Populates 15 realistic 5-category reviews across the first 6
-- media_items (ordered by id ASC) for the 4 seeded accounts.
-- Weighted formula: story*0.30 + acting*0.20 + visuals*0.20 + music*0.15 + rewatch*0.15
-- ============================================================

-- 0. Reconcile any drifted stored overall_score rows (e.g., hand-calculated data.sql seed rows)
UPDATE reviews
SET overall_score = ROUND(
        (story_score * 0.30
         + acting_score * 0.20
         + visuals_score * 0.20
         + music_score * 0.15
         + rewatch_score * 0.15)::numeric,
        2
    )::double precision
WHERE ABS(
    overall_score - ROUND(
        (story_score * 0.30
         + acting_score * 0.20
         + visuals_score * 0.20
         + music_score * 0.15
         + rewatch_score * 0.15)::numeric,
        2
    )::double precision
) > 0.001;

WITH ranked_media AS (
    SELECT id, ROW_NUMBER() OVER (ORDER BY id ASC) AS rn
    FROM media_items
    ORDER BY id ASC
    LIMIT 6
),
seed_reviews (
    media_rn,
    user_email,
    story_score,
    acting_score,
    visuals_score,
    music_score,
    rewatch_score,
    review_text,
    is_rewatch,
    watched_date
) AS (
    VALUES
        -- Title #1 (includes Obdhi's initial watch + later rewatch to verify DISTINCT ON and rewatch UX)
        (1, 'ayman@cinecircle.com',  9, 9, 8, 8, 9,  'Super gripping pacing from minute one with sharp twists.', FALSE, DATE '2026-11-10'),
        (1, 'obdhi@cinecircle.com',  9, 8, 8, 7, 8,  'Kept me guessing right up to the final reveal.', FALSE, DATE '2026-11-12'),
        (1, 'noshin@cinecircle.com', 8, 8, 9, 8, 7,  'Clever visual storytelling and relentless momentum throughout.', FALSE, DATE '2026-11-14'),
        (1, 'amir@cinecircle.com',   9, 8, 8, 8, 8,  'Tightly constructed mystery where every clue actually lands.', FALSE, DATE '2026-11-18'),
        (1, 'obdhi@cinecircle.com', 10, 9, 9, 8, 10, 'Second watch catches so many subtle background details; holds up brilliantly.', TRUE, DATE '2026-11-28'),

        -- Title #2
        (2, 'obdhi@cinecircle.com',  9, 9, 9, 10, 9, 'Heartwarming, deeply humane, and carried by an unforgettable score.', FALSE, DATE '2026-11-16'),
        (2, 'ayman@cinecircle.com',  8, 9, 8, 9, 8,  'Warm ensemble chemistry that earns every emotional turn.', FALSE, DATE '2026-11-19'),
        (2, 'noshin@cinecircle.com', 9, 8, 9, 9, 9,  'Cozy cinematography and effortless comfort-watch charm.', FALSE, DATE '2026-11-21'),

        -- Title #3
        (3, 'ayman@cinecircle.com',  9, 10, 8, 9, 10, 'Ultimate comfort watch with standout lead performances.', TRUE, DATE '2026-11-15'),
        (3, 'obdhi@cinecircle.com',  8, 9, 8, 8, 9,  'Gentle humor and grounded family dynamics that feel effortlessly real.', FALSE, DATE '2026-11-22'),
        (3, 'amir@cinecircle.com',   8, 9, 7, 8, 8,  'Character-driven writing that never overplays its sentiment.', FALSE, DATE '2026-11-23'),

        -- Title #4 (kept unrated by obdhi@cinecircle.com so unrated sorting stays testable)
        (4, 'ayman@cinecircle.com', 10, 9, 8, 8, 9,  'Masterclass in escalating tension and airtight plotting.', FALSE, DATE '2026-11-24'),
        (4, 'amir@cinecircle.com',   9, 9, 8, 7, 9,  'Every scene pushes the stakes higher without losing believability.', FALSE, DATE '2026-11-25'),

        -- Title #5 (kept unrated by obdhi@cinecircle.com)
        (5, 'noshin@cinecircle.com', 8, 8, 9, 9, 8,  'Sun-drenched frames, great soundtrack, and genuine camaraderie.', FALSE, DATE '2026-11-26'),

        -- Title #6 (kept unrated by obdhi@cinecircle.com)
        (6, 'amir@cinecircle.com',   7, 7, 7, 6, 7,  'Breezy ensemble comedy with plenty of quick crowd-pleasing laughs.', FALSE, DATE '2026-11-27')
)
INSERT INTO reviews (
    user_id,
    media_id,
    story_score,
    acting_score,
    visuals_score,
    music_score,
    rewatch_score,
    overall_score,
    review_text,
    is_rewatch,
    watched_date
)
SELECT
    u.id,
    rm.id,
    s.story_score,
    s.acting_score,
    s.visuals_score,
    s.music_score,
    s.rewatch_score,
    ROUND(
        (s.story_score * 0.30
         + s.acting_score * 0.20
         + s.visuals_score * 0.20
         + s.music_score * 0.15
         + s.rewatch_score * 0.15)::numeric,
        2
    )::double precision AS overall_score,
    s.review_text,
    s.is_rewatch,
    s.watched_date
FROM seed_reviews s
JOIN ranked_media rm ON rm.rn = s.media_rn
JOIN users u ON LOWER(u.email) = LOWER(s.user_email)
WHERE NOT EXISTS (
    SELECT 1
    FROM reviews r
    WHERE r.user_id = u.id
      AND r.media_id = rm.id
      AND r.is_rewatch = s.is_rewatch
);
