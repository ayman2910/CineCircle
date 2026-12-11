package com.cinecircle.controller;

import com.cinecircle.model.User;
import com.cinecircle.repository.UserRepository;
import com.cinecircle.service.FeedService;
import jakarta.servlet.http.HttpSession;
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
import java.util.HashSet;
import java.util.Set;

/**
 * Spring MVC controller for Feature F13 (friend activity feed and recommendation inbox).
 */
@Controller
@RequestMapping("/social")
public class FeedController {

    private static final String UPVOTED_SESSION_KEY = "f13UpvotedReplies";

    private final FeedService feedService;
    private final UserRepository userRepository;

    public FeedController(FeedService feedService, UserRepository userRepository) {
        this.feedService = feedService;
        this.userRepository = userRepository;
    }

    @GetMapping
    public String showFeed(Principal principal, Model model) {
        User currentUser = resolveCurrentUser(principal);
        model.addAttribute("currentUser", currentUser);
        model.addAttribute("page", feedService.getFeedPage(currentUser.getId()));
        return "feed/index";
    }

    @GetMapping("/prompts/new")
    public String showPromptForm(Principal principal, Model model) {
        model.addAttribute("currentUser", resolveCurrentUser(principal));
        model.addAttribute("vibes", feedService.getVibes());
        return "feed/prompt-form";
    }

    @PostMapping("/prompts")
    public String createPrompt(@RequestParam(required = false) String promptText,
                               @RequestParam(required = false) String vibe,
                               Principal principal,
                               RedirectAttributes redirectAttributes) {
        User currentUser = resolveCurrentUser(principal);
        try {
            Long promptId = feedService.createPrompt(currentUser.getId(), promptText, vibe);
            redirectAttributes.addFlashAttribute("successMessage",
                    "Your request is posted. Friends can reply now.");
            return "redirect:/social/prompts/" + promptId;
        } catch (IllegalArgumentException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
            return "redirect:/social/prompts/new";
        }
    }

    @GetMapping("/prompts/{promptId}")
    public String showPrompt(@PathVariable Long promptId,
                             Principal principal,
                             Model model,
                             RedirectAttributes redirectAttributes) {
        model.addAttribute("currentUser", resolveCurrentUser(principal));
        try {
            model.addAttribute("prompt", feedService.getPrompt(promptId));
        } catch (IllegalArgumentException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
            return "redirect:/social";
        }
        model.addAttribute("replies", feedService.getReplies(promptId));
        model.addAttribute("catalog", feedService.getCatalog());
        return "feed/prompt-detail";
    }

    @PostMapping("/prompts/{promptId}/replies")
    public String addReply(@PathVariable Long promptId,
                           @RequestParam(required = false) Long mediaId,
                           @RequestParam(required = false) String comment,
                           Principal principal,
                           RedirectAttributes redirectAttributes) {
        User currentUser = resolveCurrentUser(principal);
        try {
            feedService.addReply(promptId, currentUser.getId(), mediaId, comment);
            redirectAttributes.addFlashAttribute("successMessage", "Reply added.");
        } catch (IllegalArgumentException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
            if ("That request does not exist.".equals(ex.getMessage())) {
                return "redirect:/social";
            }
        }
        return "redirect:/social/prompts/" + promptId;
    }

    @PostMapping("/replies/{replyId}/upvote")
    public String upvote(@PathVariable Long replyId,
                         Principal principal,
                         HttpSession session,
                         RedirectAttributes redirectAttributes) {
        resolveCurrentUser(principal);
        Long promptId;
        try {
            promptId = feedService.promptIdForReply(replyId);
        } catch (IllegalArgumentException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
            return "redirect:/social";
        }

        // schema.sql is locked (there is no per-user vote table), so this is a
        // session-only guard: one upvote from this browser session per reply.
        @SuppressWarnings("unchecked")
        Set<Long> upvoted = (Set<Long>) session.getAttribute(UPVOTED_SESSION_KEY);
        if (upvoted == null) {
            upvoted = new HashSet<>();
            session.setAttribute(UPVOTED_SESSION_KEY, upvoted);
        }
        if (!upvoted.add(replyId)) {
            redirectAttributes.addFlashAttribute("errorMessage", "You already upvoted this.");
            return "redirect:/social/prompts/" + promptId;
        }

        feedService.upvote(replyId);
        redirectAttributes.addFlashAttribute("successMessage", "Upvoted.");
        return "redirect:/social/prompts/" + promptId;
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public String handleInvalidParameterType(RedirectAttributes redirectAttributes) {
        redirectAttributes.addFlashAttribute("errorMessage", "That request does not exist.");
        return "redirect:/social";
    }

    private User resolveCurrentUser(Principal principal) {
        if (principal == null || principal.getName() == null) {
            throw new IllegalStateException("Authenticated user not found");
        }
        return userRepository.findByEmail(UserRepository.normalizeEmail(principal.getName()))
                .orElseThrow(() -> new IllegalStateException("Authenticated user not found"));
    }
}
