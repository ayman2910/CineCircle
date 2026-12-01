-- ============================================================
-- Feature F2 Seed Data (Neon PostgreSQL Idempotent)
-- Populates varied streaming availability across existing media_items
-- and seeds starter user_subscriptions by resolving user emails.
-- ============================================================

-- 1. Seed streaming_availability listings (2-3 varied listings per media item)
WITH ranked_media AS (
    SELECT id, ROW_NUMBER() OVER (ORDER BY id ASC) AS rn
    FROM media_items
),
candidate_listings AS (
    -- Slot 1: Global subscription platforms (Netflix, Prime Video, Disney+, Apple TV+)
    SELECT
        rm.id AS media_id,
        CASE rm.rn % 4
            WHEN 0 THEN 'Netflix'
            WHEN 1 THEN 'Prime Video'
            WHEN 2 THEN 'Disney+'
            ELSE 'Apple TV+'
        END AS platform_name,
        'SUBSCRIPTION'::text AS access_type,
        0.00::numeric(8,2) AS price,
        CASE rm.rn % 6
            WHEN 0 THEN (CURRENT_DATE + INTERVAL '5 days')::date
            WHEN 2 THEN (CURRENT_DATE + INTERVAL '14 days')::date
            WHEN 1 THEN (CURRENT_DATE + INTERVAL '25 days')::date
            ELSE NULL::date
        END AS leaving_date
    FROM ranked_media rm

    UNION ALL

    -- Slot 2: Regional subscription & free platforms (Chorki, Hoichoi, Bongo, YouTube)
    SELECT
        rm.id AS media_id,
        CASE rm.rn % 4
            WHEN 0 THEN 'Chorki'
            WHEN 1 THEN 'Hoichoi'
            WHEN 2 THEN 'Bongo'
            ELSE 'YouTube'
        END AS platform_name,
        CASE rm.rn % 4
            WHEN 0 THEN 'SUBSCRIPTION'
            WHEN 1 THEN 'SUBSCRIPTION'
            ELSE 'FREE'
        END AS access_type,
        0.00::numeric(8,2) AS price,
        CASE
            WHEN rm.rn % 8 = 0 THEN (CURRENT_DATE + INTERVAL '14 days')::date
            WHEN rm.rn % 8 = 5 THEN (CURRENT_DATE + INTERVAL '5 days')::date
            ELSE NULL::date
        END AS leaving_date
    FROM ranked_media rm

    UNION ALL

    -- Slot 3: Digital storefront rent & buy listings (Apple TV+, Prime Video, YouTube)
    SELECT
        rm.id AS media_id,
        CASE rm.rn % 8
            WHEN 0 THEN 'Apple TV+'
            WHEN 1 THEN 'YouTube'
            WHEN 2 THEN 'Prime Video'
            WHEN 4 THEN 'Prime Video'
            WHEN 5 THEN 'Apple TV+'
            ELSE 'YouTube'
        END AS platform_name,
        CASE rm.rn % 8
            WHEN 0 THEN 'RENT'
            WHEN 1 THEN 'BUY'
            WHEN 2 THEN 'RENT'
            WHEN 4 THEN 'BUY'
            WHEN 5 THEN 'BUY'
            ELSE 'RENT'
        END AS access_type,
        CASE rm.rn % 8
            WHEN 0 THEN 3.99::numeric(8,2)
            WHEN 1 THEN 11.99::numeric(8,2)
            WHEN 2 THEN 4.99::numeric(8,2)
            WHEN 4 THEN 14.99::numeric(8,2)
            WHEN 5 THEN 9.99::numeric(8,2)
            ELSE 2.99::numeric(8,2)
        END AS price,
        NULL::date AS leaving_date
    FROM ranked_media rm
    WHERE rm.rn % 4 <> 3
)
INSERT INTO streaming_availability (media_id, platform_name, access_type, price, leaving_date)
SELECT cl.media_id, cl.platform_name, cl.access_type, cl.price, cl.leaving_date
FROM candidate_listings cl
WHERE NOT EXISTS (
    SELECT 1
    FROM streaming_availability sa
    WHERE sa.media_id = cl.media_id
      AND LOWER(sa.platform_name) = LOWER(cl.platform_name)
      AND UPPER(sa.access_type) = UPPER(cl.access_type)
);

-- 2. Seed starter user_subscriptions by resolving users.id from email
INSERT INTO user_subscriptions (user_id, platform_name)
SELECT u.id, v.platform_name
FROM users u
CROSS JOIN (VALUES ('Netflix'), ('Hoichoi'), ('Chorki')) AS v(platform_name)
WHERE LOWER(u.email) = 'obdhi@cinecircle.com'
ON CONFLICT (user_id, platform_name) DO NOTHING;

INSERT INTO user_subscriptions (user_id, platform_name)
SELECT u.id, v.platform_name
FROM users u
CROSS JOIN (VALUES ('Netflix'), ('Prime Video'), ('Chorki')) AS v(platform_name)
WHERE LOWER(u.email) = 'ayman@cinecircle.com'
ON CONFLICT (user_id, platform_name) DO NOTHING;

INSERT INTO user_subscriptions (user_id, platform_name)
SELECT u.id, v.platform_name
FROM users u
CROSS JOIN (VALUES ('Netflix'), ('Prime Video'), ('Disney+')) AS v(platform_name)
WHERE LOWER(u.email) = 'noshin@cinecircle.com'
ON CONFLICT (user_id, platform_name) DO NOTHING;

INSERT INTO user_subscriptions (user_id, platform_name)
SELECT u.id, v.platform_name
FROM users u
CROSS JOIN (VALUES ('Prime Video'), ('Apple TV+')) AS v(platform_name)
WHERE LOWER(u.email) = 'amir@cinecircle.com'
ON CONFLICT (user_id, platform_name) DO NOTHING;
