package com.cinecircle.repository;

import com.cinecircle.model.AdvisoryViewModels.FamilySafeCounts;
import com.cinecircle.model.AdvisoryViewModels.RawMediaAdvisoryRow;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.SqlParameterValue;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.List;
import java.util.Optional;

/**
 * Explicit PostgreSQL SQL repository for Feature F15 (content_advisory_votes + media_items.is_family_safe).
 */
@Repository
public class AdvisoryRepository {

    private static final RowMapper<RawMediaAdvisoryRow> SNAPSHOT_ROW_MAPPER =
            (rs, rowNum) -> mapSnapshotRow(rs);

    private final JdbcTemplate jdbcTemplate;

    public AdvisoryRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * Fetches the entire catalog with aggregated advisory tallies, current user's votes,
     * active watchlist status, watched status, and owned streaming readiness in one SQL round-trip.
     */
    public List<RawMediaAdvisoryRow> findAllMediaAdvisorySnapshots(Long userId) {
        String sql = "WITH vote_agg AS ("
                + "    SELECT v.media_id, "
                + "        COUNT(*) FILTER (WHERE v.warning_category = 'FAMILY_SAFE' AND v.is_safe_vote = TRUE)::int AS family_safe_yes, "
                + "        COUNT(*) FILTER (WHERE v.warning_category = 'FAMILY_SAFE' AND v.is_safe_vote = FALSE)::int AS family_safe_no, "
                + "        COUNT(*) FILTER (WHERE v.warning_category = 'AWKWARD_SCENES' AND v.is_safe_vote = TRUE)::int AS awkward_clear, "
                + "        COUNT(*) FILTER (WHERE v.warning_category = 'AWKWARD_SCENES' AND v.is_safe_vote = FALSE)::int AS awkward_warn, "
                + "        COUNT(*) FILTER (WHERE v.warning_category = 'JUMP_SCARES' AND v.is_safe_vote = TRUE)::int AS jump_scares_clear, "
                + "        COUNT(*) FILTER (WHERE v.warning_category = 'JUMP_SCARES' AND v.is_safe_vote = FALSE)::int AS jump_scares_warn, "
                + "        COUNT(*) FILTER (WHERE v.warning_category = 'EXTREME_VIOLENCE' AND v.is_safe_vote = TRUE)::int AS violence_clear, "
                + "        COUNT(*) FILTER (WHERE v.warning_category = 'EXTREME_VIOLENCE' AND v.is_safe_vote = FALSE)::int AS violence_warn, "
                + "        COUNT(DISTINCT v.user_id)::int AS total_voters "
                + "    FROM content_advisory_votes v "
                + "    GROUP BY v.media_id"
                + "), "
                + "user_votes AS ("
                + "    SELECT v.media_id, "
                + "        MAX(CASE WHEN v.warning_category = 'FAMILY_SAFE' THEN CASE WHEN v.is_safe_vote THEN 1 ELSE 0 END END) AS u_family_safe, "
                + "        MAX(CASE WHEN v.warning_category = 'AWKWARD_SCENES' THEN CASE WHEN v.is_safe_vote THEN 1 ELSE 0 END END) AS u_awkward, "
                + "        MAX(CASE WHEN v.warning_category = 'JUMP_SCARES' THEN CASE WHEN v.is_safe_vote THEN 1 ELSE 0 END END) AS u_jump_scares, "
                + "        MAX(CASE WHEN v.warning_category = 'EXTREME_VIOLENCE' THEN CASE WHEN v.is_safe_vote THEN 1 ELSE 0 END END) AS u_violence "
                + "    FROM content_advisory_votes v "
                + "    WHERE v.user_id = ? "
                + "    GROUP BY v.media_id"
                + "), "
                + "user_watchlist AS ("
                + "    SELECT wi.media_id FROM watchlist_items wi "
                + "    WHERE wi.user_id = ? AND wi.is_archived = FALSE"
                + "), "
                + "user_watched AS ("
                + "    SELECT DISTINCT r.media_id FROM reviews r WHERE r.user_id = ?"
                + "), "
                + "owned_streams AS ("
                + "    SELECT sa.media_id, "
                + "        STRING_AGG(DISTINCT sa.platform_name, ', ' ORDER BY sa.platform_name) AS owned_platforms "
                + "    FROM streaming_availability sa "
                + "    JOIN user_subscriptions us "
                + "      ON LOWER(TRIM(sa.platform_name)) = LOWER(TRIM(us.platform_name)) "
                + "    WHERE us.user_id = ? "
                + "      AND UPPER(TRIM(sa.access_type)) IN ('SUBSCRIPTION', 'FREE') "
                + "    GROUP BY sa.media_id"
                + ") "
                + "SELECT m.id AS media_id, m.title, m.media_type, m.genre, m.country, "
                + "    m.release_year, m.runtime_minutes, m.vibe_tags, m.poster_path, m.overview, m.is_family_safe, "
                + "    m.certification, m.original_language, "
                + "    COALESCE(va.family_safe_yes, 0) AS family_safe_yes, "
                + "    COALESCE(va.family_safe_no, 0) AS family_safe_no, "
                + "    COALESCE(va.awkward_clear, 0) AS awkward_clear, "
                + "    COALESCE(va.awkward_warn, 0) AS awkward_warn, "
                + "    COALESCE(va.jump_scares_clear, 0) AS jump_scares_clear, "
                + "    COALESCE(va.jump_scares_warn, 0) AS jump_scares_warn, "
                + "    COALESCE(va.violence_clear, 0) AS violence_clear, "
                + "    COALESCE(va.violence_warn, 0) AS violence_warn, "
                + "    COALESCE(va.total_voters, 0) AS total_voters, "
                + "    0 AS verified_watcher_voters, "
                + "    uv.u_family_safe, uv.u_awkward, uv.u_jump_scares, uv.u_violence, "
                + "    (uw.media_id IS NOT NULL) AS in_watchlist, "
                + "    (ur.media_id IS NOT NULL) AS watched_by_user, "
                + "    os.owned_platforms "
                + "FROM media_items m "
                + "LEFT JOIN vote_agg va ON va.media_id = m.id "
                + "LEFT JOIN user_votes uv ON uv.media_id = m.id "
                + "LEFT JOIN user_watchlist uw ON uw.media_id = m.id "
                + "LEFT JOIN user_watched ur ON ur.media_id = m.id "
                + "LEFT JOIN owned_streams os ON os.media_id = m.id "
                + "ORDER BY m.id ASC";

        SqlParameterValue uid = new SqlParameterValue(Types.BIGINT, userId);
        return jdbcTemplate.query(sql, SNAPSHOT_ROW_MAPPER, uid, uid, uid, uid);
    }

