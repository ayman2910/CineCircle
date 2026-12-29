package com.cinecircle.controller;

import com.cinecircle.model.MediaPlatformSummary;
import com.cinecircle.model.User;
import com.cinecircle.repository.UserRepository;
import com.cinecircle.service.PlatformService;
import com.cinecircle.service.PlatformService.CatalogPageResult;
import com.cinecircle.service.PlatformService.CatalogStats;
import com.cinecircle.service.PlatformService.ProviderRefreshOutcome;
import com.cinecircle.service.PlatformService.SubscriptionCoverage;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.security.Principal;
import java.util.List;
import java.util.Optional;

/**
 * Spring MVC controller for Feature F2 ("Where to Watch" streaming availability &amp; price tracker).
 */
@Controller
@RequestMapping("/platforms")
public class PlatformController {

    private final PlatformService platformService;
    private final UserRepository userRepository;

    public PlatformController(PlatformService platformService, UserRepository userRepository) {
        this.platformService = platformService;
        this.userRepository = userRepository;
    }

    @GetMapping({"", "/"})
    public String showPlatformsPage(@RequestParam(required = false) String search,
                                    @RequestParam(required = false) String mediaType,
                                    @RequestParam(required = false) String language,
                                    @RequestParam(required = false) String platform,
                                    @RequestParam(required = false) String accessType,
                                    @RequestParam(required = false) BigDecimal maxPrice,
                                    @RequestParam(defaultValue = "false") boolean onlyOwned,
                                    @RequestParam(defaultValue = "false") boolean freeOnly,
                                    @RequestParam(defaultValue = "owned_first") String sortBy,
                                    @RequestParam(defaultValue = "1") int page,
                                    Principal principal,
                                    Model model) {
        User currentUser = getCurrentUser(principal);
        List<String> userSubscriptions = platformService.getUserSubscriptions(currentUser.getId());
        CatalogPageResult pageResult = platformService.getFilteredCatalogPage(
                userSubscriptions,
                search,
                mediaType,
                language,
                platform,
                accessType,
                maxPrice,
                onlyOwned,
                freeOnly,
                sortBy,
                page
        );
        SubscriptionCoverage coverage = platformService.getSubscriptionCoverage(userSubscriptions);
        CatalogStats stats = pageResult.stats();

        model.addAttribute("currentUser", currentUser);
        model.addAttribute("supportedPlatforms", PlatformService.SUPPORTED_PLATFORMS);
        model.addAttribute("filterPlatforms", coverage.filterPlatforms());
        model.addAttribute("accessTypes", PlatformService.ACCESS_TYPES);
        model.addAttribute("userSubscriptions", userSubscriptions);
        model.addAttribute("coverage", coverage);
        model.addAttribute("mediaList", pageResult.items());
        model.addAttribute("totalResults", stats.totalResults());
        model.addAttribute("ownedMatchesCount", stats.ownedMatchesCount());
        model.addAttribute("freeToWatchCount", stats.freeToWatchCount());
        model.addAttribute("currentPage", pageResult.currentPage());
        model.addAttribute("totalPages", pageResult.totalPages());
        model.addAttribute("showingFrom", pageResult.showingFrom());
        model.addAttribute("showingTo", pageResult.showingTo());
        model.addAttribute("hasPrevious", pageResult.hasPrevious());
        model.addAttribute("hasNext", pageResult.hasNext());

        model.addAttribute("search", search != null ? search.trim() : "");
        model.addAttribute("mediaType", mediaType != null ? mediaType.trim() : "");
        model.addAttribute("language", language != null ? language.trim() : "");
        model.addAttribute("languageOptions", PlatformService.LANGUAGE_OPTIONS);
        model.addAttribute("platform", platform != null ? platform.trim() : "");
        model.addAttribute("accessType", accessType != null ? accessType.trim() : "");
        model.addAttribute("maxPrice", maxPrice);
        model.addAttribute("onlyOwned", onlyOwned);
        model.addAttribute("freeOnly", freeOnly);
        model.addAttribute("sortBy", (sortBy == null || sortBy.isBlank()) ? "owned_first" : sortBy.trim());

        return "platforms/index";
    }

