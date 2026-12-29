package com.cinecircle.repository;

import com.cinecircle.model.ChallengeViewModels.ChallengeMetric;
import com.cinecircle.model.ChallengeViewModels.CriterionRow;
import com.cinecircle.model.ChallengeViewModels.RewatchPolicy;
import com.cinecircle.model.MediaReviewSummary;
import com.cinecircle.model.Review;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.SqlParameterValue;
import org.springframework.stereotype.Repository;

import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * Explicit SQL repository for Feature F6 (5-category ratings &amp; reviews) and shared review reads.
 */
@Repository
public class ReviewRepository {

    public record JoinedChallengeCriterionRow(
            long challengeId,
            String challengeTitle,
            CriterionRow criterion,
            boolean inPool,
            boolean onOwnedPlatform
    ) {
    }

    private static final String WEIGHTED_OVERALL_SQL =
            "ROUND((r.story_score * 0.30 + r.acting_score * 0.20 + r.visuals_score * 0.20 "
                    + "+ r.music_score * 0.15 + r.rewatch_score * 0.15)::numeric, 2)::double precision";

    private static final String REVIEW_WITH_MEDIA_SELECT =
            "SELECT r.id, r.user_id, r.media_id, r.story_score, r.acting_score, "
                    + "r.visuals_score, r.music_score, r.rewatch_score, "
                    + WEIGHTED_OVERALL_SQL + " AS overall_score, "
                    + "r.review_text, r.is_rewatch, r.watched_date, r.created_at, "
                    + "r.contains_spoilers, r.report_count, r.is_quarantined, r.moderation_status, "
                    + "u.name AS author_name, "
                    + "m.title AS media_title, m.media_type AS media_type, "
                    + "m.release_year AS media_release_year, m.poster_path AS media_poster_path "
                    + "FROM reviews r "
                    + "JOIN media_items m ON m.id = r.media_id "
                    + "JOIN users u ON u.id = r.user_id ";

    private static final RowMapper<Review> MEDIA_REVIEW_ROW_MAPPER =
            (rs, rowNum) -> mapReview(rs, false);

    private static final RowMapper<Review> USER_REVIEW_ROW_MAPPER =
            (rs, rowNum) -> mapReview(rs, true);

    private static final RowMapper<MediaReviewSummary> SUMMARY_ROW_MAPPER =
            (rs, rowNum) -> mapMediaReviewSummary(rs);

    private final JdbcTemplate jdbcTemplate;

    public ReviewRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * Fetches the catalog hub with community 5-category averages (deduplicated to each user's
     * latest review per title) and the current user's latest overall score in a single query.
     */
    public List<MediaReviewSummary> findHubCatalogSummaries(Long currentUserId,
                                                            String search,
                                                            String mediaType,
                                                            String sort) {
        List<Object> params = new ArrayList<>();
        params.add(new SqlParameterValue(Types.BIGINT, currentUserId));

        StringBuilder whereClause = new StringBuilder("WHERE 1=1");
        if (search != null && !search.isBlank()) {
            whereClause.append(" AND (m.title ILIKE ? OR m.genre ILIKE ? OR m.director ILIKE ? OR m.top_cast ILIKE ?)");
            String pattern = "%" + search.trim() + "%";
            params.add(pattern);
            params.add(pattern);
            params.add(pattern);
            params.add(pattern);
        }

        if (mediaType != null && !mediaType.isBlank()) {
            String normalizedType = mediaType.trim().toUpperCase(Locale.ROOT);
            if ("MOVIE".equals(normalizedType)) {
                whereClause.append(" AND UPPER(m.media_type) = 'MOVIE'");
            } else if ("SERIES".equals(normalizedType) || "TV".equals(normalizedType)) {
                whereClause.append(" AND UPPER(m.media_type) IN ('SERIES', 'TV')");
            }
        }

        String normalizedSort = (sort == null || sort.isBlank())
                ? "highest"
                : sort.trim().toLowerCase(Locale.ROOT);
        String orderByClause = switch (normalizedSort) {
            case "most_reviewed" -> " ORDER BY COALESCE(cs.reviewer_count, 0) DESC, "
                    + "(cs.avg_overall IS NULL) ASC, cs.avg_overall DESC, m.title ASC";
            case "unrated" -> " ORDER BY (ml.user_overall_score IS NOT NULL) ASC, "
                    + "COALESCE(cs.reviewer_count, 0) DESC, m.title ASC";
            default -> " ORDER BY (cs.avg_overall IS NULL) ASC, cs.avg_overall DESC, "
                    + "COALESCE(cs.reviewer_count, 0) DESC, m.title ASC";
        };

        String sql = buildMediaSummarySql(false, whereClause.toString(), orderByClause);
        return jdbcTemplate.query(sql, SUMMARY_ROW_MAPPER, params.toArray());
    }

