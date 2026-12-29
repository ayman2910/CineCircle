package com.cinecircle.repository;

import com.cinecircle.model.CatalogMoodOptions;
import com.cinecircle.model.CatalogMoodOptions.MoodOption;
import com.cinecircle.model.ChallengeViewModels.ChallengeMetric;
import com.cinecircle.model.ChallengeViewModels.CriterionRow;
import com.cinecircle.model.ChallengeViewModels.RewatchPolicy;
import com.cinecircle.model.MediaItem;
import com.cinecircle.model.RecommendationCandidate;
import com.cinecircle.model.StreamingAvailability;
import com.cinecircle.model.UserTasteProfile;
import com.cinecircle.model.UserTasteProfile.GenreAffinity;
import com.cinecircle.model.UserTasteProfile.SignalAffinity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.SqlParameterValue;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.Array;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Read-only explicit SQL repository for Feature F03 ("What Should I Watch Tonight?").
 *
 * <p>Optimized for Neon PostgreSQL: quiz entry executes 2 lightweight RTTs, and results
 * execute at most 3 RTTs with inline pre-deduped streaming availability and F15 advisory tallies.
 */
@Repository
public class RecommendRepository {

    public record ActiveChallengeRule(
            long challengeId,
            String challengeTitle,
            CriterionRow criterion,
            Set<Long> poolMediaIds
    ) {}

    private static final String WEIGHTED_OVERALL_SQL =
            "ROUND((r.story_score * 0.30 + r.acting_score * 0.20 + r.visuals_score * 0.20 "
                    + "+ r.music_score * 0.15 + r.rewatch_score * 0.15)::numeric, 2)::double precision";

    private static final String AVAIL_ROW_SEP = "\u001E";
    private static final String AVAIL_FIELD_SEP = "\u001F";

    private static final RowMapper<RecommendationCandidate> CANDIDATE_ROW_MAPPER =
            (rs, rowNum) -> mapCandidate(rs);

    private static final ResultSetExtractor<CatalogMoodOptions> MOOD_OPTIONS_EXTRACTOR =
            RecommendRepository::extractCatalogMoodOptions;

    private final JdbcTemplate jdbcTemplate;

    public RecommendRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * Backward-compatible 4-arg candidate fetch delegating to the enriched single-CTE query.
     */
    public List<RecommendationCandidate> findUnwatchedCandidates(Long userId,
                                                                 String mediaType,
                                                                 Integer maxRuntime,
                                                                 boolean familySafeOnly) {
        return findUnwatchedCandidates(userId, mediaType, maxRuntime, familySafeOnly, false, null, null, false);
    }

