package com.cinecircle.repository;

import com.cinecircle.model.MediaItem;
import com.cinecircle.model.StreamingAvailability;
import com.cinecircle.model.WatchlistCatalogOption;
import com.cinecircle.model.WatchlistEntry;
import com.cinecircle.model.WatchlistItem;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Connection;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Explicit SQL repository for Feature F04 (Smart Watchlist &amp; Priority Queue).
 *
 * <p>Optimized for remote Neon PostgreSQL latency: uses CTE aggregations, PostgreSQL {@code ANY(?)}
 * bulk lookups, single-round-trip {@code UNION ALL} subscription/availability loading, and
 * {@code UNNEST(...)} batch score updates with zero SQL queries inside Java loops.
 */
@Repository
public class WatchlistRepository {

    public record SubscriptionAvailabilitySnapshot(
            List<String> ownedPlatforms,
            Map<Long, List<StreamingAvailability>> availabilityByMediaId,
            Map<String, Double> genreAvgByLower,
            Map<String, Double> languageAvgByLower
    ) {
        public SubscriptionAvailabilitySnapshot(List<String> ownedPlatforms,
                                                Map<Long, List<StreamingAvailability>> availabilityByMediaId) {
            this(ownedPlatforms, availabilityByMediaId, Collections.emptyMap(), Collections.emptyMap());
        }
    }

    private static final String WEIGHTED_OVERALL_SQL =
            "ROUND((r.story_score * 0.30 + r.acting_score * 0.20 + r.visuals_score * 0.20 "
                    + "+ r.music_score * 0.15 + r.rewatch_score * 0.15)::numeric, 2)::double precision";

    private static final RowMapper<WatchlistItem> WATCHLIST_ITEM_ROW_MAPPER =
            (rs, rowNum) -> mapWatchlistItem(rs);

    private static final RowMapper<WatchlistEntry> WATCHLIST_ENTRY_ROW_MAPPER =
            (rs, rowNum) -> mapWatchlistEntry(rs);

    private static final RowMapper<WatchlistCatalogOption> CATALOG_OPTION_ROW_MAPPER =
            (rs, rowNum) -> mapCatalogOption(rs);

    private static final RowMapper<StreamingAvailability> AVAILABILITY_ROW_MAPPER =
            (rs, rowNum) -> mapStreamingAvailability(rs);

    private static final ResultSetExtractor<SubscriptionAvailabilitySnapshot> SUBSCRIPTION_AVAILABILITY_EXTRACTOR =
            WatchlistRepository::extractSubscriptionAvailability;

    private static final int CATALOG_PICKER_DEFAULT_LIMIT = 24;
    private static final int CATALOG_PICKER_SEARCH_LIMIT = 48;

    private final JdbcTemplate jdbcTemplate;

    public WatchlistRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * Archives stale active watchlist entries for {@code userId} whose {@code last_interacted_at}
     * is older than 180 days, returning the count of newly archived rows.
     */
    public int autoArchiveStaleItems(Long userId) {
        if (userId == null) {
            return 0;
        }
        String sql = "UPDATE watchlist_items "
                + "SET is_archived = TRUE "
                + "WHERE user_id = ? "
                + "  AND is_archived = FALSE "
                + "  AND last_interacted_at < CURRENT_TIMESTAMP - INTERVAL '180 days'";
        return jdbcTemplate.update(sql, userId);
    }

