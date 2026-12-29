package com.cinecircle.controller;

import com.cinecircle.model.AdvisoryViewModels.AdvisoryCatalogPage;
import com.cinecircle.model.AdvisoryViewModels.AdvisoryCategory;
import com.cinecircle.model.AdvisoryViewModels.AdvisoryDetailView;
import com.cinecircle.model.AdvisoryViewModels.AdvisoryFilterState;
import com.cinecircle.model.AdvisoryViewModels.BallotOutcome;
import com.cinecircle.model.AdvisoryViewModels.BallotSubmission;
import com.cinecircle.model.User;
import com.cinecircle.repository.UserRepository;
import com.cinecircle.service.ContentAdvisoryService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.security.Principal;
import java.util.Optional;

/**
 * Spring MVC controller for Feature F15 (Parent / Family Content &amp; Trigger-Warning Filter).
 */
@Controller
@RequestMapping("/advisories")
public class AdvisoryController {

    private final ContentAdvisoryService advisoryService;
    private final UserRepository userRepository;

    public AdvisoryController(ContentAdvisoryService advisoryService,
                              UserRepository userRepository) {
        this.advisoryService = advisoryService;
        this.userRepository = userRepository;
    }

    @GetMapping({"", "/"})
    public String showAdvisoriesHub(@RequestParam(required = false) String preset,
                                    @RequestParam(defaultValue = "false") boolean customFilters,
                                    @RequestParam(defaultValue = "all") String scope,
                                    @RequestParam(required = false) String search,
                                    @RequestParam(defaultValue = "ALL") String mediaType,
                                    @RequestParam(required = false) String genre,
                                    @RequestParam(required = false) String language,
                                    @RequestParam(defaultValue = "false") boolean familySafeOnly,
                                    @RequestParam(defaultValue = "false") boolean excludeAwkward,
                                    @RequestParam(defaultValue = "false") boolean excludeJumpScares,
                                    @RequestParam(defaultValue = "false") boolean excludeViolence,
                                    @RequestParam(defaultValue = "false") boolean strictClearOnly,
                                    @RequestParam(defaultValue = "false") boolean onlyOwnedPlans,
                                    @RequestParam(required = false) String sortBy,
                                    @RequestParam(defaultValue = "1") int page,
                                    Principal principal,
                                    Model model) {
        User currentUser = resolveCurrentUser(principal);
        AdvisoryFilterState filterState = advisoryService.resolveFilterState(
                preset,
                customFilters,
                scope,
                search,
                mediaType,
                genre,
                language,
                familySafeOnly,
                excludeAwkward,
                excludeJumpScares,
                excludeViolence,
                strictClearOnly,
                onlyOwnedPlans,
                sortBy,
                page
        );

        AdvisoryCatalogPage catalogPage = advisoryService.getAdvisoryHubPage(currentUser.getId(), filterState);

        model.addAttribute("currentUser", currentUser);
        model.addAttribute("catalogPage", catalogPage);
        model.addAttribute("filters", catalogPage.filters());
        model.addAttribute("stats", catalogPage.stats());
        model.addAttribute("items", catalogPage.items());
        model.addAttribute("quickVerifyCandidates", catalogPage.quickVerifyCandidates());
        model.addAttribute("availableGenres", catalogPage.availableGenres());
        model.addAttribute("availableLanguages", catalogPage.availableLanguages());
        return "advisory/index";
    }

    @GetMapping("/media/{mediaId}")
    public String showMediaAdvisoryDetail(@PathVariable Long mediaId,
                                          Principal principal,
                                          Model model,
                                          RedirectAttributes redirectAttributes) {
        User currentUser = resolveCurrentUser(principal);
        Optional<AdvisoryDetailView> detailOpt =
                advisoryService.getMediaAdvisoryDetail(mediaId, currentUser.getId());
        if (detailOpt.isEmpty()) {
            redirectAttributes.addFlashAttribute("errorMessage", "Title not found.");
            return "redirect:/advisories";
        }

        AdvisoryDetailView detail = detailOpt.get();
        model.addAttribute("currentUser", currentUser);
        model.addAttribute("detail", detail);
        model.addAttribute("summary", detail.summary());
        model.addAttribute("categories", AdvisoryCategory.values());
        return "advisory/detail";
    }

    @PostMapping("/media/{mediaId}/vote")
    public String submitAdvisoryBallot(@PathVariable Long mediaId,
                                       @RequestParam(required = false) String familySafeChoice,
                                       @RequestParam(required = false) String awkwardChoice,
                                       @RequestParam(required = false) String jumpScaresChoice,
                                       @RequestParam(required = false) String violenceChoice,
                                       @RequestParam(required = false) String returnTo,
                                       Principal principal,
                                       RedirectAttributes redirectAttributes) {
        User currentUser = resolveCurrentUser(principal);
        BallotSubmission submission = new BallotSubmission(
                familySafeChoice,
                awkwardChoice,
                jumpScaresChoice,
                violenceChoice
        );

        Optional<BallotOutcome> outcomeOpt =
                advisoryService.submitBallot(currentUser.getId(), mediaId, submission);
        if (outcomeOpt.isEmpty()) {
            redirectAttributes.addFlashAttribute("errorMessage", "Title not found.");
            return "redirect:/advisories";
        }

        BallotOutcome outcome = outcomeOpt.get();
        redirectAttributes.addFlashAttribute("successMessage", advisoryService.buildFlashMessage(outcome));
        String target = ContentAdvisoryService.sanitizeReturnTo(returnTo, "/advisories/media/" + mediaId);
        return "redirect:" + target;
    }

    private User resolveCurrentUser(Principal principal) {
        if (principal == null || principal.getName() == null) {
            throw new IllegalStateException("Authenticated user principal is required.");
        }
        return userRepository.findByEmail(principal.getName())
                .orElseThrow(() -> new IllegalStateException("User not found: " + principal.getName()));
    }
}
