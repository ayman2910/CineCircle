package com.cinecircle.controller;

import com.cinecircle.model.User;
import com.cinecircle.repository.UserRepository;
import com.cinecircle.service.BuddyWatchService;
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
 * Spring MVC controller for Feature F14 (buddy watch requests).
 */
@Controller
@RequestMapping("/buddy-watch")
public class BuddyWatchController {

    private final BuddyWatchService buddyWatchService;
    private final UserRepository userRepository;

    public BuddyWatchController(BuddyWatchService buddyWatchService, UserRepository userRepository) {
        this.buddyWatchService = buddyWatchService;
        this.userRepository = userRepository;
    }

    @GetMapping
    public String showPage(Principal principal, Model model) {
        User currentUser = resolveCurrentUser(principal);
        model.addAttribute("currentUser", currentUser);
        model.addAttribute("page", buddyWatchService.getPage(currentUser.getId()));
        return "buddy-watch/index";
    }

    @GetMapping("/new")
    public String showForm(Principal principal,
                           @RequestParam(required = false) Long receiverId,
                           @RequestParam(required = false) Long mediaId,
                           Model model) {
        User currentUser = resolveCurrentUser(principal);
        model.addAttribute("currentUser", currentUser);
        model.addAttribute("members", buddyWatchService.getOtherMembers(currentUser.getId()));
        model.addAttribute("catalog", buddyWatchService.getCatalog());
        model.addAttribute("selectedReceiverId", receiverId);
        model.addAttribute("selectedMediaId", mediaId);
        return "buddy-watch/form";
    }

    @PostMapping
    public String sendRequest(@RequestParam(required = false) Long receiverId,
                              @RequestParam(required = false) Long mediaId,
                              @RequestParam(required = false) String deadline,
                              Principal principal,
                              RedirectAttributes redirectAttributes) {
        User currentUser = resolveCurrentUser(principal);
        try {
            buddyWatchService.sendRequest(currentUser.getId(), receiverId, mediaId, deadline);
            redirectAttributes.addFlashAttribute("successMessage",
                    "Request sent. You will see the answer on this page.");
            return "redirect:/buddy-watch";
        } catch (IllegalArgumentException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
            return "redirect:/buddy-watch/new";
        }
    }

    @PostMapping("/{watchId}/accept")
    public String accept(@PathVariable Long watchId,
                         Principal principal,
                         RedirectAttributes redirectAttributes) {
        User currentUser = resolveCurrentUser(principal);
        try {
            buddyWatchService.accept(watchId, currentUser.getId());
            redirectAttributes.addFlashAttribute("successMessage",
                    "Request accepted. Enjoy the film together.");
        } catch (IllegalArgumentException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return "redirect:/buddy-watch";
    }

    @PostMapping("/{watchId}/decline")
    public String decline(@PathVariable Long watchId,
                          Principal principal,
                          RedirectAttributes redirectAttributes) {
        User currentUser = resolveCurrentUser(principal);
        try {
            buddyWatchService.decline(watchId, currentUser.getId());
            redirectAttributes.addFlashAttribute("successMessage", "Request declined.");
        } catch (IllegalArgumentException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return "redirect:/buddy-watch";
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public String handleInvalidParameterType(RedirectAttributes redirectAttributes) {
        redirectAttributes.addFlashAttribute("errorMessage", "That request does not exist.");
        return "redirect:/buddy-watch";
    }

    private User resolveCurrentUser(Principal principal) {
        if (principal == null || principal.getName() == null) {
            throw new IllegalStateException("Authenticated user not found");
        }
        return userRepository.findByEmail(UserRepository.normalizeEmail(principal.getName()))
                .orElseThrow(() -> new IllegalStateException("Authenticated user not found"));
    }
}