    /**
     * Fetches a single title's advisory snapshot including how many voters also logged a review for it.
     */
    public Optional<RawMediaAdvisoryRow> findMediaAdvisorySnapshotById(Long mediaId, Long userId) {
        if (mediaId == null) {
            return Optional.empty();
        }
        String sql = "WITH vote_agg AS ("
                + "    SELECT v.media_id, "
                + "        COUNT(*) FILTER (WHERE v.warning_category = 'FAMILY_SAFE' AND v.is_safe_vote = TRUE)::int AS family_safe_yes, "
                + "        COUNT(*) FILTER (WHERE v.warning_category = 'FAMILY_SAFE' AND v.is_safe_vote = FALSE)::int AS family_safe_no, "
                + "        COUNT(*) FILTER (WHERE v.warning_category = 'AWKWARD_SCENES' AND v.is_safe_vote = TRUE)::int AS awkward_clear, "
                + "        COUNT(*) FILTER (WHERE v.warning_category = 'AWKWARD_SCENES' AND v.is_safe_vote = FALSE)::int AS awkward_warn, "
                + "        COUNT(*) FILTER (WHERE v.warning_category = 'JUMP_SCARES' AND v.is_safe_vote = TRUE)::int AS jump_scares_clear, "
                + "        COUNT(*) FILTER (WHERE v.warning_category = 'JUMP_SCARES' AND v.is_safe_vote = FALSE)::int AS jump_scares_warn, "
                + "        COUNT(*) FILTER (WHERE v.warning_category = 'EXTREME_VIOLENCE' AND v.is_safe_vote = TRUE)::int AS violence_clear, "
                + "        COUNT(*) FILTER (WHERE v.warning_category = 'EXTREME_VIOLENCE' AND v.is_safe_vote = FALSE)::int AS violence_warn, "
                + "        COUNT(DISTINCT v.user_id)::int AS total_voters, "
                + "        COUNT(DISTINCT v.user_id) FILTER ("
                + "            WHERE EXISTS (SELECT 1 FROM reviews r WHERE r.user_id = v.user_id AND r.media_id = v.media_id)"
                + "        )::int AS verified_watcher_voters "
                + "    FROM content_advisory_votes v "
                + "    WHERE v.media_id = ? "
                + "    GROUP BY v.media_id"
                + "), "
                + "user_votes AS ("
                + "    SELECT v.media_id, "
                + "        MAX(CASE WHEN v.warning_category = 'FAMILY_SAFE' THEN CASE WHEN v.is_safe_vote THEN 1 ELSE 0 END END) AS u_family_safe, "
                + "        MAX(CASE WHEN v.warning_category = 'AWKWARD_SCENES' THEN CASE WHEN v.is_safe_vote THEN 1 ELSE 0 END END) AS u_awkward, "
                + "        MAX(CASE WHEN v.warning_category = 'JUMP_SCARES' THEN CASE WHEN v.is_safe_vote THEN 1 ELSE 0 END END) AS u_jump_scares, "
                + "        MAX(CASE WHEN v.warning_category = 'EXTREME_VIOLENCE' THEN CASE WHEN v.is_safe_vote THEN 1 ELSE 0 END END) AS u_violence "
                + "    FROM content_advisory_votes v "
                + "    WHERE v.media_id = ? AND v.user_id = ? "
                + "    GROUP BY v.media_id"
                + "), "
                + "user_watchlist AS ("
                + "    SELECT wi.media_id FROM watchlist_items wi "
                + "    WHERE wi.media_id = ? AND wi.user_id = ? AND wi.is_archived = FALSE"
                + "), "
                + "user_watched AS ("
                + "    SELECT DISTINCT r.media_id FROM reviews r WHERE r.media_id = ? AND r.user_id = ?"
                + "), "
                + "owned_streams AS ("
                + "    SELECT sa.media_id, "
                + "        STRING_AGG(DISTINCT sa.platform_name, ', ' ORDER BY sa.platform_name) AS owned_platforms "
                + "    FROM streaming_availability sa "
                + "    JOIN user_subscriptions us "
                + "      ON LOWER(TRIM(sa.platform_name)) = LOWER(TRIM(us.platform_name)) "
                + "    WHERE sa.media_id = ? AND us.user_id = ? "
                + "      AND UPPER(TRIM(sa.access_type)) IN ('SUBSCRIPTION', 'FREE') "
                + "    GROUP BY sa.media_id"
                + ") "
                + "SELECT m.id AS media_id, m.title, m.media_type, m.genre, m.country, "
                + "    m.release_year, m.runtime_minutes, m.vibe_tags, m.poster_path, m.overview, m.is_family_safe, "
                + "    m.certification, m.original_language, "
                + "    COALESCE(va.family_safe_yes, 0) AS family_safe_yes, "
                + "    COALESCE(va.family_safe_no, 0) AS family_safe_no, "
                + "    COALESCE(va.awkward_clear, 0) AS awkward_clear, "
                + "    COALESCE(va.awkward_warn, 0) AS awkward_warn, "
                + "    COALESCE(va.jump_scares_clear, 0) AS jump_scares_clear, "
                + "    COALESCE(va.jump_scares_warn, 0) AS jump_scares_warn, "
                + "    COALESCE(va.violence_clear, 0) AS violence_clear, "
                + "    COALESCE(va.violence_warn, 0) AS violence_warn, "
                + "    COALESCE(va.total_voters, 0) AS total_voters, "
                + "    COALESCE(va.verified_watcher_voters, 0) AS verified_watcher_voters, "
                + "    uv.u_family_safe, uv.u_awkward, uv.u_jump_scares, uv.u_violence, "
                + "    (uw.media_id IS NOT NULL) AS in_watchlist, "
                + "    (ur.media_id IS NOT NULL) AS watched_by_user, "
                + "    os.owned_platforms "
                + "FROM media_items m "
                + "LEFT JOIN vote_agg va ON va.media_id = m.id "
                + "LEFT JOIN user_votes uv ON uv.media_id = m.id "
                + "LEFT JOIN user_watchlist uw ON uw.media_id = m.id "
                + "LEFT JOIN user_watched ur ON ur.media_id = m.id "
                + "LEFT JOIN owned_streams os ON os.media_id = m.id "
                + "WHERE m.id = ?";

        SqlParameterValue uid = new SqlParameterValue(Types.BIGINT, userId);
        List<RawMediaAdvisoryRow> rows = jdbcTemplate.query(
                sql,
                SNAPSHOT_ROW_MAPPER,
                mediaId,
                mediaId, uid,
                mediaId, uid,
                mediaId, uid,
                mediaId, uid,
                mediaId
        );
        return rows.stream().findFirst();
    }

