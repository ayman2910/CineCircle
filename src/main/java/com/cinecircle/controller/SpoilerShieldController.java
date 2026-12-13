package com.cinecircle.controller;

import com.cinecircle.model.ModerationViewModels.*;
import com.cinecircle.model.User;
import com.cinecircle.repository.UserRepository;
import com.cinecircle.service.SpoilerModerationService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.security.Principal;

/**
 * Member-facing Spring MVC controller for Feature F17 (Community Spoiler Shield &amp; Trust Center).
 * Accessible to all authenticated roles ({@code VIEWER}, {@code HOST}, {@code MODERATOR}, {@code ADMIN}).
 */
@Controller
@RequestMapping("/spoiler-shield")
public class SpoilerShieldController {

    private final SpoilerModerationService moderationService;
    private final UserRepository userRepository;

    public SpoilerShieldController(SpoilerModerationService moderationService,
                                   UserRepository userRepository) {
        this.moderationService = moderationService;
        this.userRepository = userRepository;
    }

    @GetMapping({"", "/"})
    public String showShieldHub(@RequestParam(required = false) String view,
                                Principal principal,
                                Model model) {
        User currentUser = resolveCurrentUser(principal);
        ShieldHubPageView hub = moderationService.buildMemberShieldHub(currentUser, view);
        model.addAttribute("currentUser", currentUser);
        model.addAttribute("hub", hub);
        return "moderation/shield";
    }

    @PostMapping("/report")
    public String submitSpoilerReport(@RequestParam String targetType,
                                      @RequestParam long targetId,
                                      @RequestParam(defaultValue = "OTHER_SPOILER") String reasonCategory,
                                      @RequestParam(required = false) String suggestedCheckpointKey,
                                      @RequestParam(required = false) String returnTo,
                                      Principal principal,
                                      RedirectAttributes redirectAttributes) {
        User currentUser = resolveCurrentUser(principal);
        ActionOutcome outcome = moderationService.submitSpoilerReport(
                currentUser,
                TargetType.fromString(targetType),
                targetId,
                ReasonCategory.fromString(reasonCategory),
                suggestedCheckpointKey
        );
        if (outcome.success()) {
            redirectAttributes.addFlashAttribute(
                    outcome.autoQuarantined() ? "warningMessage" : "successMessage",
                    outcome.message());
        } else {
            redirectAttributes.addFlashAttribute("errorMessage", outcome.message());
        }
        return "redirect:" + sanitizeReturnTo(returnTo, "/spoiler-shield");
    }

    @PostMapping("/quick-fix")
    public String applyQuickFix(@RequestParam String targetType,
                                @RequestParam long targetId,
                                @RequestParam(required = false) String newCheckpointKey,
                                @RequestParam(required = false) String returnTo,
                                Principal principal,
                                RedirectAttributes redirectAttributes) {
        User currentUser = resolveCurrentUser(principal);
        ActionOutcome outcome = moderationService.authorQuickFix(
                currentUser,
                TargetType.fromString(targetType),
                targetId,
                newCheckpointKey
        );
        redirectAttributes.addFlashAttribute(outcome.success() ? "successMessage" : "errorMessage", outcome.message());
        return "redirect:" + sanitizeReturnTo(returnTo, "/spoiler-shield");
    }

    public static String sanitizeReturnTo(String rawReturnTo, String fallback) {
        if (rawReturnTo == null || rawReturnTo.isBlank()) {
            return fallback;
        }
        String trimmed = rawReturnTo.trim();
        if (trimmed.startsWith("/") && !trimmed.startsWith("//") && !trimmed.contains("\r") && !trimmed.contains("\n")) {
            return trimmed;
        }
        return fallback;
    }

    private User resolveCurrentUser(Principal principal) {
        if (principal == null || principal.getName() == null) {
            throw new IllegalStateException("Authenticated user not found");
        }
        return userRepository.findByEmail(UserRepository.normalizeEmail(principal.getName()))
                .orElseThrow(() -> new IllegalStateException("Authenticated user not found"));
    }
}
