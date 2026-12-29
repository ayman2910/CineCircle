package com.cinecircle;

import com.cinecircle.model.MediaReviewSummary;
import com.cinecircle.model.ModerationViewModels.*;
import com.cinecircle.model.Review;
import com.cinecircle.model.ReviewForm;
import com.cinecircle.model.User;
import com.cinecircle.repository.ReviewRepository;
import com.cinecircle.repository.SpoilerReportRepository;
import com.cinecircle.service.ReviewService;
import com.cinecircle.service.SpoilerModerationService;
import com.cinecircle.service.TmdbService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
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
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class SpoilerModerationServiceTest {

    private static final Clock FIXED_CLOCK =
            Clock.fixed(Instant.parse("2026-12-14T00:00:00Z"), ZoneOffset.UTC);
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 14);

    @Test
    void trustTiersAndWeightsMatchExactBoundaries() {
        SpoilerModerationService service = new SpoilerModerationService(mock(SpoilerReportRepository.class), null, FIXED_CLOCK);

        assertEquals(TrustTier.SENTINEL, service.resolveTrustTier(150));
        assertEquals(2.0, service.resolveReportWeight(115));

        assertEquals(TrustTier.TRUSTED, service.resolveTrustTier(114));
        assertEquals(1.0, service.resolveReportWeight(70));

        assertEquals(TrustTier.WATCH, service.resolveTrustTier(69));
        assertEquals(0.5, service.resolveReportWeight(40));

        assertEquals(TrustTier.PROBATION, service.resolveTrustTier(39));
        assertEquals(0.0, service.resolveReportWeight(0));
    }

    @Test
    void highAlertDetectsRecentMoviesMultiYearAiringSeriesAndManualPins() {
        SpoilerModerationService service = new SpoilerModerationService(mock(SpoilerReportRepository.class), null, FIXED_CLOCK);

        // Movie released 25 days ago -> High Alert
        SpoilerMediaMeta newMovie = media(1L, "New Thriller", "MOVIE", 2026, TODAY.minusDays(25), null, null, HighAlertMode.AUTO, null);
        assertTrue(service.isHighAlertTitle(newMovie, TODAY));

        // 2020 Series whose latest episode aired 10 days ago -> High Alert despite old release_year!
        SpoilerMediaMeta returningOldStart = media(2L, "Jujutsu Kaisen", "SERIES", 2020,
                LocalDate.of(2020, 10, 3), TODAY.minusDays(10), "Returning Series", HighAlertMode.AUTO, null);
        assertTrue(service.isHighAlertTitle(returningOldStart, TODAY));

        // Old ended movie -> standard threshold (3.0)
        SpoilerMediaMeta classic = media(3L, "Searching", "MOVIE", 2018, LocalDate.of(2018, 8, 24), null, null, HighAlertMode.AUTO, null);
        assertFalse(service.isHighAlertTitle(classic, TODAY));
        assertEquals(3.0, service.computeQuarantineThreshold(classic, RiskAssessment.CLEAR, TODAY));

        // Manual FORCE_HIGH pin overrides old release date; expired pin turns off
        SpoilerMediaMeta pinned = media(4L, "Drishyam", "MOVIE", 2015, LocalDate.of(2015, 7, 31), null, null, HighAlertMode.FORCE_HIGH, TODAY.plusDays(7));
        assertTrue(service.isHighAlertTitle(pinned, TODAY));
        assertEquals(2.0, service.computeQuarantineThreshold(pinned, RiskAssessment.CLEAR, TODAY));
        assertEquals(1.0, service.computeQuarantineThreshold(pinned, new RiskAssessment(75, RiskLevel.HIGH, List.of("Twist")), TODAY));

        SpoilerMediaMeta expiredPin = media(5L, "Old Pin", "MOVIE", 2015, LocalDate.of(2015, 7, 31), null, null, HighAlertMode.FORCE_HIGH, TODAY.minusDays(1));
        assertFalse(service.isHighAlertTitle(expiredPin, TODAY));
    }

    @Test
    void riskRadarDetectsCharactersTwistsForwardEpisodesAndSkipsProtectedPosts() {
        SpoilerModerationService service = new SpoilerModerationService(mock(SpoilerReportRepository.class), null, FIXED_CLOCK);

        SpoilerMediaMeta searching = new SpoilerMediaMeta(
                1L, "Searching", "MOVIE", 2018, LocalDate.of(2018, 8, 24), null,
                "David Kim, Margot Kim, Rosemary Vick", "plot twist, disappearance",
                null, HighAlertMode.AUTO, null, null, 40.0);

        RiskAssessment high = service.assessSpoilerRisk(
                searching, "Rosemary Vick turns out to be behind Margot's disappearance in the final scene!", false, 0, 0);
        assertEquals(RiskLevel.HIGH, high.level());
        assertTrue(high.score() >= 60);
        assertFalse(high.matchedClues().isEmpty());

        // Already spoiler-tagged -> CLEAR
        assertEquals(RiskLevel.NONE, service.assessSpoilerRisk(
                searching, "Rosemary Vick turns out to be behind it!", true, 1, 1).level());

        // TV forward-episode mention inside S01E02 room -> HIGH
        SpoilerMediaMeta series = new SpoilerMediaMeta(
                7L, "You", "SERIES", 2018, LocalDate.of(2018, 9, 9), null,
                "Joe Goldberg, Guinevere Beck", "stalker",
                "Ended", HighAlertMode.AUTO, null, null, 55.0);
        RiskAssessment forward = service.assessSpoilerRisk(
                series, "Wait until you see S01E08!", false, 1, 2);
        assertEquals(RiskLevel.HIGH, forward.level());
        assertTrue(forward.matchedClues().stream().anyMatch(c -> c.contains("S01E08")));
    }

    @Test
    void prePostEvaluationPreShieldsProbationWatchAndNudgesTrustedHighRisk() {
        SpoilerModerationService service = new SpoilerModerationService(mock(SpoilerReportRepository.class), null, FIXED_CLOCK);
        SpoilerMediaMeta movie = new SpoilerMediaMeta(
                1L, "Searching", "MOVIE", 2018, LocalDate.of(2018, 8, 24), null,
                "Margot Kim, Rosemary Vick", "plot twist", null, HighAlertMode.AUTO, null, null, 30.0);

        User probation = user(4L, "Probation User", "VIEWER", 35);
        PrePostEvaluation probEval = service.evaluatePrePostSubmission(
                probation, movie, "Nice cinematography!", false, 0, 0, false);
        assertTrue(probEval.autoPreShield());
        assertFalse(probEval.requiresConfirmation());

        // Probation user posting INSIDE a spoiler-tagged room stays completely open
        PrePostEvaluation probTagged = service.evaluatePrePostSubmission(
                probation, movie, "Big twist discussion!", true, 1, 1, false);
        assertFalse(probTagged.autoPreShield());

        User watchUser = user(5L, "Watch User", "VIEWER", 55);
        PrePostEvaluation watchHigh = service.evaluatePrePostSubmission(
                watchUser, movie, "Rosemary Vick turns out to be behind it all!", false, 0, 0, false);
        assertTrue(watchHigh.autoPreShield());

        User trusted = user(3L, "Noshin", "HOST", 100);
        PrePostEvaluation trustedHigh = service.evaluatePrePostSubmission(
                trusted, movie, "Rosemary Vick turns out to be behind it!", false, 0, 0, false);
        assertTrue(trustedHigh.requiresConfirmation());
        assertFalse(trustedHigh.autoPreShield());

        PrePostEvaluation trustedAck = service.evaluatePrePostSubmission(
                trusted, movie, "Rosemary Vick turns out to be behind it!", false, 0, 0, true);
        assertFalse(trustedAck.requiresConfirmation());
    }

    @Test
    void submitSpoilerReportRejectsSelfReportAndPassesExactWeightAndThreshold() {
        SpoilerReportRepository repo = mock(SpoilerReportRepository.class);
        SpoilerModerationService service = new SpoilerModerationService(repo, null, FIXED_CLOCK);

        SpoilerMediaMeta highAlertSeries = media(7L, "You", "SERIES", 2026, TODAY.minusDays(15), TODAY.minusDays(5),
                "Returning Series", HighAlertMode.AUTO, null);
        TargetSnapshot snap = new TargetSnapshot(
                TargetType.DISCUSSION_POST, 10L, 4L, "Amir", 100, 7L, null, 0, 0, false,
                "Harmless comment?", null, 0, 0.0, false, ModerationStatus.CLEAN, LocalDateTime.now(), highAlertSeries);
        when(repo.findTargetSnapshot(TargetType.DISCUSSION_POST, 10L)).thenReturn(Optional.of(snap));

        // 1. Self-report blocked immediately
        User author = user(4L, "Amir", "VIEWER", 100);
        ActionOutcome selfRes = service.submitSpoilerReport(author, TargetType.DISCUSSION_POST, 10L, ReasonCategory.ENDING_TWIST, "S01E08");
        assertFalse(selfRes.success());
        verify(repo, never()).recordReportAtomically(any(), anyLong(), anyLong(), any(), any(), any(), anyDouble(), anyDouble(), anyInt(), any());

        // 2. Sentinel (2.0x) on High-Alert title (threshold 2.0) auto-quarantines on single report
        User sentinel = user(2L, "Obdhi", "MODERATOR", 120);
        when(repo.recordReportAtomically(eq(TargetType.DISCUSSION_POST), eq(10L), eq(2L),
                eq(ReasonCategory.WRONG_CHECKPOINT), eq(1), eq(8), eq(2.0), eq(2.0), anyInt(), any()))
                .thenReturn(new ReportWriteResult(true, null, 55L, 1, 2.0, true));

        ActionOutcome sentinelRes = service.submitSpoilerReport(sentinel, TargetType.DISCUSSION_POST, 10L, ReasonCategory.WRONG_CHECKPOINT, "S01E08");
        assertTrue(sentinelRes.success());
        assertTrue(sentinelRes.autoQuarantined());

        // 3. Probation reporter sends 0.0 weight (queued for mod review, cannot auto-quarantine)
        User probation = user(9L, "LowTrust", "VIEWER", 25);
        when(repo.recordReportAtomically(eq(TargetType.DISCUSSION_POST), eq(10L), eq(9L),
                eq(ReasonCategory.ENDING_TWIST), isNull(), isNull(), eq(0.0), eq(2.0), anyInt(), any()))
                .thenReturn(new ReportWriteResult(true, null, 56L, 2, 0.0, false));

        ActionOutcome probRes = service.submitSpoilerReport(probation, TargetType.DISCUSSION_POST, 10L, ReasonCategory.ENDING_TWIST, null);
        assertTrue(probRes.success());
        assertFalse(probRes.autoQuarantined());
    }

    @Test
    void authorQuickFixRequiresForwardUpgradeAndAppliesZeroAuthorPenaltyPlusTwoReporter() {
        SpoilerReportRepository repo = mock(SpoilerReportRepository.class);
        SpoilerModerationService service = new SpoilerModerationService(repo, null, FIXED_CLOCK);

        SpoilerMediaMeta series = media(7L, "You", "SERIES", 2018, LocalDate.of(2018, 9, 9), null, "Ended", HighAlertMode.AUTO, null);
        TargetSnapshot snap = new TargetSnapshot(
                TargetType.DISCUSSION_POST, 15L, 4L, "Amir", 100, 7L, null, 1, 2, false,
                "Season finale spoiler!", null, 2, 2.0, true, ModerationStatus.QUARANTINED, LocalDateTime.now(), series);
        when(repo.findTargetSnapshot(TargetType.DISCUSSION_POST, 15L)).thenReturn(Optional.of(snap));
        when(repo.findPendingReportersForTarget(TargetType.DISCUSSION_POST, 15L)).thenReturn(List.of(
                new PendingReporterRow(1L, 3L, "Noshin", 100, ReasonCategory.WRONG_CHECKPOINT, 1, 8, 1.0, LocalDateTime.now()),
                new PendingReporterRow(2L, 9L, "Probation", 20, ReasonCategory.WRONG_CHECKPOINT, 1, 8, 0.0, LocalDateTime.now())
        ));

        User amir = user(4L, "Amir", "VIEWER", 100);

        // Reject staying at S01E02 or moving backward to S00E00
        assertFalse(service.authorQuickFix(amir, TargetType.DISCUSSION_POST, 15L, "S01E02").success());
        assertFalse(service.authorQuickFix(amir, TargetType.DISCUSSION_POST, 15L, "S00E00").success());

        // Forward move to S01E08 succeeds with 0 author penalty and +2 ONLY to weight > 0 reporter
        ActionOutcome ok = service.authorQuickFix(amir, TargetType.DISCUSSION_POST, 15L, "S01E08");
        assertTrue(ok.success());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<TrustDeltaCommand>> deltasCaptor = ArgumentCaptor.forClass(List.class);
        verify(repo).applyAuthorQuickFix(eq(TargetType.DISCUSSION_POST), eq(15L), eq(4L), eq(1), eq(8), deltasCaptor.capture());
        List<TrustDeltaCommand> deltas = deltasCaptor.getValue();
        assertEquals(2, deltas.size());
        assertEquals(0, deltas.get(0).delta());
        assertEquals(4L, deltas.get(0).userId());
        assertEquals(2, deltas.get(1).delta());
        assertEquals(3L, deltas.get(1).userId());
    }

    @Test
    void moderatorVerdictsApplyExactDeltasAndDismissAbusivePenalizesReporterOnly() {
        SpoilerReportRepository repo = mock(SpoilerReportRepository.class);
        SpoilerModerationService service = new SpoilerModerationService(repo, null, FIXED_CLOCK);

        SpoilerMediaMeta movie = media(1L, "Searching", "MOVIE", 2018, LocalDate.of(2018, 8, 24), null, null, HighAlertMode.AUTO, null);
        TargetSnapshot reviewSnap = new TargetSnapshot(
                TargetType.MEDIA_REVIEW, 22L, 4L, "Amir", 100, 1L, null, 0, 0, false,
                "Detective Vick staged it!", null, 1, 2.0, true, ModerationStatus.QUARANTINED, LocalDateTime.now(), movie);
        when(repo.findTargetSnapshot(TargetType.MEDIA_REVIEW, 22L)).thenReturn(Optional.of(reviewSnap));
        when(repo.findPendingReportersForTarget(TargetType.MEDIA_REVIEW, 22L)).thenReturn(List.of(
                new PendingReporterRow(11L, 3L, "Noshin", 100, ReasonCategory.ENDING_TWIST, null, null, 1.0, LocalDateTime.now())
        ));

        User mod = user(2L, "Obdhi", "MODERATOR", 100);
        User viewer = user(4L, "Amir", "VIEWER", 100);

        // Non-mod blocked
        assertFalse(service.resolveModerationCase(viewer, TargetType.MEDIA_REVIEW, 22L, ResolutionAction.MOD_REMOVED, null).success());

        // MOD_REMOVED on review -> -20 author, +3 reporter (preserving numeric rating in repo)
        assertTrue(service.resolveModerationCase(mod, TargetType.MEDIA_REVIEW, 22L, ResolutionAction.MOD_REMOVED, null).success());
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<TrustDeltaCommand>> removeCaptor = ArgumentCaptor.forClass(List.class);
        verify(repo).applyModeratorVerdict(eq(TargetType.MEDIA_REVIEW), eq(22L), eq(2L),
                eq(ResolutionAction.MOD_REMOVED), isNull(), isNull(), removeCaptor.capture());
        assertEquals(-20, removeCaptor.getValue().get(0).delta());
        assertEquals(3, removeCaptor.getValue().get(1).delta());

        // MOD_DISMISSED_ABUSIVE -> -5 reporter, 0 author
        assertTrue(service.resolveModerationCase(mod, TargetType.MEDIA_REVIEW, 22L, ResolutionAction.MOD_DISMISSED_ABUSIVE, null).success());
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<TrustDeltaCommand>> abusiveCaptor = ArgumentCaptor.forClass(List.class);
        verify(repo).applyModeratorVerdict(eq(TargetType.MEDIA_REVIEW), eq(22L), eq(2L),
                eq(ResolutionAction.MOD_DISMISSED_ABUSIVE), isNull(), isNull(), abusiveCaptor.capture());
        assertEquals(1, abusiveCaptor.getValue().size());
        assertEquals(3L, abusiveCaptor.getValue().get(0).userId());
        assertEquals(-5, abusiveCaptor.getValue().get(0).delta());
    }

    @Test
    void tmdbStaticExtractorsParseCharactersKeywordsCertificationAndDatesCleanly() {
        Map<String, Object> movieJson = Map.of(
                "release_date", "2026-11-20",
                "credits", Map.of("cast", List.of(
                        Map.of("name", "John Cho", "character", "David Kim"),
                        Map.of("name", "Debra Messing", "character", "Detective Rosemary Vick (uncredited)"),
                        Map.of("name", "Michelle La", "character", "Margot Kim / Young Margot")
                )),
                "keywords", Map.of("keywords", List.of(
                        Map.of("name", "Plot Twist"),
                        Map.of("name", "Disappearance")
                )),
                "release_dates", Map.of("results", List.of(
                        Map.of("iso_3166_1", "US", "release_dates", List.of(Map.of("certification", "PG-13")))
                )),
                "videos", Map.of("results", List.of(
                        Map.of("site", "YouTube", "type", "Trailer", "official", true, "key", "3Ro9ebQxEOY")
                ))
        );

        assertEquals(LocalDate.of(2026, 11, 20), TmdbService.extractLocalDate(movieJson.get("release_date")));
        String chars = TmdbService.extractTopCharacters(movieJson);
        assertNotNull(chars);
        assertTrue(chars.contains("David Kim"));
        assertTrue(chars.contains("Detective Rosemary Vick"));
        assertFalse(chars.contains("uncredited"));
        assertEquals("John Cho, Debra Messing, Michelle La", TmdbService.extractTopCast(movieJson));
        assertEquals("plot twist, disappearance", TmdbService.extractKeywords(movieJson, false));
        assertEquals("PG-13", TmdbService.extractCertification(movieJson, false));
        assertEquals("3Ro9ebQxEOY", TmdbService.extractOfficialTrailerKey(movieJson));
    }

    @Test
    void reviewSpoilerShieldStripsProseOnServerPreservesNumericScoreAndRendersCleanTemplates() throws Exception {
        Review spoilerReview = new Review();
        spoilerReview.setId(501L);
        spoilerReview.setUserId(3L);
        spoilerReview.setMediaId(1L);
        spoilerReview.setAuthorName("Noshin Noor");
        spoilerReview.setStoryScore(9);
        spoilerReview.setActingScore(9);
        spoilerReview.setVisualsScore(8);
        spoilerReview.setMusicScore(8);
        spoilerReview.setRewatchScore(9);
        spoilerReview.setOverallScore(8.65);
        spoilerReview.setContainsSpoilers(true);
        spoilerReview.setReviewText("SECRET_REVIEW_ENDING_DO_NOT_LEAK");
        spoilerReview.setWatchedDate(TODAY);

        Review redactedReview = new Review();
        redactedReview.setId(502L);
        redactedReview.setUserId(4L);
        redactedReview.setMediaId(1L);
        redactedReview.setAuthorName("Amir");
        redactedReview.setStoryScore(8);
        redactedReview.setActingScore(8);
        redactedReview.setVisualsScore(8);
        redactedReview.setMusicScore(8);
        redactedReview.setRewatchScore(8);
        redactedReview.setOverallScore(8.00);
        redactedReview.setModerationStatus("MOD_REDACTED");
        redactedReview.setReviewText(null);
        redactedReview.setWatchedDate(TODAY);

        ReviewService reviewService = new ReviewService(null);
        // Unwatched viewer (userId = 99)
        List<Review> list = List.of(spoilerReview, redactedReview);
        reviewService.applyViewerSpoilerShield(list, 99L, false, java.util.Set.of(), 1L);

        assertEquals("SPOILER_SHIELDED", spoilerReview.getSpoilerMaskState());
        assertNull(spoilerReview.getVisibleReviewText(), "Spoiler-tagged review MUST strip prose for unwatched viewer");
        assertEquals(8.65, spoilerReview.getOverallScore(), 0.001, "Numeric rating must remain visible");
        assertEquals("MOD_REDACTED", redactedReview.getSpoilerMaskState());
        assertEquals(8.00, redactedReview.getOverallScore(), 0.001, "Redacted review keeps watch-log score intact");

        // Verify reviews/detail.html renders server-stripped visibleReviewText (never raw reviewText)
        String detailTemplate = java.nio.file.Files.readString(
                java.nio.file.Path.of("src/main/resources/templates/reviews/detail.html"));
        assertTrue(detailTemplate.contains("r.visibleReviewText"));
        assertFalse(detailTemplate.contains("th:text=\"${r.reviewText}\""));

        // Render moderation/shield.html and moderation/dashboard.html via Thymeleaf
        ClassLoaderTemplateResolver resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("templates/");
        resolver.setSuffix(".html");
        resolver.setCharacterEncoding("UTF-8");
        SpringTemplateEngine engine = new SpringTemplateEngine();
        engine.setTemplateResolver(resolver);
        engine.addDialect(new SpringSecurityDialect());

        MockServletContext sc = new MockServletContext();
        JakartaServletWebApplication app = JakartaServletWebApplication.buildApplication(sc);

        ShieldHubPageView hubView = new ShieldHubPageView(
                new TrustStandingView(100, TrustTier.TRUSTED, 67, 15, "Sentinel (2.0x)", 2),
                List.of(), List.of(), List.of(), List.of(), "reports", true, 1);
        WebContext shieldCtx = new WebContext(app.buildExchange(new MockHttpServletRequest(sc), new MockHttpServletResponse()));
        shieldCtx.setVariable("currentUser", user(2L, "Obdhi", "MODERATOR", 100));
        shieldCtx.setVariable("hub", hubView);
        String shieldHtml = engine.process("moderation/shield", shieldCtx);
        assertTrue(shieldHtml.contains("Spoiler Shield &amp; Trust"));
        assertTrue(shieldHtml.contains("Moderation Triage (1)"));

        ModeratorDeskPageView deskView = new ModeratorDeskPageView(
                "triage", "ALL", "", 1, 1, 0, 1, List.of(), List.of(), List.of());
        WebContext modCtx = new WebContext(app.buildExchange(new MockHttpServletRequest(sc), new MockHttpServletResponse()));
        modCtx.setVariable("currentUser", user(2L, "Obdhi", "MODERATOR", 100));
        modCtx.setVariable("desk", deskView);
        String modHtml = engine.process("moderation/dashboard", modCtx);
        assertTrue(modHtml.contains("Moderation Triage"));
    }

    private static SpoilerMediaMeta media(long id, String title, String type, Integer year,
                                          LocalDate relDate, LocalDate lastAir, String status,
                                          HighAlertMode mode, LocalDate until) {
        return new SpoilerMediaMeta(id, title, type, year, relDate, lastAir, null, null, status, mode, until, null, 20.0);
    }

    private static User user(long id, String name, String role, int trust) {
        User u = new User();
        u.setId(id);
        u.setName(name);
        u.setRole(role);
        u.setTrustScore(trust);
        return u;
    }
}