    public void upsertVote(Long userId, Long mediaId, String warningCategory, boolean isSafeVote) {
        String sql = "INSERT INTO content_advisory_votes (user_id, media_id, warning_category, is_safe_vote) "
                + "VALUES (?, ?, ?, ?) "
                + "ON CONFLICT (user_id, media_id, warning_category) "
                + "DO UPDATE SET is_safe_vote = EXCLUDED.is_safe_vote";
        jdbcTemplate.update(sql, userId, mediaId, warningCategory, isSafeVote);
    }

    public int deleteVote(Long userId, Long mediaId, String warningCategory) {
        String sql = "DELETE FROM content_advisory_votes "
                + "WHERE user_id = ? AND media_id = ? AND warning_category = ?";
        return jdbcTemplate.update(sql, userId, mediaId, warningCategory);
    }

    public FamilySafeCounts findFamilySafeCounts(Long mediaId) {
        String sql = "SELECT "
                + "    COALESCE(COUNT(*) FILTER (WHERE is_safe_vote = TRUE), 0)::int AS safe_votes, "
                + "    COUNT(*)::int AS total_votes "
                + "FROM content_advisory_votes "
                + "WHERE media_id = ? AND warning_category = 'FAMILY_SAFE'";
        return jdbcTemplate.queryForObject(
                sql,
                (rs, rowNum) -> new FamilySafeCounts(rs.getInt("safe_votes"), rs.getInt("total_votes")),
                mediaId
        );
    }

