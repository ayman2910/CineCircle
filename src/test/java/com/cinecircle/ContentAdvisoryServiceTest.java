package com.cinecircle;

import com.cinecircle.controller.AdvisoryController;
import com.cinecircle.model.AdvisoryViewModels.AdvisoryCatalogPage;
import com.cinecircle.model.AdvisoryViewModels.AdvisoryDetailView;
import com.cinecircle.model.AdvisoryViewModels.AdvisoryFilterState;
import com.cinecircle.model.AdvisoryViewModels.AudiencePreset;
import com.cinecircle.model.AdvisoryViewModels.BallotOutcome;
import com.cinecircle.model.AdvisoryViewModels.BallotSubmission;
import com.cinecircle.model.AdvisoryViewModels.FamilySafeCounts;
import com.cinecircle.model.AdvisoryViewModels.RawMediaAdvisoryRow;
import com.cinecircle.model.AdvisoryViewModels.SafetyVerdict;
import com.cinecircle.model.AdvisoryViewModels.TriggerStatus;
import com.cinecircle.model.User;
import com.cinecircle.repository.AdvisoryRepository;
import com.cinecircle.repository.UserRepository;
import com.cinecircle.service.ContentAdvisoryService;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockServletContext;
import org.springframework.ui.ExtendedModelMap;
import org.springframework.ui.Model;
import org.springframework.web.servlet.mvc.support.RedirectAttributesModelMap;
import org.thymeleaf.IEngineConfiguration;
import org.thymeleaf.context.WebContext;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;
import org.thymeleaf.templateresolver.ITemplateResolver;
import org.thymeleaf.templateresolver.TemplateResolution;
import org.thymeleaf.templateresource.StringTemplateResource;
import org.thymeleaf.web.servlet.JakartaServletWebApplication;

