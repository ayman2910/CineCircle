package com.cinecircle.repository;

import com.cinecircle.model.WatchWrappedViewModels;
import com.cinecircle.model.WatchWrappedViewModels.CadenceRawRow;
import com.cinecircle.model.WatchWrappedViewModels.CoreMetricsRow;
import com.cinecircle.model.WatchWrappedViewModels.GenreStatRow;
import com.cinecircle.model.WatchWrappedViewModels.HighlightRawRow;
import com.cinecircle.model.WatchWrappedViewModels.LifetimeStandingRow;
import com.cinecircle.model.WatchWrappedViewModels.SeriesProgressSummary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * Read-only explicit SQL repository for Feature F10 (Personal "Watch-Wrapped" Stats &amp; Habit Dashboard).
 *
 * <p>Designed for Neon PostgreSQL latency discipline: a full dashboard load executes at most 6
 * aggregate queries (3 when the selected window has 0 watch logs) with zero SQL inside Java loops.
 */
@Repository
public class WatchWrappedRepository {

    private static final String WEIGHTED_OVERALL_SQL =
            "ROUND((r.story_score * 0.30 + r.acting_score * 0.20 + r.visuals_score * 0.20 "
                    + "+ r.music_score * 0.15 + r.rewatch_score * 0.15)::numeric, 2)::double precision";

    private static final RowMapper<CoreMetricsRow> CORE_METRICS_MAPPER =
            (rs, rowNum) -> mapCoreMetrics(rs);

    private static final RowMapper<GenreStatRow> GENRE_STAT_MAPPER =
            (rs, rowNum) -> new GenreStatRow(
                    rs.getString("genre_name"),
                    rs.getInt("watch_count"),
                    rs.getInt("unique_titles"),
                    rs.getInt("total_minutes"),
                    getNullableDouble(rs, "avg_score")
            );

    private static final RowMapper<CadenceRawRow> MONTHLY_CADENCE_MAPPER =
            (rs, rowNum) -> new CadenceRawRow(
                    rs.getInt("watch_year"),
                    rs.getInt("watch_month"),
                    null,
                    rs.getInt("watch_count"),
                    rs.getInt("rewatch_count"),
                    rs.getInt("total_minutes")
            );

    private static final RowMapper<CadenceRawRow> DAILY_CADENCE_MAPPER =
            (rs, rowNum) -> {
                Date sqlDate = rs.getDate("watched_date");
                LocalDate date = sqlDate != null ? sqlDate.toLocalDate() : null;
                return new CadenceRawRow(
                        date != null ? date.getYear() : 0,
                        date != null ? date.getMonthValue() : 0,
                        date,
                        rs.getInt("watch_count"),
                        rs.getInt("rewatch_count"),
                        rs.getInt("total_minutes")
                );
            };

    private static final RowMapper<HighlightRawRow> HIGHLIGHT_ROW_MAPPER =
            (rs, rowNum) -> mapHighlightRow(rs);

    private static final RowMapper<SeriesProgressSummary> SERIES_PROGRESS_MAPPER =
            (rs, rowNum) -> {
                int totalMinutes = Math.max(0, rs.getInt("total_episode_minutes"));
                double totalHours = WatchWrappedViewModels.roundToOneDecimal(totalMinutes / 60.0);
                return new SeriesProgressSummary(
                        rs.getInt("tracked_series_count"),
                        rs.getInt("completed_series_count"),
                        rs.getInt("watching_series_count"),
                        rs.getInt("total_watched_episodes"),
                        totalMinutes,
                        WatchWrappedViewModels.formatDurationMinutes(totalMinutes),
                        totalHours
                );
            };

    private static final RowMapper<LifetimeStandingRow> LIFETIME_STANDING_MAPPER =
            (rs, rowNum) -> new LifetimeStandingRow(
                    rs.getInt("trust_score"),
                    rs.getInt("active_challenges_count"),
                    rs.getInt("challenge_badges_earned"),
                    rs.getInt("gold_challenges_count"),
                    rs.getInt("milestones_earned")
            );

    private final JdbcTemplate jdbcTemplate;

