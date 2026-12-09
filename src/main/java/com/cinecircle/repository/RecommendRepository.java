package com.cinecircle.repository;

import com.cinecircle.model.CatalogMoodOptions;
import com.cinecircle.model.CatalogMoodOptions.MoodOption;
import com.cinecircle.model.MediaItem;
import com.cinecircle.model.RecommendationCandidate;
import com.cinecircle.model.StreamingAvailability;
import com.cinecircle.model.UserTasteProfile;
import com.cinecircle.model.UserTasteProfile.GenreAffinity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.SqlParameterValue;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Read-only explicit SQL repository for Feature F03 ("What Should I Watch Tonight?").
 *
 * <p>Designed for minimal Neon PostgreSQL latency: a full recommendation request executes in
 * at most 3-4 total SQL round-trips with zero queries inside Java loops.
 */
@Repository
public class RecommendRepository {

    private static final RowMapper<RecommendationCandidate> CANDIDATE_ROW_MAPPER =
            (rs, rowNum) -> mapCandidate(rs);

    private static final ResultSetExtractor<CatalogMoodOptions> MOOD_OPTIONS_EXTRACTOR =
            RecommendRepository::extractCatalogMoodOptions;

    private final JdbcTemplate jdbcTemplate;

    public RecommendRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * Fetches unwatched catalog candidates for {@code userId} (excluding any {@code media_id}
     * present in {@code reviews} for that user) along with deduplicated community rating stats
     * using F6's {@code DISTINCT ON (user_id, media_id)} convention and active watchlist status.
     */
    public List<RecommendationCandidate> findUnwatchedCandidates(Long userId,
                                                                 String mediaType,
                                                                 Integer maxRuntime,
                                                                 boolean familySafeOnly) {
        List<Object> params = new ArrayList<>();
        params.add(new SqlParameterValue(Types.BIGINT, userId));
        params.add(new SqlParameterValue(Types.BIGINT, userId));

        StringBuilder sql = new StringBuilder()
                .append("WITH latest_user_reviews AS (")
                .append("    SELECT DISTINCT ON (r.user_id, r.media_id) ")
                .append("        r.user_id, r.media_id, r.overall_score ")
                .append("    FROM reviews r ")
                .append("    ORDER BY r.user_id, r.media_id, r.watched_date DESC, r.created_at DESC, r.id DESC")
                .append("), ")
                .append("community_stats AS (")
                .append("    SELECT lur.media_id, ")
                .append("        COUNT(*)::int AS reviewer_count, ")
                .append("        AVG(lur.overall_score)::double precision AS avg_overall ")
                .append("    FROM latest_user_reviews lur ")
                .append("    GROUP BY lur.media_id")
                .append("), ")
                .append("user_watched AS (")
                .append("    SELECT DISTINCT r.media_id ")
                .append("    FROM reviews r ")
                .append("    WHERE r.user_id = ?")
                .append("), ")
                .append("active_watchlist AS (")
                .append("    SELECT DISTINCT w.media_id ")
                .append("    FROM watchlist_items w ")
                .append("    WHERE w.user_id = ? ")
                .append("      AND w.is_archived = FALSE")
                .append(") ")
                .append("SELECT m.id, m.tmdb_id, m.title, m.media_type, m.genre, m.country, ")
                .append("    m.release_year, m.runtime_minutes, m.vibe_tags, m.poster_path, ")
                .append("    m.overview, m.is_family_safe, ")
                .append("    cs.avg_overall, COALESCE(cs.reviewer_count, 0) AS reviewer_count, ")
                .append("    (aw.media_id IS NOT NULL) AS in_watchlist ")
                .append("FROM media_items m ")
                .append("LEFT JOIN user_watched uw ON uw.media_id = m.id ")
                .append("LEFT JOIN community_stats cs ON cs.media_id = m.id ")
                .append("LEFT JOIN active_watchlist aw ON aw.media_id = m.id ")
                .append("WHERE uw.media_id IS NULL");

        appendMediaTypeFilter(sql, mediaType, "m");

        if (maxRuntime != null && maxRuntime > 0) {
            sql.append(" AND m.runtime_minutes <= ?");
            params.add(maxRuntime);
        }

        if (familySafeOnly) {
            sql.append(" AND m.is_family_safe = TRUE");
        }

        sql.append(" ORDER BY (cs.avg_overall IS NULL) ASC, cs.avg_overall DESC, ")
                .append("COALESCE(cs.reviewer_count, 0) DESC, m.title ASC");

        return jdbcTemplate.query(sql.toString(), CANDIDATE_ROW_MAPPER, params.toArray());
    }

