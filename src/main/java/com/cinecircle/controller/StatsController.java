package com.cinecircle.controller;

import com.cinecircle.model.User;
import com.cinecircle.model.WatchWrappedViewModels.WatchWrappedDashboard;
import com.cinecircle.repository.UserRepository;
import com.cinecircle.service.WatchWrappedService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.security.Principal;

/**
 * Spring MVC controller for Feature F10 (Personal "Watch-Wrapped" Stats &amp; Habit Dashboard).
 */
@Controller
public class StatsController {

    private final WatchWrappedService watchWrappedService;
    private final UserRepository userRepository;

    public StatsController(WatchWrappedService watchWrappedService,
                           UserRepository userRepository) {
        this.watchWrappedService = watchWrappedService;
        this.userRepository = userRepository;
    }

    @GetMapping({"/watch-wrapped", "/watch-wrapped/"})
    public String showWatchWrapped(@RequestParam(required = false) String period,
                                   @RequestParam(required = false) String year,
                                   Principal principal,
                                   Model model) {
        User currentUser = resolveCurrentUser(principal);
        WatchWrappedDashboard dashboard = watchWrappedService.buildDashboard(
                currentUser.getId(),
                currentUser.getName(),
                period,
                year
        );
        model.addAttribute("currentUser", currentUser);
        model.addAttribute("dashboard", dashboard);
        return "stats/wrapped";
    }

    @GetMapping({"/stats", "/stats/"})
    public String redirectLegacyStats() {
        return "redirect:/watch-wrapped";
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public String handleInvalidParameterType() {
        return "redirect:/watch-wrapped";
    }

    private User resolveCurrentUser(Principal principal) {
        if (principal == null || principal.getName() == null) {
            throw new IllegalStateException("Authenticated user not found");
        }
        return userRepository.findByEmail(UserRepository.normalizeEmail(principal.getName()))
                .orElseThrow(() -> new IllegalStateException("Authenticated user not found"));
    }
}
