package com.cinecircle;

import com.cinecircle.controller.DiscussionController;
import com.cinecircle.model.DiscussionViewModels.DiscussionAuthorPost;
import com.cinecircle.model.DiscussionViewModels.HubMediaRollup;
import com.cinecircle.model.DiscussionViewModels.HubPageView;
import com.cinecircle.model.DiscussionViewModels.LockState;
import com.cinecircle.model.DiscussionViewModels.MutationResult;
import com.cinecircle.model.DiscussionViewModels.PostCardView;
import com.cinecircle.model.DiscussionViewModels.ThreadPageView;
import com.cinecircle.model.DiscussionViewModels.UserTitleContext;
import com.cinecircle.model.Episode;
import com.cinecircle.model.EpisodeProgress;
import com.cinecircle.model.MediaItem;
import com.cinecircle.model.User;
import com.cinecircle.repository.DiscussionRepository;
import com.cinecircle.repository.EpisodeRepository;
import com.cinecircle.repository.MediaItemRepository;
import com.cinecircle.repository.UserRepository;
import com.cinecircle.service.EpisodeService;
import com.cinecircle.service.EpisodeTmdbSyncService;
import com.cinecircle.service.SpoilerGuardService;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockServletContext;
import org.springframework.ui.ExtendedModelMap;
import org.springframework.web.servlet.mvc.support.RedirectAttributesModelMap;
import org.thymeleaf.context.WebContext;
import org.thymeleaf.extras.springsecurity6.dialect.SpringSecurityDialect;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;
import org.thymeleaf.web.servlet.JakartaServletWebApplication;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class SpoilerGuardServiceTest {

    @Test
    void stripsSpoilerContentOnServerWhenViewerIsBehindAndRevealsOnlyWhenPeekedOrAuthor() {
        MediaItem series = createMedia(7L, "78191", "You", "SERIES");
        EpisodeProgress progress = createProgress(10L, 7L, 1, 2, "WATCHING");

        DiscussionAuthorPost safeGeneral = new DiscussionAuthorPost(
                101L, 20L, "Suhaila Obdhi", "MODERATOR", 7L, 0, 0,
                "Worth starting this weekend?", 0, false, LocalDateTime.now().minusHours(3));
        DiscussionAuthorPost unlockedEp2 = new DiscussionAuthorPost(
                102L, 20L, "Suhaila Obdhi", "MODERATOR", 7L, 1, 2,
                "That bookstore basement scene in Episode 2 was wild.", 0, false, LocalDateTime.now().minusHours(2));
        DiscussionAuthorPost lockedEp4 = new DiscussionAuthorPost(
                103L, 20L, "Suhaila Obdhi", "MODERATOR", 7L, 1, 4,
                "MAJOR SPOILER: Peach catches Joe with the laptop!", 0, false, LocalDateTime.now().minusHours(1));
        DiscussionAuthorPost viewerOwnAhead = new DiscussionAuthorPost(
                104L, 10L, "Hossain Ayman", "ADMIN", 7L, 1, 5,
                "My own draft note on Episode 5", 0, false, LocalDateTime.now());

        SpoilerGuardService service = createBareService();

        PostCardView generalView = service.evaluatePostForViewer(
                safeGeneral, series, progress, false, false, 10L, Set.of(), java.util.Map.of(), null);
        assertEquals(LockState.UNLOCKED, generalView.getLockState());
        assertEquals("Worth starting this weekend?", generalView.getVisibleContent());

        PostCardView ep2View = service.evaluatePostForViewer(
                unlockedEp2, series, progress, false, false, 10L, Set.of(), java.util.Map.of("S01E02", "The Last Nice Guy"), null);
        assertEquals(LockState.UNLOCKED, ep2View.getLockState());
        assertNotNull(ep2View.getVisibleContent());

        PostCardView ep4Locked = service.evaluatePostForViewer(
                lockedEp4, series, progress, false, false, 10L, Set.of(), java.util.Map.of("S01E04", "The Captain"), null);
        assertEquals(LockState.SPOILER_LOCKED, ep4Locked.getLockState());
        assertNull(ep4Locked.getVisibleContent(), "Locked post MUST strip spoiler text on server");
        assertTrue(ep4Locked.isCanCatchUpToUnlock());

        PostCardView ep4Peeked = service.evaluatePostForViewer(
                lockedEp4, series, progress, false, false, 10L, Set.of(103L), java.util.Map.of("S01E04", "The Captain"), null);
        assertEquals(LockState.PEEKED, ep4Peeked.getLockState());
        assertEquals("MAJOR SPOILER: Peach catches Joe with the laptop!", ep4Peeked.getVisibleContent());

        PostCardView ownView = service.evaluatePostForViewer(
                viewerOwnAhead, series, progress, false, false, 10L, Set.of(), java.util.Map.of(), null);
        assertEquals(LockState.UNLOCKED, ownView.getLockState(), "Author must always see their own post");
        assertEquals("My own draft note on Episode 5", ownView.getVisibleContent());
    }

    @Test
    void unlocksAllEpisodesWhenSeriesWatchStatusIsCompletedEvenWithDefaultCheckpoint() {
        // Review Focus #1: F07 lets users save watch_status='COMPLETED' via dropdown while highest_season=1, highest_episode=0
        EpisodeProgress dropdownCompleted = createProgress(10L, 7L, 1, 0, "COMPLETED");
        SpoilerGuardService service = createBareService();

        assertTrue(service.isCheckpointUnlockedForSeries(1, 1, dropdownCompleted));
        assertTrue(service.isCheckpointUnlockedForSeries(2, 8, dropdownCompleted));
    }

    @Test
    void shieldsQuarantinedPostsEvenWhenViewerHasUnlockedThatEpisode() {
        // Review Focus #5: F17 auto-quarantine compatibility
        MediaItem series = createMedia(7L, "78191", "You", "SERIES");
        EpisodeProgress progress = createProgress(10L, 7L, 1, 6, "WATCHING");
        DiscussionAuthorPost quarantinedOnEp2 = new DiscussionAuthorPost(
                201L, 99L, "Spoiler Troll", "VIEWER", 7L, 1, 2,
                "Finale death untagged inside Episode 2!", 3, true, LocalDateTime.now());

        SpoilerGuardService service = createBareService();

        PostCardView forOtherViewer = service.evaluatePostForViewer(
                quarantinedOnEp2, series, progress, false, false, 10L, Set.of(), java.util.Map.of(), null);
        assertEquals(LockState.QUARANTINED, forOtherViewer.getLockState());
        assertNull(forOtherViewer.getVisibleContent());
        assertFalse(forOtherViewer.isCanCatchUpToUnlock());

        PostCardView forAuthor = service.evaluatePostForViewer(
                quarantinedOnEp2, series, progress, false, false, 99L, Set.of(), java.util.Map.of(), null);
        assertEquals(LockState.UNLOCKED, forAuthor.getLockState(), "Author can view own quarantined post to fix tag or delete");
        assertNotNull(forAuthor.getVisibleContent());
    }

    @Test
    void handlesUnsyncedZeroEpisodeSeriesWithoutOrphaningExistingPosts() {
        // Review Focus #2: Bulk-imported TMDB series with 0 rows in episodes table
        MediaItem importedSeries = createMedia(55L, "tv-1396", "Breaking Bad", "SERIES");
        DiscussionAuthorPost generalPost = new DiscussionAuthorPost(
                301L, 2L, "Obdhi", "MODERATOR", 55L, 0, 0, "Best drama ever.", 0, false, LocalDateTime.now());
        DiscussionAuthorPost legacyEpPost = new DiscussionAuthorPost(
                302L, 2L, "Obdhi", "MODERATOR", 55L, 1, 3, "That plate shard moment!", 0, false, LocalDateTime.now());

        MediaItemRepository mediaRepo = new MediaItemRepository(null) {
            @Override
            public Optional<MediaItem> findById(Long id) {
                return Optional.of(importedSeries);
            }
        };
        EpisodeRepository epRepo = new EpisodeRepository(null) {
            @Override
            public List<Episode> findEpisodesBySeriesId(Long seriesMediaId) {
                return List.of();
            }
        };
        DiscussionRepository discRepo = new DiscussionRepository(null) {
            @Override
            public UserTitleContext findUserTitleContext(Long userId, Long mediaId) {
                return new UserTitleContext(false, false, null, null, null);
            }

            @Override
            public List<DiscussionAuthorPost> findPostsWithAuthorsByMediaId(Long mediaId) {
                return List.of(generalPost, legacyEpPost);
            }

            @Override
            public Long insertPost(Long authorId, Long mediaId, int s, int e, String content) {
                return 999L;
            }
        };
        EpisodeTmdbSyncService syncStub = new EpisodeTmdbSyncService(epRepo) {
            @Override
            public boolean hasValidTmdbId(MediaItem series) {
                return true;
            }
        };

        SpoilerGuardService service = new SpoilerGuardService(discRepo, mediaRepo, epRepo, syncStub);

        ThreadPageView view = service.getThreadPage(1L, 55L, "SAFE", Set.of(), Set.of(), null).orElseThrow();
        assertFalse(view.isHasCachedEpisodes());
        assertTrue(view.isCanSyncEpisodes());
        assertEquals(1, view.getDisplayedPosts().size(), "Spoiler-free post is readable immediately");
        assertEquals(1, view.getLockedAheadPosts().size(), "Existing S01E03 post is shielded, not orphaned");
        assertEquals(1, view.getSeasonGroups().size(), "Orphan S01E03 still builds Season 1 room tab");

        // Reject arbitrary uncached episode tags until episodes are synced, while allowing S00E00
        MutationResult rejectedAhead = service.createPost(1L, 55L, "S04E13", "Gus!", true, false, new HashSet<>());
        assertFalse(rejectedAhead.success());

        MutationResult allowedGeneral = service.createPost(1L, 55L, "S00E00", "Starting tonight!", true, false, new HashSet<>());
        assertTrue(allowedGeneral.success());
    }

    @Test
    void catchUpIsMonotonicForwardOnlyAndAutoCompletesFinalEpisode() {
        // Review Focus #4: Never regress S02E03 backward to S01E04, and auto-mark COMPLETED at finale
        MediaItem series = createMedia(7L, "78191", "You", "SERIES");
        List<Episode> episodes = List.of(
                new Episode(1L, 7L, 1, 1, "Pilot", 45),
                new Episode(2L, 7L, 1, 2, "Ep 2", 45),
                new Episode(3L, 7L, 2, 1, "S2 Premiere", 45),
                new Episode(4L, 7L, 2, 2, "S2 Finale", 45)
        );
        AtomicReference<EpisodeProgress> savedRef = new AtomicReference<>(createProgress(1L, 7L, 2, 1, "WATCHING"));

        MediaItemRepository mediaRepo = new MediaItemRepository(null) {
            @Override
            public Optional<MediaItem> findById(Long id) {
                return Optional.of(series);
            }
        };
        EpisodeRepository epRepo = new EpisodeRepository(null) {
            @Override
            public List<Episode> findEpisodesBySeriesId(Long seriesMediaId) {
                return episodes;
            }

            @Override
            public Optional<EpisodeProgress> findProgressByUserAndSeries(Long userId, Long seriesMediaId) {
                return Optional.ofNullable(savedRef.get());
            }

            @Override
            public void upsertProgress(EpisodeProgress progress) {
                savedRef.set(progress);
            }
        };
        DiscussionRepository discRepo = new DiscussionRepository(null) {
            @Override
            public UserTitleContext findUserTitleContext(Long userId, Long mediaId) {
                return new UserTitleContext(false, false, null, null, savedRef.get());
            }

            @Override
            public Long insertPost(Long authorId, Long mediaId, int s, int e, String content) {
                return 500L;
            }
        };

        SpoilerGuardService service = new SpoilerGuardService(discRepo, mediaRepo, epRepo, null);

        // Posting on earlier S01E02 while at S02E01 must NOT regress progress
        MutationResult postEarlier = service.createPost(1L, 7L, "S01E02", "Rewatching ep 2!", true, false, new HashSet<>());
        assertTrue(postEarlier.success());
        assertEquals(2, savedRef.get().getHighestSeason());
        assertEquals(1, savedRef.get().getHighestEpisode());
        assertEquals("WATCHING", savedRef.get().getWatchStatus());

        // Catching up to final episode S02E02 advances and marks COMPLETED
        MutationResult catchUpFinale = service.catchUpSeriesProgressMonotonic(1L, 7L, 2, 2);
        assertTrue(catchUpFinale.success());
        assertEquals(2, savedRef.get().getHighestSeason());
        assertEquals(2, savedRef.get().getHighestEpisode());
        assertEquals("COMPLETED", savedRef.get().getWatchStatus());
    }

    @Test
    void enforcesMovieEndingGateForUnreviewedViewersAndAllowsConfirmedSessionPost() {
        MediaItem movie = createMedia(1L, "489999", "Searching", "MOVIE");
        AtomicReference<Boolean> reviewedRef = new AtomicReference<>(false);

        MediaItemRepository mediaRepo = new MediaItemRepository(null) {
            @Override
            public Optional<MediaItem> findById(Long id) {
                return Optional.of(movie);
            }
        };
        DiscussionRepository discRepo = new DiscussionRepository(null) {
            @Override
            public UserTitleContext findUserTitleContext(Long userId, Long mediaId) {
                boolean rev = reviewedRef.get();
                return new UserTitleContext(false, rev, rev ? 8.7 : null, rev ? LocalDate.now() : null, null);
            }

            @Override
            public List<DiscussionAuthorPost> findPostsWithAuthorsByMediaId(Long mediaId) {
                return List.of(new DiscussionAuthorPost(
                        401L, 2L, "Obdhi", "MODERATOR", 1L, 1, 1,
                        "Detective Vick staged the whole confession!", 0, false, LocalDateTime.now()));
            }

            @Override
            public Long insertPost(Long authorId, Long mediaId, int s, int e, String content) {
                assertEquals(1, s);
                assertEquals(1, e);
                return 601L;
            }
        };

        SpoilerGuardService service = new SpoilerGuardService(discRepo, mediaRepo, new EpisodeRepository(null), null);

        // Unreviewed & unconfirmed -> Ending post is locked and posting in ENDING without confirmation fails
        ThreadPageView lockedView = service.getThreadPage(4L, 1L, "ENDING", Set.of(), Set.of(), null).orElseThrow();
        assertEquals(LockState.SPOILER_LOCKED, lockedView.getDisplayedPosts().get(0).getLockState());
        assertNull(lockedView.getDisplayedPosts().get(0).getVisibleContent());

        Set<Long> sessionConfirmed = new HashSet<>();
        MutationResult blockedEndingPost = service.createPost(
                4L, 1L, "ENDING", "Crazy twist!", false, false, sessionConfirmed);
        assertFalse(blockedEndingPost.success());
        assertTrue(sessionConfirmed.isEmpty());

        // Confirming watched ending unlocks posting AND adds mediaId to sessionConfirmed
        MutationResult confirmedPost = service.createPost(
                4L, 1L, "ENDING", "Crazy twist!", false, true, sessionConfirmed);
        assertTrue(confirmedPost.success());
        assertTrue(sessionConfirmed.contains(1L));

        ThreadPageView unlockedView = service.getThreadPage(4L, 1L, "ENDING", Set.of(), sessionConfirmed, null).orElseThrow();
        assertEquals(LockState.UNLOCKED, unlockedView.getDisplayedPosts().get(0).getLockState());
        assertNotNull(unlockedView.getDisplayedPosts().get(0).getVisibleContent());
    }

    @Test
    void buildsPersonalContinueShelfAndPaginatesHubAt24Cards() {
        List<HubMediaRollup> rollups = new ArrayList<>();
        for (int i = 1; i <= 30; i++) {
            MediaItem m = createMedia((long) i, String.valueOf(1000 + i),
                    String.format("Title %02d", i), i % 2 == 0 ? "SERIES" : "MOVIE");
            boolean tracked = (i == 2 || i == 4);
            boolean reviewed = (i == 1);
            int totalPosts = i <= 26 ? i : 0;
            rollups.add(new HubMediaRollup(
                    m,
                    m.getMediaType().equals("SERIES") ? 8 : 0,
                    tracked,
                    1,
                    tracked ? 3 : 0,
                    tracked ? "WATCHING" : null,
                    tracked ? i : 0L,
                    reviewed,
                    reviewed ? 9.1 : null,
                    reviewed ? LocalDate.now() : null,
                    totalPosts,
                    1,
                    Math.max(0, totalPosts - 1),
                    totalPosts > 0 ? 1 : 0,
                    totalPosts > 0 ? 2 : 0,
                    totalPosts > 0 ? LocalDateTime.now().minusMinutes(i) : null
            ));
        }

        DiscussionRepository discRepo = new DiscussionRepository(null) {
            @Override
            public List<HubMediaRollup> findHubMediaRollups(Long userId) {
                return rollups;
            }
        };

        SpoilerGuardService service = new SpoilerGuardService(
                discRepo, new MediaItemRepository(null), new EpisodeRepository(null), null);

        HubPageView page1 = service.getHubPage(1L, null, "most_discussed", null, 1);
        assertEquals("active", page1.getActiveScope());
        assertEquals(3, page1.getContinueDiscussingShelf().size());
        assertEquals(26, page1.getTotalActiveThreads());
        assertEquals(24, page1.getCatalogCards().size());
        assertEquals(2, page1.getTotalPages());

        HubPageView page2 = service.getHubPage(1L, "active", "most_discussed", null, 9);
        assertEquals(2, page2.getCurrentPage(), "Clamps out-of-range page");
        assertEquals(2, page2.getCatalogCards().size());
    }

    @Test
    void controllerPeekUnpeekAndDraftPreservationWorkWithoutMutatingProgress() {
        MediaItem series = createMedia(7L, "78191", "You", "SERIES");
        User viewer = new User();
        viewer.setId(1L);
        viewer.setEmail("ayman@cinecircle.com");
        viewer.setName("Hossain Ayman");
        viewer.setRole("ADMIN");

        MediaItemRepository mediaRepo = new MediaItemRepository(null) {
            @Override
            public Optional<MediaItem> findById(Long id) {
                return Long.valueOf(7L).equals(id) ? Optional.of(series) : Optional.empty();
            }
        };
        EpisodeRepository epRepo = new EpisodeRepository(null) {
            @Override
            public List<Episode> findEpisodesBySeriesId(Long seriesMediaId) {
                return List.of(
                        new Episode(1L, 7L, 1, 1, "Pilot", 45),
                        new Episode(2L, 7L, 1, 4, "The Captain", 45)
                );
            }
        };
        DiscussionRepository discRepo = new DiscussionRepository(null) {
            @Override
            public UserTitleContext findUserTitleContext(Long userId, Long mediaId) {
                return new UserTitleContext(true, false, null, null, createProgress(1L, 7L, 1, 1, "WATCHING"));
            }

            @Override
            public List<DiscussionAuthorPost> findPostsWithAuthorsByMediaId(Long mediaId) {
                return List.of(new DiscussionAuthorPost(
                        77L, 2L, "Suhaila Obdhi", "MODERATOR", 7L, 1, 4,
                        "Secret Episode 4 spoiler text", 0, false, LocalDateTime.now()));
            }
        };
        UserRepository userRepo = new UserRepository(null) {
            @Override
            public Optional<User> findByEmail(String email) {
                return Optional.of(viewer);
            }
        };

        SpoilerGuardService guardService = new SpoilerGuardService(discRepo, mediaRepo, epRepo, null);
        DiscussionController controller = new DiscussionController(
                guardService, new EpisodeService(epRepo, null), null, mediaRepo, userRepo);

        MockHttpSession session = new MockHttpSession();
        java.security.Principal principal = () -> "ayman@cinecircle.com";

        // 1. Default load masks locked post
        ExtendedModelMap model1 = new ExtendedModelMap();
        assertEquals("discussions/thread",
                controller.thread(7L, "S01E04", null, principal, session, model1, new RedirectAttributesModelMap()));
        ThreadPageView initialThread = (ThreadPageView) model1.get("thread");
        assertNull(initialThread.getDisplayedPosts().get(0).getVisibleContent());

        // 2. Peek reveals only post 77 in session
        String peekRedirect = controller.peekPost(7L, 77L, "S01E04", principal, session, new RedirectAttributesModelMap());
        assertEquals("redirect:/discussions/media/7?room=S01E04#post-77", peekRedirect);

        ExtendedModelMap model2 = new ExtendedModelMap();
        controller.thread(7L, "S01E04", null, principal, session, model2, new RedirectAttributesModelMap());
        ThreadPageView peekedThread = (ThreadPageView) model2.get("thread");
        assertEquals(LockState.PEEKED, peekedThread.getDisplayedPosts().get(0).getLockState());
        assertEquals("Secret Episode 4 spoiler text", peekedThread.getDisplayedPosts().get(0).getVisibleContent());

        // 3. Unpeek hides it again
        controller.unpeekPost(7L, 77L, "S01E04", principal, session);
        ExtendedModelMap model3 = new ExtendedModelMap();
        controller.thread(7L, "S01E04", null, principal, session, model3, new RedirectAttributesModelMap());
        ThreadPageView unpeekedThread = (ThreadPageView) model3.get("thread");
        assertNull(unpeekedThread.getDisplayedPosts().get(0).getVisibleContent());

        // 4. Blank post validation preserves draft metadata on redirect
        RedirectAttributesModelMap flash = new RedirectAttributesModelMap();
        String errRedirect = controller.createPost(7L, "S01E01", "   ", true, false, "S01E01", principal, session, flash);
        assertEquals("redirect:/discussions/media/7?room=S01E01#f16-composer", errRedirect);
        assertTrue(flash.getFlashAttributes().containsKey("errorMessage"));
    }

    @Test
    void thymeleafTemplatesRenderHubAndThreadWithZeroDomSpoilerLeak() {
        ClassLoaderTemplateResolver resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("templates/");
        resolver.setSuffix(".html");
        resolver.setCharacterEncoding("UTF-8");

        SpringTemplateEngine engine = new SpringTemplateEngine();
        engine.setTemplateResolver(resolver);
        engine.addDialect(new SpringSecurityDialect());

        MockServletContext servletContext = new MockServletContext();
        JakartaServletWebApplication webApp = JakartaServletWebApplication.buildApplication(servletContext);

        MediaItem series = createMedia(7L, "78191", "You", "SERIES");
        List<HubMediaRollup> rollups = List.of(new HubMediaRollup(
                series, 8, true, 1, 2, "WATCHING", 1L, false, null, null,
                2, 1, 1, 1, 2, LocalDateTime.now().minusMinutes(10)
        ));

        MediaItemRepository mediaRepo = new MediaItemRepository(null) {
            @Override
            public Optional<MediaItem> findById(Long id) {
                return Optional.of(series);
            }
        };
        EpisodeRepository epRepo = new EpisodeRepository(null) {
            @Override
            public List<Episode> findEpisodesBySeriesId(Long seriesMediaId) {
                return List.of(
                        new Episode(1L, 7L, 1, 1, "Pilot", 48),
                        new Episode(2L, 7L, 1, 2, "The Last Nice Guy", 45),
                        new Episode(3L, 7L, 1, 4, "The Captain", 45)
                );
            }
        };
        DiscussionRepository discRepo = new DiscussionRepository(null) {
            @Override
            public List<HubMediaRollup> findHubMediaRollups(Long userId) {
                return rollups;
            }

            @Override
            public UserTitleContext findUserTitleContext(Long userId, Long mediaId) {
                return new UserTitleContext(false, false, null, null, createProgress(1L, 7L, 1, 2, "WATCHING"));
            }

            @Override
            public List<DiscussionAuthorPost> findPostsWithAuthorsByMediaId(Long mediaId) {
                return List.of(
                        new DiscussionAuthorPost(11L, 2L, "Suhaila Obdhi", "MODERATOR", 7L, 1, 2,
                                "VISIBLE_SAFE_EP2_COMMENT", 0, false, LocalDateTime.now().minusHours(2)),
                        new DiscussionAuthorPost(12L, 3L, "Noshin Noor", "HOST", 7L, 1, 4,
                                "SECRET_EPISODE_4_TWIST_DO_NOT_LEAK", 0, false, LocalDateTime.now().minusHours(1))
                );
            }
        };

        SpoilerGuardService service = new SpoilerGuardService(discRepo, mediaRepo, epRepo, null);

        WebContext hubCtx = new WebContext(webApp.buildExchange(
                new MockHttpServletRequest(servletContext), new MockHttpServletResponse()));
        hubCtx.setVariable("hub", service.getHubPage(1L, null, "recent", null, 1));
        String hubHtml = engine.process("discussions/hub", hubCtx);
        assertTrue(hubHtml.contains("Continue Discussing"));
        assertTrue(hubHtml.contains("At S01E02"));

        WebContext threadCtx = new WebContext(webApp.buildExchange(
                new MockHttpServletRequest(servletContext), new MockHttpServletResponse()));
        threadCtx.setVariable("thread", service.getThreadPage(1L, 7L, "SAFE", Set.of(), Set.of(), null).orElseThrow());
        String threadHtml = engine.process("discussions/thread", threadCtx);
        assertTrue(threadHtml.contains("VISIBLE_SAFE_EP2_COMMENT"));
        assertTrue(threadHtml.contains("f16-lock-shield"));
        assertFalse(threadHtml.contains("SECRET_EPISODE_4_TWIST_DO_NOT_LEAK"),
                "Rendered HTML MUST NOT leak locked spoiler text");

        EpisodeService epService = new EpisodeService(new EpisodeRepository(null) {
            @Override
            public Optional<MediaItem> findSeriesById(Long seriesMediaId) {
                return Optional.of(series);
            }

            @Override
            public List<Episode> findEpisodesBySeriesId(Long seriesMediaId) {
                return epRepo.findEpisodesBySeriesId(seriesMediaId);
            }

            @Override
            public Optional<EpisodeProgress> findProgressByUserAndSeries(Long userId, Long seriesMediaId) {
                return Optional.of(createProgress(1L, 7L, 1, 2, "WATCHING"));
            }
        }, new EpisodeTmdbSyncService(null) {
            @Override
            public boolean hasValidTmdbId(MediaItem s) {
                return true;
            }
        });
        WebContext trackerCtx = new WebContext(webApp.buildExchange(
                new MockHttpServletRequest(servletContext), new MockHttpServletResponse()));
        trackerCtx.setVariable("detail", epService.getSeriesDetail(1L, 7L).orElseThrow());
        String trackerHtml = engine.process("episodes/tracker", trackerCtx);
        assertTrue(trackerHtml.contains("Discuss Episodes"));
        assertTrue(trackerHtml.contains("/discussions/media/7"));
    }

    @Test
    void searchesHubByDirectorCastAndLanguageAndHydratesThreadBackdropFromContext() {
        MediaItem parasite = createMedia(30L, "496243", "Parasite", "MOVIE");
        parasite.setDirector("Bong Joon-ho");
        parasite.setTopCast("Song Kang-ho, Lee Sun-kyun");
        parasite.setOriginalLanguage("ko");

        MediaItem aynabaji = createMedia(31L, "420622", "Aynabaji", "MOVIE");
        aynabaji.setDirector("Amitabh Reza Chowdhury");
        aynabaji.setTopCast("Chanchal Chowdhury, Masuma Rahman Nabila");
        aynabaji.setOriginalLanguage("bn");

        List<HubMediaRollup> rollups = List.of(
                new HubMediaRollup(parasite, 0, false, 1, 0, null, 0L, false, null, null, 2, 1, 1, 1, 2, LocalDateTime.now()),
                new HubMediaRollup(aynabaji, 0, false, 1, 0, null, 0L, false, null, null, 1, 1, 1, 0, 1, LocalDateTime.now())
        );

        MediaItem legacyMediaFromLockedRepo = createMedia(30L, "496243", "Parasite", "MOVIE");
        // Simulate locked MediaItemRepository returning null enriched columns
        MediaItemRepository mediaRepo = new MediaItemRepository(null) {
            @Override
            public Optional<MediaItem> findById(Long id) {
                return Optional.of(legacyMediaFromLockedRepo);
            }
        };
        DiscussionRepository discRepo = new DiscussionRepository(null) {
            @Override
            public List<HubMediaRollup> findHubMediaRollups(Long userId) {
                return rollups;
            }

            @Override
            public UserTitleContext findUserTitleContext(Long userId, Long mediaId) {
                return new UserTitleContext(false, false, null, null, null,
                        "/parasite-backdrop.jpg", "Bong Joon-ho", "ko", "Song Kang-ho");
            }

            @Override
            public List<DiscussionAuthorPost> findPostsWithAuthorsByMediaId(Long mediaId) {
                return List.of();
            }
        };

        SpoilerGuardService service = new SpoilerGuardService(discRepo, mediaRepo, new EpisodeRepository(null), null);

        HubPageView byDirector = service.getHubPage(1L, "all", "recent", "bong joon-ho", 1);
        assertEquals(1, byDirector.getCatalogCards().size());
        assertEquals("Parasite", byDirector.getCatalogCards().get(0).getMedia().getTitle());

        HubPageView byCast = service.getHubPage(1L, "all", "recent", "chanchal chowdhury", 1);
        assertEquals(1, byCast.getCatalogCards().size());
        assertEquals("Aynabaji", byCast.getCatalogCards().get(0).getMedia().getTitle());

        HubPageView byLanguageName = service.getHubPage(1L, "all", "recent", "korean", 1);
        assertEquals(1, byLanguageName.getCatalogCards().size());
        assertEquals("Parasite", byLanguageName.getCatalogCards().get(0).getMedia().getTitle());

        HubPageView byBengaliAlias = service.getHubPage(1L, "all", "recent", "bengali", 1);
        assertEquals(1, byBengaliAlias.getCatalogCards().size());
        assertEquals("Aynabaji", byBengaliAlias.getCatalogCards().get(0).getMedia().getTitle());

        ThreadPageView thread = service.getThreadPage(1L, 30L, "SAFE", Set.of(), Set.of(), null).orElseThrow();
        assertEquals("https://image.tmdb.org/t/p/w1280/parasite-backdrop.jpg", thread.getResolvedBackdropUrl());
        assertEquals("Korean", thread.getLanguageLabel());
        assertEquals("Bong Joon-ho", thread.getMedia().getDirector());
    }

    private static SpoilerGuardService createBareService() {
        return new SpoilerGuardService(
                new DiscussionRepository(null),
                new MediaItemRepository(null),
                new EpisodeRepository(null),
                null
        );
    }

    private static MediaItem createMedia(Long id, String tmdbId, String title, String type) {
        MediaItem m = new MediaItem();
        m.setId(id);
        m.setTmdbId(tmdbId);
        m.setTitle(title);
        m.setMediaType(type);
        m.setGenre("Thriller");
        m.setReleaseYear(2020);
        m.setRuntimeMinutes(type.equals("SERIES") ? 45 : 115);
        m.setVibeTags("Fast-Paced Thriller,Smart Plot");
        return m;
    }

    private static EpisodeProgress createProgress(Long userId, Long seriesId, int season, int ep, String status) {
        EpisodeProgress p = new EpisodeProgress();
        p.setUserId(userId);
        p.setSeriesMediaId(seriesId);
        p.setHighestSeason(season);
        p.setHighestEpisode(ep);
        p.setWatchStatus(status);
        return p;
    }
}
