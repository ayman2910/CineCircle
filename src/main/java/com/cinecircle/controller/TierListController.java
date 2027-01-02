package com.cinecircle.controller;

import com.cinecircle.model.TierListViewModels.ActionResult;
import com.cinecircle.model.TierListViewModels.ListDetail;
import com.cinecircle.model.TierListViewModels.MediaOption;
import com.cinecircle.model.User;
import com.cinecircle.repository.UserRepository;
import com.cinecircle.service.TierListService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.TransactionException;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.security.Principal;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Spring MVC controller for Feature F9 (Custom Ranked Lists &amp; Tier-List Builder).
 */
@Controller
@RequestMapping(TierListController.BASE_PATH)
public class TierListController {

    public static final String BASE_PATH = "/lists";

    private static final Logger log = LoggerFactory.getLogger(TierListController.class);
    private static final List<String> LIST_TYPES = List.of("RANKED", "TIER");
    private static final String FLASH_SUCCESS = "flashMessage";
    private static final String FLASH_ERROR = "errorMessage";
    private static final String DB_ERROR_MESSAGE = "Something went wrong while accessing your lists. Please try again.";

    private final UserRepository userRepository;
    private final TierListService tierListService;

    public TierListController(UserRepository userRepository, TierListService tierListService) {
        this.userRepository = userRepository;
        this.tierListService = tierListService;
    }

    @GetMapping({"", "/"})
    public String index(Principal principal, Model model) {
        Long currentUserId = null;
        try {
            User currentUser = resolveCurrentUser(principal);
            currentUserId = currentUser.getId();
            model.addAttribute("myLists", tierListService.getMyLists(currentUserId));
            model.addAttribute("communityLists", tierListService.getCommunityLists(currentUserId));
        } catch (DataAccessException | TransactionException ex) {
            log.error("Database error loading tier lists index", ex);
            model.addAttribute("myLists", List.of());
            model.addAttribute("communityLists", List.of());
            model.addAttribute(FLASH_ERROR, DB_ERROR_MESSAGE);
        }

        model.addAttribute("listTypes", LIST_TYPES);
        model.addAttribute("maxLists", TierListService.MAX_LISTS_PER_USER);
        model.addAttribute("currentUserId", currentUserId);
        return "tierlists/index";
    }

    @GetMapping("/{id:\\d+}")
    public String detail(@PathVariable("id") long id,
                         @RequestParam(required = false) String q,
                         Principal principal,
                         Model model,
                         RedirectAttributes redirectAttributes) {
        try {
            User currentUser = resolveCurrentUser(principal);
            long currentUserId = currentUser.getId();
            Optional<ListDetail> detailOpt = tierListService.getDetail(id, currentUserId);
            if (detailOpt.isEmpty()) {
                redirectAttributes.addFlashAttribute(FLASH_ERROR, "List not found.");
                return "redirect:" + BASE_PATH;
            }

            ListDetail detail = detailOpt.get();
            boolean owner = Objects.equals(detail.getSummary().getCreatorId(), currentUserId);
            String searchTerm = q == null ? "" : q.trim();
            List<MediaOption> searchResults = tierListService.searchMedia(q, detail, currentUserId);

            model.addAttribute("detail", detail);
            model.addAttribute("owner", owner);
            model.addAttribute("tierOrder", TierListService.TIERS);
            model.addAttribute("searchTerm", searchTerm);
            model.addAttribute("searchResults", searchResults);
            model.addAttribute("maxItems", TierListService.MAX_ITEMS_PER_LIST);
            model.addAttribute("currentUserId", currentUserId);
            return "tierlists/detail";
        } catch (DataAccessException | TransactionException ex) {
            log.error("Database error loading list {}", id, ex);
            redirectAttributes.addFlashAttribute(FLASH_ERROR, DB_ERROR_MESSAGE);
            return "redirect:" + BASE_PATH;
        }
    }

    @PostMapping("/create")
    public String create(@RequestParam(required = false) String title,
                         @RequestParam(required = false) String listType,
                         Principal principal,
                         RedirectAttributes redirectAttributes) {
        try {
            User currentUser = resolveCurrentUser(principal);
            ActionResult result = tierListService.createList(currentUser.getId(), title, listType);
            if (result.isOk() && result.getId() != null) {
                redirectAttributes.addFlashAttribute(FLASH_SUCCESS, result.getMessage());
                return "redirect:" + BASE_PATH + "/" + result.getId();
            }
            redirectAttributes.addFlashAttribute(FLASH_ERROR, result.getMessage());
        } catch (DataAccessException | TransactionException ex) {
            log.error("Database error creating list", ex);
            redirectAttributes.addFlashAttribute(FLASH_ERROR, DB_ERROR_MESSAGE);
        }
        return "redirect:" + BASE_PATH;
    }

