package com.cinecircle;

import com.cinecircle.model.CatalogMoodOptions;
import com.cinecircle.model.CatalogMoodOptions.MoodOption;
import com.cinecircle.model.ChallengeViewModels.ChallengeMetric;
import com.cinecircle.model.ChallengeViewModels.CriterionRow;
import com.cinecircle.model.ChallengeViewModels.RewatchPolicy;
import com.cinecircle.model.MediaItem;
import com.cinecircle.model.RecommendationCandidate;
import com.cinecircle.model.RecommendationPick;
import com.cinecircle.model.RecommendationRequest;
import com.cinecircle.model.StreamingAvailability;
import com.cinecircle.model.UserTasteProfile;
import com.cinecircle.model.UserTasteProfile.GenreAffinity;
import com.cinecircle.model.UserTasteProfile.SignalAffinity;
import com.cinecircle.repository.RecommendRepository;
import com.cinecircle.repository.RecommendRepository.ActiveChallengeRule;
import com.cinecircle.service.RecommendationService;
import com.cinecircle.service.RecommendationService.TonightsPickResult;
import com.cinecircle.service.TmdbService;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;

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

    @Test
    void deriveInitialFamilySafeUsesCertificationFirstAndRejectsAdultAnime() {
        assertTrue(TmdbService.deriveInitialFamilySafe(false, "PG", List.of("Animation", "Adventure")));
        assertTrue(TmdbService.deriveInitialFamilySafe(false, "TV-PG", List.of("Comedy")));
        assertTrue(TmdbService.deriveInitialFamilySafe(false, "U", List.of("Drama")));
        assertFalse(TmdbService.deriveInitialFamilySafe(false, "TV-MA", List.of("Animation", "Action")));
        assertFalse(TmdbService.deriveInitialFamilySafe(false, "R", List.of("Family", "Comedy")));
        assertFalse(TmdbService.deriveInitialFamilySafe(false, "PG-13", List.of("Action")));
        assertTrue(TmdbService.deriveInitialFamilySafe(false, null, List.of("Family", "Comedy")));
        assertFalse(TmdbService.deriveInitialFamilySafe(false, "NR", List.of("Animation", "Fantasy")));
        assertFalse(TmdbService.deriveInitialFamilySafe(false, null, List.of("Family", "Horror")));
        assertFalse(TmdbService.deriveInitialFamilySafe(true, "G", List.of("Family")));
    }

    @Test
    void combinableMoodAndGenreScoresFullComboAboveOneSidedMatch() {
        MediaItem bothMatch = movie(1L, "Ex Machina", "Sci-Fi, Thriller", "Edge of Your Seat", 108, 7.7, 13000, 45.0, "PG-13", "en", "Alex Garland");
        MediaItem genreOnly = movie(2L, "Quiet Orbit", "Sci-Fi, Drama", "Slice of Life", 108, 7.7, 13000, 45.0, "PG-13", "en", "Director B");

        RecommendationCandidate c1 = hydratedCandidate(bothMatch, null, 0, false, List.of());
        RecommendationCandidate c2 = hydratedCandidate(genreOnly, null, 0, false, List.of());

        RecommendationService service = new RecommendationService(stubRepo(List.of(c1, c2), new UserTasteProfile(1L), List.of()));

        RecommendationRequest req = new RecommendationRequest();
        req.setSubmitted(true);
        req.setMoods(List.of("edge-of-seat"));
        req.setGenres(List.of("Sci-Fi"));
        req.setCommitment("STANDARD_MOVIE");
        req.setCompany("SOLO");

        TonightsPickResult result = service.getTonightsPicks(1L, req);
        assertEquals(2, result.getPicks().size());
        assertEquals(1L, result.getPicks().get(0).getMedia().getId());
        assertTrue(result.getPicks().get(0).isMoodMatched());
        assertTrue(result.getPicks().get(0).getMatchScore() > result.getPicks().get(1).getMatchScore() + 8.0,
                "Full mood+genre combo should decisively outscore a one-sided match");
        assertTrue(result.getPicks().get(1).isFallbackPick(), "One-sided match should be padded as Closest Fit");
    }

    @Test
    void nonMonotonousScoringSpreadsUnratedTitlesAndCapsSingleWatchDirectorBoost() {
        MediaItem acclaimed = movie(10L, "Acclaimed Classic", "Thriller, Mystery", "Smart Plot", 116, 8.6, 15000, 60.0, "PG-13", "ko", "Bong Joon-ho");
        MediaItem mediocre = movie(11L, "Average Filler", "Thriller", "Smart Plot", 116, 5.7, 800, 12.0, "PG-13", "en", "Director X");
        MediaItem oneWatchDir = movie(12L, "One Watch Dir", "Thriller", "Smart Plot", 116, 6.2, 600, 15.0, "PG-13", "en", "Lucky Director");

        UserTasteProfile profile = new UserTasteProfile(1L);
        profile.setTotalReviewedCount(6);
        profile.setOverallAvgScore(7.5);
        profile.setGenreAffinities(List.of(new GenreAffinity("Thriller", 8.5, 4), new GenreAffinity("Mystery", 8.8, 3)));
        profile.setLanguageAffinities(List.of(new SignalAffinity("ko", 9.0, 3)));
        profile.setDirectorAffinities(List.of(new SignalAffinity("Lucky Director", 10.0, 1)));

        RecommendationService service = new RecommendationService(stubRepo(
                List.of(hydratedCandidate(acclaimed, null, 0, false, List.of()),
                        hydratedCandidate(mediocre, null, 0, false, List.of()),
                        hydratedCandidate(oneWatchDir, null, 0, false, List.of())),
                profile, List.of()));

        RecommendationRequest req = new RecommendationRequest();
        req.setSubmitted(true);
        req.setGenres(List.of("Thriller"));
        req.setCommitment("STANDARD_MOVIE");

        TonightsPickResult result = service.getTonightsPicks(1L, req);
        assertEquals(3, result.getPicks().size());
        assertEquals(10L, result.getPicks().get(0).getMedia().getId());
        assertTrue(result.getPicks().get(0).getMatchPercent() - result.getPicks().get(2).getMatchPercent() >= 15,
                "Expected clear non-monotonous score spread between acclaimed and mediocre unrated picks");
        // Verify single-watch director does NOT outscore acclaimed classic
        assertNotEquals(12L, result.getPicks().get(0).getMedia().getId());
        assertNotNull(result.getPicks().get(0).getScoreBreakdown());
    }

    @Test
    void roomSafetyEnforcesParentsKidsAndLateNightWithF15TriggersAndNeverLeaksInFallback() {
        MediaItem kidSafe = movie(20L, "Paddington", "Family, Comedy", "Feel-Good", 95, 7.8, 4000, 35.0, "PG", "en", "Paul King");
        kidSafe.setFamilySafe(true);
        MediaItem pg13ParentOk = movie(21L, "Searching", "Thriller, Mystery", "Smart Plot", 98, 7.6, 5000, 30.0, "PG-13", "en", "Aneesh Chaganty");
        MediaItem awkwardFlagged = movie(22L, "Awkward Romcom", "Comedy, Romance", "Feel-Good", 96, 7.4, 3000, 28.0, "PG-13", "en", "Dir C");
        MediaItem matureAnime = movie(23L, "Dark Anime", "Anime, Action", "Hype", 95, 8.5, 9000, 70.0, "TV-MA", "ja", "Dir D");
        matureAnime.setFamilySafe(true); // Even if DB flag was stale, certification must block it!
        MediaItem horrorFlick = movie(24L, "Night Terror", "Horror, Thriller", "Psychological", 92, 7.5, 2500, 40.0, "R", "en", "Dir E");

        RecommendationCandidate cKid = hydratedCandidate(kidSafe, null, 0, false, List.of());
        RecommendationCandidate cParent = hydratedCandidate(pg13ParentOk, null, 0, false, List.of());
        RecommendationCandidate cAwkward = hydratedCandidate(awkwardFlagged, null, 0, false, List.of());
        cAwkward.setAwkwardWarn(3);
        cAwkward.setAwkwardTotal(4); // FLAGGED
        RecommendationCandidate cMature = hydratedCandidate(matureAnime, null, 0, false, List.of());
        RecommendationCandidate cHorror = hydratedCandidate(horrorFlick, null, 0, false, List.of());
        cHorror.setJumpScaresWarn(4);
        cHorror.setJumpScaresTotal(4); // FLAGGED

        RecommendationService service = new RecommendationService(
                stubRepo(List.of(cKid, cParent, cAwkward, cMature, cHorror), new UserTasteProfile(1L), List.of()));

        // PARENTS: allows Paddington & Searching; blocks Awkward, TV-MA Anime, and R Horror even in fallback!
        RecommendationRequest parentsReq = new RecommendationRequest();
        parentsReq.setSubmitted(true);
        parentsReq.setGenres(List.of("Sci-Fi")); // Forces fallback
        parentsReq.setCommitment("QUICK_MOVIE");
        parentsReq.setCompany("PARENTS");
        TonightsPickResult parentsRes = service.getTonightsPicks(1L, parentsReq);
        Set<Long> parentIds = Set.copyOf(parentsRes.getPicks().stream().map(p -> p.getMedia().getId()).toList());
        assertEquals(Set.of(20L, 21L), parentIds);
        assertTrue(parentsRes.isFallbackUsed());

        // FAMILY_KIDS: strictly Paddington only (blocks PG-13 Searching, Awkward, TV-MA, Horror)
        RecommendationRequest kidsReq = new RecommendationRequest();
        kidsReq.setSubmitted(true);
        kidsReq.setCommitment("QUICK_MOVIE");
        kidsReq.setCompany("FAMILY_KIDS");
        TonightsPickResult kidsRes = service.getTonightsPicks(1L, kidsReq);
        assertEquals(List.of(20L), kidsRes.getPicks().stream().map(p -> p.getMedia().getId()).toList());

        // LATE_NIGHT: blocks Horror + jump-scare flagged
        RecommendationRequest chillReq = new RecommendationRequest();
        chillReq.setSubmitted(true);
        chillReq.setCommitment("QUICK_MOVIE");
        chillReq.setCompany("LATE_NIGHT");
        TonightsPickResult chillRes = service.getTonightsPicks(1L, chillReq);
        assertFalse(chillRes.getPicks().stream().anyMatch(p -> p.getMedia().getId().equals(24L)));
    }

    @Test
    void curatedTrioDiversifiesFranchiseAndDirectorAndCyclesDeterministically() {
        MediaItem m1 = movie(31L, "Dune", "Sci-Fi, Adventure", "Epic", 125, 8.3, 14000, 90.0, "PG-13", "en", "Denis Villeneuve");
        m1.setCollectionName("Dune Collection");
        MediaItem m2 = movie(32L, "Dune: Part Two", "Sci-Fi, Adventure", "Epic", 125, 8.2, 12000, 88.0, "PG-13", "en", "Denis Villeneuve");
        m2.setCollectionName("Dune Collection");
        MediaItem m3 = movie(33L, "Arrival", "Sci-Fi, Drama", "Smart Plot", 116, 8.0, 11000, 60.0, "PG-13", "en", "Christopher Nolan");
        MediaItem m4 = movie(34L, "Coherence", "Sci-Fi, Mystery", "Smart Plot", 89, 8.2, 700, 18.0, "PG-13", "ko", "James Ward Byrkit");
        MediaItem m5 = movie(35L, "Moon", "Sci-Fi, Drama", "Smart Plot", 97, 7.6, 5000, 22.0, "PG-13", "en", "Duncan Jones");

        List<RecommendationCandidate> candidates = List.of(
                hydratedCandidate(m1, null, 0, false, List.of()),
                hydratedCandidate(m2, null, 0, false, List.of()),
                hydratedCandidate(m3, null, 0, false, List.of()),
                hydratedCandidate(m4, null, 0, false, List.of()),
                hydratedCandidate(m5, null, 0, false, List.of())
        );
        RecommendationService service = new RecommendationService(stubRepo(candidates, new UserTasteProfile(1L), List.of()));

        RecommendationRequest req0 = new RecommendationRequest();
        req0.setSubmitted(true);
        req0.setGenres(List.of("Sci-Fi"));
        req0.setCommitment("STANDARD_MOVIE");
        req0.setOffset(0);

        TonightsPickResult batch1 = service.getTonightsPicks(1L, req0);
        assertEquals(3, batch1.getPicks().size());
        assertEquals("#1 Best Match", batch1.getPicks().get(0).getSlotRoleLabel());
        assertEquals(31L, batch1.getPicks().get(0).getMedia().getId());
        // Slot 2 should NOT be Dune: Part Two (same franchise/director as Slot 1)
        assertNotEquals(32L, batch1.getPicks().get(1).getMedia().getId());
        // Slot 3 should promote the Hidden Gem (Coherence)
        assertTrue(batch1.getPicks().get(2).isHiddenGem());
        assertEquals(34L, batch1.getPicks().get(2).getMedia().getId());

        // Batch 2 (offset=3) contains remaining 2 unique titles with zero overlap with Batch 1
        req0.setOffset(3);
        TonightsPickResult batch2 = service.getTonightsPicks(1L, req0);
        assertEquals(2, batch2.getPicks().size());
        assertTrue(batch2.isHasPreviousPicks());
        Set<Long> b1Ids = Set.copyOf(batch1.getPicks().stream().map(p -> p.getMedia().getId()).toList());
        for (RecommendationPick p : batch2.getPicks()) {
            assertFalse(b1Ids.contains(p.getMedia().getId()), "No duplicate titles across paginated trios");
        }
    }

    @Test
    void activeF20ChallengeAndWatchlistSynergyBoostScoreAndBreakdown() {
        MediaItem m1 = movie(41L, "Fast Thriller", "Thriller", "Fast-Paced Thriller", 105, 7.4, 2000, 25.0, "PG-13", "en", "Dir A");
        m1.setTrailerKey("dQw4w9WgXcQ");
        m1.setTagline("Every second counts.");

        CriterionRow thrillerRule = new CriterionRow(
                1L, 99L, 0, "Thriller Sprint", ChallengeMetric.TITLES,
                "Thriller", null, null, null, null, "MOVIE",
                null, null, null, 120, null, false, false, false, RewatchPolicy.ALLOW, null, 1
        );
        ActiveChallengeRule challenge = new ActiveChallengeRule(99L, "Thriller Sprint", thrillerRule, Set.of());

        RecommendationCandidate c1 = hydratedCandidate(m1, null, 0, true, List.of());
        RecommendationService service = new RecommendationService(stubRepo(List.of(c1), new UserTasteProfile(1L), List.of(challenge)));

        RecommendationRequest req = new RecommendationRequest();
        req.setSubmitted(true);
        req.setCommitment("STANDARD_MOVIE");

        TonightsPickResult res = service.getTonightsPicks(1L, req);
        RecommendationPick pick = res.getPicks().get(0);
        assertEquals(99L, pick.getAdvancingChallengeId());
        assertEquals("Thriller Sprint", pick.getAdvancingChallengeTitle());
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", pick.getTrailerUrl());
        assertTrue(pick.isHasTaglineHook());
        assertEquals("Every second counts.", pick.getHookText());
        assertEquals(9.0, pick.getScoreBreakdown().synergyBonusPoints(), 0.01);
    }

    private static MediaItem movie(long id, String title, String genre, String vibes, int runtime,
                                   Double tmdbRating, Integer votes, Double popularity,
                                   String cert, String lang, String director) {
        MediaItem m = new MediaItem();
        m.setId(id);
        m.setTitle(title);
        m.setMediaType("MOVIE");
        m.setGenre(genre);
        m.setVibeTags(vibes);
        m.setRuntimeMinutes(runtime);
        m.setTmdbRating(tmdbRating);
        m.setTmdbVoteCount(votes);
        m.setPopularity(popularity);
        m.setCertification(cert);
        m.setOriginalLanguage(lang);
        m.setDirector(director);
        return m;
    }

    private static RecommendationCandidate hydratedCandidate(MediaItem media, Double communityAvg, int reviewers,
                                                             boolean inWatchlist, List<StreamingAvailability> avails) {
        RecommendationCandidate c = new RecommendationCandidate(media, communityAvg, reviewers, inWatchlist);
        c.setAvailabilities(avails);
        c.setAvailabilityHydrated(true);
        return c;
    }

    private static RecommendRepository stubRepo(List<RecommendationCandidate> candidates,
                                                UserTasteProfile profile,
                                                List<ActiveChallengeRule> challenges) {
        return new RecommendRepository(null) {
            @Override
            public List<RecommendationCandidate> findUnwatchedCandidates(Long userId, String mediaType,
                                                                         Integer maxRuntime, boolean familySafeOnly) {
                return candidates;
            }

            @Override
            public List<RecommendationCandidate> findUnwatchedCandidates(Long userId, String mediaType,
                                                                         Integer maxRuntime, boolean familySafeOnly,
                                                                         boolean finishedSeriesOnly, String language,
                                                                         String era, boolean onlyOwned) {
                return candidates;
            }

            @Override
            public UserTasteProfile findUserTasteProfile(Long userId) {
                return profile;
            }

            @Override
            public List<ActiveChallengeRule> findJoinedActiveChallengeCriteria(Long userId) {
                return challenges;
            }
        };
    }
}
