-- ============================================================
-- Feature F20 Seed Data (Neon PostgreSQL Idempotent)
-- Run AFTER f20_challenges.sql (and starter data.sql / f6_seed.sql).
-- Preserves Obdhi's F06 unrated Titles #4-#6 invariant for obdhi@cinecircle.com.
-- ============================================================

-- 1. Backfill original_language & director on starter data.sql titles
WITH starter_enrichment (tmdb_key, lang, dir) AS (
    VALUES
        ('489999', 'en', 'Aneesh Chaganty'),
        ('122906', 'en', 'Richard Curtis'),
        ('332835', 'hi', 'Shoojit Sircar'),
        ('352173', 'hi', 'Nishikant Kamat'),
        ('61202',  'hi', 'Zoya Akhtar'),
        ('138832', 'en', 'Rawson Marshall Thurber'),
        ('78191',  'en', 'Greg Berlanti, Sera Gamble'),
        ('95479',  'ja', 'Sunghoo Park')
)
UPDATE media_items m
SET original_language = COALESCE(NULLIF(TRIM(m.original_language), ''), se.lang),
    director          = COALESCE(NULLIF(TRIM(m.director), ''), se.dir)
FROM starter_enrichment se
WHERE m.tmdb_id = se.tmdb_key;

-- Safe country-to-language inference for already-imported rows missing original_language
UPDATE media_items
SET original_language = CASE
    WHEN LOWER(TRIM(country)) IN ('bangladesh', 'bd') THEN 'bn'
    WHEN LOWER(TRIM(country)) IN ('japan', 'jp') THEN 'ja'
    WHEN LOWER(TRIM(country)) IN ('south korea', 'korea', 'kr') THEN 'ko'
    WHEN LOWER(TRIM(country)) IN ('usa', 'us', 'united states', 'united states of america', 'uk', 'gb', 'united kingdom', 'australia', 'canada') THEN 'en'
    WHEN LOWER(TRIM(country)) IN ('france', 'fr') THEN 'fr'
    WHEN LOWER(TRIM(country)) IN ('spain', 'es') THEN 'es'
    WHEN LOWER(TRIM(country)) IN ('iran', 'ir') THEN 'fa'
    ELSE original_language
END
WHERE original_language IS NULL OR TRIM(original_language) = '';

