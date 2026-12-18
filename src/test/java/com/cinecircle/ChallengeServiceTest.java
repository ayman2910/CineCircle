package com.cinecircle;

import com.cinecircle.model.ChallengeViewModels.*;
import com.cinecircle.model.MediaItem;
import com.cinecircle.model.User;
import com.cinecircle.repository.ChallengeRepository;
import com.cinecircle.repository.UserRepository;
import com.cinecircle.service.ChallengeService;
import com.cinecircle.service.TmdbService;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockServletContext;
import org.thymeleaf.context.WebContext;
import org.thymeleaf.extras.springsecurity6.dialect.SpringSecurityDialect;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;
import org.thymeleaf.web.servlet.JakartaServletWebApplication;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class ChallengeServiceTest {

    private static final Clock FIXED_DEC_12_2026 =
            Clock.fixed(Instant.parse("2026-12-12T15:00:00Z"), ZoneOffset.UTC);

    @Test
    void tmdbEnrichmentSplitsCompoundGenresPrependsAnimeAndExtractsDirectorAndLanguage() {
        String animeGenres = TmdbService.formatCanonicalGenres(
                List.of("Action & Adventure", "Animation", "Sci-Fi & Fantasy"), "Japan", "ja");
        assertEquals("Anime, Action, Adventure", animeGenres);

        assertEquals("Bangladesh", TmdbService.canonicalizeCountry("BD"));
        assertEquals("USA", TmdbService.canonicalizeCountry("United States of America"));
        assertEquals("South Korea", TmdbService.canonicalizeCountry("KR"));

        Map<String, Object> movieDetail = Map.of(
                "original_language", "BN",
                "credits", Map.of("crew", List.of(
                        Map.of("job", "Producer", "name", "Someone Else"),
                        Map.of("job", "Director", "name", "Amitabh Reza Chowdhury")
                ))
        );
        assertEquals("bn", TmdbService.extractOriginalLanguage(movieDetail));
        assertEquals("Amitabh Reza Chowdhury", TmdbService.extractDirectorOrCreator(movieDetail, false));

        Map<String, Object> tvDetail = Map.of(
                "created_by", List.of(Map.of("name", "Greg Berlanti"), Map.of("name", "Sera Gamble"))
        );
        assertEquals("Greg Berlanti, Sera Gamble", TmdbService.extractDirectorOrCreator(tvDetail, true));
    }

    @Test
    void tieredChallengeEnforcesWindowGraceBufferDeduplicatesRewatchesAndPreservesPermanentTier() {
        InMemoryChallengeRepo repo = new InMemoryChallengeRepo();
        ChallengeService service = new ChallengeService(repo, new StubUserRepo(), FIXED_DEC_12_2026);

        ChallengeRow sprint = new ChallengeRow(
                1L, "Fast Thriller Sprint", "Short thrillers", "Thriller", 120, 5,
                "Speed Sleuth", ChallengeFormat.TIERED, "Dec 2026",
                LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31),
                2, 3, 5, "bolt", true, null
        );
        CriterionRow cr = new CriterionRow(
                10L, 1L, 0, "Thrillers <= 120m", ChallengeMetric.TITLES,
                "Thriller", null, null, null, null, "MOVIE",
                null, null, null, 120, null, false, false, false,
                RewatchPolicy.ALLOW, null, 5
        );
        // Stored tier is SILVER (permanent!), while current live logs will only have 2 qualifying titles (BRONZE)
        UserChallengeRow membership = new UserChallengeRow(
                1L, 1L, 3, false, true,
                LocalDateTime.of(2026, 12, 2, 10, 0),
                TierLevel.SILVER, LocalDateTime.of(2026, 12, 8, 21, 0),
                true, Set.of()
        );
        repo.bundles = List.of(new ChallengeBundle(sprint, List.of(cr), Set.of(), membership, 4, 1, 2));

        MediaItem searching = media(101L, "Searching", "MOVIE", "Thriller", "USA", 2018, 102, "Whodunit", "en", "Aneesh Chaganty", true);
        MediaItem debi = media(102L, "Debi", "MOVIE", "Drama", "BD", 2018, 103, "Fast-Paced Thriller", "bn", "Anam Biswas", true);
        MediaItem drishyamTooLong = media(103L, "Drishyam", "MOVIE", "Thriller", "India", 2015, 163, "Whodunit", "hi", "Nishikant Kamat", true);
        MediaItem youSeriesExcludedFromMovieRuntime = media(104L, "You", "SERIES", "Thriller", "USA", 2018, 45, "Psychological", "en", "Greg Berlanti", false);

        repo.watchLogs = List.of(
                // Opening-night Dhaka watch (UTC Nov 30 19:30, watched Dec 1) -> accepted via 24h UTC grace buffer
                new UserWatchLogRow(1L, searching, LocalDate.of(2026, 12, 1), LocalDateTime.of(2026, 11, 30, 19, 30), false, 80, 8.7, true, true),
                // Duplicate rewatch of Searching in same window -> deduplicated (still 1 credit!)
                new UserWatchLogRow(2L, searching, LocalDate.of(2026, 12, 6), LocalDateTime.of(2026, 12, 6, 20, 0), true, 90, 9.0, true, false),
                // Matches via safe Fast-Paced Thriller vibe fallback even though primary genre is Drama
                new UserWatchLogRow(3L, debi, LocalDate.of(2026, 12, 7), LocalDateTime.of(2026, 12, 7, 20, 0), false, 120, 8.4, true, false),
                // Backfilled diary entry (created Oct 2026, watched_date typed Dec 2) -> rejected!
                new UserWatchLogRow(4L, media(105L, "Backfilled Thriller", "MOVIE", "Thriller", "USA", 2020, 95, null, "en", "Dir", false),
                        LocalDate.of(2026, 12, 2), LocalDateTime.of(2026, 10, 15, 12, 0), false, 50, 7.5, false, false),
                // Near-miss: fails ONLY max_runtime (163m > 120m)
                new UserWatchLogRow(5L, drishyamTooLong, LocalDate.of(2026, 12, 9), LocalDateTime.of(2026, 12, 9, 21, 0), false, 95, 9.0, true, false),
                // TV series with 45m episode runtime must NOT pass movie runtime challenge
                new UserWatchLogRow(6L, youSeriesExcludedFromMovieRuntime, LocalDate.of(2026, 12, 10), LocalDateTime.of(2026, 12, 10, 21, 0), false, 70, 8.1, true, false)
        );

        DetailPageView detail = service.buildDetailPage(viewer(), 1L, null).orElseThrow();
        assertEquals(2, detail.card().liveProgress(), "Expected Searching (deduped) + Debi = 2 credits");
        assertEquals(TierLevel.BRONZE, detail.card().liveTier());
        assertEquals(TierLevel.SILVER, detail.card().permanentTier(), "Permanent Silver badge must survive review deletion!");
        assertTrue(detail.card().progressBelowPermanentTier());
        assertEquals(2, detail.nearMisses().size());
        assertEquals("Backfilled Thriller", detail.nearMisses().get(0).title());
        assertEquals("Drishyam", detail.nearMisses().get(1).title());
    }

    @Test
    void horrorRuleNeverMatchesPsychologicalThrillers() {
        InMemoryChallengeRepo repo = new InMemoryChallengeRepo();
        ChallengeService service = new ChallengeService(repo, new StubUserRepo(), FIXED_DEC_12_2026);

        ChallengeRow spook = new ChallengeRow(
                2L, "Spooktober", "Pure horror", "Horror", null, 3,
                "Ghost", ChallengeFormat.TIERED, "Dec 2026",
                LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31),
                1, 2, 3, "moon", true, null
        );
        CriterionRow horrorCr = new CriterionRow(
                20L, 2L, 0, "Horror titles", ChallengeMetric.TITLES,
                "Horror", null, null, null, null, null,
                null, null, null, null, null, false, false, false,
                RewatchPolicy.ALLOW, null, 3
        );
        repo.bundles = List.of(new ChallengeBundle(spook, List.of(horrorCr), Set.of(), null, 1, 0, 0));
        MediaItem you = media(7L, "You", "SERIES", "Thriller", "USA", 2018, 45, "Fast-Paced Thriller,Psychological", "en", "Greg Berlanti", false);
        repo.watchLogs = List.of(
                new UserWatchLogRow(1L, you, LocalDate.of(2026, 12, 5), LocalDateTime.of(2026, 12, 5, 20, 0), false, 100, 8.2, true, false)
        );

        HubPageView hub = service.buildHubPage(viewer(), "live");
        assertEquals(0, hub.displayedChallenges().get(0).liveProgress());
    }

    @Test
    void bingoSolverEnforcesOneTitlePerSquareAndTieBreaksToMaximizeCompletedLines() {
        InMemoryChallengeRepo repo = new InMemoryChallengeRepo();
        ChallengeService service = new ChallengeService(repo, new StubUserRepo(), FIXED_DEC_12_2026);

        ChallengeRow bingo = new ChallengeRow(
                3L, "Winter Watch '26 Bingo", "3x3 Bingo", null, null, 9,
                "Frostbite Tactician", ChallengeFormat.BINGO, "Winter 26",
                LocalDate.of(2026, 12, 1), LocalDate.of(2027, 2, 28),
                1, 3, 8, "snowflake", true, null
        );
        // Design 9 squares where 3 items can either scatter (0, 4, 2 -> 0 lines if misassigned)
        // OR align across Row 1 (positions 0, 1, 2 -> 1 completed line = BRONZE!)
        List<CriterionRow> cells = List.of(
                cell(0, "Pre-1990", ChallengeMetric.TITLES, null, null, null, 1989, null),
                cell(1, "Subtitles On", ChallengeMetric.TITLES, null, "NON_ENGLISH", null, null, null),
                cell(2, "Finish a TV Series", ChallengeMetric.SERIES_FINISHED, null, null, null, null, null),
                cell(3, "1990s Only", ChallengeMetric.TITLES, null, null, 1995, 1999, null),
                cell(4, "Under 100m Movie", ChallengeMetric.TITLES, null, null, null, null, 100),
                cell(5, "French Only", ChallengeMetric.TITLES, null, "fr", null, null, null),
                cell(6, "Spanish Only", ChallengeMetric.TITLES, null, "es", null, null, null),
                cell(7, "Persian Only", ChallengeMetric.TITLES, null, "fa", null, null, null),
                cell(8, "2030 Future", ChallengeMetric.TITLES, null, null, 2030, null, null)
        );
        UserChallengeRow joined = new UserChallengeRow(
                1L, 3L, 0, false, true, LocalDateTime.of(2026, 12, 1, 10, 0),
                TierLevel.NONE, null, true, Set.of()
        );
        repo.bundles = List.of(new ChallengeBundle(bingo, cells, Set.of(), joined, 2, 0, 0));

        // 12 Angry Men (1957, 96m) fits BOTH cell 0 (Pre-1990) AND cell 4 (Under 100m)!
        // Placing it in cell 0 completes Row 1 (0, 1, 2) for Bronze; placing it in cell 4 leaves 0 lines!
        MediaItem twelveAngryMen = media(389L, "12 Angry Men", "MOVIE", "Drama", "USA", 1957, 96, null, "en", "Sidney Lumet", true);
        MediaItem aynabaji = media(413L, "Aynabaji", "MOVIE", "Crime, Thriller", "Bangladesh", 2016, 147, null, "bn", "Amitabh Reza Chowdhury", false);
        repo.watchLogs = List.of(
                new UserWatchLogRow(1L, twelveAngryMen, LocalDate.of(2026, 12, 3), LocalDateTime.of(2026, 12, 3, 20, 0), false, 140, 9.5, true, false),
                new UserWatchLogRow(2L, aynabaji, LocalDate.of(2026, 12, 5), LocalDateTime.of(2026, 12, 5, 21, 0), false, 130, 9.1, true, false)
        );
        // Completed TV series stamped via F07 completed_at inside the Dec 2026 window!
        repo.signals = new CrossFeatureSignals(
                List.of(new CompletedSeriesRow(8L, "Jujutsu Kaisen", null, "Anime, Action", "Japan", "ja",
                        LocalDateTime.of(2026, 12, 10, 22, 0))),
                480, 0, 0, 0, List.of(), List.of(), 4
        );

        DetailPageView detail = service.buildDetailPage(viewer(), 3L, null).orElseThrow();
        assertEquals(1, detail.card().completedBingoLines(), "Solver must place 12 Angry Men in A1 to complete Row 1!");
        assertEquals(TierLevel.BRONZE, detail.card().permanentTier());
        assertTrue(detail.bingoCells().get(0).filled());
        assertTrue(detail.bingoCells().get(1).filled());
        assertTrue(detail.bingoCells().get(2).filled());
        assertFalse(detail.bingoCells().get(4).filled(), "12 Angry Men must not occupy two squares simultaneously");
    }

    @Test
    void milestonesUnlockAuteurAndPolyglotAndHelpMeFinishSkipsStampedPassportCountries() {
        InMemoryChallengeRepo repo = new InMemoryChallengeRepo();
        ChallengeService service = new ChallengeService(repo, new StubUserRepo(), FIXED_DEC_12_2026);

        ChallengeRow passport = new ChallengeRow(
                4L, "Passport Season '27", "World cinema", null, null, 5,
                "Passport Stamped", ChallengeFormat.VARIETY, "2027",
                LocalDate.of(2026, 12, 1), LocalDate.of(2027, 11, 30),
                2, 3, 5, "compass", true, null
        );
        CriterionRow passCr = new CriterionRow(
                40L, 4L, 0, "Distinct countries", ChallengeMetric.DISTINCT_COUNTRIES,
                null, null, null, null, null, null, null, null, null, null, null,
                false, false, false, RewatchPolicy.ALLOW, null, 5
        );
        repo.bundles = List.of(new ChallengeBundle(passport, List.of(passCr), Set.of(), null, 3, 0, 1));

        // 3 Nolan films (USA/UK -> normalized correctly) + Bangla + Japanese + Korean + Hindi = 5 languages!
        repo.watchLogs = List.of(
                new UserWatchLogRow(1L, media(1L, "Inception", "MOVIE", "Sci-Fi", "USA", 2010, 148, null, "en", "Christopher Nolan", true),
                        LocalDate.of(2026, 12, 2), LocalDateTime.of(2026, 12, 2, 20, 0), false, 210, 9.2, true, true),
                new UserWatchLogRow(2L, media(2L, "Interstellar", "MOVIE", "Sci-Fi", "United States of America", 2014, 169, null, "en", "Christopher Nolan", true),
                        LocalDate.of(2026, 12, 3), LocalDateTime.of(2026, 12, 3, 20, 0), false, 220, 9.4, true, false),
                new UserWatchLogRow(3L, media(3L, "The Prestige", "MOVIE", "Thriller", "GB", 2006, 130, null, "en", "Christopher Nolan", true),
                        LocalDate.of(2026, 12, 4), LocalDateTime.of(2026, 12, 4, 20, 0), false, 100, 9.1, true, false),
                new UserWatchLogRow(4L, media(4L, "Hawa", "MOVIE", "Mystery", "BD", 2022, 128, null, "bn", "Mejbaur Rahman Sumon", false),
                        LocalDate.of(2026, 12, 5), LocalDateTime.of(2026, 12, 5, 20, 0), false, 100, 8.8, true, false),
                new UserWatchLogRow(5L, media(5L, "Spirited Away", "MOVIE", "Anime", "JP", 2001, 125, null, "ja", "Hayao Miyazaki", true),
                        LocalDate.of(2026, 12, 6), LocalDateTime.of(2026, 12, 6, 20, 0), false, 100, 9.6, true, false),
                new UserWatchLogRow(6L, media(6L, "Parasite", "MOVIE", "Thriller", "KR", 2019, 133, null, "ko", "Bong Joon-ho", false),
                        LocalDate.of(2026, 12, 7), LocalDateTime.of(2026, 12, 7, 20, 0), false, 100, 9.5, true, false),
                new UserWatchLogRow(7L, media(7L, "Piku", "MOVIE", "Comedy", "India", 2015, 123, null, "hi", "Shoojit Sircar", true),
                        LocalDate.of(2026, 12, 8), LocalDateTime.of(2026, 12, 8, 20, 0), false, 100, 9.1, true, false)
        );

        // Candidates: another USA movie (already stamped!) vs a Spanish movie (new stamp!)
        repo.candidates = List.of(
                new CatalogCandidateRow(media(50L, "Already Stamped USA Movie", "MOVIE", "Drama", "US", 2021, 100, null, "en", "Dir", true),
                        true, true, 9.5, 4),
                new CatalogCandidateRow(media(51L, "Pan's Labyrinth", "MOVIE", "Fantasy", "Spain", 2006, 118, null, "es", "Guillermo del Toro", false),
                        true, false, 9.0, 3)
        );

        DetailPageView detail = service.buildDetailPage(viewer(), 4L, null).orElseThrow();
        // USA + UK + Bangladesh + Japan + South Korea + India = 6 distinct normalized countries (USA & United States of America merged!)
        assertEquals(6, detail.card().liveProgress());
        assertEquals(1, detail.helpMeFinishPicks().size(), "USA candidate must be skipped because USA is already stamped");
        assertEquals("New Stamp: Spain", detail.helpMeFinishPicks().get(0).matchHighlight());

        TrophyCabinetView cabinet = service.buildTrophyCabinet(viewer(), null);
        MilestoneBadgeView auteur = cabinet.milestoneBadges().stream()
                .filter(b -> "AUTEUR_3".equals(b.code())).findFirst().orElseThrow();
        assertTrue(auteur.earned());
        assertEquals("Christopher Nolan · 3 titles", auteur.detailNote());

        MilestoneBadgeView polyglot = cabinet.milestoneBadges().stream()
                .filter(b -> "LANGUAGES_5".equals(b.code())).findFirst().orElseThrow();
        assertTrue(polyglot.earned());

        // All 3 Thymeleaf templates must render cleanly offline without syntax errors or Unicode emojis
        SpringTemplateEngine engine = createTemplateEngine();
        String hubHtml = renderTemplate(engine, "challenges/hub", Map.of(
                "hub", service.buildHubPage(viewer(), "live"),
                "currentUser", viewer()
        ));
        String detailHtml = renderTemplate(engine, "challenges/detail", Map.of(
                "detail", detail,
                "currentUser", viewer(),
                "currentPath", "/challenges/4"
        ));
        String badgesHtml = renderTemplate(engine, "challenges/badges", Map.of(
                "cabinet", cabinet,
                "currentUser", viewer()
        ));

        assertTrue(hubHtml.contains("Seasonal Watch Challenges"));
        assertTrue(detailHtml.contains("New Stamp: Spain"));
        assertTrue(badgesHtml.contains("Christopher Nolan · 3 titles"));
    }

    @Test
    void helpMeFinishRanksUnreviewedByBayesianTmdbAndValidatesTrailerLinks() {
        InMemoryChallengeRepo repo = new InMemoryChallengeRepo();
        ChallengeService service = new ChallengeService(repo, new StubUserRepo(), FIXED_DEC_12_2026);

        ChallengeRow sprint = new ChallengeRow(
                5L, "Thriller Sprint", "Short thrillers", "Thriller", 120, 4,
                "Sleuth", ChallengeFormat.TIERED, "Dec 2026",
                LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31),
                1, 2, 4, "bolt", true, null
        );
        CriterionRow cr = new CriterionRow(
                50L, 5L, 0, "Thriller movies <= 120m", ChallengeMetric.TITLES,
                "Thriller", null, null, null, null, "MOVIE",
                null, null, null, 120, null, false, false, false,
                RewatchPolicy.ALLOW, null, 4
        );
        repo.bundles = List.of(new ChallengeBundle(sprint, List.of(cr), Set.of(), null, 2, 0, 0));

        MediaItem circleRated = media(201L, "Circle Favorite", "MOVIE", "Thriller", "USA", 2019, 118, null, "en", "Dir A", true);
        circleRated.setTmdbRating(7.2);
        circleRated.setTmdbVoteCount(400);
        circleRated.setTrailerKey("dQw4w9WgXcQ");

        MediaItem acclaimedClassic = media(202L, "Acclaimed Classic", "MOVIE", "Thriller", "USA", 1995, 115, null, "en", "Dir B", true);
        acclaimedClassic.setTmdbRating(8.7);
        acclaimedClassic.setTmdbVoteCount(5000);
        acclaimedClassic.setTrailerKey("validKey_99");

        MediaItem obscureHighRating = media(203L, "Obscure 2-Vote Filler", "MOVIE", "Thriller", "USA", 2022, 85, null, "en", "Dir C", true);
        obscureHighRating.setTmdbRating(9.5);
        obscureHighRating.setTmdbVoteCount(2);
        obscureHighRating.setTrailerKey("javascript:alert(1)");

        MediaItem unratedShort = media(204L, "Unrated Short", "MOVIE", "Thriller", "USA", 2021, 80, null, "en", "Dir D", true);

        repo.candidates = List.of(
                new CatalogCandidateRow(unratedShort, true, false, null, 0),
                new CatalogCandidateRow(obscureHighRating, true, false, null, 0),
                new CatalogCandidateRow(acclaimedClassic, true, false, null, 0),
                new CatalogCandidateRow(circleRated, true, false, 8.6, 2)
        );

        DetailPageView detail = service.buildDetailPage(viewer(), 5L, null).orElseThrow();
        List<HelpMeFinishPickView> picks = detail.helpMeFinishPicks();
        assertEquals(4, picks.size());
        assertEquals("Circle Favorite", picks.get(0).media().getTitle(), "Circle-rated candidate must still rank #1");
        assertEquals("Acclaimed Classic", picks.get(1).media().getTitle(), "High-vote TMDB classic must beat 2-vote filler & unrated short");
        assertEquals("8.7 TMDB", picks.get(1).circleScoreLabel());
        assertEquals("https://www.youtube.com/watch?v=validKey_99", picks.get(1).trailerUrl());
        assertEquals("Obscure 2-Vote Filler", picks.get(2).media().getTitle());
        assertNull(picks.get(2).trailerUrl(), "Invalid/malicious trailer_key must be rejected");
        assertEquals("Unrated Short", picks.get(3).media().getTitle());
        assertEquals("Unrated", picks.get(3).circleScoreLabel());
    }

    // --- Test Fixtures & Offline Thymeleaf Harness ---

    private static SpringTemplateEngine createTemplateEngine() {
        ClassLoaderTemplateResolver resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("templates/");
        resolver.setSuffix(".html");
        resolver.setTemplateMode("HTML");
        resolver.setCharacterEncoding("UTF-8");

        SpringTemplateEngine engine = new SpringTemplateEngine();
        engine.setTemplateResolver(resolver);
        engine.addDialect(new SpringSecurityDialect());
        return engine;
    }

    private static String renderTemplate(SpringTemplateEngine engine, String viewName, Map<String, Object> modelVars) {
        MockServletContext servletContext = new MockServletContext();
        MockHttpServletRequest request = new MockHttpServletRequest(servletContext, "GET", "/challenges");
        MockHttpServletResponse response = new MockHttpServletResponse();
        JakartaServletWebApplication app = JakartaServletWebApplication.buildApplication(servletContext);
        WebContext ctx = new WebContext(app.buildExchange(request, response), Locale.ENGLISH, modelVars);
        return engine.process(viewName, ctx);
    }

    private static User viewer() {
        User u = new User();
        u.setId(1L);
        u.setName("Hossain Ayman");
        u.setEmail("ayman@cinecircle.com");
        u.setRole("ADMIN");
        return u;
    }

    private static MediaItem media(long id, String title, String type, String genre, String country,
                                   Integer year, int runtime, String vibes, String lang, String dir, boolean safe) {
        MediaItem m = new MediaItem();
        m.setId(id);
        m.setTmdbId(String.valueOf(id));
        m.setTitle(title);
        m.setMediaType(type);
        m.setGenre(genre);
        m.setCountry(country);
        m.setReleaseYear(year);
        m.setRuntimeMinutes(runtime);
        m.setVibeTags(vibes);
        m.setOriginalLanguage(lang);
        m.setDirector(dir);
        m.setFamilySafe(safe);
        return m;
    }

    private static CriterionRow cell(int pos, String label, ChallengeMetric metric, String genre,
                                     String lang, Integer minYear, Integer maxYear, Integer maxRt) {
        return new CriterionRow(
                100L + pos, 3L, pos, label, metric,
                genre, null, null, lang, null,
                maxRt != null || maxYear != null || minYear != null ? "MOVIE" : null,
                minYear, maxYear, null, maxRt, null,
                false, false, false, RewatchPolicy.ALLOW, null, 1
        );
    }

    private static final class StubUserRepo extends UserRepository {
        StubUserRepo() {
            super(null);
        }

        @Override
        public Optional<User> findById(Long id) {
            return Optional.of(viewer());
        }
    }

    private static final class InMemoryChallengeRepo extends ChallengeRepository {
        List<ChallengeBundle> bundles = List.of();
        List<UserWatchLogRow> watchLogs = List.of();
        CrossFeatureSignals signals = new CrossFeatureSignals(List.of(), 0, 0, 0, 0, List.of(), List.of(), 4);
        List<CatalogCandidateRow> candidates = List.of();
        List<ChallengeSyncPatch> syncedChallengePatches = new ArrayList<>();
        List<MilestoneSyncPatch> syncedMilestonePatches = new ArrayList<>();

        InMemoryChallengeRepo() {
            super(null);
        }

        @Override
        public List<ChallengeBundle> loadChallengesBundle(long userId) {
            return bundles;
        }

        @Override
        public Optional<ChallengeBundle> loadSingleChallengeBundle(long challengeId, long userId) {
            return bundles.stream().filter(b -> b.challenge().id() == challengeId).findFirst();
        }

        @Override
        public List<UserWatchLogRow> findUserWatchLogsWithSignals(long userId) {
            return watchLogs;
        }

        @Override
        public CrossFeatureSignals findUserCrossFeatureSignals(long userId) {
            return signals;
        }

        @Override
        public List<CatalogCandidateRow> findUnwatchedCatalogCandidates(long userId) {
            return candidates;
        }

        @Override
        public List<FinisherRow> findRecentFinishers(long challengeId, int limit) {
            return List.of(new FinisherRow(2L, "Suhaila Obdhi", TierLevel.BRONZE,
                    LocalDateTime.of(2026, 12, 9, 21, 0), 2));
        }

        @Override
        public Map<String, Integer> findGlobalMilestoneEarnCounts() {
            return Map.of("AUTEUR_3", 1, "LANGUAGES_5", 1);
        }

        @Override
        public void batchSyncUserChallengeProgress(long userId, List<ChallengeSyncPatch> patches) {
            syncedChallengePatches.addAll(patches);
        }

        @Override
        public void batchUpsertUserMilestones(long userId, List<MilestoneSyncPatch> patches) {
            syncedMilestonePatches.addAll(patches);
        }
    }
}