    public WatchWrappedRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * Fetches the user's period watch totals, movie/series/rewatch/weekend breakdowns, runtime totals,
     * deduplicated 5-category averages, all-time global community benchmarks, same-titles community
     * average, and lifetime watch log count in one SQL round-trip.
     */
    public CoreMetricsRow findCoreMetrics(Long userId, LocalDate startDate, LocalDate endDate) {
        if (userId == null) {
            return CoreMetricsRow.empty();
        }

        List<Object> params = new ArrayList<>();
        StringBuilder periodLogsWhere = new StringBuilder("WHERE r.user_id = ?");
        params.add(userId);
        appendDateFilter(periodLogsWhere, params, "r", startDate, endDate);

        StringBuilder latestPeriodWhere = new StringBuilder("WHERE r.user_id = ?");
        params.add(userId);
        appendDateFilter(latestPeriodWhere, params, "r", startDate, endDate);

        params.add(userId); // per_media_community peer exclusion (user_id <> ?)
        params.add(userId); // user_lifetime count

        String sql = "WITH user_period_logs AS ("
                + "    SELECT "
                + "        COUNT(*)::int AS total_watch_logs, "
                + "        COUNT(DISTINCT r.media_id)::int AS unique_titles, "
                + "        COUNT(*) FILTER (WHERE UPPER(m.media_type) = 'MOVIE')::int AS movie_watch_logs, "
                + "        COUNT(DISTINCT r.media_id) FILTER (WHERE UPPER(m.media_type) = 'MOVIE')::int AS unique_movies, "
                + "        COUNT(*) FILTER (WHERE UPPER(m.media_type) IN ('SERIES', 'TV'))::int AS series_watch_logs, "
                + "        COUNT(DISTINCT r.media_id) FILTER (WHERE UPPER(m.media_type) IN ('SERIES', 'TV'))::int AS unique_series, "
                + "        COUNT(*) FILTER (WHERE r.is_rewatch = TRUE)::int AS rewatch_count, "
                + "        COUNT(*) FILTER (WHERE r.watched_date IS NOT NULL AND EXTRACT(ISODOW FROM r.watched_date) IN (6, 7))::int AS weekend_watch_logs, "
                + "        COALESCE(SUM(GREATEST(COALESCE(m.runtime_minutes, 0), 0)), 0)::int AS total_minutes, "
                + "        COALESCE(SUM(GREATEST(COALESCE(m.runtime_minutes, 0), 0)) FILTER (WHERE UPPER(m.media_type) = 'MOVIE'), 0)::int AS movie_minutes, "
                + "        COALESCE(SUM(GREATEST(COALESCE(m.runtime_minutes, 0), 0)) FILTER (WHERE UPPER(m.media_type) IN ('SERIES', 'TV')), 0)::int AS series_review_minutes "
                + "    FROM reviews r "
                + "    JOIN media_items m ON m.id = r.media_id "
                + "    " + periodLogsWhere
                + "), "
                + "user_latest_period AS ("
                + "    SELECT DISTINCT ON (r.media_id) "
                + "        r.media_id, r.story_score, r.acting_score, r.visuals_score, r.music_score, r.rewatch_score, "
                + "        " + WEIGHTED_OVERALL_SQL + " AS overall_score "
                + "    FROM reviews r "
                + "    " + latestPeriodWhere + " "
                + "    ORDER BY r.media_id, r.watched_date DESC, r.created_at DESC, r.id DESC"
                + "), "
                + "user_latest_agg AS ("
                + "    SELECT "
                + "        AVG(overall_score)::double precision AS user_avg_overall, "
                + "        AVG(story_score)::double precision AS user_avg_story, "
                + "        AVG(acting_score)::double precision AS user_avg_acting, "
                + "        AVG(visuals_score)::double precision AS user_avg_visuals, "
                + "        AVG(music_score)::double precision AS user_avg_music, "
                + "        AVG(rewatch_score)::double precision AS user_avg_rewatch "
                + "    FROM user_latest_period"
                + "), "
                + "community_latest_all AS ("
                + "    SELECT DISTINCT ON (r.user_id, r.media_id) "
                + "        r.user_id, r.media_id, r.story_score, r.acting_score, r.visuals_score, r.music_score, r.rewatch_score, "
                + "        " + WEIGHTED_OVERALL_SQL + " AS overall_score "
                + "    FROM reviews r "
                + "    ORDER BY r.user_id, r.media_id, r.watched_date DESC, r.created_at DESC, r.id DESC"
                + "), "
                + "community_all_agg AS ("
                + "    SELECT "
                + "        AVG(overall_score)::double precision AS community_avg_overall, "
                + "        AVG(story_score)::double precision AS community_avg_story, "
                + "        AVG(acting_score)::double precision AS community_avg_acting, "
                + "        AVG(visuals_score)::double precision AS community_avg_visuals, "
                + "        AVG(music_score)::double precision AS community_avg_music, "
                + "        AVG(rewatch_score)::double precision AS community_avg_rewatch, "
                + "        COUNT(*)::int AS community_rated_pairs, "
                + "        COUNT(DISTINCT user_id)::int AS community_reviewer_count "
                + "    FROM community_latest_all"
                + "), "
                + "per_media_community AS ("
                + "    SELECT media_id, AVG(overall_score)::double precision AS media_avg "
                + "    FROM community_latest_all "
                + "    WHERE user_id <> ? "
                + "    GROUP BY media_id"
                + "), "
                + "same_titles_community AS ("
                + "    SELECT AVG(pmc.media_avg)::double precision AS same_titles_community_avg "
                + "    FROM user_latest_period ulp "
                + "    JOIN per_media_community pmc ON pmc.media_id = ulp.media_id"
                + "), "
                + "user_lifetime AS ("
                + "    SELECT COUNT(*)::int AS lifetime_watch_logs "
                + "    FROM reviews r "
                + "    WHERE r.user_id = ?"
                + ") "
                + "SELECT "
                + "    ul.lifetime_watch_logs, "
                + "    upl.total_watch_logs, upl.unique_titles, "
                + "    upl.movie_watch_logs, upl.unique_movies, "
                + "    upl.series_watch_logs, upl.unique_series, "
                + "    upl.rewatch_count, upl.weekend_watch_logs, "
                + "    upl.total_minutes, upl.movie_minutes, upl.series_review_minutes, "
                + "    ula.user_avg_overall, ula.user_avg_story, ula.user_avg_acting, "
                + "    ula.user_avg_visuals, ula.user_avg_music, ula.user_avg_rewatch, "
                + "    caa.community_avg_overall, stc.same_titles_community_avg, "
                + "    caa.community_avg_story, caa.community_avg_acting, "
                + "    caa.community_avg_visuals, caa.community_avg_music, caa.community_avg_rewatch, "
                + "    caa.community_rated_pairs, caa.community_reviewer_count "
                + "FROM user_lifetime ul "
                + "CROSS JOIN user_period_logs upl "
                + "CROSS JOIN user_latest_agg ula "
                + "CROSS JOIN community_all_agg caa "
                + "CROSS JOIN same_titles_community stc";

        List<CoreMetricsRow> results = jdbcTemplate.query(sql, CORE_METRICS_MAPPER, params.toArray());
        return results.isEmpty() ? CoreMetricsRow.empty() : results.get(0);
    }

