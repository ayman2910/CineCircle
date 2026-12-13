-- ============================================================
-- Feature F17: Community Spoiler Shield & Trust Center
-- + Unified "Sync Once" TMDB Metadata Columns (IMPROVEMENTS.md)
-- Safe & idempotent for Neon SQL Editor execution.
-- ============================================================

-- 1. Unified "Sync Once" TMDB Metadata + F17 High-Alert Columns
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

-- 2. Moderation & Edit-Timestamp Columns on Target Tables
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

-- 3. Polymorphic Spoiler Reports (Discussions + Title Reviews + Episode Reviews)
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

-- 4. Trust Score Ledger & Partial Triage Indexes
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
