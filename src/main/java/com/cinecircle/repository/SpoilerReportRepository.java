package com.cinecircle.repository;

import com.cinecircle.model.ModerationViewModels.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Explicit PostgreSQL {@link JdbcTemplate} repository for Feature F17
 * (Community Spoiler Shield &amp; Trust Center).
 *
 * <p>Reads enriched {@code media_items} columns directly (bypassing locked
 * {@code MediaItemRepository}), performs atomic concurrency-safe report tallying,
 * and keeps Neon Cloud RTTs to 2 queries per page.
 */
@Repository
public class SpoilerReportRepository {

    public record MemberRawSnapshot(
            int helpfulReportsCount,
            int pendingTriageCount,
            List<RawOwnFlaggedRow> flaggedOwn,
            List<RawSubmittedReportRow> submittedReports,
            List<RawTrustEventRow> trustEvents,
            List<SpoilerMediaMeta> highAlertMedia
    ) {
    }

    public record RawOwnFlaggedRow(
            TargetType targetType,
            long targetId,
            long mediaId,
            String mediaTitle,
            String mediaType,
            Long episodeId,
            int checkpointSeason,
            int checkpointEpisode,
            String contentText,
            ModerationStatus status,
            int reportCount,
            Integer suggestedSeason,
            Integer suggestedEpisode
    ) {
    }

    public record RawSubmittedReportRow(
            long reportId,
            TargetType targetType,
            long targetId,
            long mediaId,
            String mediaTitle,
            Long episodeId,
            ReasonCategory reasonCategory,
            String resolutionStatus,
            ResolutionAction resolutionAction,
            LocalDateTime createdAt
    ) {
    }

    public record RawTrustEventRow(
            long id,
            int delta,
            int resultingScore,
            String eventType,
            String summary,
            Long relatedMediaId,
            String mediaTitle,
            LocalDateTime createdAt
    ) {
    }

    public record ModeratorRawCaseRow(
            TargetType targetType,
            long targetId,
            long mediaId,
            String mediaTitle,
            String mediaType,
            String posterPath,
            Long episodeId,
            int checkpointSeason,
            int checkpointEpisode,
            boolean containsSpoilers,
            long authorId,
            String authorName,
            int authorTrustScore,
            String contentText,
            String archivedSpoilerText,
            int reportCount,
            double reportWeightSum,
            boolean quarantined,
            ModerationStatus status,
            int riskScore,
            String riskClues,
            LocalDateTime createdAt,
            LocalDateTime moderatedAt,
            String moderatorName,
            SpoilerMediaMeta mediaMeta
    ) {
    }

    public record ModeratorRawSnapshot(
            int needsTriageCount,
            int quarantinedCount,
            int preShieldedCount,
            List<ModeratorRawCaseRow> cases,
            Map<String, List<PendingReporterRow>> reportsByTargetKey,
            List<SpoilerMediaMeta> highAlertMedia,
            List<SpoilerMediaMeta> pinCandidates
    ) {
    }

    private final JdbcTemplate jdbcTemplate;

    public SpoilerReportRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public Optional<SpoilerMediaMeta> findSpoilerMediaMeta(long mediaId) {
        String sql = """
                SELECT id, title, media_type, release_year, release_date, last_air_date,
                       top_characters, keywords, series_status, spoiler_alert_mode,
                       spoiler_alert_until, poster_path, popularity
                FROM media_items
                WHERE id = ?
                """;
        List<SpoilerMediaMeta> rows = jdbcTemplate.query(sql, (rs, rn) -> mapMediaMeta(rs, ""), mediaId);
        return rows.stream().findFirst();
    }

    public Optional<TargetSnapshot> findTargetSnapshot(TargetType type, long targetId) {
        return queryTargetSnapshot(type, targetId, false);
    }

    @Transactional
    public ReportWriteResult recordReportAtomically(TargetType type,
                                                    long targetId,
                                                    long reporterId,
                                                    ReasonCategory reasonCategory,
                                                    Integer suggestedSeason,
                                                    Integer suggestedEpisode,
                                                    double reportWeight,
                                                    double quarantineThreshold,
                                                    int computedRiskScore,
                                                    String computedRiskClues) {
        Optional<TargetSnapshot> snapOpt = queryTargetSnapshot(type, targetId, true);
        if (snapOpt.isEmpty()) {
            return new ReportWriteResult(false, "Target post or review was not found.", 0L, 0, 0.0, false);
        }
        TargetSnapshot snap = snapOpt.get();
        if (snap.authorId() == reporterId) {
            return new ReportWriteResult(false, "You cannot report your own post or review.", 0L, snap.reportCount(), snap.reportWeightSum(), false);
        }
        if (snap.moderationStatus() == ModerationStatus.MOD_HIDDEN || snap.moderationStatus() == ModerationStatus.MOD_REDACTED) {
            return new ReportWriteResult(false, "This content has already been removed by a moderator.", 0L, snap.reportCount(), snap.reportWeightSum(), false);
        }

        String fkCol = fkColumnFor(type);
        List<ExistingReportRow> existingRows = jdbcTemplate.query(
                "SELECT id, resolution_status, resolved_at FROM spoiler_reports WHERE " + fkCol + " = ? AND reporter_id = ?",
                (rs, rn) -> new ExistingReportRow(
                        rs.getLong("id"),
                        rs.getString("resolution_status"),
                        toLocalDateTime(rs.getTimestamp("resolved_at"))
                ),
                targetId, reporterId
        );

        if (!existingRows.isEmpty()) {
            ExistingReportRow existing = existingRows.get(0);
            if ("PENDING".equalsIgnoreCase(existing.resolutionStatus())) {
                return new ReportWriteResult(false, "You have already reported this item.", existing.id(), snap.reportCount(), snap.reportWeightSum(), false);
            }
            boolean editedSinceResolved = snap.contentUpdatedAt() != null
                    && existing.resolvedAt() != null
                    && snap.contentUpdatedAt().isAfter(existing.resolvedAt());
            if (!editedSinceResolved) {
                return new ReportWriteResult(false, "A moderator already reviewed this unchanged post.", existing.id(), snap.reportCount(), snap.reportWeightSum(), false);
            }
        }

        String conflictTarget = switch (type) {
            case DISCUSSION_POST -> "(post_id, reporter_id)";
            case MEDIA_REVIEW -> "(review_id, reporter_id) WHERE review_id IS NOT NULL";
            case EPISODE_REVIEW -> "(episode_review_id, reporter_id) WHERE episode_review_id IS NOT NULL";
        };
        String upsertSql = "INSERT INTO spoiler_reports ("
                + "post_id, review_id, episode_review_id, target_type, reporter_id, "
                + "reason, reason_category, suggested_season, suggested_episode, report_weight, resolution_status"
                + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'PENDING') "
                + "ON CONFLICT " + conflictTarget + " DO UPDATE SET "
                + "reason = EXCLUDED.reason, "
                + "reason_category = EXCLUDED.reason_category, "
                + "suggested_season = EXCLUDED.suggested_season, "
                + "suggested_episode = EXCLUDED.suggested_episode, "
                + "report_weight = EXCLUDED.report_weight, "
                + "resolution_status = 'PENDING', "
                + "resolved_by = NULL, resolved_at = NULL, resolution_action = NULL, moderator_note = NULL, "
                + "created_at = CURRENT_TIMESTAMP "
                + "RETURNING id";

