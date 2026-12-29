package com.cinecircle.controller;

import com.cinecircle.model.DiscussionViewModels.HubPageView;
import com.cinecircle.model.DiscussionViewModels.MutationResult;
import com.cinecircle.model.DiscussionViewModels.ThreadPageView;
import com.cinecircle.model.EpisodeProgress;
import com.cinecircle.model.MediaItem;
import com.cinecircle.model.User;
import com.cinecircle.repository.MediaItemRepository;
import com.cinecircle.repository.UserRepository;
import com.cinecircle.service.EpisodeService;
import com.cinecircle.service.EpisodeTmdbSyncService;
import com.cinecircle.service.EpisodeTmdbSyncService.SyncResult;
import com.cinecircle.service.SpoilerGuardService;
import com.cinecircle.service.SpoilerGuardService.PostShieldOutcome;
import jakarta.servlet.http.HttpSession;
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
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * Spring MVC controller for Feature F16 (Spoiler-Locked Episode &amp; Ending Discussion Threads).
 */
@Controller
@RequestMapping("/discussions")
public class DiscussionController {

    static final String SESSION_PEEKED_POSTS = "cc_f16_peeked_posts";
    static final String SESSION_CONFIRMED_MOVIES = "cc_f16_confirmed_movies";
    private static final int MAX_SESSION_SET_SIZE = 100;

    private final SpoilerGuardService spoilerGuardService;
    private final EpisodeService episodeService;
    private final EpisodeTmdbSyncService episodeTmdbSyncService;
    private final MediaItemRepository mediaItemRepository;
    private final UserRepository userRepository;

    public DiscussionController(SpoilerGuardService spoilerGuardService,
                                EpisodeService episodeService,
                                EpisodeTmdbSyncService episodeTmdbSyncService,
                                MediaItemRepository mediaItemRepository,
                                UserRepository userRepository) {
        this.spoilerGuardService = spoilerGuardService;
        this.episodeService = episodeService;
        this.episodeTmdbSyncService = episodeTmdbSyncService;
        this.mediaItemRepository = mediaItemRepository;
        this.userRepository = userRepository;
    }

    @GetMapping
    public String hub(@RequestParam(required = false) String scope,
                      @RequestParam(defaultValue = "recent") String sort,
                      @RequestParam(required = false) String q,
                      @RequestParam(defaultValue = "1") int page,
                      Principal principal,
                      Model model) {
        User currentUser = resolveCurrentUser(principal);
        HubPageView hub = spoilerGuardService.getHubPage(currentUser.getId(), scope, sort, q, page);
        model.addAttribute("hub", hub);
        return "discussions/hub";
    }

    @GetMapping("/media/{mediaId}")
    public String thread(@PathVariable Long mediaId,
                         @RequestParam(defaultValue = SpoilerGuardService.ROOM_SAFE) String room,
                         @RequestParam(required = false) Long editPostId,
                         Principal principal,
                         HttpSession session,
                         Model model,
                         RedirectAttributes redirectAttributes) {
        User currentUser = resolveCurrentUser(principal);
        Set<Long> peekedPosts = readBoundedSet(session, SESSION_PEEKED_POSTS);
        Set<Long> confirmedMovies = readBoundedSet(session, SESSION_CONFIRMED_MOVIES);

        Optional<ThreadPageView> viewOpt = spoilerGuardService.getThreadPage(
                currentUser.getId(), mediaId, room, peekedPosts, confirmedMovies, editPostId);
        if (viewOpt.isEmpty()) {
            redirectAttributes.addFlashAttribute("errorMessage", "Movie or TV series not found.");
            return "redirect:/discussions";
        }

        model.addAttribute("thread", viewOpt.get());
        return "discussions/thread";
    }