    /**
     * Fetches all {@code watchlist_items} for {@code userId} joined with {@code media_items}
     * in a single CTE query, attaching deduplicated Circle peer ratings and latest peer watch date
     * ({@code user_id <> ?}) plus the current user's already-reviewed flag / latest score.
     */
    public List<WatchlistEntry> findUserWatchlistEntries(Long userId) {
        if (userId == null) {
            return List.of();
        }
        String sql = "WITH user_watchlist AS ("
                + "    SELECT w.id, w.user_id, w.media_id, w.added_at, w.last_interacted_at, "
                + "        COALESCE(w.priority_score, 0.0) AS priority_score, w.is_archived "
                + "    FROM watchlist_items w "
                + "    WHERE w.user_id = ?"
                + "), "
                + "latest_peer_reviews AS ("
                + "    SELECT DISTINCT ON (r.user_id, r.media_id) "
                + "        r.user_id, r.media_id, " + WEIGHTED_OVERALL_SQL + " AS overall_score, r.watched_date "
                + "    FROM reviews r "
                + "    JOIN user_watchlist uw ON uw.media_id = r.media_id "
                + "    WHERE r.user_id <> ? "
                + "    ORDER BY r.user_id, r.media_id, r.watched_date DESC, r.created_at DESC, r.id DESC"
                + "), "
                + "circle_stats AS ("
                + "    SELECT lpr.media_id, "
                + "        COUNT(*)::int AS circle_reviewer_count, "
                + "        AVG(lpr.overall_score)::double precision AS circle_avg_score, "
                + "        MAX(lpr.watched_date) AS latest_peer_watched_date "
                + "    FROM latest_peer_reviews lpr "
                + "    GROUP BY lpr.media_id"
                + "), "
                + "user_latest_review AS ("
                + "    SELECT DISTINCT ON (r.media_id) "
                + "        r.media_id, "
                + "        " + WEIGHTED_OVERALL_SQL + " AS user_latest_score, "
                + "        r.watched_date AS user_latest_watched_date "
                + "    FROM reviews r "
                + "    JOIN user_watchlist uw ON uw.media_id = r.media_id "
                + "    WHERE r.user_id = ? "
                + "    ORDER BY r.media_id, r.watched_date DESC, r.created_at DESC, r.id DESC"
                + ") "
                + "SELECT uw.id AS watchlist_id, "
                + "    uw.user_id, "
                + "    uw.media_id, "
                + "    uw.added_at, "
                + "    uw.last_interacted_at, "
                + "    uw.priority_score, "
                + "    uw.is_archived, "
                + "    m.tmdb_id, "
                + "    m.title, "
                + "    m.media_type, "
                + "    m.genre, "
                + "    m.country, "
                + "    m.release_year, "
                + "    m.runtime_minutes, "
                + "    m.vibe_tags, "
                + "    m.poster_path, "
                + "    m.overview, "
                + "    m.is_family_safe, "
                + "    m.original_language, "
                + "    m.director, "
                + "    m.top_cast, "
                + "    m.tmdb_rating, "
                + "    m.tmdb_vote_count, "
                + "    m.trailer_key, "
                + "    cs.circle_avg_score, "
                + "    COALESCE(cs.circle_reviewer_count, 0) AS circle_reviewer_count, "
                + "    cs.latest_peer_watched_date, "
                + "    (ulr.media_id IS NOT NULL) AS already_reviewed_by_user, "
                + "    ulr.user_latest_score, "
                + "    ulr.user_latest_watched_date "
                + "FROM user_watchlist uw "
                + "JOIN media_items m ON m.id = uw.media_id "
                + "LEFT JOIN circle_stats cs ON cs.media_id = uw.media_id "
                + "LEFT JOIN user_latest_review ulr ON ulr.media_id = uw.media_id "
                + "ORDER BY uw.is_archived ASC, uw.priority_score DESC, uw.last_interacted_at DESC, uw.id DESC";

        return jdbcTemplate.query(sql, WATCHLIST_ENTRY_ROW_MAPPER, userId, userId, userId);
    }

