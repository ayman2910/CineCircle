package com.cinecircle;

import com.cinecircle.model.Episode;
import com.cinecircle.model.EpisodeProgress;
import com.cinecircle.model.EpisodeViewModels.BingePaceStats;
import com.cinecircle.model.MediaItem;
import com.cinecircle.repository.EpisodeRepository;
import com.cinecircle.repository.EpisodeRepository.SeriesWithEpisodeCount;
import com.cinecircle.service.EpisodeService;
import com.cinecircle.service.EpisodeService.DashboardViewData;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class EpisodeServiceTest {

    @Test
    void flagsUnrealisticBingePaceOver24HoursPerDay() {
        EpisodeService service = new EpisodeService(null, null);

        List<Episode> episodes = new ArrayList<>();
        for (int i = 1; i <= 151; i++) {
            Episode ep = new Episode();
            ep.setId((long) i);
            ep.setSeriesMediaId(44L);
            ep.setSeasonNumber(1);
            ep.setEpisodeNumber(i);
            ep.setTitle("Episode " + i);
            ep.setRuntimeMinutes(48);
            episodes.add(ep);
        }

        EpisodeProgress progress = new EpisodeProgress();
        progress.setHighestSeason(1);
        progress.setHighestEpisode(0);
        progress.setWatchStatus("WATCHING");
        progress.setTargetFinishDate(LocalDate.now().plusDays(3));

        BingePaceStats stats = service.calculateStats(episodes, progress);

        assertTrue(stats.isUnrealisticPace(), "Expected >24h/day pace to be flagged as unrealistic");
        assertNotNull(stats.getPaceWarningMessage());
        assertEquals("Exceeds 24h/day — needs at least 6 days", stats.getPaceWarningMessage());
        assertFalse(stats.isOverdue());
        assertFalse(stats.isCompleted());
    }

    @Test
    void flagsUnrealisticPaceWhenFinishTodayExceeds24Hours() {
        EpisodeService service = new EpisodeService(null, null);

        List<Episode> episodes = new ArrayList<>();
        for (int i = 1; i <= 30; i++) {
            Episode ep = new Episode();
            ep.setSeasonNumber(1);
            ep.setEpisodeNumber(i);
            ep.setRuntimeMinutes(60);
            episodes.add(ep);
        }

        EpisodeProgress progress = new EpisodeProgress();
        progress.setHighestSeason(1);
        progress.setHighestEpisode(0);
        progress.setWatchStatus("WATCHING");
        progress.setTargetFinishDate(LocalDate.now());

        BingePaceStats stats = service.calculateStats(episodes, progress);

        assertTrue(stats.isUnrealisticPace());
        assertEquals("Exceeds 24h/day — needs at least 2 days", stats.getPaceWarningMessage());
    }

    @Test
    void doesNotFlagRealisticOrCompletedOrOverduePace() {
        EpisodeService service = new EpisodeService(null, null);

        List<Episode> episodes = new ArrayList<>();
        for (int i = 1; i <= 6; i++) {
            Episode ep = new Episode();
            ep.setSeasonNumber(1);
            ep.setEpisodeNumber(i);
            ep.setRuntimeMinutes(45);
            episodes.add(ep);
        }

        EpisodeProgress realistic = new EpisodeProgress();
        realistic.setHighestSeason(1);
        realistic.setHighestEpisode(0);
        realistic.setWatchStatus("WATCHING");
        realistic.setTargetFinishDate(LocalDate.now().plusDays(3));

        BingePaceStats realisticStats = service.calculateStats(episodes, realistic);
        assertFalse(realisticStats.isUnrealisticPace());
        assertNull(realisticStats.getPaceWarningMessage());

        EpisodeProgress overdue = new EpisodeProgress();
        overdue.setHighestSeason(1);
        overdue.setHighestEpisode(0);
        overdue.setWatchStatus("WATCHING");
        overdue.setTargetFinishDate(LocalDate.now().minusDays(2));

        BingePaceStats overdueStats = service.calculateStats(episodes, overdue);
        assertTrue(overdueStats.isOverdue());
        assertFalse(overdueStats.isUnrealisticPace());
        assertNull(overdueStats.getPaceWarningMessage());
    }

    @Test
    void paginatesAndFiltersUntrackedSeriesCatalog() {
        List<SeriesWithEpisodeCount> catalog = new ArrayList<>();
        for (int i = 1; i <= 30; i++) {
            MediaItem series = new MediaItem();
            series.setId((long) i);
            series.setTitle(i == 27 ? "Dark Matter" : String.format("Series %02d", i));
            series.setMediaType("SERIES");
            series.setGenre(i == 27 ? "Sci-Fi" : "Drama");
            series.setReleaseYear(i == 27 ? 2024 : 2020);
            catalog.add(new SeriesWithEpisodeCount(series, 10));
        }

        EpisodeRepository stubRepo = new EpisodeRepository(null) {
            @Override
            public List<SeriesWithEpisodeCount> findAllSeriesWithEpisodeCounts() {
                return catalog;
            }

            @Override
            public List<EpisodeProgress> findAllProgressByUserId(Long userId) {
                return List.of();
            }
        };

        EpisodeService service = new EpisodeService(stubRepo, null);

        DashboardViewData page1 = service.getDashboardData(1L, "ALL", null, 1);
        assertEquals(30, page1.getTotalUntrackedCount());
        assertEquals(30, page1.getFilteredUntrackedCount());
        assertEquals(24, page1.getUntrackedSeries().size());
        assertEquals(1, page1.getCurrentPage());
        assertEquals(2, page1.getTotalPages());
        assertEquals(1, page1.getShowingFrom());
        assertEquals(24, page1.getShowingTo());
        assertFalse(page1.isHasPreviousPage());
        assertTrue(page1.isHasNextPage());

        DashboardViewData page2 = service.getDashboardData(1L, "ALL", null, 99);
        assertEquals(2, page2.getCurrentPage(), "Out-of-range page should clamp to totalPages");
        assertEquals(6, page2.getUntrackedSeries().size());
        assertEquals(25, page2.getShowingFrom());
        assertEquals(30, page2.getShowingTo());
        assertTrue(page2.isHasPreviousPage());
        assertFalse(page2.isHasNextPage());

        DashboardViewData searched = service.getDashboardData(1L, "ALL", "sci-fi", 1);
        assertEquals(30, searched.getTotalUntrackedCount());
        assertEquals(1, searched.getFilteredUntrackedCount());
        assertEquals(1, searched.getUntrackedSeries().size());
        assertEquals("Dark Matter", searched.getUntrackedSeries().get(0).getSeries().getTitle());
        assertEquals(1, searched.getTotalPages());
    }

    @Test
    void formatsActivityStaleNudgePreSyncCountsNewEpisodesHintAndCreatorLanguageSearch() {
        EpisodeService service = new EpisodeService(null, null);
        LocalDateTime now = LocalDateTime.of(2026, 12, 18, 12, 0);

        EpisodeProgress completed = new EpisodeProgress();
        completed.setWatchStatus("COMPLETED");
        completed.setCompletedAt(LocalDateTime.of(2026, 12, 10, 21, 0));
        completed.setUpdatedAt(LocalDateTime.of(2026, 12, 10, 21, 0));
        assertEquals("Finished Dec 10", service.formatActivityLabel(completed, now));
        assertFalse(service.isStaleWatching(completed, now));

        EpisodeProgress recentWatching = new EpisodeProgress();
        recentWatching.setWatchStatus("WATCHING");
        recentWatching.setUpdatedAt(LocalDateTime.of(2026, 12, 15, 10, 0));
        assertEquals("Last logged 3d ago", service.formatActivityLabel(recentWatching, now));
        assertFalse(service.isStaleWatching(recentWatching, now));

        EpisodeProgress staleWatching = new EpisodeProgress();
        staleWatching.setWatchStatus("WATCHING");
        staleWatching.setUpdatedAt(LocalDateTime.of(2026, 11, 10, 10, 0));
        assertTrue(service.isStaleWatching(staleWatching, now));

        EpisodeProgress staleOnHold = new EpisodeProgress();
        staleOnHold.setWatchStatus("ON_HOLD");
        staleOnHold.setUpdatedAt(LocalDateTime.of(2026, 10, 1, 10, 0));
        assertFalse(service.isStaleWatching(staleOnHold, now));

        MediaItem returningSeries = new MediaItem();
        returningSeries.setId(50L);
        returningSeries.setTitle("Severance");
        returningSeries.setMediaType("SERIES");
        returningSeries.setGenre("Sci-Fi");
        returningSeries.setDirector("Dan Erickson");
        returningSeries.setOriginalLanguage("en");
        returningSeries.setSeriesStatus("Returning Series");
        returningSeries.setSeasonCount(2);
        returningSeries.setEpisodeCount(19);
        returningSeries.setBackdropPath("/sev-bg.jpg");

        assertEquals("2 Seasons · 19 eps", service.buildCatalogSpanLabel(returningSeries, 0));
        assertEquals(10, service.computeNewEpisodesDelta(returningSeries, 9));
        assertEquals("https://image.tmdb.org/t/p/w1280/sev-bg.jpg", service.resolveBackdropUrl(returningSeries.getBackdropPath()));

        MediaItem endedSeries = new MediaItem();
        endedSeries.setId(51L);
        endedSeries.setTitle("Taqdeer");
        endedSeries.setMediaType("SERIES");
        endedSeries.setGenre("Thriller");
        endedSeries.setDirector("Syed Ahmed Shawki");
        endedSeries.setOriginalLanguage("bn");
        endedSeries.setSeriesStatus("Ended");
        endedSeries.setSeasonCount(1);
        endedSeries.setEpisodeCount(8);
        assertEquals(0, service.computeNewEpisodesDelta(endedSeries, 6), "Ended series must not show new-episode re-sync hint");

        MediaItem emptyCounts = new MediaItem();
        emptyCounts.setId(52L);
        emptyCounts.setTitle("Unknown Show");
        emptyCounts.setMediaType("SERIES");
        assertEquals("Not synced", service.buildCatalogSpanLabel(emptyCounts, 0));

        EpisodeRepository stubRepo = new EpisodeRepository(null) {
            @Override
            public List<SeriesWithEpisodeCount> findAllSeriesWithEpisodeCounts() {
                return List.of(
                        new SeriesWithEpisodeCount(returningSeries, 0),
                        new SeriesWithEpisodeCount(endedSeries, 0)
                );
            }

            @Override
            public List<EpisodeProgress> findAllProgressByUserId(Long userId) {
                return List.of();
            }
        };
        EpisodeService searchService = new EpisodeService(stubRepo, null);

        DashboardViewData byCreator = searchService.getDashboardData(1L, "ALL", "dan erickson", 1);
        assertEquals(1, byCreator.getUntrackedSeries().size());
        assertEquals("Severance", byCreator.getUntrackedSeries().get(0).getSeries().getTitle());
        assertEquals("2 Seasons · 19 eps", byCreator.getUntrackedSeries().get(0).getCatalogSpanLabel());

        DashboardViewData byLanguage = searchService.getDashboardData(1L, "ALL", "bangla", 1);
        assertEquals(1, byLanguage.getUntrackedSeries().size());
        assertEquals("Taqdeer", byLanguage.getUntrackedSeries().get(0).getSeries().getTitle());
    }
}
