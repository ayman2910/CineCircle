package com.cinecircle.repository;

import com.cinecircle.model.ChallengeViewModels.CatalogCandidateRow;
import com.cinecircle.model.ChallengeViewModels.ChallengeBundle;
import com.cinecircle.model.ChallengeViewModels.ChallengeFormat;
import com.cinecircle.model.ChallengeViewModels.ChallengeMetric;
import com.cinecircle.model.ChallengeViewModels.ChallengeRow;
import com.cinecircle.model.ChallengeViewModels.ChallengeSyncPatch;
import com.cinecircle.model.ChallengeViewModels.CompletedSeriesRow;
import com.cinecircle.model.ChallengeViewModels.CriterionRow;
import com.cinecircle.model.ChallengeViewModels.CrossFeatureSignals;
import com.cinecircle.model.ChallengeViewModels.EarnedMilestoneRow;
import com.cinecircle.model.ChallengeViewModels.FinisherRow;
import com.cinecircle.model.ChallengeViewModels.MilestoneSyncPatch;
import com.cinecircle.model.ChallengeViewModels.PinnedBadgeRow;
import com.cinecircle.model.ChallengeViewModels.RewatchPolicy;
import com.cinecircle.model.ChallengeViewModels.TierLevel;
import com.cinecircle.model.ChallengeViewModels.UserChallengeRow;
import com.cinecircle.model.ChallengeViewModels.UserWatchLogRow;
import com.cinecircle.model.MediaItem;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Array;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Explicit SQL repository for F20 Seasonal Watch Challenges, Bingo, and Milestone Badges.
 * Designed for cloud Neon PostgreSQL: batched projections, zero loop queries, and UNNEST writes.
 */
@Repository
public class ChallengeRepository {

    private final JdbcTemplate jdbcTemplate;

    public ChallengeRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * Single-RTT query loading all published challenges, their normalized criteria, pool IDs,
     * the current user's membership row, and aggregated Circle participation counts.
     */
    public List<ChallengeBundle> loadChallengesBundle(long userId) {
        return queryChallengeBundles(userId, null);
    }

    public Optional<ChallengeBundle> loadSingleChallengeBundle(long challengeId, long userId) {
        return queryChallengeBundles(userId, challengeId).stream().findFirst();
    }

