-- ============================================================
-- Feature F04 Seed Data (Neon PostgreSQL Idempotent)
-- Populates realistic Ready-on-Owned-Plans, Circle-Buzz /
-- Watched / Unrated contrast, and backdated stale
-- watchlist_items for ayman@cinecircle.com and
-- obdhi@cinecircle.com without hardcoded IDs or leaving_date.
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
media_streaming AS (
    SELECT
        tu.user_id,
        m.id AS media_id,
        COUNT(sa.id)::int AS listing_count,
        BOOL_OR(COALESCE(
            UPPER(sa.access_type) IN ('SUBSCRIPTION', 'FREE') AND us.norm_platform IS NOT NULL,
            FALSE
        )) AS is_owned_ready,
        BOOL_OR(COALESCE(UPPER(sa.access_type) = 'FREE', FALSE)) AS is_free_available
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
        r.overall_score,
        r.watched_date
    FROM reviews r
    ORDER BY r.user_id, r.media_id, r.watched_date DESC, r.created_at DESC, r.id DESC
),
media_review_signals AS (
    SELECT
        tu.user_id,
        m.id AS media_id,
        BOOL_OR(COALESCE(lr.user_id = tu.user_id, FALSE)) AS reviewed_by_user,
        COUNT(*) FILTER (WHERE lr.user_id IS NOT NULL AND lr.user_id <> tu.user_id)::int AS peer_reviewer_count,
        AVG(lr.overall_score) FILTER (WHERE lr.user_id IS NOT NULL AND lr.user_id <> tu.user_id) AS peer_avg_score,
        MAX(lr.watched_date) FILTER (WHERE lr.user_id IS NOT NULL AND lr.user_id <> tu.user_id) AS latest_peer_watched_date
    FROM target_users tu
    CROSS JOIN media_items m
    LEFT JOIN latest_reviews_per_user lr ON lr.media_id = m.id
    GROUP BY tu.user_id, m.id
),
media_features AS (
    SELECT
        ms.user_id,
        ms.media_id,
        ms.listing_count,
        COALESCE(ms.is_owned_ready, FALSE) AS is_owned_ready,
        COALESCE(ms.is_free_available, FALSE) AS is_free_available,
        COALESCE(mrs.reviewed_by_user, FALSE) AS reviewed_by_user,
        COALESCE(mrs.peer_reviewer_count, 0) AS peer_reviewer_count,
        mrs.peer_avg_score,
        mrs.latest_peer_watched_date
    FROM media_streaming ms
    JOIN media_review_signals mrs
      ON mrs.user_id = ms.user_id
     AND mrs.media_id = ms.media_id
),
owned_ready_ranked AS (
    SELECT
        mf.*,
        ROW_NUMBER() OVER (
            PARTITION BY mf.user_id
            ORDER BY mf.is_owned_ready DESC,
                     mf.reviewed_by_user ASC,
                     mf.is_free_available DESC,
                     (mf.listing_count > 0) DESC,
                     mf.peer_reviewer_count DESC,
                     mf.peer_avg_score DESC NULLS LAST,
                     mf.media_id ASC
        ) AS rn
    FROM media_features mf
),
owned_ready_picks AS (
    SELECT user_id, media_id, rn
    FROM owned_ready_ranked
    WHERE rn <= 3
),
remaining_after_owned AS (
    SELECT mf.*
    FROM media_features mf
    WHERE NOT EXISTS (
        SELECT 1
        FROM owned_ready_picks orp
        WHERE orp.user_id = mf.user_id
          AND orp.media_id = mf.media_id
    )
),
normal_peer_pick AS (
    SELECT user_id, media_id, 1 AS slot_no
    FROM (
        SELECT
            rao.*,
            ROW_NUMBER() OVER (
                PARTITION BY rao.user_id
                ORDER BY (rao.peer_reviewer_count > 0 AND NOT rao.reviewed_by_user) DESC,
                         (rao.latest_peer_watched_date IS NOT NULL
                             AND rao.latest_peer_watched_date >= CURRENT_DATE - INTERVAL '14 days') DESC,
                         rao.peer_reviewer_count DESC,
                         rao.peer_avg_score DESC NULLS LAST,
                         rao.media_id ASC
            ) AS rn
        FROM remaining_after_owned rao
    ) t
    WHERE rn = 1
),
normal_watched_pick AS (
    SELECT user_id, media_id, 2 AS slot_no
    FROM (
        SELECT
            rao.*,
            ROW_NUMBER() OVER (
                PARTITION BY rao.user_id
                ORDER BY rao.reviewed_by_user DESC,
                         rao.peer_reviewer_count DESC,
                         rao.media_id ASC
            ) AS rn
        FROM remaining_after_owned rao
        WHERE NOT EXISTS (
            SELECT 1
            FROM normal_peer_pick npp
            WHERE npp.user_id = rao.user_id
              AND npp.media_id = rao.media_id
        )
    ) t
    WHERE rn = 1
),
normal_unrated_pick AS (
    SELECT user_id, media_id, 3 AS slot_no
    FROM (
        SELECT
            rao.*,
            ROW_NUMBER() OVER (
                PARTITION BY rao.user_id
                ORDER BY (rao.peer_reviewer_count = 0) DESC,
                         rao.reviewed_by_user ASC,
                         (rao.listing_count = 0) DESC,
                         rao.media_id ASC
            ) AS rn
        FROM remaining_after_owned rao
        WHERE NOT EXISTS (
            SELECT 1
            FROM normal_peer_pick npp
            WHERE npp.user_id = rao.user_id
              AND npp.media_id = rao.media_id
        )
          AND NOT EXISTS (
            SELECT 1
            FROM normal_watched_pick nwp
            WHERE nwp.user_id = rao.user_id
              AND nwp.media_id = rao.media_id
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
            rao.*,
            ROW_NUMBER() OVER (
                PARTITION BY rao.user_id
                ORDER BY rao.reviewed_by_user ASC,
                         rao.is_owned_ready ASC,
                         rao.media_id DESC
            ) AS rn
        FROM remaining_after_owned rao
        WHERE NOT EXISTS (
            SELECT 1
            FROM normal_active_picks nap
            WHERE nap.user_id = rao.user_id
              AND nap.media_id = rao.media_id
        )
    ) t
    WHERE rn <= 2
),
seed_rows AS (
    -- Bucket 1: 3 active titles available on owned user_subscriptions (SUBSCRIPTION/FREE) or Free tiers
    SELECT
        orp.user_id,
        orp.media_id,
        CURRENT_TIMESTAMP - ((10 + orp.rn * 4) * INTERVAL '1 day') AS added_at,
        CURRENT_TIMESTAMP - ((orp.rn * 2) * INTERVAL '1 day') AS last_interacted_at,
        0.0::double precision AS priority_score,
        FALSE AS is_archived
    FROM owned_ready_picks orp

    UNION ALL

    -- Bucket 2: 3 active contrast titles (Circle-buzz unwatched, already-reviewed callout, and unrated)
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
