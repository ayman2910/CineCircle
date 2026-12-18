-- ============================================================
-- Step 0 Backfill: Certification-First is_family_safe Cleanup
-- Safe & idempotent for Neon SQL Editor execution.
-- Preserves 100% of F15 community FAMILY_SAFE verdicts.
-- ============================================================

UPDATE media_items m
SET is_family_safe = CASE
    WHEN UPPER(TRIM(COALESCE(m.certification, ''))) IN (
        'G', 'PG', 'TV-Y', 'TV-Y7', 'TV-Y7-FV', 'TV-G', 'TV-PG', 'U', 'UA 7+', 'U/A 7+'
    ) THEN TRUE
    WHEN TRIM(COALESCE(m.certification, '')) <> ''
         AND UPPER(TRIM(m.certification)) NOT IN ('NR', 'NOT RATED', 'UNRATED', 'N/A')
    THEN FALSE
    ELSE (
        COALESCE(m.genre, '') ~* '(^|,)\s*family\s*(,|$)'
        AND COALESCE(m.genre, '') !~* '(^|,)\s*(horror|crime|thriller|anime)\s*(,|$)'
    )
END
WHERE NOT EXISTS (
    SELECT 1
    FROM content_advisory_votes v
    WHERE v.media_id = m.id
      AND v.warning_category = 'FAMILY_SAFE'
);