    private List<ChallengeBundle> queryChallengeBundles(long userId, Long filterChallengeId) {
        String sql = """
                WITH challenge_stats AS (
                    SELECT
                        uc.challenge_id,
                        COUNT(*) FILTER (WHERE uc.is_active = TRUE)::int AS joined_count,
                        COUNT(*) FILTER (WHERE uc.current_tier = 'GOLD' OR uc.badge_unlocked = TRUE)::int AS gold_count,
                        COUNT(*) FILTER (WHERE uc.current_tier IN ('BRONZE', 'SILVER', 'GOLD') OR uc.badge_unlocked = TRUE)::int AS earner_count
                    FROM user_challenges uc
                    GROUP BY uc.challenge_id
                )
                SELECT
                    c.id AS ch_id, c.title AS ch_title, c.description AS ch_desc,
                    c.required_genre AS ch_req_genre, c.max_runtime_rule AS ch_max_rt,
                    c.required_count AS ch_req_cnt, c.badge_name AS ch_badge_name,
                    c.challenge_format AS ch_format, c.season_label AS ch_season_label,
                    c.start_date AS ch_start_date, c.end_date AS ch_end_date,
                    c.tier_bronze AS ch_bronze, c.tier_silver AS ch_silver, c.tier_gold AS ch_gold,
                    c.badge_icon AS ch_icon, c.is_published AS ch_pub, c.source_challenge_id AS ch_src_id,
                    ARRAY(SELECT cpi.media_id FROM challenge_pool_items cpi WHERE cpi.challenge_id = c.id) AS pool_ids,
                    COALESCE(cs.joined_count, 0) AS stat_joined,
                    COALESCE(cs.gold_count, 0) AS stat_gold,
                    COALESCE(cs.earner_count, 0) AS stat_earners,
                    uc.user_id AS uc_user_id, uc.completed_count AS uc_comp_cnt,
                    uc.badge_unlocked AS uc_badge_unlocked, uc.is_active AS uc_active,
                    uc.joined_at AS uc_joined_at, uc.current_tier AS uc_tier,
                    uc.tier_earned_at AS uc_tier_at, uc.celebrated AS uc_celebrated,
                    uc.baseline_series_ids AS uc_baseline_csv,
                    cc.id AS cr_id, cc.position AS cr_pos, cc.label AS cr_label, cc.metric AS cr_metric,
                    cc.genre AS cr_genre, cc.country AS cr_country, cc.region AS cr_region,
                    cc.original_language AS cr_lang, cc.director AS cr_director,
                    cc.media_type AS cr_media_type, cc.min_year AS cr_min_year, cc.max_year AS cr_max_year,
                    cc.min_runtime AS cr_min_rt, cc.max_runtime AS cr_max_rt, cc.vibe_tag AS cr_vibe,
                    cc.family_safe_only AS cr_fam_safe, cc.owned_platform_only AS cr_owned_only,
                    cc.pool_only AS cr_pool_only, cc.rewatch_policy AS cr_rewatch_pol,
                    cc.min_review_chars AS cr_min_chars, cc.required_count AS cr_req_cnt
                FROM watch_challenges c
                LEFT JOIN challenge_stats cs ON cs.challenge_id = c.id
                LEFT JOIN user_challenges uc ON uc.challenge_id = c.id AND uc.user_id = ?
                LEFT JOIN challenge_criteria cc ON cc.challenge_id = c.id
                WHERE c.is_published = TRUE
                """
                + (filterChallengeId != null ? " AND c.id = ? " : "")
                + " ORDER BY COALESCE(c.start_date, DATE '2099-12-31') ASC, c.id ASC, cc.position ASC";

        Object[] args = filterChallengeId != null ? new Object[]{userId, filterChallengeId} : new Object[]{userId};

        return jdbcTemplate.query(sql, rs -> {
            Map<Long, ChallengeAcc> accMap = new LinkedHashMap<>();
            while (rs.next()) {
                long chId = rs.getLong("ch_id");
                ChallengeAcc acc = accMap.get(chId);
                if (acc == null) {
                    ChallengeRow ch = new ChallengeRow(
                            chId,
                            rs.getString("ch_title"),
                            rs.getString("ch_desc"),
                            rs.getString("ch_req_genre"),
                            (Integer) rs.getObject("ch_max_rt"),
                            rs.getInt("ch_req_cnt"),
                            rs.getString("ch_badge_name"),
                            ChallengeFormat.fromDb(rs.getString("ch_format")),
                            rs.getString("ch_season_label"),
                            toLocalDate(rs.getDate("ch_start_date")),
                            toLocalDate(rs.getDate("ch_end_date")),
                            (Integer) rs.getObject("ch_bronze"),
                            (Integer) rs.getObject("ch_silver"),
                            (Integer) rs.getObject("ch_gold"),
                            rs.getString("ch_icon"),
                            rs.getBoolean("ch_pub"),
                            (Long) rs.getObject("ch_src_id")
                    );
                    Set<Long> poolIds = extractLongSet(rs.getArray("pool_ids"));
                    UserChallengeRow uc = null;
                    if (rs.getObject("uc_user_id") != null) {
                        boolean legacyUnlocked = rs.getBoolean("uc_badge_unlocked");
                        uc = new UserChallengeRow(
                                rs.getLong("uc_user_id"),
                                chId,
                                rs.getInt("uc_comp_cnt"),
                                legacyUnlocked,
                                rs.getBoolean("uc_active"),
                                toLocalDateTime(rs.getTimestamp("uc_joined_at")),
                                TierLevel.fromDb(rs.getString("uc_tier"), legacyUnlocked),
                                toLocalDateTime(rs.getTimestamp("uc_tier_at")),
                                rs.getBoolean("uc_celebrated"),
                                parseCsvIds(rs.getString("uc_baseline_csv"))
                        );
                    }
                    acc = new ChallengeAcc(
                            ch,
                            new ArrayList<>(),
                            poolIds,
                            uc,
                            rs.getInt("stat_joined"),
                            rs.getInt("stat_gold"),
                            rs.getInt("stat_earners")
                    );
                    accMap.put(chId, acc);
                }

                if (rs.getObject("cr_id") != null) {
                    acc.criteria.add(new CriterionRow(
                            rs.getLong("cr_id"),
                            chId,
                            rs.getInt("cr_pos"),
                            rs.getString("cr_label"),
                            ChallengeMetric.fromDb(rs.getString("cr_metric")),
                            rs.getString("cr_genre"),
                            rs.getString("cr_country"),
                            rs.getString("cr_region"),
                            rs.getString("cr_lang"),
                            rs.getString("cr_director"),
                            rs.getString("cr_media_type"),
                            (Integer) rs.getObject("cr_min_year"),
                            (Integer) rs.getObject("cr_max_year"),
                            (Integer) rs.getObject("cr_min_rt"),
                            (Integer) rs.getObject("cr_max_rt"),
                            rs.getString("cr_vibe"),
                            rs.getBoolean("cr_fam_safe"),
                            rs.getBoolean("cr_owned_only"),
                            rs.getBoolean("cr_pool_only"),
                            RewatchPolicy.fromDb(rs.getString("cr_rewatch_pol")),
                            (Integer) rs.getObject("cr_min_chars"),
                            rs.getInt("cr_req_cnt")
                    ));
                }
            }

            List<ChallengeBundle> result = new ArrayList<>(accMap.size());
            for (ChallengeAcc acc : accMap.values()) {
                result.add(new ChallengeBundle(
                        acc.challenge,
                        acc.criteria,
                        acc.poolIds,
                        acc.membership,
                        acc.joinedCount,
                        acc.goldCount,
                        acc.earnerCount
                ));
            }
            return result;
        }, args);
    }

