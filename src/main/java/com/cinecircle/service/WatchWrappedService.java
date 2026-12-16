package com.cinecircle.service;

import com.cinecircle.model.WatchWrappedViewModels;
import com.cinecircle.model.WatchWrappedViewModels.CadenceBar;
import com.cinecircle.model.WatchWrappedViewModels.CadenceRawRow;
import com.cinecircle.model.WatchWrappedViewModels.CadenceSeries;
import com.cinecircle.model.WatchWrappedViewModels.CategoryComparison;
import com.cinecircle.model.WatchWrappedViewModels.CinemaNightHabit;
import com.cinecircle.model.WatchWrappedViewModels.CoreMetricsRow;
import com.cinecircle.model.WatchWrappedViewModels.CriticPersona;
import com.cinecircle.model.WatchWrappedViewModels.GenreStatRow;
import com.cinecircle.model.WatchWrappedViewModels.GenreStatView;
import com.cinecircle.model.WatchWrappedViewModels.HabitHighlights;
import com.cinecircle.model.WatchWrappedViewModels.HighlightRawRow;
import com.cinecircle.model.WatchWrappedViewModels.LanguageStat;
import com.cinecircle.model.WatchWrappedViewModels.LifetimeStandingRow;
import com.cinecircle.model.WatchWrappedViewModels.LifetimeStandingSummary;
import com.cinecircle.model.WatchWrappedViewModels.PeriodSelection;
import com.cinecircle.model.WatchWrappedViewModels.RadarChartData;
import com.cinecircle.model.WatchWrappedViewModels.RadarVertex;
import com.cinecircle.model.WatchWrappedViewModels.SeriesProgressSummary;
import com.cinecircle.model.WatchWrappedViewModels.SpicyTakeCard;
import com.cinecircle.model.WatchWrappedViewModels.SpotlightCard;
import com.cinecircle.model.WatchWrappedViewModels.TicketReceipt;
import com.cinecircle.model.WatchWrappedViewModels.VibeTagStat;
import com.cinecircle.model.WatchWrappedViewModels.WatchWrappedDashboard;
import com.cinecircle.model.WatchWrappedViewModels.WrappedArchetype;
import com.cinecircle.repository.WatchWrappedRepository;
import org.springframework.stereotype.Service;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Business logic for Feature F10 (Personal "Watch-Wrapped" Stats &amp; Habit Dashboard).
 */
@Service
public class WatchWrappedService {

    public static final int TOP_GENRE_PODIUM_LIMIT = 3;
    public static final int GENRE_DISTRIBUTION_LIMIT = 6;
    public static final int TOP_LANGUAGE_LIMIT = 5;
    public static final int ALL_TIME_CADENCE_MONTHS = 12;
    public static final double RADAR_CENTER_X = 160.0;
    public static final double RADAR_CENTER_Y = 148.0;
    public static final double RADAR_RADIUS = 94.0;

    private static final double RADAR_LABEL_RADIUS = RADAR_RADIUS + 24.0;
    private static final double CADENCE_PLOT_LEFT = 16.0;
    private static final double CADENCE_PLOT_WIDTH = 528.0;
    private static final double CADENCE_PLOT_HEIGHT = 120.0;
    private static final double CADENCE_BASELINE_Y = 136.0;
    private static final double CADENCE_MIN_BAR_HEIGHT = 8.0;