    /**
     * Loads the user's deduplicated genre affinity profile, total reviewed title count (for
     * personalization vs. cold-start detection), and owned {@code user_subscriptions} in one query.
     */
    public UserTasteProfile findUserTasteProfile(Long userId) {
        if (userId == null) {
            return new UserTasteProfile();
        }

        String sql = "WITH user_latest_reviews AS ("
                + "    SELECT DISTINCT ON (r.media_id) "
                + "        r.media_id, r.overall_score "
                + "    FROM reviews r "
                + "    WHERE r.user_id = ? "
                + "    ORDER BY r.media_id, r.watched_date DESC, r.created_at DESC, r.id DESC"
                + "), "
                + "genre_tokens AS ("
                + "    SELECT ulr.media_id, ulr.overall_score, TRIM(tok) AS genre_name "
                + "    FROM user_latest_reviews ulr "
                + "    JOIN media_items m ON m.id = ulr.media_id "
                + "    CROSS JOIN LATERAL unnest(string_to_array(COALESCE(m.genre, ''), ',')) AS tok "
                + "    WHERE TRIM(tok) <> ''"
                + ") "
                + "SELECT 'SUMMARY'::text AS row_type, "
                + "    NULL::text AS label, "
                + "    COUNT(*)::int AS item_count, "
                + "    AVG(overall_score)::double precision AS avg_score "
                + "FROM user_latest_reviews "
                + "UNION ALL "
                + "SELECT 'GENRE'::text AS row_type, "
                + "    MIN(gt.genre_name)::text AS label, "
                + "    COUNT(DISTINCT gt.media_id)::int AS item_count, "
                + "    AVG(gt.overall_score)::double precision AS avg_score "
                + "FROM genre_tokens gt "
                + "GROUP BY LOWER(gt.genre_name) "
                + "UNION ALL "
                + "SELECT 'SUBSCRIPTION'::text AS row_type, "
                + "    us.platform_name::text AS label, "
                + "    0::int AS item_count, "
                + "    NULL::double precision AS avg_score "
                + "FROM user_subscriptions us "
                + "WHERE us.user_id = ? "
                + "ORDER BY row_type ASC, avg_score DESC NULLS LAST, item_count DESC, label ASC";

        ResultSetExtractor<UserTasteProfile> extractor = rs -> extractUserTasteProfile(rs, userId);
        UserTasteProfile profile = jdbcTemplate.query(
                sql,
                extractor,
                userId,
                userId
        );
        return profile != null ? profile : new UserTasteProfile(userId);
    }

    /**
     * Convenience method returning the user's owned platform names from {@code user_subscriptions}.
     */
    public List<String> findUserSubscriptions(Long userId) {
        if (userId == null) {
            return List.of();
        }
        String sql = "SELECT platform_name FROM user_subscriptions "
                + "WHERE user_id = ? "
                + "ORDER BY LOWER(platform_name) ASC, platform_name ASC";
        return jdbcTemplate.query(sql, (rs, rowNum) -> rs.getString("platform_name"), userId);
    }

    /**
     * Bulk-fetches {@code streaming_availability} rows for all candidate {@code mediaIds} in a single
     * query using PostgreSQL {@code ANY(?)}, marking {@code ownedByUser} via case-insensitive
     * {@code LOWER(platform_name)} matching against {@code user_subscriptions}.
     */
    public Map<Long, List<StreamingAvailability>> findAvailabilityByMediaIds(Collection<Long> mediaIds,
                                                                             Long userId) {
        if (mediaIds == null || mediaIds.isEmpty()) {
            return Collections.emptyMap();
        }
        Set<Long> uniqueIds = new LinkedHashSet<>();
        for (Long id : mediaIds) {
            if (id != null) {
                uniqueIds.add(id);
            }
        }
        if (uniqueIds.isEmpty()) {
            return Collections.emptyMap();
        }

        Long[] idArray = uniqueIds.toArray(new Long[0]);
        String sql = "WITH user_subs AS ("
                + "    SELECT DISTINCT LOWER(TRIM(platform_name)) AS norm_platform "
                + "    FROM user_subscriptions "
                + "    WHERE user_id = ?"
                + "), "
                + "deduped_availability AS ("
                + "    SELECT DISTINCT ON (sa.media_id, LOWER(TRIM(sa.platform_name)), UPPER(TRIM(sa.access_type))) "
                + "        sa.id, sa.media_id, TRIM(sa.platform_name) AS platform_name, "
                + "        UPPER(TRIM(sa.access_type)) AS access_type, sa.price "
                + "    FROM streaming_availability sa "
                + "    WHERE sa.media_id = ANY(?) "
                + "    ORDER BY sa.media_id ASC, LOWER(TRIM(sa.platform_name)) ASC, "
                + "        UPPER(TRIM(sa.access_type)) ASC, sa.price ASC NULLS LAST, sa.id ASC"
                + ") "
                + "SELECT da.id, da.media_id, da.platform_name, da.access_type, da.price, "
                + "    (us.norm_platform IS NOT NULL) AS owned_by_user "
                + "FROM deduped_availability da "
                + "LEFT JOIN user_subs us ON us.norm_platform = LOWER(da.platform_name) "
                + "ORDER BY da.media_id ASC, "
                + "    CASE "
                + "        WHEN us.norm_platform IS NOT NULL AND da.access_type IN ('SUBSCRIPTION', 'FREE') THEN 1 "
                + "        WHEN da.access_type = 'FREE' THEN 2 "
                + "        WHEN us.norm_platform IS NOT NULL AND da.access_type IN ('RENT', 'BUY') THEN 3 "
                + "        WHEN da.access_type IN ('RENT', 'BUY') THEN 4 "
                + "        WHEN da.access_type = 'SUBSCRIPTION' THEN 5 "
                + "        ELSE 6 "
                + "    END ASC, "
                + "    da.price ASC NULLS LAST, "
                + "    LOWER(da.platform_name) ASC, "
                + "    da.platform_name ASC";

        List<StreamingAvailability> rows = jdbcTemplate.query(
                sql,
                ps -> {
                    if (userId != null) {
                        ps.setLong(1, userId);
                    } else {
                        ps.setNull(1, Types.BIGINT);
                    }
                    ps.setArray(2, ps.getConnection().createArrayOf("bigint", idArray));
                },
                (rs, rowNum) -> mapStreamingAvailability(rs)
        );

        Map<Long, List<StreamingAvailability>> grouped = new LinkedHashMap<>();
        for (StreamingAvailability availability : rows) {
            grouped.computeIfAbsent(availability.getMediaId(), ignored -> new ArrayList<>())
                    .add(availability);
        }
        return grouped;
    }