    /**
     * Single-RTT query loading a user's watch logs joined with media_items, owned-plan readiness,
     * and whether the title was queued on their watchlist prior to logging the review.
     */
    public List<UserWatchLogRow> findUserWatchLogsWithSignals(long userId) {
        String sql = """
                SELECT
                    r.id AS review_id,
                    r.watched_date,
                    r.created_at,
                    r.is_rewatch,
                    LENGTH(TRIM(COALESCE(r.review_text, ''))) AS review_chars,
                    ROUND((r.story_score * 0.30 + r.acting_score * 0.20 + r.visuals_score * 0.20
                         + r.music_score * 0.15 + r.rewatch_score * 0.15)::numeric, 2)::double precision AS canonical_score,
                    m.id AS m_id, m.tmdb_id, m.title, m.media_type, m.genre, m.country,
                    m.release_year, m.runtime_minutes, m.vibe_tags, m.poster_path, m.overview,
                    m.is_family_safe, m.original_language, m.director,
                    m.tmdb_rating, m.tmdb_vote_count, m.trailer_key,
                    EXISTS (
                        SELECT 1
                        FROM streaming_availability sa
                        JOIN user_subscriptions us
                          ON us.user_id = r.user_id
                         AND LOWER(TRIM(us.platform_name)) = LOWER(TRIM(sa.platform_name))
                        WHERE sa.media_id = m.id
                          AND UPPER(TRIM(sa.access_type)) IN ('SUBSCRIPTION', 'FREE')
                    ) AS on_owned_plan,
                    EXISTS (
                        SELECT 1
                        FROM watchlist_items wi
                        WHERE wi.user_id = r.user_id
                          AND wi.media_id = m.id
                          AND (wi.added_at IS NULL OR r.created_at IS NULL OR wi.added_at <= r.created_at)
                    ) AS was_on_watchlist
                FROM reviews r
                JOIN media_items m ON m.id = r.media_id
                WHERE r.user_id = ?
                ORDER BY r.watched_date ASC, r.created_at ASC, r.id ASC
                """;

        return jdbcTemplate.query(sql, (rs, rowNum) -> new UserWatchLogRow(
                rs.getLong("review_id"),
                mapMediaColumns(rs),
                toLocalDate(rs.getDate("watched_date")),
                toLocalDateTime(rs.getTimestamp("created_at")),
                rs.getBoolean("is_rewatch"),
                rs.getInt("review_chars"),
                rs.getDouble("canonical_score"),
                rs.getBoolean("on_owned_plan"),
                rs.getBoolean("was_on_watchlist")
        ), userId);
    }