    @PostMapping("/media/{mediaId}/posts")
    public String createPost(@PathVariable Long mediaId,
                             @RequestParam String checkpointKey,
                             @RequestParam String content,
                             @RequestParam(defaultValue = "false") boolean autoUpdateProgress,
                             @RequestParam(defaultValue = "false") boolean confirmWatchedEnding,
                             @RequestParam(defaultValue = SpoilerGuardService.ROOM_SAFE) String returnRoom,
                             Principal principal,
                             HttpSession session,
                             RedirectAttributes redirectAttributes) {
        return createPostWithShieldAction(mediaId, checkpointKey, content, autoUpdateProgress,
                confirmWatchedEnding, returnRoom, null, principal, session, redirectAttributes);
    }

    @PostMapping(value = "/media/{mediaId}/posts", params = "shieldAction")
    public String createPostWithShieldAction(@PathVariable Long mediaId,
                                             @RequestParam String checkpointKey,
                                             @RequestParam String content,
                                             @RequestParam(defaultValue = "false") boolean autoUpdateProgress,
                                             @RequestParam(defaultValue = "false") boolean confirmWatchedEnding,
                                             @RequestParam(defaultValue = SpoilerGuardService.ROOM_SAFE) String returnRoom,
                                             @RequestParam(required = false) String shieldAction,
                                             Principal principal,
                                             HttpSession session,
                                             RedirectAttributes redirectAttributes) {
        User currentUser = resolveCurrentUser(principal);
        Set<Long> confirmedMovies = new LinkedHashSet<>(readBoundedSet(session, SESSION_CONFIRMED_MOVIES));
        boolean acknowledge = "confirm".equalsIgnoreCase(shieldAction);

        PostShieldOutcome outcome = spoilerGuardService.createPostWithShield(
                currentUser,
                mediaId,
                checkpointKey,
                content,
                autoUpdateProgress,
                confirmWatchedEnding,
                acknowledge,
                confirmedMovies
        );

        writeBoundedSet(session, SESSION_CONFIRMED_MOVIES, confirmedMovies);
        MutationResult result = outcome.result();

        if (outcome.needsRiskConfirmation()) {
            redirectAttributes.addFlashAttribute("riskNudgeMessage", outcome.nudgeMessage());
            redirectAttributes.addFlashAttribute("draftContent", content);
            redirectAttributes.addFlashAttribute("draftCheckpointKey", checkpointKey);
            return buildThreadRedirect(mediaId, sanitizeRoomParam(returnRoom), null, "f16-composer");
        }

        if (!result.success()) {
            redirectAttributes.addFlashAttribute("errorMessage", result.message());
            redirectAttributes.addFlashAttribute("draftContent", content);
            redirectAttributes.addFlashAttribute("draftCheckpointKey", checkpointKey);
            return buildThreadRedirect(mediaId, sanitizeRoomParam(returnRoom), null, "f16-composer");
        }

        redirectAttributes.addFlashAttribute("successMessage", result.message());
        String roomAfterPost = SpoilerGuardService.ROOM_SAFE.equalsIgnoreCase(returnRoom)
                ? SpoilerGuardService.ROOM_SAFE
                : result.targetRoomKey();
        String anchor = result.postId() != null ? "post-" + result.postId() : null;
        return buildThreadRedirect(mediaId, roomAfterPost, null, anchor);
    }

    @PostMapping("/media/{mediaId}/posts/{postId}/edit")
    public String editOwnPost(@PathVariable Long mediaId,
                              @PathVariable Long postId,
                              @RequestParam String checkpointKey,
                              @RequestParam String content,
                              @RequestParam(defaultValue = SpoilerGuardService.ROOM_SAFE) String returnRoom,
                              Principal principal,
                              RedirectAttributes redirectAttributes) {
        User currentUser = resolveCurrentUser(principal);
        MutationResult result = spoilerGuardService.updateOwnPost(
                currentUser.getId(), mediaId, postId, checkpointKey, content);

        if (!result.success()) {
            redirectAttributes.addFlashAttribute("errorMessage", result.message());
            return buildThreadRedirect(mediaId, sanitizeRoomParam(returnRoom), postId, "post-" + postId);
        }

        redirectAttributes.addFlashAttribute("successMessage", result.message());
        String nextRoom = SpoilerGuardService.ROOM_SAFE.equalsIgnoreCase(returnRoom)
                ? SpoilerGuardService.ROOM_SAFE
                : result.targetRoomKey();
        return buildThreadRedirect(mediaId, nextRoom, null, "post-" + postId);
    }

