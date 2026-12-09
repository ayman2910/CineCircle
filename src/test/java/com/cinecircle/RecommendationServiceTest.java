package com.cinecircle;

import com.cinecircle.model.CatalogMoodOptions;
import com.cinecircle.model.CatalogMoodOptions.MoodOption;
import com.cinecircle.model.MediaItem;
import com.cinecircle.model.RecommendationCandidate;
import com.cinecircle.model.RecommendationPick;
import com.cinecircle.model.StreamingAvailability;
import com.cinecircle.model.UserTasteProfile;
import com.cinecircle.repository.RecommendRepository;
import com.cinecircle.service.RecommendationService;
import com.cinecircle.service.RecommendationService.TonightsPickResult;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class RecommendationServiceTest {

    @Test
    void deduplicatesStreamingAvailabilityAndOrdersIncludedBeforeOwnedRent() {
        MediaItem movie = new MediaItem();
        movie.setId(42L);
        movie.setTitle("We're the Millers");
        movie.setMediaType("MOVIE");
        movie.setGenre("Comedy");
        movie.setRuntimeMinutes(110);
        movie.setVibeTags("Laugh Out Loud,Road Trip");

        RecommendationCandidate candidate = new RecommendationCandidate(movie, 8.2, 4, false);

        UserTasteProfile profile = new UserTasteProfile(1L);
        profile.setOwnedPlatforms(List.of("Prime Video", "Netflix"));

        List<StreamingAvailability> duplicateRows = List.of(
                new StreamingAvailability(1L, 42L, "Prime Video", "RENT", null),
                new StreamingAvailability(2L, 42L, "Prime Video", "RENT", new BigDecimal("3.99")),
                new StreamingAvailability(3L, 42L, "Prime Video", "SUBSCRIPTION", BigDecimal.ZERO),
                new StreamingAvailability(4L, 42L, "prime video", "subscription", BigDecimal.ZERO),
                new StreamingAvailability(5L, 42L, "Netflix", "SUBSCRIPTION", BigDecimal.ZERO),
                new StreamingAvailability(6L, 42L, "Netflix", "SUBSCRIPTION", BigDecimal.ZERO),
                new StreamingAvailability(7L, 42L, "YouTube", "FREE", BigDecimal.ZERO),
                new StreamingAvailability(8L, 42L, "Apple TV+", "BUY", new BigDecimal("9.99"))
        );

        RecommendRepository stubRepository = new RecommendRepository(null) {
            @Override
            public List<RecommendationCandidate> findUnwatchedCandidates(Long userId,
                                                                         String mediaType,
                                                                         Integer maxRuntime,
                                                                         boolean familySafeOnly) {
                return List.of(candidate);
            }

            @Override
            public UserTasteProfile findUserTasteProfile(Long userId) {
                return profile;
            }

            @Override
            public Map<Long, List<StreamingAvailability>> findAvailabilityByMediaIds(Collection<Long> mediaIds,
                                                                                     Long userId) {
                return Map.of(42L, duplicateRows);
            }

            @Override
            public CatalogMoodOptions findCatalogMoodOptions(String mediaType) {
                return new CatalogMoodOptions();
            }
        };

        RecommendationService service = new RecommendationService(stubRepository);
        TonightsPickResult result = service.getTonightsPicks(1L, null, null, false, "MOVIE", 0);

        assertEquals(1, result.getPicks().size());
        RecommendationPick pick = result.getPicks().get(0);
        List<StreamingAvailability> availabilities = pick.getAvailabilities();

        assertEquals(5, availabilities.size(), "Expected duplicate platform+access pairs to be collapsed");
        assertEquals("Netflix", availabilities.get(0).getPlatformName());
        assertEquals("SUBSCRIPTION", availabilities.get(0).getAccessType());
        assertEquals("Prime Video", availabilities.get(1).getPlatformName());
        assertEquals("SUBSCRIPTION", availabilities.get(1).getAccessType());
        assertEquals("YouTube", availabilities.get(2).getPlatformName());
        assertEquals("FREE", availabilities.get(2).getAccessType());
        assertEquals("Prime Video", availabilities.get(3).getPlatformName());
        assertEquals("RENT", availabilities.get(3).getAccessType());
        assertEquals(new BigDecimal("3.99"), availabilities.get(3).getPrice(),
                "Expected priced duplicate row to be kept over null-price duplicate");
        assertEquals("Apple TV+", availabilities.get(4).getPlatformName());
        assertEquals("BUY", availabilities.get(4).getAccessType());
    }

    @Test
    void catalogMoodOptionsSplitsPrimaryVibesAndDetectsOverflowSelection() {
        CatalogMoodOptions options = new CatalogMoodOptions();
        for (int i = 1; i <= 10; i++) {
            options.getVibeOptions().add(new MoodOption("Vibe " + i, "VIBE", 20 - i));
        }
        options.getGenreOptions().add(new MoodOption("Thriller", "GENRE", 15));
        options.getGenreOptions().add(new MoodOption("Drama", "GENRE", 12));

        assertEquals(CatalogMoodOptions.PRIMARY_VIBE_LIMIT, options.getPrimaryVibeOptions().size());
        assertEquals(2, options.getMoreVibeOptions().size());
        assertTrue(options.hasOverflowOptions());
        assertEquals(4, options.getOverflowOptionCount());
        assertEquals("Genres & More Vibes (+4)", options.getOverflowToggleLabel());

        assertFalse(options.isActiveInOverflow("Vibe 1"));
        assertFalse(options.isActiveInOverflow("Vibe 8"));
        assertTrue(options.isActiveInOverflow("Vibe 9"));
        assertTrue(options.isActiveInOverflow("thriller"));
    }

    @Test
    void catalogMoodOptionsToggleLabelAdaptsWhenOnlyGenresOverflow() {
        CatalogMoodOptions options = new CatalogMoodOptions();
        options.getVibeOptions().add(new MoodOption("Cozy", "VIBE", 5));
        options.getGenreOptions().add(new MoodOption("Comedy", "GENRE", 8));
        options.getGenreOptions().add(new MoodOption("Romance", "GENRE", 6));

        assertEquals(1, options.getPrimaryVibeOptions().size());
        assertTrue(options.getMoreVibeOptions().isEmpty());
        assertEquals("Genres (+2)", options.getOverflowToggleLabel());
    }
}