    /**
     * Single-RTT tagged UNION ALL query returning cross-feature signals (F07 completed series + episode minutes,
     * F16 discussion posts, F15 advisory ballots, F05 completed franchises, earned milestones, and pinned badges).
     */
    public CrossFeatureSignals findUserCrossFeatureSignals(long userId) {
        String sql = """
                SELECT
                    'COUNTS'::text AS row_kind,
                    0::bigint AS id_val,
                    COALESCE((
                        SELECT SUM(e.runtime_minutes)::int
                        FROM episode_progress ep
                        JOIN episodes e ON e.series_media_id = ep.series_media_id AND e.season_number > 0
                        WHERE ep.user_id = ?
                          AND (
                              UPPER(ep.watch_status) = 'COMPLETED'
                              OR e.season_number < ep.highest_season
                              OR (e.season_number = ep.highest_season AND e.episode_number <= ep.highest_episode)
                          )
                    ), 0) AS int_a,
                    (SELECT COUNT(*)::int FROM discussion_posts dp WHERE dp.author_id = ?) AS int_b,
                    (SELECT COUNT(DISTINCT cav.media_id)::int FROM content_advisory_votes cav WHERE cav.user_id = ?) AS int_c,
                    (SELECT COUNT(*)::int FROM (
                        SELECT fg.id
                        FROM franchise_guides fg
                        JOIN franchise_guide_items fgi ON fgi.franchise_id = fg.id
                        LEFT JOIN (SELECT DISTINCT media_id FROM reviews WHERE user_id = ?) ur ON ur.media_id = fgi.media_id
                        GROUP BY fg.id
                        HAVING COUNT(fgi.id) > 0 AND COUNT(fgi.id) = COUNT(ur.media_id)
                    ) cf) AS int_d,
                    (SELECT COUNT(DISTINCT r.user_id)::int FROM reviews r) AS int_e,
                    NULL::text AS str_a, NULL::text AS str_b, NULL::text AS str_c,
                    NULL::text AS str_d, NULL::text AS str_e,
                    FALSE AS bool_val, NULL::timestamp AS ts_val
                UNION ALL
                SELECT
                    'SERIES'::text,
                    ep.series_media_id,
                    0, 0, 0, 0, 0,
                    m.title, m.poster_path, m.genre, m.country, m.original_language,
                    FALSE, ep.completed_at
                FROM episode_progress ep
                JOIN media_items m ON m.id = ep.series_media_id
                WHERE ep.user_id = ? AND UPPER(ep.watch_status) = 'COMPLETED'
                UNION ALL
                SELECT
                    'MILESTONE'::text,
                    0::bigint,
                    0, 0, 0, 0, 0,
                    um.milestone_code, um.detail_note, NULL, NULL, NULL,
                    um.celebrated, um.earned_at
                FROM user_milestones um
                WHERE um.user_id = ?
                UNION ALL
                SELECT
                    'PIN'::text,
                    0::bigint,
                    ubp.slot::int, 0, 0, 0, 0,
                    ubp.badge_key, NULL, NULL, NULL, NULL,
                    FALSE, ubp.pinned_at
                FROM user_badge_pins ubp
                WHERE ubp.user_id = ?
                """;

        return jdbcTemplate.query(sql, rs -> {
            int epMinutes = 0;
            int postCount = 0;
            int advisoryCount = 0;
            int franchiseCount = 0;
            int activeWatchers = 0;
            List<CompletedSeriesRow> completedSeries = new ArrayList<>();
            List<EarnedMilestoneRow> earnedMilestones = new ArrayList<>();
            List<PinnedBadgeRow> pinnedBadges = new ArrayList<>();

            while (rs.next()) {
                String kind = rs.getString("row_kind");
                switch (kind) {
                    case "COUNTS" -> {
                        epMinutes = rs.getInt("int_a");
                        postCount = rs.getInt("int_b");
                        advisoryCount = rs.getInt("int_c");
                        franchiseCount = rs.getInt("int_d");
                        activeWatchers = rs.getInt("int_e");
                    }
                    case "SERIES" -> completedSeries.add(new CompletedSeriesRow(
                            rs.getLong("id_val"),
                            rs.getString("str_a"),
                            rs.getString("str_b"),
                            rs.getString("str_c"),
                            rs.getString("str_d"),
                            rs.getString("str_e"),
                            toLocalDateTime(rs.getTimestamp("ts_val"))
                    ));
                    case "MILESTONE" -> earnedMilestones.add(new EarnedMilestoneRow(
                            rs.getString("str_a"),
                            toLocalDateTime(rs.getTimestamp("ts_val")),
                            rs.getBoolean("bool_val"),
                            rs.getString("str_b")
                    ));
                    case "PIN" -> pinnedBadges.add(new PinnedBadgeRow(
                            rs.getInt("int_a"),
                            rs.getString("str_a")
                    ));
                }
            }
            return new CrossFeatureSignals(
                    completedSeries,
                    epMinutes,
                    postCount,
                    advisoryCount,
                    franchiseCount,
                    earnedMilestones,
                    pinnedBadges,
                    activeWatchers
            );
        }, userId, userId, userId, userId, userId, userId, userId);
    }

