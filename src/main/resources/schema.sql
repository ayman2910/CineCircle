-- ============================================================
-- CineCircle PostgreSQL Schema (CSE470 Group 4)
-- Shared across all 4 team members (Explicit SQL / JdbcTemplate)
-- ============================================================

CREATE TABLE IF NOT EXISTS users (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(100) NOT NULL,
    email VARCHAR(150) UNIQUE NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    role VARCHAR(30) NOT NULL DEFAULT 'VIEWER',
    trust_score INT NOT NULL DEFAULT 100,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS user_subscriptions (
    user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    platform_name VARCHAR(50) NOT NULL,
    PRIMARY KEY (user_id, platform_name)
);

CREATE TABLE IF NOT EXISTS media_items (
    id BIGSERIAL PRIMARY KEY,
    tmdb_id VARCHAR(50) UNIQUE,
    title VARCHAR(200) NOT NULL,
    media_type VARCHAR(20) NOT NULL DEFAULT 'MOVIE',
    genre VARCHAR(100) NOT NULL,
    country VARCHAR(80) DEFAULT 'USA',
    release_year INT,
    runtime_minutes INT NOT NULL DEFAULT 120,
    vibe_tags VARCHAR(255),
    poster_path VARCHAR(255),
    overview TEXT,
    is_family_safe BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE TABLE IF NOT EXISTS streaming_availability (
    id BIGSERIAL PRIMARY KEY,
    media_id BIGINT NOT NULL REFERENCES media_items(id) ON DELETE CASCADE,
    platform_name VARCHAR(50) NOT NULL,
    access_type VARCHAR(30) NOT NULL DEFAULT 'SUBSCRIPTION',
    price DECIMAL(8,2) DEFAULT 0.00
);

CREATE TABLE IF NOT EXISTS episodes (
    id BIGSERIAL PRIMARY KEY,
    series_media_id BIGINT NOT NULL REFERENCES media_items(id) ON DELETE CASCADE,
    season_number INT NOT NULL,
    episode_number INT NOT NULL,
    title VARCHAR(200) NOT NULL,
    runtime_minutes INT NOT NULL DEFAULT 45,
    UNIQUE (series_media_id, season_number, episode_number)
);

CREATE TABLE IF NOT EXISTS reviews (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    media_id BIGINT NOT NULL REFERENCES media_items(id) ON DELETE CASCADE,
    story_score INT NOT NULL CHECK (story_score BETWEEN 1 AND 10),
    acting_score INT NOT NULL CHECK (acting_score BETWEEN 1 AND 10),
    visuals_score INT NOT NULL CHECK (visuals_score BETWEEN 1 AND 10),
    music_score INT NOT NULL CHECK (music_score BETWEEN 1 AND 10),
    rewatch_score INT NOT NULL CHECK (rewatch_score BETWEEN 1 AND 10),
    overall_score DOUBLE PRECISION NOT NULL,
    review_text TEXT,
    is_rewatch BOOLEAN NOT NULL DEFAULT FALSE,
    watched_date DATE NOT NULL DEFAULT CURRENT_DATE,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS episode_progress (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    series_media_id BIGINT NOT NULL REFERENCES media_items(id) ON DELETE CASCADE,
    highest_season INT NOT NULL DEFAULT 1,
    highest_episode INT NOT NULL DEFAULT 0,
    watch_status VARCHAR(20) NOT NULL DEFAULT 'WATCHING',
    target_finish_date DATE,
    UNIQUE (user_id, series_media_id)
);

CREATE TABLE IF NOT EXISTS watchlist_items (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    media_id BIGINT NOT NULL REFERENCES media_items(id) ON DELETE CASCADE,
    added_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    last_interacted_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    priority_score DOUBLE PRECISION DEFAULT 0.0,
    is_archived BOOLEAN NOT NULL DEFAULT FALSE,
    UNIQUE (user_id, media_id)
);

CREATE TABLE IF NOT EXISTS content_advisory_votes (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    media_id BIGINT NOT NULL REFERENCES media_items(id) ON DELETE CASCADE,
    warning_category VARCHAR(50) NOT NULL,
    is_safe_vote BOOLEAN NOT NULL DEFAULT FALSE,
    UNIQUE (user_id, media_id, warning_category)
);

CREATE TABLE IF NOT EXISTS discussion_posts (
    id BIGSERIAL PRIMARY KEY,
    author_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    media_id BIGINT NOT NULL REFERENCES media_items(id) ON DELETE CASCADE,
    checkpoint_season INT NOT NULL DEFAULT 0,
    checkpoint_episode INT NOT NULL DEFAULT 0,
    content TEXT NOT NULL,
    report_count INT NOT NULL DEFAULT 0,
    is_quarantined BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS spoiler_reports (
    id BIGSERIAL PRIMARY KEY,
    post_id BIGINT NOT NULL REFERENCES discussion_posts(id) ON DELETE CASCADE,
    reporter_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    reason VARCHAR(255),
    resolution_status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (post_id, reporter_id)
);

CREATE TABLE IF NOT EXISTS franchise_guides (
    id BIGSERIAL PRIMARY KEY,
    franchise_name VARCHAR(150) NOT NULL,
    description TEXT
);

CREATE TABLE IF NOT EXISTS franchise_guide_items (
    id BIGSERIAL PRIMARY KEY,
    franchise_id BIGINT NOT NULL REFERENCES franchise_guides(id) ON DELETE CASCADE,
    media_id BIGINT NOT NULL REFERENCES media_items(id) ON DELETE CASCADE,
    release_order INT NOT NULL,
    chronological_order INT NOT NULL
);

CREATE TABLE IF NOT EXISTS custom_lists (
    id BIGSERIAL PRIMARY KEY,
    creator_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    title VARCHAR(150) NOT NULL,
    list_type VARCHAR(20) NOT NULL DEFAULT 'RANKED',
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS custom_list_items (
    id BIGSERIAL PRIMARY KEY,
    list_id BIGINT NOT NULL REFERENCES custom_lists(id) ON DELETE CASCADE,
    media_id BIGINT NOT NULL REFERENCES media_items(id) ON DELETE CASCADE,
    rank_position INT,
    tier_label VARCHAR(5)
);

CREATE TABLE IF NOT EXISTS group_lobbies (
    id BIGSERIAL PRIMARY KEY,
    host_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    room_code VARCHAR(12) UNIQUE NOT NULL,
    max_runtime_cap INT DEFAULT 180,
    status VARCHAR(20) NOT NULL DEFAULT 'OPEN',
    winning_media_id BIGINT REFERENCES media_items(id),
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS lobby_members (
    lobby_id BIGINT NOT NULL REFERENCES group_lobbies(id) ON DELETE CASCADE,
    user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    PRIMARY KEY (lobby_id, user_id)
);

CREATE TABLE IF NOT EXISTS lobby_votes (
    id BIGSERIAL PRIMARY KEY,
    lobby_id BIGINT NOT NULL REFERENCES group_lobbies(id) ON DELETE CASCADE,
    user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    media_id BIGINT NOT NULL REFERENCES media_items(id) ON DELETE CASCADE,
    vote_type VARCHAR(10) NOT NULL,
    UNIQUE (lobby_id, user_id, media_id)
);

CREATE TABLE IF NOT EXISTS recommendation_prompts (
    id BIGSERIAL PRIMARY KEY,
    author_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    prompt_text TEXT NOT NULL,
    desired_vibe VARCHAR(100),
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS recommendation_replies (
    id BIGSERIAL PRIMARY KEY,
    prompt_id BIGINT NOT NULL REFERENCES recommendation_prompts(id) ON DELETE CASCADE,
    responder_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    suggested_media_id BIGINT NOT NULL REFERENCES media_items(id) ON DELETE CASCADE,
    comment_text TEXT,
    upvotes INT NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS buddy_watches (
    id BIGSERIAL PRIMARY KEY,
    sender_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    receiver_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    media_id BIGINT NOT NULL REFERENCES media_items(id) ON DELETE CASCADE,
    deadline DATE,
    status VARCHAR(20) NOT NULL DEFAULT 'PROPOSED',
    is_comparison_unlocked BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE TABLE IF NOT EXISTS movie_clubs (
    id BIGSERIAL PRIMARY KEY,
    moderator_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    club_name VARCHAR(150) NOT NULL,
    theme VARCHAR(150),
    current_movie_id BIGINT REFERENCES media_items(id),
    cycle_state VARCHAR(20) NOT NULL DEFAULT 'NOMINATION'
);

CREATE TABLE IF NOT EXISTS movie_club_members (
    club_id BIGINT NOT NULL REFERENCES movie_clubs(id) ON DELETE CASCADE,
    user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    PRIMARY KEY (club_id, user_id)
);

CREATE TABLE IF NOT EXISTS tournament_brackets (
    id BIGSERIAL PRIMARY KEY,
    title VARCHAR(150) NOT NULL,
    current_round INT NOT NULL DEFAULT 1,
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE'
);

CREATE TABLE IF NOT EXISTS bracket_matchups (
    id BIGSERIAL PRIMARY KEY,
    bracket_id BIGINT NOT NULL REFERENCES tournament_brackets(id) ON DELETE CASCADE,
    round_number INT NOT NULL,
    media_a_id BIGINT REFERENCES media_items(id),
    media_b_id BIGINT REFERENCES media_items(id),
    votes_a INT NOT NULL DEFAULT 0,
    votes_b INT NOT NULL DEFAULT 0,
    winner_media_id BIGINT REFERENCES media_items(id)
);

CREATE TABLE IF NOT EXISTS watch_challenges (
    id BIGSERIAL PRIMARY KEY,
    title VARCHAR(150) NOT NULL,
    description TEXT,
    required_genre VARCHAR(80),
    max_runtime_rule INT,
    required_count INT NOT NULL DEFAULT 3,
    badge_name VARCHAR(100) NOT NULL
);

CREATE TABLE IF NOT EXISTS user_challenges (
    user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    challenge_id BIGINT NOT NULL REFERENCES watch_challenges(id) ON DELETE CASCADE,
    completed_count INT NOT NULL DEFAULT 0,
    badge_unlocked BOOLEAN NOT NULL DEFAULT FALSE,
    PRIMARY KEY (user_id, challenge_id)
);
-- ============================================================
-- Feature F6 Extension: Per-Episode 5-Category Reviews
-- Isolated table (episode_reviews) — never touches reviews.
-- Safe & idempotent for Neon SQL Editor execution.
-- ============================================================

CREATE TABLE IF NOT EXISTS episode_reviews (
                                               id BIGSERIAL PRIMARY KEY,
                                               user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    episode_id BIGINT NOT NULL REFERENCES episodes(id) ON DELETE CASCADE,
    story_score INT NOT NULL CHECK (story_score BETWEEN 1 AND 10),
    acting_score INT NOT NULL CHECK (acting_score BETWEEN 1 AND 10),
    visuals_score INT NOT NULL CHECK (visuals_score BETWEEN 1 AND 10),
    music_score INT NOT NULL CHECK (music_score BETWEEN 1 AND 10),
    rewatch_score INT NOT NULL CHECK (rewatch_score BETWEEN 1 AND 10),
    overall_score DOUBLE PRECISION NOT NULL,
    review_text TEXT,
    watched_date DATE NOT NULL DEFAULT CURRENT_DATE,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (user_id, episode_id)
    );

CREATE INDEX IF NOT EXISTS idx_episode_reviews_episode_id ON episode_reviews(episode_id);
CREATE INDEX IF NOT EXISTS idx_episode_reviews_user_id ON episode_reviews(user_id);

-- ============================================================
-- Feature F20: Seasonal Watch Challenges, Bingo & Milestone Badges
-- Safe & idempotent for Neon SQL Editor execution.
-- ============================================================

ALTER TABLE media_items
    ADD COLUMN IF NOT EXISTS original_language VARCHAR(16),
    ADD COLUMN IF NOT EXISTS director          VARCHAR(150);

ALTER TABLE episode_progress
    ADD COLUMN IF NOT EXISTS completed_at TIMESTAMP,
    ADD COLUMN IF NOT EXISTS updated_at   TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP;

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

CREATE TABLE IF NOT EXISTS challenge_criteria (
    id                  BIGSERIAL PRIMARY KEY,
    challenge_id        BIGINT NOT NULL REFERENCES watch_challenges(id) ON DELETE CASCADE,
    position            INT NOT NULL DEFAULT 0,
    label               VARCHAR(100) NOT NULL,
    metric              VARCHAR(30) NOT NULL DEFAULT 'TITLES',
    genre               VARCHAR(80),
    country             VARCHAR(80),
    region              VARCHAR(30),
    original_language   VARCHAR(20),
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
    rewatch_policy      VARCHAR(20) NOT NULL DEFAULT 'ALLOW',
    min_review_chars    INT,
    required_count      INT NOT NULL DEFAULT 1,
    UNIQUE (challenge_id, position)
);

CREATE TABLE IF NOT EXISTS challenge_pool_items (
    challenge_id BIGINT NOT NULL REFERENCES watch_challenges(id) ON DELETE CASCADE,
    media_id     BIGINT NOT NULL REFERENCES media_items(id) ON DELETE CASCADE,
    PRIMARY KEY (challenge_id, media_id)
);

ALTER TABLE user_challenges
    ADD COLUMN IF NOT EXISTS is_active           BOOLEAN NOT NULL DEFAULT TRUE,
    ADD COLUMN IF NOT EXISTS joined_at           TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    ADD COLUMN IF NOT EXISTS current_tier        VARCHAR(10),
    ADD COLUMN IF NOT EXISTS tier_earned_at      TIMESTAMP,
    ADD COLUMN IF NOT EXISTS celebrated          BOOLEAN NOT NULL DEFAULT TRUE,
    ADD COLUMN IF NOT EXISTS baseline_series_ids TEXT NOT NULL DEFAULT '';

CREATE TABLE IF NOT EXISTS user_milestones (
    user_id        BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    milestone_code VARCHAR(40) NOT NULL,
    earned_at      TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    celebrated     BOOLEAN NOT NULL DEFAULT FALSE,
    detail_note    VARCHAR(120),
    PRIMARY KEY (user_id, milestone_code)
);

CREATE TABLE IF NOT EXISTS user_badge_pins (
    user_id   BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    slot      SMALLINT NOT NULL CHECK (slot BETWEEN 1 AND 3),
    badge_key VARCHAR(60) NOT NULL,
    pinned_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (user_id, slot),
    UNIQUE (user_id, badge_key)
);

CREATE INDEX IF NOT EXISTS idx_challenge_criteria_challenge_pos ON challenge_criteria(challenge_id, position);
CREATE INDEX IF NOT EXISTS idx_challenge_pool_challenge ON challenge_pool_items(challenge_id);
CREATE INDEX IF NOT EXISTS idx_user_challenges_challenge_active ON user_challenges(challenge_id) WHERE is_active = TRUE;
CREATE INDEX IF NOT EXISTS idx_user_milestones_user ON user_milestones(user_id);
CREATE INDEX IF NOT EXISTS idx_reviews_user_watched_date ON reviews(user_id, watched_date DESC);
CREATE INDEX IF NOT EXISTS idx_reviews_media_user ON reviews(media_id, user_id);
CREATE INDEX IF NOT EXISTS idx_streaming_availability_media ON streaming_availability(media_id);
CREATE INDEX IF NOT EXISTS idx_discussion_posts_author ON discussion_posts(author_id);

-- ============================================================
-- Feature F17: Community Spoiler Shield & Trust Center
-- + Unified "Sync Once" TMDB Metadata Columns
-- Safe & idempotent for Neon SQL Editor execution.
-- ============================================================

ALTER TABLE media_items
    ADD COLUMN IF NOT EXISTS release_date        DATE,
    ADD COLUMN IF NOT EXISTS last_air_date       DATE,
    ADD COLUMN IF NOT EXISTS top_characters      VARCHAR(300),
    ADD COLUMN IF NOT EXISTS tmdb_rating         DOUBLE PRECISION,
    ADD COLUMN IF NOT EXISTS tmdb_vote_count     INT,
    ADD COLUMN IF NOT EXISTS popularity          DOUBLE PRECISION,
    ADD COLUMN IF NOT EXISTS top_cast            VARCHAR(255),
    ADD COLUMN IF NOT EXISTS certification       VARCHAR(20),
    ADD COLUMN IF NOT EXISTS keywords            VARCHAR(255),
    ADD COLUMN IF NOT EXISTS backdrop_path       VARCHAR(255),
    ADD COLUMN IF NOT EXISTS tagline             VARCHAR(255),
    ADD COLUMN IF NOT EXISTS trailer_key         VARCHAR(32),
    ADD COLUMN IF NOT EXISTS collection_name     VARCHAR(150),
    ADD COLUMN IF NOT EXISTS series_status       VARCHAR(30),
    ADD COLUMN IF NOT EXISTS season_count        INT,
    ADD COLUMN IF NOT EXISTS episode_count       INT,
    ADD COLUMN IF NOT EXISTS spoiler_alert_mode  VARCHAR(20) NOT NULL DEFAULT 'AUTO',
    ADD COLUMN IF NOT EXISTS spoiler_alert_until DATE;

ALTER TABLE discussion_posts
    ADD COLUMN IF NOT EXISTS report_weight_sum  DOUBLE PRECISION NOT NULL DEFAULT 0.0,
    ADD COLUMN IF NOT EXISTS moderation_status  VARCHAR(24) NOT NULL DEFAULT 'CLEAN',
    ADD COLUMN IF NOT EXISTS risk_score         INT NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS risk_clues         VARCHAR(255),
    ADD COLUMN IF NOT EXISTS content_updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    ADD COLUMN IF NOT EXISTS moderated_by       BIGINT REFERENCES users(id) ON DELETE SET NULL,
    ADD COLUMN IF NOT EXISTS moderated_at       TIMESTAMP;

ALTER TABLE reviews
    ADD COLUMN IF NOT EXISTS contains_spoilers     BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS report_count          INT NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS report_weight_sum     DOUBLE PRECISION NOT NULL DEFAULT 0.0,
    ADD COLUMN IF NOT EXISTS is_quarantined        BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS moderation_status     VARCHAR(24) NOT NULL DEFAULT 'CLEAN',
    ADD COLUMN IF NOT EXISTS risk_score            INT NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS risk_clues            VARCHAR(255),
    ADD COLUMN IF NOT EXISTS archived_spoiler_text TEXT,
    ADD COLUMN IF NOT EXISTS content_updated_at    TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    ADD COLUMN IF NOT EXISTS moderated_by          BIGINT REFERENCES users(id) ON DELETE SET NULL,
    ADD COLUMN IF NOT EXISTS moderated_at          TIMESTAMP;

ALTER TABLE episode_reviews
    ADD COLUMN IF NOT EXISTS contains_spoilers     BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS report_count          INT NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS report_weight_sum     DOUBLE PRECISION NOT NULL DEFAULT 0.0,
    ADD COLUMN IF NOT EXISTS is_quarantined        BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS moderation_status     VARCHAR(24) NOT NULL DEFAULT 'CLEAN',
    ADD COLUMN IF NOT EXISTS risk_score            INT NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS risk_clues            VARCHAR(255),
    ADD COLUMN IF NOT EXISTS archived_spoiler_text TEXT,
    ADD COLUMN IF NOT EXISTS content_updated_at    TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    ADD COLUMN IF NOT EXISTS moderated_by          BIGINT REFERENCES users(id) ON DELETE SET NULL,
    ADD COLUMN IF NOT EXISTS moderated_at          TIMESTAMP;

ALTER TABLE spoiler_reports
    ALTER COLUMN post_id DROP NOT NULL;

ALTER TABLE spoiler_reports
    ADD COLUMN IF NOT EXISTS target_type        VARCHAR(24) NOT NULL DEFAULT 'DISCUSSION_POST',
    ADD COLUMN IF NOT EXISTS review_id          BIGINT REFERENCES reviews(id) ON DELETE CASCADE,
    ADD COLUMN IF NOT EXISTS episode_review_id  BIGINT REFERENCES episode_reviews(id) ON DELETE CASCADE,
    ADD COLUMN IF NOT EXISTS reason_category    VARCHAR(40) NOT NULL DEFAULT 'OTHER_SPOILER',
    ADD COLUMN IF NOT EXISTS suggested_season   INT,
    ADD COLUMN IF NOT EXISTS suggested_episode  INT,
    ADD COLUMN IF NOT EXISTS report_weight      DOUBLE PRECISION NOT NULL DEFAULT 1.0,
    ADD COLUMN IF NOT EXISTS resolved_by        BIGINT REFERENCES users(id) ON DELETE SET NULL,
    ADD COLUMN IF NOT EXISTS resolved_at        TIMESTAMP,
    ADD COLUMN IF NOT EXISTS resolution_action  VARCHAR(32),
    ADD COLUMN IF NOT EXISTS moderator_note     VARCHAR(255);

CREATE UNIQUE INDEX IF NOT EXISTS uq_spoiler_reports_review_reporter
    ON spoiler_reports(review_id, reporter_id) WHERE review_id IS NOT NULL;
CREATE UNIQUE INDEX IF NOT EXISTS uq_spoiler_reports_ep_review_reporter
    ON spoiler_reports(episode_review_id, reporter_id) WHERE episode_review_id IS NOT NULL;

CREATE TABLE IF NOT EXISTS trust_events (
    id                BIGSERIAL PRIMARY KEY,
    user_id           BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    actor_id          BIGINT REFERENCES users(id) ON DELETE SET NULL,
    delta             INT NOT NULL,
    resulting_score   INT NOT NULL,
    event_type        VARCHAR(40) NOT NULL,
    summary           VARCHAR(255) NOT NULL,
    related_media_id  BIGINT REFERENCES media_items(id) ON DELETE SET NULL,
    related_report_id BIGINT REFERENCES spoiler_reports(id) ON DELETE SET NULL,
    created_at        TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_trust_events_user_created ON trust_events(user_id, created_at DESC, id DESC);
CREATE INDEX IF NOT EXISTS idx_spoiler_reports_reporter_created ON spoiler_reports(reporter_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_disc_posts_active_mod ON discussion_posts(id)
    WHERE report_count > 0 OR is_quarantined = TRUE OR moderation_status <> 'CLEAN';
CREATE INDEX IF NOT EXISTS idx_reviews_active_mod ON reviews(id)
    WHERE report_count > 0 OR is_quarantined = TRUE OR moderation_status <> 'CLEAN';
CREATE INDEX IF NOT EXISTS idx_ep_reviews_active_mod ON episode_reviews(id)
    WHERE report_count > 0 OR is_quarantined = TRUE OR moderation_status <> 'CLEAN';
