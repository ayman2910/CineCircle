package com.cinecircle;

import com.cinecircle.model.MediaItem;
import com.cinecircle.model.MediaPlatformSummary;
import com.cinecircle.model.StreamingAvailability;
import com.cinecircle.repository.PlatformRepository;
import com.cinecircle.repository.PlatformRepository.CatalogPlatformRow;
import com.cinecircle.service.PlatformService;
import com.cinecircle.service.PlatformService.CatalogPageResult;
import com.cinecircle.service.PlatformService.SubscriptionCoverage;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ResultSetExtractor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * Unit tests for Feature F02 ("Where to Watch" streaming availability &amp; price tracker).
 */
class PlatformServiceTest {

    @Test
    void catalogAndDetailDeduplicateDuplicatePlatformAccessPairs() {
        MediaItem interstellar = media(10L, "Interstellar", "MOVIE", "Sci-Fi", 2014, "Edge of Your Seat,Epic,Smart Plot");

        // Mirrors 2x duplicate rows in Neon streaming_availability (16 rows -> 8 unique pairs),
        // including case/whitespace variants and priced vs unpriced duplicates.
        List<StreamingAvailability> duplicatedRows = new ArrayList<>(List.of(
                new StreamingAvailability(1L, 10L, "Prime Video", "SUBSCRIPTION", BigDecimal.ZERO),
                new StreamingAvailability(2L, 10L, " prime video ", "subscription", BigDecimal.ZERO),
                new StreamingAvailability(3L, 10L, "Prime Video", "RENT", null),
                new StreamingAvailability(4L, 10L, "Prime Video", "RENT", new BigDecimal("3.99")),
                new StreamingAvailability(5L, 10L, "Prime Video", "BUY", new BigDecimal("14.99")),
                new StreamingAvailability(6L, 10L, "Prime Video", "BUY", null),
                new StreamingAvailability(7L, 10L, "Apple TV+", "RENT", null),
                new StreamingAvailability(8L, 10L, "Apple TV+", "RENT", null),
                new StreamingAvailability(9L, 10L, "Apple TV+", "BUY", null),
                new StreamingAvailability(10L, 10L, "Apple TV+", "BUY", null),
                new StreamingAvailability(11L, 10L, "YouTube", "FREE", BigDecimal.ZERO),
                new StreamingAvailability(12L, 10L, "YouTube", "FREE", BigDecimal.ZERO),
                new StreamingAvailability(13L, 10L, "YouTube", "RENT", new BigDecimal("4.99")),
                new StreamingAvailability(14L, 10L, "YouTube", "RENT", new BigDecimal("3.49")),
                new StreamingAvailability(15L, 10L, "Google Play Movies", "BUY", null),
                new StreamingAvailability(16L, 10L, "Google Play Movies", "BUY", null)
        ));

        PlatformService service = new PlatformService(stubRepoFor(interstellar, duplicatedRows), null, null);

        CatalogPageResult page = service.getFilteredCatalogPage(
                List.of("Prime Video"), null, null, null, null, null, false, false, "most_platforms", 1);
        assertEquals(1, page.items().size());
        MediaPlatformSummary cardSummary = page.items().get(0);
        assertEquals(8, cardSummary.getPlatformCount(),
                "Expected 16 duplicated rows to collapse to 8 unique (platform, access_type) listings");

        MediaPlatformSummary detailSummary = service.getMediaDetail(10L, 1L, List.of("Prime Video")).orElseThrow();
        assertEquals(8, detailSummary.getAvailabilities().size(),
                "Expected detail table to collapse 16 duplicated rows to 8 unique pairs");

        StreamingAvailability primeRent = detailSummary.getAvailabilities().stream()
                .filter(sa -> "Prime Video".equals(sa.getPlatformName()) && "RENT".equals(sa.getAccessType()))
                .findFirst()
                .orElseThrow();
        assertEquals(new BigDecimal("3.99"), primeRent.getPrice(),
                "Expected priced duplicate row to win over unpriced duplicate");

        StreamingAvailability ytRent = detailSummary.getAvailabilities().stream()
                .filter(sa -> "YouTube".equals(sa.getPlatformName()) && "RENT".equals(sa.getAccessType()))
                .findFirst()
                .orElseThrow();
        assertEquals(new BigDecimal("3.49"), ytRent.getPrice(),
                "Expected cheaper duplicate row to win when both are priced");
    }

