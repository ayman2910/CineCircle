package com.cinecircle;

import com.cinecircle.model.ChallengeViewModels.ChallengeMetric;
import com.cinecircle.model.ChallengeViewModels.CriterionRow;
import com.cinecircle.model.ChallengeViewModels.RewatchPolicy;
import com.cinecircle.model.MediaItem;
import com.cinecircle.model.StreamingAvailability;
import com.cinecircle.model.WatchlistCatalogOption;
import com.cinecircle.model.WatchlistEntry;
import com.cinecircle.model.WatchlistItem;
import com.cinecircle.repository.RecommendRepository;
import com.cinecircle.repository.RecommendRepository.ActiveChallengeRule;
import com.cinecircle.repository.WatchlistRepository;
import com.cinecircle.repository.WatchlistRepository.SubscriptionAvailabilitySnapshot;
import com.cinecircle.service.WatchlistPriorityService;
import com.cinecircle.service.WatchlistPriorityService.WatchlistDashboardResult;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;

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

    @Test
    void tmdbBayesianPriorBreaksSameDayUnratedTiesWithinTenToTwentySixPoints() {
        WatchlistEntry classic = buildUnratedEntry(21L, 301L, "Parasite", "Thriller, Drama", "ko", "Bong Joon-ho", "Song Kang-ho", 8.6, 17000, "5xH0HfJHsaY");
        WatchlistEntry filler = buildUnratedEntry(22L, 302L, "Forgettable Filler", "Thriller", "en", "Director X", "Actor Y", 5.4, 600, null);

        List<StreamingAvailability> onNetflix1 = List.of(new StreamingAvailability(1L, 301L, "Netflix", "SUBSCRIPTION", BigDecimal.ZERO));
        List<StreamingAvailability> onNetflix2 = List.of(new StreamingAvailability(2L, 302L, "Netflix", "SUBSCRIPTION", BigDecimal.ZERO));

        WatchlistPriorityService service = new WatchlistPriorityService(stubRepo(
                List.of(classic, filler),
                List.of("Netflix"),
                Map.of(301L, onNetflix1, 302L, onNetflix2)
        ));

        WatchlistDashboardResult res = service.loadDashboard(1L, "active", "priority", "", "");
        assertEquals(2, res.getItems().size());
        WatchlistEntry first = res.getItems().get(0);
        WatchlistEntry second = res.getItems().get(1);

        assertEquals(301L, first.getMediaId());
        assertTrue(first.isTmdbQualityUsed());
        assertTrue(first.getCircleRatingComponent() >= 22.0 && first.getCircleRatingComponent() <= 26.0);
        assertTrue(second.getCircleRatingComponent() >= 10.0 && second.getCircleRatingComponent() <= 16.0);
        assertTrue(first.getComputedPriorityScore() - second.getComputedPriorityScore() >= 8.0,
                "Expected clear separation between acclaimed and weak unrated titles");
        assertEquals("https://www.youtube.com/watch?v=5xH0HfJHsaY", first.getTrailerUrl());
        assertNull(second.getTrailerUrl());
    }

    @Test
    void rebalancedBudgetSumsNaturallyToOneHundredWithTasteAndActiveF20Challenge() {
        WatchlistItem item = new WatchlistItem();
        item.setId(30L);
        item.setUserId(1L);
        item.setMediaId(401L);
        item.setAddedAt(LocalDateTime.now());
        item.setLastInteractedAt(LocalDateTime.now());
        item.setArchived(false);

        MediaItem media = new MediaItem();
        media.setId(401L);
        media.setTitle("Perfect Pick");
        media.setMediaType("MOVIE");
        media.setGenre("Thriller");
        media.setOriginalLanguage("ko");
        media.setRuntimeMinutes(110);
        media.setTrailerKey("bad key with spaces!");

        // Max Circle rating (10.0 -> 40), max buzz (3 peers + trending -> 13), owned Netflix (30), fresh today (12), challenge+taste (5) = 100.0
        WatchlistEntry maxEntry = new WatchlistEntry(item, media, 10.0, 3, LocalDate.now(), false, null, null);
        List<StreamingAvailability> netflix = List.of(new StreamingAvailability(1L, 401L, "Netflix", "SUBSCRIPTION", BigDecimal.ZERO));

        CriterionRow rule = new CriterionRow(
                1L, 77L, 0, "Thriller Sprint", ChallengeMetric.TITLES,
                "Thriller", null, null, null, null, "MOVIE",
                null, null, null, 120, null, false, false, false, RewatchPolicy.ALLOW, null, 1
        );
        ActiveChallengeRule challenge = new ActiveChallengeRule(77L, "Thriller Sprint", rule, Set.of());

        WatchlistRepository repo = new WatchlistRepository(null) {
            @Override public int autoArchiveStaleItems(Long userId) { return 0; }
            @Override public List<WatchlistEntry> findUserWatchlistEntries(Long userId) { return List.of(maxEntry); }
            @Override public SubscriptionAvailabilitySnapshot findSubscriptionsAndAvailability(Long userId, Collection<Long> mediaIds) {
                return new SubscriptionAvailabilitySnapshot(
                        List.of("Netflix"),
                        Map.of(401L, netflix),
                        Map.of("thriller", 9.5),
                        Map.of("ko", 8.8)
                );
            }
            @Override public int batchUpdatePriorityScores(Long userId, Map<Long, Double> scores) { return scores.size(); }
            @Override public List<WatchlistCatalogOption> findCatalogNotInWatchlist(Long userId, String searchQuery) { return List.of(); }
        };

        RecommendRepository challengeStub = new RecommendRepository(null) {
            @Override public List<ActiveChallengeRule> findJoinedActiveChallengeCriteria(Long userId) {
                return List.of(challenge);
            }
        };

        WatchlistPriorityService service = new WatchlistPriorityService(repo, challengeStub);
        WatchlistDashboardResult res = service.loadDashboard(1L, "active", "priority", "", "");
        WatchlistEntry scored = res.getItems().get(0);

        assertEquals(40.0, scored.getCircleRatingComponent(), 0.01);
        assertEquals(13.0, scored.getCircleBuzzComponent(), 0.01);
        assertEquals(30.0, scored.getAvailabilityComponent(), 0.01);
        assertEquals(12.0, scored.getFreshnessComponent(), 0.01);
        assertEquals(5.0, scored.getPersonalBonusComponent(), 0.01);
        assertEquals(100.0, scored.getComputedPriorityScore(), 0.01);
        assertEquals(77L, scored.getAdvancingChallengeId());
        assertTrue(scored.getPriorityReasons().contains("Advances Thriller Sprint"));
        assertNull(scored.getTrailerUrl(), "Invalid trailer key should be rejected");
    }

    @Test
    void inlineSearchMatchesDirectorActorAndLanguageCodeOrName() {
        WatchlistEntry koreanFilm = buildUnratedEntry(41L, 501L, "Memories of Murder", "Crime, Drama", "ko", "Bong Joon-ho", "Song Kang-ho, Kim Sang-kyung", 8.1, 4000, "0n_HQwQU8NE");
        WatchlistEntry englishFilm = buildUnratedEntry(42L, 502L, "Inception", "Sci-Fi", "en", "Christopher Nolan", "Leonardo DiCaprio", 8.4, 35000, "YoHD9XEInc0");

        WatchlistPriorityService service = new WatchlistPriorityService(stubRepo(
                List.of(koreanFilm, englishFilm), List.of(), Map.of()));

        assertEquals(List.of(501L), service.loadDashboard(1L, "active", "priority", "Bong Joon", "").getItems().stream().map(WatchlistEntry::getMediaId).toList());
        assertEquals(List.of(502L), service.loadDashboard(1L, "active", "priority", "DiCaprio", "").getItems().stream().map(WatchlistEntry::getMediaId).toList());
        assertEquals(List.of(501L), service.loadDashboard(1L, "active", "priority", "Korean", "").getItems().stream().map(WatchlistEntry::getMediaId).toList());
        assertEquals(List.of(501L), service.loadDashboard(1L, "active", "priority", "ko", "").getItems().stream().map(WatchlistEntry::getMediaId).toList());
    }

    private static WatchlistEntry buildUnratedEntry(long watchlistId, long mediaId, String title, String genre,
                                                    String lang, String director, String topCast,
                                                    Double tmdbRating, Integer votes, String trailerKey) {
        WatchlistItem item = new WatchlistItem();
        item.setId(watchlistId);
        item.setUserId(1L);
        item.setMediaId(mediaId);
        item.setAddedAt(LocalDateTime.now());
        item.setLastInteractedAt(LocalDateTime.now());
        item.setPriorityScore(0.0);
        item.setArchived(false);

        MediaItem media = new MediaItem();
        media.setId(mediaId);
        media.setTitle(title);
        media.setMediaType("MOVIE");
        media.setGenre(genre);
        media.setOriginalLanguage(lang);
        media.setDirector(director);
        media.setTopCast(topCast);
        media.setRuntimeMinutes(115);
        media.setTmdbRating(tmdbRating);
        media.setTmdbVoteCount(votes);
        media.setTrailerKey(trailerKey);

        return new WatchlistEntry(item, media, null, 0, null, false, null, null);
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
