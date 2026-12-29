-- =====================================================================
-- Feature F15 Seed Script: Living-Room & Trigger-Safety Advisories
-- Standalone & idempotent for direct execution in Neon SQL Editor.
-- Run after schema.sql and data.sql.
-- =====================================================================

WITH starter_users AS (
    SELECT
        MAX(CASE WHEN LOWER(email) = 'ayman@cinecircle.com' THEN id END) AS u_ayman,
        MAX(CASE WHEN LOWER(email) = 'obdhi@cinecircle.com' THEN id END) AS u_obdhi,
        MAX(CASE WHEN LOWER(email) = 'noshin@cinecircle.com' THEN id END) AS u_noshin,
        MAX(CASE WHEN LOWER(email) = 'amir@cinecircle.com' THEN id END) AS u_amir
    FROM users
),
ranked_media AS (
    SELECT id, ROW_NUMBER() OVER (ORDER BY id ASC) AS rn
    FROM media_items
),
target_media AS (
    SELECT
        MAX(CASE WHEN rn = 1 THEN id END) AS m1, -- Searching (Verified 100% safe, Mild jump scares)
        MAX(CASE WHEN rn = 2 THEN id END) AS m2, -- About Time (Verified 100% safe, All clear)
        MAX(CASE WHEN rn = 3 THEN id END) AS m3, -- Piku (Verified 100% safe, All clear)
        MAX(CASE WHEN rn = 4 THEN id END) AS m4, -- Drishyam (Exact 75% boundary: 3/4 safe -> FALSE; Obdhi can flip to 100% live!)
        -- rn = 5 (Zindagi Na Milegi Dobara) intentionally left unvoted to demonstrate TMDB Estimate vs Community Verified
        MAX(CASE WHEN rn = 6 THEN id END) AS m6, -- We're the Millers (0% safe, Flagged Awkward Scenes)
        MAX(CASE WHEN rn = 7 THEN id END) AS m7, -- You (0% safe, Flagged Awkward + Violence)
        MAX(CASE WHEN rn = 8 THEN id END) AS m8  -- Jujutsu Kaisen (25% safe, Flagged Extreme Violence)
    FROM ranked_media
),
seed_votes (user_id, media_id, warning_category, is_safe_vote) AS (
    -- Title #1: Searching (4/4 Family-Safe, Clear awkward/violence, 1/4 mild jump scares)
    SELECT u_ayman,  m1, 'FAMILY_SAFE',      TRUE  FROM starter_users, target_media UNION ALL
    SELECT u_obdhi,  m1, 'FAMILY_SAFE',      TRUE  FROM starter_users, target_media UNION ALL
    SELECT u_noshin, m1, 'FAMILY_SAFE',      TRUE  FROM starter_users, target_media UNION ALL
    SELECT u_amir,   m1, 'FAMILY_SAFE',      TRUE  FROM starter_users, target_media UNION ALL
    SELECT u_ayman,  m1, 'AWKWARD_SCENES',   TRUE  FROM starter_users, target_media UNION ALL
    SELECT u_obdhi,  m1, 'AWKWARD_SCENES',   TRUE  FROM starter_users, target_media UNION ALL
    SELECT u_noshin, m1, 'AWKWARD_SCENES',   TRUE  FROM starter_users, target_media UNION ALL
    SELECT u_amir,   m1, 'AWKWARD_SCENES',   TRUE  FROM starter_users, target_media UNION ALL
    SELECT u_ayman,  m1, 'JUMP_SCARES',      TRUE  FROM starter_users, target_media UNION ALL
    SELECT u_obdhi,  m1, 'JUMP_SCARES',      TRUE  FROM starter_users, target_media UNION ALL
    SELECT u_noshin, m1, 'JUMP_SCARES',      FALSE FROM starter_users, target_media UNION ALL
    SELECT u_amir,   m1, 'JUMP_SCARES',      TRUE  FROM starter_users, target_media UNION ALL
    SELECT u_ayman,  m1, 'EXTREME_VIOLENCE', TRUE  FROM starter_users, target_media UNION ALL
    SELECT u_obdhi,  m1, 'EXTREME_VIOLENCE', TRUE  FROM starter_users, target_media UNION ALL
    SELECT u_noshin, m1, 'EXTREME_VIOLENCE', TRUE  FROM starter_users, target_media UNION ALL
    SELECT u_amir,   m1, 'EXTREME_VIOLENCE', TRUE  FROM starter_users, target_media UNION ALL

    -- Title #2: About Time (4/4 Family-Safe, All 3 triggers explicitly Clear -> passes With Kids strict mode)
    SELECT u_ayman,  m2, 'FAMILY_SAFE',      TRUE  FROM starter_users, target_media UNION ALL
    SELECT u_obdhi,  m2, 'FAMILY_SAFE',      TRUE  FROM starter_users, target_media UNION ALL
    SELECT u_noshin, m2, 'FAMILY_SAFE',      TRUE  FROM starter_users, target_media UNION ALL
    SELECT u_amir,   m2, 'FAMILY_SAFE',      TRUE  FROM starter_users, target_media UNION ALL
    SELECT u_ayman,  m2, 'AWKWARD_SCENES',   TRUE  FROM starter_users, target_media UNION ALL
    SELECT u_obdhi,  m2, 'AWKWARD_SCENES',   TRUE  FROM starter_users, target_media UNION ALL
    SELECT u_noshin, m2, 'AWKWARD_SCENES',   TRUE  FROM starter_users, target_media UNION ALL
    SELECT u_ayman,  m2, 'JUMP_SCARES',      TRUE  FROM starter_users, target_media UNION ALL
    SELECT u_obdhi,  m2, 'JUMP_SCARES',      TRUE  FROM starter_users, target_media UNION ALL
    SELECT u_noshin, m2, 'JUMP_SCARES',      TRUE  FROM starter_users, target_media UNION ALL
    SELECT u_ayman,  m2, 'EXTREME_VIOLENCE', TRUE  FROM starter_users, target_media UNION ALL
    SELECT u_obdhi,  m2, 'EXTREME_VIOLENCE', TRUE  FROM starter_users, target_media UNION ALL
    SELECT u_noshin, m2, 'EXTREME_VIOLENCE', TRUE  FROM starter_users, target_media UNION ALL

    -- Title #3: Piku (4/4 Family-Safe, All 3 triggers explicitly Clear -> passes With Kids strict mode)
    SELECT u_ayman,  m3, 'FAMILY_SAFE',      TRUE  FROM starter_users, target_media UNION ALL
    SELECT u_obdhi,  m3, 'FAMILY_SAFE',      TRUE  FROM starter_users, target_media UNION ALL
    SELECT u_noshin, m3, 'FAMILY_SAFE',      TRUE  FROM starter_users, target_media UNION ALL
    SELECT u_amir,   m3, 'FAMILY_SAFE',      TRUE  FROM starter_users, target_media UNION ALL
    SELECT u_ayman,  m3, 'AWKWARD_SCENES',   TRUE  FROM starter_users, target_media UNION ALL
    SELECT u_obdhi,  m3, 'AWKWARD_SCENES',   TRUE  FROM starter_users, target_media UNION ALL
    SELECT u_noshin, m3, 'AWKWARD_SCENES',   TRUE  FROM starter_users, target_media UNION ALL
    SELECT u_ayman,  m3, 'JUMP_SCARES',      TRUE  FROM starter_users, target_media UNION ALL
    SELECT u_obdhi,  m3, 'JUMP_SCARES',      TRUE  FROM starter_users, target_media UNION ALL
    SELECT u_noshin, m3, 'JUMP_SCARES',      TRUE  FROM starter_users, target_media UNION ALL
    SELECT u_ayman,  m3, 'EXTREME_VIOLENCE', TRUE  FROM starter_users, target_media UNION ALL
    SELECT u_obdhi,  m3, 'EXTREME_VIOLENCE', TRUE  FROM starter_users, target_media UNION ALL
    SELECT u_noshin, m3, 'EXTREME_VIOLENCE', TRUE  FROM starter_users, target_media UNION ALL

    -- Title #4: Drishyam (Exact 75.0% boundary: 3/4 Safe -> FALSE; Obdhi switching to Safe flips to 4/4 = 100% -> TRUE)
    SELECT u_ayman,  m4, 'FAMILY_SAFE',      TRUE  FROM starter_users, target_media UNION ALL
    SELECT u_noshin, m4, 'FAMILY_SAFE',      TRUE  FROM starter_users, target_media UNION ALL
    SELECT u_amir,   m4, 'FAMILY_SAFE',      TRUE  FROM starter_users, target_media UNION ALL
    SELECT u_obdhi,  m4, 'FAMILY_SAFE',      FALSE FROM starter_users, target_media UNION ALL
    SELECT u_ayman,  m4, 'AWKWARD_SCENES',   TRUE  FROM starter_users, target_media UNION ALL
    SELECT u_noshin, m4, 'AWKWARD_SCENES',   TRUE  FROM starter_users, target_media UNION ALL
    SELECT u_ayman,  m4, 'JUMP_SCARES',      TRUE  FROM starter_users, target_media UNION ALL
    SELECT u_noshin, m4, 'EXTREME_VIOLENCE', TRUE  FROM starter_users, target_media UNION ALL

    -- Title #6: We're the Millers (0/4 Safe, 4/4 Flagged Awkward Scenes)
    SELECT u_ayman,  m6, 'FAMILY_SAFE',      FALSE FROM starter_users, target_media UNION ALL
    SELECT u_obdhi,  m6, 'FAMILY_SAFE',      FALSE FROM starter_users, target_media UNION ALL
    SELECT u_noshin, m6, 'FAMILY_SAFE',      FALSE FROM starter_users, target_media UNION ALL
    SELECT u_amir,   m6, 'FAMILY_SAFE',      FALSE FROM starter_users, target_media UNION ALL
    SELECT u_ayman,  m6, 'AWKWARD_SCENES',   FALSE FROM starter_users, target_media UNION ALL
    SELECT u_obdhi,  m6, 'AWKWARD_SCENES',   FALSE FROM starter_users, target_media UNION ALL
    SELECT u_noshin, m6, 'AWKWARD_SCENES',   FALSE FROM starter_users, target_media UNION ALL
    SELECT u_amir,   m6, 'AWKWARD_SCENES',   FALSE FROM starter_users, target_media UNION ALL
    SELECT u_ayman,  m6, 'JUMP_SCARES',      TRUE  FROM starter_users, target_media UNION ALL
    SELECT u_ayman,  m6, 'EXTREME_VIOLENCE', TRUE  FROM starter_users, target_media UNION ALL

    -- Title #7: You (0/4 Safe, Flagged Awkward Scenes & Extreme Violence)
    SELECT u_ayman,  m7, 'FAMILY_SAFE',      FALSE FROM starter_users, target_media UNION ALL
    SELECT u_obdhi,  m7, 'FAMILY_SAFE',      FALSE FROM starter_users, target_media UNION ALL
    SELECT u_noshin, m7, 'FAMILY_SAFE',      FALSE FROM starter_users, target_media UNION ALL
    SELECT u_amir,   m7, 'FAMILY_SAFE',      FALSE FROM starter_users, target_media UNION ALL
    SELECT u_ayman,  m7, 'AWKWARD_SCENES',   FALSE FROM starter_users, target_media UNION ALL
    SELECT u_obdhi,  m7, 'AWKWARD_SCENES',   FALSE FROM starter_users, target_media UNION ALL
    SELECT u_noshin, m7, 'AWKWARD_SCENES',   FALSE FROM starter_users, target_media UNION ALL
    SELECT u_ayman,  m7, 'EXTREME_VIOLENCE', FALSE FROM starter_users, target_media UNION ALL
    SELECT u_obdhi,  m7, 'EXTREME_VIOLENCE', FALSE FROM starter_users, target_media UNION ALL
    SELECT u_noshin, m7, 'EXTREME_VIOLENCE', FALSE FROM starter_users, target_media UNION ALL

    -- Title #8: Jujutsu Kaisen (1/4 Safe = 25%, Flagged Extreme Violence — beats naive Animation heuristic)
    SELECT u_ayman,  m8, 'FAMILY_SAFE',      FALSE FROM starter_users, target_media UNION ALL
    SELECT u_obdhi,  m8, 'FAMILY_SAFE',      FALSE FROM starter_users, target_media UNION ALL
    SELECT u_noshin, m8, 'FAMILY_SAFE',      FALSE FROM starter_users, target_media UNION ALL
    SELECT u_amir,   m8, 'FAMILY_SAFE',      TRUE  FROM starter_users, target_media UNION ALL
    SELECT u_ayman,  m8, 'AWKWARD_SCENES',   TRUE  FROM starter_users, target_media UNION ALL
    SELECT u_obdhi,  m8, 'AWKWARD_SCENES',   TRUE  FROM starter_users, target_media UNION ALL
    SELECT u_ayman,  m8, 'EXTREME_VIOLENCE', FALSE FROM starter_users, target_media UNION ALL
    SELECT u_obdhi,  m8, 'EXTREME_VIOLENCE', FALSE FROM starter_users, target_media UNION ALL
    SELECT u_noshin, m8, 'EXTREME_VIOLENCE', FALSE FROM starter_users, target_media UNION ALL
    SELECT u_amir,   m8, 'EXTREME_VIOLENCE', FALSE FROM starter_users, target_media
)
INSERT INTO content_advisory_votes (user_id, media_id, warning_category, is_safe_vote)
SELECT user_id, media_id, warning_category, is_safe_vote
FROM seed_votes
WHERE user_id IS NOT NULL AND media_id IS NOT NULL
ON CONFLICT (user_id, media_id, warning_category) DO NOTHING;

-- Sync media_items.is_family_safe strictly for titles that have FAMILY_SAFE votes (>75% safe rule)
WITH fs_consensus AS (
    SELECT
        media_id,
        (COUNT(*) FILTER (WHERE is_safe_vote = TRUE) * 4 > COUNT(*) * 3) AS computed_safe
    FROM content_advisory_votes
    WHERE warning_category = 'FAMILY_SAFE'
    GROUP BY media_id
)
UPDATE media_items m
SET is_family_safe = fc.computed_safe
FROM fs_consensus fc
WHERE m.id = fc.media_id;
