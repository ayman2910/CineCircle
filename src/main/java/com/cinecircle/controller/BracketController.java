package com.cinecircle.controller;

import com.cinecircle.service.BracketService;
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

/**
 * Spring MVC controller for Feature F19 (showdown brackets).
 * Routing only: the rules live in BracketService.
 */
@Controller
@RequestMapping("/brackets")
public class BracketController {

    private final BracketService bracketService;

    public BracketController(BracketService bracketService) {
        this.bracketService = bracketService;
    }

    @GetMapping
    public String showPage(Model model) {
        model.addAttribute("page", bracketService.getPage());
        return "brackets/index";
    }

    @PostMapping("/{matchupId}/vote")
    public String vote(@PathVariable Long matchupId,
                       @RequestParam(required = false) String side,
                       RedirectAttributes redirectAttributes) {
        try {
            redirectAttributes.addFlashAttribute("successMessage", bracketService.vote(matchupId, side));
        } catch (IllegalArgumentException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return "redirect:/brackets";
    }

    @PostMapping("/start-over")
    public String startOver(RedirectAttributes redirectAttributes) {
        bracketService.startOver();
        redirectAttributes.addFlashAttribute("successMessage", "Bracket cleared. Round 1 starts again.");
        return "redirect:/brackets";
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public String handleInvalidParameterType(RedirectAttributes redirectAttributes) {
        redirectAttributes.addFlashAttribute("errorMessage", "That match does not exist.");
        return "redirect:/brackets";
    }
}