    /**
     * Single-CTE candidate fetch excluding reviewed titles and tracked TV series, projecting all
     * enriched metadata, canonical F06 community stats, F15 advisory tallies, active watchlist
     * status, and pre-deduped streaming availability in 1 Neon round-trip.
     */
    public List<RecommendationCandidate> findUnwatchedCandidates(Long userId,
                                                                 String mediaType,
                                                                 Integer maxRuntime,
                                                                 boolean familySafeOnly,
                                                                 boolean finishedSeriesOnly,
                                                                 String language,
                                                                 String era,
                                                                 boolean onlyOwned) {
        if (jdbcTemplate == null) {
            return List.of();
        }
        List<Object> params = new ArrayList<>();
        SqlParameterValue uidParam = new SqlParameterValue(Types.BIGINT, userId);
        params.add(uidParam); // user_watched reviews
        params.add(uidParam); // user_watched episode_progress
        params.add(uidParam); // active_watchlist
        params.add(uidParam); // user_subs

        StringBuilder sql = new StringBuilder()
                .append("WITH latest_user_reviews AS (")
                .append("    SELECT DISTINCT ON (r.user_id, r.media_id) ")
                .append("        r.user_id, r.media_id, ").append(WEIGHTED_OVERALL_SQL).append(" AS overall_score ")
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
                .append("    SELECT DISTINCT r.media_id FROM reviews r WHERE r.user_id = ? ")
                .append("    UNION ")
                .append("    SELECT DISTINCT ep.series_media_id AS media_id FROM episode_progress ep WHERE ep.user_id = ?")
                .append("), ")
                .append("active_watchlist AS (")
                .append("    SELECT DISTINCT w.media_id ")
                .append("    FROM watchlist_items w ")
                .append("    WHERE w.user_id = ? AND w.is_archived = FALSE")
                .append("), ")
                .append("advisory_stats AS (")
                .append("    SELECT v.media_id, ")
                .append("        COUNT(*) FILTER (WHERE v.warning_category = 'FAMILY_SAFE' AND v.is_safe_vote = TRUE)::int AS family_safe_yes, ")
                .append("        COUNT(*) FILTER (WHERE v.warning_category = 'FAMILY_SAFE' AND v.is_safe_vote = FALSE)::int AS family_safe_no, ")
                .append("        COUNT(*) FILTER (WHERE v.warning_category = 'AWKWARD_SCENES' AND v.is_safe_vote = FALSE)::int AS awkward_warn, ")
                .append("        COUNT(*) FILTER (WHERE v.warning_category = 'AWKWARD_SCENES')::int AS awkward_total, ")
                .append("        COUNT(*) FILTER (WHERE v.warning_category = 'JUMP_SCARES' AND v.is_safe_vote = FALSE)::int AS jump_scares_warn, ")
                .append("        COUNT(*) FILTER (WHERE v.warning_category = 'JUMP_SCARES')::int AS jump_scares_total, ")
                .append("        COUNT(*) FILTER (WHERE v.warning_category = 'EXTREME_VIOLENCE' AND v.is_safe_vote = FALSE)::int AS violence_warn, ")
                .append("        COUNT(*) FILTER (WHERE v.warning_category = 'EXTREME_VIOLENCE')::int AS violence_total ")
                .append("    FROM content_advisory_votes v ")
                .append("    GROUP BY v.media_id")
                .append("), ")
                .append("user_subs AS (")
                .append("    SELECT DISTINCT LOWER(TRIM(platform_name)) AS norm_platform ")
                .append("    FROM user_subscriptions WHERE user_id = ?")
                .append("), ")
                .append("deduped_avail AS (")
                .append("    SELECT DISTINCT ON (sa.media_id, LOWER(TRIM(sa.platform_name)), UPPER(TRIM(sa.access_type))) ")
                .append("        sa.id, sa.media_id, TRIM(sa.platform_name) AS platform_name, ")
                .append("        UPPER(TRIM(sa.access_type)) AS access_type, sa.price, ")
                .append("        (us.norm_platform IS NOT NULL) AS owned_by_user ")
                .append("    FROM streaming_availability sa ")
                .append("    LEFT JOIN user_subs us ON us.norm_platform = LOWER(TRIM(sa.platform_name)) ")
                .append("    WHERE sa.platform_name IS NOT NULL AND TRIM(sa.platform_name) <> '' ")
                .append("      AND sa.access_type IS NOT NULL AND TRIM(sa.access_type) <> '' ")
                .append("    ORDER BY sa.media_id ASC, LOWER(TRIM(sa.platform_name)) ASC, ")
                .append("        UPPER(TRIM(sa.access_type)) ASC, sa.price ASC NULLS LAST, sa.id ASC")
                .append("), ")
                .append("avail_agg AS (")
                .append("    SELECT da.media_id, ")
                .append("        BOOL_OR(da.owned_by_user AND da.access_type IN ('SUBSCRIPTION', 'FREE')) AS has_owned_ready, ")
                .append("        STRING_AGG(")
                .append("            CONCAT_WS(CHR(31), da.id::text, da.platform_name, da.access_type, ")
                .append("                COALESCE(da.price::text, ''), CASE WHEN da.owned_by_user THEN '1' ELSE '0' END), ")
                .append("            CHR(30) ORDER BY ")
                .append("                CASE ")
                .append("                    WHEN da.owned_by_user AND da.access_type IN ('SUBSCRIPTION', 'FREE') THEN 1 ")
                .append("                    WHEN da.access_type = 'FREE' THEN 2 ")
                .append("                    WHEN da.owned_by_user AND da.access_type IN ('RENT', 'BUY') THEN 3 ")
                .append("                    WHEN da.access_type IN ('RENT', 'BUY') THEN 4 ")
                .append("                    WHEN da.access_type = 'SUBSCRIPTION' THEN 5 ")
                .append("                    ELSE 6 ")
                .append("                END ASC, da.price ASC NULLS LAST, LOWER(da.platform_name) ASC")
                .append("        ) AS avail_packed ")
                .append("    FROM deduped_avail da ")
                .append("    GROUP BY da.media_id")
                .append(") ")
                .append("SELECT m.id, m.tmdb_id, m.title, m.media_type, m.genre, m.country, ")
                .append("    m.release_year, m.runtime_minutes, m.vibe_tags, m.poster_path, ")
                .append("    m.overview, m.is_family_safe, m.original_language, m.director, ")
                .append("    m.release_date, m.tmdb_rating, m.tmdb_vote_count, m.popularity, ")
                .append("    m.top_cast, m.certification, m.keywords, m.tagline, m.trailer_key, ")
                .append("    m.collection_name, m.series_status, m.season_count, m.episode_count, ")
                .append("    cs.avg_overall, COALESCE(cs.reviewer_count, 0) AS reviewer_count, ")
                .append("    (aw.media_id IS NOT NULL) AS in_watchlist, ")
                .append("    COALESCE(adv.family_safe_yes, 0) AS family_safe_yes, ")
                .append("    COALESCE(adv.family_safe_no, 0) AS family_safe_no, ")
                .append("    COALESCE(adv.awkward_warn, 0) AS awkward_warn, ")
                .append("    COALESCE(adv.awkward_total, 0) AS awkward_total, ")
                .append("    COALESCE(adv.jump_scares_warn, 0) AS jump_scares_warn, ")
                .append("    COALESCE(adv.jump_scares_total, 0) AS jump_scares_total, ")
                .append("    COALESCE(adv.violence_warn, 0) AS violence_warn, ")
                .append("    COALESCE(adv.violence_total, 0) AS violence_total, ")
                .append("    aa.avail_packed ")
                .append("FROM media_items m ")
                .append("LEFT JOIN user_watched uw ON uw.media_id = m.id ")
                .append("LEFT JOIN community_stats cs ON cs.media_id = m.id ")
                .append("LEFT JOIN active_watchlist aw ON aw.media_id = m.id ")
                .append("LEFT JOIN advisory_stats adv ON adv.media_id = m.id ")
                .append("LEFT JOIN avail_agg aa ON aa.media_id = m.id ")
                .append("WHERE uw.media_id IS NULL");

        appendMediaTypeFilter(sql, mediaType, "m");

        if (maxRuntime != null && maxRuntime > 0) {
            sql.append(" AND m.runtime_minutes <= ?");
            params.add(maxRuntime);
        }
        if (familySafeOnly) {
            sql.append(" AND m.is_family_safe = TRUE");
        }
        if (finishedSeriesOnly) {
            sql.append(" AND UPPER(TRIM(COALESCE(m.series_status, ''))) IN ('ENDED', 'MINISERIES')");
        }
        if (language != null && !language.isBlank()) {
            sql.append(" AND LOWER(TRIM(COALESCE(m.original_language, ''))) = ?");
            params.add(language.trim().toLowerCase(Locale.ROOT));
        }
        if (era != null && !era.isBlank()) {
            String normEra = era.trim().toUpperCase(Locale.ROOT);
            if ("RECENT".equals(normEra)) {
                sql.append(" AND m.release_year >= 2020");
            } else if ("MODERN".equals(normEra)) {
                sql.append(" AND m.release_year BETWEEN 2000 AND 2019");
            } else if ("CLASSIC".equals(normEra)) {
                sql.append(" AND m.release_year <= 1999");
            }
        }
        if (onlyOwned) {
            sql.append(" AND COALESCE(aa.has_owned_ready, FALSE) = TRUE");
        }

        sql.append(" ORDER BY (cs.avg_overall IS NULL) ASC, cs.avg_overall DESC, ")
                .append("COALESCE(m.tmdb_rating, 0) DESC, m.title ASC");

        return jdbcTemplate.query(sql.toString(), CANDIDATE_ROW_MAPPER, params.toArray());
    }

