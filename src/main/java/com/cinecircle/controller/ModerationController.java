package com.cinecircle.controller;

import com.cinecircle.model.ModerationViewModels.*;
import com.cinecircle.model.User;
import com.cinecircle.repository.UserRepository;
import com.cinecircle.service.SpoilerModerationService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.springframework.web.util.UriComponentsBuilder;

import java.security.Principal;

/**
 * Moderator &amp; Admin triage desk controller for Feature F17 ({@code /moderation/**}).
 * Protected by {@code SecurityConfig} ({@code hasAnyRole("MODERATOR", "ADMIN")}) and service role checks.
 */
@Controller
@RequestMapping("/moderation")
public class ModerationController {

    private final SpoilerModerationService moderationService;
    private final UserRepository userRepository;

    public ModerationController(SpoilerModerationService moderationService,
                                UserRepository userRepository) {
        this.moderationService = moderationService;
        this.userRepository = userRepository;
    }

    @GetMapping({"", "/"})
    public String showModeratorDesk(@RequestParam(defaultValue = "triage") String tab,
                                    @RequestParam(defaultValue = "ALL") String source,
                                    @RequestParam(required = false) String q,
                                    Principal principal,
                                    Model model) {
        User currentUser = resolveCurrentUser(principal);
        ModeratorDeskPageView desk = moderationService.buildModeratorDesk(tab, source, q);
        model.addAttribute("currentUser", currentUser);
        model.addAttribute("desk", desk);
        return "moderation/dashboard";
    }

    @PostMapping("/resolve")
    public String resolveCase(@RequestParam String targetType,
                              @RequestParam long targetId,
                              @RequestParam String verdict,
                              @RequestParam(required = false) String newCheckpointKey,
                              @RequestParam(defaultValue = "false") boolean abusiveReport,
                              @RequestParam(defaultValue = "triage") String tab,
                              @RequestParam(defaultValue = "ALL") String source,
                              @RequestParam(required = false) String q,
                              Principal principal,
                              RedirectAttributes redirectAttributes) {
        User moderator = resolveCurrentUser(principal);
        ResolutionAction action = ResolutionAction.fromString(verdict);
        if (action == ResolutionAction.MOD_DISMISSED && abusiveReport) {
            action = ResolutionAction.MOD_DISMISSED_ABUSIVE;
        }
        ActionOutcome outcome = moderationService.resolveModerationCase(
                moderator,
                TargetType.fromString(targetType),
                targetId,
                action,
                newCheckpointKey
        );
        redirectAttributes.addFlashAttribute(outcome.success() ? "successMessage" : "errorMessage", outcome.message());
        return buildDeskRedirect(tab, source, q);
    }

    @PostMapping("/high-alert/{mediaId}")
    public String updateHighAlert(@PathVariable long mediaId,
                                  @RequestParam String mode,
                                  @RequestParam(defaultValue = "14") Integer days,
                                  @RequestParam(required = false) String returnTo,
                                  Principal principal,
                                  RedirectAttributes redirectAttributes) {
        User moderator = resolveCurrentUser(principal);
        ActionOutcome outcome = moderationService.updateHighAlertPin(moderator, mediaId, mode, days);
        redirectAttributes.addFlashAttribute(outcome.success() ? "successMessage" : "errorMessage", outcome.message());
        return "redirect:" + SpoilerShieldController.sanitizeReturnTo(returnTo, "/moderation?tab=high-alert");
    }

    private static String buildDeskRedirect(String tab, String source, String q) {
        UriComponentsBuilder b = UriComponentsBuilder.fromPath("/moderation")
                .queryParam("tab", tab != null && !tab.isBlank() ? tab : "triage");
        if (source != null && !source.isBlank() && !"ALL".equalsIgnoreCase(source)) {
            b.queryParam("source", source);
        }
        if (q != null && !q.isBlank()) {
            b.queryParam("q", q.trim());
        }
        return "redirect:" + b.encode().toUriString();
    }

    private User resolveCurrentUser(Principal principal) {
        if (principal == null || principal.getName() == null) {
            throw new IllegalStateException("Authenticated user not found");
        }
        return userRepository.findByEmail(UserRepository.normalizeEmail(principal.getName()))
                .orElseThrow(() -> new IllegalStateException("Authenticated user not found"));
    }
}