        Long postId = type == TargetType.DISCUSSION_POST ? targetId : null;
        Long reviewId = type == TargetType.MEDIA_REVIEW ? targetId : null;
        Long epReviewId = type == TargetType.EPISODE_REVIEW ? targetId : null;

        Long reportId = jdbcTemplate.queryForObject(
                upsertSql,
                Long.class,
                postId,
                reviewId,
                epReviewId,
                type.name(),
                reporterId,
                reasonCategory.getLabel(),
                reasonCategory.name(),
                suggestedSeason,
                suggestedEpisode,
                reportWeight
        );

        String tableName = tableFor(type);
        String updateSql = "WITH agg AS ("
                + "    SELECT COUNT(*)::int AS cnt, COALESCE(SUM(report_weight), 0.0)::double precision AS w_sum "
                + "    FROM spoiler_reports "
                + "    WHERE " + fkCol + " = ? AND resolution_status = 'PENDING'"
                + ") "
                + "UPDATE " + tableName + " t SET "
                + "    report_count = agg.cnt, "
                + "    report_weight_sum = agg.w_sum, "
                + "    is_quarantined = (t.is_quarantined OR agg.w_sum >= ?), "
                + "    moderation_status = CASE "
                + "        WHEN (t.is_quarantined OR agg.w_sum >= ?) AND t.moderation_status IN ('CLEAN', 'MOD_RETAGGED', 'MOD_LOCKED_SPOILER') THEN 'QUARANTINED' "
                + "        ELSE t.moderation_status END, "
                + "    risk_score = GREATEST(t.risk_score, ?), "
                + "    risk_clues = COALESCE(NULLIF(t.risk_clues, ''), ?) "
                + "FROM agg "
                + "WHERE t.id = ? "
                + "RETURNING t.report_count, t.report_weight_sum, t.is_quarantined";

        AggUpdateRow updated = jdbcTemplate.queryForObject(
                updateSql,
                (rs, rn) -> new AggUpdateRow(
                        rs.getInt("report_count"),
                        rs.getDouble("report_weight_sum"),
                        rs.getBoolean("is_quarantined")
                ),
                targetId,
                quarantineThreshold,
                quarantineThreshold,
                computedRiskScore,
                computedRiskClues,
                targetId
        );