    /**
     * Fetches a single {@code watchlist_items} row strictly scoped to {@code userId}.
     */
    public Optional<WatchlistItem> findByIdAndUserId(Long watchlistId, Long userId) {
        if (watchlistId == null || userId == null) {
            return Optional.empty();
        }
        String sql = "SELECT id, user_id, media_id, added_at, last_interacted_at, "
                + "COALESCE(priority_score, 0.0) AS priority_score, is_archived "
                + "FROM watchlist_items "
                + "WHERE id = ? AND user_id = ?";
        List<WatchlistItem> results = jdbcTemplate.query(sql, WATCHLIST_ITEM_ROW_MAPPER, watchlistId, userId);
        return results.stream().findFirst();
    }

    /**
     * Returns the user's owned platform names from {@code user_subscriptions}.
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
     * Bulk-fetches {@code streaming_availability} rows for {@code mediaIds} using PostgreSQL
     * {@code ANY(?)} and marks {@code ownedByUser} via case-insensitive {@code LOWER(platform_name)}
     * matching against {@code user_subscriptions}.
     */
    public Map<Long, List<StreamingAvailability>> findAvailabilityByMediaIds(Collection<Long> mediaIds,
                                                                             Long userId) {
        Long[] idArray = toUniqueIdArray(mediaIds);
        if (idArray.length == 0) {
            return Collections.emptyMap();
        }

        String sql = "WITH user_subs AS ("
                + "    SELECT DISTINCT LOWER(TRIM(platform_name)) AS norm_platform "
                + "    FROM user_subscriptions "
                + "    WHERE user_id = ?"
                + "), "
                + "deduped_availability AS ("
                + "    SELECT DISTINCT ON (sa.media_id, LOWER(TRIM(sa.platform_name)), UPPER(TRIM(sa.access_type))) "
                + "        sa.id AS sa_id, sa.media_id, TRIM(sa.platform_name) AS platform_name, "
                + "        UPPER(TRIM(sa.access_type)) AS access_type, sa.price "
                + "    FROM streaming_availability sa "
                + "    WHERE sa.media_id = ANY(?) "
                + "    ORDER BY sa.media_id ASC, LOWER(TRIM(sa.platform_name)) ASC, "
                + "        UPPER(TRIM(sa.access_type)) ASC, sa.price ASC NULLS LAST, sa.id ASC"
                + ") "
                + "SELECT da.sa_id, da.media_id, da.platform_name, da.access_type, da.price, "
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
                AVAILABILITY_ROW_MAPPER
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
     * Fetches both the user's {@code user_subscriptions} and bulk {@code streaming_availability}
     * rows ({@code ANY(?)}) in a single PostgreSQL round-trip with case-insensitive platform matching.
     */
    public SubscriptionAvailabilitySnapshot findSubscriptionsAndAvailability(Long userId,
                                                                             Collection<Long> mediaIds) {
        Long[] idArray = toUniqueIdArray(mediaIds);
        if (idArray.length == 0) {
            return new SubscriptionAvailabilitySnapshot(findUserSubscriptions(userId), Collections.emptyMap());
        }

        String sql = "WITH user_subs_raw AS ("
                + "    SELECT platform_name "
                + "    FROM user_subscriptions "
                + "    WHERE user_id = ?"
                + "), "
                + "user_subs_norm AS ("
                + "    SELECT DISTINCT LOWER(TRIM(platform_name)) AS norm_platform "
                + "    FROM user_subs_raw"
                + "), "
                + "deduped_availability AS ("
                + "    SELECT DISTINCT ON (sa.media_id, LOWER(TRIM(sa.platform_name)), UPPER(TRIM(sa.access_type))) "
                + "        sa.id AS sa_id, sa.media_id, TRIM(sa.platform_name) AS platform_name, "
                + "        UPPER(TRIM(sa.access_type)) AS access_type, sa.price "
                + "    FROM streaming_availability sa "
                + "    WHERE sa.media_id = ANY(?) "
                + "    ORDER BY sa.media_id ASC, LOWER(TRIM(sa.platform_name)) ASC, "
                + "        UPPER(TRIM(sa.access_type)) ASC, sa.price ASC NULLS LAST, sa.id ASC"
                + "), "
                + "user_latest_reviews AS ("
                + "    SELECT DISTINCT ON (r.media_id) "
                + "        r.media_id, " + WEIGHTED_OVERALL_SQL + " AS overall_score "
                + "    FROM reviews r "
                + "    WHERE r.user_id = ? "
                + "    ORDER BY r.media_id, r.watched_date DESC, r.created_at DESC, r.id DESC"
                + "), "
                + "rated_media AS ("
                + "    SELECT ulr.overall_score, m.genre, m.original_language "
                + "    FROM user_latest_reviews ulr "
                + "    JOIN media_items m ON m.id = ulr.media_id"
                + ") "
                + "SELECT 'SUB'::text AS row_type, "
                + "    NULL::bigint AS sa_id, "
                + "    NULL::bigint AS media_id, "
                + "    usr.platform_name::text AS platform_name, "
                + "    LOWER(usr.platform_name)::text AS norm_platform_sort, "
                + "    NULL::text AS access_type, "
                + "    0::int AS priority_rank, "
                + "    NULL::numeric(8,2) AS price, "
                + "    TRUE AS owned_by_user "
                + "FROM user_subs_raw usr "
                + "UNION ALL "
                + "SELECT 'AVAIL'::text AS row_type, "
                + "    da.sa_id::bigint AS sa_id, "
                + "    da.media_id::bigint AS media_id, "
                + "    da.platform_name::text AS platform_name, "
                + "    LOWER(da.platform_name)::text AS norm_platform_sort, "
                + "    da.access_type::text AS access_type, "
                + "    CASE "
                + "        WHEN usn.norm_platform IS NOT NULL AND da.access_type IN ('SUBSCRIPTION', 'FREE') THEN 1 "
                + "        WHEN da.access_type = 'FREE' THEN 2 "
                + "        WHEN usn.norm_platform IS NOT NULL AND da.access_type IN ('RENT', 'BUY') THEN 3 "
                + "        WHEN da.access_type IN ('RENT', 'BUY') THEN 4 "
                + "        WHEN da.access_type = 'SUBSCRIPTION' THEN 5 "
                + "        ELSE 6 "
                + "    END::int AS priority_rank, "
                + "    da.price::numeric(8,2) AS price, "
                + "    (usn.norm_platform IS NOT NULL) AS owned_by_user "
                + "FROM deduped_availability da "
                + "LEFT JOIN user_subs_norm usn ON usn.norm_platform = LOWER(da.platform_name) "
                + "UNION ALL "
                + "SELECT 'GENRE'::text AS row_type, "
                + "    NULL::bigint AS sa_id, "
                + "    NULL::bigint AS media_id, "
                + "    LOWER(TRIM(tok))::text AS platform_name, "
                + "    LOWER(TRIM(tok))::text AS norm_platform_sort, "
                + "    NULL::text AS access_type, "
                + "    0::int AS priority_rank, "
                + "    ROUND(AVG(rm.overall_score)::numeric, 2)::numeric(8,2) AS price, "
                + "    FALSE AS owned_by_user "
                + "FROM rated_media rm "
                + "CROSS JOIN LATERAL unnest(string_to_array(COALESCE(rm.genre, ''), ',')) AS tok "
                + "WHERE TRIM(tok) <> '' "
                + "GROUP BY LOWER(TRIM(tok)) "
                + "UNION ALL "
                + "SELECT 'LANG'::text AS row_type, "
                + "    NULL::bigint AS sa_id, "
                + "    NULL::bigint AS media_id, "
                + "    LOWER(TRIM(rm.original_language))::text AS platform_name, "
                + "    LOWER(TRIM(rm.original_language))::text AS norm_platform_sort, "
                + "    NULL::text AS access_type, "
                + "    0::int AS priority_rank, "
                + "    ROUND(AVG(rm.overall_score)::numeric, 2)::numeric(8,2) AS price, "
                + "    FALSE AS owned_by_user "
                + "FROM rated_media rm "
                + "WHERE rm.original_language IS NOT NULL AND TRIM(rm.original_language) <> '' "
                + "GROUP BY LOWER(TRIM(rm.original_language)) "
                + "ORDER BY row_type DESC, "
                + "    media_id ASC NULLS FIRST, "
                + "    priority_rank ASC, "
                + "    price ASC NULLS LAST, "
                + "    norm_platform_sort ASC, "
                + "    platform_name ASC";

        SubscriptionAvailabilitySnapshot snapshot = jdbcTemplate.query(
                sql,
                ps -> {
                    if (userId != null) {
                        ps.setLong(1, userId);
                        ps.setArray(2, ps.getConnection().createArrayOf("bigint", idArray));
                        ps.setLong(3, userId);
                    } else {
                        ps.setNull(1, Types.BIGINT);
                        ps.setArray(2, ps.getConnection().createArrayOf("bigint", idArray));
                        ps.setNull(3, Types.BIGINT);
                    }
                },
                SUBSCRIPTION_AVAILABILITY_EXTRACTOR
        );
        return snapshot != null
                ? snapshot
                : new SubscriptionAvailabilitySnapshot(List.of(), Collections.emptyMap());
    }

    /**
     * Lightweight catalog picker returning {@code media_items} not currently in {@code userId}'s
     * {@code watchlist_items}, capped at 24 rows by default (or 48 rows when filtering with
     * {@code searchQuery}) and annotated with {@code alreadyReviewedByUser}.
     */
    public List<WatchlistCatalogOption> findCatalogNotInWatchlist(Long userId, String searchQuery) {
        if (userId == null) {
            return List.of();
        }
        boolean hasSearch = searchQuery != null && !searchQuery.isBlank();
        List<Object> params = new ArrayList<>();
        params.add(userId);
        params.add(userId);

        StringBuilder sql = new StringBuilder()
                .append("WITH user_latest_review AS (")
                .append("    SELECT DISTINCT ON (r.media_id) ")
                .append("        r.media_id, ")
                .append("        ").append(WEIGHTED_OVERALL_SQL).append(" AS user_latest_score ")
                .append("    FROM reviews r ")
                .append("    WHERE r.user_id = ? ")
                .append("    ORDER BY r.media_id, r.watched_date DESC, r.created_at DESC, r.id DESC")
                .append(") ")
                .append("SELECT m.id AS media_id, m.tmdb_id, m.title, m.media_type, m.genre, m.country, ")
                .append("    m.release_year, m.runtime_minutes, m.vibe_tags, m.poster_path, ")
                .append("    m.overview, m.is_family_safe, ")
                .append("    m.original_language, m.director, m.top_cast, m.tmdb_rating, m.tmdb_vote_count, m.trailer_key, ")
                .append("    (ulr.media_id IS NOT NULL) AS already_reviewed_by_user, ")
                .append("    ulr.user_latest_score ")
                .append("FROM media_items m ")
                .append("LEFT JOIN watchlist_items w ")
                .append("    ON w.media_id = m.id AND w.user_id = ? ")
                .append("LEFT JOIN user_latest_review ulr ")
                .append("    ON ulr.media_id = m.id ")
                .append("WHERE w.id IS NULL");

        if (hasSearch) {
            String pattern = "%" + searchQuery.trim() + "%";
            sql.append(" AND (m.title ILIKE ? OR m.genre ILIKE ? OR COALESCE(m.vibe_tags, '') ILIKE ? "
                    + "OR COALESCE(m.director, '') ILIKE ? OR COALESCE(m.original_language, '') ILIKE ? "
                    + "OR COALESCE(m.top_cast, '') ILIKE ?)");
            params.add(pattern);
            params.add(pattern);
            params.add(pattern);
            params.add(pattern);
            params.add(pattern);
            params.add(pattern);
        }

        sql.append(" ORDER BY (ulr.media_id IS NOT NULL) ASC, m.title ASC, m.id ASC LIMIT ?");
        params.add(hasSearch ? CATALOG_PICKER_SEARCH_LIMIT : CATALOG_PICKER_DEFAULT_LIMIT);

        return jdbcTemplate.query(sql.toString(), CATALOG_OPTION_ROW_MAPPER, params.toArray());
    }

    /**
     * Convenience overload returning the top 24 {@code media_items} not in {@code userId}'s watchlist.
     */
    public List<WatchlistCatalogOption> findCatalogNotInWatchlist(Long userId) {
        return findCatalogNotInWatchlist(userId, null);
    }

    /**
     * Inserts a new active watchlist item or restores an existing archived one for
     * {@code (userId, mediaId)} while resetting {@code last_interacted_at}.
     */
    public int upsertWatchlistItem(Long userId, Long mediaId) {
        if (userId == null || mediaId == null) {
            return 0;
        }
        String sql = "INSERT INTO watchlist_items "
                + "(user_id, media_id, added_at, last_interacted_at, priority_score, is_archived) "
                + "SELECT ?, m.id, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0.0, FALSE "
                + "FROM media_items m "
                + "WHERE m.id = ? "
                + "ON CONFLICT (user_id, media_id) DO UPDATE SET "
                + "    is_archived = FALSE, "
                + "    last_interacted_at = CURRENT_TIMESTAMP";
        return jdbcTemplate.update(sql, userId, mediaId);
    }

    /**
     * Refreshes {@code last_interacted_at} and ensures the item is active, strictly scoped to
     * {@code watchlistId} and {@code userId}.
     */
    public int bumpItem(Long watchlistId, Long userId) {
        if (watchlistId == null || userId == null) {
            return 0;
        }
        String sql = "UPDATE watchlist_items "
                + "SET last_interacted_at = CURRENT_TIMESTAMP, "
                + "    is_archived = FALSE "
                + "WHERE id = ? AND user_id = ?";
        return jdbcTemplate.update(sql, watchlistId, userId);
    }

    /**
     * Archives or restores a watchlist item strictly scoped to {@code watchlistId} and {@code userId}.
     * Restoring to active also refreshes {@code last_interacted_at = CURRENT_TIMESTAMP}.
     */
    public int setArchived(Long watchlistId, Long userId, boolean archived) {
        if (watchlistId == null || userId == null) {
            return 0;
        }
        if (!archived) {
            String restoreSql = "UPDATE watchlist_items "
                    + "SET is_archived = ?, "
                    + "    last_interacted_at = CURRENT_TIMESTAMP "
                    + "WHERE id = ? AND user_id = ?";
            return jdbcTemplate.update(restoreSql, false, watchlistId, userId);
        }
        String archiveSql = "UPDATE watchlist_items "
                + "SET is_archived = ? "
                + "WHERE id = ? AND user_id = ?";
        return jdbcTemplate.update(archiveSql, true, watchlistId, userId);
    }

    /**
     * Deletes a watchlist item strictly scoped to {@code watchlistId} and {@code userId}.
     */
    public int removeItem(Long watchlistId, Long userId) {
        if (watchlistId == null || userId == null) {
            return 0;
        }
        String sql = "DELETE FROM watchlist_items WHERE id = ? AND user_id = ?";
        return jdbcTemplate.update(sql, watchlistId, userId);
    }

    /**
     * Persists computed priority scores for {@code userId} in a single PostgreSQL
     * {@code UNNEST} round-trip (zero looped updates).
     */
    public int batchUpdatePriorityScores(Long userId, Map<Long, Double> scores) {
        if (userId == null || scores == null || scores.isEmpty()) {
            return 0;
        }
        Map<Long, Double> sanitized = new LinkedHashMap<>();
        for (Map.Entry<Long, Double> entry : scores.entrySet()) {
            Long watchlistId = entry.getKey();
            Double score = entry.getValue();
            if (watchlistId != null && score != null && Double.isFinite(score)) {
                sanitized.put(watchlistId, score);
            }
        }
        if (sanitized.isEmpty()) {
            return 0;
        }

        int size = sanitized.size();
        Long[] watchlistIds = new Long[size];
        Double[] priorityScores = new Double[size];
        int idx = 0;
        for (Map.Entry<Long, Double> entry : sanitized.entrySet()) {
            watchlistIds[idx] = entry.getKey();
            priorityScores[idx] = entry.getValue();
            idx++;
        }

        String sql = "UPDATE watchlist_items w "
                + "SET priority_score = v.priority_score "
                + "FROM UNNEST(?::bigint[], ?::double precision[]) AS v(watchlist_id, priority_score) "
                + "WHERE w.id = v.watchlist_id "
                + "  AND w.user_id = ?";

        return jdbcTemplate.update(sql, ps -> {
            Connection con = ps.getConnection();
            ps.setArray(1, con.createArrayOf("bigint", watchlistIds));
            ps.setArray(2, con.createArrayOf("float8", priorityScores));
            ps.setLong(3, userId);
        });
    }

    private static Long[] toUniqueIdArray(Collection<Long> mediaIds) {
        if (mediaIds == null || mediaIds.isEmpty()) {
            return new Long[0];
        }
        Set<Long> uniqueIds = new LinkedHashSet<>();
        for (Long id : mediaIds) {
            if (id != null) {
                uniqueIds.add(id);
            }
        }
        return uniqueIds.toArray(new Long[0]);
    }

    private static WatchlistItem mapWatchlistItem(ResultSet rs) throws SQLException {
        WatchlistItem item = new WatchlistItem();
        item.setId(rs.getLong("id"));
        item.setUserId(rs.getLong("user_id"));
        item.setMediaId(rs.getLong("media_id"));
        Timestamp addedAtTs = rs.getTimestamp("added_at");
        if (addedAtTs != null) {
            item.setAddedAt(addedAtTs.toLocalDateTime());
        }
        Timestamp lastInteractedTs = rs.getTimestamp("last_interacted_at");
        if (lastInteractedTs != null) {
            item.setLastInteractedAt(lastInteractedTs.toLocalDateTime());
        }
        item.setPriorityScore(rs.getDouble("priority_score"));
        item.setArchived(rs.getBoolean("is_archived"));
        return item;
    }

    private static WatchlistEntry mapWatchlistEntry(ResultSet rs) throws SQLException {
        WatchlistItem item = new WatchlistItem();
        item.setId(rs.getLong("watchlist_id"));
        item.setUserId(rs.getLong("user_id"));
        item.setMediaId(rs.getLong("media_id"));
        Timestamp addedAtTs = rs.getTimestamp("added_at");
        if (addedAtTs != null) {
            item.setAddedAt(addedAtTs.toLocalDateTime());
        }
        Timestamp lastInteractedTs = rs.getTimestamp("last_interacted_at");
        if (lastInteractedTs != null) {
            item.setLastInteractedAt(lastInteractedTs.toLocalDateTime());
        }
        item.setPriorityScore(rs.getDouble("priority_score"));
        item.setArchived(rs.getBoolean("is_archived"));

        MediaItem media = mapMediaItem(rs);
        Double circleAvgScore = getNullableDouble(rs, "circle_avg_score");
        int circleReviewerCount = rs.getInt("circle_reviewer_count");
        Date peerWatchedSqlDate = rs.getDate("latest_peer_watched_date");
        LocalDate latestPeerWatchedDate = peerWatchedSqlDate != null ? peerWatchedSqlDate.toLocalDate() : null;
        boolean alreadyReviewedByUser = rs.getBoolean("already_reviewed_by_user");
        Double userLatestScore = getNullableDouble(rs, "user_latest_score");
        Date watchedSqlDate = rs.getDate("user_latest_watched_date");
        LocalDate userLatestWatchedDate = watchedSqlDate != null ? watchedSqlDate.toLocalDate() : null;

        return new WatchlistEntry(
                item,
                media,
                circleAvgScore,
                circleReviewerCount,
                latestPeerWatchedDate,
                alreadyReviewedByUser,
                userLatestScore,
                userLatestWatchedDate
        );
    }

    private static WatchlistCatalogOption mapCatalogOption(ResultSet rs) throws SQLException {
        MediaItem media = mapMediaItem(rs);
        boolean alreadyReviewedByUser = rs.getBoolean("already_reviewed_by_user");
        Double userLatestScore = getNullableDouble(rs, "user_latest_score");
        return new WatchlistCatalogOption(media, alreadyReviewedByUser, userLatestScore);
    }

    private static MediaItem mapMediaItem(ResultSet rs) throws SQLException {
        MediaItem media = new MediaItem();
        media.setId(rs.getLong("media_id"));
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
        media.setOriginalLanguage(rs.getString("original_language"));
        media.setDirector(rs.getString("director"));
        media.setTopCast(rs.getString("top_cast"));
        media.setTmdbRating(getNullableDouble(rs, "tmdb_rating"));
        media.setTmdbVoteCount((Integer) rs.getObject("tmdb_vote_count"));
        media.setTrailerKey(rs.getString("trailer_key"));
        return media;
    }

    private static StreamingAvailability mapStreamingAvailability(ResultSet rs) throws SQLException {
        StreamingAvailability availability = new StreamingAvailability();
        availability.setId(rs.getLong("sa_id"));
        availability.setMediaId(rs.getLong("media_id"));
        availability.setPlatformName(rs.getString("platform_name"));
        availability.setAccessType(rs.getString("access_type"));
        availability.setPrice(rs.getBigDecimal("price"));
        availability.setOwnedByUser(rs.getBoolean("owned_by_user"));
        return availability;
    }

    private static SubscriptionAvailabilitySnapshot extractSubscriptionAvailability(ResultSet rs)
            throws SQLException {
        List<String> ownedPlatforms = new ArrayList<>();
        Map<Long, List<StreamingAvailability>> grouped = new LinkedHashMap<>();
        Map<String, Double> genreAvgByLower = new LinkedHashMap<>();
        Map<String, Double> languageAvgByLower = new LinkedHashMap<>();

        while (rs.next()) {
            String rowType = rs.getString("row_type");
            if ("SUB".equals(rowType)) {
                String platformName = rs.getString("platform_name");
                if (platformName != null && !platformName.isBlank()) {
                    ownedPlatforms.add(platformName);
                }
            } else if ("AVAIL".equals(rowType)) {
                StreamingAvailability availability = mapStreamingAvailability(rs);
                grouped.computeIfAbsent(availability.getMediaId(), ignored -> new ArrayList<>())
                        .add(availability);
            } else if ("GENRE".equals(rowType)) {
                String key = rs.getString("platform_name");
                Double avg = getNullableDouble(rs, "price");
                if (key != null && !key.isBlank() && avg != null) {
                    genreAvgByLower.put(key.trim(), avg);
                }
            } else if ("LANG".equals(rowType)) {
                String key = rs.getString("platform_name");
                Double avg = getNullableDouble(rs, "price");
                if (key != null && !key.isBlank() && avg != null) {
                    languageAvgByLower.put(key.trim(), avg);
                }
            }
        }
        return new SubscriptionAvailabilitySnapshot(ownedPlatforms, grouped, genreAvgByLower, languageAvgByLower);
    }

    private static Double getNullableDouble(ResultSet rs, String column) throws SQLException {
        double value = rs.getDouble(column);
        return rs.wasNull() ? null : value;
    }
}
