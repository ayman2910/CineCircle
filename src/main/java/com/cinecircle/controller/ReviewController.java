package com.cinecircle.controller;

import com.cinecircle.model.EpisodeReview;
import com.cinecircle.model.EpisodeReviewSummary;
import com.cinecircle.model.MediaReviewSummary;
import com.cinecircle.model.Review;
import com.cinecircle.model.ReviewForm;
import com.cinecircle.model.User;
import com.cinecircle.repository.UserRepository;
import com.cinecircle.service.EpisodeReviewService;
import com.cinecircle.service.ReviewService;
import com.cinecircle.service.ReviewService.CatalogPageResult;
import com.cinecircle.service.ReviewService.MyReviewStats;
import com.cinecircle.service.ReviewService.ReviewSaveOutcome;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.security.Principal;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Spring MVC controller for Feature F6 (5-Category Breakdown Rating &amp; Review System).
 */
@Controller
@RequestMapping("/reviews")
public class ReviewController {

    private static final String SESSION_REVEALED_REVIEWS = "cc_f17_revealed_reviews";
    private static final String SESSION_REVEALED_EP_REVIEWS = "cc_f17_revealed_ep_reviews";
    private static final int MAX_REVEALED_SESSION_IDS = 100;

    private final ReviewService reviewService;
    private final EpisodeReviewService episodeReviewService;
    private final UserRepository userRepository;

    public ReviewController(ReviewService reviewService,
                            EpisodeReviewService episodeReviewService,
                            UserRepository userRepository) {
        this.reviewService = reviewService;
        this.episodeReviewService = episodeReviewService;
        this.userRepository = userRepository;
    }

    @GetMapping({"", "/"})
    public String showReviewsHub(@RequestParam(defaultValue = "catalog") String tab,
                                 @RequestParam(required = false) String q,
                                 @RequestParam(defaultValue = "ALL") String type,
                                 @RequestParam(defaultValue = "highest") String sort,
                                 @RequestParam(defaultValue = "1") int page,
                                 Principal principal,
                                 Model model) {
        User currentUser = resolveCurrentUser(principal);
        String activeTab = "my-reviews".equalsIgnoreCase(tab != null ? tab.trim() : "")
                ? "my-reviews"
                : "catalog";
        String searchQuery = q != null ? q.trim() : "";
        String selectedType = reviewService.normalizeMediaType(type);
        String selectedSort = reviewService.normalizeSort(sort);

        if ("my-reviews".equals(activeTab)) {
            List<Review> myReviews = reviewService.getMyReviews(currentUser.getId());
            MyReviewStats myStats = reviewService.computeMyReviewStats(myReviews);
            model.addAttribute("myReviews", myReviews);
            model.addAttribute("myStats", myStats);
        } else {
            CatalogPageResult pageResult = reviewService.getHubCatalogPage(
                    currentUser.getId(),
                    searchQuery,
                    selectedType,
                    selectedSort,
                    page
            );
            model.addAttribute("catalogItems", pageResult.items());
            model.addAttribute("hubStats", pageResult.stats());
            model.addAttribute("currentPage", pageResult.currentPage());
            model.addAttribute("totalPages", pageResult.totalPages());
            model.addAttribute("showingFrom", pageResult.showingFrom());
            model.addAttribute("showingTo", pageResult.showingTo());
            model.addAttribute("hasPrevious", pageResult.hasPrevious());
            model.addAttribute("hasNext", pageResult.hasNext());
        }

        model.addAttribute("currentUser", currentUser);
        model.addAttribute("activeTab", activeTab);
        model.addAttribute("searchQuery", searchQuery);
        model.addAttribute("selectedType", selectedType);
        model.addAttribute("selectedSort", selectedSort);
        return "reviews/hub";
    }