    /**
     * Aggregates watch counts, unique titles, total minutes, and deduplicated average ratings per
     * genre via SQL {@code COUNT}, {@code SUM}, {@code AVG}, and {@code GROUP BY}, splitting
     * comma-separated genre values case-insensitively.
     */
    public List<GenreStatRow> findGenreBreakdown(Long userId, LocalDate startDate, LocalDate endDate) {
        if (userId == null) {
            return List.of();
        }

        List<Object> params = new ArrayList<>();
        StringBuilder logsWhere = new StringBuilder("WHERE r.user_id = ?");
        params.add(userId);
        appendDateFilter(logsWhere, params, "r", startDate, endDate);

        StringBuilder latestWhere = new StringBuilder("WHERE r.user_id = ?");
        params.add(userId);
        appendDateFilter(latestWhere, params, "r", startDate, endDate);

        String sql = "WITH genre_logs AS ("
                + "    SELECT LOWER(TRIM(tok)) AS genre_key, "
                + "        MIN(TRIM(tok))::text AS genre_name, "
                + "        COUNT(*)::int AS watch_count, "
                + "        COUNT(DISTINCT r.media_id)::int AS unique_titles, "
                + "        COALESCE(SUM(GREATEST(COALESCE(m.runtime_minutes, 0), 0)), 0)::int AS total_minutes "
                + "    FROM reviews r "
                + "    JOIN media_items m ON m.id = r.media_id "
                + "    CROSS JOIN LATERAL unnest(string_to_array(COALESCE(m.genre, ''), ',')) AS tok "
                + "    " + logsWhere + " "
                + "      AND TRIM(tok) <> '' "
                + "    GROUP BY LOWER(TRIM(tok))"
                + "), "
                + "user_latest_period AS ("
                + "    SELECT DISTINCT ON (r.media_id) "
                + "        r.media_id, " + WEIGHTED_OVERALL_SQL + " AS overall_score "
                + "    FROM reviews r "
                + "    " + latestWhere + " "
                + "    ORDER BY r.media_id, r.watched_date DESC, r.created_at DESC, r.id DESC"
                + "), "
                + "genre_latest AS ("
                + "    SELECT LOWER(TRIM(tok)) AS genre_key, "
                + "        AVG(ulp.overall_score)::double precision AS avg_score "
                + "    FROM user_latest_period ulp "
                + "    JOIN media_items m ON m.id = ulp.media_id "
                + "    CROSS JOIN LATERAL unnest(string_to_array(COALESCE(m.genre, ''), ',')) AS tok "
                + "    WHERE TRIM(tok) <> '' "
                + "    GROUP BY LOWER(TRIM(tok))"
                + ") "
                + "SELECT gl.genre_name, gl.watch_count, gl.unique_titles, gl.total_minutes, gla.avg_score "
                + "FROM genre_logs gl "
                + "LEFT JOIN genre_latest gla ON gla.genre_key = gl.genre_key "
                + "ORDER BY gl.watch_count DESC, gl.total_minutes DESC, gla.avg_score DESC NULLS LAST, gl.genre_name ASC";

        return jdbcTemplate.query(sql, GENRE_STAT_MAPPER, params.toArray());
    }

