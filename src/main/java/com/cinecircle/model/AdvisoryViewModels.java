package com.cinecircle.model;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * View models and domain enums for Feature F15 (Parent / Family Content &amp; Trigger-Warning Filter).
 */
public final class AdvisoryViewModels {

    private AdvisoryViewModels() {
    }

    public enum AdvisoryCategory {
        FAMILY_SAFE(
                "FAMILY_SAFE",
                "Family-Safe / Living Room",
                "Family-Safe",
                "Safe for Family",
                "Not Family-Safe",
                "Comfortable to play on the living-room TV with parents or mixed ages."
        ),
        AWKWARD_SCENES(
                "AWKWARD_SCENES",
                "Awkward / Intimate Scenes",
                "Awkward Scenes",
                "Clear (None)",
                "Warning (Present)",
                "Intimate, nudity, or uncomfortable romance scenes when watching with family."
        ),
        JUMP_SCARES(
                "JUMP_SCARES",
                "Jump Scares / Horror Jolts",
                "Jump Scares",
                "Clear (None)",
                "Warning (Present)",
                "Sudden loud scares, startle moments, or intense horror jolts."
        ),
        EXTREME_VIOLENCE(
                "EXTREME_VIOLENCE",
                "Extreme Violence / Gore",
                "Extreme Violence",
                "Clear (None)",
                "Warning (Present)",
                "Graphic violence, heavy gore, or disturbing brutality."
        );

        private final String code;
        private final String label;
        private final String shortLabel;
        private final String safeOptionLabel;
        private final String warnOptionLabel;
        private final String description;

        AdvisoryCategory(String code,
                         String label,
                         String shortLabel,
                         String safeOptionLabel,
                         String warnOptionLabel,
                         String description) {
            this.code = code;
            this.label = label;
            this.shortLabel = shortLabel;
            this.safeOptionLabel = safeOptionLabel;
            this.warnOptionLabel = warnOptionLabel;
            this.description = description;
        }

        public String code() {
            return code;
        }

        public String label() {
            return label;
        }

        public String shortLabel() {
            return shortLabel;
        }

        public String safeOptionLabel() {
            return safeOptionLabel;
        }

        public String warnOptionLabel() {
            return warnOptionLabel;
        }

        public String description() {
            return description;
        }

        public static Optional<AdvisoryCategory> fromCode(String raw) {
            if (raw == null || raw.isBlank()) {
                return Optional.empty();
            }
            String normalized = raw.trim().toUpperCase(Locale.ROOT);
            for (AdvisoryCategory category : values()) {
                if (category.code.equals(normalized)) {
                    return Optional.of(category);
                }
            }
            return Optional.empty();
        }
    }

    public enum TriggerStatus {
        CLEAR("Clear", "is-clear"),
        MILD("Mild caution", "is-mild"),
        FLAGGED("Flagged", "is-flagged"),
        UNVOTED("Unvoted", "is-unvoted");

        private final String label;
        private final String toneClass;

        TriggerStatus(String label, String toneClass) {
            this.label = label;
            this.toneClass = toneClass;
        }

        public String label() {
            return label;
        }

        public String toneClass() {
            return toneClass;
        }
    }

    public enum CertificationTier {
        SAFE("Family-Safe Rating", "is-cert-safe"),
        TEEN("Parental Guidance", "is-cert-teen"),
        MATURE("Mature Rating", "is-cert-mature"),
        UNRATED("Unrated", "is-cert-unrated");

        private final String label;
        private final String toneClass;

        CertificationTier(String label, String toneClass) {
            this.label = label;
            this.toneClass = toneClass;
        }

        public String label() {
            return label;
        }

        public String toneClass() {
            return toneClass;
        }
    }

    public record LanguageOption(String code, String label) {
    }

    public enum SafetyVerdict {
        VERIFIED_SAFE("Verified Family-Safe", "is-safe", 1),
        TMDB_BASELINE_SAFE("TMDB Estimate", "is-estimate", 2),
        CAUTION_MIXED("Mixed / Caution", "is-caution", 3),
        UNVERIFIED("Needs Votes", "is-unvoted", 4),
        NOT_FAMILY_SAFE("Not Family-Safe", "is-unsafe", 5);

        private final String label;
        private final String toneClass;
        private final int sortRank;

        SafetyVerdict(String label, String toneClass, int sortRank) {
            this.label = label;
            this.toneClass = toneClass;
            this.sortRank = sortRank;
        }