    @GetMapping("/media/{mediaId}")
    public String showMediaReviewDetail(@PathVariable Long mediaId,
                                        @RequestParam(required = false) Long editId,
                                        Principal principal,
                                        HttpSession session,
                                        Model model,
                                        RedirectAttributes redirectAttributes) {
        User currentUser = resolveCurrentUser(principal);
        Optional<MediaReviewSummary> summaryOpt = reviewService.getMediaSummary(mediaId, currentUser.getId());
        if (summaryOpt.isEmpty()) {
            redirectAttributes.addFlashAttribute("errorMessage", "Title not found.");
            return "redirect:/reviews";
        }

        MediaReviewSummary summary = summaryOpt.get();
        List<Review> reviews = reviewService.getMediaReviews(mediaId);
        int userReviewCount = reviewService.countUserReviews(reviews, currentUser.getId());
        boolean hasExistingUserReview = userReviewCount > 0;
        ReviewForm reviewForm = model.containsAttribute("draftReviewForm")
                ? (ReviewForm) model.getAttribute("draftReviewForm")
                : reviewService.buildInitialForm(reviews, currentUser.getId(), editId);
        double previewOverallScore = reviewService.calculateWeightedScore(
                reviewForm.getStoryScore(),
                reviewForm.getActingScore(),
                reviewForm.getVisualsScore(),
                reviewForm.getMusicScore(),
                reviewForm.getRewatchScore()
        );

        boolean isSeries = episodeReviewService != null && episodeReviewService.isSeries(summary.getMediaType());
        boolean viewerWatched = reviewService.hasViewerWatchedTitle(currentUser.getId(), summary, isSeries);
        reviewService.applyViewerSpoilerShield(
                reviews, currentUser.getId(), viewerWatched, readSessionIds(session, SESSION_REVEALED_REVIEWS), mediaId);

        model.addAttribute("isSeries", isSeries);
        if (isSeries) {
            Map<Integer, List<EpisodeReviewSummary>> episodesBySeason =
                    episodeReviewService.getEpisodesGroupedBySeason(mediaId, currentUser.getId());
            model.addAttribute("episodesBySeason", episodesBySeason);
            model.addAttribute("totalEpisodeCount", episodeReviewService.countEpisodes(episodesBySeason));
            model.addAttribute("ratedEpisodeCount", episodeReviewService.countRatedEpisodesByUser(episodesBySeason));
        } else {
            model.addAttribute("episodesBySeason", Map.of());
            model.addAttribute("totalEpisodeCount", 0);
            model.addAttribute("ratedEpisodeCount", 0);
        }

        model.addAttribute("currentUser", currentUser);
        model.addAttribute("summary", summary);
        model.addAttribute("reviews", reviews);
        model.addAttribute("reviewForm", reviewForm);
        model.addAttribute("hasExistingUserReview", hasExistingUserReview);
        model.addAttribute("userReviewCount", userReviewCount);
        model.addAttribute("previewOverallScore", previewOverallScore);
        return "reviews/detail";
    }

    @PostMapping("/media/{mediaId}/reveal/{reviewId}")
    public String revealSpoilerReview(@PathVariable Long mediaId,
                                      @PathVariable Long reviewId,
                                      Principal principal,
                                      HttpSession session) {
        resolveCurrentUser(principal);
        addSessionId(session, SESSION_REVEALED_REVIEWS, reviewId);
        return "redirect:/reviews/media/" + mediaId + "#review-" + reviewId;
    }