    @PostMapping("/{id:\\d+}/items")
    public String addItem(@PathVariable("id") long id,
                          @RequestParam(required = false) Long mediaId,
                          @RequestParam(required = false) String q,
                          Principal principal,
                          RedirectAttributes redirectAttributes) {
        try {
            User currentUser = resolveCurrentUser(principal);
            long targetMediaId = mediaId != null ? mediaId : 0L;
            ActionResult result = tierListService.addItem(id, targetMediaId, currentUser.getId());
            applyFlash(redirectAttributes, result);
        } catch (DataAccessException | TransactionException ex) {
            log.error("Database error adding item {} to list {}", mediaId, id, ex);
            redirectAttributes.addFlashAttribute(FLASH_ERROR, DB_ERROR_MESSAGE);
        }
        if (q != null && !q.isBlank()) {
            redirectAttributes.addAttribute("q", q.trim());
        }
        return "redirect:" + BASE_PATH + "/" + id;
    }

    @PostMapping("/{id:\\d+}/items/{itemId:\\d+}/remove")
    public String removeItem(@PathVariable("id") long id,
                             @PathVariable("itemId") long itemId,
                             Principal principal,
                             RedirectAttributes redirectAttributes) {
        try {
            User currentUser = resolveCurrentUser(principal);
            ActionResult result = tierListService.removeItem(id, itemId, currentUser.getId());
            applyFlash(redirectAttributes, result);
        } catch (DataAccessException | TransactionException ex) {
            log.error("Database error removing item {} from list {}", itemId, id, ex);
            redirectAttributes.addFlashAttribute(FLASH_ERROR, DB_ERROR_MESSAGE);
        }
        return "redirect:" + BASE_PATH + "/" + id;
    }

    @PostMapping("/{id:\\d+}/items/{itemId:\\d+}/move")
    public String moveItem(@PathVariable("id") long id,
                           @PathVariable("itemId") long itemId,
                           @RequestParam(required = false) String direction,
                           Principal principal,
                           RedirectAttributes redirectAttributes) {
        try {
            User currentUser = resolveCurrentUser(principal);
            ActionResult result = tierListService.moveItem(id, itemId, direction, currentUser.getId());
            applyFlash(redirectAttributes, result);
        } catch (DataAccessException | TransactionException ex) {
            log.error("Database error moving item {} in list {}", itemId, id, ex);
            redirectAttributes.addFlashAttribute(FLASH_ERROR, DB_ERROR_MESSAGE);
        }
        return "redirect:" + BASE_PATH + "/" + id;
    }

    @PostMapping("/{id:\\d+}/items/{itemId:\\d+}/tier")
    public String setTier(@PathVariable("id") long id,
                          @PathVariable("itemId") long itemId,
                          @RequestParam(required = false) String tier,
                          Principal principal,
                          RedirectAttributes redirectAttributes) {
        try {
            User currentUser = resolveCurrentUser(principal);
            ActionResult result = tierListService.setTier(id, itemId, tier, currentUser.getId());
            applyFlash(redirectAttributes, result);
        } catch (DataAccessException | TransactionException ex) {
            log.error("Database error updating tier for item {} in list {}", itemId, id, ex);
            redirectAttributes.addFlashAttribute(FLASH_ERROR, DB_ERROR_MESSAGE);
        }
        return "redirect:" + BASE_PATH + "/" + id;
    }

    @PostMapping("/{id:\\d+}/clone")
    public String cloneList(@PathVariable("id") long id,
                            Principal principal,
                            RedirectAttributes redirectAttributes) {
        try {
            User currentUser = resolveCurrentUser(principal);
            ActionResult result = tierListService.cloneList(id, currentUser.getId());
            if (result.isOk() && result.getId() != null) {
                redirectAttributes.addFlashAttribute(FLASH_SUCCESS, result.getMessage());
                return "redirect:" + BASE_PATH + "/" + result.getId();
            }
            redirectAttributes.addFlashAttribute(FLASH_ERROR, result.getMessage());
        } catch (DataAccessException | TransactionException ex) {
            log.error("Database error cloning list {}", id, ex);
            redirectAttributes.addFlashAttribute(FLASH_ERROR, DB_ERROR_MESSAGE);
        }
        return "redirect:" + BASE_PATH + "/" + id;
    }

    @PostMapping("/{id:\\d+}/delete")
    public String deleteList(@PathVariable("id") long id,
                             Principal principal,
                             RedirectAttributes redirectAttributes) {
        try {
            User currentUser = resolveCurrentUser(principal);
            ActionResult result = tierListService.deleteList(id, currentUser.getId());
            if (result.isOk()) {
                redirectAttributes.addFlashAttribute(FLASH_SUCCESS, result.getMessage());
                return "redirect:" + BASE_PATH;
            }
            redirectAttributes.addFlashAttribute(FLASH_ERROR, result.getMessage());
        } catch (DataAccessException | TransactionException ex) {
            log.error("Database error deleting list {}", id, ex);
            redirectAttributes.addFlashAttribute(FLASH_ERROR, DB_ERROR_MESSAGE);
        }
        return "redirect:" + BASE_PATH + "/" + id;
    }

    private void applyFlash(RedirectAttributes redirectAttributes, ActionResult result) {
        if (result.isOk()) {
            redirectAttributes.addFlashAttribute(FLASH_SUCCESS, result.getMessage());
        } else {
            redirectAttributes.addFlashAttribute(FLASH_ERROR, result.getMessage());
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