    /**
     * Lists distinct calendar years present in the user's {@code reviews.watched_date} history,
     * newest first, to power the dynamic Year switcher pills.
     */
    public List<Integer> findAvailableWatchYears(Long userId) {
        if (userId == null) {
            return List.of();
        }
        String sql = "SELECT DISTINCT EXTRACT(YEAR FROM watched_date)::int AS watch_year "
                + "FROM reviews "
                + "WHERE user_id = ? AND watched_date IS NOT NULL "
                + "ORDER BY watch_year DESC";
        return jdbcTemplate.query(sql, (rs, rowNum) -> rs.getInt("watch_year"), userId);
    }

    /**
     * Aggregates monthly watch volume, rewatches, and runtime minutes for All-Time and Year cadence charts.
     */
    public List<CadenceRawRow> findMonthlyCadence(Long userId, LocalDate startDate, LocalDate endDate) {
        if (userId == null) {
            return List.of();
        }
        List<Object> params = new ArrayList<>();
        StringBuilder where = new StringBuilder("WHERE r.user_id = ? AND r.watched_date IS NOT NULL");
        params.add(userId);
        appendDateFilter(where, params, "r", startDate, endDate);

        String sql = "SELECT "
                + "    EXTRACT(YEAR FROM r.watched_date)::int AS watch_year, "
                + "    EXTRACT(MONTH FROM r.watched_date)::int AS watch_month, "
                + "    COUNT(*)::int AS watch_count, "
                + "    COUNT(*) FILTER (WHERE r.is_rewatch = TRUE)::int AS rewatch_count, "
                + "    COALESCE(SUM(GREATEST(COALESCE(m.runtime_minutes, 0), 0)), 0)::int AS total_minutes "
                + "FROM reviews r "
                + "JOIN media_items m ON m.id = r.media_id "
                + where + " "
                + "GROUP BY EXTRACT(YEAR FROM r.watched_date), EXTRACT(MONTH FROM r.watched_date) "
                + "ORDER BY watch_year ASC, watch_month ASC";

        return jdbcTemplate.query(sql, MONTHLY_CADENCE_MAPPER, params.toArray());
    }

    /**
     * Aggregates daily watch counts and runtime minutes for rolling 30-day weekly cadence bucketing.
     */
    public List<CadenceRawRow> findDailyCadence(Long userId, LocalDate startDate, LocalDate endDate) {
        if (userId == null) {
            return List.of();
        }
        List<Object> params = new ArrayList<>();
        StringBuilder where = new StringBuilder("WHERE r.user_id = ? AND r.watched_date IS NOT NULL");
        params.add(userId);
        appendDateFilter(where, params, "r", startDate, endDate);

        String sql = "SELECT "
                + "    r.watched_date, "
                + "    COUNT(*)::int AS watch_count, "
                + "    COUNT(*) FILTER (WHERE r.is_rewatch = TRUE)::int AS rewatch_count, "
                + "    COALESCE(SUM(GREATEST(COALESCE(m.runtime_minutes, 0), 0)), 0)::int AS total_minutes "
                + "FROM reviews r "
                + "JOIN media_items m ON m.id = r.media_id "
                + where + " "
                + "GROUP BY r.watched_date "
                + "ORDER BY r.watched_date ASC";

        return jdbcTemplate.query(sql, DAILY_CADENCE_MAPPER, params.toArray());
    }

