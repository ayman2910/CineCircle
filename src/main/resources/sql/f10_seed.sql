-- ============================================================
-- Feature F10 Optional Demo Seed Data (Neon PostgreSQL Idempotent)
-- Populates multi-month 2026 + historical 2025 reviews strictly on
-- media_items rows rn >= 7 (ORDER BY id ASC) so F06's intentionally
-- unrated Titles #4-#6 for obdhi@cinecircle.com stay untouched.
--
-- Also preserves F08 Watch Diary invariants: obdhi@cinecircle.com's
-- rewatch on rn = 7 (2026-12-06) pairs with an earlier first-watch
-- on rn = 7 (2026-07-18), and contrasting peer scores on rn = 7
-- light up the "Your Spicy Take" Circle divergence card immediately.
-- ============================================================

WITH ranked_media AS (
    SELECT id, ROW_NUMBER() OVER (ORDER BY id ASC) AS rn
    FROM media_items
),
seed_wrapped_reviews (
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
        -- Historical 2025 entry for obdhi@cinecircle.com (enables 2025 year pill + 12-month partial span notice)
        (8,  'obdhi@cinecircle.com',  9, 8, 9, 9, 9,  'Electric animation, crisp choreography, and a killer soundtrack.', FALSE, DATE '2025-11-18'),

        -- Paired first-watch + later rewatch on rn = 7 (F08 diary delta + F10 Most Rewatched + Last 30 Days)
        (7,  'obdhi@cinecircle.com',  8, 8, 9, 8, 8,  'Addictive psychological hooks and razor-sharp suspense.', FALSE, DATE '2026-07-18'),
        (7,  'obdhi@cinecircle.com',  9, 10, 9, 9, 9, 'Even tighter on a second watch — caught every subtle foreshadowing beat.', TRUE,  DATE '2026-12-06'),

        -- Contrasting peer scores on rn = 7 so "Your Spicy Take" surfaces immediately (+1.85 Unapologetic Champion)
        (7,  'ayman@cinecircle.com',  7, 7, 8, 7, 7,  'Fun twists, though a few plot turns stretched credibility for me.', FALSE, DATE '2026-08-08'),
        (7,  'amir@cinecircle.com',   8, 7, 8, 7, 7,  'Entertaining binge with strong pacing, slightly uneven mid-season.', FALSE, DATE '2026-09-05'),

        -- Multi-month Saturday screenings on TMDB-imported titles rn = 9..12 (safely skipped on minimal 8-row DBs)
        (9,  'obdhi@cinecircle.com',  9, 9, 8, 8, 9,  'Saturday night standout — memorable ensemble chemistry throughout.', FALSE, DATE '2026-06-13'),
        (10, 'obdhi@cinecircle.com',  8, 9, 9, 8, 8,  'Gorgeous framing and tactile worldbuilding that sticks with you.', FALSE, DATE '2026-08-22'),
        (11, 'obdhi@cinecircle.com',  9, 8, 9, 9, 8,  'Atmospheric slow burn with an unforgettable final twenty minutes.', FALSE, DATE '2026-09-12'),
        (12, 'obdhi@cinecircle.com',  8, 9, 8, 9, 9,  'Effortless comfort watch with sharp dialogue and warm pacing.', FALSE, DATE '2026-10-10'),

        -- Additional Circle peer benchmarks on rn = 8..10
        (8,  'noshin@cinecircle.com', 9, 8, 10, 9, 9, 'Phenomenal visual direction and relentless momentum.', FALSE, DATE '2026-07-25'),
        (9,  'ayman@cinecircle.com',  8, 8, 8, 8, 8,  'Solid weekend pick with well-earned emotional payoff.', FALSE, DATE '2026-08-15'),
        (10, 'noshin@cinecircle.com', 9, 9, 9, 8, 9,  'Stunning cinematography and a score worth replaying.', FALSE, DATE '2026-10-03')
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
FROM seed_wrapped_reviews s
JOIN ranked_media rm ON rm.rn = s.media_rn AND rm.rn >= 7
JOIN users u ON LOWER(u.email) = LOWER(s.user_email)
WHERE NOT EXISTS (
    SELECT 1
    FROM reviews r
    WHERE r.user_id = u.id
      AND r.media_id = rm.id
      AND r.watched_date = s.watched_date
      AND r.is_rewatch = s.is_rewatch
);
