package com.cinecircle;

import com.cinecircle.controller.StatsController;
import com.cinecircle.model.User;
import com.cinecircle.model.WatchWrappedViewModels;
import com.cinecircle.model.WatchWrappedViewModels.CadenceRawRow;
import com.cinecircle.model.WatchWrappedViewModels.CoreMetricsRow;
import com.cinecircle.model.WatchWrappedViewModels.CriticPersona;
import com.cinecircle.model.WatchWrappedViewModels.GenreStatRow;
import com.cinecircle.model.WatchWrappedViewModels.GenreStatView;
import com.cinecircle.model.WatchWrappedViewModels.HighlightRawRow;
import com.cinecircle.model.WatchWrappedViewModels.LifetimeStandingRow;
import com.cinecircle.model.WatchWrappedViewModels.LifetimeStandingSummary;
import com.cinecircle.model.WatchWrappedViewModels.PeriodSelection;
import com.cinecircle.model.WatchWrappedViewModels.SeriesProgressSummary;
import com.cinecircle.model.WatchWrappedViewModels.VibeTagStat;
import com.cinecircle.model.WatchWrappedViewModels.WatchWrappedDashboard;
import com.cinecircle.model.WatchWrappedViewModels.WrappedArchetype;
import com.cinecircle.repository.UserRepository;
import com.cinecircle.repository.WatchWrappedRepository;
import com.cinecircle.service.WatchWrappedService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockServletContext;
import org.springframework.ui.ConcurrentModel;
import org.thymeleaf.IEngineConfiguration;
import org.thymeleaf.context.WebContext;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;
import org.thymeleaf.templateresolver.ITemplateResolver;
import org.thymeleaf.templateresolver.TemplateResolution;
import org.thymeleaf.templateresource.StringTemplateResource;
import org.thymeleaf.web.servlet.JakartaServletWebApplication;

import java.security.Principal;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * Unit tests for Feature F10 (Personal "Watch-Wrapped" Stats &amp; Habit Dashboard).
 */
class WatchWrappedServiceTest {

    @Test
    void viewModelHelpersFormatDurationSignedDeltaAndPostersSafely() {
        assertEquals("0m", WatchWrappedViewModels.formatDurationMinutes(0));
        assertEquals("0m", WatchWrappedViewModels.formatDurationMinutes(-15));
        assertEquals("45m", WatchWrappedViewModels.formatDurationMinutes(45));
        assertEquals("2h 0m", WatchWrappedViewModels.formatDurationMinutes(120));
        assertEquals("3h 5m", WatchWrappedViewModels.formatDurationMinutes(185));

        assertEquals(7.5, WatchWrappedViewModels.roundToOneDecimal(7.54), 0.0001);
        assertEquals(8.67, WatchWrappedViewModels.roundToTwoDecimals(8.666), 0.0001);

        assertEquals("+0.42", WatchWrappedViewModels.formatSignedDelta(0.42));
        assertEquals("-0.35", WatchWrappedViewModels.formatSignedDelta(-0.35));
        assertEquals("0.00", WatchWrappedViewModels.formatSignedDelta(0.0));
        assertEquals("0.00", WatchWrappedViewModels.formatSignedDelta(-0.001));
        assertEquals("—", WatchWrappedViewModels.formatSignedDelta(null));

        assertEquals("https://image.tmdb.org/t/p/w500/abc.jpg",
                WatchWrappedViewModels.resolvePosterUrl("/abc.jpg"));
        assertEquals("https://example.com/p.jpg",
                WatchWrappedViewModels.resolvePosterUrl("https://example.com/p.jpg"));
        assertNull(WatchWrappedViewModels.resolvePosterUrl("   "));
        assertNull(WatchWrappedViewModels.resolvePosterUrl(null));
    }

    @Test
    void repositoryQueriesEnforceCanonicalWeightedScoresDistinctOnAndFunHighlightContracts() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        when(jdbcTemplate.query(
                anyString(),
                ArgumentMatchers.<RowMapper<Object>>any(),
                any(Object[].class)
        )).thenReturn(List.of());