-- 2. Catalog safety pack: real TMDB Bangladeshi/Bangla, pre-1990 classics, and auteur essentials
INSERT INTO media_items (
    tmdb_id, title, media_type, genre, country, release_year, runtime_minutes,
    vibe_tags, poster_path, overview, is_family_safe, original_language, director
) VALUES
    ('413669',  'Aynabaji',                'MOVIE', 'Crime, Thriller, Drama',    'Bangladesh',  2016, 147, 'Fast-Paced Thriller,Smart Plot,Gripping', NULL, 'Ayna, a gifted actor, earns a secret living by impersonating convicted criminals inside prison until one dangerous political assignment traps him.', FALSE, 'bn', 'Amitabh Reza Chowdhury'),
    ('996106',  'Hawa',                    'MOVIE', 'Mystery, Drama, Thriller',  'Bangladesh',  2022, 128, 'Whodunit,Psychological,Gripping',         NULL, 'Deep at sea aboard a wooden fishing trawler, superstitions unravel when the crew pulls a mysterious young woman from their net.', FALSE, 'bn', 'Mejbaur Rahman Sumon'),
    ('158625',  'Monpura',                 'MOVIE', 'Romance, Drama',            'Bangladesh',  2009, 138, 'Heartwarming,Comfort Watch,Gripping',     NULL, 'Exiled to a remote river island for a crime he did not commit, Shonai falls deeply in love with a fisherman''s daughter.', TRUE,  'bn', 'Giasuddin Selim'),
    ('1136916', 'Surongo',                 'MOVIE', 'Crime, Thriller, Drama',    'Bangladesh',  2023, 138, 'Fast-Paced Thriller,Edge of Your Seat',   NULL, 'Desperate to win back his materialism-driven marriage, small-town electrician Masud digs an underground tunnel beneath a bank vault.', FALSE, 'bn', 'Raihan Rafi'),
    ('552532',  'Debi',                    'MOVIE', 'Mystery, Thriller',         'Bangladesh',  2018, 103, 'Whodunit,Psychological,Smart Plot',       NULL, 'Psychologist Misir Ali investigates eerie paranormal visions haunting a newlywed woman in Dhaka.', TRUE,  'bn', 'Anam Biswas'),
    ('5801',    'Pather Panchali',         'MOVIE', 'Drama',                     'India',       1955, 125, 'Smart Plot,Heartwarming,Slice of Life',   NULL, 'Impoverished priest Harihar leaves his Bengal village in search of work while young Apu and Durga discover wonder amidst hardship.', TRUE,  'bn', 'Satyajit Ray'),
    ('389',     '12 Angry Men',            'MOVIE', 'Drama',                     'USA',         1957,  96, 'Smart Plot,Gripping,Edge of Your Seat',   NULL, 'Twelve jurors locked in a sweltering deliberation room reconsider an open-and-shut murder trial when one lone juror votes not guilty.', TRUE,  'en', 'Sidney Lumet'),
    ('12477',   'Grave of the Fireflies',  'MOVIE', 'Anime, Drama, War',         'Japan',       1988,  89, 'Gripping,Smart Plot',                     NULL, 'In the final months of World War II, a teenage brother and his little sister struggle to survive on their own in the Japanese countryside.', FALSE, 'ja', 'Isao Takahata'),
    ('129',     'Spirited Away',           'MOVIE', 'Anime, Fantasy, Family',    'Japan',       2001, 125, 'Feel-Good,Family Night,Epic',             NULL, 'Ten-year-old Chihiro stumbles into a spirit bathhouse ruled by a witch and must summon courage to free her parents.', TRUE,  'ja', 'Hayao Miyazaki'),
    ('27205',   'Inception',               'MOVIE', 'Action, Sci-Fi, Thriller',  'USA',         2010, 148, 'Edge of Your Seat,Smart Plot,Epic',       NULL, 'A thief who steals corporate secrets through shared dreaming is offered a chance to have his criminal history erased by planting an idea.', TRUE,  'en', 'Christopher Nolan'),
    ('157336',  'Interstellar',            'MOVIE', 'Sci-Fi, Drama, Adventure',  'USA',         2014, 169, 'Epic,Smart Plot,Heartwarming',            NULL, 'A team of explorers travels through a wormhole near Saturn in search of a new habitable home for humanity.', TRUE,  'en', 'Christopher Nolan'),
    ('1124',    'The Prestige',            'MOVIE', 'Drama, Mystery, Thriller',  'UK',          2006, 130, 'Whodunit,Smart Plot,Fast-Paced Thriller', NULL, 'Two rival stage magicians in Victorian London engage in an obsessive battle to create the ultimate illusion.', TRUE,  'en', 'Christopher Nolan'),
    ('496243',  'Parasite',                'MOVIE', 'Thriller, Comedy, Drama',   'South Korea', 2019, 133, 'Fast-Paced Thriller,Smart Plot,Gripping', NULL, 'Greed and class discrimination threaten a symbiotic relationship between the wealthy Park family and the destitute Kim clan.', FALSE, 'ko', 'Bong Joon-ho')
ON CONFLICT (tmdb_id) DO UPDATE SET
    original_language = COALESCE(NULLIF(TRIM(media_items.original_language), ''), EXCLUDED.original_language),
    director          = COALESCE(NULLIF(TRIM(media_items.director), ''), EXCLUDED.director);