    /**
     * Single-RTT candidate fetch for Help-Me-Finish recommendations and live catalog feasibility count.
     */
    public List<CatalogCandidateRow> findUnwatchedCatalogCandidates(long userId) {
        String sql = """
                WITH latest_circle_reviews AS (
                    SELECT DISTINCT ON (r.user_id, r.media_id)
                        r.media_id,
                        ROUND((r.story_score * 0.30 + r.acting_score * 0.20 + r.visuals_score * 0.20
                             + r.music_score * 0.15 + r.rewatch_score * 0.15)::numeric, 2)::double precision AS score
                    FROM reviews r
                    ORDER BY r.user_id, r.media_id, r.watched_date DESC, r.created_at DESC, r.id DESC
                ),
                circle_rollup AS (
                    SELECT
                        media_id,
                        AVG(score)::double precision AS avg_score,
                        COUNT(*)::int AS rating_count
                    FROM latest_circle_reviews
                    GROUP BY media_id
                )
                SELECT
                    m.id AS m_id, m.tmdb_id, m.title, m.media_type, m.genre, m.country,
                    m.release_year, m.runtime_minutes, m.vibe_tags, m.poster_path, m.overview,
                    m.is_family_safe, m.original_language, m.director,
                    m.tmdb_rating, m.tmdb_vote_count, m.trailer_key,
                    EXISTS (
                        SELECT 1
                        FROM streaming_availability sa
                        JOIN user_subscriptions us
                          ON us.user_id = ?
                         AND LOWER(TRIM(us.platform_name)) = LOWER(TRIM(sa.platform_name))
                        WHERE sa.media_id = m.id
                          AND UPPER(TRIM(sa.access_type)) IN ('SUBSCRIPTION', 'FREE')
                    ) AS on_owned_plan,
                    EXISTS (
                        SELECT 1
                        FROM watchlist_items wi
                        WHERE wi.user_id = ?
                          AND wi.media_id = m.id
                          AND wi.is_archived = FALSE
                    ) AS in_watchlist,
                    cr.avg_score AS circle_avg,
                    COALESCE(cr.rating_count, 0) AS circle_cnt
                FROM media_items m
                LEFT JOIN circle_rollup cr ON cr.media_id = m.id
                WHERE NOT EXISTS (
                    SELECT 1 FROM reviews r WHERE r.user_id = ? AND r.media_id = m.id
                )
                  AND NOT EXISTS (
                    SELECT 1 FROM episode_progress ep
                    WHERE ep.user_id = ? AND ep.series_media_id = m.id AND UPPER(ep.watch_status) = 'COMPLETED'
                )
                ORDER BY m.id ASC
                """;

        return jdbcTemplate.query(sql, (rs, rowNum) -> {
            Double avg = rs.getObject("circle_avg") != null ? rs.getDouble("circle_avg") : null;
            return new CatalogCandidateRow(
                    mapMediaColumns(rs),
                    rs.getBoolean("on_owned_plan"),
                    rs.getBoolean("in_watchlist"),
                    avg,
                    rs.getInt("circle_cnt")
            );
        }, userId, userId, userId, userId);
    }

    public List<FinisherRow> findRecentFinishers(long challengeId, int limit) {
        String sql = """
                SELECT
                    u.id AS user_id,
                    u.name AS user_name,
                    uc.current_tier,
                    uc.badge_unlocked,
                    uc.tier_earned_at,
                    uc.completed_count
                FROM user_challenges uc
                JOIN users u ON u.id = uc.user_id
                WHERE uc.challenge_id = ?
                  AND (uc.current_tier IN ('BRONZE', 'SILVER', 'GOLD') OR uc.badge_unlocked = TRUE)
                ORDER BY
                    CASE uc.current_tier WHEN 'GOLD' THEN 3 WHEN 'SILVER' THEN 2 WHEN 'BRONZE' THEN 1 ELSE 0 END DESC,
                    uc.tier_earned_at DESC NULLS LAST,
                    u.name ASC
                LIMIT ?
                """;
        return jdbcTemplate.query(sql, (rs, rowNum) -> new FinisherRow(
                rs.getLong("user_id"),
                rs.getString("user_name"),
                TierLevel.fromDb(rs.getString("current_tier"), rs.getBoolean("badge_unlocked")),
                toLocalDateTime(rs.getTimestamp("tier_earned_at")),
                rs.getInt("completed_count")
        ), challengeId, Math.max(1, limit));
    }