import java.security.Principal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ContentAdvisoryServiceTest {

    @Test
    void strictGreaterThan75PercentAndVotesNeededAreExact() {
        assertFalse(ContentAdvisoryService.isStrictMajoritySafe(0, 0));
        assertTrue(ContentAdvisoryService.isStrictMajoritySafe(1, 1));
        assertTrue(ContentAdvisoryService.isStrictMajoritySafe(2, 2));
        assertFalse(ContentAdvisoryService.isStrictMajoritySafe(3, 4));  // 75.0% exact -> FALSE
        assertTrue(ContentAdvisoryService.isStrictMajoritySafe(4, 5));   // 80.0% -> TRUE
        assertFalse(ContentAdvisoryService.isStrictMajoritySafe(6, 8));  // 75.0% exact -> FALSE
        assertTrue(ContentAdvisoryService.isStrictMajoritySafe(7, 9));   // 77.8% -> TRUE

        assertEquals(1, ContentAdvisoryService.calculateVotesNeededForSafe(0, 0));
        assertEquals(0, ContentAdvisoryService.calculateVotesNeededForSafe(4, 4));
        assertEquals(1, ContentAdvisoryService.calculateVotesNeededForSafe(3, 4));
        assertEquals(5, ContentAdvisoryService.calculateVotesNeededForSafe(2, 4));
        assertEquals(4, ContentAdvisoryService.calculateVotesNeededForSafe(0, 1));
    }

    @Test
    void triggerStatusClassifiesUnvotedClearMildAndFlagged() {
        assertEquals(TriggerStatus.UNVOTED, ContentAdvisoryService.computeTriggerStatus(0, 0));
        assertEquals(TriggerStatus.CLEAR, ContentAdvisoryService.computeTriggerStatus(0, 4));
        assertEquals(TriggerStatus.CLEAR, ContentAdvisoryService.computeTriggerStatus(1, 5));   // 20%
        assertEquals(TriggerStatus.MILD, ContentAdvisoryService.computeTriggerStatus(1, 4));    // 25%
        assertEquals(TriggerStatus.MILD, ContentAdvisoryService.computeTriggerStatus(2, 5));    // 40%
        assertEquals(TriggerStatus.FLAGGED, ContentAdvisoryService.computeTriggerStatus(2, 4)); // 50%
        assertEquals(TriggerStatus.FLAGGED, ContentAdvisoryService.computeTriggerStatus(4, 4)); // 100%
    }

    @Test
    void presetsScopesStrictModeAndOrderingWorkEndToEnd() {
        AdvisoryRepository repo = mock(AdvisoryRepository.class);
        List<RawMediaAdvisoryRow> rows = List.of(
                // Community verified safe, all triggers clear, on Netflix + Watchlist
                row(1L, "Piku", "MOVIE", "Comedy", true, 4, 0, 3, 0, 3, 0, 3, 0, 4, true, true, "Netflix"),
                // TMDB Estimate safe (unvoted), on Watchlist
                row(2L, "ZNMD", "MOVIE", "Drama", true, 0, 0, 0, 0, 0, 0, 0, 0, 0, true, false, null),
                // Safe overall, mild jump scares (1/4 = 25%), clear awkward/violence
                row(3L, "Searching", "MOVIE", "Thriller", true, 4, 0, 4, 0, 3, 1, 4, 0, 4, false, true, "Netflix"),
                // Not family-safe, flagged awkward scenes (4/4)
                row(4L, "We're the Millers", "MOVIE", "Comedy", false, 0, 4, 0, 4, 2, 0, 2, 0, 4, true, false, "Netflix"),
                // Not family-safe, flagged violence (4/4), series
                row(5L, "Jujutsu Kaisen", "SERIES", "Anime", false, 1, 3, 2, 0, 0, 0, 0, 4, 4, false, false, "Netflix")
        );
        when(repo.findAllMediaAdvisorySnapshots(2L)).thenReturn(rows);

        ContentAdvisoryService service = new ContentAdvisoryService(repo);

        // With Parents: Family-Safe + hide flagged awkward -> Verified Safe ranked before TMDB Estimate
        AdvisoryFilterState parents = service.resolveFilterState(
                "parents", false, "all", null, "ALL", null,
                false, false, false, false, false, false, null, 1
        );
        AdvisoryCatalogPage parentsPage = service.getAdvisoryHubPage(2L, parents);
        assertEquals(AudiencePreset.PARENTS, parentsPage.filters().preset());
        assertEquals(List.of("Piku", "Searching", "ZNMD"),
                parentsPage.items().stream().map(i -> i.title()).toList());
        assertEquals(SafetyVerdict.VERIFIED_SAFE, parentsPage.items().get(0).verdict());
        assertEquals(SafetyVerdict.TMDB_BASELINE_SAFE, parentsPage.items().get(2).verdict());

        // With Kids: strict clear on all 3 triggers -> only Piku passes (ZNMD unvoted, Searching mild scares)
        AdvisoryFilterState kids = service.resolveFilterState(
                "kids", false, "all", null, "ALL", null,
                false, false, false, false, false, false, null, 1
        );
        AdvisoryCatalogPage kidsPage = service.getAdvisoryHubPage(2L, kids);
        assertEquals(List.of("Piku"), kidsPage.items().stream().map(i -> i.title()).toList());

        // Late-Night Chill: no family-safe requirement, hide flagged scares/violence -> hides JJK, keeps Millers
        AdvisoryFilterState lateNight = service.resolveFilterState(
                "late-night", false, "all", null, "ALL", null,
                false, false, false, false, false, false, null, 1
        );
        AdvisoryCatalogPage lateNightPage = service.getAdvisoryHubPage(2L, lateNight);
        assertFalse(lateNightPage.items().stream().anyMatch(i -> i.title().equals("Jujutsu Kaisen")));
        assertTrue(lateNightPage.items().stream().anyMatch(i -> i.title().equals("We're the Millers")));

        // Watchlist scope + owned plans filter
        AdvisoryFilterState wlOwned = service.resolveFilterState(
                "all", false, "watchlist", null, "ALL", null,
                false, false, false, false, false, true, null, 1
        );
        AdvisoryCatalogPage wlPage = service.getAdvisoryHubPage(2L, wlOwned);
        assertEquals(List.of("Piku", "We're the Millers"),
                wlPage.items().stream().map(i -> i.title()).toList());
        assertEquals(2, wlPage.stats().watchlistSafeCount());
        assertEquals(3, wlPage.stats().watchlistTotalCount());
    }

    @Test
    void paginationSlicesAt24AndClampsOutOfRangePages() {
        AdvisoryRepository repo = mock(AdvisoryRepository.class);
        List<RawMediaAdvisoryRow> rows = new ArrayList<>();
        for (int i = 1; i <= 30; i++) {
            rows.add(row((long) i, "Movie " + i, "MOVIE", "Drama", false, 0, 0, 0, 0, 0, 0, 0, 0, 0, false, false, null));
        }
        when(repo.findAllMediaAdvisorySnapshots(1L)).thenReturn(rows);

        ContentAdvisoryService service = new ContentAdvisoryService(repo);
        AdvisoryFilterState state = service.resolveFilterState(
                "all", false, "all", null, "ALL", null,
                false, false, false, false, false, false, "title", 99
        );
        AdvisoryCatalogPage page = service.getAdvisoryHubPage(1L, state);
        assertEquals(2, page.totalPages());
        assertEquals(2, page.currentPage());
        assertEquals(6, page.items().size());
        assertEquals(25, page.showingFrom());
        assertEquals(30, page.showingTo());
        assertTrue(page.hasPrevious());
        assertFalse(page.hasNext());
    }

    @Test
    void triggerOnlyVoteDoesNotOverwriteFamilySafeFlag() {
        AdvisoryRepository repo = mock(AdvisoryRepository.class);
        RawMediaAdvisoryRow existing = row(5L, "ZNMD", "MOVIE", "Drama", true, 0, 0, 0, 0, 0, 0, 0, 0, 0, false, false, null);
        when(repo.findMediaAdvisorySnapshotById(5L, 2L)).thenReturn(Optional.of(existing));
        when(repo.findFamilySafeCounts(5L)).thenReturn(new FamilySafeCounts(0, 0));

        ContentAdvisoryService service = new ContentAdvisoryService(repo);
        BallotOutcome outcome = service.submitBallot(
                2L, 5L, new BallotSubmission("CLEAR", "KEEP", "WARN", "INVALID_IGNORED")
        ).orElseThrow();

        verify(repo).upsertVote(2L, 5L, "JUMP_SCARES", false);
        verify(repo, never()).updateMediaFamilySafeFlag(anyLong(), anyBoolean());
        assertFalse(outcome.familySafeTouched());
        assertTrue(outcome.familySafeAfter());
        assertEquals(1, outcome.savedCount());
    }

    @Test
    void familySafeVoteSyncsStrictThresholdAndResetsWhenLastVoteCleared() {
        AdvisoryRepository repo = mock(AdvisoryRepository.class);
        // Existing title has 3/4 (75%) -> familySafe=false, user previously voted WARN (false)
        RawMediaAdvisoryRow existing = new RawMediaAdvisoryRow(
                4L, "Drishyam", "MOVIE", "Thriller", "India", 2015, 163, "Smart Plot", "/p.jpg", "Overview",
                false, 3, 1, 2, 0, 1, 0, 1, 0, 4, 2,
                Boolean.FALSE, null, null, null, false, true, "Netflix"
        );
        when(repo.findMediaAdvisorySnapshotById(4L, 2L)).thenReturn(Optional.of(existing));
        when(repo.findFamilySafeCounts(4L)).thenReturn(new FamilySafeCounts(4, 4));

        ContentAdvisoryService service = new ContentAdvisoryService(repo);
        BallotOutcome promoted = service.submitBallot(
                2L, 4L, new BallotSubmission("SAFE", "KEEP", "KEEP", "KEEP")
        ).orElseThrow();

        verify(repo).upsertVote(2L, 4L, "FAMILY_SAFE", true);
        verify(repo).updateMediaFamilySafeFlag(4L, true);
        assertTrue(promoted.familySafeTouched());
        assertFalse(promoted.familySafeBefore());
        assertTrue(promoted.familySafeAfter());
        assertTrue(service.buildFlashMessage(promoted).contains("now marked Family-Safe"));

        // Clearing the final FAMILY_SAFE vote resets media_items.is_family_safe to false
        AdvisoryRepository repo2 = mock(AdvisoryRepository.class);
        RawMediaAdvisoryRow singleVoteRow = new RawMediaAdvisoryRow(
                9L, "Solo Vote Film", "MOVIE", "Drama", "USA", 2024, 100, "", null, "",
                true, 1, 0, 0, 0, 0, 0, 0, 0, 1, 0,
                Boolean.TRUE, null, null, null, false, false, null
        );
        when(repo2.findMediaAdvisorySnapshotById(9L, 2L)).thenReturn(Optional.of(singleVoteRow));
        when(repo2.findFamilySafeCounts(9L)).thenReturn(new FamilySafeCounts(0, 0));

        ContentAdvisoryService service2 = new ContentAdvisoryService(repo2);
        BallotOutcome cleared = service2.submitBallot(
                2L, 9L, new BallotSubmission("CLEAR", "CLEAR", "CLEAR", "CLEAR")
        ).orElseThrow();

        verify(repo2).deleteVote(2L, 9L, "FAMILY_SAFE");
        verify(repo2).updateMediaFamilySafeFlag(9L, false);
        assertTrue(cleared.familySafeTouched());
        assertFalse(cleared.familySafeAfter());
        assertEquals(1, cleared.clearedCount());
    }

    @Test
    void controllerRoutesAndSanitizesOpenRedirects() {
        ContentAdvisoryService service = mock(ContentAdvisoryService.class);
        UserRepository userRepo = mock(UserRepository.class);
        User user = new User();
        user.setId(2L);
        user.setEmail("obdhi@cinecircle.com");
        when(userRepo.findByEmail("obdhi@cinecircle.com")).thenReturn(Optional.of(user));
        Principal principal = () -> "obdhi@cinecircle.com";

        AdvisoryController controller = new AdvisoryController(service, userRepo);

        // Missing media redirects to /advisories with error flash
        when(service.getMediaAdvisoryDetail(999L, 2L)).thenReturn(Optional.empty());
        RedirectAttributesModelMap missingFlash = new RedirectAttributesModelMap();
        Model model = new ExtendedModelMap();
        assertEquals("redirect:/advisories", controller.showMediaAdvisoryDetail(999L, principal, model, missingFlash));
        assertNotNull(missingFlash.getFlashAttributes().get("errorMessage"));

        // External open redirect blocked and falls back to detail URL
        BallotOutcome outcome = new BallotOutcome(4L, "Drishyam", true, false, true, 4, 4, 100, 1, 0);
        when(service.submitBallot(eq(2L), eq(4L), any())).thenReturn(Optional.of(outcome));
        when(service.buildFlashMessage(outcome)).thenReturn("Saved!");

        RedirectAttributesModelMap voteFlash = new RedirectAttributesModelMap();
        String redirect = controller.submitAdvisoryBallot(
                4L, "SAFE", "CLEAR", "CLEAR", "CLEAR", "https://evil.example/phish", principal, voteFlash
        );
        assertEquals("redirect:/advisories/media/4", redirect);
        assertEquals("Saved!", voteFlash.getFlashAttributes().get("successMessage"));
        assertEquals("/advisories/media/4", ContentAdvisoryService.sanitizeReturnTo("//evil.com", "/advisories/media/4"));
        assertEquals("/advisories?preset=parents", ContentAdvisoryService.sanitizeReturnTo("/advisories?preset=parents", "/advisories"));

        // Detail view returns advisory/detail when present
        AdvisoryDetailView detailView = mock(AdvisoryDetailView.class);
        when(service.getMediaAdvisoryDetail(4L, 2L)).thenReturn(Optional.of(detailView));
        assertEquals("advisory/detail", controller.showMediaAdvisoryDetail(4L, principal, model, new RedirectAttributesModelMap()));
    }

    @Test
    void advisoryTemplatesRenderWithoutThymeleafErrors() {
        SpringTemplateEngine engine = new SpringTemplateEngine();
        ITemplateResolver navbarStub = new ITemplateResolver() {
            @Override public String getName() { return "navbarStub"; }
            @Override public Integer getOrder() { return 1; }
            @Override
            public TemplateResolution resolveTemplate(IEngineConfiguration cfg, String owner, String template, Map<String, Object> attrs) {
                if ("fragments/navbar".equals(template)) {
                    return new TemplateResolution(
                            new StringTemplateResource("<nav th:fragment=\"navbar\">Navbar</nav>"),
                            TemplateMode.HTML,
                            org.thymeleaf.cache.NonCacheableCacheEntryValidity.INSTANCE
                    );
                }
                return null;
            }
        };
        ClassLoaderTemplateResolver resolver = new ClassLoaderTemplateResolver();
        resolver.setOrder(2);
        resolver.setPrefix("templates/");
        resolver.setSuffix(".html");
        resolver.setTemplateMode(TemplateMode.HTML);
        resolver.setCharacterEncoding("UTF-8");
        engine.addTemplateResolver(navbarStub);
        engine.addTemplateResolver(resolver);

        AdvisoryRepository repo = mock(AdvisoryRepository.class);
        RawMediaAdvisoryRow piku = row(3L, "Piku", "MOVIE", "Comedy", true, 4, 0, 3, 0, 3, 0, 3, 0, 4, true, true, "Netflix");
        RawMediaAdvisoryRow drishyam = new RawMediaAdvisoryRow(
                4L, "Drishyam", "MOVIE", "Thriller", "India", 2015, 163, "Smart Plot", "/p.jpg", "Overview",
                false, 3, 1, 2, 0, 1, 0, 1, 0, 4, 2,
                Boolean.FALSE, Boolean.TRUE, null, null, false, true, "Netflix"
        );
        when(repo.findAllMediaAdvisorySnapshots(2L)).thenReturn(List.of(piku, drishyam));
        when(repo.findMediaAdvisorySnapshotById(4L, 2L)).thenReturn(Optional.of(drishyam));

        ContentAdvisoryService service = new ContentAdvisoryService(repo);
        AdvisoryFilterState filters = service.resolveFilterState(
                "all", false, "all", null, "ALL", null,
                false, false, false, false, false, false, null, 1
        );
        AdvisoryCatalogPage catalogPage = service.getAdvisoryHubPage(2L, filters);
        AdvisoryDetailView detailView = service.getMediaAdvisoryDetail(4L, 2L).orElseThrow();

        User user = new User();
        user.setId(2L);
        user.setName("Suhaila Obdhi");
        user.setEmail("obdhi@cinecircle.com");

        JakartaServletWebApplication webApp = JakartaServletWebApplication.buildApplication(new MockServletContext());
        var exchange = webApp.buildExchange(new MockHttpServletRequest(), new MockHttpServletResponse());

        WebContext indexCtx = new WebContext(exchange, Locale.US);
        indexCtx.setVariable("currentUser", user);
        indexCtx.setVariable("catalogPage", catalogPage);
        indexCtx.setVariable("filters", catalogPage.filters());
        indexCtx.setVariable("stats", catalogPage.stats());
        indexCtx.setVariable("items", catalogPage.items());
        indexCtx.setVariable("quickVerifyCandidates", catalogPage.quickVerifyCandidates());
        indexCtx.setVariable("availableGenres", catalogPage.availableGenres());
        String indexHtml = engine.process("advisory/index", indexCtx);
        assertTrue(indexHtml.contains("Living-Room &amp; Trigger-Safety Guide"));
        assertTrue(indexHtml.contains("With Parents"));
        assertTrue(indexHtml.contains("Piku"));

        WebContext detailCtx = new WebContext(exchange, Locale.US);
        detailCtx.setVariable("currentUser", user);
        detailCtx.setVariable("detail", detailView);
        detailCtx.setVariable("summary", detailView.summary());
        String detailHtml = engine.process("advisory/detail", detailCtx);
        assertTrue(detailHtml.contains("Drishyam"));
        assertTrue(detailHtml.contains("Your Content Advisory Scorecard"));
        assertTrue(detailHtml.contains("1 more Safe vote needed"));
    }

    private static RawMediaAdvisoryRow row(Long id,
                                           String title,
                                           String type,
                                           String genre,
                                           boolean isFamilySafe,
                                           int fsYes,
                                           int fsNo,
                                           int awkClear,
                                           int awkWarn,
                                           int scClear,
                                           int scWarn,
                                           int vioClear,
                                           int vioWarn,
                                           int totalVoters,
                                           boolean inWatchlist,
                                           boolean watched,
                                           String ownedPlatforms) {
        return new RawMediaAdvisoryRow(
                id, title, type, genre, "USA", 2020, 110, "Feel-Good", "/poster.jpg", "Overview",
                isFamilySafe, fsYes, fsNo, awkClear, awkWarn, scClear, scWarn, vioClear, vioWarn,
                totalVoters, 0, null, null, null, null, inWatchlist, watched, ownedPlatforms
        );
    }
}
