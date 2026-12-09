package com.cinecircle.controller;

import com.cinecircle.model.EpisodeProgress;
import com.cinecircle.model.EpisodeViewModels.SeriesTrackerDetail;
import com.cinecircle.model.MediaItem;
import com.cinecircle.model.User;
import com.cinecircle.repository.EpisodeRepository;
import com.cinecircle.repository.UserRepository;
import com.cinecircle.service.EpisodeService;
import com.cinecircle.service.EpisodeService.DashboardViewData;
import com.cinecircle.service.EpisodeTmdbSyncService;
import com.cinecircle.service.EpisodeTmdbSyncService.SyncResult;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.security.Principal;
import java.time.LocalDate;
import java.util.Optional;

/**
 * Spring MVC controller for Feature F7 (TV Series Episode Tracker &amp; Binge-Pace Calculator).
 */
@Controller
@RequestMapping("/episodes")
public class EpisodeController {

    private final EpisodeService episodeService;
    private final EpisodeTmdbSyncService episodeTmdbSyncService;
    private final EpisodeRepository episodeRepository;
    private final UserRepository userRepository;

    public EpisodeController(EpisodeService episodeService,
                             EpisodeTmdbSyncService episodeTmdbSyncService,
                             EpisodeRepository episodeRepository,
                             UserRepository userRepository) {
        this.episodeService = episodeService;
        this.episodeTmdbSyncService = episodeTmdbSyncService;
        this.episodeRepository = episodeRepository;
        this.userRepository = userRepository;
    }

    @GetMapping
    public String dashboard(@RequestParam(defaultValue = "ALL") String status,
                            @RequestParam(required = false) String q,
                            @RequestParam(defaultValue = "1") int page,
                            Principal principal,
                            Model model) {
        User currentUser = resolveCurrentUser(principal);
        DashboardViewData dashboard = episodeService.getDashboardData(currentUser.getId(), status, q, page);

        model.addAttribute("trackedSeries", dashboard.getTrackedSeries());
        model.addAttribute("untrackedSeries", dashboard.getUntrackedSeries());
        model.addAttribute("activeStatus", dashboard.getActiveStatus());
        model.addAttribute("statusCounts", dashboard.getStatusCounts());
        model.addAttribute("browseQuery", dashboard.getBrowseQuery());
        model.addAttribute("totalUntrackedCount", dashboard.getTotalUntrackedCount());
        model.addAttribute("filteredUntrackedCount", dashboard.getFilteredUntrackedCount());
        model.addAttribute("currentPage", dashboard.getCurrentPage());
        model.addAttribute("totalPages", dashboard.getTotalPages());
        model.addAttribute("showingFrom", dashboard.getShowingFrom());
        model.addAttribute("showingTo", dashboard.getShowingTo());
        model.addAttribute("hasPreviousPage", dashboard.isHasPreviousPage());
        model.addAttribute("hasNextPage", dashboard.isHasNextPage());
        return "episodes/dashboard";
    }

    @GetMapping("/{seriesId}")
    public String tracker(@PathVariable Long seriesId,
                          Principal principal,
                          Model model,
                          RedirectAttributes redirectAttributes) {
        User currentUser = resolveCurrentUser(principal);
        Optional<SeriesTrackerDetail> detailOpt = episodeService.getSeriesDetail(currentUser.getId(), seriesId);
        if (detailOpt.isEmpty()) {
            redirectAttributes.addFlashAttribute("errorMessage", "TV series not found.");
            return "redirect:/episodes";
        }

        model.addAttribute("detail", detailOpt.get());
        return "episodes/tracker";
    }

    @PostMapping("/{seriesId}/track")
    public String startTracking(@PathVariable Long seriesId,
                                Principal principal,
                                RedirectAttributes redirectAttributes) {
        User currentUser = resolveCurrentUser(principal);
        Optional<MediaItem> seriesOpt = episodeRepository.findSeriesById(seriesId);
        if (seriesOpt.isEmpty()) {
            redirectAttributes.addFlashAttribute("errorMessage", "TV series not found.");
            return "redirect:/episodes";
        }

        episodeService.startTracking(currentUser.getId(), seriesId);
        redirectAttributes.addFlashAttribute("successMessage",
                "Started tracking '" + seriesOpt.get().getTitle() + "'.");
        return "redirect:/episodes/" + seriesId;
    }