    public Map<String, Integer> findGlobalMilestoneEarnCounts() {
        String sql = "SELECT milestone_code, COUNT(*)::int AS cnt FROM user_milestones GROUP BY milestone_code";
        return jdbcTemplate.query(sql, rs -> {
            Map<String, Integer> counts = new HashMap<>();
            while (rs.next()) {
                counts.put(rs.getString("milestone_code"), rs.getInt("cnt"));
            }
            return counts;
        });
    }

    /**
     * Single-RTT UNNEST update syncing dirty user_challenges rows while enforcing monotonic tier permanence.
     */
    public void batchSyncUserChallengeProgress(long userId, List<ChallengeSyncPatch> patches) {
        if (patches == null || patches.isEmpty()) {
            return;
        }
        int n = patches.size();
        Long[] challengeIds = new Long[n];
        Integer[] counts = new Integer[n];
        Boolean[] badgeUnlocked = new Boolean[n];
        String[] tiers = new String[n];
        Timestamp[] earnedAts = new Timestamp[n];
        Boolean[] celebrated = new Boolean[n];

        for (int i = 0; i < n; i++) {
            ChallengeSyncPatch p = patches.get(i);
            challengeIds[i] = p.challengeId();
            counts[i] = p.completedCount();
            badgeUnlocked[i] = p.badgeUnlocked();
            tiers[i] = p.currentTierDb();
            earnedAts[i] = p.tierEarnedAt() != null ? Timestamp.valueOf(p.tierEarnedAt()) : null;
            celebrated[i] = p.celebrated();
        }

        String sql = """
                UPDATE user_challenges uc
                SET completed_count = u.comp_cnt,
                    badge_unlocked  = (uc.badge_unlocked OR u.b_unlocked),
                    current_tier    = u.tier_val,
                    tier_earned_at  = u.earned_at,
                    celebrated      = u.is_celeb
                FROM UNNEST(?::bigint[], ?::int[], ?::boolean[], ?::varchar[], ?::timestamp[], ?::boolean[])
                     AS u(ch_id, comp_cnt, b_unlocked, tier_val, earned_at, is_celeb)
                WHERE uc.user_id = ? AND uc.challenge_id = u.ch_id
                """;

        jdbcTemplate.update(sql, ps -> {
            var con = ps.getConnection();
            ps.setArray(1, con.createArrayOf("bigint", challengeIds));
            ps.setArray(2, con.createArrayOf("integer", counts));
            ps.setArray(3, con.createArrayOf("boolean", badgeUnlocked));
            ps.setArray(4, con.createArrayOf("varchar", tiers));
            ps.setArray(5, con.createArrayOf("timestamp", earnedAts));
            ps.setArray(6, con.createArrayOf("boolean", celebrated));
            ps.setLong(7, userId);
        });
    }

    public void batchUpsertUserMilestones(long userId, List<MilestoneSyncPatch> patches) {
        if (patches == null || patches.isEmpty()) {
            return;
        }
        int n = patches.size();
        String[] codes = new String[n];
        Timestamp[] earnedAts = new Timestamp[n];
        Boolean[] celebrated = new Boolean[n];
        String[] notes = new String[n];

        for (int i = 0; i < n; i++) {
            MilestoneSyncPatch p = patches.get(i);
            codes[i] = p.code();
            earnedAts[i] = Timestamp.valueOf(p.earnedAt());
            celebrated[i] = p.celebrated();
            notes[i] = p.detailNote();
        }

        String sql = """
                INSERT INTO user_milestones (user_id, milestone_code, earned_at, celebrated, detail_note)
                SELECT ?, u.code, u.earned_at, u.is_celeb, u.note
                FROM UNNEST(?::varchar[], ?::timestamp[], ?::boolean[], ?::varchar[])
                     AS u(code, earned_at, is_celeb, note)
                ON CONFLICT (user_id, milestone_code) DO UPDATE SET
                    detail_note = COALESCE(EXCLUDED.detail_note, user_milestones.detail_note)
                """;

        jdbcTemplate.update(sql, ps -> {
            var con = ps.getConnection();
            ps.setLong(1, userId);
            ps.setArray(2, con.createArrayOf("varchar", codes));
            ps.setArray(3, con.createArrayOf("timestamp", earnedAts));
            ps.setArray(4, con.createArrayOf("boolean", celebrated));
            ps.setArray(5, con.createArrayOf("varchar", notes));
        });
    }