    /**
     * Loads the user's deduplicated genre, language, director, and actor affinities plus owned
     * {@code user_subscriptions} in a single {@code UNION ALL} Neon round-trip.
     */
    public UserTasteProfile findUserTasteProfile(Long userId) {
        if (userId == null || jdbcTemplate == null) {
            return new UserTasteProfile(userId);
        }

        String sql = "WITH user_latest_reviews AS ("
                + "    SELECT DISTINCT ON (r.media_id) "
                + "        r.media_id, " + WEIGHTED_OVERALL_SQL + " AS overall_score "
                + "    FROM reviews r "
                + "    WHERE r.user_id = ? "
                + "    ORDER BY r.media_id, r.watched_date DESC, r.created_at DESC, r.id DESC"
                + "), "
                + "rated_media AS ("
                + "    SELECT ulr.media_id, ulr.overall_score, m.genre, m.original_language, m.director, m.top_cast "
                + "    FROM user_latest_reviews ulr "
                + "    JOIN media_items m ON m.id = ulr.media_id"
                + "), "
                + "genre_tokens AS ("
                + "    SELECT rm.media_id, rm.overall_score, TRIM(tok) AS label "
                + "    FROM rated_media rm "
                + "    CROSS JOIN LATERAL unnest(string_to_array(COALESCE(rm.genre, ''), ',')) AS tok "
                + "    WHERE TRIM(tok) <> ''"
                + "), "
                + "director_tokens AS ("
                + "    SELECT rm.media_id, rm.overall_score, TRIM(tok) AS label "
                + "    FROM rated_media rm "
                + "    CROSS JOIN LATERAL unnest(string_to_array(COALESCE(rm.director, ''), ',')) AS tok "
                + "    WHERE TRIM(tok) <> ''"
                + "), "
                + "actor_tokens AS ("
                + "    SELECT rm.media_id, rm.overall_score, TRIM(tok) AS label "
                + "    FROM rated_media rm "
                + "    CROSS JOIN LATERAL unnest(string_to_array(COALESCE(rm.top_cast, ''), ',')) AS tok "
                + "    WHERE TRIM(tok) <> ''"
                + ") "
                + "SELECT 'SUMMARY'::text AS row_type, NULL::text AS label, "
                + "    COUNT(*)::int AS item_count, AVG(overall_score)::double precision AS avg_score "
                + "FROM user_latest_reviews "
                + "UNION ALL "
                + "SELECT 'GENRE'::text AS row_type, MIN(gt.label)::text AS label, "
                + "    COUNT(DISTINCT gt.media_id)::int AS item_count, AVG(gt.overall_score)::double precision AS avg_score "
                + "FROM genre_tokens gt GROUP BY LOWER(gt.label) "
                + "UNION ALL "
                + "SELECT 'LANGUAGE'::text AS row_type, LOWER(TRIM(rm.original_language))::text AS label, "
                + "    COUNT(DISTINCT rm.media_id)::int AS item_count, AVG(rm.overall_score)::double precision AS avg_score "
                + "FROM rated_media rm "
                + "WHERE rm.original_language IS NOT NULL AND TRIM(rm.original_language) <> '' "
                + "GROUP BY LOWER(TRIM(rm.original_language)) "
                + "UNION ALL "
                + "SELECT 'DIRECTOR'::text AS row_type, MIN(dt.label)::text AS label, "
                + "    COUNT(DISTINCT dt.media_id)::int AS item_count, AVG(dt.overall_score)::double precision AS avg_score "
                + "FROM director_tokens dt GROUP BY LOWER(dt.label) "
                + "UNION ALL "
                + "SELECT 'ACTOR'::text AS row_type, MIN(at.label)::text AS label, "
                + "    COUNT(DISTINCT at.media_id)::int AS item_count, AVG(at.overall_score)::double precision AS avg_score "
                + "FROM actor_tokens at GROUP BY LOWER(at.label) "
                + "UNION ALL "
                + "SELECT 'SUBSCRIPTION'::text AS row_type, us.platform_name::text AS label, "
                + "    0::int AS item_count, NULL::double precision AS avg_score "
                + "FROM user_subscriptions us WHERE us.user_id = ? "
                + "ORDER BY row_type ASC, avg_score DESC NULLS LAST, item_count DESC, label ASC";

        ResultSetExtractor<UserTasteProfile> extractor = rs -> extractUserTasteProfile(rs, userId);
        UserTasteProfile profile = jdbcTemplate.query(sql, extractor, userId, userId);
        return profile != null ? profile : new UserTasteProfile(userId);
    }