    @PostMapping("/media/{mediaId}/posts/{postId}/delete")
    public String deleteOwnPost(@PathVariable Long mediaId,
                                @PathVariable Long postId,
                                @RequestParam(defaultValue = SpoilerGuardService.ROOM_SAFE) String returnRoom,
                                Principal principal,
                                RedirectAttributes redirectAttributes) {
        User currentUser = resolveCurrentUser(principal);
        MutationResult result = spoilerGuardService.deleteOwnPost(
                currentUser.getId(), mediaId, postId, returnRoom);

        if (result.success()) {
            redirectAttributes.addFlashAttribute("successMessage", result.message());
        } else {
            redirectAttributes.addFlashAttribute("errorMessage", result.message());
        }
        return buildThreadRedirect(mediaId, sanitizeRoomParam(returnRoom), null, null);
    }

    @PostMapping("/media/{mediaId}/posts/{postId}/peek")
    public String peekPost(@PathVariable Long mediaId,
                           @PathVariable Long postId,
                           @RequestParam(defaultValue = SpoilerGuardService.ROOM_SAFE) String returnRoom,
                           Principal principal,
                           HttpSession session,
                           RedirectAttributes redirectAttributes) {
        resolveCurrentUser(principal);
        Set<Long> peeked = new LinkedHashSet<>(readBoundedSet(session, SESSION_PEEKED_POSTS));
        peeked.remove(postId);
        peeked.add(postId);
        writeBoundedSet(session, SESSION_PEEKED_POSTS, peeked);

        redirectAttributes.addFlashAttribute("infoMessage",
                "Spoiler revealed for this session (your saved watch progress was not changed).");
        return buildThreadRedirect(mediaId, sanitizeRoomParam(returnRoom), null, "post-" + postId);
    }

    @PostMapping("/media/{mediaId}/posts/{postId}/unpeek")
    public String unpeekPost(@PathVariable Long mediaId,
                             @PathVariable Long postId,
                             @RequestParam(defaultValue = SpoilerGuardService.ROOM_SAFE) String returnRoom,
                             Principal principal,
                             HttpSession session) {
        resolveCurrentUser(principal);
        Set<Long> peeked = new LinkedHashSet<>(readBoundedSet(session, SESSION_PEEKED_POSTS));
        if (peeked.remove(postId)) {
            writeBoundedSet(session, SESSION_PEEKED_POSTS, peeked);
        }
        return buildThreadRedirect(mediaId, sanitizeRoomParam(returnRoom), null, "post-" + postId);
    }

    @PostMapping("/media/{mediaId}/catch-up")
    public String catchUpProgress(@PathVariable Long mediaId,
                                  @RequestParam int seasonNumber,
                                  @RequestParam int episodeNumber,
                                  @RequestParam(defaultValue = SpoilerGuardService.ROOM_SAFE) String returnRoom,
                                  Principal principal,
                                  RedirectAttributes redirectAttributes) {
        User currentUser = resolveCurrentUser(principal);
        MutationResult result = spoilerGuardService.catchUpSeriesProgressMonotonic(
                currentUser.getId(), mediaId, seasonNumber, episodeNumber);

        if (result.success()) {
            redirectAttributes.addFlashAttribute("successMessage", result.message());
        } else {
            redirectAttributes.addFlashAttribute("errorMessage", result.message());
        }
        return buildThreadRedirect(mediaId, sanitizeRoomParam(returnRoom), null, null);
    }

    @PostMapping("/media/{mediaId}/next-episode")
    public String unlockNextEpisode(@PathVariable Long mediaId,
                                    @RequestParam(defaultValue = SpoilerGuardService.ROOM_SAFE) String returnRoom,
                                    Principal principal,
                                    RedirectAttributes redirectAttributes) {
        User currentUser = resolveCurrentUser(principal);
        Optional<EpisodeProgress> updated = episodeService.advanceNextEpisodeAndGet(currentUser.getId(), mediaId);
        if (updated.isEmpty()) {
            redirectAttributes.addFlashAttribute("warningMessage",
                    "Load episodes from TMDB first before advancing episode progress.");
        } else {
            redirectAttributes.addFlashAttribute("successMessage",
                    "Tracker advanced to " + updated.get().getCheckpointLabel() + " — new episode comments unlocked!");
        }
        return buildThreadRedirect(mediaId, sanitizeRoomParam(returnRoom), null, null);
    }