        WatchWrappedRepository repository = new WatchWrappedRepository(jdbcTemplate);
        repository.findCoreMetrics(2L, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31));
        repository.findGenreBreakdown(2L, null, null);
        repository.findMonthlyCadence(2L, null, null);
        repository.findDailyCadence(2L, LocalDate.of(2026, 11, 13), LocalDate.of(2026, 12, 12));
        repository.findHabitHighlights(2L, null, null);
        repository.findSeriesProgressSummary(2L);
        repository.findLifetimeStanding(2L);

        ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
        verify(jdbcTemplate, times(7)).query(
                sqlCaptor.capture(),
                ArgumentMatchers.<RowMapper<?>>any(),
                any(Object[].class)
        );

        List<String> sqls = sqlCaptor.getAllValues().stream()
                .map(s -> s.replaceAll("\\s+", " ").toUpperCase())
                .toList();

        String coreSql = sqls.get(0);
        assertTrue(coreSql.contains("R.STORY_SCORE * 0.30"), "Expected canonical weighted story formula: " + coreSql);
        assertTrue(coreSql.contains("R.REWATCH_SCORE * 0.15"), "Expected canonical weighted rewatch formula: " + coreSql);
        assertTrue(coreSql.contains("DISTINCT ON (R.USER_ID, R.MEDIA_ID)"), "Expected community DISTINCT ON: " + coreSql);
        assertTrue(coreSql.contains("DISTINCT ON (R.MEDIA_ID)"), "Expected user DISTINCT ON: " + coreSql);
        assertTrue(coreSql.contains("UPPER(M.MEDIA_TYPE) IN ('SERIES', 'TV')"), "Expected defensive TV/SERIES filter: " + coreSql);
        assertTrue(coreSql.contains("EXTRACT(ISODOW"), "Expected ISODOW weekend calculation: " + coreSql);
        assertTrue(coreSql.contains("SAME_TITLES_COMMUNITY_AVG"), "Expected same-titles community avg CTE: " + coreSql);
        assertTrue(coreSql.contains("R.WATCHED_DATE >= ?"), "Expected start date bound: " + coreSql);
        assertTrue(coreSql.contains("R.WATCHED_DATE <= ?"), "Expected end date bound: " + coreSql);

        String genreSql = sqls.get(1);
        assertTrue(genreSql.contains("STRING_TO_ARRAY(COALESCE(M.GENRE, ''), ',')"), "Expected comma-safe genre split: " + genreSql);
        assertTrue(genreSql.contains("GROUP BY"), "Expected SQL GROUP BY: " + genreSql);
        assertTrue(genreSql.contains("COUNT("), "Expected SQL COUNT: " + genreSql);
        assertTrue(genreSql.contains("SUM("), "Expected SQL SUM: " + genreSql);
        assertTrue(genreSql.contains("AVG("), "Expected SQL AVG: " + genreSql);
        assertTrue(genreSql.contains("R.STORY_SCORE * 0.30"), "Expected canonical weighted formula in genre avg: " + genreSql);

        String highlightsSql = sqls.get(4);
        assertTrue(highlightsSql.contains("LONGEST_FEATURE"), "Expected LONGEST_FEATURE branch: " + highlightsSql);
        assertTrue(highlightsSql.contains("(UPPER(M.MEDIA_TYPE) = 'MOVIE') DESC"), "Expected movie-first LONGEST_FEATURE ordering: " + highlightsSql);
        assertTrue(highlightsSql.contains("SPICY_TAKE"), "Expected SPICY_TAKE branch: " + highlightsSql);
        assertTrue(highlightsSql.contains("USER_ID <> ?"), "Expected peer exclusion in SPICY_TAKE: " + highlightsSql);
        assertTrue(highlightsSql.contains("VIBE_TAGS"), "Expected vibe_tags aggregation: " + highlightsSql);
        assertTrue(highlightsSql.contains("TOP_VIBE"), "Expected TOP_VIBE branch: " + highlightsSql);
        assertTrue(highlightsSql.contains("PEAK_DAY"), "Expected PEAK_DAY branch: " + highlightsSql);
        assertTrue(highlightsSql.contains("EXTRACT(ISODOW"), "Expected ISODOW in PEAK_DAY: " + highlightsSql);
        assertTrue(highlightsSql.contains("TOP_DIRECTOR"), "Expected TOP_DIRECTOR branch: " + highlightsSql);
        assertTrue(highlightsSql.contains("STRING_TO_ARRAY(COALESCE(UPL.DIRECTOR"), "Expected comma-safe director split: " + highlightsSql);
        assertTrue(highlightsSql.contains("TOP_ACTOR"), "Expected TOP_ACTOR branch: " + highlightsSql);
        assertTrue(highlightsSql.contains("STRING_TO_ARRAY(COALESCE(UPL.TOP_CAST"), "Expected comma-safe top_cast split: " + highlightsSql);
        assertTrue(highlightsSql.contains("TOP_LANGUAGE"), "Expected TOP_LANGUAGE branch: " + highlightsSql);

        String seriesSql = sqls.get(5);
        assertTrue(seriesSql.contains("EPISODE_PROGRESS"), "Expected episode_progress query: " + seriesSql);
        assertTrue(seriesSql.contains("EPISODES"), "Expected episodes join: " + seriesSql);
        assertTrue(seriesSql.contains("E.SEASON_NUMBER > 0"), "Expected Season 0 exclusion: " + seriesSql);
        assertTrue(seriesSql.contains("E.SEASON_NUMBER < T.HIGHEST_SEASON"), "Expected F07 checkpoint season predicate: " + seriesSql);
        assertTrue(seriesSql.contains("E.EPISODE_NUMBER <= T.HIGHEST_EPISODE"), "Expected F07 checkpoint episode predicate: " + seriesSql);

        String standingSql = sqls.get(6);
        assertTrue(standingSql.contains("TRUST_SCORE"), "Expected trust_score query: " + standingSql);
        assertTrue(standingSql.contains("USER_CHALLENGES"), "Expected user_challenges query: " + standingSql);
        assertTrue(standingSql.contains("USER_MILESTONES"), "Expected user_milestones query: " + standingSql);
    }

    @Test
    void repositoryHandlesNullUserIdSafelyWithoutQueryingDatabase() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        WatchWrappedRepository repository = new WatchWrappedRepository(jdbcTemplate);

        CoreMetricsRow core = repository.findCoreMetrics(null, null, null);
        assertEquals(0, core.totalWatchLogs());
        assertEquals(0, core.lifetimeWatchLogs());
        assertNull(core.userAvgOverall());
        assertTrue(repository.findGenreBreakdown(null, null, null).isEmpty());
        assertTrue(repository.findAvailableWatchYears(null).isEmpty());
        assertTrue(repository.findMonthlyCadence(null, null, null).isEmpty());
        assertTrue(repository.findDailyCadence(null, null, null).isEmpty());
        assertTrue(repository.findHabitHighlights(null, null, null).isEmpty());

        SeriesProgressSummary series = repository.findSeriesProgressSummary(null);
        assertEquals(0, series.trackedSeriesCount());
        assertEquals("0m", series.formattedEpisodeTime());

        LifetimeStandingRow standing = repository.findLifetimeStanding(null);
        assertEquals(100, standing.trustScore());
        assertEquals(0, standing.challengeBadgesEarned());
        assertEquals(0, standing.milestonesEarned());

        verifyNoInteractions(jdbcTemplate);
    }

    @Test
    void buildDashboardComputesKpisTopThreeGenresMultiGenreMixPersonaRadarAndPartialCadence() {
        WatchWrappedRepository repo = mock(WatchWrappedRepository.class);
        when(repo.findAvailableWatchYears(2L)).thenReturn(List.of(2026, 2025));
        when(repo.findCoreMetrics(2L, null, null)).thenReturn(new CoreMetricsRow(
                5, 5, 4, 4, 3, 1, 1, 1, 4, 570, 525, 45,
                8.83, 9.20, 8.70, 8.50, 8.40, 9.00,
                8.41, 8.60, 8.50, 8.30, 8.20, 8.40, 8.50,
                24, 4
        ));
        when(repo.findGenreBreakdown(2L, null, null)).thenReturn(List.of(
                new GenreStatRow("Thriller", 2, 2, 240, 9.10),
                new GenreStatRow("Comedy", 2, 2, 210, 8.75),
                new GenreStatRow("Romance", 1, 1, 123, 9.15),
                new GenreStatRow("Drama", 1, 1, 155, 8.40)
        ));
        when(repo.findMonthlyCadence(2L, null, null)).thenReturn(List.of(
                new CadenceRawRow(2025, 11, null, 1, 0, 120),
                new CadenceRawRow(2026, 7, null, 1, 0, 123),
                new CadenceRawRow(2026, 9, null, 1, 0, 102),
                new CadenceRawRow(2026, 11, null, 2, 1, 225)
        ));
        when(repo.findHabitHighlights(2L, null, null)).thenReturn(List.of(
                new HighlightRawRow("HIGHEST_RATED", 2L, "About Time", "MOVIE", "Romance", 2013, 123,
                        "/about.jpg", 9.15, null, 1, LocalDate.of(2026, 11, 16), null),
                new HighlightRawRow("MOST_REWATCHED", 1L, "Searching", "MOVIE", "Thriller", 2018, 102,
                        "/searching.jpg", 9.35, null, 2, LocalDate.of(2026, 11, 28), null),
                new HighlightRawRow("LATEST_WATCH", 3L, "Piku", "MOVIE", "Comedy", 2015, 123,
                        "/piku.jpg", 8.55, null, 1, LocalDate.of(2026, 11, 22), null),
                new HighlightRawRow("SPICY_TAKE", 7L, "You", "SERIES", "Thriller", 2018, 45,
                        "/you.jpg", 9.20, 7.50, 2, LocalDate.of(2026, 11, 20), null),
                new HighlightRawRow("TOP_VIBE", null, null, null, null, null, 0, null, null, null, 3, null, "Comfort Watch"),
                new HighlightRawRow("TOP_VIBE", null, null, null, null, null, 0, null, null, null, 2, null, "Whodunit"),
                new HighlightRawRow("TOP_VIBE", null, null, null, null, null, 0, null, null, null, 2, null, "Fast-Paced Thriller"),
                new HighlightRawRow("PEAK_DAY", null, null, null, null, null, 0, null, null, null, 3, null, "6"),
                new HighlightRawRow("TOP_COUNTRY", null, null, null, null, null, 0, null, null, null, 2, null, "India"),
                new HighlightRawRow("TOP_DECADE", null, null, null, null, null, 0, null, null, null, 4, null, "2010")
        ));
        when(repo.findSeriesProgressSummary(2L)).thenReturn(
                new SeriesProgressSummary(1, 0, 1, 4, 184, "3h 4m", 3.1)
        );

        WatchWrappedService service = new WatchWrappedService(repo);
        WatchWrappedDashboard dashboard = service.buildDashboard(
                2L, "Suhaila Obdhi", "all", null, LocalDate.of(2027, 6, 1));

        assertEquals("all", dashboard.period().mode());
        assertTrue(dashboard.hasLifetimeActivity());
        assertTrue(dashboard.hasPeriodActivity());
        assertEquals(5, dashboard.totalWatchLogs());
        assertEquals(4, dashboard.uniqueTitles());
        assertEquals(1, dashboard.rewatchCount());
        assertEquals(20, dashboard.rewatchRatePercent());
        assertEquals("9h 30m", dashboard.formattedTotalTime());
        assertEquals(9.5, dashboard.totalHours(), 0.0001);
        assertTrue(dashboard.runtimeEquivalent().contains("Interstellar"));

        assertEquals(0.42, dashboard.ratingDelta(), 0.0001);
        assertEquals("+0.42", dashboard.formattedRatingDelta());
        assertEquals(8.60, dashboard.sameTitlesCommunityAvg(), 0.0001);
        assertEquals("+0.23", dashboard.formattedSameTitlesDelta());
        assertEquals("Warm Appreciator", dashboard.criticPersona().title());

        assertEquals(3, dashboard.topThreeGenres().size());
        assertEquals(4, dashboard.genreDistribution().size());
        assertEquals("Thriller", dashboard.topGenreName());
        assertEquals(100, dashboard.topThreeGenres().get(0).barWidthPercent());
        int shareSum = dashboard.genreDistribution().stream().mapToInt(GenreStatView::sharePercent).sum();
        assertTrue(shareSum >= 98 && shareSum <= 102,
                "Expected multi-genre sharePercent to normalize against total genre mentions (~100%), got: " + shareSum);

        assertEquals(5, dashboard.categoryComparisons().size());
        assertEquals(5, dashboard.radarChart().vertices().size());
        assertEquals(5, dashboard.radarChart().userPolygonPoints().split("\\s+").length);
        assertEquals("Story", dashboard.radarChart().signatureCategory());

        // Anchored to latest watched month (Nov 2026), not today (Jun 2027); 2025-11 falls outside 12-month span.
        assertEquals(12, dashboard.cadence().bars().size());
        assertTrue(dashboard.cadence().hasActivity());
        assertEquals(4, dashboard.cadence().windowWatchCount());
        assertTrue(dashboard.cadence().partialLifetimeWindow());
        assertTrue(dashboard.cadence().subtitle().contains("Dec 2025") && dashboard.cadence().subtitle().contains("Nov 2026"));
        assertTrue(dashboard.cadence().bars().get(11).peak());

        assertNotNull(dashboard.highlights().spicyTake());
        assertEquals("Unapologetic Champion", dashboard.highlights().spicyTake().stanceLabel());
        assertEquals("+1.70", dashboard.highlights().spicyTake().formattedDelta());
        assertEquals("/reviews/media/7", dashboard.highlights().spicyTake().reviewUrl());

        assertEquals(3, dashboard.highlights().topVibes().size());
        assertEquals("Saturday", dashboard.highlights().cinemaNight().peakDayName());
        assertEquals(80, dashboard.highlights().cinemaNight().weekendPercent());
        assertEquals("Weekend Premiere Regular", dashboard.highlights().cinemaNight().habitTitle());
        assertEquals("India", dashboard.highlights().topCountry());
        assertEquals("2010s", dashboard.highlights().topDecade());

        assertTrue(dashboard.ticketReceipt().serialCode().startsWith("CC-ALL-"));
        assertEquals("Suhaila Obdhi", dashboard.ticketReceipt().holderName());
        assertTrue(dashboard.ticketReceipt().shareableText().contains(dashboard.archetype().title()));
        assertTrue(dashboard.ticketReceipt().shareableText().contains("9h 30m"));
        assertTrue(dashboard.ticketReceipt().shareableText().codePoints().noneMatch(cp -> cp > 0x2600),
                "Expected emoji-free plain text ticket summary");

        assertEquals(4, dashboard.seriesProgress().totalWatchedEpisodes());
        assertEquals("3h 4m", dashboard.seriesProgress().formattedEpisodeTime());
    }

    @Test
    void buildDashboardHandlesBrandNewUserAndEmptyFilteredPeriodWithoutDivisionByZero() {
        WatchWrappedRepository newUserRepo = mock(WatchWrappedRepository.class);
        when(newUserRepo.findAvailableWatchYears(9L)).thenReturn(List.of());
        when(newUserRepo.findCoreMetrics(9L, null, null)).thenReturn(new CoreMetricsRow(
                0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0,
                null, null, null, null, null, null,
                8.35, null, 8.5, 8.2, 8.3, 8.1, 8.4,
                12, 4
        ));
        when(newUserRepo.findSeriesProgressSummary(9L)).thenReturn(
                new SeriesProgressSummary(1, 0, 1, 2, 90, "1h 30m", 1.5)
        );

        WatchWrappedService newUserService = new WatchWrappedService(newUserRepo);
        WatchWrappedDashboard brandNew = newUserService.buildDashboard(
                9L, "New Viewer", "all", null, LocalDate.of(2026, 12, 12));

        assertFalse(brandNew.hasLifetimeActivity());
        assertFalse(brandNew.hasPeriodActivity());
        assertEquals(0, brandNew.rewatchRatePercent());
        assertNull(brandNew.topGenreName());
        assertTrue(brandNew.topThreeGenres().isEmpty());
        assertEquals("The Opening-Night Newcomer", brandNew.archetype().title());
        assertEquals("Ready for opening credits", brandNew.runtimeEquivalent());
        assertNull(brandNew.highlights().spicyTake());
        assertEquals(8.35, brandNew.communityAvgOverall(), 0.0001);
        assertEquals(2, brandNew.seriesProgress().totalWatchedEpisodes());
        verify(newUserRepo, never()).findGenreBreakdown(any(), any(), any());
        verify(newUserRepo, never()).findHabitHighlights(any(), any(), any());

        WatchWrappedRepository quietWindowRepo = mock(WatchWrappedRepository.class);
        LocalDate today = LocalDate.of(2026, 12, 12);
        LocalDate start30d = today.minusDays(29);
        when(quietWindowRepo.findAvailableWatchYears(2L)).thenReturn(List.of(2026));
        when(quietWindowRepo.findCoreMetrics(2L, start30d, today)).thenReturn(new CoreMetricsRow(
                4, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0,
                null, null, null, null, null, null,
                8.40, null, 8.5, 8.3, 8.2, 8.4, 8.5,
                15, 4
        ));
        when(quietWindowRepo.findSeriesProgressSummary(2L)).thenReturn(SeriesProgressSummary.empty());

        WatchWrappedDashboard emptyPeriod = new WatchWrappedService(quietWindowRepo)
                .buildDashboard(2L, "Obdhi", "30d", null, today);

        assertTrue(emptyPeriod.hasLifetimeActivity());
        assertFalse(emptyPeriod.hasPeriodActivity());
        assertEquals("30d", emptyPeriod.period().mode());
        assertEquals(4, emptyPeriod.cadence().bars().size());
        assertFalse(emptyPeriod.cadence().hasActivity());
        assertTrue(emptyPeriod.cadence().bars().stream().allMatch(b -> b.barHeightPercent() == 0 && !Double.isNaN(b.svgBarHeight())));
    }

    @Test
    void resolvePeriodSelectionHandlesAll30dValidYearAndInvalidFallbacks() {
        WatchWrappedService service = new WatchWrappedService(mock(WatchWrappedRepository.class));
        LocalDate today = LocalDate.of(2026, 12, 12);
        List<Integer> years = List.of(2026, 2025);

        PeriodSelection all = service.resolvePeriodSelection(null, null, years, today);
        assertEquals("all", all.mode());
        assertNull(all.startDate());
        assertNull(all.endDate());

        PeriodSelection last30 = service.resolvePeriodSelection("30d", null, years, today);
        assertEquals("30d", last30.mode());
        assertEquals(LocalDate.of(2026, 11, 13), last30.startDate());
        assertEquals(today, last30.endDate());

        PeriodSelection yr2026 = service.resolvePeriodSelection("all", "2026", years, today);
        assertEquals("year", yr2026.mode());
        assertEquals(2026, yr2026.year());
        assertEquals(LocalDate.of(2026, 1, 1), yr2026.startDate());
        assertEquals(LocalDate.of(2026, 12, 31), yr2026.endDate());
        assertEquals("2026 Wrapped", yr2026.label());

        assertEquals("all", service.resolvePeriodSelection("all", "abc", years, today).mode());
        assertEquals("all", service.resolvePeriodSelection("all", "1800", years, today).mode());
        assertEquals("all", service.resolvePeriodSelection("all", "2099", years, today).mode());
        assertEquals("all", service.resolvePeriodSelection("bogus", null, years, today).mode());
    }

    @Test
    void classifyCriticPersonaArchetypesAndRuntimeEquivalentsCoverAllThresholds() {
        WatchWrappedService service = new WatchWrappedService(mock(WatchWrappedRepository.class));

        CriticPersona generous = service.classifyCriticPersona(9.00, 8.20);
        assertEquals("Generous Enthusiast", generous.title());
        assertEquals("is-warm", generous.toneClass());

        CriticPersona warm = service.classifyCriticPersona(8.50, 8.25);
        assertEquals("Warm Appreciator", warm.title());
        assertEquals("is-warm", warm.toneClass());

        CriticPersona aligned = service.classifyCriticPersona(8.30, 8.30);
        assertEquals("Crowd-Aligned Cinephile", aligned.title());
        assertEquals("is-neutral", aligned.toneClass());

        CriticPersona selective = service.classifyCriticPersona(8.00, 8.30);
        assertEquals("Selective Critic", selective.title());
        assertEquals("is-sharp", selective.toneClass());

        CriticPersona auteur = service.classifyCriticPersona(7.20, 8.20);
        assertEquals("Discerning Auteur Critic", auteur.title());
        assertEquals("is-sharp", auteur.toneClass());

        assertEquals("First Critic in the Circle", service.classifyCriticPersona(8.50, null).title());
        assertEquals("Unrated Explorer", service.classifyCriticPersona(null, 8.20).title());

        WrappedArchetype newcomer = service.buildWrappedArchetype(null, List.of(), 0, 0, 0, null);
        assertEquals("The Opening-Night Newcomer", newcomer.title());
        assertEquals("The Comfort-Watch Loyal",
                service.buildWrappedArchetype("Drama", List.of(), 2, 40, 5, 0.1).title());
        assertEquals("The Midnight Plot Detective",
                service.buildWrappedArchetype("Thriller", List.of(), 0, 0, 3, 0.1).title());
        assertEquals("The High-Voltage Worldbuilder",
                service.buildWrappedArchetype("Anime", List.of(), 0, 0, 3, 0.1).title());
        assertEquals("The Warm-Light Romantic",
                service.buildWrappedArchetype("Romance", List.of(), 0, 0, 3, 0.1).title());
        assertEquals("The Late-Show Thrill Seeker",
                service.buildWrappedArchetype("Horror", List.of(), 0, 0, 3, 0.1).title());
        assertEquals("The Velvet-Rope Auteur",
                service.buildWrappedArchetype("Drama", List.of(), 0, 0, 3, -0.55).title());
        assertEquals("The Wide-Screen Eclectic",
                service.buildWrappedArchetype("Documentary", List.of(new VibeTagStat("Thoughtful", 2)), 0, 0, 3, 0.1).title());

        assertEquals("Ready for opening credits", service.buildRuntimeEquivalent(0));
        assertEquals("A crisp short-feature warm-up", service.buildRuntimeEquivalent(90));
        assertTrue(service.buildRuntimeEquivalent(204).contains("Searching"));
        assertTrue(service.buildRuntimeEquivalent(507).contains("Interstellar"));
        assertTrue(service.buildRuntimeEquivalent(1372).contains("Lord of the Rings"));
        assertTrue(service.buildRuntimeEquivalent(2880).contains("full days"));
    }

    @Test
    void hallOfFameDeduplicatesRepeatedMediaIdsFallsBackToLongestFeatureAndClassifiesSpicyTakes() {
        WatchWrappedRepository repo = mock(WatchWrappedRepository.class);
        when(repo.findAvailableWatchYears(2L)).thenReturn(List.of(2026));
        when(repo.findCoreMetrics(2L, null, null)).thenReturn(new CoreMetricsRow(
                2, 2, 2, 2, 2, 0, 0, 0, 0, 265, 265, 0,
                8.50, 8.5, 8.5, 8.5, 8.5, 8.5,
                8.50, 8.50, 8.5, 8.5, 8.5, 8.5, 8.5,
                6, 3
        ));
        when(repo.findGenreBreakdown(2L, null, null)).thenReturn(List.of(
                new GenreStatRow("Thriller", 2, 2, 265, 8.50)
        ));
        when(repo.findMonthlyCadence(2L, null, null)).thenReturn(List.of(
                new CadenceRawRow(2026, 11, null, 2, 0, 265)
        ));
        when(repo.findSeriesProgressSummary(2L)).thenReturn(SeriesProgressSummary.empty());

        // Case 1: Single title wins all 3 slots -> deduplicated to 1 card; Tough Crowd spicy take.
        when(repo.findHabitHighlights(2L, null, null)).thenReturn(List.of(
                new HighlightRawRow("HIGHEST_RATED", 1L, "Searching", "MOVIE", "Thriller", 2018, 102,
                        "/s.jpg", 8.00, null, 1, LocalDate.of(2026, 11, 10), null),
                new HighlightRawRow("MOST_REWATCHED", 1L, "Searching", "MOVIE", "Thriller", 2018, 102,
                        "/s.jpg", 8.00, null, 2, LocalDate.of(2026, 11, 10), null),
                new HighlightRawRow("LATEST_WATCH", 1L, "Searching", "MOVIE", "Thriller", 2018, 102,
                        "/s.jpg", 8.00, null, 1, LocalDate.of(2026, 11, 10), null),
                new HighlightRawRow("SPICY_TAKE", 1L, "Searching", "MOVIE", "Thriller", 2018, 102,
                        "/s.jpg", 7.40, 8.25, 3, LocalDate.of(2026, 11, 10), null)
        ));

        WatchWrappedService service = new WatchWrappedService(repo);
        WatchWrappedDashboard singleTitle = service.buildDashboard(2L, "Obdhi", "all", null, LocalDate.of(2026, 12, 12));
        assertEquals(1, singleTitle.highlights().spotlights().size());
        assertEquals("Tough Crowd", singleTitle.highlights().spicyTake().stanceLabel());
        assertEquals("-0.85", singleTitle.highlights().spicyTake().formattedDelta());

        // Case 2: No MOST_REWATCHED -> falls back to LONGEST_FEATURE; Mind-Meld spicy take.
        when(repo.findHabitHighlights(2L, null, null)).thenReturn(List.of(
                new HighlightRawRow("HIGHEST_RATED", 1L, "Searching", "MOVIE", "Thriller", 2018, 102,
                        "/s.jpg", 9.00, null, 1, LocalDate.of(2026, 11, 10), null),
                new HighlightRawRow("LONGEST_FEATURE", 3L, "Drishyam", "MOVIE", "Thriller", 2015, 163,
                        "/d.jpg", 8.60, null, 1, LocalDate.of(2026, 11, 15), null),
                new HighlightRawRow("LATEST_WATCH", 3L, "Drishyam", "MOVIE", "Thriller", 2015, 163,
                        "/d.jpg", 8.60, null, 1, LocalDate.of(2026, 11, 15), null),
                new HighlightRawRow("SPICY_TAKE", 3L, "Drishyam", "MOVIE", "Thriller", 2015, 163,
                        "/d.jpg", 8.60, 8.45, 2, LocalDate.of(2026, 11, 15), null),
                new HighlightRawRow("TOP_DECADE", null, null, null, null, null, 0, null, null, null, 2, null, "2010")
        ));

        WatchWrappedDashboard fallback = service.buildDashboard(2L, "Obdhi", "all", null, LocalDate.of(2026, 12, 12));
        assertEquals(2, fallback.highlights().spotlights().size());
        assertEquals("Longest Feature", fallback.highlights().spotlights().get(1).badgeLabel());
        assertEquals("/reviews/media/3", fallback.highlights().spotlights().get(1).reviewUrl());
        assertEquals("/diary/title/3", fallback.highlights().spotlights().get(1).diaryUrl());
        assertEquals("/platforms/media/3", fallback.highlights().spotlights().get(1).platformUrl());
        assertEquals("2010s", fallback.highlights().topDecade());
        assertEquals("Circle Mind-Meld", fallback.highlights().spicyTake().stanceLabel());
    }

    @Test
    void statsControllerResolvesUserDelegatesToServiceAndHandlesLegacyAlias() {
        WatchWrappedService wrappedService = mock(WatchWrappedService.class);
        UserRepository userRepository = mock(UserRepository.class);

        User obdhi = new User();
        obdhi.setId(2L);
        obdhi.setName("Suhaila Obdhi");
        obdhi.setEmail("obdhi@cinecircle.com");
        when(userRepository.findByEmail("obdhi@cinecircle.com")).thenReturn(Optional.of(obdhi));

        WatchWrappedDashboard stubDashboard = mock(WatchWrappedDashboard.class);
        when(wrappedService.buildDashboard(2L, "Suhaila Obdhi", "30d", null)).thenReturn(stubDashboard);

        StatsController controller = new StatsController(wrappedService, userRepository);
        Principal principal = () -> "  OBDHI@CineCircle.com ";
        ConcurrentModel model = new ConcurrentModel();

        String view = controller.showWatchWrapped("30d", null, principal, model);

        assertEquals("stats/wrapped", view);
        assertSame(obdhi, model.getAttribute("currentUser"));
        assertSame(stubDashboard, model.getAttribute("dashboard"));
        verify(wrappedService, times(1)).buildDashboard(2L, "Suhaila Obdhi", "30d", null);

        assertEquals("redirect:/watch-wrapped", controller.redirectLegacyStats());
        assertEquals("redirect:/watch-wrapped", controller.handleInvalidParameterType());
    }

    @Test
    void wrappedTemplateRendersAllThreeStatesWithoutThymeleafErrors() {
        SpringTemplateEngine engine = new SpringTemplateEngine();
        ITemplateResolver navbarStubResolver = new ITemplateResolver() {
            @Override
            public String getName() {
                return "navbarStub";
            }

            @Override
            public Integer getOrder() {
                return 1;
            }

            @Override
            public TemplateResolution resolveTemplate(IEngineConfiguration configuration,
                                                      String ownerTemplate,
                                                      String template,
                                                      Map<String, Object> templateResolutionAttributes) {
                if ("fragments/navbar".equals(template)) {
                    return new TemplateResolution(
                            new StringTemplateResource("<nav th:fragment=\"navbar\">Navbar</nav>"),
                            TemplateMode.HTML,
                            org.thymeleaf.cache.NonCacheableCacheEntryValidity.INSTANCE
                    );
                }
                return null;
            }
        };
        ClassLoaderTemplateResolver classpathResolver = new ClassLoaderTemplateResolver();
        classpathResolver.setOrder(2);
        classpathResolver.setPrefix("templates/");
        classpathResolver.setSuffix(".html");
        classpathResolver.setTemplateMode(TemplateMode.HTML);
        classpathResolver.setCharacterEncoding("UTF-8");

        engine.addTemplateResolver(navbarStubResolver);
        engine.addTemplateResolver(classpathResolver);

        User obdhi = new User();
        obdhi.setId(2L);
        obdhi.setName("Suhaila Obdhi");
        obdhi.setEmail("obdhi@cinecircle.com");

        // State C: Full active dashboard (also test with Locale.GERMANY to guarantee CSS decimal points stay '.')
        WatchWrappedRepository activeRepo = mock(WatchWrappedRepository.class);
        when(activeRepo.findAvailableWatchYears(2L)).thenReturn(List.of(2026, 2025));
        when(activeRepo.findCoreMetrics(2L, null, null)).thenReturn(new CoreMetricsRow(
                5, 5, 4, 4, 3, 1, 1, 1, 4, 570, 525, 45,
                8.83, 9.20, 8.70, 8.50, 8.40, 9.00,
                8.41, 8.60, 8.50, 8.30, 8.20, 8.40, 8.50,
                24, 4
        ));
        when(activeRepo.findGenreBreakdown(2L, null, null)).thenReturn(List.of(
                new GenreStatRow("Thriller", 2, 2, 240, 9.10),
                new GenreStatRow("Comedy", 2, 2, 210, 8.75),
                new GenreStatRow("Romance", 1, 1, 123, 9.15)
        ));
        when(activeRepo.findMonthlyCadence(2L, null, null)).thenReturn(List.of(
                new CadenceRawRow(2025, 11, null, 1, 0, 120),
                new CadenceRawRow(2026, 11, null, 2, 2, 225)
        ));
        when(activeRepo.findHabitHighlights(2L, null, null)).thenReturn(List.of(
                new HighlightRawRow("HIGHEST_RATED", 2L, "About Time", "MOVIE", "Romance", 2013, 123,
                        "/about.jpg", 9.15, null, 1, LocalDate.of(2026, 11, 16), null),
                new HighlightRawRow("SPICY_TAKE", 7L, "You", "SERIES", "Thriller", 2018, 45,
                        "/you.jpg", 9.20, 7.50, 2, LocalDate.of(2026, 11, 20), null),
                new HighlightRawRow("TOP_VIBE", null, null, null, null, null, 0, null, null, null, 3, null, "Comfort Watch"),
                new HighlightRawRow("PEAK_DAY", null, null, null, null, null, 0, null, null, null, 3, null, "6"),
                new HighlightRawRow("TOP_COUNTRY", null, null, null, null, null, 0, null, null, null, 2, null, "India"),
                new HighlightRawRow("TOP_DECADE", null, null, null, null, null, 0, null, null, null, 4, null, "2010"),
                new HighlightRawRow("TOP_DIRECTOR", null, null, null, null, null, 0, null, null, null, 2, null, "Christopher Nolan"),
                new HighlightRawRow("TOP_ACTOR", null, null, null, null, null, 0, null, null, null, 2, null, "Matthew McConaughey"),
                new HighlightRawRow("TOP_LANGUAGE", null, null, null, null, null, 0, null, null, null, 2, null, "bn"),
                new HighlightRawRow("TOP_LANGUAGE", null, null, null, null, null, 0, null, null, null, 2, null, "en"),
                new HighlightRawRow("TOP_LANGUAGE", null, null, null, null, null, 0, null, null, null, 1, null, "ja")
        ));
        when(activeRepo.findSeriesProgressSummary(2L)).thenReturn(
                new SeriesProgressSummary(1, 0, 1, 4, 184, "3h 4m", 3.1)
        );
        when(activeRepo.findLifetimeStanding(2L)).thenReturn(
                new LifetimeStandingRow(124, 2, 3, 1, 5)
        );

        WatchWrappedService activeService = new WatchWrappedService(activeRepo);
        WatchWrappedDashboard activeDashboard = activeService.buildDashboard(
                2L, "Suhaila Obdhi", "all", null, LocalDate.of(2026, 12, 12));

        JakartaServletWebApplication webApp = JakartaServletWebApplication.buildApplication(new MockServletContext());
        var exchange = webApp.buildExchange(new MockHttpServletRequest(), new MockHttpServletResponse());

        WebContext activeCtx = new WebContext(exchange, Locale.GERMANY);
        activeCtx.setVariable("currentUser", obdhi);
        activeCtx.setVariable("dashboard", activeDashboard);
        String activeHtml = engine.process("stats/wrapped", activeCtx);

        assertTrue(activeHtml.contains("Watch-Wrapped"));
        assertTrue(activeHtml.contains("The Midnight Plot Detective"));
        assertTrue(activeHtml.contains("CC-ALL-0002"));
        assertTrue(activeHtml.contains("Unapologetic Champion"));
        assertTrue(activeHtml.contains("(2 peers)"));
        assertTrue(activeHtml.contains("width:88.3%;"), "Expected POINT decimal separator in CSS width under non-US locale");
        assertTrue(activeHtml.contains("2 rewatches"), "Expected pluralized rewatches in cadence tooltip");
        assertTrue(activeHtml.contains("Christopher Nolan"));
        assertTrue(activeHtml.contains("Matthew McConaughey"));
        assertTrue(activeHtml.contains("Bangla"));
        assertTrue(activeHtml.contains("World Cinema Mix"));
        assertTrue(activeHtml.contains("Current Standing &amp; Lifetime Trophies"));
        assertTrue(activeHtml.contains("Spoiler Sentinel"));
        assertFalse(activeHtml.contains("Subtitles-On"), "Must avoid misleading Subtitles-On label for multilingual viewers");

        // State A: Brand-new user
        WatchWrappedRepository emptyRepo = mock(WatchWrappedRepository.class);
        when(emptyRepo.findAvailableWatchYears(9L)).thenReturn(List.of());
        when(emptyRepo.findCoreMetrics(9L, null, null)).thenReturn(CoreMetricsRow.empty());
        when(emptyRepo.findSeriesProgressSummary(9L)).thenReturn(SeriesProgressSummary.empty());
        WatchWrappedDashboard emptyDash = new WatchWrappedService(emptyRepo)
                .buildDashboard(9L, "New Viewer", "all", null, LocalDate.of(2026, 12, 12));

        WebContext emptyCtx = new WebContext(exchange, Locale.ENGLISH);
        emptyCtx.setVariable("currentUser", obdhi);
        emptyCtx.setVariable("dashboard", emptyDash);
        String emptyHtml = engine.process("stats/wrapped", emptyCtx);
        assertTrue(emptyHtml.contains("Your Watch-Wrapped Awaits"));

        // State B: Empty filtered period (30d)
        WatchWrappedRepository quietRepo = mock(WatchWrappedRepository.class);
        LocalDate today = LocalDate.of(2026, 12, 12);
        when(quietRepo.findAvailableWatchYears(2L)).thenReturn(List.of(2026));
        when(quietRepo.findCoreMetrics(2L, today.minusDays(29), today)).thenReturn(new CoreMetricsRow(
                4, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0,
                null, null, null, null, null, null,
                8.40, null, 8.5, 8.3, 8.2, 8.4, 8.5,
                15, 4
        ));
        when(quietRepo.findSeriesProgressSummary(2L)).thenReturn(SeriesProgressSummary.empty());
        WatchWrappedDashboard quietDash = new WatchWrappedService(quietRepo)
                .buildDashboard(2L, "Suhaila Obdhi", "30d", null, today);

        WebContext quietCtx = new WebContext(exchange, Locale.ENGLISH);
        quietCtx.setVariable("currentUser", obdhi);
        quietCtx.setVariable("dashboard", quietDash);
        String quietHtml = engine.process("stats/wrapped", quietCtx);
        assertTrue(quietHtml.contains("Switch to All Time"));
    }

    @Test
    void singleUserDatabaseShowsFirstCriticAndSameTitlesExcludesSelfWithMatchingParamCount() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        when(jdbcTemplate.query(
                anyString(),
                ArgumentMatchers.<RowMapper<Object>>any(),
                any(Object[].class)
        )).thenReturn(List.of());

        WatchWrappedRepository repo = new WatchWrappedRepository(jdbcTemplate);
        repo.findCoreMetrics(2L, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31));
        repo.findCoreMetrics(2L, null, null);
        repo.findHabitHighlights(2L, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31));
        repo.findLifetimeStanding(2L);

        ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Object[]> argsCaptor = ArgumentCaptor.forClass(Object[].class);
        verify(jdbcTemplate, times(4)).query(
                sqlCaptor.capture(),
                ArgumentMatchers.<RowMapper<?>>any(),
                argsCaptor.capture()
        );

        for (int i = 0; i < sqlCaptor.getAllValues().size(); i++) {
            String sql = sqlCaptor.getAllValues().get(i);
            Object[] args = argsCaptor.getAllValues().get(i);
            long placeholders = sql.chars().filter(ch -> ch == '?').count();
            assertEquals(placeholders, args.length,
                    "Expected SQL '?' count to match bound param count for query #" + i);
        }

        String coreSql = sqlCaptor.getAllValues().get(0).replaceAll("\\s+", " ").toUpperCase();
        assertTrue(coreSql.contains("PER_MEDIA_COMMUNITY AS ( SELECT MEDIA_ID, AVG(OVERALL_SCORE)::DOUBLE PRECISION AS MEDIA_AVG FROM COMMUNITY_LATEST_ALL WHERE USER_ID <> ?"),
                "Expected per_media_community to exclude self ratings (WHERE USER_ID <> ?), got: " + coreSql);

        WatchWrappedRepository singleUserRepo = mock(WatchWrappedRepository.class);
        when(singleUserRepo.findAvailableWatchYears(2L)).thenReturn(List.of(2026));
        when(singleUserRepo.findCoreMetrics(2L, null, null)).thenReturn(new CoreMetricsRow(
                2, 2, 2, 2, 2, 0, 0, 0, 1, 240, 240, 0,
                8.80, 9.0, 8.8, 8.6, 8.7, 8.9,
                8.80, null, 9.0, 8.8, 8.6, 8.7, 8.9,
                2, 1
        ));
        when(singleUserRepo.findGenreBreakdown(2L, null, null)).thenReturn(List.of(
                new GenreStatRow("Thriller", 2, 2, 240, 8.80)
        ));
        when(singleUserRepo.findMonthlyCadence(2L, null, null)).thenReturn(List.of(
                new CadenceRawRow(2026, 11, null, 2, 0, 240)
        ));
        when(singleUserRepo.findHabitHighlights(2L, null, null)).thenReturn(List.of());
        when(singleUserRepo.findSeriesProgressSummary(2L)).thenReturn(SeriesProgressSummary.empty());

        WatchWrappedDashboard loneDash = new WatchWrappedService(singleUserRepo)
                .buildDashboard(2L, "Solo Viewer", "all", null, LocalDate.of(2026, 12, 12));

        assertEquals("First Critic in the Circle", loneDash.criticPersona().title());
        assertNull(loneDash.sameTitlesCommunityAvg());
    }

    @Test
    void cinemaDnaWorldCinemaMixAndTrustTiersCoverAllEdges() {
        WatchWrappedRepository repo = mock(WatchWrappedRepository.class);
        when(repo.findAvailableWatchYears(2L)).thenReturn(List.of(2026));
        when(repo.findCoreMetrics(2L, null, null)).thenReturn(new CoreMetricsRow(
                10, 10, 8, 8, 6, 2, 2, 2, 5, 1100, 900, 200,
                8.50, 8.5, 8.5, 8.5, 8.5, 8.5,
                8.20, 8.30, 8.2, 8.2, 8.2, 8.2, 8.2,
                16, 4
        ));
        when(repo.findGenreBreakdown(2L, null, null)).thenReturn(List.of(
                new GenreStatRow("Drama", 5, 5, 600, 8.50)
        ));
        when(repo.findMonthlyCadence(2L, null, null)).thenReturn(List.of());
        when(repo.findSeriesProgressSummary(2L)).thenReturn(SeriesProgressSummary.empty());
        when(repo.findLifetimeStanding(2L)).thenReturn(new LifetimeStandingRow(130, 3, 4, 2, 7));
        when(repo.findHabitHighlights(2L, null, null)).thenReturn(List.of(
                new HighlightRawRow("TOP_DIRECTOR", null, null, null, null, null, 0, null, null, null, 3, null, "Satyajit Ray"),
                new HighlightRawRow("TOP_ACTOR", null, null, null, null, null, 0, null, null, null, 2, null, "Soumitra Chatterjee"),
                new HighlightRawRow("TOP_LANGUAGE", null, null, null, null, null, 0, null, null, null, 4, null, "bn"),
                new HighlightRawRow("TOP_LANGUAGE", null, null, null, null, null, 0, null, null, null, 2, null, "en"),
                new HighlightRawRow("TOP_LANGUAGE", null, null, null, null, null, 0, null, null, null, 1, null, "ja"),
                new HighlightRawRow("TOP_LANGUAGE", null, null, null, null, null, 0, null, null, null, 1, null, "ko"),
                new HighlightRawRow("TOP_LANGUAGE", null, null, null, null, null, 0, null, null, null, 1, null, "fr"),
                new HighlightRawRow("TOP_LANGUAGE", null, null, null, null, null, 0, null, null, null, 1, null, "fa")
        ));

        WatchWrappedService service = new WatchWrappedService(repo);
        WatchWrappedDashboard dash = service.buildDashboard(2L, "Obdhi", "all", null, LocalDate.of(2026, 12, 12));

        assertTrue(dash.highlights().hasCinemaDna());
        assertEquals("Satyajit Ray", dash.highlights().topDirector());
        assertEquals(3, dash.highlights().topDirectorCount());
        assertEquals("Soumitra Chatterjee", dash.highlights().topActor());
        assertEquals(2, dash.highlights().topActorCount());
        assertEquals(6, dash.highlights().distinctLanguageCount());
        assertEquals(5, dash.highlights().languagesWatched().size(), "Display list should cap at top 5 languages");
        assertEquals("Bangla", dash.highlights().languagesWatched().get(0).label());
        assertEquals(40, dash.highlights().languagesWatched().get(0).sharePercent());

        LifetimeStandingSummary sentinel = service.buildLifetimeStanding(new LifetimeStandingRow(180, 1, 2, 1, 3));
        assertEquals(150, sentinel.trustScore());
        assertEquals("Spoiler Sentinel", sentinel.trustTierLabel());
        assertEquals("is-safe", sentinel.trustToneClass());

        LifetimeStandingSummary trusted = service.buildLifetimeStanding(new LifetimeStandingRow(100, 0, 0, 0, 0));
        assertEquals("Trusted Member", trusted.trustTierLabel());
        assertEquals("is-accent", trusted.trustToneClass());

        LifetimeStandingSummary watch = service.buildLifetimeStanding(new LifetimeStandingRow(55, 0, 0, 0, 0));
        assertEquals("On Watch", watch.trustTierLabel());
        assertEquals("is-warning", watch.trustToneClass());

        LifetimeStandingSummary probation = service.buildLifetimeStanding(new LifetimeStandingRow(-5, 0, 0, 0, 0));
        assertEquals(0, probation.trustScore());
        assertEquals("Probation Shield", probation.trustTierLabel());
        assertEquals("is-danger", probation.trustToneClass());
    }
}
