package com.cinecircle.model;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Immutable data projections and Thymeleaf view models for F20 Seasonal Watch Challenges & Milestone Badges.
 */
public final class ChallengeViewModels {

    private ChallengeViewModels() {
    }

    public enum ChallengeFormat {
        TIERED, BINGO, VARIETY;

        public static ChallengeFormat fromDb(String raw) {
            if (raw == null || raw.isBlank()) {
                return TIERED;
            }
            return switch (raw.trim().toUpperCase(Locale.ROOT)) {
                case "BINGO" -> BINGO;
                case "VARIETY" -> VARIETY;
                default -> TIERED;
            };
        }
    }

    public enum ChallengeMetric {
        TITLES, DISTINCT_COUNTRIES, SERIES_FINISHED;

        public static ChallengeMetric fromDb(String raw) {
            if (raw == null || raw.isBlank()) {
                return TITLES;
            }
            return switch (raw.trim().toUpperCase(Locale.ROOT)) {
                case "DISTINCT_COUNTRIES" -> DISTINCT_COUNTRIES;
                case "SERIES_FINISHED" -> SERIES_FINISHED;
                default -> TITLES;
            };
        }
    }

    public enum RewatchPolicy {
        ALLOW, FIRST_WATCH_ONLY, REWATCH_ONLY;

        public static RewatchPolicy fromDb(String raw) {
            if (raw == null || raw.isBlank()) {
                return ALLOW;
            }
            return switch (raw.trim().toUpperCase(Locale.ROOT)) {
                case "EXCLUDE", "FIRST_WATCH_ONLY" -> FIRST_WATCH_ONLY;
                case "ONLY", "REWATCH_ONLY" -> REWATCH_ONLY;
                default -> ALLOW;
            };
        }
    }

    public enum TierLevel {
        NONE(0, "Locked", "locked"),
        BRONZE(1, "Bronze", "bronze"),
        SILVER(2, "Silver", "silver"),
        GOLD(3, "Gold", "gold");

        private final int rank;
        private final String label;
        private final String tone;

        TierLevel(int rank, String label, String tone) {
            this.rank = rank;
            this.label = label;
            this.tone = tone;
        }

        public int rank() { return rank; }
        public String label() { return label; }
        public String tone() { return tone; }
        public boolean isEarned() { return rank > 0; }

        public static TierLevel fromDb(String raw, boolean legacyBadgeUnlocked) {
            if (raw != null && !raw.isBlank()) {
                return switch (raw.trim().toUpperCase(Locale.ROOT)) {
                    case "GOLD" -> GOLD;
                    case "SILVER" -> SILVER;
                    case "BRONZE" -> BRONZE;
                    default -> legacyBadgeUnlocked ? GOLD : NONE;
                };
            }
            return legacyBadgeUnlocked ? GOLD : NONE;
        }

        public static TierLevel max(TierLevel a, TierLevel b) {
            if (a == null) return b != null ? b : NONE;
            if (b == null) return a;
            return a.rank >= b.rank ? a : b;
        }

        public String toDbValue() {
            return this == NONE ? null : name();
        }
    }

    public enum SeasonWindowState {
        UPCOMING("Upcoming", "upcoming"),
        LIVE("Live Season", "live"),
        ENDED("Ended", "ended");

        private final String label;
        private final String code;

        SeasonWindowState(String label, String code) {
            this.label = label;
            this.code = code;
        }

        public String label() { return label; }
        public String code() { return code; }
    }

    // --- Repository Projections ---

    public record ChallengeRow(
            long id,
            String title,
            String description,
            String legacyRequiredGenre,
            Integer legacyMaxRuntime,
            int requiredCount,
            String badgeName,
            ChallengeFormat format,
            String seasonLabel,
            LocalDate startDate,
            LocalDate endDate,
            Integer tierBronze,
            Integer tierSilver,
            Integer tierGold,
            String badgeIcon,
            boolean published,
            Long sourceChallengeId
    ) {}

