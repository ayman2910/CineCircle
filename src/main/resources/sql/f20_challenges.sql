-- ============================================================
-- Feature F20: Seasonal Watch Challenges, Bingo & Milestone Badges
-- Safe & idempotent for Neon SQL Editor execution.
-- ============================================================

-- 1. Enrich media_items with original_language & director (nullable, 100% backward-compatible)
ALTER TABLE media_items
    ADD COLUMN IF NOT EXISTS original_language VARCHAR(16),
    ADD COLUMN IF NOT EXISTS director          VARCHAR(150);

-- 2. Stamp real completion timestamps on episode_progress (F07 -> F20 integration)
ALTER TABLE episode_progress
    ADD COLUMN IF NOT EXISTS completed_at TIMESTAMP,
    ADD COLUMN IF NOT EXISTS updated_at   TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP;

-- 3. Extend watch_challenges with seasonal windows, formats, and Bronze/Silver/Gold tiers
ALTER TABLE watch_challenges
    ADD COLUMN IF NOT EXISTS challenge_format    VARCHAR(20) NOT NULL DEFAULT 'TIERED',
    ADD COLUMN IF NOT EXISTS season_label        VARCHAR(60),
    ADD COLUMN IF NOT EXISTS start_date          DATE,
    ADD COLUMN IF NOT EXISTS end_date            DATE,
    ADD COLUMN IF NOT EXISTS tier_bronze         INT,
    ADD COLUMN IF NOT EXISTS tier_silver         INT,
    ADD COLUMN IF NOT EXISTS tier_gold           INT,
    ADD COLUMN IF NOT EXISTS badge_icon          VARCHAR(40) NOT NULL DEFAULT 'trophy',
    ADD COLUMN IF NOT EXISTS is_published        BOOLEAN NOT NULL DEFAULT TRUE,
    ADD COLUMN IF NOT EXISTS source_challenge_id BIGINT REFERENCES watch_challenges(id) ON DELETE SET NULL,
    ADD COLUMN IF NOT EXISTS created_by          BIGINT REFERENCES users(id) ON DELETE SET NULL;

-- 4. Normalized rule criteria (1 row = tiered/variety rule; 9 rows = 3x3 Bingo squares)
CREATE TABLE IF NOT EXISTS challenge_criteria (
    id                  BIGSERIAL PRIMARY KEY,
    challenge_id        BIGINT NOT NULL REFERENCES watch_challenges(id) ON DELETE CASCADE,
    position            INT NOT NULL DEFAULT 0,
    label               VARCHAR(100) NOT NULL,
    metric              VARCHAR(30) NOT NULL DEFAULT 'TITLES', -- TITLES | DISTINCT_COUNTRIES | SERIES_FINISHED
    genre               VARCHAR(80),
    country             VARCHAR(80),
    region              VARCHAR(30),
    original_language   VARCHAR(20),                           -- ISO code ('bn','ja','ko') or 'NON_ENGLISH'
    director            VARCHAR(150),
    media_type          VARCHAR(20),
    min_year            INT,
    max_year            INT,
    min_runtime         INT,
    max_runtime         INT,
    vibe_tag            VARCHAR(60),
    family_safe_only    BOOLEAN NOT NULL DEFAULT FALSE,
    owned_platform_only BOOLEAN NOT NULL DEFAULT FALSE,
    pool_only           BOOLEAN NOT NULL DEFAULT FALSE,
    rewatch_policy      VARCHAR(20) NOT NULL DEFAULT 'ALLOW',  -- ALLOW | FIRST_WATCH_ONLY | REWATCH_ONLY
    min_review_chars    INT,
    required_count      INT NOT NULL DEFAULT 1,
    UNIQUE (challenge_id, position)
);

-- 5. Curated title pools for festival / award / spotlight challenges
CREATE TABLE IF NOT EXISTS challenge_pool_items (
    challenge_id BIGINT NOT NULL REFERENCES watch_challenges(id) ON DELETE CASCADE,
    media_id     BIGINT NOT NULL REFERENCES media_items(id) ON DELETE CASCADE,
    PRIMARY KEY (challenge_id, media_id)
);

-- 6. Extend user_challenges with soft-leave, permanent highest tier, celebration flag & fallback baseline
ALTER TABLE user_challenges
    ADD COLUMN IF NOT EXISTS is_active           BOOLEAN NOT NULL DEFAULT TRUE,
    ADD COLUMN IF NOT EXISTS joined_at           TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    ADD COLUMN IF NOT EXISTS current_tier        VARCHAR(10),
    ADD COLUMN IF NOT EXISTS tier_earned_at      TIMESTAMP,
    ADD COLUMN IF NOT EXISTS celebrated          BOOLEAN NOT NULL DEFAULT TRUE,
    ADD COLUMN IF NOT EXISTS baseline_series_ids TEXT NOT NULL DEFAULT '';

-- 7. Earned lifetime milestone badges
CREATE TABLE IF NOT EXISTS user_milestones (
    user_id        BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    milestone_code VARCHAR(40) NOT NULL,
    earned_at      TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    celebrated     BOOLEAN NOT NULL DEFAULT FALSE,
    detail_note    VARCHAR(120),
    PRIMARY KEY (user_id, milestone_code)
);

-- 8. 3-slot Pinned Badge Showcase for user & Circle friend Trophy Cabinets
CREATE TABLE IF NOT EXISTS user_badge_pins (
    user_id   BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    slot      SMALLINT NOT NULL CHECK (slot BETWEEN 1 AND 3),
    badge_key VARCHAR(60) NOT NULL,
    pinned_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (user_id, slot),
    UNIQUE (user_id, badge_key)
);

-- 9. High-impact B-Tree indexes for Neon PostgreSQL query efficiency
CREATE INDEX IF NOT EXISTS idx_challenge_criteria_challenge_pos ON challenge_criteria(challenge_id, position);
CREATE INDEX IF NOT EXISTS idx_challenge_pool_challenge ON challenge_pool_items(challenge_id);
CREATE INDEX IF NOT EXISTS idx_user_challenges_challenge_active ON user_challenges(challenge_id) WHERE is_active = TRUE;
CREATE INDEX IF NOT EXISTS idx_user_milestones_user ON user_milestones(user_id);
CREATE INDEX IF NOT EXISTS idx_reviews_user_watched_date ON reviews(user_id, watched_date DESC);
CREATE INDEX IF NOT EXISTS idx_reviews_media_user ON reviews(media_id, user_id);
CREATE INDEX IF NOT EXISTS idx_streaming_availability_media ON streaming_availability(media_id);
CREATE INDEX IF NOT EXISTS idx_discussion_posts_author ON discussion_posts(author_id);
