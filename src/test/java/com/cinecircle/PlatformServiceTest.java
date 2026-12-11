package com.cinecircle;

import com.cinecircle.model.MediaItem;
import com.cinecircle.model.MediaPlatformSummary;
import com.cinecircle.model.StreamingAvailability;
import com.cinecircle.repository.PlatformRepository;
import com.cinecircle.service.PlatformService;
import com.cinecircle.service.PlatformService.CatalogPageResult;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ResultSetExtractor;

import java.math.BigDecimal;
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