    /**
     * Fetches a single media title together with its 5-category community averages
     * and the logged-in user's latest score in one query.
     */
    public Optional<MediaReviewSummary> findMediaSummaryById(Long mediaId, Long currentUserId) {
        if (mediaId == null) {
            return Optional.empty();
        }
        String sql = buildMediaSummarySql(true, "WHERE m.id = ?", "");
        List<MediaReviewSummary> results = jdbcTemplate.query(
                sql,
                SUMMARY_ROW_MAPPER,
                mediaId,
                mediaId,
                new SqlParameterValue(Types.BIGINT, currentUserId),
                mediaId
        );
        return results.stream().findFirst();
    }

    /**
     * Returns all reviews for a given media title with reviewer display names.
     */
    public List<Review> findReviewsByMediaId(Long mediaId) {
        if (mediaId == null) {
            return List.of();
        }
        String sql = "SELECT r.id, r.user_id, r.media_id, r.story_score, r.acting_score, "
                + "r.visuals_score, r.music_score, r.rewatch_score, "
                + WEIGHTED_OVERALL_SQL + " AS overall_score, "
                + "r.review_text, r.is_rewatch, r.watched_date, r.created_at, "
                + "r.contains_spoilers, r.report_count, r.is_quarantined, r.moderation_status, "
                + "u.name AS author_name "
                + "FROM reviews r "
                + "JOIN users u ON u.id = r.user_id "
                + "WHERE r.media_id = ? "
                + "ORDER BY r.watched_date DESC, r.created_at DESC, r.id DESC";
        return jdbcTemplate.query(sql, MEDIA_REVIEW_ROW_MAPPER, mediaId);
    }

    /**
     * Returns all reviews authored by a user joined with media metadata for the "My Reviews" view.
     */
    public List<Review> findReviewsByUserId(Long userId) {
        if (userId == null) {
            return List.of();
        }
        String sql = REVIEW_WITH_MEDIA_SELECT
                + "WHERE r.user_id = ? "
                + "ORDER BY r.watched_date DESC, r.created_at DESC, r.id DESC";
        return jdbcTemplate.query(sql, USER_REVIEW_ROW_MAPPER, userId);
    }

    /**
     * Fetches a specific review only if owned by {@code userId}.
     */
    public Optional<Review> findByIdAndUserId(Long reviewId, Long userId) {
        if (reviewId == null || userId == null) {
            return Optional.empty();
        }
        String sql = REVIEW_WITH_MEDIA_SELECT + "WHERE r.id = ? AND r.user_id = ?";
        List<Review> results = jdbcTemplate.query(sql, USER_REVIEW_ROW_MAPPER, reviewId, userId);
        return results.stream().findFirst();
    }