    /**
     * Fetches Hall of Fame spotlights, Spicy Take divergence vs. Circle peers, Top 3 Signature Vibes,
     * Peak Cinema Night day-of-week, Favorite Country, and Favorite Release Decade in one query.
     */
    public List<HighlightRawRow> findHabitHighlights(Long userId, LocalDate startDate, LocalDate endDate) {
        if (userId == null) {
            return List.of();
        }

        List<Object> params = new ArrayList<>();
        StringBuilder periodWhere = new StringBuilder("WHERE r.user_id = ?");
        params.add(userId);
        appendDateFilter(periodWhere, params, "r", startDate, endDate);
        params.add(userId);

        String sql = "WITH user_period_logs AS ("
                + "    SELECT r.id, r.media_id, r.is_rewatch, r.watched_date, r.created_at, "
                + "        " + WEIGHTED_OVERALL_SQL + " AS overall_score, "
                + "        m.title, m.media_type, m.genre, m.country, m.release_year, "
                + "        GREATEST(COALESCE(m.runtime_minutes, 0), 0)::int AS runtime_minutes, "
                + "        m.vibe_tags, m.poster_path, m.director, m.top_cast, m.original_language "
                + "    FROM reviews r "
                + "    JOIN media_items m ON m.id = r.media_id "
                + "    " + periodWhere
                + "), "
                + "user_latest_period AS ("
                + "    SELECT DISTINCT ON (upl.media_id) "
                + "        upl.id, upl.media_id, upl.overall_score, upl.watched_date, "
                + "        upl.title, upl.media_type, upl.genre, upl.release_year, upl.runtime_minutes, upl.poster_path "
                + "    FROM user_period_logs upl "
                + "    ORDER BY upl.media_id, upl.watched_date DESC, upl.created_at DESC, upl.id DESC"
                + "), "
                + "peer_latest_all AS ("
                + "    SELECT DISTINCT ON (r.user_id, r.media_id) "
                + "        r.user_id, r.media_id, " + WEIGHTED_OVERALL_SQL + " AS overall_score "
                + "    FROM reviews r "
                + "    WHERE r.user_id <> ? "
                + "    ORDER BY r.user_id, r.media_id, r.watched_date DESC, r.created_at DESC, r.id DESC"
                + "), "
                + "peer_media_stats AS ("
                + "    SELECT media_id, COUNT(*)::int AS peer_count, AVG(overall_score)::double precision AS peer_avg "
                + "    FROM peer_latest_all "
                + "    GROUP BY media_id"
                + ") "
                + "(SELECT 'HIGHEST_RATED'::text AS row_type, "
                + "    ulp.media_id::bigint AS media_id, ulp.title::text AS title, ulp.media_type::text AS media_type, "
                + "    ulp.genre::text AS genre, ulp.release_year::int AS release_year, ulp.runtime_minutes::int AS runtime_minutes, "
                + "    ulp.poster_path::text AS poster_path, ulp.overall_score::double precision AS overall_score, "
                + "    NULL::double precision AS peer_avg_score, 1::int AS item_count, "
                + "    ulp.watched_date::date AS watched_date, NULL::text AS label_value "
                + " FROM user_latest_period ulp "
                + " ORDER BY ulp.overall_score DESC, ulp.watched_date DESC, ulp.id DESC LIMIT 1) "
                + "UNION ALL "
                + "(SELECT 'MOST_REWATCHED'::text AS row_type, "
                + "    upl.media_id::bigint AS media_id, MAX(upl.title)::text AS title, MAX(upl.media_type)::text AS media_type, "
                + "    MAX(upl.genre)::text AS genre, MAX(upl.release_year)::int AS release_year, MAX(upl.runtime_minutes)::int AS runtime_minutes, "
                + "    MAX(upl.poster_path)::text AS poster_path, MAX(ulp.overall_score)::double precision AS overall_score, "
                + "    NULL::double precision AS peer_avg_score, COUNT(*)::int AS item_count, "
                + "    MAX(upl.watched_date)::date AS watched_date, NULL::text AS label_value "
                + " FROM user_period_logs upl "
                + " LEFT JOIN user_latest_period ulp ON ulp.media_id = upl.media_id "
                + " GROUP BY upl.media_id "
                + " HAVING COUNT(*) >= 2 OR BOOL_OR(upl.is_rewatch) "
                + " ORDER BY COUNT(*) DESC, MAX(upl.watched_date) DESC, upl.media_id DESC LIMIT 1) "
                + "UNION ALL "
                + "(SELECT 'LONGEST_FEATURE'::text AS row_type, "
                + "    ulp.media_id::bigint AS media_id, ulp.title::text AS title, ulp.media_type::text AS media_type, "
                + "    ulp.genre::text AS genre, ulp.release_year::int AS release_year, ulp.runtime_minutes::int AS runtime_minutes, "
                + "    ulp.poster_path::text AS poster_path, ulp.overall_score::double precision AS overall_score, "
                + "    NULL::double precision AS peer_avg_score, 1::int AS item_count, "
                + "    ulp.watched_date::date AS watched_date, NULL::text AS label_value "
                + " FROM user_latest_period ulp "
                + " JOIN media_items m ON m.id = ulp.media_id "
                + " ORDER BY (UPPER(m.media_type) = 'MOVIE') DESC, GREATEST(COALESCE(m.runtime_minutes, 0), 0) DESC, "
                + "     ulp.watched_date DESC, m.id DESC LIMIT 1) "
                + "UNION ALL "
                + "(SELECT 'LATEST_WATCH'::text AS row_type, "
                + "    upl.media_id::bigint AS media_id, upl.title::text AS title, upl.media_type::text AS media_type, "
                + "    upl.genre::text AS genre, upl.release_year::int AS release_year, upl.runtime_minutes::int AS runtime_minutes, "
                + "    upl.poster_path::text AS poster_path, upl.overall_score::double precision AS overall_score, "
                + "    NULL::double precision AS peer_avg_score, 1::int AS item_count, "
                + "    upl.watched_date::date AS watched_date, NULL::text AS label_value "
                + " FROM user_period_logs upl "
                + " ORDER BY upl.watched_date DESC, upl.created_at DESC, upl.id DESC LIMIT 1) "
                + "UNION ALL "
                + "(SELECT 'SPICY_TAKE'::text AS row_type, "
                + "    ulp.media_id::bigint AS media_id, ulp.title::text AS title, ulp.media_type::text AS media_type, "
                + "    ulp.genre::text AS genre, ulp.release_year::int AS release_year, ulp.runtime_minutes::int AS runtime_minutes, "
                + "    ulp.poster_path::text AS poster_path, ulp.overall_score::double precision AS overall_score, "
                + "    pms.peer_avg::double precision AS peer_avg_score, pms.peer_count::int AS item_count, "
                + "    ulp.watched_date::date AS watched_date, NULL::text AS label_value "
                + " FROM user_latest_period ulp "
                + " JOIN peer_media_stats pms ON pms.media_id = ulp.media_id "
                + " ORDER BY ABS(ulp.overall_score - pms.peer_avg) DESC, ulp.watched_date DESC, ulp.media_id DESC LIMIT 1) "
                + "UNION ALL "
                + "(SELECT 'TOP_VIBE'::text AS row_type, "
                + "    NULL::bigint, NULL::text, NULL::text, NULL::text, NULL::int, 0::int, NULL::text, "
                + "    NULL::double precision, NULL::double precision, COUNT(*)::int AS item_count, "
                + "    NULL::date, MIN(TRIM(tok))::text AS label_value "
                + " FROM user_period_logs upl "
                + " CROSS JOIN LATERAL unnest(string_to_array(COALESCE(upl.vibe_tags, ''), ',')) AS tok "
                + " WHERE TRIM(tok) <> '' "
                + " GROUP BY LOWER(TRIM(tok)) "
                + " ORDER BY COUNT(*) DESC, MIN(TRIM(tok)) ASC LIMIT 3) "
                + "UNION ALL "
                + "(SELECT 'PEAK_DAY'::text AS row_type, "
                + "    NULL::bigint, NULL::text, NULL::text, NULL::text, NULL::int, 0::int, NULL::text, "
                + "    NULL::double precision, NULL::double precision, COUNT(*)::int AS item_count, "
                + "    NULL::date, EXTRACT(ISODOW FROM upl.watched_date)::int::text AS label_value "
                + " FROM user_period_logs upl "
                + " WHERE upl.watched_date IS NOT NULL "
                + " GROUP BY EXTRACT(ISODOW FROM upl.watched_date)::int "
                + " ORDER BY COUNT(*) DESC, EXTRACT(ISODOW FROM upl.watched_date)::int DESC LIMIT 1) "
                + "UNION ALL "
                + "(SELECT 'TOP_COUNTRY'::text AS row_type, "
                + "    NULL::bigint, NULL::text, NULL::text, NULL::text, NULL::int, 0::int, NULL::text, "
                + "    NULL::double precision, NULL::double precision, COUNT(*)::int AS item_count, "
                + "    NULL::date, MIN(TRIM(upl.country))::text AS label_value "
                + " FROM user_period_logs upl "
                + " WHERE TRIM(COALESCE(upl.country, '')) <> '' "
                + " GROUP BY LOWER(TRIM(upl.country)) "
                + " ORDER BY COUNT(*) DESC, MIN(TRIM(upl.country)) ASC LIMIT 1) "
                + "UNION ALL "
                + "(SELECT 'TOP_DECADE'::text AS row_type, "
                + "    NULL::bigint, NULL::text, NULL::text, NULL::text, NULL::int, 0::int, NULL::text, "
                + "    NULL::double precision, NULL::double precision, COUNT(*)::int AS item_count, "
                + "    NULL::date, (((upl.release_year / 10) * 10)::int)::text AS label_value "
                + " FROM user_period_logs upl "
                + " WHERE upl.release_year IS NOT NULL AND upl.release_year >= 1900 "
                + " GROUP BY ((upl.release_year / 10) * 10) "
                + " ORDER BY COUNT(*) DESC, ((upl.release_year / 10) * 10) DESC LIMIT 1) "
                + "UNION ALL "
                + "(SELECT 'TOP_DIRECTOR'::text AS row_type, "
                + "    NULL::bigint, NULL::text, NULL::text, NULL::text, NULL::int, 0::int, NULL::text, "
                + "    NULL::double precision, NULL::double precision, COUNT(DISTINCT upl.media_id)::int AS item_count, "
                + "    NULL::date, MIN(TRIM(tok))::text AS label_value "
                + " FROM user_period_logs upl "
                + " CROSS JOIN LATERAL unnest(string_to_array(COALESCE(upl.director, ''), ',')) AS tok "
                + " WHERE TRIM(tok) <> '' "
                + " GROUP BY LOWER(TRIM(tok)) "
                + " ORDER BY COUNT(DISTINCT upl.media_id) DESC, COUNT(*) DESC, MIN(TRIM(tok)) ASC LIMIT 1) "
                + "UNION ALL "
                + "(SELECT 'TOP_ACTOR'::text AS row_type, "
                + "    NULL::bigint, NULL::text, NULL::text, NULL::text, NULL::int, 0::int, NULL::text, "
                + "    NULL::double precision, NULL::double precision, COUNT(DISTINCT upl.media_id)::int AS item_count, "
                + "    NULL::date, MIN(TRIM(tok))::text AS label_value "
                + " FROM user_period_logs upl "
                + " CROSS JOIN LATERAL unnest(string_to_array(COALESCE(upl.top_cast, ''), ',')) AS tok "
                + " WHERE TRIM(tok) <> '' "
                + " GROUP BY LOWER(TRIM(tok)) "
                + " ORDER BY COUNT(DISTINCT upl.media_id) DESC, COUNT(*) DESC, MIN(TRIM(tok)) ASC LIMIT 1) "
                + "UNION ALL "
                + "(SELECT 'TOP_LANGUAGE'::text AS row_type, "
                + "    NULL::bigint, NULL::text, NULL::text, NULL::text, NULL::int, 0::int, NULL::text, "
                + "    NULL::double precision, NULL::double precision, COUNT(*)::int AS item_count, "
                + "    NULL::date, LOWER(TRIM(upl.original_language))::text AS label_value "
                + " FROM user_period_logs upl "
                + " WHERE TRIM(COALESCE(upl.original_language, '')) <> '' "
                + " GROUP BY LOWER(TRIM(upl.original_language)) "
                + " ORDER BY COUNT(*) DESC, LOWER(TRIM(upl.original_language)) ASC LIMIT 8)";

        return jdbcTemplate.query(sql, HIGHLIGHT_ROW_MAPPER, params.toArray());
    }

