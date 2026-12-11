package com.cinecircle.controller;

import com.cinecircle.model.FranchiseGuide;
import com.cinecircle.model.FranchiseGuideItem;
import com.cinecircle.model.User;
import com.cinecircle.repository.UserRepository;
import com.cinecircle.service.FranchiseService;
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
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Spring MVC controller for Feature F05 (Franchise &amp; Watch-Order Guide).
 *
 * <p>Only routing, request values, the session user and view names live here. Every rule is in
 * {@link FranchiseService}. Each route turns an {@code IllegalArgumentException} from the service
 * into a flash message, so the user never sees a stack trace.
 */
@Controller
@RequestMapping("/franchises")
public class FranchiseController {

    private final FranchiseService franchiseService;
    private final UserRepository userRepository;

    public FranchiseController(FranchiseService franchiseService,
                               UserRepository userRepository) {
        this.franchiseService = franchiseService;
        this.userRepository = userRepository;
    }

    /** List of all guides with title count, watched count and completion percent. */
    @GetMapping({"", "/"})
    public String listGuides(Principal principal, Model model) {
        User currentUser = resolveCurrentUser(principal);
        List<FranchiseGuide> guides = franchiseService.listGuides(currentUser.getId());

        model.addAttribute("currentUser", currentUser);
        model.addAttribute("guides", guides);
        model.addAttribute("guideCount", guides.size());
        return "franchises/list";
    }

    /** Empty form for a new guide. */
    @GetMapping("/new")
    public String showCreateForm(Principal principal, Model model) {
        model.addAttribute("currentUser", resolveCurrentUser(principal));
        model.addAttribute("guide", new FranchiseGuide());
        model.addAttribute("formTitle", "New franchise guide");
        return "franchises/form";
    }

    /** Creates the guide and opens it. */
    @PostMapping({"", "/"})
    public String createGuide(@RequestParam(required = false) String franchiseName,
                              @RequestParam(required = false) String description,
                              Principal principal,
                              RedirectAttributes redirectAttributes) {
        resolveCurrentUser(principal);
        try {
            FranchiseGuide guide = franchiseService.createGuide(franchiseName, description);
            redirectAttributes.addFlashAttribute("successMessage", "Franchise guide created.");
            return "redirect:/franchises/" + guide.getId();
        } catch (IllegalArgumentException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
            return "redirect:/franchises/new";
        }
    }

    /** One guide with its titles, in release order or chronological order. */
    @GetMapping("/{id}")
    public String showGuide(@PathVariable Long id,
                            @RequestParam(defaultValue = "release") String order,
                            @RequestParam(required = false) String query,
                            Principal principal,
                            Model model,
                            RedirectAttributes redirectAttributes) {
        User currentUser = resolveCurrentUser(principal);
        boolean chronological = isChronological(order);
        try {
            FranchiseService.GuideView view =
                    franchiseService.getGuide(id, currentUser.getId(), chronological);

            model.addAttribute("currentUser", currentUser);
            model.addAttribute("guide", view.guide());
            model.addAttribute("items", view.items());
            model.addAttribute("chronological", view.chronological());
            model.addAttribute("orderParam", view.chronological() ? "chronological" : "release");
            model.addAttribute("percent", franchiseService.completionPercent(view.guide()));
            model.addAttribute("query", query == null ? "" : query.trim());
            model.addAttribute("searchResults", franchiseService.searchCatalog(id, query));
            return "franchises/detail";
        } catch (IllegalArgumentException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
            return "redirect:/franchises";
        }
    }

    /** Form with the current values of a guide. */
    @GetMapping("/{id}/edit")
    public String showEditForm(@PathVariable Long id,
                               Principal principal,
                               Model model,
                               RedirectAttributes redirectAttributes) {
        User currentUser = resolveCurrentUser(principal);
        try {
            FranchiseGuide guide = franchiseService.getGuide(id, currentUser.getId(), false).guide();
            model.addAttribute("currentUser", currentUser);
            model.addAttribute("guide", guide);
            model.addAttribute("formTitle", "Edit franchise guide");
            return "franchises/form";
        } catch (IllegalArgumentException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
            return "redirect:/franchises";
        }
    }

    /** Saves the new name and description. */
    @PostMapping("/{id}")
    public String updateGuide(@PathVariable Long id,
                              @RequestParam(required = false) String franchiseName,
                              @RequestParam(required = false) String description,
                              Principal principal,
                              RedirectAttributes redirectAttributes) {
        resolveCurrentUser(principal);
        try {
            franchiseService.updateGuide(id, franchiseName, description);
            redirectAttributes.addFlashAttribute("successMessage", "Guide details saved.");
            return "redirect:/franchises/" + id;
        } catch (IllegalArgumentException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
            return "redirect:/franchises/" + id + "/edit";
        }
    }