    public record CriterionRow(
            long id,
            long challengeId,
            int position,
            String label,
            ChallengeMetric metric,
            String genre,
            String country,
            String region,
            String originalLanguage,
            String director,
            String mediaType,
            Integer minYear,
            Integer maxYear,
            Integer minRuntime,
            Integer maxRuntime,
            String vibeTag,
            boolean familySafeOnly,
            boolean ownedPlatformOnly,
            boolean poolOnly,
            RewatchPolicy rewatchPolicy,
            Integer minReviewChars,
            int requiredCount
    ) {}

    public record UserChallengeRow(
            long userId,
            long challengeId,
            int completedCount,
            boolean badgeUnlocked,
            boolean active,
            LocalDateTime joinedAt,
            TierLevel currentTier,
            LocalDateTime tierEarnedAt,
            boolean celebrated,
            Set<Long> baselineSeriesIds
    ) {}

    public record ChallengeBundle(
            ChallengeRow challenge,
            List<CriterionRow> criteria,
            Set<Long> poolMediaIds,
            UserChallengeRow membership,
            int activeParticipantCount,
            int goldEarnerCount,
            int anyTierEarnerCount
    ) {}

    public record UserWatchLogRow(
            long reviewId,
            MediaItem media,
            LocalDate watchedDate,
            LocalDateTime createdAt,
            boolean rewatch,
            int reviewCharCount,
            double overallScore,
            boolean onOwnedPlatform,
            boolean wasOnWatchlistBefore
    ) {}

    public record CompletedSeriesRow(
            long seriesMediaId,
            String title,
            String posterPath,
            String genre,
            String country,
            String originalLanguage,
            LocalDateTime completedAt
    ) {}

    public record EarnedMilestoneRow(
            String code,
            LocalDateTime earnedAt,
            boolean celebrated,
            String detailNote
    ) {}

    public record PinnedBadgeRow(
            int slot,
            String badgeKey
    ) {}

    public record CrossFeatureSignals(
            List<CompletedSeriesRow> completedSeries,
            int episodeMinutesWatched,
            int discussionPostCount,
            int advisoryMediaCount,
            int completedFranchiseCount,
            List<EarnedMilestoneRow> earnedMilestones,
            List<PinnedBadgeRow> pinnedBadges,
            int activeWatchersCount
    ) {}

    public record CatalogCandidateRow(
            MediaItem media,
            boolean onOwnedPlatform,
            boolean inActiveWatchlist,
            Double circleAvgScore,
            int circleRatingCount
    ) {}

    public record FinisherRow(
            long userId,
            String userName,
            TierLevel tier,
            LocalDateTime earnedAt,
            int completedCount
    ) {}

    public record ChallengeSyncPatch(
            long challengeId,
            int completedCount,
            boolean badgeUnlocked,
            String currentTierDb,
            LocalDateTime tierEarnedAt,
            boolean celebrated
    ) {}

    public record MilestoneSyncPatch(
            String code,
            LocalDateTime earnedAt,
            boolean celebrated,
            String detailNote
    ) {}

    // --- Thymeleaf View Models ---

    public record UnlockToastView(
            String badgeKey,
            String badgeName,
            String subtitle,
            String tierTone,
            String tierLabel,
            String badgeIcon
    ) {}

    public record PaceView(
            String headline,
            String subtext,
            long daysRemaining,
            int neededForNextTier,
            String nextTierLabel
    ) {}

    public record QualifyingWatchView(
            long mediaId,
            String title,
            String mediaType,
            boolean series,
            String posterUrl,
            String watchedLabel,
            String whyItCounted
    ) {}

    public record NearMissView(
            long mediaId,
            String title,
            boolean series,
            String reason
    ) {}

    public record HelpMeFinishPickView(
            MediaItem media,
            String posterUrl,
            boolean series,
            boolean onOwnedPlatform,
            boolean inActiveWatchlist,
            String circleScoreLabel,
            String matchHighlight,
            int criterionPosition,
            String trailerUrl
    ) {
        public HelpMeFinishPickView(MediaItem media,
                                    String posterUrl,
                                    boolean series,
                                    boolean onOwnedPlatform,
                                    boolean inActiveWatchlist,
                                    String circleScoreLabel,
                                    String matchHighlight,
                                    int criterionPosition) {
            this(media, posterUrl, series, onOwnedPlatform, inActiveWatchlist,
                    circleScoreLabel, matchHighlight, criterionPosition, null);
        }
    }