-- Ensure streaming availability exists for safety-pack titles that currently have none
WITH pack_avail (tmdb_key, platform_name, access_type) AS (
    VALUES
        ('413669',  'Chorki',      'SUBSCRIPTION'),
        ('996106',  'Chorki',      'SUBSCRIPTION'),
        ('158625',  'Chorki',      'FREE'),
        ('1136916', 'Chorki',      'SUBSCRIPTION'),
        ('552532',  'Hoichoi',     'SUBSCRIPTION'),
        ('5801',    'Hoichoi',     'SUBSCRIPTION'),
        ('389',     'Prime Video', 'SUBSCRIPTION'),
        ('12477',   'Netflix',     'SUBSCRIPTION'),
        ('129',     'Netflix',     'SUBSCRIPTION'),
        ('27205',   'Netflix',     'SUBSCRIPTION'),
        ('157336',  'Prime Video', 'SUBSCRIPTION'),
        ('1124',    'Prime Video', 'SUBSCRIPTION'),
        ('496243',  'Netflix',     'SUBSCRIPTION')
)
INSERT INTO streaming_availability (media_id, platform_name, access_type, price)
SELECT m.id, pa.platform_name, pa.access_type, 0.00
FROM pack_avail pa
JOIN media_items m ON m.tmdb_id = pa.tmdb_key
WHERE NOT EXISTS (
    SELECT 1
    FROM streaming_availability sa
    WHERE sa.media_id = m.id
      AND LOWER(sa.platform_name) = LOWER(pa.platform_name)
);

-- 3. Deduplicate any accidental duplicate watch_challenges rows by LOWER(title) before upserting
DELETE FROM watch_challenges wc
WHERE wc.id NOT IN (
    SELECT MIN(id)
    FROM watch_challenges
    GROUP BY LOWER(TRIM(title))
);

-- Upgrade legacy data.sql challenges in-place
UPDATE watch_challenges
SET description      = 'Log short, pulse-pounding Thrillers under 120 minutes before December wraps.',
    required_genre   = 'Thriller',
    max_runtime_rule = 120,
    required_count   = 5,
    badge_name       = 'Speed Sleuth',
    challenge_format = 'TIERED',
    season_label     = 'December 2026',
    start_date       = DATE '2026-12-01',
    end_date         = DATE '2026-12-31',
    tier_bronze      = 2,
    tier_silver      = 3,
    tier_gold        = 5,
    badge_icon       = 'bolt',
    is_published     = TRUE
WHERE LOWER(TRIM(title)) = LOWER('Fast Thriller Sprint');

UPDATE watch_challenges
SET description      = 'Curl up with Feel-Good, Comfort Watch, or Comedy films under 150 minutes this winter.',
    required_genre   = 'Comedy',
    max_runtime_rule = 150,
    required_count   = 5,
    badge_name       = 'Cozy Cinephile',
    challenge_format = 'TIERED',
    season_label     = 'Winter 2026–27',
    start_date       = DATE '2026-12-01',
    end_date         = DATE '2027-01-31',
    tier_bronze      = 2,
    tier_silver      = 3,
    tier_gold        = 5,
    badge_icon       = 'sofa',
    is_published     = TRUE
WHERE LOWER(TRIM(title)) = LOWER('Comfort Watch Club');

