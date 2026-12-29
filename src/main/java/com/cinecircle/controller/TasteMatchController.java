package com.cinecircle.controller;

import com.cinecircle.model.TasteMatchViewModels.Comparison;
import com.cinecircle.model.TasteMatchViewModels.Member;
import com.cinecircle.model.TasteMatchViewModels.MemberMatch;
import com.cinecircle.model.TasteMatchViewModels.RatingRow;
import com.cinecircle.model.User;
import com.cinecircle.repository.UserRepository;
import com.cinecircle.service.TasteMatchService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.security.Principal;
import java.util.List;

/**
 * Spring MVC controller for Feature F11 (Friend Taste-Match Compatibility Engine).
 */
@Controller
@RequestMapping("/taste-match")
public class TasteMatchController {

    private static final Logger log = LoggerFactory.getLogger(TasteMatchController.class);

    private final TasteMatchService tasteMatchService;
    private final UserRepository userRepository;

    public TasteMatchController(TasteMatchService tasteMatchService, UserRepository userRepository) {
        this.tasteMatchService = tasteMatchService;
        this.userRepository = userRepository;
    }

    @GetMapping({"", "/"})
    public String viewTasteMatch(@RequestParam(value = "friendId", required = false) String friendId,
                                 Principal principal,
                                 Model model) {
        List<MemberMatch> members = List.of();
        Comparison comparison = null;
        Long selectedFriendId = null;
        int myRatingCount = 0;
        String errorMessage = null;

        try {
            User currentUser = resolveCurrentUser(principal);
            long currentUserId = currentUser.getId();

            List<Member> otherMembers = tasteMatchService.getOtherMembers(currentUserId);
            List<RatingRow> allRatings = tasteMatchService.getAllLatestRatings();

            for (RatingRow rating : allRatings) {
                if (rating != null && rating.getUserId() == currentUserId) {
                    myRatingCount++;
                }
            }

            members = tasteMatchService.rankMembers(currentUserId, otherMembers, allRatings);

            if (friendId != null && !friendId.isBlank()) {
                Long parsedFriendId = parseFriendId(friendId);
                if (parsedFriendId == null) {
                    errorMessage = "Please select a valid member to compare.";
                } else if (parsedFriendId == currentUserId) {
                    errorMessage = "You cannot compare taste compatibility with yourself.";
                } else {
                    Member selectedFriend = findMemberById(otherMembers, parsedFriendId);
                    if (selectedFriend == null) {
                        errorMessage = "The selected member could not be found.";
                    } else {
                        selectedFriendId = selectedFriend.getId();
                        comparison = tasteMatchService.compare(currentUserId, selectedFriend, allRatings);
                    }
                }
            }
        } catch (DataAccessException ex) {
            log.error("Failed to load taste-match data", ex);
            members = List.of();
            comparison = null;
            selectedFriendId = null;
            myRatingCount = 0;
            errorMessage = "Unable to load taste-match data right now. Please try again shortly.";
        }

        model.addAttribute("members", members);
        model.addAttribute("comparison", comparison);
        model.addAttribute("selectedFriendId", selectedFriendId);
        model.addAttribute("myRatingCount", myRatingCount);
        model.addAttribute("errorMessage", errorMessage);
        return "tastematch/index";
    }

    private User resolveCurrentUser(Principal principal) {
        if (principal == null || principal.getName() == null) {
            throw new IllegalStateException("Authenticated user not found");
        }
        return userRepository.findByEmail(UserRepository.normalizeEmail(principal.getName()))
                .orElseThrow(() -> new IllegalStateException("Authenticated user not found"));
    }

    private static Long parseFriendId(String rawFriendId) {
        try {
            return Long.parseLong(rawFriendId.trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static Member findMemberById(List<Member> members, long targetId) {
        for (Member member : members) {
            if (member != null && member.getId() == targetId) {
                return member;
            }
        }
        return null;
    }
}