    private static final DateTimeFormatter SHORT_MONTH_YEAR_FMT =
            DateTimeFormatter.ofPattern("MMM yyyy", Locale.ENGLISH);
    private static final DateTimeFormatter SHORT_MONTH_DAY_FMT =
            DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH);

    private final WatchWrappedRepository repository;

    public WatchWrappedService(WatchWrappedRepository repository) {
        this.repository = repository;
    }

    public WatchWrappedDashboard buildDashboard(Long userId,
                                                String viewerName,
                                                String rawPeriod,
                                                String rawYear) {
        return buildDashboard(userId, viewerName, rawPeriod, rawYear, LocalDate.now());
    }

    /**
     * Deterministic clock overload for unit testing and reproducible period window boundaries.
     */
    public WatchWrappedDashboard buildDashboard(Long userId,
                                                String viewerName,
                                                String rawPeriod,
                                                String rawYear,
                                                LocalDate today) {
        LocalDate effectiveToday = today != null ? today : LocalDate.now();
        String safeHolderName = (viewerName == null || viewerName.isBlank())
                ? "CineCircle Member"
                : viewerName.trim();

        // 1. Available watch years -> resolve period filter
        List<Integer> rawYears = repository.findAvailableWatchYears(userId);
        List<Integer> availableYears = rawYears != null ? rawYears : List.of();
        PeriodSelection period = resolvePeriodSelection(rawPeriod, rawYear, availableYears, effectiveToday);

        // 2. Core metrics & global/same-titles benchmarks
        CoreMetricsRow core = repository.findCoreMetrics(userId, period.startDate(), period.endDate());
        if (core == null) {
            core = CoreMetricsRow.empty();
        }

        // 3. F07 read-only TV Series companion + current standing & lifetime trophies (always loaded)
        SeriesProgressSummary seriesProgress = repository.findSeriesProgressSummary(userId);
        if (seriesProgress == null) {
            seriesProgress = SeriesProgressSummary.empty();
        }
        LifetimeStandingSummary lifetimeStanding = buildLifetimeStanding(repository.findLifetimeStanding(userId));

        boolean hasLifetimeActivity = core.lifetimeWatchLogs() > 0;
        boolean hasPeriodActivity = core.totalWatchLogs() > 0;

        // 4. Only execute genre, cadence, and highlights queries when period has activity
        List<GenreStatRow> genreRows = List.of();
        List<CadenceRawRow> cadenceRows = List.of();
        List<HighlightRawRow> highlightRows = List.of();
        if (hasPeriodActivity) {
            List<GenreStatRow> fetchedGenres = repository.findGenreBreakdown(userId, period.startDate(), period.endDate());
            genreRows = fetchedGenres != null ? fetchedGenres : List.of();

            List<CadenceRawRow> fetchedCadence = "30d".equals(period.mode())
                    ? repository.findDailyCadence(userId, period.startDate(), period.endDate())
                    : repository.findMonthlyCadence(userId, period.startDate(), period.endDate());
            cadenceRows = fetchedCadence != null ? fetchedCadence : List.of();

            List<HighlightRawRow> fetchedHighlights = repository.findHabitHighlights(userId, period.startDate(), period.endDate());
            highlightRows = fetchedHighlights != null ? fetchedHighlights : List.of();
        }

        int totalWatchLogs = Math.max(0, core.totalWatchLogs());
        int rewatchCount = Math.max(0, core.rewatchCount());
        int rewatchRatePercent = totalWatchLogs == 0
                ? 0
                : (int) Math.round((rewatchCount * 100.0) / totalWatchLogs);

        int totalMinutes = Math.max(0, core.totalMinutes());
        int movieMinutes = Math.max(0, core.movieMinutes());
        int seriesReviewMinutes = Math.max(0, core.seriesReviewMinutes());
        double totalHours = WatchWrappedViewModels.roundToOneDecimal(totalMinutes / 60.0);
        String formattedTotalTime = WatchWrappedViewModels.formatDurationMinutes(totalMinutes);
        String formattedMovieTime = WatchWrappedViewModels.formatDurationMinutes(movieMinutes);
        String formattedSeriesReviewTime = WatchWrappedViewModels.formatDurationMinutes(seriesReviewMinutes);
        String runtimeEquivalent = buildRuntimeEquivalent(totalMinutes);

        Double userAvgOverall = roundNullableTwo(core.userAvgOverall());
        Double communityAvgOverall = roundNullableTwo(core.communityAvgOverall());
        Double ratingDelta = (userAvgOverall != null && communityAvgOverall != null)
                ? WatchWrappedViewModels.roundToTwoDecimals(userAvgOverall - communityAvgOverall)
                : null;
        String formattedRatingDelta = WatchWrappedViewModels.formatSignedDelta(ratingDelta);

        Double sameTitlesCommunityAvg = roundNullableTwo(core.sameTitlesCommunityAvg());
        Double sameTitlesDelta = (userAvgOverall != null && sameTitlesCommunityAvg != null)
                ? WatchWrappedViewModels.roundToTwoDecimals(userAvgOverall - sameTitlesCommunityAvg)
                : null;
        String formattedSameTitlesDelta = WatchWrappedViewModels.formatSignedDelta(sameTitlesDelta);

        Double peerBenchmarkForPersona = core.communityReviewerCount() > 1 ? communityAvgOverall : null;
        CriticPersona criticPersona = classifyCriticPersona(userAvgOverall, peerBenchmarkForPersona);
        List<CategoryComparison> categoryComparisons = buildCategoryComparisons(core);
        RadarChartData radarChart = buildRadarChart(categoryComparisons);

        List<GenreStatView> genreDistribution = buildGenreViews(genreRows);
        List<GenreStatView> topThreeGenres = genreDistribution.size() <= TOP_GENRE_PODIUM_LIMIT
                ? genreDistribution
                : List.copyOf(genreDistribution.subList(0, TOP_GENRE_PODIUM_LIMIT));
        String topGenreName = genreDistribution.isEmpty() ? null : genreDistribution.get(0).genreName();

        CadenceSeries cadence = buildCadenceSeries(period, cadenceRows, totalWatchLogs, effectiveToday);
        HabitHighlights highlights = buildHabitHighlights(highlightRows, totalWatchLogs, core.weekendWatchLogs());

        WrappedArchetype archetype = buildWrappedArchetype(
                topGenreName,
                highlights.topVibes(),
                rewatchCount,
                rewatchRatePercent,
                totalWatchLogs,
                ratingDelta
        );

        TicketReceipt ticketReceipt = buildTicketReceipt(
                userId,
                safeHolderName,
                period,
                archetype,
                totalWatchLogs,
                core.uniqueTitles(),
                formattedTotalTime,
                totalHours,
                topThreeGenres,
                highlights,
                userAvgOverall,
                communityAvgOverall,
                formattedRatingDelta
        );

        return new WatchWrappedDashboard(
                period,
                List.copyOf(availableYears),
                hasLifetimeActivity,
                hasPeriodActivity,
                Math.max(0, core.lifetimeWatchLogs()),
                totalWatchLogs,
                Math.max(0, core.uniqueTitles()),
                Math.max(0, core.movieWatchLogs()),
                Math.max(0, core.uniqueMovies()),
                Math.max(0, core.seriesWatchLogs()),
                Math.max(0, core.uniqueSeries()),
                rewatchCount,
                rewatchRatePercent,
                totalMinutes,
                totalHours,
                formattedTotalTime,
                formattedMovieTime,
                formattedSeriesReviewTime,
                runtimeEquivalent,
                userAvgOverall,
                communityAvgOverall,
                ratingDelta,
                formattedRatingDelta,
                sameTitlesCommunityAvg,
                formattedSameTitlesDelta,
                Math.max(0, core.communityRatedPairs()),
                Math.max(0, core.communityReviewerCount()),
                criticPersona,
                archetype,
                categoryComparisons,
                radarChart,
                topThreeGenres,
                genreDistribution,
                topGenreName,
                cadence,
                highlights,
                ticketReceipt,
                seriesProgress,
                lifetimeStanding
        );
    }

    /**
     * Resolves {@code period} and {@code year} parameters safely, gracefully falling back to
     * {@code All Time} for any malformed, non-numeric, or unavailable year value.
     */
    public PeriodSelection resolvePeriodSelection(String rawPeriod,
                                                  String rawYear,
                                                  List<Integer> availableYears,
                                                  LocalDate today) {
        LocalDate effectiveToday = today != null ? today : LocalDate.now();
        List<Integer> safeYears = availableYears != null ? availableYears : List.of();

        if (rawYear != null && !rawYear.isBlank()) {
            try {
                int parsedYear = Integer.parseInt(rawYear.trim());
                if (safeYears.contains(parsedYear)) {
                    return new PeriodSelection(
                            "year",
                            parsedYear,
                            parsedYear + " Wrapped",
                            LocalDate.of(parsedYear, 1, 1),
                            LocalDate.of(parsedYear, 12, 31)
                    );
                }
            } catch (NumberFormatException ignored) {
                // Fall back gracefully below
            }
        }

        if (rawPeriod != null && "30d".equalsIgnoreCase(rawPeriod.trim())) {
            LocalDate start = effectiveToday.minusDays(29);
            return new PeriodSelection("30d", null, "Last 30 Days", start, effectiveToday);
        }

        return new PeriodSelection("all", null, "All-Time Wrapped", null, null);
    }

    /**
     * Classifies the viewer's critic stance against the global community benchmark.
     */
    public CriticPersona classifyCriticPersona(Double userAvg, Double communityAvg) {
        if (userAvg == null) {
            return new CriticPersona(
                    "Unrated Explorer",
                    "Log a 5-category review to unlock your critic profile.",
                    "is-neutral"
            );
        }
        if (communityAvg == null) {
            return new CriticPersona(
                    "First Critic in the Circle",
                    "You're setting the community benchmark right now.",
                    "is-neutral"
            );
        }

        double delta = WatchWrappedViewModels.roundToTwoDecimals(userAvg - communityAvg);
        if (delta >= 0.75) {
            return new CriticPersona(
                    "Generous Enthusiast",
                    "You champion bold swings and consistently rate well above the Circle average.",
                    "is-warm"
            );
        }
        if (delta >= 0.20) {
            return new CriticPersona(
                    "Warm Appreciator",
                    "You lean generous compared to the Circle, rewarding craft and heart.",
                    "is-warm"
            );
        }
        if (delta <= -0.75) {
            return new CriticPersona(
                    "Discerning Auteur Critic",
                    "High bar and razor-sharp standards — a top score from you is truly earned.",
                    "is-sharp"
            );
        }
        if (delta <= -0.20) {
            return new CriticPersona(
                    "Selective Critic",
                    "You hold titles a notch tougher than the wider Circle consensus.",
                    "is-sharp"
            );
        }
        return new CriticPersona(
                "Crowd-Aligned Cinephile",
                "Your taste tracks closely with the pulse of the CineCircle community.",
                "is-neutral"
        );
    }

    /**
     * Synthesizes a playful, deterministic CineCircle Wrapped Archetype headline from watch habits.
     */
    public WrappedArchetype buildWrappedArchetype(String topGenre,
                                                  List<VibeTagStat> topVibes,
                                                  int rewatchCount,
                                                  int rewatchRatePercent,
                                                  int totalWatchLogs,
                                                  Double ratingDelta) {
        if (totalWatchLogs <= 0) {
            return new WrappedArchetype(
                    "The Opening-Night Newcomer",
                    "Grab a ticket and log your first watch to reveal your CineCircle persona.",
                    "ACT I"
            );
        }

        if (rewatchRatePercent >= 30 && rewatchCount >= 2) {
            return new WrappedArchetype(
                    "The Comfort-Watch Loyal",
                    "When a story clicks, you revisit it like a favorite front-row seat.",
                    "REWATCH AUTEUR"
            );
        }

        String normalizedGenre = topGenre == null ? "" : topGenre.trim().toLowerCase(Locale.ROOT);
        String topVibeLower = (topVibes != null && !topVibes.isEmpty() && topVibes.get(0).tag() != null)
                ? topVibes.get(0).tag().trim().toLowerCase(Locale.ROOT)
                : "";

        if (normalizedGenre.contains("thriller")
                || normalizedGenre.contains("mystery")
                || normalizedGenre.contains("crime")
                || topVibeLower.contains("whodunit")) {
            return new WrappedArchetype(
                    "The Midnight Plot Detective",
                    "You chase razor-sharp twists, airtight pacing, and every hidden background clue.",
                    "PLOT SLEUTH"
            );
        }

        if (normalizedGenre.contains("anime")
                || normalizedGenre.contains("action")
                || normalizedGenre.contains("sci-fi")
                || normalizedGenre.contains("science fiction")) {
            return new WrappedArchetype(
                    "The High-Voltage Worldbuilder",
                    "Big kinetic set-pieces, bold visuals, and momentum keep your screen glowing.",
                    "KINETIC EYE"
            );
        }

        if (normalizedGenre.contains("romance")
                || normalizedGenre.contains("comedy")
                || topVibeLower.contains("comfort")
                || topVibeLower.contains("feel-good")) {
            return new WrappedArchetype(
                    "The Warm-Light Romantic",
                    "Heart, ensemble chemistry, and unforgettable soundtracks top your marquee.",
                    "GOLDEN HOUR"
            );
        }

        if (normalizedGenre.contains("horror")) {
            return new WrappedArchetype(
                    "The Late-Show Thrill Seeker",
                    "Jump scares, eerie atmosphere, and tension after midnight are right in your wheelhouse.",
                    "AFTER HOURS"
            );
        }

        if (ratingDelta != null && ratingDelta <= -0.40) {
            return new WrappedArchetype(
                    "The Velvet-Rope Auteur",
                    "Selective taste and high standards — a 9/10 from you actually means masterpiece.",
                    "SELECTIVE EYE"
            );
        }

        return new WrappedArchetype(
                "The Wide-Screen Eclectic",
                "You roam across genres, eras, and moods wherever strong storytelling leads.",
                "ALL-ROUNDER"
        );
    }

    /**
     * Converts total watch minutes into a witty, deterministic real-world cinema comparison caption.
     */
    public String buildRuntimeEquivalent(int totalMinutes) {
        int clamped = Math.max(0, totalMinutes);
        if (clamped <= 0) {
            return "Ready for opening credits";
        }
        if (clamped < 120) {
            return "A crisp short-feature warm-up";
        }
        if (clamped < 360) {
            return String.format(Locale.ROOT, "%.1fx back-to-back screenings of Searching (102m)", clamped / 102.0);
        }
        if (clamped < 900) {
            return String.format(Locale.ROOT, "%.1fx back-to-back screenings of Interstellar (169m)", clamped / 169.0);
        }
        if (clamped < 2400) {
            return String.format(Locale.ROOT, "%.1f extended Lord of the Rings trilogy marathons", clamped / 686.0);
        }
        return String.format(Locale.ROOT, "%.1f full days inside a movie theater", clamped / 1440.0);
    }

    /**
     * Computes deterministic inline SVG pentagon coordinates for the 5-category taste fingerprint.
     */
    public RadarChartData buildRadarChart(List<CategoryComparison> comparisons) {
        List<CategoryComparison> safeComparisons = comparisons != null ? comparisons : List.of();
        List<String> gridPolygons = new ArrayList<>(4);
        double[] rings = {0.25, 0.50, 0.75, 1.00};
        for (double ring : rings) {
            gridPolygons.add(buildRegularPentagonPoints(RADAR_RADIUS * ring));
        }

        List<RadarVertex> vertices = new ArrayList<>(safeComparisons.size());
        List<String> userPoints = new ArrayList<>(safeComparisons.size());
        List<String> communityPoints = new ArrayList<>(safeComparisons.size());

        String signatureCategory = null;
        Double signatureScore = null;
        String toughestCategory = null;
        Double toughestScore = null;

        for (int i = 0; i < safeComparisons.size(); i++) {
            CategoryComparison c = safeComparisons.get(i);
            double angleRad = Math.toRadians(-90.0 + i * 72.0);
            double cos = Math.cos(angleRad);
            double sin = Math.sin(angleRad);

            double axisX = roundOne(RADAR_CENTER_X + RADAR_RADIUS * cos);
            double axisY = roundOne(RADAR_CENTER_Y + RADAR_RADIUS * sin);
            double labelX = roundOne(RADAR_CENTER_X + RADAR_LABEL_RADIUS * cos);
            double labelY = roundOne(RADAR_CENTER_Y + RADAR_LABEL_RADIUS * sin);

            String labelAnchor;
            if (Math.abs(cos) < 0.15) {
                labelAnchor = "middle";
            } else if (cos >= 0.15) {
                labelAnchor = "start";
            } else {
                labelAnchor = "end";
            }

            double userRatio = scoreToRatio(c.userAvg());
            double commRatio = scoreToRatio(c.communityAvg());
            double userX = roundOne(RADAR_CENTER_X + (RADAR_RADIUS * userRatio) * cos);
            double userY = roundOne(RADAR_CENTER_Y + (RADAR_RADIUS * userRatio) * sin);
            double commX = roundOne(RADAR_CENTER_X + (RADAR_RADIUS * commRatio) * cos);
            double commY = roundOne(RADAR_CENTER_Y + (RADAR_RADIUS * commRatio) * sin);

            userPoints.add(formatPoint(userX, userY));
            communityPoints.add(formatPoint(commX, commY));

            vertices.add(new RadarVertex(
                    c.key(),
                    c.label(),
                    labelAnchor,
                    axisX,
                    axisY,
                    labelX,
                    labelY,
                    userX,
                    userY,
                    commX,
                    commY,
                    c.userAvg(),
                    c.communityAvg()
            ));

            if (c.userAvg() != null) {
                if (signatureScore == null || c.userAvg() > signatureScore) {
                    signatureScore = c.userAvg();
                    signatureCategory = c.label();
                }
                if (toughestScore == null || c.userAvg() < toughestScore) {
                    toughestScore = c.userAvg();
                    toughestCategory = c.label();
                }
            }
        }

        if (signatureCategory != null && signatureCategory.equals(toughestCategory)) {
            toughestCategory = null;
            toughestScore = null;
        }

        return new RadarChartData(
                List.copyOf(vertices),
                String.join(" ", userPoints),
                String.join(" ", communityPoints),
                List.copyOf(gridPolygons),
                signatureCategory,
                signatureScore,
                toughestCategory,
                toughestScore
        );
    }

    private List<CategoryComparison> buildCategoryComparisons(CoreMetricsRow core) {
        return List.of(
                buildCategory("story", "Story", 30, core.userAvgStory(), core.communityAvgStory()),
                buildCategory("acting", "Acting", 20, core.userAvgActing(), core.communityAvgActing()),
                buildCategory("visuals", "Visuals", 20, core.userAvgVisuals(), core.communityAvgVisuals()),
                buildCategory("music", "Music", 15, core.userAvgMusic(), core.communityAvgMusic()),
                buildCategory("rewatch", "Rewatch", 15, core.userAvgRewatch(), core.communityAvgRewatch())
        );
    }

    private CategoryComparison buildCategory(String key,
                                             String label,
                                             int weightPercent,
                                             Double rawUserAvg,
                                             Double rawCommunityAvg) {
        Double userAvg = roundNullableTwo(rawUserAvg);
        Double communityAvg = roundNullableTwo(rawCommunityAvg);
        Double delta = (userAvg != null && communityAvg != null)
                ? WatchWrappedViewModels.roundToTwoDecimals(userAvg - communityAvg)
                : null;
        int userBarPct = userAvg == null ? 0 : (int) Math.round(scoreToRatio(userAvg) * 100.0);
        int commBarPct = communityAvg == null ? 0 : (int) Math.round(scoreToRatio(communityAvg) * 100.0);
        return new CategoryComparison(
                key,
                label,
                weightPercent,
                userAvg,
                communityAvg,
                delta,
                WatchWrappedViewModels.formatSignedDelta(delta),
                userBarPct,
                commBarPct
        );
    }

    private List<GenreStatView> buildGenreViews(List<GenreStatRow> rows) {
        if (rows == null || rows.isEmpty()) {
            return List.of();
        }
        int totalGenreMentions = 0;
        int maxWatchCount = 0;
        for (GenreStatRow row : rows) {
            if (row != null && row.watchCount() > 0) {
                totalGenreMentions += row.watchCount();
                if (row.watchCount() > maxWatchCount) {
                    maxWatchCount = row.watchCount();
                }
            }
        }
        if (totalGenreMentions == 0) {
            return List.of();
        }

        int limit = Math.min(rows.size(), GENRE_DISTRIBUTION_LIMIT);
        List<GenreStatView> views = new ArrayList<>(limit);
        for (int i = 0; i < limit; i++) {
            GenreStatRow row = rows.get(i);
            int mins = Math.max(0, row.totalMinutes());
            int sharePct = (int) Math.round((row.watchCount() * 100.0) / totalGenreMentions);
            int barWidthPct = maxWatchCount == 0
                    ? 0
                    : (int) Math.round((row.watchCount() * 100.0) / maxWatchCount);
            views.add(new GenreStatView(
                    i + 1,
                    row.genreName(),
                    row.watchCount(),
                    row.uniqueTitles(),
                    mins,
                    WatchWrappedViewModels.roundToOneDecimal(mins / 60.0),
                    WatchWrappedViewModels.formatDurationMinutes(mins),
                    sharePct,
                    barWidthPct,
                    roundNullableTwo(row.avgScore())
            ));
        }
        return List.copyOf(views);
    }

    private CadenceSeries buildCadenceSeries(PeriodSelection period,
                                             List<CadenceRawRow> rows,
                                             int totalPeriodWatchLogs,
                                             LocalDate today) {
        if ("30d".equals(period.mode())) {
            return buildWeekly30dCadence(period, rows, today);
        }

        Map<YearMonth, CadenceRawRow> byMonth = new HashMap<>();
        YearMonth latestWatchedMonth = null;
        if (rows != null) {
            for (CadenceRawRow row : rows) {
                if (row.year() > 0 && row.month() >= 1 && row.month() <= 12) {
                    YearMonth ym = YearMonth.of(row.year(), row.month());
                    byMonth.put(ym, row);
                    if (latestWatchedMonth == null || ym.isAfter(latestWatchedMonth)) {
                        latestWatchedMonth = ym;
                    }
                }
            }
        }

        List<YearMonth> buckets = new ArrayList<>(ALL_TIME_CADENCE_MONTHS);
        String subtitle;
        if ("year".equals(period.mode()) && period.year() != null) {
            for (int m = 1; m <= 12; m++) {
                buckets.add(YearMonth.of(period.year(), m));
            }
            subtitle = "Jan \u2013 Dec " + period.year();
        } else {
            YearMonth anchor = latestWatchedMonth != null ? latestWatchedMonth : YearMonth.from(today);
            YearMonth start = anchor.minusMonths(ALL_TIME_CADENCE_MONTHS - 1);
            for (int i = 0; i < ALL_TIME_CADENCE_MONTHS; i++) {
                buckets.add(start.plusMonths(i));
            }
            subtitle = "12-Month Span: " + start.format(SHORT_MONTH_YEAR_FMT)
                    + " \u2013 " + anchor.format(SHORT_MONTH_YEAR_FMT);
        }

        List<BucketDraft> drafts = new ArrayList<>(buckets.size());
        for (YearMonth ym : buckets) {
            CadenceRawRow row = byMonth.get(ym);
            int watches = row != null ? Math.max(0, row.watchCount()) : 0;
            int rewatches = row != null ? Math.max(0, row.rewatchCount()) : 0;
            int minutes = row != null ? Math.max(0, row.totalMinutes()) : 0;
            String shortLabel = ym.getMonth().getDisplayName(TextStyle.SHORT, Locale.ENGLISH);
            String fullLabel = ym.format(SHORT_MONTH_YEAR_FMT);
            drafts.add(new BucketDraft(ym.toString(), shortLabel, fullLabel, watches, rewatches, minutes));
        }

        return finalizeCadenceSeries(subtitle, drafts, "all".equals(period.mode()), totalPeriodWatchLogs);
    }

    private CadenceSeries buildWeekly30dCadence(PeriodSelection period,
                                                List<CadenceRawRow> dailyRows,
                                                LocalDate today) {
        LocalDate start = period.startDate() != null ? period.startDate() : today.minusDays(29);
        LocalDate end = period.endDate() != null ? period.endDate() : today;

        // 4 sequential buckets spanning 30 days: 7d, 7d, 7d, 9d
        LocalDate[] bucketStarts = {start, start.plusDays(7), start.plusDays(14), start.plusDays(21)};
        LocalDate[] bucketEnds = {start.plusDays(6), start.plusDays(13), start.plusDays(20), end};

        int[] watches = new int[4];
        int[] rewatches = new int[4];
        int[] minutes = new int[4];

        if (dailyRows != null) {
            for (CadenceRawRow row : dailyRows) {
                LocalDate d = row.watchDate();
                if (d == null || d.isBefore(start) || d.isAfter(end)) {
                    continue;
                }
                for (int i = 0; i < 4; i++) {
                    if (!d.isBefore(bucketStarts[i]) && !d.isAfter(bucketEnds[i])) {
                        watches[i] += Math.max(0, row.watchCount());
                        rewatches[i] += Math.max(0, row.rewatchCount());
                        minutes[i] += Math.max(0, row.totalMinutes());
                        break;
                    }
                }
            }
        }

        List<BucketDraft> drafts = new ArrayList<>(4);
        for (int i = 0; i < 4; i++) {
            String rangeLabel = bucketStarts[i].format(SHORT_MONTH_DAY_FMT)
                    + " \u2013 " + bucketEnds[i].format(SHORT_MONTH_DAY_FMT);
            drafts.add(new BucketDraft(
                    "W" + (i + 1),
                    "W" + (i + 1),
                    rangeLabel,
                    watches[i],
                    rewatches[i],
                    minutes[i]
            ));
        }

        return finalizeCadenceSeries("Rolling 30-Day Window (4 Weeks)", drafts, false, 0);
    }

    private CadenceSeries finalizeCadenceSeries(String subtitle,
                                                List<BucketDraft> drafts,
                                                boolean isAllTimeMode,
                                                int totalPeriodWatchLogs) {
        int maxWatches = 0;
        int peakIndex = -1;
        int activeBuckets = 0;
        int windowWatchCount = 0;

        for (int i = 0; i < drafts.size(); i++) {
            BucketDraft d = drafts.get(i);
            windowWatchCount += d.watchCount;
            if (d.watchCount > 0) {
                activeBuckets++;
                if (d.watchCount >= maxWatches) {
                    maxWatches = d.watchCount;
                    peakIndex = i;
                }
            }
        }

        int bucketCount = Math.max(1, drafts.size());
        double slotWidth = CADENCE_PLOT_WIDTH / bucketCount;
        double barWidth = roundOne(Math.min(48.0, slotWidth * 0.62));

        List<CadenceBar> bars = new ArrayList<>(drafts.size());
        for (int i = 0; i < drafts.size(); i++) {
            BucketDraft d = drafts.get(i);
            int heightPct = maxWatches == 0 ? 0 : (int) Math.round((d.watchCount * 100.0) / maxWatches);
            double svgHeight;
            if (d.watchCount <= 0 || maxWatches == 0) {
                svgHeight = 0.0;
            } else {
                svgHeight = roundOne(Math.max(CADENCE_MIN_BAR_HEIGHT, (d.watchCount * CADENCE_PLOT_HEIGHT) / maxWatches));
            }
            double svgY = roundOne(CADENCE_BASELINE_Y - svgHeight);
            double svgX = roundOne(CADENCE_PLOT_LEFT + i * slotWidth + (slotWidth - barWidth) / 2.0);
            double svgLabelX = roundOne(CADENCE_PLOT_LEFT + i * slotWidth + slotWidth / 2.0);

            bars.add(new CadenceBar(
                    d.key,
                    d.shortLabel,
                    d.fullLabel,
                    d.watchCount,
                    d.rewatchCount,
                    d.totalMinutes,
                    WatchWrappedViewModels.formatDurationMinutes(d.totalMinutes),
                    heightPct,
                    svgX,
                    barWidth,
                    svgY,
                    svgHeight,
                    svgLabelX,
                    i == peakIndex && maxWatches > 0
            ));
        }

        boolean hasActivity = activeBuckets > 0;
        String peakLabel = peakIndex >= 0 ? drafts.get(peakIndex).fullLabel : null;
        int peakWatches = peakIndex >= 0 ? drafts.get(peakIndex).watchCount : 0;
        String peakDuration = peakIndex >= 0
                ? WatchWrappedViewModels.formatDurationMinutes(drafts.get(peakIndex).totalMinutes)
                : "0m";
        boolean partialLifetimeWindow = isAllTimeMode && windowWatchCount < totalPeriodWatchLogs;

        return new CadenceSeries(
                subtitle,
                List.copyOf(bars),
                activeBuckets,
                drafts.size(),
                windowWatchCount,
                partialLifetimeWindow,
                peakLabel,
                peakWatches,
                peakDuration,
                hasActivity
        );
    }

    public LifetimeStandingSummary buildLifetimeStanding(LifetimeStandingRow raw) {
        LifetimeStandingRow safe = raw != null ? raw : LifetimeStandingRow.empty();
        int score = Math.max(0, Math.min(150, safe.trustScore()));
        String tierLabel;
        String toneClass;
        if (score >= 115) {
            tierLabel = "Spoiler Sentinel";
            toneClass = "is-safe";
        } else if (score >= 70) {
            tierLabel = "Trusted Member";
            toneClass = "is-accent";
        } else if (score >= 40) {
            tierLabel = "On Watch";
            toneClass = "is-warning";
        } else {
            tierLabel = "Probation Shield";
            toneClass = "is-danger";
        }
        return new LifetimeStandingSummary(
                score,
                tierLabel,
                toneClass,
                Math.max(0, safe.activeChallengesCount()),
                Math.max(0, safe.challengeBadgesEarned()),
                Math.max(0, safe.goldChallengesCount()),
                Math.max(0, safe.milestonesEarned())
        );
    }

    public static String formatLanguageLabel(String isoCode) {
        if (isoCode == null || isoCode.isBlank()) {
            return null;
        }
        return switch (isoCode.trim().toLowerCase(Locale.ROOT)) {
            case "bn" -> "Bangla";
            case "en" -> "English";
            case "hi" -> "Hindi";
            case "ja" -> "Japanese";
            case "ko" -> "Korean";
            case "fr" -> "French";
            case "es" -> "Spanish";
            case "fa" -> "Persian";
            case "ta" -> "Tamil";
            case "te" -> "Telugu";
            case "zh" -> "Chinese";
            case "de" -> "German";
            case "it" -> "Italian";
            case "ml" -> "Malayalam";
            default -> isoCode.trim().toUpperCase(Locale.ROOT);
        };
    }

    private HabitHighlights buildHabitHighlights(List<HighlightRawRow> rows,
                                                 int totalWatchLogs,
                                                 int weekendWatchLogs) {
        Map<String, HighlightRawRow> singleByType = new LinkedHashMap<>();
        List<VibeTagStat> topVibes = new ArrayList<>();
        List<HighlightRawRow> languageRows = new ArrayList<>();

        if (rows != null) {
            for (HighlightRawRow row : rows) {
                if (row == null || row.rowType() == null) {
                    continue;
                }
                if ("TOP_VIBE".equals(row.rowType())) {
                    if (row.labelValue() != null && !row.labelValue().isBlank() && topVibes.size() < 3) {
                        topVibes.add(new VibeTagStat(row.labelValue().trim(), Math.max(0, row.itemCount())));
                    }
                } else if ("TOP_LANGUAGE".equals(row.rowType())) {
                    if (row.labelValue() != null && !row.labelValue().isBlank() && row.itemCount() > 0) {
                        languageRows.add(row);
                    }
                } else {
                    singleByType.putIfAbsent(row.rowType(), row);
                }
            }
        }

        // Deduplicate Hall of Fame spotlights by mediaId
        List<SpotlightCard> spotlights = new ArrayList<>(3);
        Set<Long> seenMediaIds = new LinkedHashSet<>();

        addSpotlightIfUnique(spotlights, seenMediaIds, singleByType.get("HIGHEST_RATED"), "Highest Rated", false);
        if (singleByType.containsKey("MOST_REWATCHED")) {
            HighlightRawRow rewatchRow = singleByType.get("MOST_REWATCHED");
            String rewatchBadge = rewatchRow.itemCount() <= 1 ? "Rewatched in Period" : "Most Rewatched";
            addSpotlightIfUnique(spotlights, seenMediaIds, rewatchRow, rewatchBadge, true);
        } else {
            addSpotlightIfUnique(spotlights, seenMediaIds, singleByType.get("LONGEST_FEATURE"), "Longest Feature", false);
        }
        addSpotlightIfUnique(spotlights, seenMediaIds, singleByType.get("LATEST_WATCH"), "Latest Watch", false);

        SpicyTakeCard spicyTake = buildSpicyTake(singleByType.get("SPICY_TAKE"));
        CinemaNightHabit cinemaNight = buildCinemaNightHabit(
                singleByType.get("PEAK_DAY"), totalWatchLogs, Math.max(0, weekendWatchLogs));

        HighlightRawRow countryRow = singleByType.get("TOP_COUNTRY");
        String topCountry = (countryRow != null && countryRow.labelValue() != null && !countryRow.labelValue().isBlank())
                ? countryRow.labelValue().trim()
                : null;
        int topCountryCount = countryRow != null ? Math.max(0, countryRow.itemCount()) : 0;

        HighlightRawRow decadeRow = singleByType.get("TOP_DECADE");
        String topDecade = formatDecadeLabel(decadeRow != null ? decadeRow.labelValue() : null);
        int topDecadeCount = decadeRow != null ? Math.max(0, decadeRow.itemCount()) : 0;

        HighlightRawRow directorRow = singleByType.get("TOP_DIRECTOR");
        String topDirector = (directorRow != null && directorRow.labelValue() != null && !directorRow.labelValue().isBlank())
                ? directorRow.labelValue().trim()
                : null;
        int topDirectorCount = directorRow != null ? Math.max(0, directorRow.itemCount()) : 0;

        HighlightRawRow actorRow = singleByType.get("TOP_ACTOR");
        String topActor = (actorRow != null && actorRow.labelValue() != null && !actorRow.labelValue().isBlank())
                ? actorRow.labelValue().trim()
                : null;
        int topActorCount = actorRow != null ? Math.max(0, actorRow.itemCount()) : 0;

        int distinctLanguageCount = languageRows.size();
        int totalLangWatches = 0;
        for (HighlightRawRow langRow : languageRows) {
            totalLangWatches += Math.max(0, langRow.itemCount());
        }
        List<LanguageStat> languagesWatched = new ArrayList<>(Math.min(TOP_LANGUAGE_LIMIT, languageRows.size()));
        for (int i = 0; i < languageRows.size() && i < TOP_LANGUAGE_LIMIT; i++) {
            HighlightRawRow langRow = languageRows.get(i);
            String code = langRow.labelValue().trim().toLowerCase(Locale.ROOT);
            int count = Math.max(0, langRow.itemCount());
            int sharePct = totalLangWatches == 0 ? 0 : (int) Math.round((count * 100.0) / totalLangWatches);
            languagesWatched.add(new LanguageStat(code, formatLanguageLabel(code), count, sharePct));
        }

        return new HabitHighlights(
                List.copyOf(spotlights),
                spicyTake,
                List.copyOf(topVibes),
                cinemaNight,
                topCountry,
                topCountryCount,
                topDecade,
                topDecadeCount,
                topDirector,
                topDirectorCount,
                topActor,
                topActorCount,
                List.copyOf(languagesWatched),
                distinctLanguageCount
        );
    }

    private void addSpotlightIfUnique(List<SpotlightCard> spotlights,
                                      Set<Long> seenMediaIds,
                                      HighlightRawRow row,
                                      String badgeLabel,
                                      boolean isRewatchSlot) {
        if (row == null || row.mediaId() == null || !seenMediaIds.add(row.mediaId())) {
            return;
        }
        Double roundedScore = roundNullableTwo(row.overallScore());
        String statCaption;
        if (isRewatchSlot) {
            statCaption = row.itemCount() <= 1
                    ? "Logged as rewatch"
                    : "Watched " + row.itemCount() + "x";
        } else if ("Longest Feature".equals(badgeLabel)) {
            statCaption = WatchWrappedViewModels.formatDurationMinutes(row.runtimeMinutes());
        } else if ("Latest Watch".equals(badgeLabel) && row.watchedDate() != null) {
            statCaption = row.watchedDate().format(DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH));
        } else if (roundedScore != null) {
            statCaption = String.format(Locale.ROOT, "%.2f / 10", roundedScore);
        } else {
            statCaption = WatchWrappedViewModels.formatDurationMinutes(row.runtimeMinutes());
        }

        long id = row.mediaId();
        spotlights.add(new SpotlightCard(
                badgeLabel,
                statCaption,
                id,
                row.title(),
                row.mediaType(),
                row.genre(),
                row.releaseYear(),
                Math.max(0, row.runtimeMinutes()),
                WatchWrappedViewModels.resolvePosterUrl(row.posterPath()),
                roundedScore,
                row.watchedDate(),
                "/reviews/media/" + id,
                "/diary/title/" + id,
                "/platforms/media/" + id
        ));
    }

    private SpicyTakeCard buildSpicyTake(HighlightRawRow row) {
        if (row == null || row.mediaId() == null || row.overallScore() == null
                || row.peerAvgScore() == null || row.itemCount() < 1) {
            return null;
        }
        double userScore = WatchWrappedViewModels.roundToTwoDecimals(row.overallScore());
        double peerAvg = WatchWrappedViewModels.roundToTwoDecimals(row.peerAvgScore());
        double delta = WatchWrappedViewModels.roundToTwoDecimals(userScore - peerAvg);
        String formattedDelta = WatchWrappedViewModels.formatSignedDelta(delta);

        String stanceLabel;
        String caption;
        if (delta >= 0.50) {
            stanceLabel = "Unapologetic Champion";
            caption = "You rated this " + formattedDelta + " higher than the Circle.";
        } else if (delta <= -0.50) {
            stanceLabel = "Tough Crowd";
            caption = "You scored this " + formattedDelta + " stricter than the Circle.";
        } else {
            stanceLabel = "Circle Mind-Meld";
            caption = "Right in lockstep with the Circle (" + formattedDelta + " diff).";
        }

        return new SpicyTakeCard(
                row.mediaId(),
                row.title(),
                row.mediaType(),
                row.releaseYear(),
                WatchWrappedViewModels.resolvePosterUrl(row.posterPath()),
                userScore,
                peerAvg,
                row.itemCount(),
                delta,
                formattedDelta,
                stanceLabel,
                caption,
                "/reviews/media/" + row.mediaId()
        );
    }

    private CinemaNightHabit buildCinemaNightHabit(HighlightRawRow peakDayRow,
                                                   int totalWatchLogs,
                                                   int weekendWatchLogs) {
        if (totalWatchLogs <= 0) {
            return null;
        }
        String peakDayName = null;
        int peakDayCount = 0;
        if (peakDayRow != null && peakDayRow.labelValue() != null) {
            try {
                int isoDow = Integer.parseInt(peakDayRow.labelValue().trim());
                if (isoDow >= 1 && isoDow <= 7) {
                    peakDayName = DayOfWeek.of(isoDow).getDisplayName(TextStyle.FULL, Locale.ENGLISH);
                    peakDayCount = Math.max(0, peakDayRow.itemCount());
                }
            } catch (NumberFormatException ignored) {
                // Ignore malformed day
            }
        }
        if (peakDayName == null) {
            return null;
        }

        int weekendPercent = (int) Math.round((weekendWatchLogs * 100.0) / totalWatchLogs);
        String habitTitle;
        if (weekendPercent >= 60) {
            habitTitle = "Weekend Premiere Regular";
        } else if (weekendPercent <= 30) {
            habitTitle = "Weeknight Decompressor";
        } else {
            habitTitle = peakDayName + " Night Cinephile";
        }

        return new CinemaNightHabit(peakDayName, peakDayCount, weekendWatchLogs, weekendPercent, habitTitle);
    }

    private TicketReceipt buildTicketReceipt(Long userId,
                                             String holderName,
                                             PeriodSelection period,
                                             WrappedArchetype archetype,
                                             int totalWatchLogs,
                                             int uniqueTitles,
                                             String formattedTotalTime,
                                             double totalHours,
                                             List<GenreStatView> topThreeGenres,
                                             HabitHighlights highlights,
                                             Double userAvgOverall,
                                             Double communityAvgOverall,
                                             String formattedRatingDelta) {
        String periodCode = switch (period.mode()) {
            case "year" -> String.valueOf(period.year());
            case "30d" -> "30D";
            default -> "ALL";
        };
        long safeId = userId != null ? Math.abs(userId) : 0L;
        String serialCode = String.format(Locale.ROOT, "CC-%s-%04d", periodCode, safeId);

        String totalWatchesLabel = totalWatchLogs + (totalWatchLogs == 1 ? " watch" : " watches")
                + " (" + uniqueTitles + (uniqueTitles == 1 ? " title)" : " titles)");
        String screenTimeLabel = formattedTotalTime + " (" + String.format(Locale.ROOT, "%.1f hrs", totalHours) + ")";
        String topGenresLabel = topThreeGenres.isEmpty()
                ? "Uncharted"
                : topThreeGenres.stream().map(GenreStatView::genreName).collect(Collectors.joining(" / "));
        String signatureVibeLabel = highlights.topVibes().isEmpty()
                ? "Mixed Moods"
                : highlights.topVibes().stream().map(VibeTagStat::tag).collect(Collectors.joining(" / "));
        String crownJewelTitle = highlights.spotlights().isEmpty()
                ? "None logged yet"
                : highlights.spotlights().get(0).title();
        String criticScoreLabel = userAvgOverall == null
                ? "No ratings yet"
                : String.format(Locale.ROOT, "%.2f / 10", userAvgOverall)
                + (communityAvgOverall != null ? " (" + formattedRatingDelta + " vs Circle)" : "");

        String shareableText = String.join("\n",
                "CINECIRCLE WATCH-WRAPPED // " + period.label().toUpperCase(Locale.ROOT),
                "Ticket: " + serialCode + " | Viewer: " + holderName,
                "Archetype: " + archetype.title() + " [" + archetype.badgeCode() + "]",
                "Volume: " + totalWatchesLabel + " | Screen Time: " + screenTimeLabel,
                "Top Genres: " + topGenresLabel,
                "Signature Vibes: " + signatureVibeLabel,
                "Crown Jewel: " + crownJewelTitle,
                "Avg Rating: " + criticScoreLabel
        );

        return new TicketReceipt(
                serialCode,
                holderName,
                period.label(),
                archetype.title(),
                totalWatchesLabel,
                screenTimeLabel,
                topGenresLabel,
                signatureVibeLabel,
                crownJewelTitle,
                criticScoreLabel,
                shareableText
        );
    }

    private static String formatDecadeLabel(String rawDecade) {
        if (rawDecade == null || rawDecade.isBlank()) {
            return null;
        }
        String trimmed = rawDecade.trim();
        return trimmed.endsWith("s") ? trimmed : trimmed + "s";
    }

    private static String buildRegularPentagonPoints(double radius) {
        List<String> pts = new ArrayList<>(5);
        for (int i = 0; i < 5; i++) {
            double angleRad = Math.toRadians(-90.0 + i * 72.0);
            double x = roundOne(RADAR_CENTER_X + radius * Math.cos(angleRad));
            double y = roundOne(RADAR_CENTER_Y + radius * Math.sin(angleRad));
            pts.add(formatPoint(x, y));
        }
        return String.join(" ", pts);
    }

    private static double scoreToRatio(Double score) {
        if (score == null || Double.isNaN(score) || Double.isInfinite(score)) {
            return 0.0;
        }
        return Math.max(0.0, Math.min(1.0, score / 10.0));
    }

    private static Double roundNullableTwo(Double value) {
        if (value == null || Double.isNaN(value) || Double.isInfinite(value)) {
            return null;
        }
        return WatchWrappedViewModels.roundToTwoDecimals(value);
    }

    private static double roundOne(double value) {
        return Math.round(value * 10.0) / 10.0;
    }

    private static String formatPoint(double x, double y) {
        return String.format(Locale.ROOT, "%.1f,%.1f", x, y);
    }

    private record BucketDraft(
            String key,
            String shortLabel,
            String fullLabel,
            int watchCount,
            int rewatchCount,
            int totalMinutes
    ) {
    }
}
