package com.cinecircle.controller;

import com.cinecircle.model.RecommendationRequest;
import com.cinecircle.model.User;
import com.cinecircle.repository.UserRepository;
import com.cinecircle.service.RecommendationService;
import com.cinecircle.service.RecommendationService.CuratedMood;
import com.cinecircle.service.RecommendationService.TonightsPickResult;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.security.Principal;
import java.util.ArrayList;
import java.util.List;

/**
 * Spring MVC controller for Feature F03 ("What Should I Watch Tonight?" 3-Question Concierge).
 */
@Controller
@RequestMapping("/tonights-pick")
public class RecommendController {

    private final RecommendationService recommendationService;
    private final UserRepository userRepository;

    public RecommendController(RecommendationService recommendationService, UserRepository userRepository) {
        this.recommendationService = recommendationService;
        this.userRepository = userRepository;
    }

    @GetMapping({"", "/"})
    public String showTonightsPick(@RequestParam(required = false) Boolean submitted,
                                   @RequestParam(required = false) Boolean surprise,
                                   @RequestParam(required = false) Boolean edit,
                                   @RequestParam(required = false) List<String> moods,
                                   @RequestParam(required = false) List<String> genres,
                                   @RequestParam(required = false) String commitment,
                                   @RequestParam(required = false) Integer customMaxRuntime,
                                   @RequestParam(required = false) String company,
                                   @RequestParam(required = false) String language,
                                   @RequestParam(required = false) String era,
                                   @RequestParam(defaultValue = "false") boolean onlyOwned,
                                   @RequestParam(defaultValue = "0") int offset,
                                   // Legacy bookmark/query param support
                                   @RequestParam(required = false) String mood,
                                   @RequestParam(required = false) Integer maxRuntime,
                                   @RequestParam(required = false) Boolean familySafe,
                                   @RequestParam(required = false) String mediaType,
                                   Principal principal,
                                   Model model) {
        User currentUser = resolveCurrentUser(principal);

        boolean hasLegacyParams = (mood != null && !mood.isBlank())
                || maxRuntime != null
                || Boolean.TRUE.equals(familySafe)
                || (mediaType != null && !mediaType.isBlank());
        boolean isSurprise = Boolean.TRUE.equals(surprise);
        boolean isEdit = Boolean.TRUE.equals(edit);
        boolean isSubmitted = Boolean.TRUE.equals(submitted) || hasLegacyParams;

        RecommendationRequest req = buildRequest(
                isSubmitted, isSurprise, isEdit, moods, genres, commitment, customMaxRuntime,
                company, language, era, onlyOwned, offset, mood, maxRuntime, familySafe, mediaType
        );

        TonightsPickResult result = (isEdit || (!isSubmitted && !isSurprise))
                ? recommendationService.loadQuizSetup(currentUser.getId(), req)
                : recommendationService.getTonightsPicks(currentUser.getId(), req);

        model.addAttribute("currentUser", currentUser);
        model.addAttribute("result", result);
        model.addAttribute("quizMode", result.isQuizMode());
        model.addAttribute("req", result.getRequest());
        model.addAttribute("picks", result.getPicks());
        model.addAttribute("tasteProfile", result.getTasteProfile());
        model.addAttribute("moodOptions", result.getMoodOptions());

        model.addAttribute("curatedMoods", RecommendationService.CURATED_MOODS);
        model.addAttribute("commitmentOptions", RecommendationService.COMMITMENT_OPTIONS);
        model.addAttribute("companyOptions", RecommendationService.COMPANY_OPTIONS);
        model.addAttribute("languageOptions", RecommendationService.LANGUAGE_OPTIONS);
        model.addAttribute("eraOptions", RecommendationService.ERA_OPTIONS);

        model.addAttribute("showingFrom", result.getShowingFrom());
        model.addAttribute("showingTo", result.getShowingTo());
        model.addAttribute("totalMatchingCount", result.getTotalMatchingCount());
        model.addAttribute("hasPreviousPicks", result.isHasPreviousPicks());
        model.addAttribute("hasMorePicks", result.isHasMorePicks());
        model.addAttribute("wrappedAround", result.isWrappedAround());
        model.addAttribute("fallbackUsed", result.isFallbackUsed());
        model.addAttribute("fallbackNotice", result.getFallbackNotice());
        model.addAttribute("emptyStateTitle", result.getEmptyStateTitle());
        model.addAttribute("emptyStateMessage", result.getEmptyStateMessage());
        model.addAttribute("emptyStateSuggestions", result.getEmptyStateSuggestions());
        model.addAttribute("currentPageUrl", result.getCurrentPageUrl());
        model.addAttribute("previousPageUrl", result.getPreviousPageUrl());
        model.addAttribute("nextPageUrl", result.getNextPageUrl());
        model.addAttribute("editAnswersUrl", result.getEditAnswersUrl());
        model.addAttribute("vibeSummaryLabel", result.getVibeSummaryLabel());
        model.addAttribute("commitmentSummaryLabel", result.getCommitmentSummaryLabel());
        model.addAttribute("companySummaryLabel", result.getCompanySummaryLabel());

        return "recommender/index";
    }

