package com.cinecircle.controller;

import com.cinecircle.model.User;
import com.cinecircle.repository.UserRepository;
import com.cinecircle.service.WatchlistPriorityService;
import com.cinecircle.service.WatchlistPriorityService.MutationOutcome;
import com.cinecircle.service.WatchlistPriorityService.WatchlistDashboardResult;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.security.Principal;

/**
 * Spring MVC controller for Feature F04 (Smart Watchlist &amp; Priority Queue).
 */
@Controller
@RequestMapping("/watchlist")
public class WatchlistController {

    private final WatchlistPriorityService watchlistPriorityService;
    private final UserRepository userRepository;

    public WatchlistController(WatchlistPriorityService watchlistPriorityService,
                               UserRepository userRepository) {
        this.watchlistPriorityService = watchlistPriorityService;
        this.userRepository = userRepository;
    }

    @GetMapping({"", "/"})
    public String showWatchlist(@RequestParam(defaultValue = "active") String tab,
                                @RequestParam(defaultValue = "priority") String sort,
                                @RequestParam(required = false) String q,
                                @RequestParam(required = false) String addQuery,
                                Principal principal,
                                Model model) {
        User currentUser = resolveCurrentUser(principal);
        WatchlistDashboardResult dashboard = watchlistPriorityService.loadDashboard(
                currentUser.getId(),
                tab,
                sort,
                q,
                addQuery
        );

        model.addAttribute("currentUser", currentUser);
        model.addAttribute("dashboard", dashboard);
        model.addAttribute("items", dashboard.getItems());
        model.addAttribute("catalogOptions", dashboard.getCatalogOptions());
        model.addAttribute("ownedPlatforms", dashboard.getOwnedPlatforms());

        model.addAttribute("activeTab", dashboard.getActiveTab());
        model.addAttribute("activeSort", dashboard.getActiveSort());
        model.addAttribute("searchQuery", dashboard.getSearchQuery());
        model.addAttribute("addQuery", dashboard.getAddQuery());

        model.addAttribute("autoArchivedCount", dashboard.getAutoArchivedCount());
        model.addAttribute("hasAutoArchivedNotice", dashboard.isHasAutoArchivedNotice());
        model.addAttribute("activeCount", dashboard.getActiveCount());
        model.addAttribute("readyToStreamCount", dashboard.getReadyToStreamCount());
        model.addAttribute("circleBuzzCount", dashboard.getCircleBuzzCount());
        model.addAttribute("trendingInCircleCount", dashboard.getTrendingInCircleCount());
        model.addAttribute("archivedCount", dashboard.getArchivedCount());
        model.addAttribute("totalWatchlistCount", dashboard.getTotalWatchlistCount());
        model.addAttribute("visibleCount", dashboard.getVisibleCount());
        model.addAttribute("ownedReadyCount", dashboard.getOwnedReadyCount());
        model.addAttribute("watchedStillQueuedCount", dashboard.getWatchedStillQueuedCount());
        model.addAttribute("nearingArchiveCount", dashboard.getNearingArchiveCount());
        model.addAttribute("averagePriorityScore", dashboard.getAveragePriorityScore());

        return "watchlist/index";
    }

    @PostMapping("/add")
    public String addToWatchlist(@RequestParam(required = false) Long mediaId,
                                 @RequestParam(required = false) String returnTo,
                                 @RequestParam(defaultValue = "active") String tab,
                                 @RequestParam(defaultValue = "priority") String sort,
                                 @RequestParam(required = false) String q,
                                 Principal principal,
                                 RedirectAttributes redirectAttributes) {
        User currentUser = resolveCurrentUser(principal);
        MutationOutcome outcome = watchlistPriorityService.addToWatchlist(currentUser.getId(), mediaId);
        applyFlashMessage(redirectAttributes, outcome);
        return "redirect:" + watchlistPriorityService.resolveSafeReturnPath(returnTo, tab, sort, q);
    }