    public record BingoCellView(
            int position,
            String codeLabel,
            String label,
            boolean filled,
            QualifyingWatchView matchedWatch,
            int eligiblePickCount
    ) {}

    public record BingoLineView(
            String name,
            boolean completed,
            List<Integer> cellPositions
    ) {}

    public record PinnedSlotView(
            int slot,
            boolean occupied,
            String badgeKey,
            String badgeName,
            String badgeIcon,
            String tierTone,
            String tierLabel,
            String subtitle
    ) {}

    public record FinisherView(
            long userId,
            String userName,
            String initials,
            TierLevel tier,
            String earnedDateLabel
    ) {}

    public record ChallengeCardView(
            long id,
            String title,
            String description,
            String badgeName,
            String badgeIcon,
            ChallengeFormat format,
            boolean bingo,
            String seasonLabel,
            String dateRangeLabel,
            SeasonWindowState windowState,
            boolean joined,
            boolean canJoin,
            boolean canLeave,
            int liveProgress,
            int bronzeTarget,
            int silverTarget,
            int goldTarget,
            String progressUnitLabel,
            int progressPercent,
            double ringDashOffset,
            TierLevel liveTier,
            TierLevel permanentTier,
            String permanentEarnedDateLabel,
            boolean progressBelowPermanentTier,
            PaceView pace,
            int activeParticipantCount,
            int goldEarnerCount,
            List<BingoCellView> bingoCells,
            int completedBingoLines,
            List<QualifyingWatchView> previewWatches
    ) {}

    public record MilestoneBadgeView(
            String code,
            String badgeKey,
            String title,
            String description,
            String categoryLabel,
            String badgeIcon,
            boolean earned,
            String earnedDateLabel,
            String detailNote,
            int currentValue,
            int targetValue,
            int progressPercent,
            String progressLabel,
            int earnerCount,
            int rarityPercent,
            String rarityLabel,
            String rarityTone,
            Integer pinnedSlot,
            boolean sharedWithViewer
    ) {}

    public record SeasonalBadgeView(
            long challengeId,
            String badgeKey,
            String badgeName,
            String challengeTitle,
            String seasonLabel,
            String badgeIcon,
            boolean earned,
            TierLevel earnedTier,
            String earnedDateLabel,
            int earnerCount,
            int rarityPercent,
            String rarityLabel,
            String rarityTone,
            Integer pinnedSlot,
            boolean sharedWithViewer
    ) {}

    public record HubPageView(
            String activeTab,
            int liveCount,
            int myActiveCount,
            int upcomingCount,
            int endedCount,
            int totalEarnedBadges,
            int goldBadgesCount,
            List<UnlockToastView> uncelebratedUnlocks,
            List<PinnedSlotView> pinnedShowcase,
            List<MilestoneBadgeView> spotlightMilestones,
            List<ChallengeCardView> displayedChallenges
    ) {}

    public record DetailPageView(
            ChallengeCardView card,
            List<String> rulePills,
            List<BingoCellView> bingoCells,
            List<BingoLineView> bingoLines,
            Integer selectedCell,
            List<QualifyingWatchView> qualifyingWatches,
            List<NearMissView> nearMisses,
            List<HelpMeFinishPickView> helpMeFinishPicks,
            int totalEligibleUnwatchedCount,
            int ownedPlanEligibleCount,
            boolean lowCatalogFeasibility,
            String finaleRecapHeadline,
            String finaleRecapDetail,
            List<FinisherView> recentFinishers,
            boolean canManageChallenges,
            String suggestedNextSeasonLabel,
            String suggestedNextStartDate,
            String suggestedNextEndDate
    ) {}

    public record TrophyCabinetView(
            User targetUser,
            boolean ownCabinet,
            int totalUnlockedCount,
            int totalAvailableCount,
            int goldMedallionCount,
            int sharedWithViewerCount,
            String rarestBadgeLabel,
            List<UnlockToastView> uncelebratedUnlocks,
            List<PinnedSlotView> pinnedShowcase,
            List<SeasonalBadgeView> seasonalBadges,
            List<MilestoneBadgeView> milestoneBadges
    ) {}

    public record MutationResult(
            boolean success,
            String message
    ) {}
}