    /**
     * Lightweight read-only query loading criteria for the user's active joined live-season F20
     * challenges so F03 can award active challenge synergy without running the Bingo solver.
     */
    public List<ActiveChallengeRule> findJoinedActiveChallengeCriteria(Long userId) {
        if (userId == null || jdbcTemplate == null) {
            return List.of();
        }
        String sql = "WITH challenge_pools AS ("
                + "    SELECT cpi.challenge_id, ARRAY_AGG(cpi.media_id) AS pool_ids "
                + "    FROM challenge_pool_items cpi "
                + "    GROUP BY cpi.challenge_id"
                + ") "
                + "SELECT wc.id AS challenge_id, wc.title AS challenge_title, "
                + "    wc.required_genre AS legacy_genre, wc.max_runtime_rule AS legacy_max_runtime, "
                + "    cc.id AS criterion_id, cc.position, cc.label, cc.metric, cc.genre, cc.country, "
                + "    cc.region, cc.original_language, cc.director, cc.media_type, "
                + "    cc.min_year, cc.max_year, cc.min_runtime, cc.max_runtime, cc.vibe_tag, "
                + "    COALESCE(cc.family_safe_only, FALSE) AS family_safe_only, "
                + "    COALESCE(cc.owned_platform_only, FALSE) AS owned_platform_only, "
                + "    COALESCE(cc.pool_only, FALSE) AS pool_only, "
                + "    cc.rewatch_policy, cc.min_review_chars, COALESCE(cc.required_count, 1) AS required_count, "
                + "    cp.pool_ids "
                + "FROM user_challenges uc "
                + "JOIN watch_challenges wc ON wc.id = uc.challenge_id "
                + "LEFT JOIN challenge_criteria cc ON cc.challenge_id = wc.id "
                + "LEFT JOIN challenge_pools cp ON cp.challenge_id = wc.id "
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
            Set<Long> poolIds = extractLongArraySet(rs.getArray("pool_ids"));
            return new ActiveChallengeRule(challengeId, challengeTitle, criterion, poolIds);
        }, userId);
    }

    public List<String> findUserSubscriptions(Long userId) {
        if (userId == null || jdbcTemplate == null) {
            return List.of();
        }
        String sql = "SELECT platform_name FROM user_subscriptions "
                + "WHERE user_id = ? ORDER BY LOWER(platform_name) ASC, platform_name ASC";
        return jdbcTemplate.query(sql, (rs, rowNum) -> rs.getString("platform_name"), userId);
    }

    /**
     * Bulk-fetches {@code streaming_availability} rows for {@code mediaIds} (retained for callers
     * and stubbed tests whose candidates are not inline-hydrated).
     */
    public Map<Long, List<StreamingAvailability>> findAvailabilityByMediaIds(Collection<Long> mediaIds,
                                                                             Long userId) {
        if (mediaIds == null || mediaIds.isEmpty() || jdbcTemplate == null) {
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
                + "    FROM user_subscriptions WHERE user_id = ?"
                + "), "
                + "deduped_availability AS ("
                + "    SELECT DISTINCT ON (sa.media_id, LOWER(TRIM(sa.platform_name)), UPPER(TRIM(sa.access_type))) "
                + "        sa.id, sa.media_id, TRIM(sa.platform_name) AS platform_name, "
                + "        UPPER(TRIM(sa.access_type)) AS access_type, sa.price "
                + "    FROM streaming_availability sa WHERE sa.media_id = ANY(?) "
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
                + "    END ASC, da.price ASC NULLS LAST, LOWER(da.platform_name) ASC, da.platform_name ASC";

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

    public Map<Long, List<StreamingAvailability>> findAvailabilityByMediaIds(Collection<Long> mediaIds) {
        return findAvailabilityByMediaIds(mediaIds, null);
    }

    public CatalogMoodOptions findCatalogMoodOptions() {
        return findCatalogMoodOptions("BOTH");
    }

    public CatalogMoodOptions findCatalogMoodOptions(String mediaType) {
        if (jdbcTemplate == null) {
            return new CatalogMoodOptions();
        }
        StringBuilder sql = new StringBuilder()
                .append("WITH filtered_media AS (")
                .append("    SELECT id, genre, vibe_tags FROM media_items m WHERE 1=1");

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
                .append("SELECT 'VIBE'::text AS option_type, MIN(vt.token)::text AS label, COUNT(DISTINCT vt.media_id)::int AS title_count ")
                .append("FROM vibe_tokens vt GROUP BY LOWER(vt.token) ")
                .append("UNION ALL ")
                .append("SELECT 'GENRE'::text AS option_type, MIN(gt.token)::text AS label, COUNT(DISTINCT gt.media_id)::int AS title_count ")
                .append("FROM genre_tokens gt GROUP BY LOWER(gt.token) ")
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
        long mediaId = rs.getLong("id");
        media.setId(mediaId);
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
        Date relDate = rs.getDate("release_date");
        if (relDate != null) {
            media.setReleaseDate(relDate.toLocalDate());
        }
        media.setTmdbRating(getNullableDouble(rs, "tmdb_rating"));
        media.setTmdbVoteCount((Integer) rs.getObject("tmdb_vote_count"));
        media.setPopularity(getNullableDouble(rs, "popularity"));
        media.setTopCast(rs.getString("top_cast"));
        media.setCertification(rs.getString("certification"));
        media.setKeywords(rs.getString("keywords"));
        media.setTagline(rs.getString("tagline"));
        media.setTrailerKey(rs.getString("trailer_key"));
        media.setCollectionName(rs.getString("collection_name"));
        media.setSeriesStatus(rs.getString("series_status"));
        media.setSeasonCount((Integer) rs.getObject("season_count"));
        media.setEpisodeCount((Integer) rs.getObject("episode_count"));

        RecommendationCandidate candidate = new RecommendationCandidate(
                media,
                getNullableDouble(rs, "avg_overall"),
                rs.getInt("reviewer_count"),
                rs.getBoolean("in_watchlist")
        );
        candidate.setFamilySafeYes(rs.getInt("family_safe_yes"));
        candidate.setFamilySafeNo(rs.getInt("family_safe_no"));
        candidate.setAwkwardWarn(rs.getInt("awkward_warn"));
        candidate.setAwkwardTotal(rs.getInt("awkward_total"));
        candidate.setJumpScaresWarn(rs.getInt("jump_scares_warn"));
        candidate.setJumpScaresTotal(rs.getInt("jump_scares_total"));
        candidate.setViolenceWarn(rs.getInt("violence_warn"));
        candidate.setViolenceTotal(rs.getInt("violence_total"));
        candidate.setAvailabilities(parsePackedAvailabilities(rs.getString("avail_packed"), mediaId));
        candidate.setAvailabilityHydrated(true);
        return candidate;
    }

    private static List<StreamingAvailability> parsePackedAvailabilities(String packed, long mediaId) {
        if (packed == null || packed.isEmpty()) {
            return new ArrayList<>();
        }
        List<StreamingAvailability> list = new ArrayList<>();
        for (String row : packed.split(AVAIL_ROW_SEP)) {
            if (row.isEmpty()) {
                continue;
            }
            String[] fields = row.split(AVAIL_FIELD_SEP, -1);
            if (fields.length < 5) {
                continue;
            }
            StreamingAvailability sa = new StreamingAvailability();
            try {
                sa.setId(Long.parseLong(fields[0]));
            } catch (NumberFormatException ignored) {
                sa.setId(null);
            }
            sa.setMediaId(mediaId);
            sa.setPlatformName(fields[1]);
            sa.setAccessType(fields[2]);
            if (!fields[3].isEmpty()) {
                try {
                    sa.setPrice(new BigDecimal(fields[3]));
                } catch (NumberFormatException ignored) {
                    sa.setPrice(null);
                }
            }
            sa.setOwnedByUser("1".equals(fields[4]));
            list.add(sa);
        }
        return list;
    }

    private static Set<Long> extractLongArraySet(Array sqlArray) throws SQLException {
        if (sqlArray == null) {
            return Collections.emptySet();
        }
        Object raw = sqlArray.getArray();
        if (!(raw instanceof Object[] arr) || arr.length == 0) {
            return Collections.emptySet();
        }
        Set<Long> ids = new HashSet<>(arr.length);
        for (Object item : arr) {
            if (item instanceof Number num) {
                ids.add(num.longValue());
            }
        }
        return ids;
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
            String label = rs.getString("label");
            Double avgScore = getNullableDouble(rs, "avg_score");
            int watchCount = rs.getInt("item_count");
            if ("SUMMARY".equals(rowType)) {
                profile.setTotalReviewedCount(watchCount);
                profile.setOverallAvgScore(avgScore);
            } else if ("GENRE".equals(rowType) && label != null && !label.isBlank() && avgScore != null) {
                profile.getGenreAffinities().add(new GenreAffinity(label, avgScore, watchCount));
            } else if ("LANGUAGE".equals(rowType) && label != null && !label.isBlank() && avgScore != null) {
                profile.getLanguageAffinities().add(new SignalAffinity(label, avgScore, watchCount));
            } else if ("DIRECTOR".equals(rowType) && label != null && !label.isBlank() && avgScore != null) {
                profile.getDirectorAffinities().add(new SignalAffinity(label, avgScore, watchCount));
            } else if ("ACTOR".equals(rowType) && label != null && !label.isBlank() && avgScore != null) {
                profile.getActorAffinities().add(new SignalAffinity(label, avgScore, watchCount));
            } else if ("SUBSCRIPTION".equals(rowType) && label != null && !label.isBlank()) {
                profile.getOwnedPlatforms().add(label);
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