    @PostMapping("/{watchlistId}/bump")
    public String bumpItem(@PathVariable Long watchlistId,
                           @RequestParam(defaultValue = "active") String tab,
                           @RequestParam(defaultValue = "priority") String sort,
                           @RequestParam(required = false) String q,
                           @RequestParam(required = false) String returnTo,
                           Principal principal,
                           RedirectAttributes redirectAttributes) {
        User currentUser = resolveCurrentUser(principal);
        MutationOutcome outcome = watchlistPriorityService.bumpWatchlistItem(currentUser.getId(), watchlistId);
        applyFlashMessage(redirectAttributes, outcome);
        return "redirect:" + watchlistPriorityService.resolveSafeReturnPath(returnTo, tab, sort, q);
    }

    @PostMapping("/{watchlistId}/archive")
    public String archiveItem(@PathVariable Long watchlistId,
                              @RequestParam(defaultValue = "active") String tab,
                              @RequestParam(defaultValue = "priority") String sort,
                              @RequestParam(required = false) String q,
                              @RequestParam(required = false) String returnTo,
                              Principal principal,
                              RedirectAttributes redirectAttributes) {
        User currentUser = resolveCurrentUser(principal);
        MutationOutcome outcome = watchlistPriorityService.archiveWatchlistItem(currentUser.getId(), watchlistId);
        applyFlashMessage(redirectAttributes, outcome);
        return "redirect:" + watchlistPriorityService.resolveSafeReturnPath(returnTo, tab, sort, q);
    }

    @PostMapping("/{watchlistId}/restore")
    public String restoreItem(@PathVariable Long watchlistId,
                              @RequestParam(defaultValue = "archived") String tab,
                              @RequestParam(defaultValue = "priority") String sort,
                              @RequestParam(required = false) String q,
                              @RequestParam(required = false) String returnTo,
                              Principal principal,
                              RedirectAttributes redirectAttributes) {
        User currentUser = resolveCurrentUser(principal);
        MutationOutcome outcome = watchlistPriorityService.restoreWatchlistItem(currentUser.getId(), watchlistId);
        applyFlashMessage(redirectAttributes, outcome);
        return "redirect:" + watchlistPriorityService.resolveSafeReturnPath(returnTo, tab, sort, q);
    }

    @PostMapping("/{watchlistId}/remove")
    public String removeItem(@PathVariable Long watchlistId,
                             @RequestParam(defaultValue = "active") String tab,
                             @RequestParam(defaultValue = "priority") String sort,
                             @RequestParam(required = false) String q,
                             @RequestParam(required = false) String returnTo,
                             Principal principal,
                             RedirectAttributes redirectAttributes) {
        User currentUser = resolveCurrentUser(principal);
        MutationOutcome outcome = watchlistPriorityService.removeWatchlistItem(currentUser.getId(), watchlistId);
        applyFlashMessage(redirectAttributes, outcome);
        return "redirect:" + watchlistPriorityService.resolveSafeReturnPath(returnTo, tab, sort, q);
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public String handleInvalidParameterType(RedirectAttributes redirectAttributes) {
        redirectAttributes.addFlashAttribute("warningMessage", "Invalid watchlist request parameter.");
        return "redirect:/watchlist";
    }

    private void applyFlashMessage(RedirectAttributes redirectAttributes, MutationOutcome outcome) {
        if (outcome == null || outcome.getMessage() == null || outcome.getMessage().isBlank()) {
            return;
        }
        if (outcome.isSuccess()) {
            redirectAttributes.addFlashAttribute("successMessage", outcome.getMessage());
        } else {
            redirectAttributes.addFlashAttribute("warningMessage", outcome.getMessage());
        }
    }

    private User resolveCurrentUser(Principal principal) {
        if (principal == null || principal.getName() == null) {
            throw new IllegalStateException("Authenticated user not found");
        }
        return userRepository.findByEmail(UserRepository.normalizeEmail(principal.getName()))
                .orElseThrow(() -> new IllegalStateException("Authenticated user not found"));
    }
}
