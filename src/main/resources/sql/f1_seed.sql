-- ============================================================================
-- Feature F1 (Catalog): Vibe Tags Seed Script (PostgreSQL / Neon SQL Editor)
-- Idempotent & safe to re-run multiple times:
--   * Only updates rows where vibe_tags IS NULL or blank (TRIM(vibe_tags) = '').
--   * Existing non-empty vibe_tags are never overwritten.
--   * Uses a single UPDATE with CASE + CONCAT_WS to combine matching SRS tags.
-- ============================================================================

UPDATE media_items
SET vibe_tags = COALESCE(
    NULLIF(
        CONCAT_WS(', ',
            CASE
                WHEN genre ILIKE '%Thriller%' OR genre ILIKE '%Crime%' OR genre ILIKE '%Mystery%'
                    THEN 'Fast-Paced Thriller'
            END,
            CASE
                WHEN genre ILIKE '%Comedy%' OR genre ILIKE '%Adventure%' OR genre ILIKE '%Family%'
                    THEN 'Feel-Good Road Trip'
            END,
            CASE
                WHEN runtime_minutes <= 100
                    THEN 'Comfort Watch'
            END,
            CASE
                WHEN genre ILIKE '%Romance%' OR genre ILIKE '%Animation%' OR genre ILIKE '%Anime%'
                    THEN 'Heartwarming'
            END,
            CASE
                WHEN genre ILIKE '%Action%' OR genre ILIKE '%Sci-Fi%' OR genre ILIKE '%Science Fiction%'
                    THEN 'Fast-Paced Action'
            END,
            CASE
                WHEN genre ILIKE '%Drama%' OR genre ILIKE '%Horror%'
                    THEN 'Edge of Your Seat'
            END,
            CASE
                WHEN UPPER(media_type) IN ('SERIES', 'TV')
                    THEN 'Binge-Worthy'
            END
        ),
        ''
    ),
    'Smart Plot'
)
WHERE vibe_tags IS NULL OR TRIM(vibe_tags) = '';