    @PostMapping("/subscriptions")
    public String updateSubscriptions(@RequestParam(value = "platforms", required = false) List<String> platforms,
                                      Principal principal,
                                      RedirectAttributes redirectAttributes) {
        User currentUser = getCurrentUser(principal);
        List<String> canonicalPlatforms = platformService.canonicalizePlatforms(platforms);
        platformService.saveUserSubscriptions(currentUser.getId(), canonicalPlatforms);
        redirectAttributes.addFlashAttribute("successMessage",
                "Saved " + canonicalPlatforms.size() + " streaming subscription(s).");
        return "redirect:/platforms";
    }

    @GetMapping("/media/{mediaId}")
    public String showMediaAvailability(@PathVariable Long mediaId,
                                        Principal principal,
                                        Model model,
                                        RedirectAttributes redirectAttributes) {
        User currentUser = getCurrentUser(principal);
        List<String> userSubscriptions = platformService.getUserSubscriptions(currentUser.getId());
        Optional<MediaPlatformSummary> summaryOpt =
                platformService.getMediaDetail(mediaId, currentUser.getId(), userSubscriptions);

        if (summaryOpt.isEmpty()) {
            redirectAttributes.addFlashAttribute("errorMessage", "Title not found.");
            return "redirect:/platforms";
        }

        model.addAttribute("currentUser", currentUser);
        model.addAttribute("summary", summaryOpt.get());
        model.addAttribute("supportedPlatforms", PlatformService.SUPPORTED_PLATFORMS);
        model.addAttribute("accessTypes", PlatformService.ACCESS_TYPES);
        model.addAttribute("userSubscriptions", userSubscriptions);
        return "platforms/detail";
    }

    @PostMapping("/media/{mediaId}/availability")
    public String saveAvailability(@PathVariable Long mediaId,
                                   @RequestParam String platformName,
                                   @RequestParam String accessType,
                                   @RequestParam(required = false) BigDecimal price,
                                   Principal principal,
                                   RedirectAttributes redirectAttributes) {
        User currentUser = getCurrentUser(principal);
        if (!canManageAvailability(currentUser)) {
            redirectAttributes.addFlashAttribute("errorMessage",
                    "Only Moderators and Admins can add or edit streaming availability.");
            return "redirect:/platforms/media/" + mediaId;
        }
        try {
            platformService.upsertAvailability(mediaId, platformName, accessType, price);
            redirectAttributes.addFlashAttribute("successMessage", "Streaming listing saved.");
        } catch (IllegalArgumentException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return "redirect:/platforms/media/" + mediaId;
    }

    @PostMapping("/media/{mediaId}/sync-providers")
    public String syncProviders(@PathVariable Long mediaId,
                                Principal principal,
                                RedirectAttributes redirectAttributes) {
        User currentUser = getCurrentUser(principal);
        if (!canManageAvailability(currentUser)) {
            redirectAttributes.addFlashAttribute("errorMessage",
                    "Only Moderators and Admins can sync TMDB streaming providers.");
            return "redirect:/platforms/media/" + mediaId;
        }
        ProviderRefreshOutcome outcome = platformService.syncProvidersForMedia(mediaId);
        if (outcome.success()) {
            redirectAttributes.addFlashAttribute("successMessage", outcome.message());
        } else {
            redirectAttributes.addFlashAttribute("errorMessage", outcome.message());
        }
        return "redirect:/platforms/media/" + mediaId;
    }

    @PostMapping("/media/{mediaId}/availability/{availabilityId}/delete")
    public String deleteAvailability(@PathVariable Long mediaId,
                                     @PathVariable Long availabilityId,
                                     Principal principal,
                                     RedirectAttributes redirectAttributes) {
        User currentUser = getCurrentUser(principal);
        if (!canManageAvailability(currentUser)) {
            redirectAttributes.addFlashAttribute("errorMessage",
                    "Only Moderators and Admins can add or edit streaming availability.");
            return "redirect:/platforms/media/" + mediaId;
        }
        platformService.deleteAvailability(availabilityId, mediaId);
        redirectAttributes.addFlashAttribute("successMessage", "Streaming listing removed.");
        return "redirect:/platforms/media/" + mediaId;
    }

    private boolean canManageAvailability(User user) {
        return user != null
                && ("ADMIN".equalsIgnoreCase(user.getRole()) || "MODERATOR".equalsIgnoreCase(user.getRole()));
    }

    private User getCurrentUser(Principal principal) {
        if (principal == null || principal.getName() == null) {
            throw new IllegalStateException("Authenticated user not found");
        }
        return userRepository.findByEmail(UserRepository.normalizeEmail(principal.getName()))
                .orElseThrow(() -> new IllegalStateException("Authenticated user not found"));
    }
}
