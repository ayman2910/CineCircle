package com.cinecircle.controller;

import com.cinecircle.model.ChallengeViewModels.DetailPageView;
import com.cinecircle.model.ChallengeViewModels.HubPageView;
import com.cinecircle.model.ChallengeViewModels.MutationResult;
import com.cinecircle.model.ChallengeViewModels.TrophyCabinetView;
import com.cinecircle.model.User;
import com.cinecircle.repository.UserRepository;
import com.cinecircle.service.ChallengeService;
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
 * Thin Spring MVC controller for F20 Seasonal Watch Challenges, Bingo & Trophy Cabinet (/challenges/**).
 */
@Controller
@RequestMapping("/challenges")
public class ChallengeController {

    private final ChallengeService challengeService;
    private final UserRepository userRepository;

    public ChallengeController(ChallengeService challengeService, UserRepository userRepository) {
        this.challengeService = challengeService;
        this.userRepository = userRepository;
    }

    @GetMapping({"", "/"})
    public String hub(@RequestParam(defaultValue = "live") String tab,
                      Principal principal,
                      Model model) {
        User currentUser = resolveCurrentUser(principal);
        HubPageView hub = challengeService.buildHubPage(currentUser, tab);
        model.addAttribute("hub", hub);
        model.addAttribute("currentUser", currentUser);
        return "challenges/hub";
    }

    @GetMapping("/badges")
    public String trophyCabinet(@RequestParam(required = false) Long user,
                                Principal principal,
                                Model model) {
        User currentUser = resolveCurrentUser(principal);
        TrophyCabinetView cabinet = challengeService.buildTrophyCabinet(currentUser, user);
        model.addAttribute("cabinet", cabinet);
        model.addAttribute("currentUser", currentUser);
        return "challenges/badges";
    }

    @GetMapping("/{id}")
    public String detail(@PathVariable long id,
                         @RequestParam(required = false) Integer cell,
                         Principal principal,
                         Model model,
                         RedirectAttributes redirectAttributes) {
        User currentUser = resolveCurrentUser(principal);
        Optional<DetailPageView> detailOpt = challengeService.buildDetailPage(currentUser, id, cell);
        if (detailOpt.isEmpty()) {
            redirectAttributes.addFlashAttribute("errorMessage", "Requested watch challenge could not be found.");
            return "redirect:/challenges";
        }
        model.addAttribute("detail", detailOpt.get());
        model.addAttribute("currentUser", currentUser);
        model.addAttribute("currentPath", "/challenges/" + id);
        return "challenges/detail";
    }

    @PostMapping("/{id}/join")
    public String join(@PathVariable long id,
                       @RequestParam(required = false) String returnTo,
                       Principal principal,
                       RedirectAttributes redirectAttributes) {
        User currentUser = resolveCurrentUser(principal);
        MutationResult res = challengeService.joinChallenge(currentUser, id);
        redirectAttributes.addFlashAttribute(res.success() ? "successMessage" : "warningMessage", res.message());
        return "redirect:" + sanitizeReturnTo(returnTo, "/challenges/" + id);
    }

    @PostMapping("/{id}/leave")
    public String leave(@PathVariable long id,
                        @RequestParam(required = false) String returnTo,
                        Principal principal,
                        RedirectAttributes redirectAttributes) {
        User currentUser = resolveCurrentUser(principal);
        MutationResult res = challengeService.leaveChallenge(currentUser, id);
        redirectAttributes.addFlashAttribute(res.success() ? "infoMessage" : "warningMessage", res.message());
        return "redirect:" + sanitizeReturnTo(returnTo, "/challenges/" + id);
    }

    @PostMapping("/celebrated")
    public String dismissCelebration(@RequestParam(required = false) String returnTo,
                                     Principal principal) {
        User currentUser = resolveCurrentUser(principal);
        challengeService.dismissCelebrations(currentUser);
        return "redirect:" + sanitizeReturnTo(returnTo, "/challenges");
    }

    @PostMapping("/badges/pin")
    public String pinBadge(@RequestParam int slot,
                           @RequestParam String badgeKey,
                           Principal principal,
                           RedirectAttributes redirectAttributes) {
        User currentUser = resolveCurrentUser(principal);
        MutationResult res = challengeService.pinBadge(currentUser, slot, badgeKey);
        redirectAttributes.addFlashAttribute(res.success() ? "successMessage" : "warningMessage", res.message());
        return "redirect:/challenges/badges";
    }

    @PostMapping("/badges/unpin")
    public String unpinBadge(@RequestParam int slot,
                             Principal principal,
                             RedirectAttributes redirectAttributes) {
        User currentUser = resolveCurrentUser(principal);
        MutationResult res = challengeService.unpinBadge(currentUser, slot);
        redirectAttributes.addFlashAttribute(res.success() ? "infoMessage" : "warningMessage", res.message());
        return "redirect:/challenges/badges";
    }

    @PostMapping("/{id}/duplicate")
    public String duplicateForNextSeason(@PathVariable long id,
                                         @RequestParam(required = false) String title,
                                         @RequestParam(required = false) String seasonLabel,
                                         @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
                                         @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
                                         Principal principal,
                                         RedirectAttributes redirectAttributes) {
        User currentUser = resolveCurrentUser(principal);
        Optional<Long> newIdOpt = challengeService.duplicateForNextSeason(
                currentUser, id, title, seasonLabel, startDate, endDate
        );
        if (newIdOpt.isEmpty()) {
            redirectAttributes.addFlashAttribute("errorMessage",
                    "Could not duplicate challenge. Verify moderator/admin permissions and ensure end date is not before start date.");
            return "redirect:/challenges/" + id;
        }
        redirectAttributes.addFlashAttribute("successMessage",
                "Cloned challenge into new seasonal window (" + startDate + " to " + endDate + ").");
        return "redirect:/challenges/" + newIdOpt.get();
    }

    private User resolveCurrentUser(Principal principal) {
        if (principal == null || principal.getName() == null) {
            throw new IllegalStateException("Authenticated user not found");
        }
        return userRepository.findByEmail(UserRepository.normalizeEmail(principal.getName()))
                .orElseThrow(() -> new IllegalStateException("Authenticated user not found"));
    }

    static String sanitizeReturnTo(String returnTo, String fallback) {
        if (returnTo == null || returnTo.isBlank()) {
            return fallback;
        }
        String trimmed = returnTo.trim();
        if (trimmed.startsWith("/") && !trimmed.startsWith("//") && !trimmed.contains("\r") && !trimmed.contains("\n")) {
            return trimmed;
        }
        return fallback;
    }
}
