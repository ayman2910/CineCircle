-- ============================================================
-- Feature F04 Seed Data (Neon PostgreSQL Idempotent)
-- Populates realistic active, "Leaving Soon", and backdated
-- stale watchlist_items for ayman@cinecircle.com and
-- obdhi@cinecircle.com without hardcoded IDs.
-- ============================================================

WITH target_users AS (
    SELECT id AS user_id, LOWER(email) AS email
    FROM users
    WHERE LOWER(email) IN ('ayman@cinecircle.com', 'obdhi@cinecircle.com')
),
user_subs AS (
    SELECT us.user_id, LOWER(us.platform_name) AS norm_platform
    FROM user_subscriptions us
    JOIN target_users tu ON tu.user_id = us.user_id
),
media_leaving AS (
    SELECT
        tu.user_id,
        m.id AS media_id,
        MIN(sa.leaving_date) FILTER (WHERE sa.leaving_date >= CURRENT_DATE) AS soonest_leaving_date,
        BOOL_OR(COALESCE(sa.leaving_date >= CURRENT_DATE AND us.norm_platform IS NOT NULL, FALSE)) AS has_owned_leaving
    FROM target_users tu
    CROSS JOIN media_items m
    LEFT JOIN streaming_availability sa ON sa.media_id = m.id
    LEFT JOIN user_subs us
        ON us.user_id = tu.user_id
       AND us.norm_platform = LOWER(sa.platform_name)
    GROUP BY tu.user_id, m.id
),
latest_reviews_per_user AS (
    SELECT DISTINCT ON (r.user_id, r.media_id)
        r.user_id,
        r.media_id,
        r.overall_score
    FROM reviews r
    ORDER BY r.user_id, r.media_id, r.watched_date DESC, r.created_at DESC, r.id DESC
),
media_review_signals AS (
    SELECT
        tu.user_id,
        m.id AS media_id,
        BOOL_OR(COALESCE(lr.user_id = tu.user_id, FALSE)) AS reviewed_by_user,
        COUNT(*) FILTER (WHERE lr.user_id IS NOT NULL AND lr.user_id <> tu.user_id)::int AS peer_reviewer_count,
        AVG(lr.overall_score) FILTER (WHERE lr.user_id IS NOT NULL AND lr.user_id <> tu.user_id) AS peer_avg_score
    FROM target_users tu
    CROSS JOIN media_items m
    LEFT JOIN latest_reviews_per_user lr ON lr.media_id = m.id
    GROUP BY tu.user_id, m.id
),
media_features AS (
    SELECT
        ml.user_id,
        ml.media_id,
        ml.soonest_leaving_date,
        COALESCE(ml.has_owned_leaving, FALSE) AS has_owned_leaving,
        COALESCE(mrs.reviewed_by_user, FALSE) AS reviewed_by_user,
        COALESCE(mrs.peer_reviewer_count, 0) AS peer_reviewer_count,
        mrs.peer_avg_score
    FROM media_leaving ml
    JOIN media_review_signals mrs
      ON mrs.user_id = ml.user_id
     AND mrs.media_id = ml.media_id
),
leaving_soon_ranked AS (
    SELECT
        mf.*,
        ROW_NUMBER() OVER (
            PARTITION BY mf.user_id
            ORDER BY mf.has_owned_leaving DESC,
                     mf.reviewed_by_user ASC,
                     mf.soonest_leaving_date ASC,
                     mf.peer_reviewer_count DESC,
                     mf.media_id ASC
        ) AS rn
    FROM media_features mf
    WHERE mf.soonest_leaving_date IS NOT NULL
),
leaving_soon_picks AS (
    SELECT user_id, media_id, rn
    FROM leaving_soon_ranked
    WHERE rn <= 3
),
remaining_after_leaving AS (
    SELECT mf.*
    FROM media_features mf
    WHERE NOT EXISTS (
        SELECT 1
        FROM leaving_soon_picks lsp
        WHERE lsp.user_id = mf.user_id
          AND lsp.media_id = mf.media_id
    )
),
normal_peer_pick AS (
    SELECT user_id, media_id, 1 AS slot_no
    FROM (
        SELECT
            ral.*,
            ROW_NUMBER() OVER (
                PARTITION BY ral.user_id
                ORDER BY (ral.peer_reviewer_count > 0 AND NOT ral.reviewed_by_user) DESC,
                         (ral.soonest_leaving_date IS NULL) DESC,
                         ral.peer_reviewer_count DESC,
                         ral.peer_avg_score DESC NULLS LAST,
                         ral.media_id ASC
            ) AS rn
        FROM remaining_after_leaving ral
    ) t
    WHERE rn = 1
),
normal_watched_pick AS (
    SELECT user_id, media_id, 2 AS slot_no
    FROM (
        SELECT
            ral.*,
            ROW_NUMBER() OVER (
                PARTITION BY ral.user_id
                ORDER BY ral.reviewed_by_user DESC,
                         (ral.soonest_leaving_date IS NULL) DESC,
                         ral.peer_reviewer_count DESC,
                         ral.media_id ASC
            ) AS rn
        FROM remaining_after_leaving ral
        WHERE NOT EXISTS (
            SELECT 1
            FROM normal_peer_pick npp
            WHERE npp.user_id = ral.user_id
              AND npp.media_id = ral.media_id
        )
    ) t
    WHERE rn = 1
),
normal_unrated_pick AS (
    SELECT user_id, media_id, 3 AS slot_no
    FROM (
        SELECT
            ral.*,
            ROW_NUMBER() OVER (
                PARTITION BY ral.user_id
                ORDER BY (ral.peer_reviewer_count = 0) DESC,
                         (ral.soonest_leaving_date IS NULL) DESC,
                         ral.reviewed_by_user ASC,
                         ral.media_id ASC
            ) AS rn
        FROM remaining_after_leaving ral
        WHERE NOT EXISTS (
            SELECT 1
            FROM normal_peer_pick npp
            WHERE npp.user_id = ral.user_id
              AND npp.media_id = ral.media_id
        )
          AND NOT EXISTS (
            SELECT 1
            FROM normal_watched_pick nwp
            WHERE nwp.user_id = ral.user_id
              AND nwp.media_id = ral.media_id
        )
    ) t
    WHERE rn = 1
),
normal_active_picks AS (
    SELECT user_id, media_id, slot_no FROM normal_peer_pick
    UNION ALL
    SELECT user_id, media_id, slot_no FROM normal_watched_pick
    UNION ALL
    SELECT user_id, media_id, slot_no FROM normal_unrated_pick
),
stale_backdated_picks AS (
    SELECT user_id, media_id, rn
    FROM (
        SELECT
            ral.*,
            ROW_NUMBER() OVER (
                PARTITION BY ral.user_id
                ORDER BY (ral.soonest_leaving_date IS NULL) DESC,
                         ral.reviewed_by_user ASC,
                         ral.media_id DESC
            ) AS rn
        FROM remaining_after_leaving ral
        WHERE NOT EXISTS (
            SELECT 1
            FROM normal_active_picks nap
            WHERE nap.user_id = ral.user_id
              AND nap.media_id = ral.media_id
        )
    ) t
    WHERE rn <= 2
),
seed_rows AS (
    -- Bucket 1: 3 active titles with upcoming streaming_availability.leaving_date
    SELECT
        lsp.user_id,
        lsp.media_id,
        CURRENT_TIMESTAMP - ((10 + lsp.rn * 4) * INTERVAL '1 day') AS added_at,
        CURRENT_TIMESTAMP - ((lsp.rn * 2) * INTERVAL '1 day') AS last_interacted_at,
        0.0::double precision AS priority_score,
        FALSE AS is_archived
    FROM leaving_soon_picks lsp

    UNION ALL

    -- Bucket 2: 3 normal active titles (Circle-reviewed, already-reviewed contrast, and unrated)
    SELECT
        nap.user_id,
        nap.media_id,
        CURRENT_TIMESTAMP - ((20 + nap.slot_no * 7) * INTERVAL '1 day') AS added_at,
        CURRENT_TIMESTAMP - ((5 + nap.slot_no * 3) * INTERVAL '1 day') AS last_interacted_at,
        0.0::double precision AS priority_score,
        FALSE AS is_archived
    FROM normal_active_picks nap

    UNION ALL

    -- Bucket 3: 2 backdated stale titles (>180 days since last_interacted_at, is_archived = FALSE)
    -- so visiting /watchlist immediately demonstrates the live 180-day auto-archive trigger
    SELECT
        sbp.user_id,
        sbp.media_id,
        CURRENT_TIMESTAMP - INTERVAL '210 days' AS added_at,
        CURRENT_TIMESTAMP - INTERVAL '195 days' AS last_interacted_at,
        0.0::double precision AS priority_score,
        FALSE AS is_archived
    FROM stale_backdated_picks sbp
)
INSERT INTO watchlist_items (
    user_id,
    media_id,
    added_at,
    last_interacted_at,
    priority_score,
    is_archived
)
SELECT
    sr.user_id,
    sr.media_id,
    sr.added_at,
    sr.last_interacted_at,
    sr.priority_score,
    sr.is_archived
FROM seed_rows sr
ON CONFLICT (user_id, media_id) DO NOTHING;