    public int joinChallenge(long userId, long challengeId) {
        String sql = """
                INSERT INTO user_challenges (
                    user_id, challenge_id, completed_count, badge_unlocked, is_active,
                    joined_at, celebrated, baseline_series_ids
                )
                SELECT
                    ?, wc.id, 0, FALSE, TRUE, CURRENT_TIMESTAMP, TRUE,
                    COALESCE((
                        SELECT STRING_AGG(ep.series_media_id::text, ',' ORDER BY ep.series_media_id)
                        FROM episode_progress ep
                        WHERE ep.user_id = ? AND UPPER(ep.watch_status) = 'COMPLETED' AND ep.completed_at IS NULL
                    ), '')
                FROM watch_challenges wc
                WHERE wc.id = ? AND wc.is_published = TRUE
                ON CONFLICT (user_id, challenge_id) DO UPDATE SET
                    is_active = TRUE
                """;
        return jdbcTemplate.update(sql, userId, userId, challengeId);
    }

    public int softLeaveChallenge(long userId, long challengeId) {
        return jdbcTemplate.update(
                "UPDATE user_challenges SET is_active = FALSE WHERE user_id = ? AND challenge_id = ?",
                userId, challengeId
        );
    }

    @Transactional
    public void markAllUnlocksCelebrated(long userId) {
        jdbcTemplate.update(
                "UPDATE user_challenges SET celebrated = TRUE WHERE user_id = ? AND celebrated = FALSE",
                userId
        );
        jdbcTemplate.update(
                "UPDATE user_milestones SET celebrated = TRUE WHERE user_id = ? AND celebrated = FALSE",
                userId
        );
    }

    @Transactional
    public void pinBadgeToShowcase(long userId, int slot, String badgeKey) {
        jdbcTemplate.update(
                "DELETE FROM user_badge_pins WHERE user_id = ? AND badge_key = ?",
                userId, badgeKey
        );
        jdbcTemplate.update("""
                INSERT INTO user_badge_pins (user_id, slot, badge_key, pinned_at)
                VALUES (?, ?, ?, CURRENT_TIMESTAMP)
                ON CONFLICT (user_id, slot) DO UPDATE SET
                    badge_key = EXCLUDED.badge_key,
                    pinned_at = CURRENT_TIMESTAMP
                """,
                userId, slot, badgeKey
        );
    }

    public void unpinBadgeSlot(long userId, int slot) {
        jdbcTemplate.update(
                "DELETE FROM user_badge_pins WHERE user_id = ? AND slot = ?",
                userId, slot
        );
    }

    @Transactional
    public Optional<Long> duplicateChallengeForSeason(long sourceChallengeId,
                                                      String newTitle,
                                                      String seasonLabel,
                                                      LocalDate startDate,
                                                      LocalDate endDate,
                                                      long creatorId) {
        String insertChallengeSql = """
                INSERT INTO watch_challenges (
                    title, description, required_genre, max_runtime_rule, required_count,
                    badge_name, challenge_format, season_label, start_date, end_date,
                    tier_bronze, tier_silver, tier_gold, badge_icon, is_published,
                    source_challenge_id, created_by
                )
                SELECT
                    ?, src.description, src.required_genre, src.max_runtime_rule, src.required_count,
                    src.badge_name, src.challenge_format, ?, ?, ?,
                    src.tier_bronze, src.tier_silver, src.tier_gold, src.badge_icon, TRUE,
                    src.id, ?
                FROM watch_challenges src
                WHERE src.id = ?
                RETURNING id
                """;

        List<Long> ids = jdbcTemplate.query(
                insertChallengeSql,
                (rs, rowNum) -> rs.getLong("id"),
                newTitle,
                seasonLabel,
                Date.valueOf(startDate),
                Date.valueOf(endDate),
                creatorId,
                sourceChallengeId
        );
        if (ids.isEmpty()) {
            return Optional.empty();
        }
        long newId = ids.get(0);

        jdbcTemplate.update("""
                INSERT INTO challenge_criteria (
                    challenge_id, position, label, metric, genre, country, region,
                    original_language, director, media_type, min_year, max_year,
                    min_runtime, max_runtime, vibe_tag, family_safe_only,
                    owned_platform_only, pool_only, rewatch_policy, min_review_chars, required_count
                )
                SELECT
                    ?, position, label, metric, genre, country, region,
                    original_language, director, media_type, min_year, max_year,
                    min_runtime, max_runtime, vibe_tag, family_safe_only,
                    owned_platform_only, pool_only, rewatch_policy, min_review_chars, required_count
                FROM challenge_criteria
                WHERE challenge_id = ?
                ORDER BY position ASC
                """, newId, sourceChallengeId);

        jdbcTemplate.update("""
                INSERT INTO challenge_pool_items (challenge_id, media_id)
                SELECT ?, media_id
                FROM challenge_pool_items
                WHERE challenge_id = ?
                ON CONFLICT DO NOTHING
                """, newId, sourceChallengeId);

        return Optional.of(newId);
    }