    /**
     * Bulk-fetches {@code streaming_availability} rows without user-subscription ownership flags.
     */
    public Map<Long, List<StreamingAvailability>> findAvailabilityByMediaIds(Collection<Long> mediaIds) {
        return findAvailabilityByMediaIds(mediaIds, null);
    }

    /**
     * Fetches distinct catalog {@code vibe_tags} and {@code genre} options across all {@code media_items}.
     */
    public CatalogMoodOptions findCatalogMoodOptions() {
        return findCatalogMoodOptions("BOTH");
    }

    /**
     * Fetches distinct catalog {@code vibe_tags} and {@code genre} options scoped by {@code mediaType}
     * ({@code MOVIE}, {@code SERIES}/{@code TV}, or {@code BOTH}/{@code ALL}).
     */
    public CatalogMoodOptions findCatalogMoodOptions(String mediaType) {
        StringBuilder sql = new StringBuilder()
                .append("WITH filtered_media AS (")
                .append("    SELECT id, genre, vibe_tags ")
                .append("    FROM media_items m ")
                .append("    WHERE 1=1");

        appendCatalogMoodMediaTypeFilter(sql, mediaType, "m");

        sql.append("), ")
                .append("vibe_tokens AS (")
                .append("    SELECT fm.id AS media_id, TRIM(tok) AS token ")
                .append("    FROM filtered_media fm ")
                .append("    CROSS JOIN LATERAL unnest(string_to_array(COALESCE(fm.vibe_tags, ''), ',')) AS tok ")
                .append("    WHERE TRIM(tok) <> ''")
                .append("), ")
                .append("genre_tokens AS (")
                .append("    SELECT fm.id AS media_id, TRIM(tok) AS token ")
                .append("    FROM filtered_media fm ")
                .append("    CROSS JOIN LATERAL unnest(string_to_array(COALESCE(fm.genre, ''), ',')) AS tok ")
                .append("    WHERE TRIM(tok) <> ''")
                .append(") ")
                .append("SELECT 'VIBE'::text AS option_type, ")
                .append("    MIN(vt.token)::text AS label, ")
                .append("    COUNT(DISTINCT vt.media_id)::int AS title_count ")
                .append("FROM vibe_tokens vt ")
                .append("GROUP BY LOWER(vt.token) ")
                .append("UNION ALL ")
                .append("SELECT 'GENRE'::text AS option_type, ")
                .append("    MIN(gt.token)::text AS label, ")
                .append("    COUNT(DISTINCT gt.media_id)::int AS title_count ")
                .append("FROM genre_tokens gt ")
                .append("GROUP BY LOWER(gt.token) ")
                .append("ORDER BY option_type DESC, title_count DESC, label ASC");

        CatalogMoodOptions options = jdbcTemplate.query(sql.toString(), MOOD_OPTIONS_EXTRACTOR);
        return options != null ? options : new CatalogMoodOptions();
    }

