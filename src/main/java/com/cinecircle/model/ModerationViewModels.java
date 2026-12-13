package com.cinecircle.model;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;

/**
 * Immutable domain enums and view models for Feature F17
 * (Community Spoiler Shield &amp; Trust Center).
 */
public final class ModerationViewModels {

    private ModerationViewModels() {
    }

    public enum TargetType {
        DISCUSSION_POST("Discussion"),
        MEDIA_REVIEW("Review"),
        EPISODE_REVIEW("Episode Review");

        private final String label;

        TargetType(String label) {
            this.label = label;
        }

        public String getLabel() {
            return label;
        }

        public static TargetType fromString(String raw) {
            if (raw == null || raw.isBlank()) {
                return null;
            }
            try {
                return TargetType.valueOf(raw.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ex) {
                return null;
            }
        }
    }

    public enum TrustTier {
        SENTINEL("Spoiler Sentinel", 2.0, "safe", "Your reports carry 2.0x weight for instant protection on High-Alert titles."),
        TRUSTED("Trusted Member", 1.0, "accent", "Standard 1.0x report weight. Reach 115 Trust for 2.0x Sentinel protection."),
        WATCH("On Watch", 0.5, "warning", "0.5x report weight. High-risk untagged posts start pre-shielded until tagged or reviewed."),
        PROBATION("Probation Shield", 0.0, "danger", "Spoiler-tagged rooms remain fully open; untagged/Spoiler-Free posts start pre-shielded.");

        private final String label;
        private final double reportWeight;
        private final String tone;
        private final String standingNote;

        TrustTier(String label, double reportWeight, String tone, String standingNote) {
            this.label = label;
            this.reportWeight = reportWeight;
            this.tone = tone;
            this.standingNote = standingNote;
        }

        public String getLabel() { return label; }
        public double getReportWeight() { return reportWeight; }
        public String getTone() { return tone; }
        public String getStandingNote() { return standingNote; }
    }

    public enum RiskLevel {
        NONE("Clear", "safe"),
        MODERATE("Moderate Risk", "warning"),
        HIGH("High Risk", "danger");

        private final String label;
        private final String tone;

        RiskLevel(String label, String tone) {
            this.label = label;
            this.tone = tone;
        }

        public String getLabel() { return label; }
        public String getTone() { return tone; }
    }

    public enum ReasonCategory {
        ENDING_TWIST("Ending / Twist"),
        CHARACTER_FATE("Character Fate"),
        WRONG_CHECKPOINT("Wrong Episode"),
        CULPRIT_REVEAL("Culprit Reveal"),
        OTHER_SPOILER("Untagged Spoiler");

        private final String label;

        ReasonCategory(String label) {
            this.label = label;
        }

        public String getLabel() { return label; }

        public static ReasonCategory fromString(String raw) {
            if (raw == null || raw.isBlank()) {
                return OTHER_SPOILER;
            }
            try {
                return ReasonCategory.valueOf(raw.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ex) {
                return OTHER_SPOILER;
            }
        }
    }

    public enum ModerationStatus {
        CLEAN,
        PRE_SHIELDED,
        QUARANTINED,
        MOD_RETAGGED,
        MOD_LOCKED_SPOILER,
        MOD_HIDDEN,
        MOD_REDACTED;

        public static ModerationStatus fromDb(String raw) {
            if (raw == null || raw.isBlank()) {
                return CLEAN;
            }
            try {
                return ModerationStatus.valueOf(raw.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ex) {
                return CLEAN;
            }
        }
    }

    public enum ResolutionAction {
        AUTHOR_SELF_FIXED("Self-Fixed"),
        MOD_RETAGGED("Moved / Locked"),
        MOD_REMOVED("Hidden / Redacted"),
        MOD_DISMISSED("Dismissed"),
        MOD_DISMISSED_ABUSIVE("Dismissed (Abusive)");

        private final String label;

        ResolutionAction(String label) {
            this.label = label;
        }

        public String getLabel() { return label; }

        public static ResolutionAction fromString(String raw) {
            if (raw == null || raw.isBlank()) {
                return null;
            }
            try {
                return ResolutionAction.valueOf(raw.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ex) {
                return null;
            }
        }
    }

    public enum HighAlertMode {
        AUTO,
        FORCE_HIGH,
        NORMAL;

        public static HighAlertMode fromDb(String raw) {
            if (raw == null || raw.isBlank()) {
                return AUTO;
            }
            try {
                return HighAlertMode.valueOf(raw.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ex) {
                return AUTO;
            }
        }
    }

    public record SpoilerMediaMeta(
            long mediaId,
            String title,
            String mediaType,
            Integer releaseYear,
            LocalDate releaseDate,
            LocalDate lastAirDate,
            String topCharacters,
            String keywords,
            String seriesStatus,
            HighAlertMode spoilerAlertMode,
            LocalDate spoilerAlertUntil,
            String posterPath,
            Double popularity
    ) {
        public boolean isSeries() {
            if (mediaType == null) return false;
            String upper = mediaType.trim().toUpperCase(Locale.ROOT);
            return "SERIES".equals(upper) || "TV".equals(upper);
        }
    }

    public record RiskAssessment(int score, RiskLevel level, List<String> matchedClues) {
        public static final RiskAssessment CLEAR = new RiskAssessment(0, RiskLevel.NONE, List.of());

        public String cluesCsv() {
            if (matchedClues == null || matchedClues.isEmpty()) {
                return null;
            }
            String joined = String.join(" | ", matchedClues);
            return joined.length() <= 255 ? joined : joined.substring(0, 255);
        }
    }