        boolean autoQuarantinedNow = updated != null && !snap.quarantined() && updated.quarantined();
        return new ReportWriteResult(
                true,
                null,
                reportId != null ? reportId : 0L,
                updated != null ? updated.count() : snap.reportCount() + 1,
                updated != null ? updated.weightSum() : snap.reportWeightSum() + reportWeight,
                autoQuarantinedNow
        );
    }

    public List<PendingReporterRow> findPendingReportersForTarget(TargetType type, long targetId) {
        String fkCol = fkColumnFor(type);
        String sql = "SELECT sr.id, sr.reporter_id, u.name AS reporter_name, u.trust_score, "
                + "sr.reason_category, sr.suggested_season, sr.suggested_episode, sr.report_weight, sr.created_at "
                + "FROM spoiler_reports sr "
                + "JOIN users u ON u.id = sr.reporter_id "
                + "WHERE sr." + fkCol + " = ? AND sr.resolution_status = 'PENDING' "
                + "ORDER BY sr.created_at ASC, sr.id ASC";
        return jdbcTemplate.query(sql, (rs, rn) -> new PendingReporterRow(
                rs.getLong("id"),
                rs.getLong("reporter_id"),
                rs.getString("reporter_name"),
                rs.getInt("trust_score"),
                ReasonCategory.fromString(rs.getString("reason_category")),
                (Integer) rs.getObject("suggested_season"),
                (Integer) rs.getObject("suggested_episode"),
                rs.getDouble("report_weight"),
                toLocalDateTime(rs.getTimestamp("created_at"))
        ), targetId);
    }

    @Transactional
    public void applyAuthorQuickFix(TargetType type,
                                    long targetId,
                                    long authorId,
                                    Integer newSeason,
                                    Integer newEpisode,
                                    List<TrustDeltaCommand> trustDeltas) {
        if (type == TargetType.DISCUSSION_POST) {
            jdbcTemplate.update(
                    "UPDATE discussion_posts SET checkpoint_season = ?, checkpoint_episode = ?, "
                            + "is_quarantined = FALSE, report_count = 0, report_weight_sum = 0.0, "
                            + "moderation_status = 'CLEAN', content_updated_at = CURRENT_TIMESTAMP "
                            + "WHERE id = ? AND author_id = ?",
                    newSeason, newEpisode, targetId, authorId
            );
        } else {
            String table = tableFor(type);
            jdbcTemplate.update(
                    "UPDATE " + table + " SET contains_spoilers = TRUE, "
                            + "is_quarantined = FALSE, report_count = 0, report_weight_sum = 0.0, "
                            + "moderation_status = 'CLEAN', content_updated_at = CURRENT_TIMESTAMP "
                            + "WHERE id = ? AND user_id = ?",
                    targetId, authorId
            );
        }
        resolvePendingReports(type, targetId, "CONFIRMED", ResolutionAction.AUTHOR_SELF_FIXED, authorId, "Author applied Quick-Fix");
        applyTrustDeltasBatch(trustDeltas);
    }

    @Transactional
    public void applyModeratorVerdict(TargetType type,
                                      long targetId,
                                      long moderatorId,
                                      ResolutionAction action,
                                      Integer newSeason,
                                      Integer newEpisode,
                                      List<TrustDeltaCommand> trustDeltas) {
        String resolutionStatus = (action == ResolutionAction.MOD_DISMISSED || action == ResolutionAction.MOD_DISMISSED_ABUSIVE)
                ? "DISMISSED"
                : "CONFIRMED";

        if (type == TargetType.DISCUSSION_POST) {
            switch (action) {
                case MOD_RETAGGED -> jdbcTemplate.update(
                        "UPDATE discussion_posts SET checkpoint_season = ?, checkpoint_episode = ?, "
                                + "is_quarantined = FALSE, report_count = 0, report_weight_sum = 0.0, "
                                + "moderation_status = 'MOD_RETAGGED', moderated_by = ?, moderated_at = CURRENT_TIMESTAMP "
                                + "WHERE id = ?",
                        newSeason, newEpisode, moderatorId, targetId
                );
                case MOD_REMOVED -> jdbcTemplate.update(
                        "UPDATE discussion_posts SET is_quarantined = TRUE, moderation_status = 'MOD_HIDDEN', "
                                + "moderated_by = ?, moderated_at = CURRENT_TIMESTAMP "
                                + "WHERE id = ?",
                        moderatorId, targetId
                );
                case MOD_DISMISSED, MOD_DISMISSED_ABUSIVE -> jdbcTemplate.update(
                        "UPDATE discussion_posts SET is_quarantined = FALSE, report_count = 0, report_weight_sum = 0.0, "
                                + "moderation_status = 'CLEAN', moderated_by = ?, moderated_at = CURRENT_TIMESTAMP "
                                + "WHERE id = ?",
                        moderatorId, targetId
                );
                default -> { }
            }
        } else {
            String table = tableFor(type);
            switch (action) {
                case MOD_RETAGGED -> jdbcTemplate.update(
                        "UPDATE " + table + " SET contains_spoilers = TRUE, is_quarantined = FALSE, "
                                + "report_count = 0, report_weight_sum = 0.0, "
                                + "moderation_status = 'MOD_LOCKED_SPOILER', moderated_by = ?, moderated_at = CURRENT_TIMESTAMP "
                                + "WHERE id = ?",
                        moderatorId, targetId
                );
                case MOD_REMOVED -> jdbcTemplate.update(
                        "UPDATE " + table + " SET archived_spoiler_text = COALESCE(archived_spoiler_text, review_text), "
                                + "review_text = NULL, contains_spoilers = TRUE, is_quarantined = TRUE, "
                                + "moderation_status = 'MOD_REDACTED', moderated_by = ?, moderated_at = CURRENT_TIMESTAMP "
                                + "WHERE id = ?",
                        moderatorId, targetId
                );
                case MOD_DISMISSED, MOD_DISMISSED_ABUSIVE -> jdbcTemplate.update(
                        "UPDATE " + table + " SET is_quarantined = FALSE, report_count = 0, report_weight_sum = 0.0, "
                                + "moderation_status = 'CLEAN', moderated_by = ?, moderated_at = CURRENT_TIMESTAMP "
                                + "WHERE id = ?",
                        moderatorId, targetId
                );
                default -> { }
            }
        }

        resolvePendingReports(type, targetId, resolutionStatus, action, moderatorId, action.getLabel());
        applyTrustDeltasBatch(trustDeltas);
    }

    @Transactional
    public void applyTrustDeltasBatch(List<TrustDeltaCommand> commands) {
        if (commands == null || commands.isEmpty()) {
            return;
        }
        for (TrustDeltaCommand cmd : commands) {
            Integer newScore = jdbcTemplate.queryForObject(
                    "UPDATE users SET trust_score = LEAST(150, GREATEST(0, trust_score + ?)) WHERE id = ? RETURNING trust_score",
                    Integer.class,
                    cmd.delta(),
                    cmd.userId()
            );
            if (newScore != null) {
                jdbcTemplate.update(
                        "INSERT INTO trust_events (user_id, actor_id, delta, resulting_score, event_type, summary, related_media_id, related_report_id) "
                                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                        cmd.userId(),
                        cmd.actorId(),
                        cmd.delta(),
                        newScore,
                        cmd.eventType(),
                        truncate(cmd.summary(), 255),
                        cmd.relatedMediaId(),
                        cmd.relatedReportId()
                );
            }
        }
    }

    public boolean hasCleanRecoveryForMedia(long userId, long mediaId) {
        Boolean exists = jdbcTemplate.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM trust_events WHERE user_id = ? AND related_media_id = ? AND event_type = 'CLEAN_ETIQUETTE_RECOVERY')",
                Boolean.class,
                userId, mediaId
        );
        return Boolean.TRUE.equals(exists);
    }

    public int updateMediaHighAlertPin(long mediaId, HighAlertMode mode, LocalDate untilDate) {
        return jdbcTemplate.update(
                "UPDATE media_items SET spoiler_alert_mode = ?, spoiler_alert_until = ? WHERE id = ?",
                mode.name(),
                untilDate != null ? Date.valueOf(untilDate) : null,
                mediaId
        );
    }

    /**
     * 2-query Neon read powering {@code GET /spoiler-shield}.
     */
    public MemberRawSnapshot loadMemberShieldSnapshot(long userId, boolean includeModTriageCount) {
        String personalUnionSql = """
                SELECT
                    'SUMMARY'::text AS kind,
                    0::bigint AS id_val,
                    0::bigint AS media_id,
                    NULL::bigint AS ep_id,
                    (SELECT COUNT(*)::int FROM spoiler_reports sr
                     WHERE sr.reporter_id = ? AND sr.resolution_status = 'CONFIRMED') AS int_a,
                    CASE WHEN ? THEN (
                        (SELECT COUNT(*)::int FROM discussion_posts WHERE (report_count > 0 OR is_quarantined = TRUE OR moderation_status = 'PRE_SHIELDED') AND moderation_status NOT IN ('MOD_HIDDEN', 'MOD_REDACTED'))
                      + (SELECT COUNT(*)::int FROM reviews WHERE (report_count > 0 OR is_quarantined = TRUE OR moderation_status = 'PRE_SHIELDED') AND moderation_status NOT IN ('MOD_HIDDEN', 'MOD_REDACTED'))
                      + (SELECT COUNT(*)::int FROM episode_reviews WHERE (report_count > 0 OR is_quarantined = TRUE OR moderation_status = 'PRE_SHIELDED') AND moderation_status NOT IN ('MOD_HIDDEN', 'MOD_REDACTED'))
                    ) ELSE 0 END AS int_b,
                    0 AS int_c,
                    NULL::int AS int_d,
                    NULL::int AS int_e,
                    NULL::text AS str_a,
                    NULL::text AS str_b,
                    NULL::text AS str_c,
                    NULL::text AS str_d,
                    NULL::text AS str_e,
                    NULL::timestamp AS ts_val
                UNION ALL
                SELECT * FROM (
                    SELECT 'OWN_FLAGGED'::text, dp.id, dp.media_id, NULL::bigint,
                           dp.checkpoint_season, dp.checkpoint_episode, dp.report_count,
                           (SELECT sr.suggested_season FROM spoiler_reports sr WHERE sr.post_id = dp.id AND sr.resolution_status = 'PENDING' AND sr.suggested_season IS NOT NULL ORDER BY sr.created_at DESC LIMIT 1),
                           (SELECT sr.suggested_episode FROM spoiler_reports sr WHERE sr.post_id = dp.id AND sr.resolution_status = 'PENDING' AND sr.suggested_episode IS NOT NULL ORDER BY sr.created_at DESC LIMIT 1),
                           'DISCUSSION_POST', m.title, m.media_type, dp.moderation_status, dp.content, dp.created_at
                    FROM discussion_posts dp
                    JOIN media_items m ON m.id = dp.media_id
                    WHERE dp.author_id = ?
                      AND (dp.is_quarantined = TRUE OR dp.moderation_status = 'PRE_SHIELDED' OR dp.report_count > 0)
                      AND dp.moderation_status NOT IN ('MOD_HIDDEN', 'MOD_REDACTED')
                    UNION ALL
                    SELECT 'OWN_FLAGGED'::text, r.id, r.media_id, NULL::bigint,
                           0, 0, r.report_count, NULL::int, NULL::int,
                           'MEDIA_REVIEW', m.title, m.media_type, r.moderation_status, COALESCE(r.review_text, ''), r.created_at
                    FROM reviews r
                    JOIN media_items m ON m.id = r.media_id
                    WHERE r.user_id = ?
                      AND (r.is_quarantined = TRUE OR r.moderation_status = 'PRE_SHIELDED' OR r.report_count > 0)
                      AND r.moderation_status NOT IN ('MOD_HIDDEN', 'MOD_REDACTED')
                    UNION ALL
                    SELECT 'OWN_FLAGGED'::text, er.id, e.series_media_id, er.episode_id,
                           e.season_number, e.episode_number, er.report_count, NULL::int, NULL::int,
                           'EPISODE_REVIEW', m.title, m.media_type, er.moderation_status, COALESCE(er.review_text, ''), er.created_at
                    FROM episode_reviews er
                    JOIN episodes e ON e.id = er.episode_id
                    JOIN media_items m ON m.id = e.series_media_id
                    WHERE er.user_id = ?
                      AND (er.is_quarantined = TRUE OR er.moderation_status = 'PRE_SHIELDED' OR er.report_count > 0)
                      AND er.moderation_status NOT IN ('MOD_HIDDEN', 'MOD_REDACTED')
                    ORDER BY 15 DESC
                    LIMIT 12
                ) own_q
                UNION ALL
                SELECT * FROM (
                    SELECT 'MY_REPORT'::text, sr.id,
                           COALESCE(dp.media_id, r.media_id, e.series_media_id, 0),
                           er.episode_id,
                           COALESCE(sr.post_id, sr.review_id, sr.episode_review_id, 0)::int,
                           0, 0, NULL::int, NULL::int,
                           sr.target_type,
                           COALESCE(m1.title, m2.title, m3.title, 'Title'),
                           sr.reason_category,
                           sr.resolution_status,
                           COALESCE(sr.resolution_action, ''),
                           sr.created_at
                    FROM spoiler_reports sr
                    LEFT JOIN discussion_posts dp ON dp.id = sr.post_id
                    LEFT JOIN media_items m1 ON m1.id = dp.media_id
                    LEFT JOIN reviews r ON r.id = sr.review_id
                    LEFT JOIN media_items m2 ON m2.id = r.media_id
                    LEFT JOIN episode_reviews er ON er.id = sr.episode_review_id
                    LEFT JOIN episodes e ON e.id = er.episode_id
                    LEFT JOIN media_items m3 ON m3.id = e.series_media_id
                    WHERE sr.reporter_id = ?
                    ORDER BY sr.created_at DESC, sr.id DESC
                    LIMIT 25
                ) rep_q
                UNION ALL
                SELECT * FROM (
                    SELECT 'TRUST_EVENT'::text, te.id, COALESCE(te.related_media_id, 0), NULL::bigint,
                           te.delta, te.resulting_score, 0, NULL::int, NULL::int,
                           te.event_type, COALESCE(m.title, ''), te.summary, NULL::text, NULL::text, te.created_at
                    FROM trust_events te
                    LEFT JOIN media_items m ON m.id = te.related_media_id
                    WHERE te.user_id = ?
                    ORDER BY te.created_at DESC, te.id DESC
                    LIMIT 20
                ) te_q
                """;

        int[] summaryCounts = new int[2];
        List<RawOwnFlaggedRow> flaggedOwn = new ArrayList<>();
        List<RawSubmittedReportRow> submittedReports = new ArrayList<>();
        List<RawTrustEventRow> trustEvents = new ArrayList<>();

        jdbcTemplate.query(personalUnionSql, rs -> {
            String kind = rs.getString("kind");
            switch (kind) {
                case "SUMMARY" -> {
                    summaryCounts[0] = rs.getInt("int_a");
                    summaryCounts[1] = rs.getInt("int_b");
                }
                case "OWN_FLAGGED" -> flaggedOwn.add(new RawOwnFlaggedRow(
                        TargetType.fromString(rs.getString("str_a")),
                        rs.getLong("id_val"),
                        rs.getLong("media_id"),
                        rs.getString("str_b"),
                        rs.getString("str_c"),
                        (Long) rs.getObject("ep_id"),
                        rs.getInt("int_a"),
                        rs.getInt("int_b"),
                        rs.getString("str_e"),
                        ModerationStatus.fromDb(rs.getString("str_d")),
                        rs.getInt("int_c"),
                        (Integer) rs.getObject("int_d"),
                        (Integer) rs.getObject("int_e")
                ));
                case "MY_REPORT" -> submittedReports.add(new RawSubmittedReportRow(
                        rs.getLong("id_val"),
                        TargetType.fromString(rs.getString("str_a")),
                        rs.getInt("int_a"),
                        rs.getLong("media_id"),
                        rs.getString("str_b"),
                        (Long) rs.getObject("ep_id"),
                        ReasonCategory.fromString(rs.getString("str_c")),
                        rs.getString("str_d"),
                        ResolutionAction.fromString(rs.getString("str_e")),
                        toLocalDateTime(rs.getTimestamp("ts_val"))
                ));
                case "TRUST_EVENT" -> trustEvents.add(new RawTrustEventRow(
                        rs.getLong("id_val"),
                        rs.getInt("int_a"),
                        rs.getInt("int_b"),
                        rs.getString("str_a"),
                        rs.getString("str_c"),
                        rs.getLong("media_id") > 0 ? rs.getLong("media_id") : null,
                        rs.getString("str_b"),
                        toLocalDateTime(rs.getTimestamp("ts_val"))
                ));
                default -> { }
            }
        }, userId, includeModTriageCount, userId, userId, userId, userId, userId);

        List<SpoilerMediaMeta> highAlertMedia = findActiveHighAlertMedia(6);
        return new MemberRawSnapshot(summaryCounts[0], summaryCounts[1], flaggedOwn, submittedReports, trustEvents, highAlertMedia);
    }

    public List<SpoilerMediaMeta> findActiveHighAlertMedia(int limit) {
        String sql = """
                SELECT id, title, media_type, release_year, release_date, last_air_date,
                       top_characters, keywords, series_status, spoiler_alert_mode,
                       spoiler_alert_until, poster_path, popularity
                FROM media_items
                WHERE (
                    (spoiler_alert_mode = 'FORCE_HIGH' AND (spoiler_alert_until IS NULL OR spoiler_alert_until >= CURRENT_DATE))
                    OR (
                        COALESCE(spoiler_alert_mode, 'AUTO') = 'AUTO' AND (
                            (UPPER(media_type) = 'MOVIE' AND release_date >= CURRENT_DATE - INTERVAL '60 days')
                            OR (UPPER(media_type) IN ('SERIES', 'TV') AND (
                                last_air_date >= CURRENT_DATE - INTERVAL '45 days'
                                OR (UPPER(COALESCE(series_status, '')) = 'RETURNING SERIES'
                                    AND COALESCE(release_year, 0) >= EXTRACT(YEAR FROM CURRENT_DATE)::int - 1)
                            ))
                        )
                    )
                )
                ORDER BY (spoiler_alert_mode = 'FORCE_HIGH') DESC,
                         COALESCE(popularity, 0) DESC,
                         COALESCE(last_air_date, release_date) DESC NULLS LAST,
                         id ASC
                LIMIT ?
                """;
        return jdbcTemplate.query(sql, (rs, rn) -> mapMediaMeta(rs, ""), Math.max(1, limit));
    }

    /**
     * 2-query Neon read powering {@code GET /moderation}.
     */
    public ModeratorRawSnapshot loadModeratorDeskSnapshot(String activeTab, String sourceFilter, String searchQuery) {
        String baseUnionSql = """
                WITH unified AS (
                    SELECT 'DISCUSSION_POST'::text AS target_type, dp.id AS target_id,
                           dp.media_id, m.title AS media_title, m.media_type, m.poster_path,
                           NULL::bigint AS episode_id, dp.checkpoint_season, dp.checkpoint_episode,
                           (dp.checkpoint_season > 0 OR dp.checkpoint_episode > 0) AS contains_spoilers,
                           dp.author_id, u.name AS author_name, u.trust_score AS author_trust,
                           dp.content AS content_text, NULL::text AS archived_spoiler_text,
                           dp.report_count, dp.report_weight_sum, dp.is_quarantined, dp.moderation_status,
                           dp.risk_score, dp.risk_clues, dp.created_at, dp.moderated_at,
                           mu.name AS mod_name,
                           m.release_year, m.release_date, m.last_air_date, m.top_characters,
                           m.keywords, m.series_status, m.spoiler_alert_mode, m.spoiler_alert_until, m.popularity
                    FROM discussion_posts dp
                    JOIN media_items m ON m.id = dp.media_id
                    JOIN users u ON u.id = dp.author_id
                    LEFT JOIN users mu ON mu.id = dp.moderated_by
                    WHERE dp.report_count > 0 OR dp.is_quarantined = TRUE OR dp.moderation_status <> 'CLEAN'
                    UNION ALL
                    SELECT 'MEDIA_REVIEW'::text, r.id,
                           r.media_id, m.title, m.media_type, m.poster_path,
                           NULL::bigint, 0, 0, r.contains_spoilers,
                           r.user_id, u.name, u.trust_score,
                           COALESCE(r.review_text, ''), r.archived_spoiler_text,
                           r.report_count, r.report_weight_sum, r.is_quarantined, r.moderation_status,
                           r.risk_score, r.risk_clues, r.created_at, r.moderated_at,
                           mu.name,
                           m.release_year, m.release_date, m.last_air_date, m.top_characters,
                           m.keywords, m.series_status, m.spoiler_alert_mode, m.spoiler_alert_until, m.popularity
                    FROM reviews r
                    JOIN media_items m ON m.id = r.media_id
                    JOIN users u ON u.id = r.user_id
                    LEFT JOIN users mu ON mu.id = r.moderated_by
                    WHERE r.report_count > 0 OR r.is_quarantined = TRUE OR r.moderation_status <> 'CLEAN'
                    UNION ALL
                    SELECT 'EPISODE_REVIEW'::text, er.id,
                           e.series_media_id, m.title, m.media_type, m.poster_path,
                           er.episode_id, e.season_number, e.episode_number, er.contains_spoilers,
                           er.user_id, u.name, u.trust_score,
                           COALESCE(er.review_text, ''), er.archived_spoiler_text,
                           er.report_count, er.report_weight_sum, er.is_quarantined, er.moderation_status,
                           er.risk_score, er.risk_clues, er.created_at, er.moderated_at,
                           mu.name,
                           m.release_year, m.release_date, m.last_air_date, m.top_characters,
                           m.keywords, m.series_status, m.spoiler_alert_mode, m.spoiler_alert_until, m.popularity
                    FROM episode_reviews er
                    JOIN episodes e ON e.id = er.episode_id
                    JOIN media_items m ON m.id = e.series_media_id
                    JOIN users u ON u.id = er.user_id
                    LEFT JOIN users mu ON mu.id = er.moderated_by
                    WHERE er.report_count > 0 OR er.is_quarantined = TRUE OR er.moderation_status <> 'CLEAN'
                )
                SELECT *,
                    COUNT(*) FILTER (WHERE moderation_status NOT IN ('MOD_HIDDEN', 'MOD_REDACTED', 'MOD_RETAGGED', 'MOD_LOCKED_SPOILER')
                                       AND (report_count > 0 OR is_quarantined = TRUE OR moderation_status = 'PRE_SHIELDED')) OVER ()::int AS kpi_triage,
                    COUNT(*) FILTER (WHERE moderation_status = 'QUARANTINED' OR (is_quarantined = TRUE AND moderation_status = 'CLEAN')) OVER ()::int AS kpi_quarantined,
                    COUNT(*) FILTER (WHERE moderation_status = 'PRE_SHIELDED') OVER ()::int AS kpi_preshielded
                FROM unified
                """;

        List<ModeratorRawCaseRow> allRows = jdbcTemplate.query(baseUnionSql + " ORDER BY is_quarantined DESC, report_weight_sum DESC, created_at DESC LIMIT 120",
                (rs, rn) -> new ModeratorRawCaseRow(
                        TargetType.fromString(rs.getString("target_type")),
                        rs.getLong("target_id"),
                        rs.getLong("media_id"),
                        rs.getString("media_title"),
                        rs.getString("media_type"),
                        rs.getString("poster_path"),
                        (Long) rs.getObject("episode_id"),
                        rs.getInt("checkpoint_season"),
                        rs.getInt("checkpoint_episode"),
                        rs.getBoolean("contains_spoilers"),
                        rs.getLong("author_id"),
                        rs.getString("author_name"),
                        rs.getInt("author_trust"),
                        rs.getString("content_text"),
                        rs.getString("archived_spoiler_text"),
                        rs.getInt("report_count"),
                        rs.getDouble("report_weight_sum"),
                        rs.getBoolean("is_quarantined"),
                        ModerationStatus.fromDb(rs.getString("moderation_status")),
                        rs.getInt("risk_score"),
                        rs.getString("risk_clues"),
                        toLocalDateTime(rs.getTimestamp("created_at")),
                        toLocalDateTime(rs.getTimestamp("moderated_at")),
                        rs.getString("mod_name"),
                        new SpoilerMediaMeta(
                                rs.getLong("media_id"),
                                rs.getString("media_title"),
                                rs.getString("media_type"),
                                (Integer) rs.getObject("release_year"),
                                toLocalDate(rs.getDate("release_date")),
                                toLocalDate(rs.getDate("last_air_date")),
                                rs.getString("top_characters"),
                                rs.getString("keywords"),
                                rs.getString("series_status"),
                                HighAlertMode.fromDb(rs.getString("spoiler_alert_mode")),
                                toLocalDate(rs.getDate("spoiler_alert_until")),
                                rs.getString("poster_path"),
                                rs.getObject("popularity") != null ? rs.getDouble("popularity") : null
                        )
                ));

        int triageCount = 0;
        int quarantinedCount = 0;
        int preShieldedCount = 0;
        String needle = searchQuery != null ? searchQuery.trim().toLowerCase(Locale.ROOT) : "";

        List<ModeratorRawCaseRow> filtered = new ArrayList<>();
        for (ModeratorRawCaseRow row : allRows) {
            boolean isOpen = isRowOpenForTriage(row);
            if (isOpen) triageCount++;
            if (row.status() == ModerationStatus.QUARANTINED || (row.quarantined() && row.status() == ModerationStatus.CLEAN)) {
                quarantinedCount++;
            }
            if (row.status() == ModerationStatus.PRE_SHIELDED) {
                preShieldedCount++;
            }

            if ("resolved".equals(activeTab) && isOpen) continue;
            if ("triage".equals(activeTab) && !isOpen) continue;
            if (sourceFilter != null && !"ALL".equalsIgnoreCase(sourceFilter)
                    && !row.targetType().name().equalsIgnoreCase(sourceFilter)) {
                continue;
            }
            if (!needle.isEmpty()
                    && !containsIgnoreCase(row.mediaTitle(), needle)
                    && !containsIgnoreCase(row.authorName(), needle)
                    && !containsIgnoreCase(row.contentText(), needle)) {
                continue;
            }
            if (filtered.size() < 50) {
                filtered.add(row);
            }
        }

        Map<String, List<PendingReporterRow>> reportsByKey = loadPendingReportsForCases(filtered);
        List<SpoilerMediaMeta> highAlertMedia = findActiveHighAlertMedia(12);
        List<SpoilerMediaMeta> pinCandidates = "high-alert".equals(activeTab)
                ? findPinCandidates(needle, 24)
                : List.of();

        return new ModeratorRawSnapshot(
                triageCount,
                quarantinedCount,
                preShieldedCount,
                filtered,
                reportsByKey,
                highAlertMedia,
                pinCandidates
        );
    }

    private Map<String, List<PendingReporterRow>> loadPendingReportsForCases(List<ModeratorRawCaseRow> cases) {
        if (cases.isEmpty()) {
            return Map.of();
        }
        List<Long> postIds = new ArrayList<>();
        List<Long> reviewIds = new ArrayList<>();
        List<Long> epReviewIds = new ArrayList<>();
        for (ModeratorRawCaseRow c : cases) {
            switch (c.targetType()) {
                case DISCUSSION_POST -> postIds.add(c.targetId());
                case MEDIA_REVIEW -> reviewIds.add(c.targetId());
                case EPISODE_REVIEW -> epReviewIds.add(c.targetId());
            }
        }
        String sql = """
                SELECT sr.id, sr.target_type,
                       COALESCE(sr.post_id, sr.review_id, sr.episode_review_id) AS target_id,
                       sr.reporter_id, u.name AS reporter_name, u.trust_score,
                       sr.reason_category, sr.suggested_season, sr.suggested_episode,
                       sr.report_weight, sr.created_at
                FROM spoiler_reports sr
                JOIN users u ON u.id = sr.reporter_id
                WHERE sr.resolution_status = 'PENDING'
                  AND (sr.post_id = ANY(?::bigint[])
                       OR sr.review_id = ANY(?::bigint[])
                       OR sr.episode_review_id = ANY(?::bigint[]))
                ORDER BY sr.created_at ASC, sr.id ASC
                """;
        Map<String, List<PendingReporterRow>> grouped = new LinkedHashMap<>();
        jdbcTemplate.query(sql, ps -> {
            var con = ps.getConnection();
            ps.setArray(1, con.createArrayOf("bigint", postIds.toArray(new Long[0])));
            ps.setArray(2, con.createArrayOf("bigint", reviewIds.toArray(new Long[0])));
            ps.setArray(3, con.createArrayOf("bigint", epReviewIds.toArray(new Long[0])));
        }, rs -> {
            String key = rs.getString("target_type") + ":" + rs.getLong("target_id");
            grouped.computeIfAbsent(key, ignored -> new ArrayList<>()).add(new PendingReporterRow(
                    rs.getLong("id"),
                    rs.getLong("reporter_id"),
                    rs.getString("reporter_name"),
                    rs.getInt("trust_score"),
                    ReasonCategory.fromString(rs.getString("reason_category")),
                    (Integer) rs.getObject("suggested_season"),
                    (Integer) rs.getObject("suggested_episode"),
                    rs.getDouble("report_weight"),
                    toLocalDateTime(rs.getTimestamp("created_at"))
            ));
        });
        return grouped;
    }

    private List<SpoilerMediaMeta> findPinCandidates(String needle, int limit) {
        String sql = """
                SELECT id, title, media_type, release_year, release_date, last_air_date,
                       top_characters, keywords, series_status, spoiler_alert_mode,
                       spoiler_alert_until, poster_path, popularity
                FROM media_items
                WHERE (? = '' OR LOWER(title) LIKE ?)
                ORDER BY (spoiler_alert_mode = 'FORCE_HIGH') DESC, COALESCE(popularity, 0) DESC, title ASC
                LIMIT ?
                """;
        String clean = needle != null ? needle.trim().toLowerCase(Locale.ROOT) : "";
        return jdbcTemplate.query(sql, (rs, rn) -> mapMediaMeta(rs, ""), clean, "%" + clean + "%", limit);
    }

    private void resolvePendingReports(TargetType type,
                                       long targetId,
                                       String resolutionStatus,
                                       ResolutionAction action,
                                       Long resolvedBy,
                                       String note) {
        String fkCol = fkColumnFor(type);
        jdbcTemplate.update(
                "UPDATE spoiler_reports SET resolution_status = ?, resolution_action = ?, "
                        + "resolved_by = ?, resolved_at = CURRENT_TIMESTAMP, moderator_note = ? "
                        + "WHERE " + fkCol + " = ? AND resolution_status = 'PENDING'",
                resolutionStatus,
                action.name(),
                resolvedBy,
                truncate(note, 255),
                targetId
        );
    }

    private Optional<TargetSnapshot> queryTargetSnapshot(TargetType type, long targetId, boolean forUpdate) {
        String lock = forUpdate ? " FOR UPDATE OF t" : "";
        String sql = switch (type) {
            case DISCUSSION_POST -> """
                    SELECT t.id AS target_id, t.author_id, u.name AS author_name, u.trust_score AS author_trust,
                           t.media_id, NULL::bigint AS episode_id, t.checkpoint_season, t.checkpoint_episode,
                           FALSE AS contains_spoilers, t.content AS content_text, NULL::text AS archived_spoiler_text,
                           t.report_count, t.report_weight_sum, t.is_quarantined, t.moderation_status,
                           t.content_updated_at,
                           m.id AS m_id, m.title AS m_title, m.media_type AS m_media_type, m.release_year AS m_release_year,
                           m.release_date AS m_release_date, m.last_air_date AS m_last_air_date,
                           m.top_characters AS m_top_characters, m.keywords AS m_keywords,
                           m.series_status AS m_series_status, m.spoiler_alert_mode AS m_spoiler_alert_mode,
                           m.spoiler_alert_until AS m_spoiler_alert_until, m.poster_path AS m_poster_path,
                           m.popularity AS m_popularity
                    FROM discussion_posts t
                    JOIN users u ON u.id = t.author_id
                    JOIN media_items m ON m.id = t.media_id
                    WHERE t.id = ?""" + lock;
            case MEDIA_REVIEW -> """
                    SELECT t.id AS target_id, t.user_id AS author_id, u.name AS author_name, u.trust_score AS author_trust,
                           t.media_id, NULL::bigint AS episode_id, 0 AS checkpoint_season, 0 AS checkpoint_episode,
                           t.contains_spoilers, COALESCE(t.review_text, '') AS content_text, t.archived_spoiler_text,
                           t.report_count, t.report_weight_sum, t.is_quarantined, t.moderation_status,
                           t.content_updated_at,
                           m.id AS m_id, m.title AS m_title, m.media_type AS m_media_type, m.release_year AS m_release_year,
                           m.release_date AS m_release_date, m.last_air_date AS m_last_air_date,
                           m.top_characters AS m_top_characters, m.keywords AS m_keywords,
                           m.series_status AS m_series_status, m.spoiler_alert_mode AS m_spoiler_alert_mode,
                           m.spoiler_alert_until AS m_spoiler_alert_until, m.poster_path AS m_poster_path,
                           m.popularity AS m_popularity
                    FROM reviews t
                    JOIN users u ON u.id = t.user_id
                    JOIN media_items m ON m.id = t.media_id
                    WHERE t.id = ?""" + lock;
            case EPISODE_REVIEW -> """
                    SELECT t.id AS target_id, t.user_id AS author_id, u.name AS author_name, u.trust_score AS author_trust,
                           e.series_media_id AS media_id, t.episode_id, e.season_number AS checkpoint_season, e.episode_number AS checkpoint_episode,
                           t.contains_spoilers, COALESCE(t.review_text, '') AS content_text, t.archived_spoiler_text,
                           t.report_count, t.report_weight_sum, t.is_quarantined, t.moderation_status,
                           t.content_updated_at,
                           m.id AS m_id, m.title AS m_title, m.media_type AS m_media_type, m.release_year AS m_release_year,
                           m.release_date AS m_release_date, m.last_air_date AS m_last_air_date,
                           m.top_characters AS m_top_characters, m.keywords AS m_keywords,
                           m.series_status AS m_series_status, m.spoiler_alert_mode AS m_spoiler_alert_mode,
                           m.spoiler_alert_until AS m_spoiler_alert_until, m.poster_path AS m_poster_path,
                           m.popularity AS m_popularity
                    FROM episode_reviews t
                    JOIN episodes e ON e.id = t.episode_id
                    JOIN users u ON u.id = t.user_id
                    JOIN media_items m ON m.id = e.series_media_id
                    WHERE t.id = ?""" + lock;
        };

        List<TargetSnapshot> rows = jdbcTemplate.query(sql, (rs, rn) -> new TargetSnapshot(
                type,
                rs.getLong("target_id"),
                rs.getLong("author_id"),
                rs.getString("author_name"),
                rs.getInt("author_trust"),
                rs.getLong("media_id"),
                (Long) rs.getObject("episode_id"),
                rs.getInt("checkpoint_season"),
                rs.getInt("checkpoint_episode"),
                rs.getBoolean("contains_spoilers"),
                rs.getString("content_text"),
                rs.getString("archived_spoiler_text"),
                rs.getInt("report_count"),
                rs.getDouble("report_weight_sum"),
                rs.getBoolean("is_quarantined"),
                ModerationStatus.fromDb(rs.getString("moderation_status")),
                toLocalDateTime(rs.getTimestamp("content_updated_at")),
                mapMediaMeta(rs, "m_")
        ), targetId);
        return rows.stream().findFirst();
    }

    private static boolean isRowOpenForTriage(ModeratorRawCaseRow row) {
        return row.status() == ModerationStatus.QUARANTINED
                || row.status() == ModerationStatus.PRE_SHIELDED
                || (row.status() == ModerationStatus.CLEAN && (row.reportCount() > 0 || row.quarantined()));
    }

    private static SpoilerMediaMeta mapMediaMeta(ResultSet rs, String prefix) throws SQLException {
        return new SpoilerMediaMeta(
                rs.getLong(prefix + "id"),
                rs.getString(prefix + "title"),
                rs.getString(prefix + "media_type"),
                (Integer) rs.getObject(prefix + "release_year"),
                toLocalDate(rs.getDate(prefix + "release_date")),
                toLocalDate(rs.getDate(prefix + "last_air_date")),
                rs.getString(prefix + "top_characters"),
                rs.getString(prefix + "keywords"),
                rs.getString(prefix + "series_status"),
                HighAlertMode.fromDb(rs.getString(prefix + "spoiler_alert_mode")),
                toLocalDate(rs.getDate(prefix + "spoiler_alert_until")),
                rs.getString(prefix + "poster_path"),
                rs.getObject(prefix + "popularity") != null ? rs.getDouble(prefix + "popularity") : null
        );
    }

    private static String fkColumnFor(TargetType type) {
        return switch (type) {
            case DISCUSSION_POST -> "post_id";
            case MEDIA_REVIEW -> "review_id";
            case EPISODE_REVIEW -> "episode_review_id";
        };
    }

    private static String tableFor(TargetType type) {
        return switch (type) {
            case DISCUSSION_POST -> "discussion_posts";
            case MEDIA_REVIEW -> "reviews";
            case EPISODE_REVIEW -> "episode_reviews";
        };
    }

    private static boolean containsIgnoreCase(String haystack, String lowerNeedle) {
        return haystack != null && haystack.toLowerCase(Locale.ROOT).contains(lowerNeedle);
    }

    private static LocalDate toLocalDate(Date d) {
        return d != null ? d.toLocalDate() : null;
    }

    private static LocalDateTime toLocalDateTime(Timestamp ts) {
        return ts != null ? ts.toLocalDateTime() : null;
    }

    private static String truncate(String val, int max) {
        if (val == null || val.length() <= max) return val;
        return val.substring(0, max);
    }

    private record ExistingReportRow(long id, String resolutionStatus, LocalDateTime resolvedAt) {
    }

    private record AggUpdateRow(int count, double weightSum, boolean quarantined) {
    }
}