    /**
     * Inserts a new review and returns the generated database primary key.
     */
    public Long insertReview(Review review) {
        if (review == null) {
            throw new IllegalArgumentException("Review must not be null");
        }
        Date watchedSqlDate = Date.valueOf(
                review.getWatchedDate() != null ? review.getWatchedDate() : LocalDate.now()
        );
        String sql = "INSERT INTO reviews ("
                + "user_id, media_id, story_score, acting_score, visuals_score, "
                + "music_score, rewatch_score, overall_score, review_text, is_rewatch, watched_date, "
                + "contains_spoilers, is_quarantined, moderation_status, risk_score, risk_clues"
                + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) RETURNING id";
        String modStatus = (review.getModerationStatus() == null || review.getModerationStatus().isBlank())
                ? "CLEAN"
                : review.getModerationStatus();
        Long generatedId = jdbcTemplate.queryForObject(
                sql,
                Long.class,
                review.getUserId(),
                review.getMediaId(),
                review.getStoryScore(),
                review.getActingScore(),
                review.getVisualsScore(),
                review.getMusicScore(),
                review.getRewatchScore(),
                review.getOverallScore(),
                review.getReviewText(),
                review.isRewatch(),
                watchedSqlDate,
                review.isContainsSpoilers(),
                review.isQuarantined(),
                modStatus,
                review.getRiskScore(),
                review.getRiskClues()
        );
        if (generatedId != null) {
            review.setId(generatedId);
        }
        return generatedId;
    }

    /**
     * Updates an existing review owned by {@code review.getUserId()}.
     */
    public int updateReview(Review review) {
        if (review == null || review.getId() == null || review.getUserId() == null) {
            return 0;
        }
        Date watchedSqlDate = Date.valueOf(
                review.getWatchedDate() != null ? review.getWatchedDate() : LocalDate.now()
        );
        String sql = "UPDATE reviews "
                + "SET story_score = ?, acting_score = ?, visuals_score = ?, music_score = ?, "
                + "rewatch_score = ?, overall_score = ?, review_text = ?, watched_date = ?, "
                + "contains_spoilers = CASE WHEN moderation_status = 'MOD_LOCKED_SPOILER' THEN TRUE ELSE ? END, "
                + "is_quarantined = (is_quarantined OR ?), "
                + "moderation_status = CASE WHEN ? THEN 'PRE_SHIELDED' "
                + "    WHEN moderation_status = 'MOD_REDACTED' AND ? IS NOT NULL THEN 'CLEAN' "
                + "    ELSE moderation_status END, "
                + "risk_score = ?, risk_clues = ?, content_updated_at = CURRENT_TIMESTAMP "
                + "WHERE id = ? AND user_id = ?";
        return jdbcTemplate.update(
                sql,
                review.getStoryScore(),
                review.getActingScore(),
                review.getVisualsScore(),
                review.getMusicScore(),
                review.getRewatchScore(),
                review.getOverallScore(),
                review.getReviewText(),
                watchedSqlDate,
                review.isContainsSpoilers(),
                review.isQuarantined(),
                review.isQuarantined(),
                review.getReviewText(),
                review.getRiskScore(),
                review.getRiskClues(),
                review.getId(),
                review.getUserId()
        );
    }

    /**
     * Deletes a review only if owned by {@code userId}.
     */
    public int deleteReview(Long reviewId, Long userId) {
        if (reviewId == null || userId == null) {
            return 0;
        }
        String sql = "DELETE FROM reviews WHERE id = ? AND user_id = ?";
        return jdbcTemplate.update(sql, reviewId, userId);
    }

    public boolean isMediaInActiveWatchlist(Long userId, Long mediaId) {
        if (userId == null || mediaId == null) {
            return false;
        }
        Boolean exists = jdbcTemplate.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM watchlist_items "
                        + "WHERE user_id = ? AND media_id = ? AND is_archived = FALSE)",
                Boolean.class,
                userId,
                mediaId
        );
        return Boolean.TRUE.equals(exists);
    }

    public Set<Long> findPendingReportedReviewIdsByUser(Long userId, Long mediaId) {
        if (userId == null || mediaId == null) {
            return Set.of();
        }
        List<Long> ids = jdbcTemplate.query(
                "SELECT sr.review_id FROM spoiler_reports sr "
                        + "JOIN reviews r ON r.id = sr.review_id "
                        + "WHERE sr.reporter_id = ? AND r.media_id = ? AND sr.resolution_status = 'PENDING'",
                (rs, rn) -> rs.getLong("review_id"),
                userId, mediaId
        );
        return new HashSet<>(ids);
    }

    public boolean hasUserCompletedSeries(Long userId, Long seriesMediaId) {
        if (userId == null || seriesMediaId == null) {
            return false;
        }
        Boolean completed = jdbcTemplate.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM episode_progress "
                        + "WHERE user_id = ? AND series_media_id = ? AND UPPER(watch_status) = 'COMPLETED')",
                Boolean.class,
                userId, seriesMediaId
        );
        return Boolean.TRUE.equals(completed);
    }

    /**
     * Loads criteria strictly for the viewer's joined, active, live-season F20 challenges in 1 query.
     */
    public List<JoinedChallengeCriterionRow> findJoinedActiveChallengeCriteria(Long userId, Long mediaId) {
        if (userId == null || mediaId == null || jdbcTemplate == null) {
            return List.of();
        }
        String sql = "SELECT "
                + "    wc.id AS challenge_id, "
                + "    wc.title AS challenge_title, "
                + "    wc.required_genre AS legacy_genre, "
                + "    wc.max_runtime_rule AS legacy_max_runtime, "
                + "    cc.id AS criterion_id, "
                + "    cc.position, "
                + "    cc.label, "
                + "    cc.metric, "
                + "    cc.genre, "
                + "    cc.country, "
                + "    cc.region, "
                + "    cc.original_language, "
                + "    cc.director, "
                + "    cc.media_type, "
                + "    cc.min_year, "
                + "    cc.max_year, "
                + "    cc.min_runtime, "
                + "    cc.max_runtime, "
                + "    cc.vibe_tag, "
                + "    COALESCE(cc.family_safe_only, FALSE) AS family_safe_only, "
                + "    COALESCE(cc.owned_platform_only, FALSE) AS owned_platform_only, "
                + "    COALESCE(cc.pool_only, FALSE) AS pool_only, "
                + "    cc.rewatch_policy, "
                + "    cc.min_review_chars, "
                + "    COALESCE(cc.required_count, 1) AS required_count, "
                + "    EXISTS ( "
                + "        SELECT 1 FROM challenge_pool_items cpi "
                + "        WHERE cpi.challenge_id = wc.id AND cpi.media_id = ? "
                + "    ) AS in_pool, "
                + "    EXISTS ( "
                + "        SELECT 1 FROM streaming_availability sa "
                + "        JOIN user_subscriptions us "
                + "          ON LOWER(TRIM(us.platform_name)) = LOWER(TRIM(sa.platform_name)) "
                + "        WHERE us.user_id = ? "
                + "          AND sa.media_id = ? "
                + "          AND UPPER(TRIM(sa.access_type)) IN ('SUBSCRIPTION', 'FREE') "
                + "    ) AS on_owned_platform "
                + "FROM user_challenges uc "
                + "JOIN watch_challenges wc ON wc.id = uc.challenge_id "
                + "LEFT JOIN challenge_criteria cc ON cc.challenge_id = wc.id "
                + "WHERE uc.user_id = ? "
                + "  AND uc.is_active = TRUE "
                + "  AND wc.is_published = TRUE "
                + "  AND (wc.start_date IS NULL OR wc.start_date <= CURRENT_DATE) "
                + "  AND (wc.end_date IS NULL OR wc.end_date >= CURRENT_DATE) "
                + "ORDER BY wc.id ASC, cc.position ASC NULLS LAST";

        return jdbcTemplate.query(sql, (rs, rowNum) -> {
            long challengeId = rs.getLong("challenge_id");
            String challengeTitle = rs.getString("challenge_title");
            CriterionRow criterion;
            if (rs.getObject("criterion_id") == null) {
                criterion = new CriterionRow(
                        0L, challengeId, 0, challengeTitle, ChallengeMetric.TITLES,
                        rs.getString("legacy_genre"), null, null, null, null, null,
                        null, null, null, (Integer) rs.getObject("legacy_max_runtime"),
                        null, false, false, false, RewatchPolicy.ALLOW, null, 1
                );
            } else {
                criterion = new CriterionRow(
                        rs.getLong("criterion_id"),
                        challengeId,
                        rs.getInt("position"),
                        rs.getString("label"),
                        ChallengeMetric.fromDb(rs.getString("metric")),
                        rs.getString("genre"),
                        rs.getString("country"),
                        rs.getString("region"),
                        rs.getString("original_language"),
                        rs.getString("director"),
                        rs.getString("media_type"),
                        (Integer) rs.getObject("min_year"),
                        (Integer) rs.getObject("max_year"),
                        (Integer) rs.getObject("min_runtime"),
                        (Integer) rs.getObject("max_runtime"),
                        rs.getString("vibe_tag"),
                        rs.getBoolean("family_safe_only"),
                        rs.getBoolean("owned_platform_only"),
                        rs.getBoolean("pool_only"),
                        RewatchPolicy.fromDb(rs.getString("rewatch_policy")),
                        (Integer) rs.getObject("min_review_chars"),
                        rs.getInt("required_count")
                );
            }
            return new JoinedChallengeCriterionRow(
                    challengeId,
                    challengeTitle,
                    criterion,
                    rs.getBoolean("in_pool"),
                    rs.getBoolean("on_owned_platform")
            );
        }, mediaId, userId, mediaId, userId);
    }

    /**
     * Backward-compatible alias for {@link #findReviewsByMediaId(Long)}.
     */
    public List<Review> findByMediaId(Long mediaId) {
        return findReviewsByMediaId(mediaId);
    }

    /**
     * Backward-compatible alias for {@link #findReviewsByUserId(Long)}.
     */
    public List<Review> findByUserId(Long userId) {
        return findReviewsByUserId(userId);
    }

    /**
     * Backward-compatible alias for {@link #insertReview(Review)}.
     */
    public void save(Review review) {
        insertReview(review);
    }

    private static String buildMediaSummarySql(boolean scopedByMediaId,
                                               String whereClause,
                                               String orderByClause) {
        String mediaFilter = scopedByMediaId ? " WHERE r.media_id = ? " : " ";
        return "WITH latest_user_reviews AS ("
                + "    SELECT DISTINCT ON (r.user_id, r.media_id) "
                + "        r.user_id, r.media_id, r.story_score, r.acting_score, "
                + "        r.visuals_score, r.music_score, r.rewatch_score, "
                + WEIGHTED_OVERALL_SQL + " AS overall_score "
                + "    FROM reviews r" + mediaFilter
                + "    ORDER BY r.user_id, r.media_id, r.watched_date DESC, r.created_at DESC, r.id DESC"
                + "), "
                + "community_stats AS ("
                + "    SELECT lur.media_id, "
                + "        COUNT(*)::int AS reviewer_count, "
                + "        AVG(lur.overall_score)::double precision AS avg_overall, "
                + "        AVG(lur.story_score)::double precision AS avg_story, "
                + "        AVG(lur.acting_score)::double precision AS avg_acting, "
                + "        AVG(lur.visuals_score)::double precision AS avg_visuals, "
                + "        AVG(lur.music_score)::double precision AS avg_music, "
                + "        AVG(lur.rewatch_score)::double precision AS avg_rewatch "
                + "    FROM latest_user_reviews lur "
                + "    GROUP BY lur.media_id"
                + "), "
                + "total_counts AS ("
                + "    SELECT r.media_id, COUNT(*)::int AS total_review_count "
                + "    FROM reviews r" + mediaFilter
                + "    GROUP BY r.media_id"
                + "), "
                + "my_latest AS ("
                + "    SELECT lur.media_id, lur.overall_score AS user_overall_score "
                + "    FROM latest_user_reviews lur "
                + "    WHERE lur.user_id = ?"
                + ") "
                + "SELECT m.id AS media_id, m.title, m.media_type, m.genre, m.country, "
                + "    m.release_year, m.runtime_minutes, m.vibe_tags, m.poster_path, m.overview, m.is_family_safe, "
                + "    m.director, m.top_cast, m.original_language, m.tagline, m.certification, m.trailer_key, m.backdrop_path, "
                + "    COALESCE(cs.reviewer_count, 0) AS reviewer_count, "
                + "    COALESCE(tc.total_review_count, 0) AS total_review_count, "
                + "    cs.avg_overall, cs.avg_story, cs.avg_acting, "
                + "    cs.avg_visuals, cs.avg_music, cs.avg_rewatch, "
                + "    ml.user_overall_score "
                + "FROM media_items m "
                + "LEFT JOIN community_stats cs ON cs.media_id = m.id "
                + "LEFT JOIN total_counts tc ON tc.media_id = m.id "
                + "LEFT JOIN my_latest ml ON ml.media_id = m.id "
                + whereClause
                + orderByClause;
    }

    private static Review mapReview(ResultSet rs, boolean includeMediaFields) throws SQLException {
        Review r = new Review();
        r.setId(rs.getLong("id"));
        r.setUserId(rs.getLong("user_id"));
        r.setMediaId(rs.getLong("media_id"));
        r.setStoryScore(rs.getInt("story_score"));
        r.setActingScore(rs.getInt("acting_score"));
        r.setVisualsScore(rs.getInt("visuals_score"));
        r.setMusicScore(rs.getInt("music_score"));
        r.setRewatchScore(rs.getInt("rewatch_score"));
        r.setOverallScore(rs.getDouble("overall_score"));
        r.setReviewText(rs.getString("review_text"));
        r.setRewatch(rs.getBoolean("is_rewatch"));
        r.setContainsSpoilers(rs.getBoolean("contains_spoilers"));
        r.setReportCount(rs.getInt("report_count"));
        r.setQuarantined(rs.getBoolean("is_quarantined"));
        String modStatus = rs.getString("moderation_status");
        r.setModerationStatus(modStatus != null ? modStatus : "CLEAN");

        Date watchedSqlDate = rs.getDate("watched_date");
        if (watchedSqlDate != null) {
            r.setWatchedDate(watchedSqlDate.toLocalDate());
        }
        Timestamp createdAtTs = rs.getTimestamp("created_at");
        if (createdAtTs != null) {
            r.setCreatedAt(createdAtTs.toLocalDateTime());
        }

        r.setAuthorName(rs.getString("author_name"));

        if (includeMediaFields) {
            r.setMediaTitle(rs.getString("media_title"));
            r.setMediaType(rs.getString("media_type"));
            r.setMediaReleaseYear((Integer) rs.getObject("media_release_year"));
            r.setMediaPosterPath(rs.getString("media_poster_path"));
        }
        return r;
    }

    private static MediaReviewSummary mapMediaReviewSummary(ResultSet rs) throws SQLException {
        MediaReviewSummary summary = new MediaReviewSummary();
        summary.setMediaId(rs.getLong("media_id"));
        summary.setTitle(rs.getString("title"));
        summary.setMediaType(rs.getString("media_type"));
        summary.setGenre(rs.getString("genre"));
        summary.setCountry(rs.getString("country"));
        summary.setReleaseYear((Integer) rs.getObject("release_year"));
        summary.setRuntimeMinutes(rs.getInt("runtime_minutes"));
        summary.setVibeTags(rs.getString("vibe_tags"));
        summary.setPosterPath(rs.getString("poster_path"));
        summary.setOverview(rs.getString("overview"));
        summary.setFamilySafe(rs.getBoolean("is_family_safe"));
        summary.setDirector(rs.getString("director"));
        summary.setTopCast(rs.getString("top_cast"));
        summary.setOriginalLanguage(rs.getString("original_language"));
        summary.setTagline(rs.getString("tagline"));
        summary.setCertification(rs.getString("certification"));
        summary.setTrailerKey(rs.getString("trailer_key"));
        summary.setBackdropPath(rs.getString("backdrop_path"));
        summary.setReviewerCount(rs.getInt("reviewer_count"));
        summary.setTotalReviewCount(rs.getInt("total_review_count"));
        summary.setAvgOverall(getNullableDouble(rs, "avg_overall"));
        summary.setAvgStory(getNullableDouble(rs, "avg_story"));
        summary.setAvgActing(getNullableDouble(rs, "avg_acting"));
        summary.setAvgVisuals(getNullableDouble(rs, "avg_visuals"));
        summary.setAvgMusic(getNullableDouble(rs, "avg_music"));
        summary.setAvgRewatch(getNullableDouble(rs, "avg_rewatch"));
        summary.setUserOverallScore(getNullableDouble(rs, "user_overall_score"));
        return summary;
    }

    private static Double getNullableDouble(ResultSet rs, String column) throws SQLException {
        double value = rs.getDouble(column);
        return rs.wasNull() ? null : value;
    }
}
