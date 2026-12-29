package com.cinecircle.repository;

import com.cinecircle.model.TasteMatchViewModels.Member;
import com.cinecircle.model.TasteMatchViewModels.RatingRow;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;

/**
 * Explicit SQL repository for Feature F11 (Friend Taste-Match Compatibility Engine).
 */
@Repository
public class TasteMatchRepository {

    private static final String FIND_OTHER_MEMBERS_SQL =
            "SELECT id, name FROM users WHERE id <> ? ORDER BY name, id";

    private static final String FIND_ALL_LATEST_RATINGS_SQL =
            "SELECT DISTINCT ON (r.user_id, r.media_id) "
                    + "r.user_id, r.media_id, m.title, m.media_type, m.release_year, "
                    + "m.poster_path, m.genre, r.story_score, r.acting_score, "
                    + "r.visuals_score, r.music_score, r.rewatch_score "
                    + "FROM reviews r "
                    + "JOIN media_items m ON m.id = r.media_id "
                    + "ORDER BY r.user_id, r.media_id, r.watched_date DESC, r.created_at DESC, r.id DESC";

    private static final RowMapper<Member> MEMBER_ROW_MAPPER =
            (rs, rowNum) -> new Member(
                    rs.getLong("id"),
                    rs.getString("name")
            );

    private static final RowMapper<RatingRow> RATING_ROW_MAPPER =
            (rs, rowNum) -> new RatingRow(
                    rs.getLong("user_id"),
                    rs.getLong("media_id"),
                    rs.getString("title"),
                    rs.getString("media_type"),
                    getNullableInt(rs, "release_year"),
                    rs.getString("poster_path"),
                    rs.getString("genre"),
                    rs.getInt("story_score"),
                    rs.getInt("acting_score"),
                    rs.getInt("visuals_score"),
                    rs.getInt("music_score"),
                    rs.getInt("rewatch_score")
            );

    private final JdbcTemplate jdbcTemplate;

    public TasteMatchRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public List<Member> findOtherMembers(long currentUserId) {
        return jdbcTemplate.query(FIND_OTHER_MEMBERS_SQL, MEMBER_ROW_MAPPER, currentUserId);
    }

    public List<RatingRow> findAllLatestRatings() {
        return jdbcTemplate.query(FIND_ALL_LATEST_RATINGS_SQL, RATING_ROW_MAPPER);
    }

    private static Integer getNullableInt(ResultSet rs, String column) throws SQLException {
        int value = rs.getInt(column);
        return rs.wasNull() ? null : value;
    }
}