-- Insert full seasonal challenge lineup if not already present
WITH seed_challenges (
    title, description, required_genre, max_runtime_rule, required_count,
    badge_name, challenge_format, season_label, start_date, end_date,
    tier_bronze, tier_silver, tier_gold, badge_icon
) AS (
    VALUES
        ('Fast Thriller Sprint',
         'Log short, pulse-pounding Thrillers under 120 minutes before December wraps.',
         'Thriller', 120, 5, 'Speed Sleuth', 'TIERED', 'December 2026',
         DATE '2026-12-01', DATE '2026-12-31', 2, 3, 5, 'bolt'),

        ('Comfort Watch Club',
         'Curl up with Feel-Good, Comfort Watch, or Comedy films under 150 minutes this winter.',
         'Comedy', 150, 5, 'Cozy Cinephile', 'TIERED', 'Winter 2026–27',
         DATE '2026-12-01', DATE '2027-01-31', 2, 3, 5, 'sofa'),

        ('Winter Watch ''26 Bingo',
         'Fill squares across eras, languages, streaming subscriptions, and TV finales. 1 line wins Bronze, 3 lines win Silver, full 9-square blackout unlocks Gold.',
         NULL, NULL, 9, 'Frostbite Tactician', 'BINGO', 'Winter 2026–27',
         DATE '2026-12-01', DATE '2027-02-28', 1, 3, 8, 'snowflake'),

        ('Passport Season ''27',
         'Stamp your cinema passport across distinct countries around the globe.',
         NULL, NULL, 7, 'Passport Stamped', 'VARIETY', 'Annual 2026–27',
         DATE '2026-12-01', DATE '2027-11-30', 3, 5, 7, 'compass'),

        ('Circle Festival Spotlight',
         'Watch acclaimed festival, auteur, and international masterworks handpicked for the Circle.',
         NULL, NULL, 5, 'Palme Collector', 'TIERED', 'Winter Curated Pool',
         DATE '2026-12-01', DATE '2027-02-28', 2, 3, 5, 'film'),

        ('Ekushey & Bangla Screens',
         'Celebrate Bangladeshi storytelling and Bangla-language cinema across Chorki and Hoichoi this February.',
         NULL, NULL, 5, 'Ekushey Torchbearer', 'TIERED', 'February 2027',
         DATE '2027-02-01', DATE '2027-02-28', 2, 3, 5, 'flame'),

        ('Iftar Shorts',
         'Breezy, family-safe features 105 minutes or under for relaxed Ramadan evenings.',
         NULL, 105, 5, 'Crescent Reel', 'TIERED', 'Ramadan 2027',
         DATE '2027-02-18', DATE '2027-03-19', 2, 3, 5, 'moon'),

        ('Autumn Mystery ''26',
         'Completed autumn season celebrating twisty whodunits, thrillers, and late-night mysteries.',
         'Thriller', NULL, 4, 'Noir Archivist', 'TIERED', 'Autumn 2026',
         DATE '2026-10-01', DATE '2026-11-30', 1, 2, 4, 'shield')
)
INSERT INTO watch_challenges (
    title, description, required_genre, max_runtime_rule, required_count,
    badge_name, challenge_format, season_label, start_date, end_date,
    tier_bronze, tier_silver, tier_gold, badge_icon, is_published
)
SELECT
    sc.title, sc.description, sc.required_genre, sc.max_runtime_rule, sc.required_count,
    sc.badge_name, sc.challenge_format, sc.season_label, sc.start_date, sc.end_date,
    sc.tier_bronze, sc.tier_silver, sc.tier_gold, sc.badge_icon, TRUE
FROM seed_challenges sc
WHERE NOT EXISTS (
    SELECT 1 FROM watch_challenges wc WHERE LOWER(TRIM(wc.title)) = LOWER(TRIM(sc.title))
);

