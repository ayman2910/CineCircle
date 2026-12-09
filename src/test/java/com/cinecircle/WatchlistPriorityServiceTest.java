package com.cinecircle;

import com.cinecircle.model.MediaItem;
import com.cinecircle.model.StreamingAvailability;
import com.cinecircle.model.WatchlistCatalogOption;
import com.cinecircle.model.WatchlistEntry;
import com.cinecircle.model.WatchlistItem;
import com.cinecircle.repository.WatchlistRepository;
import com.cinecircle.repository.WatchlistRepository.SubscriptionAvailabilitySnapshot;
import com.cinecircle.service.WatchlistPriorityService;
import com.cinecircle.service.WatchlistPriorityService.WatchlistDashboardResult;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class WatchlistPriorityServiceTest {

    @Test
    void deduplicatesAndOrdersAvailabilitiesAndCapsDisplayedChips() {
        WatchlistEntry entry = buildEntry(10L, 100L, "We're the Millers");

        List<StreamingAvailability> duplicateRows = List.of(
                new StreamingAvailability(1L, 100L, "Prime Video", "RENT", null),
                new StreamingAvailability(2L, 100L, "Prime Video", "RENT", new BigDecimal("3.99")),
                new StreamingAvailability(3L, 100L, "Prime Video", "SUBSCRIPTION", BigDecimal.ZERO),
                new StreamingAvailability(4L, 100L, "prime video", "subscription", BigDecimal.ZERO),
                new StreamingAvailability(5L, 100L, "Netflix", "SUBSCRIPTION", BigDecimal.ZERO),
                new StreamingAvailability(6L, 100L, "Netflix", "SUBSCRIPTION", BigDecimal.ZERO),
                new StreamingAvailability(7L, 100L, "YouTube", "FREE", BigDecimal.ZERO),
                new StreamingAvailability(8L, 100L, "Apple TV+", "BUY", new BigDecimal("9.99"))
        );

        WatchlistPriorityService service = new WatchlistPriorityService(stubRepo(
                List.of(entry),
                List.of("Prime Video", "Netflix"),
                Map.of(100L, duplicateRows)
        ));

        WatchlistDashboardResult dashboard = service.loadDashboard(1L, "active", "priority", "", "");
        assertEquals(1, dashboard.getItems().size());

        WatchlistEntry scored = dashboard.getItems().get(0);
        List<StreamingAvailability> all = scored.getAvailabilities();
        assertEquals(5, all.size(), "Expected duplicate platform+access pairs to be collapsed");
        assertEquals("Netflix", all.get(0).getPlatformName());
        assertEquals("SUBSCRIPTION", all.get(0).getAccessType());
        assertEquals("Prime Video", all.get(1).getPlatformName());
        assertEquals("SUBSCRIPTION", all.get(1).getAccessType());
        assertEquals("YouTube", all.get(2).getPlatformName());
        assertEquals("FREE", all.get(2).getAccessType());
        assertEquals("Prime Video", all.get(3).getPlatformName());
        assertEquals("RENT", all.get(3).getAccessType());
        assertEquals(new BigDecimal("3.99"), all.get(3).getPrice());
        assertEquals("Apple TV+", all.get(4).getPlatformName());
        assertEquals("BUY", all.get(4).getAccessType());

        assertEquals(WatchlistEntry.MAX_VISIBLE_PLATFORM_CHIPS, scored.getDisplayedAvailabilities().size());
        assertEquals(1, scored.getExtraAvailabilityCount());
        assertTrue(scored.getPriorityReasons().contains("Included on Netflix"),
                "Expected included reason chip, got: " + scored.getPriorityReasons());
    }

    @Test
    void rentOnlyOnOwnedPlatformDoesNotShowUnownedReasonChip() {
        WatchlistEntry searching = buildEntry(11L, 1L, "Searching");

        List<StreamingAvailability> rentOnlyRows = List.of(
                new StreamingAvailability(10L, 1L, "Prime Video", "RENT", null),
                new StreamingAvailability(11L, 1L, "Prime Video", "RENT", null),
                new StreamingAvailability(12L, 1L, "Prime Video", "BUY", null)
        );

        WatchlistPriorityService service = new WatchlistPriorityService(stubRepo(
                List.of(searching),
                List.of("Chorki", "Netflix", "Prime Video"),
                Map.of(1L, rentOnlyRows)
        ));

        WatchlistDashboardResult dashboard = service.loadDashboard(1L, "active", "priority", "", "");
        WatchlistEntry scored = dashboard.getItems().get(0);

        assertEquals(2, scored.getAvailabilities().size());
        assertFalse(scored.isAvailableOnOwnedSubscription());
        assertTrue(scored.getPriorityReasons().contains("Rent on Prime Video"),
                "Expected accurate rent label, got: " + scored.getPriorityReasons());
        assertTrue(scored.getPriorityReasons().stream().noneMatch(r -> r.contains("(unowned)")),
                "Owned platform should never be labeled (unowned): " + scored.getPriorityReasons());
    }

    @Test
    void unownedSubscriptionOnlyStillShowsUnownedReasonChip() {
        WatchlistEntry entry = buildEntry(12L, 200L, "Andor");

        List<StreamingAvailability> unownedSubRows = List.of(
                new StreamingAvailability(20L, 200L, "Disney+", "SUBSCRIPTION", BigDecimal.ZERO)
        );

        WatchlistPriorityService service = new WatchlistPriorityService(stubRepo(
                List.of(entry),
                List.of("Netflix", "Prime Video"),
                Map.of(200L, unownedSubRows)
        ));

        WatchlistDashboardResult dashboard = service.loadDashboard(1L, "active", "priority", "", "");
        WatchlistEntry scored = dashboard.getItems().get(0);

        assertTrue(scored.getPriorityReasons().contains("On Disney+ (unowned)"),
                "Expected unowned subscription reason chip, got: " + scored.getPriorityReasons());
    }

    private static WatchlistEntry buildEntry(long watchlistId, long mediaId, String title) {
        WatchlistItem item = new WatchlistItem();
        item.setId(watchlistId);
        item.setUserId(1L);
        item.setMediaId(mediaId);
        item.setAddedAt(LocalDateTime.now().minusDays(2));
        item.setLastInteractedAt(LocalDateTime.now().minusDays(1));
        item.setPriorityScore(0.0);
        item.setArchived(false);

        MediaItem media = new MediaItem();
        media.setId(mediaId);
        media.setTitle(title);
        media.setMediaType("MOVIE");
        media.setGenre("Thriller");
        media.setRuntimeMinutes(102);

        return new WatchlistEntry(item, media, 8.4, 2, null, false, null, null);
    }

    private static WatchlistRepository stubRepo(List<WatchlistEntry> entries,
                                                List<String> ownedPlatforms,
                                                Map<Long, List<StreamingAvailability>> availabilityByMediaId) {
        return new WatchlistRepository(null) {
            @Override
            public int autoArchiveStaleItems(Long userId) {
                return 0;
            }

            @Override
            public List<WatchlistEntry> findUserWatchlistEntries(Long userId) {
                return entries;
            }

            @Override
            public SubscriptionAvailabilitySnapshot findSubscriptionsAndAvailability(Long userId,
                                                                                     Collection<Long> mediaIds) {
                return new SubscriptionAvailabilitySnapshot(ownedPlatforms, availabilityByMediaId);
            }

            @Override
            public int batchUpdatePriorityScores(Long userId, Map<Long, Double> scores) {
                return scores.size();
            }

            @Override
            public List<WatchlistCatalogOption> findCatalogNotInWatchlist(Long userId, String searchQuery) {
                return List.of();
            }
        };
    }
}