    /**
     * Read-only all-time F07 companion summary aggregating tracked TV series and watched episode
     * runtimes using F07's exact sequential checkpoint rule ({@code season_number > 0}).
     */
    public SeriesProgressSummary findSeriesProgressSummary(Long userId) {
        if (userId == null) {
            return SeriesProgressSummary.empty();
        }
        String sql = "WITH tracked AS ("
                + "    SELECT ep.series_media_id, ep.highest_season, ep.highest_episode, "
                + "        UPPER(TRIM(ep.watch_status)) AS watch_status "
                + "    FROM episode_progress ep "
                + "    JOIN media_items m ON m.id = ep.series_media_id "
                + "    WHERE ep.user_id = ? "
                + "      AND UPPER(m.media_type) IN ('SERIES', 'TV')"
                + "), "
                + "watched_eps AS ("
                + "    SELECT t.series_media_id, "
                + "        COUNT(e.id)::int AS watched_episodes, "
                + "        COALESCE(SUM(GREATEST(COALESCE(e.runtime_minutes, 0), 0)), 0)::int AS watched_minutes "
                + "    FROM tracked t "
                + "    JOIN episodes e ON e.series_media_id = t.series_media_id "
                + "    WHERE e.season_number > 0 "
                + "      AND ("
                + "          e.season_number < t.highest_season "
                + "          OR (e.season_number = t.highest_season AND e.episode_number <= t.highest_episode)"
                + "      ) "
                + "    GROUP BY t.series_media_id"
                + ") "
                + "SELECT "
                + "    COUNT(t.series_media_id)::int AS tracked_series_count, "
                + "    COUNT(t.series_media_id) FILTER (WHERE t.watch_status = 'COMPLETED')::int AS completed_series_count, "
                + "    COUNT(t.series_media_id) FILTER (WHERE t.watch_status = 'WATCHING')::int AS watching_series_count, "
                + "    COALESCE(SUM(we.watched_episodes), 0)::int AS total_watched_episodes, "
                + "    COALESCE(SUM(we.watched_minutes), 0)::int AS total_episode_minutes "
                + "FROM tracked t "
                + "LEFT JOIN watched_eps we ON we.series_media_id = t.series_media_id";

        List<SeriesProgressSummary> results = jdbcTemplate.query(sql, SERIES_PROGRESS_MAPPER, userId);
        return results.isEmpty() ? SeriesProgressSummary.empty() : results.get(0);
    }