-- 4. Upsert normalized challenge_criteria for each seeded challenge
WITH criteria_defs (
    ch_title, pos, label, metric, genre, country, region, orig_lang, director,
    media_type, min_year, max_year, min_rt, max_rt, vibe_tag,
    fam_safe, owned_only, pool_only, rewatch_pol, min_chars, req_cnt
) AS (
    VALUES
        -- Fast Thriller Sprint
        ('Fast Thriller Sprint', 0, 'Thrillers 120m or under', 'TITLES', 'Thriller', NULL, NULL, NULL, NULL,
         'MOVIE', NULL, NULL, NULL, 120, NULL, FALSE, FALSE, FALSE, 'ALLOW', NULL, 5),

        -- Comfort Watch Club
        ('Comfort Watch Club', 0, 'Comedy or Comfort movies 150m or under', 'TITLES', 'Comedy', NULL, NULL, NULL, NULL,
         'MOVIE', NULL, NULL, NULL, 150, 'Comfort Watch', FALSE, FALSE, FALSE, 'ALLOW', NULL, 5),

        -- Passport Season '27
        ('Passport Season ''27', 0, 'Distinct countries watched', 'DISTINCT_COUNTRIES', NULL, NULL, NULL, NULL, NULL,
         NULL, NULL, NULL, NULL, NULL, NULL, FALSE, FALSE, FALSE, 'ALLOW', NULL, 7),

        -- Circle Festival Spotlight (curated pool)
        ('Circle Festival Spotlight', 0, 'Curated Festival & Auteur Selections', 'TITLES', NULL, NULL, NULL, NULL, NULL,
         NULL, NULL, NULL, NULL, NULL, NULL, FALSE, FALSE, TRUE, 'ALLOW', NULL, 5),

        -- Ekushey & Bangla Screens (Bangla language covers both BD Chorki & WB Hoichoi!)
        ('Ekushey & Bangla Screens', 0, 'Bangla-language or Bangladeshi titles', 'TITLES', NULL, NULL, NULL, 'bn', NULL,
         NULL, NULL, NULL, NULL, NULL, NULL, FALSE, FALSE, FALSE, 'ALLOW', NULL, 5),

        -- Iftar Shorts
        ('Iftar Shorts', 0, 'Family-safe movies 105m or under', 'TITLES', NULL, NULL, NULL, NULL, NULL,
         'MOVIE', NULL, NULL, NULL, 105, NULL, TRUE, FALSE, FALSE, 'ALLOW', NULL, 5),

        -- Autumn Mystery '26 (Ended)
        ('Autumn Mystery ''26', 0, 'Autumn Thrillers & Mysteries', 'TITLES', 'Thriller', NULL, NULL, NULL, NULL,
         NULL, NULL, NULL, NULL, NULL, NULL, FALSE, FALSE, FALSE, 'ALLOW', NULL, 4),

        -- Winter Watch '26 Bingo (9 squares: 0..8)
        ('Winter Watch ''26 Bingo', 0, 'Classic Before 1990', 'TITLES', NULL, NULL, NULL, NULL, NULL,
         'MOVIE', NULL, 1989, NULL, NULL, NULL, FALSE, FALSE, FALSE, 'ALLOW', NULL, 1),
        ('Winter Watch ''26 Bingo', 1, 'Subtitles On (Non-English)', 'TITLES', NULL, NULL, NULL, 'NON_ENGLISH', NULL,
         NULL, NULL, NULL, NULL, NULL, NULL, FALSE, FALSE, FALSE, 'ALLOW', NULL, 1),
        ('Winter Watch ''26 Bingo', 2, 'Quick Feature (<= 105m)', 'TITLES', NULL, NULL, NULL, NULL, NULL,
         'MOVIE', NULL, NULL, NULL, 105, NULL, FALSE, FALSE, FALSE, 'ALLOW', NULL, 1),
        ('Winter Watch ''26 Bingo', 3, 'Cozy Rewatch', 'TITLES', NULL, NULL, NULL, NULL, NULL,
         NULL, NULL, NULL, NULL, NULL, NULL, FALSE, FALSE, FALSE, 'REWATCH_ONLY', NULL, 1),
        ('Winter Watch ''26 Bingo', 4, 'On Your Subscription Plan', 'TITLES', NULL, NULL, NULL, NULL, NULL,
         NULL, NULL, NULL, NULL, NULL, NULL, FALSE, TRUE, FALSE, 'ALLOW', NULL, 1),
        ('Winter Watch ''26 Bingo', 5, 'Family-Safe Screening', 'TITLES', NULL, NULL, NULL, NULL, NULL,
         NULL, NULL, NULL, NULL, NULL, NULL, TRUE, FALSE, FALSE, 'ALLOW', NULL, 1),
        ('Winter Watch ''26 Bingo', 6, 'Anime or Animation', 'TITLES', 'Anime', NULL, NULL, NULL, NULL,
         NULL, NULL, NULL, NULL, NULL, NULL, FALSE, FALSE, FALSE, 'ALLOW', NULL, 1),
        ('Winter Watch ''26 Bingo', 7, 'Finish a TV Series', 'SERIES_FINISHED', NULL, NULL, NULL, NULL, NULL,
         'SERIES', NULL, NULL, NULL, NULL, NULL, FALSE, FALSE, FALSE, 'ALLOW', NULL, 1),
        ('Winter Watch ''26 Bingo', 8, 'Deep Critique (120+ chars)', 'TITLES', NULL, NULL, NULL, NULL, NULL,
         NULL, NULL, NULL, NULL, NULL, NULL, FALSE, FALSE, FALSE, 'ALLOW', 120, 1)
)
INSERT INTO challenge_criteria (
    challenge_id, position, label, metric, genre, country, region, original_language, director,
    media_type, min_year, max_year, min_runtime, max_runtime, vibe_tag,
    family_safe_only, owned_platform_only, pool_only, rewatch_policy, min_review_chars, required_count
)
SELECT
    wc.id, cd.pos, cd.label, cd.metric, cd.genre, cd.country, cd.region, cd.orig_lang, cd.director,
    cd.media_type, cd.min_year, cd.max_year, cd.min_rt, cd.max_rt, cd.vibe_tag,
    cd.fam_safe, cd.owned_only, cd.pool_only, cd.rewatch_pol, cd.min_chars, cd.req_cnt
