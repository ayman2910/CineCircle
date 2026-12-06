package com.cinecircle.controller;

import com.cinecircle.model.User;
import com.cinecircle.repository.UserRepository;
import com.cinecircle.service.RecommendationService;
import com.cinecircle.service.RecommendationService.TonightsPickResult;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.security.Principal;

/**
 * Spring MVC controller for Feature F03 ("What Should I Watch Tonight?" Personal Recommender).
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
    public String showTonightsPick(@RequestParam(required = false) String mood,
                                   @RequestParam(required = false) Integer maxRuntime,
                                   @RequestParam(defaultValue = "false") boolean familySafe,
                                   @RequestParam(defaultValue = "MOVIE") String mediaType,
                                   @RequestParam(defaultValue = "0") int offset,
                                   Principal principal,
                                   Model model) {
        User currentUser = resolveCurrentUser(principal);
        TonightsPickResult result = recommendationService.getTonightsPicks(
                currentUser.getId(),
                mood,
                maxRuntime,
                familySafe,
                mediaType,
                offset
        );

        model.addAttribute("currentUser", currentUser);
        model.addAttribute("result", result);
        model.addAttribute("picks", result.getPicks());
        model.addAttribute("tasteProfile", result.getTasteProfile());
        model.addAttribute("moodOptions", result.getMoodOptions());
        model.addAttribute("runtimePresets", RecommendationService.RUNTIME_PRESETS);
        model.addAttribute("mediaTypeOptions", RecommendationService.MEDIA_TYPE_OPTIONS);

        model.addAttribute("activeMood", result.getActiveMood());
        model.addAttribute("maxRuntime", result.getMaxRuntime());
        model.addAttribute("familySafe", result.isFamilySafe());
        model.addAttribute("mediaType", result.getMediaType());
        model.addAttribute("offset", result.getOffset());
        model.addAttribute("nextOffset", result.getNextOffset());
        model.addAttribute("showingFrom", result.getShowingFrom());
        model.addAttribute("showingTo", result.getShowingTo());
        model.addAttribute("totalMatchingCount", result.getTotalMatchingCount());
        model.addAttribute("strictMoodMatchCount", result.getStrictMoodMatchCount());
        model.addAttribute("hasMorePicks", result.isHasMorePicks());
        model.addAttribute("wrappedAround", result.isWrappedAround());
        model.addAttribute("fallbackUsed", result.isFallbackUsed());
        model.addAttribute("fallbackNotice", result.getFallbackNotice());
        model.addAttribute("emptyStateTitle", result.getEmptyStateTitle());
        model.addAttribute("emptyStateMessage", result.getEmptyStateMessage());
        model.addAttribute("emptyStateSuggestions", result.getEmptyStateSuggestions());
        model.addAttribute("currentPageUrl", result.getCurrentPageUrl());

        return "recommender/index";
    }

    private User resolveCurrentUser(Principal principal) {
        if (principal == null || principal.getName() == null) {
            throw new IllegalStateException("Authenticated user not found");
        }
        return userRepository.findByEmail(UserRepository.normalizeEmail(principal.getName()))
                .orElseThrow(() -> new IllegalStateException("Authenticated user not found"));
    }
}
