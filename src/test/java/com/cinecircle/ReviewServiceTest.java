package com.cinecircle;

import com.cinecircle.controller.ReviewController;
import com.cinecircle.model.MediaReviewSummary;
import com.cinecircle.model.Review;
import com.cinecircle.model.User;
import com.cinecircle.repository.ReviewRepository;
import com.cinecircle.repository.UserRepository;
import com.cinecircle.service.ReviewService;
import com.cinecircle.service.ReviewService.CatalogPageResult;
import com.cinecircle.service.ReviewService.HubCatalogStats;
import com.cinecircle.service.ReviewService.MyReviewStats;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.ui.ConcurrentModel;

import java.security.Principal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * Unit tests for Feature F06 (5-Category Breakdown Rating &amp; Review System).
 */
class ReviewServiceTest {

    @Test
    void serviceReconcilesDriftedStoredOverallScoreOnReadAndMyReviewStats() {
        // Mirrors Piku's seeded row in data.sql: Story 9, Acting 10, Visuals 8, Music 9, Rewatch 10
        // Weighted = 9*0.30 + 10*0.20 + 8*0.20 + 9*0.15 + 10*0.15 = 9.15, but data.sql stored 9.25.
        Review piku = review(4L, 1L, 3L, 9, 10, 8, 9, 10, 9.25, true);
        Review searching = review(1L, 1L, 1L, 9, 9, 8, 8, 9, 8.70, false); // weighted = 8.65

        ReviewRepository stubRepo = new ReviewRepository(null) {
            @Override
            public List<Review> findReviewsByUserId(Long userId) {
                return List.of(piku, searching);
            }

            @Override
            public List<Review> findReviewsByMediaId(Long mediaId) {
                return List.of(piku);
            }
        };

        ReviewService service = new ReviewService(stubRepo);

        List<Review> myReviews = service.getMyReviews(1L);
        assertEquals(9.15, myReviews.get(0).getOverallScore(), 0.0001,
                "Expected Piku review score to reconcile from stale 9.25 to exact weighted 9.15");
        assertEquals(8.65, myReviews.get(1).getOverallScore(), 0.0001,
                "Expected Searching review score to reconcile from stale 8.70 to exact weighted 8.65");

        MyReviewStats stats = service.computeMyReviewStats(myReviews);
        assertEquals(2, stats.totalReviews());
        assertEquals(8.90, stats.averageOverallScore(), 0.0001,
                "Expected average of 9.15 and 8.65 to be 8.90");
        assertEquals(1, stats.rewatchCount());

        List<Review> mediaReviews = service.getMediaReviews(3L);
        assertEquals(9.15, mediaReviews.get(0).getOverallScore(), 0.0001,
                "Expected detail feed review score to reconcile to exact weighted 9.15");
    }

    @Test
    void repositoryReadQueriesComputeCanonicalWeightedOverallScoreFromCategoryColumns() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        when(jdbcTemplate.query(
                anyString(),
                ArgumentMatchers.<RowMapper<MediaReviewSummary>>any(),
                any(Object[].class)
        )).thenReturn(List.of());
        when(jdbcTemplate.query(
                anyString(),
                ArgumentMatchers.<RowMapper<Review>>any(),
                any(Object[].class)
        )).thenReturn(List.of());

        ReviewRepository repository = new ReviewRepository(jdbcTemplate);
        repository.findHubCatalogSummaries(1L, null, "ALL", "highest");
        repository.findMediaSummaryById(3L, 1L);
        repository.findReviewsByMediaId(3L);
        repository.findReviewsByUserId(1L);

        ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
        verify(jdbcTemplate, times(4)).query(
                sqlCaptor.capture(),
                ArgumentMatchers.<RowMapper<?>>any(),
                any(Object[].class)
        );