FROM criteria_defs cd
JOIN watch_challenges wc ON LOWER(TRIM(wc.title)) = LOWER(TRIM(cd.ch_title))
ON CONFLICT (challenge_id, position) DO UPDATE SET
    label               = EXCLUDED.label,
    metric              = EXCLUDED.metric,
    genre               = EXCLUDED.genre,
    country             = EXCLUDED.country,
    region              = EXCLUDED.region,
    original_language   = EXCLUDED.original_language,
    director            = EXCLUDED.director,
    media_type          = EXCLUDED.media_type,
    min_year            = EXCLUDED.min_year,
    max_year            = EXCLUDED.max_year,
    min_runtime         = EXCLUDED.min_runtime,
    max_runtime         = EXCLUDED.max_runtime,
    vibe_tag            = EXCLUDED.vibe_tag,
    family_safe_only    = EXCLUDED.family_safe_only,
    owned_platform_only = EXCLUDED.owned_platform_only,
    pool_only           = EXCLUDED.pool_only,
    rewatch_policy      = EXCLUDED.rewatch_policy,
    min_review_chars    = EXCLUDED.min_review_chars,
    required_count      = EXCLUDED.required_count;

-- 5. Populate curated pool items for Circle Festival Spotlight
INSERT INTO challenge_pool_items (challenge_id, media_id)
SELECT wc.id, m.id
FROM watch_challenges wc
JOIN media_items m ON m.tmdb_id IN ('413669', '996106', '5801', '389', '12477', '129', '496243', '27205', '1124')
WHERE LOWER(TRIM(wc.title)) = LOWER('Circle Festival Spotlight')
ON CONFLICT (challenge_id, media_id) DO NOTHING;