    public record PrePostEvaluation(
            boolean requiresConfirmation,
            boolean autoPreShield,
            RiskAssessment risk,
            String nudgeMessage
    ) {
        public static final PrePostEvaluation ALLOW = new PrePostEvaluation(false, false, RiskAssessment.CLEAR, null);
    }

    public record TargetSnapshot(
            TargetType targetType,
            long targetId,
            long authorId,
            String authorName,
            int authorTrustScore,
            long mediaId,
            Long episodeId,
            int checkpointSeason,
            int checkpointEpisode,
            boolean containsSpoilers,
            String contentText,
            String archivedSpoilerText,
            int reportCount,
            double reportWeightSum,
            boolean quarantined,
            ModerationStatus moderationStatus,
            LocalDateTime contentUpdatedAt,
            SpoilerMediaMeta media
    ) {
        public boolean isAlreadySpoilerProtected() {
            if (targetType == TargetType.DISCUSSION_POST) {
                return checkpointSeason > 0 || checkpointEpisode > 0;
            }
            return containsSpoilers;
        }
    }

    public record PendingReporterRow(
            long reportId,
            long reporterId,
            String reporterName,
            int reporterTrustScore,
            ReasonCategory reasonCategory,
            Integer suggestedSeason,
            Integer suggestedEpisode,
            double reportWeight,
            LocalDateTime createdAt
    ) {
    }

    public record TrustDeltaCommand(
            long userId,
            Long actorId,
            int delta,
            String eventType,
            String summary,
            Long relatedMediaId,
            Long relatedReportId
    ) {
    }

    public record ReportWriteResult(
            boolean accepted,
            String rejectMessage,
            long reportId,
            int pendingCount,
            double pendingWeightSum,
            boolean autoQuarantinedNow
    ) {
    }

    public record TrustStandingView(
            int score,
            TrustTier tier,
            int progressPercent,
            int pointsToNextTier,
            String nextTierLabel,
            int helpfulReportsCount
    ) {
    }

    public record TrustEventRow(
            long id,
            int delta,
            int resultingScore,
            String eventType,
            String summary,
            Long relatedMediaId,
            String mediaTitle,
            String formattedTime
    ) {
        public String deltaLabel() {
            return delta > 0 ? "+" + delta : String.valueOf(delta);
        }
    }

    public record CheckpointOption(String key, String label) {
    }

    public record FlaggedOwnItemView(
            TargetType targetType,
            long targetId,
            long mediaId,
            String mediaTitle,
            boolean series,
            String currentLocationLabel,
            String contentExcerpt,
            ModerationStatus status,
            int reportCount,
            String suggestedCheckpointKey,
            List<CheckpointOption> fixOptions,
            String detailUrl
    ) {
    }

    public record SubmittedReportView(
            long reportId,
            TargetType targetType,
            long targetId,
            long mediaId,
            String mediaTitle,
            ReasonCategory reasonCategory,
            String resolutionStatus,
            ResolutionAction resolutionAction,
            String statusLabel,
            String statusTone,
            String formattedTime,
            String detailUrl
    ) {
    }

    public record HighAlertMediaCard(
            long mediaId,
            String title,
            String mediaType,
            Integer releaseYear,
            String resolvedPosterUrl,
            String alertReasonLabel,
            HighAlertMode alertMode,
            LocalDate alertUntil,
            String discussionUrl,
            String reviewsUrl
    ) {
    }

    public record ShieldHubPageView(
            TrustStandingView standing,
            List<FlaggedOwnItemView> flaggedOwnItems,
            List<SubmittedReportView> submittedReports,
            List<TrustEventRow> trustLedger,
            List<HighAlertMediaCard> highAlertTitles,
            String activeView,
            boolean canModerate,
            int pendingTriageCount
    ) {
    }

    public record ModerationCaseView(
            TargetType targetType,
            long targetId,
            long mediaId,
            String mediaTitle,
            boolean series,
            String resolvedPosterUrl,
            long authorId,
            String authorName,
            int authorTrustScore,
            String authorTierLabel,
            String currentLocationLabel,
            String contentText,
            String archivedSpoilerText,
            ModerationStatus status,
            String statusLabel,
            String statusTone,
            int reportCount,
            double reportWeightSum,
            boolean highAlertMedia,
            int riskScore,
            RiskLevel riskLevel,
            List<String> riskClues,
            List<String> reasonSummaries,
            String suggestedCheckpointKey,
            List<CheckpointOption> checkpointOptions,
            String resolvedSummary,
            String formattedTimestamp,
            String detailUrl
    ) {
        public boolean isOpenCase() {
            return status == ModerationStatus.QUARANTINED
                    || status == ModerationStatus.PRE_SHIELDED
                    || (status == ModerationStatus.CLEAN && reportCount > 0);
        }
    }

    public record ModeratorDeskPageView(
            String activeTab,
            String sourceFilter,
            String searchQuery,
            int needsTriageCount,
            int quarantinedCount,
            int preShieldedCount,
            int highAlertCount,
            List<ModerationCaseView> cases,
            List<HighAlertMediaCard> highAlertTitles,
            List<HighAlertMediaCard> pinCandidates
    ) {
    }

    public record ActionOutcome(
            boolean success,
            String message,
            boolean autoQuarantined
    ) {
        public static ActionOutcome ok(String msg) {
            return new ActionOutcome(true, msg, false);
        }

        public static ActionOutcome fail(String msg) {
            return new ActionOutcome(false, msg, false);
        }
    }
}