    @Test
    void repositoryReadQueriesDeduplicateByMediaPlatformAndAccessType() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        when(jdbcTemplate.query(
                anyString(),
                ArgumentMatchers.<ResultSetExtractor<List<MediaPlatformSummary>>>any(),
                any(Object[].class)
        )).thenReturn(List.of());

        PlatformRepository repository = new PlatformRepository(jdbcTemplate);
        repository.findAllMediaWithAvailability(null, null);
        repository.findMediaWithAvailabilityById(10L);

        ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
        verify(jdbcTemplate, times(2)).query(
                sqlCaptor.capture(),
                ArgumentMatchers.<ResultSetExtractor<List<MediaPlatformSummary>>>any(),
                any(Object[].class)
        );

        for (String sql : sqlCaptor.getAllValues()) {
            String normalized = sql.replaceAll("\\s+", " ").toUpperCase();
            assertTrue(normalized.contains("DISTINCT ON (SA.MEDIA_ID, LOWER(TRIM(SA.PLATFORM_NAME)), UPPER(TRIM(SA.ACCESS_TYPE)))"),
                    "Expected SQL read query to deduplicate via DISTINCT ON, got: " + sql);
        }
    }

    @Test
    void repositoryUpsertCollapsesExistingDuplicatesAndDeleteRemovesAllMatchingDuplicates() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        when(jdbcTemplate.update(
                argThat((String sql) -> sql != null && sql.toUpperCase().startsWith("UPDATE STREAMING_AVAILABILITY")),
                any(), any(), any(), any(), any(), any()
        )).thenReturn(2);

        PlatformRepository repository = new PlatformRepository(jdbcTemplate);
        repository.upsertAvailability(10L, "Prime Video", "RENT", new BigDecimal("3.99"));

        verify(jdbcTemplate).update(
                argThat((String sql) -> sql != null && sql.toUpperCase().contains("DELETE FROM STREAMING_AVAILABILITY")),
                eq(10L), eq("Prime Video"), eq("RENT")
        );

        reset(jdbcTemplate);
        repository.deleteAvailability(101L, 10L);

        ArgumentCaptor<String> deleteSqlCaptor = ArgumentCaptor.forClass(String.class);
        verify(jdbcTemplate).update(deleteSqlCaptor.capture(), eq(101L), eq(10L));
        String normalizedDelete = deleteSqlCaptor.getValue().replaceAll("\\s+", " ").toUpperCase();
        assertTrue(normalizedDelete.contains("USING STREAMING_AVAILABILITY"),
                "Expected deleteAvailability to remove duplicate rows for the same (media, platform, access_type), got: "
                        + deleteSqlCaptor.getValue());
    }

    @Test
    void catalogCardCapsVisibleListingsAndExposesExtraCountWhileKeepingFullList() {
        MediaItem jjk = media(20L, "Jujutsu Kaisen", "SERIES", "Anime", 2020, "Fast-Paced Action,Supernatural,Hype");
        List<StreamingAvailability> eightUnique = List.of(
                new StreamingAvailability(1L, 20L, "Netflix", "SUBSCRIPTION", BigDecimal.ZERO),
                new StreamingAvailability(2L, 20L, "Crunchyroll", "SUBSCRIPTION", BigDecimal.ZERO),
                new StreamingAvailability(3L, 20L, "YouTube", "FREE", BigDecimal.ZERO),
                new StreamingAvailability(4L, 20L, "Prime Video", "RENT", new BigDecimal("2.99")),
                new StreamingAvailability(5L, 20L, "Apple TV+", "RENT", new BigDecimal("3.99")),
                new StreamingAvailability(6L, 20L, "Prime Video", "BUY", new BigDecimal("9.99")),
                new StreamingAvailability(7L, 20L, "Apple TV+", "BUY", null),
                new StreamingAvailability(8L, 20L, "Google Play Movies", "BUY", null)
        );

        PlatformService service = new PlatformService(stubRepoFor(jjk, eightUnique), null, null);
        MediaPlatformSummary summary = service.getFilteredCatalogPage(
                List.of("Netflix"), null, null, null, null, null, false, false, "owned_first", 1
        ).items().get(0);

        assertEquals(8, summary.getAvailabilities().size(), "Full list must keep all 8 unique listings");
        assertEquals(8, summary.getPlatformCount(), "Platform count must reflect all 8 unique listings");
        assertEquals(3, summary.getCardAvailabilities().size(), "Catalog card should cap rendered listings at 3");
        assertEquals(5, summary.getExtraCardAvailabilityCount(), "Catalog card should report +5 more");
        assertEquals("Netflix", summary.getCardAvailabilities().get(0).getPlatformName());
        assertEquals("YouTube", summary.getCardAvailabilities().get(1).getPlatformName());
        assertEquals("Crunchyroll", summary.getCardAvailabilities().get(2).getPlatformName());

        // When 3 or fewer listings exist, no overflow pill is needed
        MediaPlatformSummary compact = new MediaPlatformSummary(jjk, null, eightUnique.subList(0, 3));
        assertEquals(3, compact.getCardAvailabilities().size());
        assertEquals(0, compact.getExtraCardAvailabilityCount());

        MediaPlatformSummary empty = new MediaPlatformSummary(jjk, null, List.of());
        assertTrue(empty.getCardAvailabilities().isEmpty());
        assertEquals(0, empty.getExtraCardAvailabilityCount());
    }

    @Test
    void ownedPlanHighlightAppliesOnlyToSubscriptionAndFreeNeverRentOrBuy() {
        MediaItem searching = media(1L, "Searching", "MOVIE", "Thriller", 2018, "Fast-Paced Thriller,Whodunit");
        List<StreamingAvailability> listings = List.of(
                new StreamingAvailability(1L, 1L, "Prime Video", "RENT", null),
                new StreamingAvailability(2L, 1L, "Prime Video", "BUY", new BigDecimal("14.99")),
                new StreamingAvailability(3L, 1L, "Disney+", "SUBSCRIPTION", BigDecimal.ZERO)
        );

        PlatformService service = new PlatformService(stubRepoFor(searching, listings), null, null);
        MediaPlatformSummary detail = service.getMediaDetail(1L, 1L, List.of("Prime Video")).orElseThrow();

        assertFalse(detail.isMatchesUserSubscription(),
                "Rent/Buy on an owned platform must NOT count as included on the user's plan");

        StreamingAvailability primeRent = findListing(detail, "Prime Video", "RENT");
        StreamingAvailability primeBuy = findListing(detail, "Prime Video", "BUY");
        StreamingAvailability disneySub = findListing(detail, "Disney+", "SUBSCRIPTION");

        assertTrue(primeRent.isOwnedByUser());
        assertFalse(primeRent.isIncludedInOwnedPlan(), "Owned RENT row must NOT get green owned-plan highlight");
        assertTrue(primeBuy.isOwnedByUser());
        assertFalse(primeBuy.isIncludedInOwnedPlan(), "Owned BUY row must NOT get green owned-plan highlight");
        assertFalse(disneySub.isOwnedByUser());
        assertFalse(disneySub.isIncludedInOwnedPlan());

        // Subscription & Free on owned platforms DO get the green owned-plan highlight
        StreamingAvailability ownedSub = new StreamingAvailability(4L, 1L, "Prime Video", "SUBSCRIPTION", BigDecimal.ZERO);
        ownedSub.setOwnedByUser(true);
        assertTrue(ownedSub.isIncludedInOwnedPlan());

        StreamingAvailability ownedFree = new StreamingAvailability(5L, 1L, "YouTube", "FREE", BigDecimal.ZERO);
        ownedFree.setOwnedByUser(true);
        assertTrue(ownedFree.isIncludedInOwnedPlan());
    }

    @Test
    void unpricedAndFreeListingsAvoidRedundantLabelsOnCardsAndDetailTables() {
        StreamingAvailability unpricedRent = new StreamingAvailability(1L, 10L, "Prime Video", "RENT", null);
        unpricedRent.setOwnedByUser(true);
        assertNull(unpricedRent.getCardPriceLabel(), "Unpriced RENT card should omit redundant 'Rent' label");
        assertEquals("—", unpricedRent.getTablePriceLabel());
        assertTrue(unpricedRent.isMutedTablePrice());

        StreamingAvailability unpricedBuy = new StreamingAvailability(2L, 10L, "Apple TV+", "BUY", null);
        assertNull(unpricedBuy.getCardPriceLabel(), "Unpriced BUY card should omit redundant 'Buy' label");
        assertEquals("—", unpricedBuy.getTablePriceLabel());
        assertTrue(unpricedBuy.isMutedTablePrice());

        StreamingAvailability freeZero = new StreamingAvailability(3L, 10L, "YouTube", "FREE", BigDecimal.ZERO);
        assertNull(freeZero.getCardPriceLabel(), "FREE card should omit redundant 'Free' label next to [FREE]");
        assertEquals("$0.00", freeZero.getTablePriceLabel());
        assertFalse(freeZero.isMutedTablePrice());

        StreamingAvailability freeNull = new StreamingAvailability(4L, 10L, "Bongo", "FREE", null);
        assertNull(freeNull.getCardPriceLabel());
        assertEquals("$0.00", freeNull.getTablePriceLabel());

        StreamingAvailability unownedSub = new StreamingAvailability(5L, 10L, "Disney+", "SUBSCRIPTION", BigDecimal.ZERO);
        assertNull(unownedSub.getCardPriceLabel(), "Unowned SUBSCRIPTION card should omit redundant 'Sub' label");
        assertEquals("—", unownedSub.getTablePriceLabel());
        assertTrue(unownedSub.isMutedTablePrice());

        StreamingAvailability ownedSub = new StreamingAvailability(6L, 10L, "Netflix", "SUBSCRIPTION", BigDecimal.ZERO);
        ownedSub.setOwnedByUser(true);
        assertEquals("Included", ownedSub.getCardPriceLabel());
        assertEquals("Included", ownedSub.getTablePriceLabel());
        assertFalse(ownedSub.isMutedTablePrice());

        StreamingAvailability pricedRent = new StreamingAvailability(7L, 10L, "Prime Video", "RENT", new BigDecimal("3.99"));
        pricedRent.setOwnedByUser(true);
        assertEquals("$3.99", pricedRent.getCardPriceLabel());
        assertEquals("$3.99", pricedRent.getTablePriceLabel());
        assertFalse(pricedRent.isMutedTablePrice());

        StreamingAvailability pricedBuy = new StreamingAvailability(8L, 10L, "Apple TV+", "BUY", new BigDecimal("14.99"));
        assertEquals("$14.99", pricedBuy.getCardPriceLabel());
        assertEquals("$14.99", pricedBuy.getTablePriceLabel());
        assertFalse(pricedBuy.isMutedTablePrice());
    }

    @Test
    void moodTagsAreParsedAndSpacedCleanlyOnDetailSummary() {
        MediaItem interstellar = media(10L, "Interstellar", "MOVIE", "Sci-Fi", 2014, "Edge of Your Seat,Epic,Smart Plot");
        PlatformService service = new PlatformService(stubRepoFor(interstellar, List.of()), null, null);

        MediaPlatformSummary detail = service.getMediaDetail(10L, 1L, List.of()).orElseThrow();
        assertEquals(List.of("Edge of Your Seat", "Epic", "Smart Plot"), detail.getVibeTagList());
        assertEquals("Edge of Your Seat, Epic, Smart Plot", detail.getFormattedVibeTags());

        MediaItem messy = media(11L, "Piku", "MOVIE", "Comedy", 2015, " Cozy , , Feel-Good,cozy , Heartwarming ");
        PlatformService messyService = new PlatformService(stubRepoFor(messy, List.of()), null, null);
        MediaPlatformSummary messyDetail = messyService.getMediaDetail(11L, 1L, List.of()).orElseThrow();
        assertEquals(List.of("Cozy", "Feel-Good", "Heartwarming"), messyDetail.getVibeTagList());
        assertEquals("Cozy, Feel-Good, Heartwarming", messyDetail.getFormattedVibeTags());

        MediaItem blank = media(12L, "Untitled", "MOVIE", "Drama", 2024, "   ");
        PlatformService blankService = new PlatformService(stubRepoFor(blank, List.of()), null, null);
        MediaPlatformSummary blankDetail = blankService.getMediaDetail(12L, 1L, List.of()).orElseThrow();
        assertTrue(blankDetail.getVibeTagList().isEmpty());
        assertEquals("", blankDetail.getFormattedVibeTags());
    }

    @Test
    void mostPlatformsSortRanksByDeduplicatedUniquePairCount() {
        MediaItem duplicatedTitle = media(40L, "Alpha Duplicated", "MOVIE", "Drama", 2020, "Emotional");
        MediaItem uniqueTitle = media(41L, "Beta Unique", "MOVIE", "Sci-Fi", 2021, "Epic");

        // 4 raw rows but only 2 unique (platform, access_type) pairs
        List<StreamingAvailability> duplicatedRows = List.of(
                new StreamingAvailability(1L, 40L, "Netflix", "SUBSCRIPTION", BigDecimal.ZERO),
                new StreamingAvailability(2L, 40L, "Netflix", "SUBSCRIPTION", BigDecimal.ZERO),
                new StreamingAvailability(3L, 40L, "Prime Video", "RENT", new BigDecimal("3.99")),
                new StreamingAvailability(4L, 40L, "Prime Video", "RENT", new BigDecimal("3.99"))
        );
        // 3 unique pairs
        List<StreamingAvailability> threeUniqueRows = List.of(
                new StreamingAvailability(5L, 41L, "Netflix", "SUBSCRIPTION", BigDecimal.ZERO),
                new StreamingAvailability(6L, 41L, "YouTube", "FREE", BigDecimal.ZERO),
                new StreamingAvailability(7L, 41L, "Apple TV+", "BUY", new BigDecimal("9.99"))
        );

        PlatformRepository stubRepo = new PlatformRepository(null) {
            @Override
            public List<MediaPlatformSummary> findAllMediaWithAvailability(String searchQuery, String mediaType) {
                return List.of(
                        new MediaPlatformSummary(duplicatedTitle, null, new ArrayList<>(duplicatedRows)),
                        new MediaPlatformSummary(uniqueTitle, null, new ArrayList<>(threeUniqueRows))
                );
            }
        };

        PlatformService service = new PlatformService(stubRepo, null, null);
        CatalogPageResult page = service.getFilteredCatalogPage(
                List.of(), null, null, null, null, null, false, false, "most_platforms", 1);

        assertEquals(2, page.items().size());
        assertEquals("Beta Unique", page.items().get(0).getMedia().getTitle());
        assertEquals(3, page.items().get(0).getPlatformCount());
        assertEquals("Alpha Duplicated", page.items().get(1).getMedia().getTitle());
        assertEquals(2, page.items().get(1).getPlatformCount());
    }

    @Test
    void bestWayLabelUsesActualCheapestPaidPlatformEvenWhenBuyBeatsRent() {
        MediaItem film = media(30L, "Arrival", "MOVIE", "Sci-Fi", 2016, "Mind-Bending,Emotional");
        List<StreamingAvailability> listings = List.of(
                new StreamingAvailability(1L, 30L, "Prime Video", "RENT", new BigDecimal("4.99")),
                new StreamingAvailability(2L, 30L, "Apple TV+", "BUY", new BigDecimal("2.99"))
        );

        PlatformService service = new PlatformService(stubRepoFor(film, listings), null, null);
        MediaPlatformSummary detail = service.getMediaDetail(30L, 1L, List.of()).orElseThrow();

        assertEquals(new BigDecimal("2.99"), detail.getCheapestPaidPrice());
        assertEquals("From $2.99 (Apple TV+)", detail.getBestWayLabel());
    }

    @Test
    void searchQueryMatchesDirectorAndTopCastInSql() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        when(jdbcTemplate.query(
                anyString(),
                ArgumentMatchers.<ResultSetExtractor<List<MediaPlatformSummary>>>any(),
                any(Object[].class)
        )).thenReturn(List.of());

        PlatformRepository repository = new PlatformRepository(jdbcTemplate);
        repository.findAllMediaWithAvailability("Nolan", "MOVIE");

        ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
        verify(jdbcTemplate).query(
                sqlCaptor.capture(),
                ArgumentMatchers.<ResultSetExtractor<List<MediaPlatformSummary>>>any(),
                any(Object[].class)
        );
        String sql = sqlCaptor.getValue().replaceAll("\\s+", " ").toUpperCase();
        assertTrue(sql.contains("M.DIRECTOR ILIKE ?"), "Expected SQL search to include director");
        assertTrue(sql.contains("M.TOP_CAST ILIKE ?"), "Expected SQL search to include top_cast");
        assertTrue(sql.contains("M.ORIGINAL_LANGUAGE") && sql.contains("M.TRAILER_KEY") && sql.contains("M.BACKDROP_PATH"),
                "Expected SQL SELECT to project enriched TMDB metadata columns");
    }

    @Test
    void languageFilterMatchesOriginalLanguageCaseInsensitively() {
        MediaItem bangla = media(50L, "Hawa", "MOVIE", "Drama", 2022, "Atmospheric");
        bangla.setOriginalLanguage("bn");
        MediaItem anime = media(51L, "Spirited Away", "MOVIE", "Anime", 2001, "Cozy");
        anime.setOriginalLanguage("ja");

        PlatformRepository stubRepo = new PlatformRepository(null) {
            @Override
            public List<MediaPlatformSummary> findAllMediaWithAvailability(String searchQuery, String mediaType) {
                return List.of(
                        new MediaPlatformSummary(bangla, null, new ArrayList<>()),
                        new MediaPlatformSummary(anime, null, new ArrayList<>())
                );
            }
        };

        PlatformService service = new PlatformService(stubRepo, null, null);
        CatalogPageResult bnPage = service.getFilteredCatalogPage(
                List.of(), null, null, "BN", null, null, null, false, false, "title", 1);
        assertEquals(1, bnPage.items().size());
        assertEquals("Hawa", bnPage.items().get(0).getMedia().getTitle());
        assertEquals("Bangla", bnPage.items().get(0).getLanguageLabel());

        CatalogPageResult allPage = service.getFilteredCatalogPage(
                List.of(), null, null, "", null, null, null, false, false, "title", 1);
        assertEquals(2, allPage.items().size());
    }

    @Test
    void tmdbRatingAndExactReleaseDateSortsOrderAccurately() {
        MediaItem early2025 = media(60L, "Early Release", "MOVIE", "Drama", 2025, "");
        early2025.setReleaseDate(LocalDate.of(2025, 2, 10));
        early2025.setTmdbRating(8.4);
        early2025.setTmdbVoteCount(500);

        MediaItem late2025 = media(61L, "Late Release", "MOVIE", "Drama", 2025, "");
        late2025.setReleaseDate(LocalDate.of(2025, 11, 20));
        late2025.setTmdbRating(8.4);
        late2025.setTmdbVoteCount(2000);

        MediaItem yearOnly = media(62L, "Year Only Classic", "MOVIE", "Drama", 2020, "");
        yearOnly.setTmdbRating(9.1);
        yearOnly.setTmdbVoteCount(1200);

        PlatformRepository stubRepo = new PlatformRepository(null) {
            @Override
            public List<MediaPlatformSummary> findAllMediaWithAvailability(String searchQuery, String mediaType) {
                return List.of(
                        new MediaPlatformSummary(early2025, null, new ArrayList<>()),
                        new MediaPlatformSummary(yearOnly, null, new ArrayList<>()),
                        new MediaPlatformSummary(late2025, null, new ArrayList<>())
                );
            }
        };

        PlatformService service = new PlatformService(stubRepo, null, null);

        CatalogPageResult byRating = service.getFilteredCatalogPage(
                List.of(), null, null, null, null, null, null, false, false, "tmdb_rating", 1);
        assertEquals(List.of("Year Only Classic", "Late Release", "Early Release"),
                byRating.items().stream().map(s -> s.getMedia().getTitle()).toList());

        CatalogPageResult byNewest = service.getFilteredCatalogPage(
                List.of(), null, null, null, null, null, null, false, false, "newest", 1);
        assertEquals(List.of("Late Release", "Early Release", "Year Only Classic"),
                byNewest.items().stream().map(s -> s.getMedia().getTitle()).toList());
    }

    @Test
    void optionALinkBuildersGenerateSafeWatchUrlsForAllPlatformsAndTmdbHub() {
        MediaItem movie = media(70L, "Spider-Man: No Way Home", "MOVIE", "Action", 2021, "");
        movie.setTmdbId("634649");
        MediaItem series = media(71L, "Breaking Bad", "SERIES", "Drama", 2008, "");
        series.setTmdbId("tv-1396");

        assertEquals("https://www.netflix.com/search?q=Spider-Man%3A+No+Way+Home",
                PlatformService.buildPlatformWatchUrl("Netflix", movie));
        assertEquals("https://www.chorki.com/search?q=Spider-Man%3A+No+Way+Home",
                PlatformService.buildPlatformWatchUrl("Chorki", movie));
        assertEquals("https://www.primevideo.com/search/ref=atv_nb_sr?phrase=Breaking+Bad",
                PlatformService.buildPlatformWatchUrl("Prime Video", series));
        assertEquals("https://www.youtube.com/results?search_query=Breaking+Bad+2008+series",
                PlatformService.buildPlatformWatchUrl("YouTube", series));
        assertTrue(PlatformService.buildPlatformWatchUrl("Local Indie Stream", movie)
                .startsWith("https://www.google.com/search?q="));

        assertEquals("https://www.themoviedb.org/movie/634649/watch",
                PlatformService.buildTmdbWatchUrl(movie));
        assertEquals("https://www.themoviedb.org/tv/1396/watch",
                PlatformService.buildTmdbWatchUrl(series));
    }

    @Test
    void curatedSubscriptionPricesPopulateUnownedPlansMonthlySpendAndBestNextAdd() {
        MediaItem film = media(80L, "Dune", "MOVIE", "Sci-Fi", 2021, "Epic");
        film.setTmdbId("438631");
        List<StreamingAvailability> listings = List.of(
                new StreamingAvailability(1L, 80L, "Netflix", "SUBSCRIPTION", BigDecimal.ZERO),
                new StreamingAvailability(2L, 80L, "Max", "SUBSCRIPTION", BigDecimal.ZERO),
                new StreamingAvailability(3L, 80L, "YouTube", "FREE", BigDecimal.ZERO),
                new StreamingAvailability(4L, 80L, "Apple TV+", "RENT", null)
        );

        PlatformRepository stubRepo = new PlatformRepository(null) {
            @Override
            public Optional<MediaPlatformSummary> findMediaWithAvailabilityById(Long mediaId) {
                return Optional.of(new MediaPlatformSummary(film, null, new ArrayList<>(listings)));
            }

            @Override
            public boolean isMediaInActiveWatchlist(Long userId, Long mediaId) {
                return false;
            }

            @Override
            public List<CatalogPlatformRow> findGlobalPlatformCoverage() {
                return List.of(
                        new CatalogPlatformRow(80L, "Netflix", "SUBSCRIPTION"),
                        new CatalogPlatformRow(81L, "Chorki", "SUBSCRIPTION"),
                        new CatalogPlatformRow(82L, "Prime Video", "SUBSCRIPTION"),
                        new CatalogPlatformRow(83L, "Prime Video", "SUBSCRIPTION")
                );
            }
        };

        PlatformService service = new PlatformService(stubRepo, null, null);
        MediaPlatformSummary detail = service.getMediaDetail(80L, 1L, List.of("Netflix")).orElseThrow();

        StreamingAvailability ownedSub = findListing(detail, "Netflix", "SUBSCRIPTION");
        StreamingAvailability unownedSub = findListing(detail, "Max", "SUBSCRIPTION");
        StreamingAvailability freeListing = findListing(detail, "YouTube", "FREE");
        StreamingAvailability unpricedRent = findListing(detail, "Apple TV+", "RENT");

        assertEquals("Included", ownedSub.getTablePriceLabel());
        assertEquals("From $10.99/mo", unownedSub.getTablePriceLabel());
        assertEquals("From $10.99/mo", unownedSub.getCardPriceLabel());
        assertTrue(unownedSub.isPlanEstimatePrice());
        assertEquals("$0.00", freeListing.getTablePriceLabel());
        assertEquals("Check price", unpricedRent.getTablePriceLabel());
        assertTrue(unpricedRent.isUnpricedPaidListing());
        assertNull(detail.getCheapestPaidPrice(), "Subscription plan prices must never pollute cheapestPaidPrice");

        SubscriptionCoverage coverage = service.getSubscriptionCoverage(List.of("Netflix", "Chorki"));
        assertEquals(new BigDecimal("10.28"), coverage.estimatedMonthlySpend());
        assertNotNull(coverage.bestNextPlatform());
        assertEquals("Prime Video", coverage.bestNextPlatform().platformName());
        assertEquals(new BigDecimal("8.99"), coverage.bestNextPlatform().startingMonthlyPrice());
    }

    @Test
    void detailSummaryPopulatesBackdropTrailerNewReleaseAndCredits() {
        MediaItem series = media(90L, "Fresh Series", "SERIES", "Thriller", LocalDate.now().getYear(), "Tense");
        series.setTmdbId("tv-9999");
        series.setBackdropPath("/hero.jpg");
        series.setTrailerKey("dQw4w9WgXcQ");
        series.setReleaseDate(LocalDate.now().minusDays(15));
        series.setTmdbRating(8.64);
        series.setOriginalLanguage("ko");
        series.setDirector("Hwang Dong-hyuk");
        series.setTopCast("Lee Jung-jae, Park Hae-soo");

        PlatformService service = new PlatformService(stubRepoFor(series, List.of()), null, null);
        MediaPlatformSummary detail = service.getMediaDetail(90L, 1L, List.of()).orElseThrow();

        assertEquals("https://image.tmdb.org/t/p/w1280/hero.jpg", detail.getResolvedBackdropUrl());
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", detail.getTrailerUrl());
        assertEquals("https://www.themoviedb.org/tv/9999/watch", detail.getTmdbWatchUrl());
        assertTrue(detail.isNewRelease());
        assertEquals("8.6", detail.getFormattedTmdbRating());
        assertEquals("Korean", detail.getLanguageLabel());
        assertEquals("Creator", detail.getDirectorLabel());
    }

    private static StreamingAvailability findListing(MediaPlatformSummary summary, String platform, String accessType) {
        return summary.getAvailabilities().stream()
                .filter(sa -> platform.equals(sa.getPlatformName()) && accessType.equals(sa.getAccessType()))
                .findFirst()
                .orElseThrow();
    }

    private static PlatformRepository stubRepoFor(MediaItem item, List<StreamingAvailability> rows) {
        return new PlatformRepository(null) {
            @Override
            public List<MediaPlatformSummary> findAllMediaWithAvailability(String searchQuery, String mediaType) {
                return List.of(new MediaPlatformSummary(item, null, new ArrayList<>(rows)));
            }

            @Override
            public Optional<MediaPlatformSummary> findMediaWithAvailabilityById(Long mediaId) {
                return Optional.of(new MediaPlatformSummary(item, null, new ArrayList<>(rows)));
            }

            @Override
            public boolean isMediaInActiveWatchlist(Long userId, Long mediaId) {
                return false;
            }
        };
    }

    private static MediaItem media(long id, String title, String type, String genre, int year, String vibeTags) {
        MediaItem item = new MediaItem();
        item.setId(id);
        item.setTitle(title);
        item.setMediaType(type);
        item.setGenre(genre);
        item.setReleaseYear(year);
        item.setRuntimeMinutes(169);
        item.setVibeTags(vibeTags);
        return item;
    }
}
