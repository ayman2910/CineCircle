package com.cinecircle.model;

import java.time.LocalDate;
import java.util.List;
import java.util.Locale;

/**
 * Immutable view models, repository projection rows, and formatting helpers for Feature F10
 * (Personal "Watch-Wrapped" Stats &amp; Habit Dashboard).
 */
public final class WatchWrappedViewModels {

    private WatchWrappedViewModels() {
    }

    /**
     * Formats a runtime total in minutes as {@code "0m"}, {@code "45m"}, or {@code "Xh Ym"}.
     * Negative values are clamped to {@code 0}.
     */
    public static String formatDurationMinutes(int totalMinutes) {
        int clamped = Math.max(0, totalMinutes);
        if (clamped < 60) {
            return clamped + "m";
        }
        int hours = clamped / 60;
        int minutes = clamped % 60;
        return hours + "h " + minutes + "m";
    }

    public static double roundToOneDecimal(double value) {
        return Math.round(value * 10.0) / 10.0;
    }

    public static double roundToTwoDecimals(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    /**
     * Formats a signed rating delta to 2 decimals ({@code +0.42}, {@code -0.35}, {@code 0.00}),
     * or {@code "—"} when {@code null}.
     */
    public static String formatSignedDelta(Double delta) {
        if (delta == null) {
            return "\u2014";
        }
        if (Math.abs(delta) < 0.005) {
            return "0.00";
        }
        return String.format(Locale.ROOT, "%+.2f", delta);
    }

    /**
     * Delegates TMDB poster path resolution to {@link Review#resolvePosterUrl(String)}.
     */
    public static String resolvePosterUrl(String posterPath) {
        return Review.resolvePosterUrl(posterPath);
    }

    public record PeriodSelection(
            String mode,
            Integer year,
            String label,
            LocalDate startDate,
            LocalDate endDate
    ) {
    }

    public record CoreMetricsRow(
            int lifetimeWatchLogs,
            int totalWatchLogs,
            int uniqueTitles,
            int movieWatchLogs,
            int uniqueMovies,
            int seriesWatchLogs,
            int uniqueSeries,
            int rewatchCount,
            int weekendWatchLogs,
            int totalMinutes,
            int movieMinutes,
            int seriesReviewMinutes,
            Double userAvgOverall,
            Double userAvgStory,
            Double userAvgActing,
            Double userAvgVisuals,
            Double userAvgMusic,
            Double userAvgRewatch,
            Double communityAvgOverall,
            Double sameTitlesCommunityAvg,
            Double communityAvgStory,
            Double communityAvgActing,
            Double communityAvgVisuals,
            Double communityAvgMusic,
            Double communityAvgRewatch,
            int communityRatedPairs,
            int communityReviewerCount
    ) {
        public static CoreMetricsRow empty() {
            return new CoreMetricsRow(
                    0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0,
                    null, null, null, null, null, null,
                    null, null, null, null, null, null, null,
                    0, 0
            );
        }
    }

    public record GenreStatRow(
            String genreName,
            int watchCount,
            int uniqueTitles,
            int totalMinutes,
            Double avgScore
    ) {
    }

    public record GenreStatView(
            int rank,
            String genreName,
            int watchCount,
            int uniqueTitles,
            int totalMinutes,
            double totalHours,
            String formattedDuration,
            int sharePercent,
            int barWidthPercent,
            Double avgScore
    ) {
    }

    public record CategoryComparison(
            String key,
            String label,
            int weightPercent,
            Double userAvg,
            Double communityAvg,
            Double delta,
            String formattedDelta,
            int userBarPercent,
            int communityBarPercent
    ) {
    }

    public record RadarVertex(
            String key,
            String label,
            String labelAnchor,
            double axisX,
            double axisY,
            double labelX,
            double labelY,
            double userX,
            double userY,
            double communityX,
            double communityY,
            Double userScore,
            Double communityScore
    ) {
    }

    public record RadarChartData(
            List<RadarVertex> vertices,
            String userPolygonPoints,
            String communityPolygonPoints,
            List<String> gridPolygons,
            String signatureCategory,
            Double signatureScore,
            String toughestCategory,
            Double toughestScore
    ) {
    }

    public record CadenceRawRow(
            int year,
            int month,
            LocalDate watchDate,
            int watchCount,
            int rewatchCount,
            int totalMinutes
    ) {
    }

    public record CadenceBar(
            String key,
            String shortLabel,
            String fullLabel,
            int watchCount,
            int rewatchCount,
            int totalMinutes,
            String formattedDuration,
            int barHeightPercent,
            double svgBarX,
            double svgBarWidth,
            double svgBarY,
            double svgBarHeight,
            double svgLabelX,
            boolean peak
    ) {
    }

    public record CadenceSeries(
            String subtitle,
            List<CadenceBar> bars,
            int activeBuckets,
            int totalBuckets,
            int windowWatchCount,
            boolean partialLifetimeWindow,
            String peakLabel,
            int peakWatches,
            String peakDuration,
            boolean hasActivity
    ) {
    }

    public record HighlightRawRow(
            String rowType,
            Long mediaId,
            String title,
            String mediaType,
            String genre,
            Integer releaseYear,
            int runtimeMinutes,
            String posterPath,
            Double overallScore,
            Double peerAvgScore,
            int itemCount,
            LocalDate watchedDate,
            String labelValue
    ) {
    }

    public record SpotlightCard(
            String badgeLabel,
            String statCaption,
            Long mediaId,
            String title,
            String mediaType,
            String genre,
            Integer releaseYear,
            int runtimeMinutes,
            String resolvedPosterUrl,
            Double score,
            LocalDate watchedDate,
            String reviewUrl,
            String diaryUrl,
            String platformUrl
    ) {
    }

    public record WrappedArchetype(
            String title,
            String tagline,
            String badgeCode
    ) {
    }

    public record SpicyTakeCard(
            Long mediaId,
            String title,
            String mediaType,
            Integer releaseYear,
            String resolvedPosterUrl,
            double userScore,
            double peerAvgScore,
            int peerCount,
            double delta,
            String formattedDelta,
            String stanceLabel,
            String caption,
            String reviewUrl
    ) {
    }

    public record VibeTagStat(
            String tag,
            int watchCount
    ) {
    }

    public record LanguageStat(
            String code,
            String label,
            int watchCount,
            int sharePercent
    ) {
    }

    public record LifetimeStandingRow(
            int trustScore,
            int activeChallengesCount,
            int challengeBadgesEarned,
            int goldChallengesCount,
            int milestonesEarned
    ) {
        public static LifetimeStandingRow empty() {
            return new LifetimeStandingRow(100, 0, 0, 0, 0);
        }
    }

    public record LifetimeStandingSummary(
            int trustScore,
            String trustTierLabel,
            String trustToneClass,
            int activeChallengesCount,
            int challengeBadgesEarned,
            int goldChallengesCount,
            int milestonesEarned
    ) {
        public static LifetimeStandingSummary empty() {
            return new LifetimeStandingSummary(100, "Trusted Member", "is-accent", 0, 0, 0, 0);
        }
    }

    public record CinemaNightHabit(
            String peakDayName,
            int peakDayCount,
            int weekendWatchLogs,
            int weekendPercent,
            String habitTitle
    ) {
    }

    public record TicketReceipt(
            String serialCode,
            String holderName,
            String periodLabel,
            String archetypeTitle,
            String totalWatchesLabel,
            String screenTimeLabel,
            String topGenresLabel,
            String signatureVibeLabel,
            String crownJewelTitle,
            String criticScoreLabel,
            String shareableText
    ) {
    }

    public record HabitHighlights(
            List<SpotlightCard> spotlights,
            SpicyTakeCard spicyTake,
            List<VibeTagStat> topVibes,
            CinemaNightHabit cinemaNight,
            String topCountry,
            int topCountryCount,
            String topDecade,
            int topDecadeCount,
            String topDirector,
            int topDirectorCount,
            String topActor,
            int topActorCount,
            List<LanguageStat> languagesWatched,
            int distinctLanguageCount
    ) {
        public boolean hasCinemaDna() {
            return topDirector != null || topActor != null
                    || (languagesWatched != null && !languagesWatched.isEmpty());
        }
    }

    public record CriticPersona(
            String title,
            String description,
            String toneClass
    ) {
    }

    public record SeriesProgressSummary(
            int trackedSeriesCount,
            int completedSeriesCount,
            int watchingSeriesCount,
            int totalWatchedEpisodes,
            int totalEpisodeMinutes,
            String formattedEpisodeTime,
            double totalEpisodeHours
    ) {
        public static SeriesProgressSummary empty() {
            return new SeriesProgressSummary(0, 0, 0, 0, 0, "0m", 0.0);
        }
    }

    public record WatchWrappedDashboard(
            PeriodSelection period,
            List<Integer> availableYears,
            boolean hasLifetimeActivity,
            boolean hasPeriodActivity,
            int lifetimeWatchLogs,
            int totalWatchLogs,
            int uniqueTitles,
            int movieWatchLogs,
            int uniqueMovies,
            int seriesWatchLogs,
            int uniqueSeries,
            int rewatchCount,
            int rewatchRatePercent,
            int totalMinutes,
            double totalHours,
            String formattedTotalTime,
            String formattedMovieTime,
            String formattedSeriesReviewTime,
            String runtimeEquivalent,
            Double userAvgOverall,
            Double communityAvgOverall,
            Double ratingDelta,
            String formattedRatingDelta,
            Double sameTitlesCommunityAvg,
            String formattedSameTitlesDelta,
            int communityRatedPairs,
            int communityReviewerCount,
            CriticPersona criticPersona,
            WrappedArchetype archetype,
            List<CategoryComparison> categoryComparisons,
            RadarChartData radarChart,
            List<GenreStatView> topThreeGenres,
            List<GenreStatView> genreDistribution,
            String topGenreName,
            CadenceSeries cadence,
            HabitHighlights highlights,
            TicketReceipt ticketReceipt,
            SeriesProgressSummary seriesProgress,
            LifetimeStandingSummary lifetimeStanding
    ) {
    }
}