    @PostMapping("/media/{mediaId}/sync-episodes")
    public String syncEpisodes(@PathVariable Long mediaId,
                               Principal principal,
                               RedirectAttributes redirectAttributes) {
        resolveCurrentUser(principal);
        try {
            String message = episodeReviewService.syncEpisodesIfMissing(mediaId);
            redirectAttributes.addFlashAttribute("successMessage", message);
        } catch (IllegalArgumentException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return "redirect:/reviews/media/" + mediaId + "#episodes-section";
    }

    @GetMapping("/media/{mediaId}/episodes/{episodeId}")
    public String showEpisodeReviewDetail(@PathVariable Long mediaId,
                                          @PathVariable Long episodeId,
                                          Principal principal,
                                          HttpSession session,
                                          Model model,
                                          RedirectAttributes redirectAttributes) {
        User currentUser = resolveCurrentUser(principal);
        Optional<EpisodeReviewSummary> episodeSummaryOpt =
                episodeReviewService.getEpisodeSummary(mediaId, episodeId, currentUser.getId());
        if (episodeSummaryOpt.isEmpty()) {
            redirectAttributes.addFlashAttribute("errorMessage", "Episode not found for this series.");
            return "redirect:/reviews/media/" + mediaId;
        }

        List<EpisodeReview> episodeReviews = episodeReviewService.getEpisodeReviews(episodeId);
        ReviewForm episodeReviewForm = model.containsAttribute("draftReviewForm")
                ? (ReviewForm) model.getAttribute("draftReviewForm")
                : episodeReviewService.buildInitialEpisodeForm(episodeReviews, currentUser.getId());
        double previewOverallScore = episodeReviewService.calculatePreviewScore(episodeReviewForm);
        EpisodeReviewSummary episodeSummary = episodeSummaryOpt.get();

        boolean viewerReached = episodeReviewService.hasViewerReachedEpisode(currentUser.getId(), episodeSummary);
        episodeReviewService.applyViewerEpisodeSpoilerShield(
                episodeReviews, currentUser.getId(), viewerReached,
                readSessionIds(session, SESSION_REVEALED_EP_REVIEWS), episodeId);

        model.addAttribute("currentUser", currentUser);
        model.addAttribute("episodeSummary", episodeSummary);
        model.addAttribute("episodeReviews", episodeReviews);
        model.addAttribute("episodeReviewForm", episodeReviewForm);
        model.addAttribute("hasUserEpisodeReview", episodeSummary.isRatedByUser());
        model.addAttribute("previewOverallScore", previewOverallScore);
        return "reviews/episode-detail";
    }

    @PostMapping("/media/{mediaId}/episodes/{episodeId}/reveal/{episodeReviewId}")
    public String revealEpisodeSpoilerReview(@PathVariable Long mediaId,
                                             @PathVariable Long episodeId,
                                             @PathVariable Long episodeReviewId,
                                             Principal principal,
                                             HttpSession session) {
        resolveCurrentUser(principal);
        addSessionId(session, SESSION_REVEALED_EP_REVIEWS, episodeReviewId);
        return "redirect:/reviews/media/" + mediaId + "/episodes/" + episodeId + "#ep-review-" + episodeReviewId;
    }

    @PostMapping("/media/{mediaId}/episodes/{episodeId}")
    public String submitOrUpdateEpisodeReview(@PathVariable Long mediaId,
                                              @PathVariable Long episodeId,
                                              @ModelAttribute("episodeReviewForm") ReviewForm episodeReviewForm,
                                              @RequestParam(required = false) String shieldAction,
                                              Principal principal,
                                              RedirectAttributes redirectAttributes) {
        User currentUser = resolveCurrentUser(principal);
        if ("wrap".equalsIgnoreCase(shieldAction)) {
            episodeReviewForm.setContainsSpoilers(true);
        } else if ("confirm".equalsIgnoreCase(shieldAction)) {
            episodeReviewForm.setAcknowledgeRiskWarning(true);
        }
        try {
            ReviewSaveOutcome outcome = episodeReviewService.saveOrUpdateEpisodeReviewWithShield(
                    mediaId, episodeId, currentUser, episodeReviewForm);
            if (outcome.needsRiskConfirmation()) {
                redirectAttributes.addFlashAttribute("riskNudgeMessage", outcome.message());
                redirectAttributes.addFlashAttribute("draftReviewForm", episodeReviewForm);
            } else {
                redirectAttributes.addFlashAttribute(
                        outcome.prePost() != null && outcome.prePost().autoPreShield() ? "warningMessage" : "successMessage",
                        outcome.message());
            }
        } catch (IllegalArgumentException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return "redirect:/reviews/media/" + mediaId + "/episodes/" + episodeId;
    }

    @PostMapping("/episodes/{episodeReviewId}/delete")
    public String deleteEpisodeReview(@PathVariable Long episodeReviewId,
                                      @RequestParam(required = false) Long mediaId,
                                      @RequestParam(required = false) Long episodeId,
                                      Principal principal,
                                      RedirectAttributes redirectAttributes) {
        User currentUser = resolveCurrentUser(principal);
        boolean deleted = episodeReviewService.deleteEpisodeReview(episodeReviewId, currentUser.getId());
        if (deleted) {
            redirectAttributes.addFlashAttribute("successMessage", "Episode review deleted.");
        } else {
            redirectAttributes.addFlashAttribute("errorMessage",
                    "Episode review not found or you do not have permission to delete it.");
        }

        if (mediaId != null && episodeId != null) {
            return "redirect:/reviews/media/" + mediaId + "/episodes/" + episodeId;
        }
        if (mediaId != null) {
            return "redirect:/reviews/media/" + mediaId;
        }
        return "redirect:/reviews";
    }

    @PostMapping("/media/{mediaId}")
    public String submitOrUpdateReview(@PathVariable Long mediaId,
                                       @ModelAttribute ReviewForm reviewForm,
                                       @RequestParam(required = false) String shieldAction,
                                       Principal principal,
                                       RedirectAttributes redirectAttributes) {
        User currentUser = resolveCurrentUser(principal);
        if ("wrap".equalsIgnoreCase(shieldAction)) {
            reviewForm.setContainsSpoilers(true);
        } else if ("confirm".equalsIgnoreCase(shieldAction)) {
            reviewForm.setAcknowledgeRiskWarning(true);
        }
        try {
            ReviewSaveOutcome outcome = reviewService.saveOrUpdateReviewWithShield(mediaId, currentUser, reviewForm);
            if (outcome.needsRiskConfirmation()) {
                redirectAttributes.addFlashAttribute("riskNudgeMessage", outcome.message());
                redirectAttributes.addFlashAttribute("draftReviewForm", reviewForm);
            } else {
                redirectAttributes.addFlashAttribute(
                        outcome.prePost() != null && outcome.prePost().autoPreShield() ? "warningMessage" : "successMessage",
                        outcome.message());
            }
        } catch (IllegalArgumentException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return "redirect:/reviews/media/" + mediaId;
    }

    @PostMapping("/{reviewId}/delete")
    public String deleteReview(@PathVariable Long reviewId,
                               @RequestParam(required = false) Long mediaId,
                               @RequestParam(required = false) String returnTo,
                               Principal principal,
                               RedirectAttributes redirectAttributes) {
        User currentUser = resolveCurrentUser(principal);
        boolean deleted = reviewService.deleteReview(reviewId, currentUser.getId());
        if (deleted) {
            redirectAttributes.addFlashAttribute("successMessage", "Review deleted.");
        } else {
            redirectAttributes.addFlashAttribute("errorMessage",
                    "Review not found or you do not have permission to delete it.");
        }

        if ("my-reviews".equals(returnTo)) {
            return "redirect:/reviews?tab=my-reviews";
        }
        if (mediaId != null) {
            return "redirect:/reviews/media/" + mediaId;
        }
        return "redirect:/reviews";
    }

    private static Set<Long> readSessionIds(HttpSession session, String key) {
        if (session == null) return Collections.emptySet();
        Object raw = session.getAttribute(key);
        if (!(raw instanceof Set<?> set) || set.isEmpty()) return Collections.emptySet();
        Set<Long> out = new LinkedHashSet<>();
        for (Object item : set) {
            if (item instanceof Long id) out.add(id);
        }
        return out;
    }

    private static void addSessionId(HttpSession session, String key, Long id) {
        if (session == null || id == null) return;
        LinkedHashSet<Long> updated = new LinkedHashSet<>(readSessionIds(session, key));
        updated.add(id);
        while (updated.size() > MAX_REVEALED_SESSION_IDS) {
            Iterator<Long> it = updated.iterator();
            if (it.hasNext()) { it.next(); it.remove(); }
        }
        session.setAttribute(key, updated);
    }

    private User resolveCurrentUser(Principal principal) {
        if (principal == null || principal.getName() == null) {
            throw new IllegalStateException("Authenticated user not found");
        }
        return userRepository.findByEmail(UserRepository.normalizeEmail(principal.getName()))
                .orElseThrow(() -> new IllegalStateException("Authenticated user not found"));
    }
}