        for (String sql : sqlCaptor.getAllValues()) {
            String normalized = sql.replaceAll("\\s+", " ").toUpperCase();
            assertTrue(normalized.contains("R.STORY_SCORE * 0.30"),
                    "Expected SQL read query to compute weighted overall_score from category scores, got: " + sql);
            assertTrue(normalized.contains("R.REWATCH_SCORE * 0.15"),
                    "Expected SQL read query to include rewatch weight in overall_score, got: " + sql);
        }
    }

    @Test
    void calculateWeightedScoreMatchesExactFormulaAndTwoDecimalRounding() {
        ReviewService service = new ReviewService(null);
        assertEquals(9.15, service.calculateWeightedScore(9, 10, 8, 9, 10), 0.0001);
        assertEquals(8.65, service.calculateWeightedScore(9, 9, 8, 8, 9), 0.0001);
        assertEquals(8.05, service.calculateWeightedScore(8, 8, 9, 8, 7), 0.0001);
        assertEquals(1.00, service.calculateWeightedScore(1, 1, 1, 1, 1), 0.0001);
        assertEquals(10.00, service.calculateWeightedScore(10, 10, 10, 10, 10), 0.0001);
    }

    @Test
    void hubCatalogPagePaginates24CardsClampsOutOfRangePagesAndKeepsFullStats() {
        List<MediaReviewSummary> catalog = new ArrayList<>();
        for (int i = 1; i <= 55; i++) {
            MediaReviewSummary item = summary((long) i, "Title " + i, "MOVIE", null);
            if (i <= 20) {
                item.setReviewerCount(2);
                item.setAvgOverall(8.5);
            }
            if (i <= 7) {
                item.setUserOverallScore(8.8);
            }
            catalog.add(item);
        }

        ReviewRepository stubRepo = new ReviewRepository(null) {
            @Override
            public List<MediaReviewSummary> findHubCatalogSummaries(Long currentUserId,
                                                                    String search,
                                                                    String mediaType,
                                                                    String sort) {
                return catalog;
            }
        };

        ReviewService service = new ReviewService(stubRepo);

        CatalogPageResult page1 = service.getHubCatalogPage(1L, null, "ALL", "highest", 1);
        assertEquals(25, page1.items().size());
        assertEquals(1, page1.currentPage());
        assertEquals(3, page1.totalPages());
        assertEquals(1, page1.showingFrom());
        assertEquals(25, page1.showingTo());
        assertFalse(page1.hasPrevious());
        assertTrue(page1.hasNext());
        assertEquals(55, page1.stats().totalTitles());
        assertEquals(20, page1.stats().communityRatedCount());
        assertEquals(7, page1.stats().userRatedCount());

        CatalogPageResult clampedHigh = service.getHubCatalogPage(1L, null, "ALL", "highest", 99);
        assertEquals(3, clampedHigh.currentPage());
        assertEquals(5, clampedHigh.items().size());
        assertEquals(51, clampedHigh.showingFrom());
        assertEquals(55, clampedHigh.showingTo());
        assertTrue(clampedHigh.hasPrevious());
        assertFalse(clampedHigh.hasNext());

        CatalogPageResult clampedLow = service.getHubCatalogPage(1L, null, "ALL", "highest", 0);
        assertEquals(1, clampedLow.currentPage());
        assertEquals(25, clampedLow.items().size());

        ReviewRepository emptyRepo = new ReviewRepository(null) {
            @Override
            public List<MediaReviewSummary> findHubCatalogSummaries(Long currentUserId,
                                                                    String search,
                                                                    String mediaType,
                                                                    String sort) {
                return List.of();
            }
        };
        CatalogPageResult emptyPage = new ReviewService(emptyRepo).getHubCatalogPage(1L, "nope", "ALL", "highest", 2);
        assertTrue(emptyPage.items().isEmpty());
        assertEquals(1, emptyPage.currentPage());
        assertEquals(1, emptyPage.totalPages());
        assertEquals(0, emptyPage.showingFrom());
        assertEquals(0, emptyPage.showingTo());
        assertFalse(emptyPage.hasPrevious());
        assertFalse(emptyPage.hasNext());
    }

    @Test
    void reviewControllerPaginatesCatalogTabAndExposesPaginationModelAttributes() {
        List<MediaReviewSummary> catalog = new ArrayList<>();
        for (int i = 1; i <= 30; i++) {
            catalog.add(summary((long) i, "Movie " + i, "MOVIE", null));
        }

        ReviewRepository stubRepo = new ReviewRepository(null) {
            @Override
            public List<MediaReviewSummary> findHubCatalogSummaries(Long currentUserId,
                                                                    String search,
                                                                    String mediaType,
                                                                    String sort) {
                return catalog;
            }
        };
        UserRepository userRepo = mock(UserRepository.class);
        User ayman = new User();
        ayman.setId(1L);
        ayman.setEmail("ayman@cinecircle.com");
        when(userRepo.findByEmail("ayman@cinecircle.com")).thenReturn(Optional.of(ayman));

        ReviewController controller = new ReviewController(new ReviewService(stubRepo), null, userRepo);
        Principal principal = () -> "ayman@cinecircle.com";
        ConcurrentModel model = new ConcurrentModel();

        String view = controller.showReviewsHub("catalog", "", "ALL", "highest", 2, principal, model);

        assertEquals("reviews/hub", view);
        assertEquals(5, ((List<?>) model.getAttribute("catalogItems")).size());
        assertEquals(2, model.getAttribute("currentPage"));
        assertEquals(2, model.getAttribute("totalPages"));
        assertEquals(26, model.getAttribute("showingFrom"));
        assertEquals(30, model.getAttribute("showingTo"));
        assertEquals(Boolean.TRUE, model.getAttribute("hasPrevious"));
        assertEquals(Boolean.FALSE, model.getAttribute("hasNext"));
        assertEquals(30, ((HubCatalogStats) model.getAttribute("hubStats")).totalTitles());
    }

    @Test
    void mediaSummaryExposesCrossFeatureUrlsWatchlistStateAndFormattedMoodTags() {
        MediaReviewSummary piku = summary(3L, "Piku", "MOVIE", "Feel-Good Road Trip,Comfort Watch,Slice of Life");
        MediaReviewSummary jjk = summary(8L, "Jujutsu Kaisen", "SERIES", " Fast-Paced Action , Supernatural,fast-paced action ");

        ReviewRepository stubRepo = new ReviewRepository(null) {
            @Override
            public Optional<MediaReviewSummary> findMediaSummaryById(Long mediaId, Long currentUserId) {
                return Long.valueOf(3L).equals(mediaId) ? Optional.of(piku) : Optional.of(jjk);
            }

            @Override
            public boolean isMediaInActiveWatchlist(Long userId, Long mediaId) {
                return Long.valueOf(1L).equals(userId) && Long.valueOf(3L).equals(mediaId);
            }
        };

        ReviewService service = new ReviewService(stubRepo);

        MediaReviewSummary movieDetail = service.getMediaSummary(3L, 1L).orElseThrow();
        assertEquals("/platforms/media/3", movieDetail.getPlatformDetailUrl());
        assertFalse(movieDetail.isSeries());
        assertNull(movieDetail.getEpisodeTrackerUrl());
        assertTrue(movieDetail.isInWatchlist());
        assertEquals(List.of("Feel-Good Road Trip", "Comfort Watch", "Slice of Life"), movieDetail.getVibeTagList());
        assertEquals("Feel-Good Road Trip, Comfort Watch, Slice of Life", movieDetail.getFormattedVibeTags());

        MediaReviewSummary seriesDetail = service.getMediaSummary(8L, 1L).orElseThrow();
        assertEquals("/platforms/media/8", seriesDetail.getPlatformDetailUrl());
        assertTrue(seriesDetail.isSeries());
        assertEquals("/episodes/8", seriesDetail.getEpisodeTrackerUrl());
        assertFalse(seriesDetail.isInWatchlist());
        assertEquals(List.of("Fast-Paced Action", "Supernatural"), seriesDetail.getVibeTagList());
        assertEquals("Fast-Paced Action, Supernatural", seriesDetail.getFormattedVibeTags());
    }

    @Test
    void repositoryChecksActiveWatchlistMembershipSafely() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        when(jdbcTemplate.queryForObject(anyString(), eq(Boolean.class), eq(1L), eq(3L))).thenReturn(Boolean.TRUE);

        ReviewRepository repository = new ReviewRepository(jdbcTemplate);
        assertTrue(repository.isMediaInActiveWatchlist(1L, 3L));

        ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
        verify(jdbcTemplate).queryForObject(sqlCaptor.capture(), eq(Boolean.class), eq(1L), eq(3L));
        String normalized = sqlCaptor.getValue().replaceAll("\\s+", " ").toUpperCase();
        assertTrue(normalized.contains("FROM WATCHLIST_ITEMS"));
        assertTrue(normalized.contains("IS_ARCHIVED = FALSE"));

        assertFalse(repository.isMediaInActiveWatchlist(null, 3L));
        assertFalse(repository.isMediaInActiveWatchlist(1L, null));
    }

    private static MediaReviewSummary summary(long mediaId, String title, String mediaType, String vibeTags) {
        MediaReviewSummary s = new MediaReviewSummary();
        s.setMediaId(mediaId);
        s.setTitle(title);
        s.setMediaType(mediaType);
        s.setVibeTags(vibeTags);
        s.setRuntimeMinutes(120);
        return s;
    }

    private static Review review(long id,
                                 long userId,
                                 long mediaId,
                                 int story,
                                 int acting,
                                 int visuals,
                                 int music,
                                 int rewatch,
                                 double storedOverall,
                                 boolean isRewatch) {
        Review r = new Review();
        r.setId(id);
        r.setUserId(userId);
        r.setMediaId(mediaId);
        r.setStoryScore(story);
        r.setActingScore(acting);
        r.setVisualsScore(visuals);
        r.setMusicScore(music);
        r.setRewatchScore(rewatch);
        r.setOverallScore(storedOverall);
        r.setRewatch(isRewatch);
        r.setWatchedDate(LocalDate.of(2026, 11, 15));
        return r;
    }
}