    public int updateMediaFamilySafeFlag(Long mediaId, boolean isFamilySafe) {
        return jdbcTemplate.update(
                "UPDATE media_items SET is_family_safe = ? WHERE id = ?",
                isFamilySafe,
                mediaId
        );
    }

    private static RawMediaAdvisoryRow mapSnapshotRow(ResultSet rs) throws SQLException {
        return new RawMediaAdvisoryRow(
                rs.getLong("media_id"),
                rs.getString("title"),
                rs.getString("media_type"),
                rs.getString("genre"),
                rs.getString("country"),
                (Integer) rs.getObject("release_year"),
                rs.getInt("runtime_minutes"),
                rs.getString("vibe_tags"),
                rs.getString("poster_path"),
                rs.getString("overview"),
                rs.getBoolean("is_family_safe"),
                rs.getInt("family_safe_yes"),
                rs.getInt("family_safe_no"),
                rs.getInt("awkward_clear"),
                rs.getInt("awkward_warn"),
                rs.getInt("jump_scares_clear"),
                rs.getInt("jump_scares_warn"),
                rs.getInt("violence_clear"),
                rs.getInt("violence_warn"),
                rs.getInt("total_voters"),
                rs.getInt("verified_watcher_voters"),
                mapNullableVote(rs, "u_family_safe"),
                mapNullableVote(rs, "u_awkward"),
                mapNullableVote(rs, "u_jump_scares"),
                mapNullableVote(rs, "u_violence"),
                rs.getBoolean("in_watchlist"),
                rs.getBoolean("watched_by_user"),
                rs.getString("owned_platforms"),
                rs.getString("certification"),
                rs.getString("original_language")
        );
    }

    private static Boolean mapNullableVote(ResultSet rs, String column) throws SQLException {
        Object val = rs.getObject(column);
        if (val == null) {
            return null;
        }
        return ((Number) val).intValue() == 1;
    }
}
