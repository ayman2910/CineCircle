-- ============================================================
-- Feature F6 Extension: Per-Episode 5-Category Reviews
-- Isolated table (episode_reviews) — never touches `reviews`.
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