        public String label() {
            return label;
        }

        public String toneClass() {
            return toneClass;
        }

        public int sortRank() {
            return sortRank;
        }
    }

    public enum AudiencePreset {
        ALL("all", "All Titles"),
        PARENTS("parents", "With Parents"),
        KIDS("kids", "With Kids"),
        LATE_NIGHT("late-night", "Late-Night Chill"),
        NEEDS_VOTES("needs-votes", "Needs Votes"),
        CUSTOM("custom", "Custom Filters");

        private final String code;
        private final String label;

        AudiencePreset(String code, String label) {
            this.code = code;
            this.label = label;
        }

        public String code() {
            return code;
        }

        public String label() {
            return label;
        }

        public static AudiencePreset fromCode(String raw) {
            if (raw == null || raw.isBlank()) {
                return ALL;
            }
            String normalized = raw.trim().toLowerCase(Locale.ROOT);
            for (AudiencePreset preset : values()) {
                if (preset.code.equals(normalized)) {
                    return preset;
                }
            }
            return ALL;
        }
    }

    public record RawMediaAdvisoryRow(
            Long mediaId,
            String title,
            String mediaType,
            String genre,
            String country,
            Integer releaseYear,
            int runtimeMinutes,
            String vibeTags,
            String posterPath,
            String overview,
            boolean familySafe,
            int familySafeYes,
            int familySafeNo,
            int awkwardClear,
            int awkwardWarn,
            int jumpScaresClear,
            int jumpScaresWarn,
            int violenceClear,
            int violenceWarn,
            int totalVoterCount,
            int verifiedWatcherVoterCount,
            Boolean userFamilySafeVote,
            Boolean userAwkwardVote,
            Boolean userJumpScaresVote,
            Boolean userViolenceVote,
            boolean inWatchlist,
            boolean watchedByUser,
            String ownedPlatforms,
            String certification,
            String originalLanguage
    ) {
        public RawMediaAdvisoryRow(Long mediaId,
                                   String title,
                                   String mediaType,
                                   String genre,
                                   String country,
                                   Integer releaseYear,
                                   int runtimeMinutes,
                                   String vibeTags,
                                   String posterPath,
                                   String overview,
                                   boolean familySafe,
                                   int familySafeYes,
                                   int familySafeNo,
                                   int awkwardClear,
                                   int awkwardWarn,
                                   int jumpScaresClear,
                                   int jumpScaresWarn,
                                   int violenceClear,
                                   int violenceWarn,
                                   int totalVoterCount,
                                   int verifiedWatcherVoterCount,
                                   Boolean userFamilySafeVote,
                                   Boolean userAwkwardVote,
                                   Boolean userJumpScaresVote,
                                   Boolean userViolenceVote,
                                   boolean inWatchlist,
                                   boolean watchedByUser,
                                   String ownedPlatforms) {
            this(
                    mediaId, title, mediaType, genre, country, releaseYear, runtimeMinutes,
                    vibeTags, posterPath, overview, familySafe, familySafeYes, familySafeNo,
                    awkwardClear, awkwardWarn, jumpScaresClear, jumpScaresWarn,
                    violenceClear, violenceWarn, totalVoterCount, verifiedWatcherVoterCount,
                    userFamilySafeVote, userAwkwardVote, userJumpScaresVote, userViolenceVote,
                    inWatchlist, watchedByUser, ownedPlatforms, null, null
            );
        }
    }

    public record FamilySafeCounts(int safeVotes, int totalVotes) {
    }

    public record CategoryTally(
            AdvisoryCategory category,
            int safeVotes,
            int unsafeVotes,
            int totalVotes,
            int safePercent,
            int flagPercent,
            TriggerStatus status,
            Boolean userVote,
            boolean lowSample
    ) {
        public String userChoiceValue() {
            if (userVote == null) {
                return "CLEAR";
            }
            return userVote ? "SAFE" : "WARN";
        }
    }