    @PostMapping("/media/{mediaId}/sync-episodes")
    public String syncSeriesEpisodes(@PathVariable Long mediaId,
                                     @RequestParam(defaultValue = SpoilerGuardService.ROOM_SAFE) String returnRoom,
                                     Principal principal,
                                     RedirectAttributes redirectAttributes) {
        resolveCurrentUser(principal);
        Optional<MediaItem> mediaOpt = mediaItemRepository.findById(mediaId);
        if (mediaOpt.isEmpty() || !spoilerGuardService.isSeriesMedia(mediaOpt.get())) {
            redirectAttributes.addFlashAttribute("errorMessage", "TV series not found.");
            return "redirect:/discussions";
        }

        SyncResult syncResult = episodeTmdbSyncService.syncEpisodesForSeries(mediaOpt.get());
        if (syncResult.isSuccess()) {
            redirectAttributes.addFlashAttribute("successMessage", syncResult.getMessage());
        } else {
            redirectAttributes.addFlashAttribute("warningMessage", syncResult.getMessage());
        }
        return buildThreadRedirect(mediaId, sanitizeRoomParam(returnRoom), null, null);
    }

    private User resolveCurrentUser(Principal principal) {
        if (principal == null || principal.getName() == null) {
            throw new IllegalStateException("Authenticated user not found");
        }
        return userRepository.findByEmail(UserRepository.normalizeEmail(principal.getName()))
                .orElseThrow(() -> new IllegalStateException("Authenticated user not found"));
    }

    private static Set<Long> readBoundedSet(HttpSession session, String key) {
        if (session == null) {
            return Collections.emptySet();
        }
        Object raw = session.getAttribute(key);
        if (!(raw instanceof Set<?> rawSet) || rawSet.isEmpty()) {
            return Collections.emptySet();
        }
        Set<Long> copy = new LinkedHashSet<>();
        for (Object item : rawSet) {
            if (item instanceof Long val) {
                copy.add(val);
            }
        }
        return Collections.unmodifiableSet(copy);
    }

    private static void writeBoundedSet(HttpSession session, String key, Set<Long> values) {
        if (session == null) {
            return;
        }
        LinkedHashSet<Long> trimmed = new LinkedHashSet<>(values);
        while (trimmed.size() > MAX_SESSION_SET_SIZE) {
            Iterator<Long> it = trimmed.iterator();
            if (it.hasNext()) {
                it.next();
                it.remove();
            }
        }
        session.setAttribute(key, trimmed);
    }

    private static String sanitizeRoomParam(String rawRoom) {
        if (rawRoom == null || rawRoom.isBlank()) {
            return SpoilerGuardService.ROOM_SAFE;
        }
        String norm = rawRoom.trim().toUpperCase(Locale.ROOT);
        if (norm.length() > 16 || !norm.matches("^[A-Z0-9]+$")) {
            return SpoilerGuardService.ROOM_SAFE;
        }
        return norm;
    }

    private static String buildThreadRedirect(Long mediaId, String room, Long editPostId, String fragment) {
        UriComponentsBuilder builder = UriComponentsBuilder.fromPath("/discussions/media/{mediaId}");
        if (room != null && !room.isBlank() && !SpoilerGuardService.ROOM_SAFE.equalsIgnoreCase(room)) {
            builder.queryParam("room", room);
        }
        if (editPostId != null) {
            builder.queryParam("editPostId", editPostId);
        }
        if (fragment != null && !fragment.isBlank()) {
            builder.fragment(fragment);
        }
        return "redirect:" + builder.buildAndExpand(mediaId).encode().toUriString();
    }
}