    @PostMapping("/{seriesId}/check")
    public String toggleEpisodeCheckpoint(@PathVariable Long seriesId,
                                          @RequestParam int seasonNumber,
                                          @RequestParam int episodeNumber,
                                          @RequestParam(defaultValue = "tracker") String returnTo,
                                          Principal principal,
                                          RedirectAttributes redirectAttributes) {
        User currentUser = resolveCurrentUser(principal);
        Optional<EpisodeProgress> updated = episodeService.toggleEpisodeCheckpointAndGet(
                currentUser.getId(), seriesId, seasonNumber, episodeNumber);
        if (updated.isEmpty() && !episodeRepository.seriesExists(seriesId)) {
            redirectAttributes.addFlashAttribute("errorMessage", "TV series not found.");
            return "redirect:/episodes";
        }

        String label = updated.map(EpisodeProgress::getCheckpointLabel).orElse("unchanged");
        redirectAttributes.addFlashAttribute("successMessage", "Checkpoint updated: " + label + ".");
        return resolveReturnRedirect(seriesId, returnTo);
    }

    @PostMapping("/{seriesId}/next")
    public String advanceNextEpisode(@PathVariable Long seriesId,
                                     @RequestParam(defaultValue = "tracker") String returnTo,
                                     Principal principal,
                                     RedirectAttributes redirectAttributes) {
        User currentUser = resolveCurrentUser(principal);
        Optional<EpisodeProgress> updated = episodeService.advanceNextEpisodeAndGet(currentUser.getId(), seriesId);
        if (updated.isEmpty() && !episodeRepository.seriesExists(seriesId)) {
            redirectAttributes.addFlashAttribute("errorMessage", "TV series not found.");
            return "redirect:/episodes";
        }

        String label = updated.map(EpisodeProgress::getCheckpointLabel).orElse("Not started");
        redirectAttributes.addFlashAttribute("successMessage", "Progress updated to " + label + ".");
        return resolveReturnRedirect(seriesId, returnTo);
    }

    @PostMapping("/{seriesId}/settings")
    public String updateSettings(@PathVariable Long seriesId,
                                 @RequestParam(defaultValue = "WATCHING") String watchStatus,
                                 @RequestParam(required = false)
                                 @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate targetFinishDate,
                                 Principal principal,
                                 RedirectAttributes redirectAttributes) {
        User currentUser = resolveCurrentUser(principal);
        if (!episodeService.updateSettingsIfSeriesExists(currentUser.getId(), seriesId, watchStatus, targetFinishDate)) {
            redirectAttributes.addFlashAttribute("errorMessage", "TV series not found.");
            return "redirect:/episodes";
        }

        redirectAttributes.addFlashAttribute("successMessage", "Watch status and target finish date saved.");
        return "redirect:/episodes/" + seriesId;
    }

    @PostMapping("/{seriesId}/sync")
    public String syncFromTmdb(@PathVariable Long seriesId,
                               Principal principal,
                               RedirectAttributes redirectAttributes) {
        resolveCurrentUser(principal);
        Optional<MediaItem> seriesOpt = episodeRepository.findSeriesById(seriesId);
        if (seriesOpt.isEmpty()) {
            redirectAttributes.addFlashAttribute("errorMessage", "TV series not found.");
            return "redirect:/episodes";
        }

        SyncResult result = episodeTmdbSyncService.syncEpisodesForSeries(seriesOpt.get());
        if (result.isSuccess()) {
            redirectAttributes.addFlashAttribute("successMessage", result.getMessage());
        } else {
            redirectAttributes.addFlashAttribute("warningMessage", result.getMessage());
        }
        return "redirect:/episodes/" + seriesId;
    }

    @PostMapping("/{seriesId}/reset")
    public String resetProgress(@PathVariable Long seriesId,
                                Principal principal,
                                RedirectAttributes redirectAttributes) {
        User currentUser = resolveCurrentUser(principal);
        if (!episodeService.resetProgressIfSeriesExists(currentUser.getId(), seriesId)) {
            redirectAttributes.addFlashAttribute("errorMessage", "TV series not found.");
            return "redirect:/episodes";
        }

        redirectAttributes.addFlashAttribute("successMessage", "Progress reset to Not started.");
        return "redirect:/episodes/" + seriesId;
    }

    @PostMapping("/{seriesId}/remove")
    public String removeTracking(@PathVariable Long seriesId,
                                 Principal principal,
                                 RedirectAttributes redirectAttributes) {
        User currentUser = resolveCurrentUser(principal);
        episodeService.removeTracking(currentUser.getId(), seriesId);
        redirectAttributes.addFlashAttribute("successMessage", "Series removed from your episode tracker.");
        return "redirect:/episodes";
    }

    private User resolveCurrentUser(Principal principal) {
        if (principal == null || principal.getName() == null) {
            throw new IllegalStateException("Authenticated user not found");
        }
        return userRepository.findByEmail(UserRepository.normalizeEmail(principal.getName()))
                .orElseThrow(() -> new IllegalStateException("Authenticated user not found"));
    }

    private String resolveReturnRedirect(Long seriesId, String returnTo) {
        if ("dashboard".equalsIgnoreCase(returnTo)) {
            return "redirect:/episodes";
        }
        return "redirect:/episodes/" + seriesId;
    }
}