    private static void appendMediaTypeFilter(StringBuilder sql, String mediaType, String alias) {
        String normalizedType = (mediaType == null || mediaType.isBlank())
                ? "MOVIE"
                : mediaType.trim().toUpperCase(Locale.ROOT);
        if ("BOTH".equals(normalizedType) || "ALL".equals(normalizedType)) {
            return;
        }
        if ("SERIES".equals(normalizedType) || "TV".equals(normalizedType)) {
            sql.append(" AND UPPER(").append(alias).append(".media_type) IN ('SERIES', 'TV')");
        } else {
            sql.append(" AND UPPER(").append(alias).append(".media_type) = 'MOVIE'");
        }
    }

    private static void appendCatalogMoodMediaTypeFilter(StringBuilder sql, String mediaType, String alias) {
        if (mediaType == null || mediaType.isBlank()) {
            return;
        }
        String normalizedType = mediaType.trim().toUpperCase(Locale.ROOT);
        if ("BOTH".equals(normalizedType) || "ALL".equals(normalizedType)) {
            return;
        }
        if ("SERIES".equals(normalizedType) || "TV".equals(normalizedType)) {
            sql.append(" AND UPPER(").append(alias).append(".media_type) IN ('SERIES', 'TV')");
        } else if ("MOVIE".equals(normalizedType)) {
            sql.append(" AND UPPER(").append(alias).append(".media_type) = 'MOVIE'");
        }
    }

    private static RecommendationCandidate mapCandidate(ResultSet rs) throws SQLException {
        MediaItem media = new MediaItem();
        media.setId(rs.getLong("id"));
        media.setTmdbId(rs.getString("tmdb_id"));
        media.setTitle(rs.getString("title"));
        media.setMediaType(rs.getString("media_type"));
        media.setGenre(rs.getString("genre"));
        media.setCountry(rs.getString("country"));
        media.setReleaseYear((Integer) rs.getObject("release_year"));
        media.setRuntimeMinutes(rs.getInt("runtime_minutes"));
        media.setVibeTags(rs.getString("vibe_tags"));
        media.setPosterPath(rs.getString("poster_path"));
        media.setOverview(rs.getString("overview"));
        media.setFamilySafe(rs.getBoolean("is_family_safe"));

        Double avgOverall = getNullableDouble(rs, "avg_overall");
        int reviewerCount = rs.getInt("reviewer_count");
        boolean inWatchlist = rs.getBoolean("in_watchlist");
        return new RecommendationCandidate(media, avgOverall, reviewerCount, inWatchlist);
    }

    private static StreamingAvailability mapStreamingAvailability(ResultSet rs) throws SQLException {
        StreamingAvailability availability = new StreamingAvailability();
        availability.setId(rs.getLong("id"));
        availability.setMediaId(rs.getLong("media_id"));
        availability.setPlatformName(rs.getString("platform_name"));
        availability.setAccessType(rs.getString("access_type"));
        availability.setPrice(rs.getBigDecimal("price"));
        availability.setOwnedByUser(rs.getBoolean("owned_by_user"));
        return availability;
    }

    private static UserTasteProfile extractUserTasteProfile(ResultSet rs, Long userId) throws SQLException {
        UserTasteProfile profile = new UserTasteProfile(userId);
        while (rs.next()) {
            String rowType = rs.getString("row_type");
            if ("SUMMARY".equals(rowType)) {
                profile.setTotalReviewedCount(rs.getInt("item_count"));
                profile.setOverallAvgScore(getNullableDouble(rs, "avg_score"));
            } else if ("GENRE".equals(rowType)) {
                String label = rs.getString("label");
                Double avgScore = getNullableDouble(rs, "avg_score");
                int watchCount = rs.getInt("item_count");
                if (label != null && !label.isBlank() && avgScore != null) {
                    profile.getGenreAffinities().add(new GenreAffinity(label, avgScore, watchCount));
                }
            } else if ("SUBSCRIPTION".equals(rowType)) {
                String platform = rs.getString("label");
                if (platform != null && !platform.isBlank()) {
                    profile.getOwnedPlatforms().add(platform);
                }
            }
        }
        return profile;
    }

    private static CatalogMoodOptions extractCatalogMoodOptions(ResultSet rs) throws SQLException {
        CatalogMoodOptions options = new CatalogMoodOptions();
        while (rs.next()) {
            String optionType = rs.getString("option_type");
            String label = rs.getString("label");
            int titleCount = rs.getInt("title_count");
            if (label == null || label.isBlank()) {
                continue;
            }
            if ("VIBE".equals(optionType)) {
                options.getVibeOptions().add(new MoodOption(label, "VIBE", titleCount));
            } else if ("GENRE".equals(optionType)) {
                options.getGenreOptions().add(new MoodOption(label, "GENRE", titleCount));
            }
        }
        return options;
    }

    private static Double getNullableDouble(ResultSet rs, String column) throws SQLException {
        double value = rs.getDouble(column);
        return rs.wasNull() ? null : value;
    }
}