    /**
     * Read-only current standing &amp; lifetime trophy snapshot across {@code users.trust_score},
     * {@code user_challenges}, and {@code user_milestones} (independent of dated review windows).
     */
    public LifetimeStandingRow findLifetimeStanding(Long userId) {
        if (userId == null) {
            return LifetimeStandingRow.empty();
        }
        String sql = "SELECT "
                + "    COALESCE((SELECT u.trust_score FROM users u WHERE u.id = ?), 100)::int AS trust_score, "
                + "    (SELECT COUNT(*)::int FROM user_challenges uc "
                + "     WHERE uc.user_id = ? AND uc.is_active = TRUE) AS active_challenges_count, "
                + "    (SELECT COUNT(*)::int FROM user_challenges uc "
                + "     WHERE uc.user_id = ? "
                + "       AND (uc.current_tier IN ('BRONZE', 'SILVER', 'GOLD') OR uc.badge_unlocked = TRUE)) AS challenge_badges_earned, "
                + "    (SELECT COUNT(*)::int FROM user_challenges uc "
                + "     WHERE uc.user_id = ? AND uc.current_tier = 'GOLD') AS gold_challenges_count, "
                + "    (SELECT COUNT(*)::int FROM user_milestones um "
                + "     WHERE um.user_id = ?) AS milestones_earned";
        List<LifetimeStandingRow> results = jdbcTemplate.query(
                sql, LIFETIME_STANDING_MAPPER, userId, userId, userId, userId, userId);
        return results.isEmpty() ? LifetimeStandingRow.empty() : results.get(0);
    }