    /** Deletes the guide. Its items go with it by cascade. */
    @PostMapping("/{id}/delete")
    public String deleteGuide(@PathVariable Long id,
                              Principal principal,
                              RedirectAttributes redirectAttributes) {
        resolveCurrentUser(principal);
        try {
            franchiseService.deleteGuide(id);
            redirectAttributes.addFlashAttribute("successMessage", "Franchise guide deleted.");
        } catch (IllegalArgumentException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return "redirect:/franchises";
    }

    /** Adds one or more media ids, typed as a comma separated list. */
    @PostMapping("/{id}/items")
    public String addItems(@PathVariable Long id,
                           @RequestParam(required = false) String mediaIds,
                           @RequestParam(defaultValue = "release") String order,
                           Principal principal,
                           RedirectAttributes redirectAttributes) {
        resolveCurrentUser(principal);
        List<Long> ids = parseMediaIds(mediaIds);
        if (ids.isEmpty()) {
            redirectAttributes.addFlashAttribute("errorMessage",
                    "Type at least one catalog id. Separate ids with commas.");
            return "redirect:/franchises/" + id + "?order=" + normaliseOrder(order);
        }

        try {
            int added = franchiseService.addTitles(id, ids);
            int skipped = Math.max(0, ids.size() - added);
            redirectAttributes.addFlashAttribute("successMessage",
                    added + " title(s) added, " + skipped + " skipped.");
        } catch (IllegalArgumentException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return "redirect:/franchises/" + id + "?order=" + normaliseOrder(order);
    }

    /** Removes one title from the guide. */
    @PostMapping("/{id}/items/{itemId}/delete")
    public String removeItem(@PathVariable Long id,
                             @PathVariable Long itemId,
                             @RequestParam(defaultValue = "release") String order,
                             Principal principal,
                             RedirectAttributes redirectAttributes) {
        resolveCurrentUser(principal);
        try {
            franchiseService.removeItem(id, itemId);
            redirectAttributes.addFlashAttribute("successMessage", "Title removed from the guide.");
        } catch (IllegalArgumentException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return "redirect:/franchises/" + id + "?order=" + normaliseOrder(order);
    }

    /**
     * Moves one title up or down. The browser sends only the item id and the direction. This method
     * builds the full ordered id list from the current rows, swaps the two positions and saves it.
     */
    @PostMapping("/{id}/order")
    public String moveItem(@PathVariable Long id,
                           @RequestParam(required = false) Long itemId,
                           @RequestParam(defaultValue = "up") String direction,
                           @RequestParam(defaultValue = "release") String order,
                           Principal principal,
                           RedirectAttributes redirectAttributes) {
        User currentUser = resolveCurrentUser(principal);
        boolean chronological = isChronological(order);
        String target = "redirect:/franchises/" + id + "?order=" + normaliseOrder(order);

        if (itemId == null) {
            redirectAttributes.addFlashAttribute("errorMessage", "Choose a title to move.");
            return target;
        }

        try {
            List<FranchiseGuideItem> items =
                    franchiseService.getGuide(id, currentUser.getId(), chronological).items();

            List<Long> idsInOrder = new ArrayList<>();
            for (FranchiseGuideItem item : items) {
                idsInOrder.add(item.getId());
            }

            int from = idsInOrder.indexOf(itemId);
            if (from < 0) {
                redirectAttributes.addFlashAttribute("errorMessage",
                        "Title not found in this guide.");
                return target;
            }

            boolean upwards = !"down".equalsIgnoreCase(normaliseDirection(direction));
            int to = upwards ? from - 1 : from + 1;
            if (to < 0) {
                redirectAttributes.addFlashAttribute("warningMessage",
                        "This title is already first in this order.");
                return target;
            }
            if (to >= idsInOrder.size()) {
                redirectAttributes.addFlashAttribute("warningMessage",
                        "This title is already last in this order.");
                return target;
            }

            java.util.Collections.swap(idsInOrder, from, to);
            franchiseService.saveOrder(id, idsInOrder, chronological);
            redirectAttributes.addFlashAttribute("successMessage", "Order saved.");
        } catch (IllegalArgumentException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return target;
    }

    /** A non-numeric id in the URL goes back to the list instead of an error page. */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public String handleInvalidParameterType(RedirectAttributes redirectAttributes) {
        redirectAttributes.addFlashAttribute("errorMessage", "Invalid franchise request parameter.");
        return "redirect:/franchises";
    }

    /** "chronological" or anything else. Anything else means release order. */
    private boolean isChronological(String order) {
        return order != null && "chronological".equalsIgnoreCase(order.trim());
    }

    private String normaliseOrder(String order) {
        return isChronological(order) ? "chronological" : "release";
    }

    private String normaliseDirection(String direction) {
        return "down".equalsIgnoreCase(direction) ? "down" : "up";
    }

    /**
     * Turns "12, 15,abc, 12" into [12, 15]. Blank and non-number parts are ignored, and a repeated
     * id is kept once.
     */
    private List<Long> parseMediaIds(String mediaIds) {
        Set<Long> ids = new LinkedHashSet<>();
        if (mediaIds == null) {
            return new ArrayList<>();
        }
        for (String part : mediaIds.split(",")) {
            String text = part.trim();
            if (text.isEmpty()) {
                continue;
            }
            try {
                ids.add(Long.valueOf(text));
            } catch (NumberFormatException ignored) {
                // Not a number: skip it.
            }
        }
        return new ArrayList<>(ids);
    }

    private User resolveCurrentUser(Principal principal) {
        if (principal == null || principal.getName() == null) {
            throw new IllegalStateException("Authenticated user not found");
        }
        return userRepository.findByEmail(UserRepository.normalizeEmail(principal.getName()))
                .orElseThrow(() -> new IllegalStateException("Authenticated user not found"));
    }
}