    public Set<String> findUserEarnedBadgeKeys(long userId) {
        String sql = """
                SELECT 'CHALLENGE:' || challenge_id::text AS bkey
                FROM user_challenges
                WHERE user_id = ? AND (current_tier IN ('BRONZE', 'SILVER', 'GOLD') OR badge_unlocked = TRUE)
                UNION ALL
                SELECT 'MILESTONE:' || milestone_code AS bkey
                FROM user_milestones
                WHERE user_id = ?
                """;
        return new LinkedHashSet<>(jdbcTemplate.query(sql, (rs, rowNum) -> rs.getString("bkey"), userId, userId));
    }

    private static MediaItem mapMediaColumns(ResultSet rs) throws SQLException {
        MediaItem m = new MediaItem();
        m.setId(rs.getLong("m_id"));
        m.setTmdbId(rs.getString("tmdb_id"));
        m.setTitle(rs.getString("title"));
        m.setMediaType(rs.getString("media_type"));
        m.setGenre(rs.getString("genre"));
        m.setCountry(rs.getString("country"));
        m.setReleaseYear((Integer) rs.getObject("release_year"));
        m.setRuntimeMinutes(rs.getInt("runtime_minutes"));
        m.setVibeTags(rs.getString("vibe_tags"));
        m.setPosterPath(rs.getString("poster_path"));
        m.setOverview(rs.getString("overview"));
        m.setFamilySafe(rs.getBoolean("is_family_safe"));
        m.setOriginalLanguage(rs.getString("original_language"));
        m.setDirector(rs.getString("director"));
        Object tmdbRatingObj = rs.getObject("tmdb_rating");
        m.setTmdbRating(tmdbRatingObj instanceof Number num ? num.doubleValue() : null);
        Object tmdbVotesObj = rs.getObject("tmdb_vote_count");
        m.setTmdbVoteCount(tmdbVotesObj instanceof Number num ? num.intValue() : null);
        m.setTrailerKey(rs.getString("trailer_key"));
        return m;
    }

    private static LocalDate toLocalDate(Date d) {
        return d != null ? d.toLocalDate() : null;
    }

    private static LocalDateTime toLocalDateTime(Timestamp ts) {
        return ts != null ? ts.toLocalDateTime() : null;
    }

    private static Set<Long> extractLongSet(Array sqlArray) throws SQLException {
        if (sqlArray == null) {
            return Collections.emptySet();
        }
        try {
            Object raw = sqlArray.getArray();
            if (!(raw instanceof Object[] arr) || arr.length == 0) {
                return Collections.emptySet();
            }
            Set<Long> ids = new LinkedHashSet<>(arr.length);
            for (Object item : arr) {
                if (item instanceof Number num) {
                    ids.add(num.longValue());
                }
            }
            return ids;
        } finally {
            sqlArray.free();
        }
    }

    private static Set<Long> parseCsvIds(String csv) {
        if (csv == null || csv.isBlank()) {
            return Collections.emptySet();
        }
        Set<Long> ids = new LinkedHashSet<>();
        for (String token : csv.split(",")) {
            String t = token.trim();
            if (!t.isEmpty()) {
                try {
                    ids.add(Long.parseLong(t));
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return ids;
    }

    private record ChallengeAcc(
            ChallengeRow challenge,
            List<CriterionRow> criteria,
            Set<Long> poolIds,
            UserChallengeRow membership,
            int joinedCount,
            int goldCount,
            int earnerCount
    ) {}
}