    private static void appendDateFilter(StringBuilder whereClause,
                                         List<Object> params,
                                         String alias,
                                         LocalDate startDate,
                                         LocalDate endDate) {
        if (startDate != null) {
            whereClause.append(" AND ").append(alias).append(".watched_date >= ?");
            params.add(Date.valueOf(startDate));
        }
        if (endDate != null) {
            whereClause.append(" AND ").append(alias).append(".watched_date <= ?");
            params.add(Date.valueOf(endDate));
        }
    }

    private static CoreMetricsRow mapCoreMetrics(ResultSet rs) throws SQLException {
        return new CoreMetricsRow(
                rs.getInt("lifetime_watch_logs"),
                rs.getInt("total_watch_logs"),
                rs.getInt("unique_titles"),
                rs.getInt("movie_watch_logs"),
                rs.getInt("unique_movies"),
                rs.getInt("series_watch_logs"),
                rs.getInt("unique_series"),
                rs.getInt("rewatch_count"),
                rs.getInt("weekend_watch_logs"),
                rs.getInt("total_minutes"),
                rs.getInt("movie_minutes"),
                rs.getInt("series_review_minutes"),
                getNullableDouble(rs, "user_avg_overall"),
                getNullableDouble(rs, "user_avg_story"),
                getNullableDouble(rs, "user_avg_acting"),
                getNullableDouble(rs, "user_avg_visuals"),
                getNullableDouble(rs, "user_avg_music"),
                getNullableDouble(rs, "user_avg_rewatch"),
                getNullableDouble(rs, "community_avg_overall"),
                getNullableDouble(rs, "same_titles_community_avg"),
                getNullableDouble(rs, "community_avg_story"),
                getNullableDouble(rs, "community_avg_acting"),
                getNullableDouble(rs, "community_avg_visuals"),
                getNullableDouble(rs, "community_avg_music"),
                getNullableDouble(rs, "community_avg_rewatch"),
                rs.getInt("community_rated_pairs"),
                rs.getInt("community_reviewer_count")
        );
    }

    private static HighlightRawRow mapHighlightRow(ResultSet rs) throws SQLException {
        Date sqlDate = rs.getDate("watched_date");
        return new HighlightRawRow(
                rs.getString("row_type"),
                getNullableLong(rs, "media_id"),
                rs.getString("title"),
                rs.getString("media_type"),
                rs.getString("genre"),
                getNullableInteger(rs, "release_year"),
                rs.getInt("runtime_minutes"),
                rs.getString("poster_path"),
                getNullableDouble(rs, "overall_score"),
                getNullableDouble(rs, "peer_avg_score"),
                rs.getInt("item_count"),
                sqlDate != null ? sqlDate.toLocalDate() : null,
                rs.getString("label_value")
        );
    }

    private static Double getNullableDouble(ResultSet rs, String column) throws SQLException {
        double value = rs.getDouble(column);
        return rs.wasNull() ? null : value;
    }

    private static Long getNullableLong(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }

    private static Integer getNullableInteger(ResultSet rs, String column) throws SQLException {
        int value = rs.getInt(column);
        return rs.wasNull() ? null : value;
    }
}