-- 6. Seed December 2026 demo watch logs (strictly avoiding Titles #4-#6 for obdhi@cinecircle.com)
WITH demo_logs (
    user_email, tmdb_key, story, acting, visuals, music, rewatch_sc,
    body, is_rw, w_date, c_ts
) AS (
    VALUES
        -- Ayman December logs: completes Row 1 of Winter Bingo (Before 1990 + Non-English + <=105m) + Nolan trio for Auteur Devotee!
        ('ayman@cinecircle.com', '389',    10, 10, 9,  8, 10, 'Twelve jurors in a single room creating more suspense than most modern blockbusters; every character turn lands with surgical precision.', FALSE, DATE '2026-12-03', TIMESTAMP '2026-12-03 21:15:00'),
        ('ayman@cinecircle.com', '413669',  9, 10, 9,  8,  9, 'Chanchal Chowdhury switches personas so effortlessly you forget it is one actor carrying the entire cat-and-mouse thriller.', FALSE, DATE '2026-12-05', TIMESTAMP '2026-12-05 22:10:00'),
        ('ayman@cinecircle.com', '552532',  8,  9, 8,  8,  8, 'Atmospheric Misir Ali adaptation that balances psychological inquiry with eerie Dhaka apartment tension under two hours.', FALSE, DATE '2026-12-07', TIMESTAMP '2026-12-07 20:45:00'),
        ('ayman@cinecircle.com', '27205',   9,  9, 10, 10, 9, 'Rewatching those rotating hallway choreography sequences with Hans Zimmer shaking the room still feels electric.', TRUE,  DATE '2026-12-08', TIMESTAMP '2026-12-08 23:00:00'),
        ('ayman@cinecircle.com', '157336',  9,  9, 10, 10, 9, 'Docking scene and Miller''s planet waves remain peak big-screen sci-fi emotion.', FALSE, DATE '2026-12-09', TIMESTAMP '2026-12-09 22:30:00'),
        ('ayman@cinecircle.com', '1124',    9,  9,  9,  8, 9, 'Every second viewing reveals clues hidden right in plain sight from the opening birdcage trick.', FALSE, DATE '2026-12-10', TIMESTAMP '2026-12-10 21:40:00'),

        -- Obdhi & Noshin December logs (strictly on safety-pack titles, never touching starter rn 4..6!)
        ('obdhi@cinecircle.com', '129',    10,  9, 10, 10, 10, 'Train ride across the flooded tracks remains one of the quietest, most moving sequences in animation history.', FALSE, DATE '2026-12-04', TIMESTAMP '2026-12-04 20:00:00'),
        ('obdhi@cinecircle.com', '496243', 10, 10,  9,  9,  9, 'Shifts from razor-sharp upstairs-downstairs satire into pure basement dread without missing a single beat.', FALSE, DATE '2026-12-06', TIMESTAMP '2026-12-06 21:30:00'),
        ('obdhi@cinecircle.com', '552532',  8,  9,  8,  8,  8, 'Tight runtime and haunting sound design make it an easy weekend thriller recommendation.', FALSE, DATE '2026-12-09', TIMESTAMP '2026-12-09 21:00:00'),
        ('noshin@cinecircle.com', '389',    9, 10,  8,  8,  9, 'Masterclass in blocking and escalating tension inside ninety-six minutes.', FALSE, DATE '2026-12-05', TIMESTAMP '2026-12-05 19:45:00')
)
INSERT INTO reviews (
    user_id, media_id, story_score, acting_score, visuals_score, music_score, rewatch_score,
    overall_score, review_text, is_rewatch, watched_date, created_at
)
SELECT
    u.id,
    m.id,
    dl.story,
    dl.acting,
    dl.visuals,
    dl.music,
    dl.rewatch_sc,
    ROUND((dl.story * 0.30 + dl.acting * 0.20 + dl.visuals * 0.20 + dl.music * 0.15 + dl.rewatch_sc * 0.15)::numeric, 2)::double precision,
    dl.body,
    dl.is_rw,
    dl.w_date,
    dl.c_ts
FROM demo_logs dl
JOIN users u ON LOWER(TRIM(u.email)) = LOWER(dl.user_email)
JOIN media_items m ON m.tmdb_id = dl.tmdb_key
WHERE NOT EXISTS (
    SELECT 1
    FROM reviews r
    WHERE r.user_id = u.id
      AND r.media_id = m.id
      AND r.watched_date = dl.w_date
      AND r.is_rewatch = dl.is_rw
);

-- 7. Enroll starter Circle members in seasonal challenges so social counts & finishers light up
WITH enrollments (user_email, ch_title, pre_tier, pre_earned_at, is_celeb) AS (
    VALUES
        ('ayman@cinecircle.com',  'Winter Watch ''26 Bingo',   NULL,     NULL,                          TRUE),
        ('ayman@cinecircle.com',  'Fast Thriller Sprint',      NULL,     NULL,                          TRUE),
        ('ayman@cinecircle.com',  'Passport Season ''27',      'BRONZE', TIMESTAMP '2026-12-08 22:00',  TRUE),
        ('ayman@cinecircle.com',  'Circle Festival Spotlight', 'SILVER', TIMESTAMP '2026-12-10 22:00',  TRUE),
        ('ayman@cinecircle.com',  'Ekushey & Bangla Screens',  NULL,     NULL,                          TRUE),
        ('ayman@cinecircle.com',  'Autumn Mystery ''26',       'SILVER', TIMESTAMP '2026-11-25 21:30',  TRUE),

        ('obdhi@cinecircle.com',  'Winter Watch ''26 Bingo',   'BRONZE', TIMESTAMP '2026-12-09 21:15',  TRUE),
        ('obdhi@cinecircle.com',  'Circle Festival Spotlight', 'BRONZE', TIMESTAMP '2026-12-09 21:20',  TRUE),
        ('obdhi@cinecircle.com',  'Passport Season ''27',      'BRONZE', TIMESTAMP '2026-12-09 21:25',  TRUE),
        ('obdhi@cinecircle.com',  'Autumn Mystery ''26',       'BRONZE', TIMESTAMP '2026-11-18 20:00',  TRUE),

        ('noshin@cinecircle.com', 'Winter Watch ''26 Bingo',   NULL,     NULL,                          TRUE),
        ('noshin@cinecircle.com', 'Fast Thriller Sprint',      NULL,     NULL,                          TRUE),
        ('amir@cinecircle.com',   'Passport Season ''27',      NULL,     NULL,                          TRUE)
)
INSERT INTO user_challenges (
    user_id, challenge_id, completed_count, badge_unlocked, is_active, joined_at, current_tier, tier_earned_at, celebrated
)
SELECT
    u.id,
    wc.id,
    0,
    COALESCE(e.pre_tier = 'GOLD', FALSE),
    TRUE,
    TIMESTAMP '2026-12-01 10:00:00',
    e.pre_tier,
    e.pre_earned_at,
    e.is_celeb
FROM enrollments e
JOIN users u ON LOWER(TRIM(u.email)) = LOWER(e.user_email)
JOIN watch_challenges wc ON LOWER(TRIM(wc.title)) = LOWER(TRIM(e.ch_title))
ON CONFLICT (user_id, challenge_id) DO NOTHING;

-- Pre-seed Obdhi's earned milestones & pinned showcase so visiting a friend's Trophy Cabinet looks rich right away
WITH friend_milestones (user_email, code, note) AS (
    VALUES
        ('obdhi@cinecircle.com', 'LOGS_1',     NULL),
        ('obdhi@cinecircle.com', 'REWATCH_5',  NULL),
        ('obdhi@cinecircle.com', 'COUNTRIES_5', NULL)
)
INSERT INTO user_milestones (user_id, milestone_code, earned_at, celebrated, detail_note)
SELECT u.id, fm.code, TIMESTAMP '2026-12-09 21:30:00', TRUE, fm.note
FROM friend_milestones fm
JOIN users u ON LOWER(TRIM(u.email)) = LOWER(fm.user_email)
WHERE fm.code IN ('LOGS_1', 'COUNTRIES_5')
ON CONFLICT (user_id, milestone_code) DO NOTHING;

INSERT INTO user_badge_pins (user_id, slot, badge_key)
SELECT u.id, 1, 'MILESTONE:LOGS_1'
FROM users u
WHERE LOWER(TRIM(u.email)) = 'obdhi@cinecircle.com'
ON CONFLICT DO NOTHING;
