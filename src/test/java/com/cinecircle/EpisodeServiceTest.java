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
}