    public record MediaAdvisorySummary(
            Long mediaId,
            String title,
            String mediaType,
            boolean series,
            String genre,
            String country,
            Integer releaseYear,
            int runtimeMinutes,
            List<String> vibeTagList,
            String resolvedPosterUrl,
            String overview,
            boolean familySafe,
            SafetyVerdict verdict,
            CategoryTally familySafeTally,
            CategoryTally awkwardTally,
            CategoryTally jumpScaresTally,
            CategoryTally violenceTally,
            int totalVoterCount,
            int verifiedWatcherVoterCount,
            int userVotedCategoryCount,
            boolean inWatchlist,
            boolean watchedByUser,
            boolean streamableOnOwnedPlan,
            String ownedPlatformsLabel,
            String officialCertification,
            CertificationTier certificationTier,
            String originalLanguage,
            String languageLabel
    ) {
        public boolean hasOfficialCertification() {
            return officialCertification != null && !officialCertification.isBlank();
        }

        public String advisoryDetailUrl() {
            return "/advisories/media/" + mediaId;
        }

        public String platformDetailUrl() {
            return "/platforms/media/" + mediaId;
        }

        public String reviewDetailUrl() {
            return "/reviews/media/" + mediaId;
        }

        public String episodeTrackerUrl() {
            return series ? "/episodes/" + mediaId : null;
        }

        public boolean hasActiveTriggerFlag() {
            return awkwardTally.status() == TriggerStatus.FLAGGED
                    || jumpScaresTally.status() == TriggerStatus.FLAGGED
                    || violenceTally.status() == TriggerStatus.FLAGGED;
        }

        public boolean needsMoreVotes() {
            return familySafeTally.totalVotes() == 0 || totalVoterCount < 3;
        }
    }

    public record AdvisoryHubStats(
            int totalCatalogTitles,
            int verifiedSafeCount,
            int tmdbBaselineSafeCount,
            int flaggedTriggerCount,
            int unvotedCount,
            int userContributedTitles,
            int watchedUnvotedCount,
            int watchlistSafeCount,
            int watchlistTotalCount
    ) {
    }

    public record AdvisoryFilterState(
            AudiencePreset preset,
            String scope,
            String search,
            String mediaType,
            String genre,
            String language,
            boolean familySafeOnly,
            boolean excludeAwkward,
            boolean excludeJumpScares,
            boolean excludeViolence,
            boolean strictClearOnly,
            boolean onlyOwnedPlans,
            String sortBy,
            int page
    ) {
        public boolean hasAnyTriggerFilter() {
            return excludeAwkward || excludeJumpScares || excludeViolence;
        }

        public boolean hasActiveFilters() {
            return preset != AudiencePreset.ALL
                    || !"all".equals(scope)
                    || (search != null && !search.isBlank())
                    || (mediaType != null && !mediaType.isBlank() && !"ALL".equals(mediaType))
                    || (genre != null && !genre.isBlank())
                    || (language != null && !language.isBlank())
                    || familySafeOnly
                    || hasAnyTriggerFilter()
                    || strictClearOnly
                    || onlyOwnedPlans;
        }
    }

    public record AdvisoryCatalogPage(
            List<MediaAdvisorySummary> items,
            List<MediaAdvisorySummary> quickVerifyCandidates,
            List<String> availableGenres,
            List<LanguageOption> availableLanguages,
            AdvisoryHubStats stats,
            AdvisoryFilterState filters,
            int totalFilteredCount,
            int currentPage,
            int totalPages,
            int showingFrom,
            int showingTo,
            boolean hasPrevious,
            boolean hasNext
    ) {
    }

    public record AdvisoryDetailView(
            MediaAdvisorySummary summary,
            List<CategoryTally> triggerTallies,
            int votesNeededForSafe,
            boolean hasCommunityFamilySafeVotes,
            String thresholdHeadline,
            String thresholdSubtext,
            boolean showConsistencyHint,
            boolean baselineFamilySafe
    ) {
    }

    public record BallotSubmission(
            String familySafeChoice,
            String awkwardChoice,
            String jumpScaresChoice,
            String violenceChoice
    ) {
    }

    public record BallotOutcome(
            Long mediaId,
            String mediaTitle,
            boolean familySafeTouched,
            boolean familySafeBefore,
            boolean familySafeAfter,
            int safeVotes,
            int totalVotes,
            int safePercent,
            int savedCount,
            int clearedCount
    ) {
    }

    public static List<String> parseVibeTags(String vibeTags) {
        if (vibeTags == null || vibeTags.isBlank()) {
            return List.of();
        }
        Map<String, String> unique = new LinkedHashMap<>();
        for (String part : vibeTags.split(",")) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) {
                unique.putIfAbsent(trimmed.toLowerCase(Locale.ROOT), trimmed);
            }
        }
        return new ArrayList<>(unique.values());
    }

    public static String resolvePosterUrl(String posterPath) {
        return Review.resolvePosterUrl(posterPath);
    }
}