    private RecommendationRequest buildRequest(boolean submitted,
                                               boolean surprise,
                                               boolean edit,
                                               List<String> moods,
                                               List<String> genres,
                                               String commitment,
                                               Integer customMaxRuntime,
                                               String company,
                                               String language,
                                               String era,
                                               boolean onlyOwned,
                                               int offset,
                                               String legacyMood,
                                               Integer legacyMaxRuntime,
                                               Boolean legacyFamilySafe,
                                               String legacyMediaType) {
        RecommendationRequest req = new RecommendationRequest();
        req.setSubmitted(submitted);
        req.setSurpriseMode(surprise);
        req.setEditMode(edit);

        List<String> mergedMoods = moods != null ? new ArrayList<>(moods) : new ArrayList<>();
        List<String> mergedGenres = genres != null ? new ArrayList<>(genres) : new ArrayList<>();
        if (legacyMood != null && !legacyMood.isBlank() && mergedMoods.isEmpty() && mergedGenres.isEmpty()) {
            CuratedMood preset = RecommendationService.findCuratedMoodByKeyOrTitle(legacyMood);
            if (preset != null) {
                mergedMoods.add(preset.key());
            } else {
                mergedGenres.add(legacyMood.trim());
            }
        }
        req.setMoods(mergedMoods);
        req.setGenres(mergedGenres);

        if (commitment != null && !commitment.isBlank()) {
            req.setCommitment(commitment);
        } else if (legacyMediaType != null && !legacyMediaType.isBlank()) {
            String upper = legacyMediaType.trim().toUpperCase();
            if ("SERIES".equals(upper) || "TV".equals(upper)) {
                req.setCommitment("ANY_SERIES");
            } else if ("BOTH".equals(upper) || "ALL".equals(upper)) {
                req.setCommitment("OPEN");
            } else {
                req.setCommitment("STANDARD_MOVIE");
            }
        }

        req.setCustomMaxRuntime(customMaxRuntime != null ? customMaxRuntime : legacyMaxRuntime);
        if (company != null && !company.isBlank()) {
            req.setCompany(company);
        } else if (Boolean.TRUE.equals(legacyFamilySafe)) {
            req.setCompany("PARENTS");
        }
        req.setLanguage(language != null ? language : "");
        req.setEra(era != null ? era : "");
        req.setOnlyOwnedSubscriptions(onlyOwned);
        req.setOffset(offset);
        return req;
    }

    private User resolveCurrentUser(Principal principal) {
        if (principal == null || principal.getName() == null) {
            throw new IllegalStateException("Authenticated user not found");
        }
        return userRepository.findByEmail(UserRepository.normalizeEmail(principal.getName()))
                .orElseThrow(() -> new IllegalStateException("Authenticated user not found"));
    }
}
