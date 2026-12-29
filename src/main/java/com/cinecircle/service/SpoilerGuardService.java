package com.cinecircle.service;

import com.cinecircle.model.DiscussionViewModels.CheckpointRoomTab;
import com.cinecircle.model.DiscussionViewModels.DiscussionAuthorPost;
import com.cinecircle.model.DiscussionViewModels.HubMediaRollup;
import com.cinecircle.model.DiscussionViewModels.HubPageView;
import com.cinecircle.model.DiscussionViewModels.HubTitleCard;
import com.cinecircle.model.DiscussionViewModels.LockState;
import com.cinecircle.model.DiscussionViewModels.LockedRoomSummary;
import com.cinecircle.model.DiscussionViewModels.MutationResult;
import com.cinecircle.model.DiscussionViewModels.PostCardView;
import com.cinecircle.model.DiscussionViewModels.SeasonRoomGroup;
import com.cinecircle.model.DiscussionViewModels.ThreadPageView;
import com.cinecircle.model.DiscussionViewModels.UserTitleContext;
import com.cinecircle.model.Episode;
import com.cinecircle.model.EpisodeProgress;
import com.cinecircle.model.MediaItem;
import com.cinecircle.model.ModerationViewModels.PrePostEvaluation;
import com.cinecircle.model.User;
import com.cinecircle.repository.DiscussionRepository;
import com.cinecircle.repository.EpisodeRepository;
import com.cinecircle.repository.MediaItemRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Business logic for Feature F16 (Spoiler-Locked Episode &amp; Ending Discussion Threads).
 */
@Service
public class SpoilerGuardService {

    public static final String ROOM_SAFE = "SAFE";
    public static final String ROOM_SPOILER_FREE = "S00E00";
    public static final String ROOM_MOVIE_ENDING = "ENDING";

    public static final int HUB_PAGE_SIZE = 24;
    public static final int CONTINUE_SHELF_LIMIT = 6;
    public static final int MAX_POST_LENGTH = 2_000;

    private static final String TMDB_IMAGE_BASE = "https://image.tmdb.org/t/p/w500";
    private static final String TMDB_BACKDROP_BASE = "https://image.tmdb.org/t/p/w1280";
    private static final Pattern EPISODE_ROOM_PATTERN = Pattern.compile("^S(\\d{1,3})E(\\d{1,4})$");
    private static final DateTimeFormatter POST_TIME_FMT =
            DateTimeFormatter.ofPattern("MMM d, yyyy 'at' h:mm a", Locale.ENGLISH);
    private static final Map<String, String> LANGUAGE_LABELS = Map.ofEntries(
            Map.entry("bn", "Bangla"),
            Map.entry("en", "English"),
            Map.entry("hi", "Hindi"),
            Map.entry("ja", "Japanese"),
            Map.entry("ko", "Korean"),
            Map.entry("fr", "French"),
            Map.entry("es", "Spanish"),
            Map.entry("de", "German"),
            Map.entry("it", "Italian"),
            Map.entry("zh", "Chinese"),
            Map.entry("fa", "Persian"),
            Map.entry("ar", "Arabic"),
            Map.entry("tr", "Turkish"),
            Map.entry("pt", "Portuguese")
    );

    private record CheckpointCoord(int season, int episode) implements Comparable<CheckpointCoord> {
        @Override
        public int compareTo(CheckpointCoord other) {
            int s = Integer.compare(this.season, other.season);
            return s != 0 ? s : Integer.compare(this.episode, other.episode);
        }
    }

    private final DiscussionRepository discussionRepository;
    private final MediaItemRepository mediaItemRepository;
    private final EpisodeRepository episodeRepository;
    private final EpisodeTmdbSyncService episodeTmdbSyncService;
    private final SpoilerModerationService spoilerModerationService;

    public SpoilerGuardService(DiscussionRepository discussionRepository,
                               MediaItemRepository mediaItemRepository,
                               EpisodeRepository episodeRepository,
                               EpisodeTmdbSyncService episodeTmdbSyncService) {
        this(discussionRepository, mediaItemRepository, episodeRepository, episodeTmdbSyncService, null);
    }

    @Autowired
    public SpoilerGuardService(DiscussionRepository discussionRepository,
                               MediaItemRepository mediaItemRepository,
                               EpisodeRepository episodeRepository,
                               EpisodeTmdbSyncService episodeTmdbSyncService,
                               SpoilerModerationService spoilerModerationService) {
        this.discussionRepository = discussionRepository;
        this.mediaItemRepository = mediaItemRepository;
        this.episodeRepository = episodeRepository;
        this.episodeTmdbSyncService = episodeTmdbSyncService;
        this.spoilerModerationService = spoilerModerationService;
    }

    public boolean isSeriesMedia(MediaItem media) {
        if (media == null || media.getMediaType() == null) {
            return false;
        }
        String upper = media.getMediaType().trim().toUpperCase(Locale.ROOT);
        return "SERIES".equals(upper) || "TV".equals(upper);
    }

    public boolean isCheckpointUnlockedForSeries(int checkpointSeason,
                                                 int checkpointEpisode,
                                                 EpisodeProgress progress) {
        if (checkpointSeason <= 0 && checkpointEpisode <= 0) {
            return true;
        }
        if (progress == null) {
            return false;
        }
        if (progress.getWatchStatus() != null
                && "COMPLETED".equalsIgnoreCase(progress.getWatchStatus().trim())) {
            return true;
        }
        if (progress.getHighestSeason() <= 1 && progress.getHighestEpisode() <= 0) {
            return false;
        }
        return checkpointSeason < progress.getHighestSeason()
                || (checkpointSeason == progress.getHighestSeason()
                && checkpointEpisode <= progress.getHighestEpisode());
    }

    public boolean isCheckpointUnlockedForMovie(int checkpointSeason,
                                                int checkpointEpisode,
                                                boolean hasReviewedMovie,
                                                boolean sessionConfirmedEnding) {
        if (checkpointSeason <= 0 && checkpointEpisode <= 0) {
            return true;
        }
        return hasReviewedMovie || sessionConfirmedEnding;
    }

    public String resolvePosterUrl(String posterPath) {
        return resolveTmdbImageUrl(posterPath, TMDB_IMAGE_BASE);
    }

    public String resolveBackdropUrl(String backdropPath) {
        return resolveTmdbImageUrl(backdropPath, TMDB_BACKDROP_BASE);
    }

    private static String resolveTmdbImageUrl(String path, String baseUrl) {
        if (path == null || path.isBlank()) {
            return null;
        }
        String trimmed = path.trim();
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            return trimmed;
        }
        return trimmed.startsWith("/") ? baseUrl + trimmed : baseUrl + "/" + trimmed;
    }

    public static String formatLanguageLabel(String isoCode) {
        if (isoCode == null || isoCode.isBlank()) {
            return null;
        }
        String norm = isoCode.trim().toLowerCase(Locale.ROOT);
        return LANGUAGE_LABELS.getOrDefault(norm, norm.toUpperCase(Locale.ROOT));
    }

    public PostCardView evaluatePostForViewer(DiscussionAuthorPost post,
                                              MediaItem media,
                                              EpisodeProgress progress,
                                              boolean hasReviewedMovie,
                                              boolean sessionConfirmedEnding,
                                              Long viewerUserId,
                                              Set<Long> peekedPostIds,
                                              Map<String, String> episodeTitleByCode,
                                              Long editingPostId) {
        boolean isSeries = isSeriesMedia(media);
        boolean ownedByViewer = viewerUserId != null && viewerUserId.equals(post.authorId());
        boolean peeked = peekedPostIds != null && post.id() != null && peekedPostIds.contains(post.id());

        int normSeason;
        int normEpisode;
        String checkpointKey;
        String checkpointBadgeLabel;

        if (post.checkpointSeason() <= 0 && post.checkpointEpisode() <= 0) {
            normSeason = 0;
            normEpisode = 0;
            checkpointKey = ROOM_SPOILER_FREE;
            checkpointBadgeLabel = isSeries ? "Spoiler-Free General" : "Spoiler-Free / Pre-Watch";
        } else if (!isSeries) {
            normSeason = 1;
            normEpisode = 1;
            checkpointKey = ROOM_MOVIE_ENDING;
            checkpointBadgeLabel = "Ending & Plot Twists";
        } else {
            normSeason = post.checkpointSeason();
            normEpisode = post.checkpointEpisode();
            checkpointKey = formatEpisodeCode(normSeason, normEpisode);
            String epTitle = episodeTitleByCode != null ? episodeTitleByCode.get(checkpointKey) : null;
            checkpointBadgeLabel = (epTitle != null && !epTitle.isBlank())
                    ? checkpointKey + " — " + epTitle
                    : checkpointKey;
        }

        boolean naturallyUnlocked = isSeries
                ? isCheckpointUnlockedForSeries(normSeason, normEpisode, progress)
                : isCheckpointUnlockedForMovie(normSeason, normEpisode, hasReviewedMovie, sessionConfirmedEnding);

        LockState lockState;
        String visibleContent;
        String lockHeadline = null;
        String lockSubtext = null;
        boolean canCatchUpToUnlock = false;

        if (post.quarantined() && !ownedByViewer) {
            if (peeked) {
                lockState = LockState.PEEKED;
                visibleContent = post.content();
            } else {
                lockState = LockState.QUARANTINED;
                visibleContent = null;
                lockHeadline = "Quarantined by Community Spoiler Reports";
                lockSubtext = "Flagged by viewers for potential untagged spoilers. Hidden to protect your watch.";
            }
        } else if (ownedByViewer || naturallyUnlocked) {
            lockState = LockState.UNLOCKED;
            visibleContent = post.content();
        } else if (peeked) {
            lockState = LockState.PEEKED;
            visibleContent = post.content();
        } else {
            lockState = LockState.SPOILER_LOCKED;
            visibleContent = null;
            if (isSeries) {
                String viewerSpot = formatSeriesViewerSpot(progress);
                lockHeadline = "Locked: Spoilers for " + checkpointBadgeLabel;
                lockSubtext = "Your Episode Tracker is at " + viewerSpot
                        + ". Update your progress to unlock permanently, or peek once.";
                canCatchUpToUnlock = normSeason > 0 && normEpisode > 0;
            } else {
                lockHeadline = "Locked: Movie Ending & Plot Twists";
                lockSubtext = "You haven't logged a review for '" + media.getTitle()
                        + "' yet. Rate & log it to unlock permanently, or peek once.";
            }
        }

        boolean isEditing = ownedByViewer && editingPostId != null && editingPostId.equals(post.id());

        return new PostCardView(
                post.id(),
                post.authorId(),
                post.authorName(),
                computeInitials(post.authorName()),
                normalizeRoleLabel(post.authorRole()),
                ownedByViewer,
                normSeason,
                normEpisode,
                checkpointKey,
                checkpointBadgeLabel,
                lockState,
                visibleContent,
                lockHeadline,
                lockSubtext,
                canCatchUpToUnlock,
                post.reportCount(),
                post.quarantined(),
                post.createdAt(),
                formatTimestamp(post.createdAt()),
                isEditing,
                post.reportedByViewer()
        );
    }

    public HubPageView getHubPage(Long userId,
                                  String rawScope,
                                  String rawSort,
                                  String rawQuery,
                                  int requestedPage) {
        List<HubMediaRollup> rollups = discussionRepository.findHubMediaRollups(userId);
        String trimmedQuery = rawQuery != null ? rawQuery.trim() : "";
        String lowerNeedle = trimmedQuery.toLowerCase(Locale.ROOT);

        int totalActiveThreads = 0;
        int totalPostsAcrossCatalog = 0;
        int trackedOrWatchedCount = 0;

        List<HubMediaRollup> shelfCandidates = new ArrayList<>();
        List<HubTitleCard> allCards = new ArrayList<>(rollups.size());
        Map<Long, HubMediaRollup> rollupByMediaId = new LinkedHashMap<>(rollups.size() * 2);

        for (HubMediaRollup r : rollups) {
            rollupByMediaId.put(r.media().getId(), r);
            if (r.totalPosts() > 0) {
                totalActiveThreads++;
                totalPostsAcrossCatalog += r.totalPosts();
            }
            boolean isSeries = isSeriesMedia(r.media());
            boolean personalActive = isSeries
                    ? (r.hasProgressRow() && !"DROPPED".equalsIgnoreCase(nullToEmpty(r.watchStatus())))
                    : r.movieReviewed();
            if (personalActive) {
                trackedOrWatchedCount++;
                shelfCandidates.add(r);
            }
            allCards.add(buildHubCard(r, isSeries, personalActive));
        }

        String activeScope = resolveHubScope(rawScope, totalActiveThreads, !trimmedQuery.isEmpty());
        String sortBy = normalizeHubSort(rawSort);

        shelfCandidates.sort(Comparator
                .comparingInt((HubMediaRollup r) -> shelfPriorityRank(r, isSeriesMedia(r.media())))
                .thenComparing(HubMediaRollup::latestPostAt, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(Comparator.comparingInt(HubMediaRollup::totalPosts).reversed())
                .thenComparing(r -> r.media().getTitle(), String.CASE_INSENSITIVE_ORDER));

        List<HubTitleCard> shelfCards = new ArrayList<>();
        for (int i = 0; i < Math.min(CONTINUE_SHELF_LIMIT, shelfCandidates.size()); i++) {
            HubMediaRollup r = shelfCandidates.get(i);
            shelfCards.add(buildHubCard(r, isSeriesMedia(r.media()), true));
        }

        List<HubTitleCard> filtered = new ArrayList<>();
        for (HubTitleCard card : allCards) {
            if (!matchesHubScope(card, activeScope)) {
                continue;
            }
            if (!lowerNeedle.isEmpty() && !matchesSearch(card.getMedia(), lowerNeedle)) {
                continue;
            }
            filtered.add(card);
        }

        filtered.sort(buildHubCardComparator(sortBy, rollupByMediaId));

        int filteredCount = filtered.size();
        int totalPages = Math.max(1, (int) Math.ceil(filteredCount / (double) HUB_PAGE_SIZE));
        int currentPage = Math.max(1, Math.min(requestedPage, totalPages));

        List<HubTitleCard> pageSlice;
        int showingFrom;
        int showingTo;
        if (filteredCount == 0) {
            pageSlice = List.of();
            showingFrom = 0;
            showingTo = 0;
        } else {
            int start = (currentPage - 1) * HUB_PAGE_SIZE;
            int end = Math.min(start + HUB_PAGE_SIZE, filteredCount);
            pageSlice = new ArrayList<>(filtered.subList(start, end));
            showingFrom = start + 1;
            showingTo = end;
        }

        return new HubPageView(
                shelfCards,
                pageSlice,
                activeScope,
                sortBy,
                trimmedQuery,
                totalActiveThreads,
                totalPostsAcrossCatalog,
                trackedOrWatchedCount,
                filteredCount,
                currentPage,
                totalPages,
                showingFrom,
                showingTo
        );
    }

    public Optional<ThreadPageView> getThreadPage(Long userId,
                                                  Long mediaId,
                                                  String requestedRoom,
                                                  Set<Long> peekedPostIds,
                                                  Set<Long> confirmedMovieIds,
                                                  Long editingPostId) {
        if (mediaId == null) {
            return Optional.empty();
        }
        Optional<MediaItem> mediaOpt = mediaItemRepository.findById(mediaId);
        if (mediaOpt.isEmpty()) {
            return Optional.empty();
        }

        MediaItem media = mediaOpt.get();
        boolean isSeries = isSeriesMedia(media);
        UserTitleContext context = discussionRepository.findUserTitleContext(userId, mediaId);
        hydrateMediaFromContext(media, context);
        List<DiscussionAuthorPost> rawPosts = discussionRepository.findPostsWithAuthorsByMediaId(mediaId, userId);
        boolean movieConfirmedInSession = !isSeries
                && confirmedMovieIds != null
                && confirmedMovieIds.contains(mediaId);

        List<Episode> episodes = isSeries ? episodeRepository.findEpisodesBySeriesId(mediaId) : List.of();
        Map<String, String> episodeTitleByCode = new LinkedHashMap<>();
        Map<CheckpointCoord, String> allSeriesCoords = new TreeMap<>();
        for (Episode ep : episodes) {
            if (ep.getSeasonNumber() > 0 && ep.getEpisodeNumber() > 0) {
                String code = formatEpisodeCode(ep.getSeasonNumber(), ep.getEpisodeNumber());
                episodeTitleByCode.put(code, ep.getTitle());
                allSeriesCoords.put(new CheckpointCoord(ep.getSeasonNumber(), ep.getEpisodeNumber()), ep.getTitle());
            }
        }
        if (isSeries) {
            for (DiscussionAuthorPost p : rawPosts) {
                if (p.checkpointSeason() > 0 && p.checkpointEpisode() > 0) {
                    allSeriesCoords.putIfAbsent(
                            new CheckpointCoord(p.checkpointSeason(), p.checkpointEpisode()),
                            "Episode " + p.checkpointEpisode());
                }
            }
        }

        List<PostCardView> evaluatedPosts = new ArrayList<>(rawPosts.size());
        Map<String, Integer> countByRoomKey = new LinkedHashMap<>();
        Map<String, Integer> lockedCountByRoomKey = new LinkedHashMap<>();
        int unlockedPostCount = 0;
        int lockedPostCount = 0;
        PostCardView editingPost = null;

        for (DiscussionAuthorPost raw : rawPosts) {
            PostCardView card = evaluatePostForViewer(
                    raw,
                    media,
                    context.episodeProgress(),
                    context.movieReviewed(),
                    movieConfirmedInSession,
                    userId,
                    peekedPostIds,
                    episodeTitleByCode,
                    editingPostId
            );
            evaluatedPosts.add(card);
            countByRoomKey.merge(card.getCheckpointKey(), 1, Integer::sum);
            if (card.isReadable()) {
                unlockedPostCount++;
            } else {
                lockedPostCount++;
                lockedCountByRoomKey.merge(card.getCheckpointKey(), 1, Integer::sum);
            }
            if (card.isEditing()) {
                editingPost = card;
            }
        }

        String activeRoomKey = normalizeRequestedRoom(requestedRoom, isSeries, allSeriesCoords.keySet());

        CheckpointRoomTab safeForMeTab = new CheckpointRoomTab(
                ROOM_SAFE, -1, -1, "Safe For Me", "Safe For Me Right Now",
                true, unlockedPostCount, ROOM_SAFE.equals(activeRoomKey));

        CheckpointRoomTab spoilerFreeTab = new CheckpointRoomTab(
                ROOM_SPOILER_FREE, 0, 0,
                "Spoiler-Free",
                isSeries ? "Spoiler-Free General" : "Spoiler-Free / Pre-Watch",
                true,
                countByRoomKey.getOrDefault(ROOM_SPOILER_FREE, 0),
                ROOM_SPOILER_FREE.equals(activeRoomKey));

        CheckpointRoomTab movieEndingTab = null;
        List<SeasonRoomGroup> seasonGroups = new ArrayList<>();
        List<CheckpointRoomTab> composerOptions = new ArrayList<>();
        composerOptions.add(spoilerFreeTab);

        if (!isSeries) {
            boolean endingUnlocked = isCheckpointUnlockedForMovie(
                    1, 1, context.movieReviewed(), movieConfirmedInSession);
            movieEndingTab = new CheckpointRoomTab(
                    ROOM_MOVIE_ENDING, 1, 1,
                    "Ending",
                    "Ending & Plot Twists",
                    endingUnlocked,
                    countByRoomKey.getOrDefault(ROOM_MOVIE_ENDING, 0),
                    ROOM_MOVIE_ENDING.equals(activeRoomKey));
            composerOptions.add(movieEndingTab);
        } else {
            Map<Integer, List<CheckpointRoomTab>> bySeason = new LinkedHashMap<>();
            for (Map.Entry<CheckpointCoord, String> entry : allSeriesCoords.entrySet()) {
                int s = entry.getKey().season();
                int e = entry.getKey().episode();
                String code = formatEpisodeCode(s, e);
                boolean unlocked = isCheckpointUnlockedForSeries(s, e, context.episodeProgress());
                int count = countByRoomKey.getOrDefault(code, 0);
                boolean selected = code.equals(activeRoomKey);
                CheckpointRoomTab tab = new CheckpointRoomTab(
                        code, s, e, code, entry.getValue(), unlocked, count, selected);
                bySeason.computeIfAbsent(s, ignored -> new ArrayList<>()).add(tab);
                if (!episodes.isEmpty()) {
                    composerOptions.add(tab);
                }
            }
            for (Map.Entry<Integer, List<CheckpointRoomTab>> sEntry : bySeason.entrySet()) {
                int totalPostsInSeason = 0;
                int unlockedEps = 0;
                boolean hasSelected = false;
                for (CheckpointRoomTab tab : sEntry.getValue()) {
                    totalPostsInSeason += tab.getPostCount();
                    if (tab.isUnlockedForViewer()) {
                        unlockedEps++;
                    }
                    if (tab.isSelected()) {
                        hasSelected = true;
                    }
                }
                seasonGroups.add(new SeasonRoomGroup(
                        sEntry.getKey(),
                        sEntry.getValue(),
                        totalPostsInSeason,
                        unlockedEps,
                        hasSelected
                ));
            }
        }

        List<PostCardView> displayedPosts = new ArrayList<>();
        List<PostCardView> lockedAheadPosts = new ArrayList<>();
        for (PostCardView card : evaluatedPosts) {
            if (ROOM_SAFE.equals(activeRoomKey)) {
                if (card.isReadable()) {
                    displayedPosts.add(card);
                } else {
                    lockedAheadPosts.add(card);
                }
            } else if (card.getCheckpointKey().equals(activeRoomKey)) {
                displayedPosts.add(card);
            }
        }

        List<LockedRoomSummary> lockedAheadSummaries = buildLockedSummaries(
                isSeries, allSeriesCoords, lockedCountByRoomKey);

        Episode nextEpisodeToUnlock = isSeries ? findNextUnwatchedEpisode(episodes, context.episodeProgress()) : null;
        boolean fullyUnlocked = isSeries
                ? (!episodes.isEmpty() && nextEpisodeToUnlock == null)
                : (context.movieReviewed() || movieConfirmedInSession);
        boolean canSyncEpisodes = isSeries
                && episodeTmdbSyncService != null
                && episodeTmdbSyncService.hasValidTmdbId(media);

        String shieldHeadline = buildShieldHeadline(
                isSeries, context.episodeProgress(), episodes, context.movieReviewed(),
                context.userLatestScore(), movieConfirmedInSession);
        String shieldSubtext = buildShieldSubtext(
                isSeries, context.episodeProgress(), episodes, context.movieReviewed(),
                movieConfirmedInSession, unlockedPostCount, lockedPostCount);

        String defaultComposerRoom = resolveDefaultComposerRoom(
                activeRoomKey, isSeries, context.episodeProgress(), episodes,
                context.movieReviewed() || movieConfirmedInSession, composerOptions);
        boolean requireMovieConfirm = !isSeries && !context.movieReviewed() && !movieConfirmedInSession;

        return Optional.of(new ThreadPageView(
                media,
                resolvePosterUrl(media.getPosterPath()),
                resolveBackdropUrl(media.getBackdropPath()),
                formatLanguageLabel(media.getOriginalLanguage()),
                parseVibeTags(media.getVibeTags()),
                isSeries,
                context.inActiveWatchlist(),
                canSyncEpisodes,
                !episodes.isEmpty(),
                shieldHeadline,
                shieldSubtext,
                fullyUnlocked,
                nextEpisodeToUnlock,
                context.userLatestScore(),
                movieConfirmedInSession,
                activeRoomKey,
                resolveActiveRoomTitle(activeRoomKey, isSeries, episodeTitleByCode),
                safeForMeTab,
                spoilerFreeTab,
                movieEndingTab,
                seasonGroups,
                composerOptions,
                defaultComposerRoom,
                requireMovieConfirm,
                editingPost,
                displayedPosts,
                lockedAheadPosts,
                lockedAheadSummaries,
                evaluatedPosts.size(),
                unlockedPostCount,
                lockedPostCount
        ));
    }

    public record PostShieldOutcome(MutationResult result, boolean needsRiskConfirmation, String nudgeMessage) {
    }

    public PostShieldOutcome createPostWithShield(User author,
                                                  Long mediaId,
                                                  String rawCheckpointKey,
                                                  String rawContent,
                                                  boolean autoUpdateProgress,
                                                  boolean confirmWatchedEnding,
                                                  boolean acknowledgeRiskWarning,
                                                  Set<Long> confirmedMovieIdsOut) {
        if (author == null || author.getId() == null || mediaId == null) {
            return new PostShieldOutcome(new MutationResult(false, "Invalid user or media item.", ROOM_SAFE, null), false, null);
        }
        Optional<MediaItem> mediaOpt = mediaItemRepository.findById(mediaId);
        if (mediaOpt.isEmpty()) {
            return new PostShieldOutcome(new MutationResult(false, "Title not found.", ROOM_SAFE, null), false, null);
        }
        String content = sanitizeContent(rawContent);
        if (content == null) {
            return new PostShieldOutcome(
                    new MutationResult(false, "Please enter a comment between 1 and " + MAX_POST_LENGTH + " characters.", ROOM_SAFE, null),
                    false, null);
        }

        MediaItem media = mediaOpt.get();
        boolean isSeries = isSeriesMedia(media);
        UserTitleContext context = discussionRepository.findUserTitleContext(author.getId(), mediaId);
        List<Episode> episodes = isSeries ? episodeRepository.findEpisodesBySeriesId(mediaId) : List.of();

        Optional<CheckpointCoord> coordOpt = parseAndValidateCheckpoint(rawCheckpointKey, isSeries, episodes);
        if (coordOpt.isEmpty()) {
            String msg = (isSeries && episodes.isEmpty())
                    ? "Load episodes from TMDB first before tagging a specific episode, or post in Spoiler-Free General."
                    : "Invalid spoiler checkpoint selected.";
            return new PostShieldOutcome(new MutationResult(false, msg, ROOM_SPOILER_FREE, null), false, null);
        }

        CheckpointCoord coord = coordOpt.get();
        String targetRoom = toRoomKey(coord, isSeries);
        boolean isProtectedRoom = coord.season() > 0 && coord.episode() > 0;

        if (!isSeries && coord.season() > 0) {
            boolean alreadyConfirmed = confirmedMovieIdsOut != null && confirmedMovieIdsOut.contains(mediaId);
            if (!context.movieReviewed() && !alreadyConfirmed && !confirmWatchedEnding) {
                return new PostShieldOutcome(new MutationResult(
                        false,
                        "Tick \"I confirm I've watched the ending\" (or rate/review the movie) before posting in Ending & Plot Twists.",
                        ROOM_MOVIE_ENDING,
                        null), false, null);
            }
            if (confirmWatchedEnding && confirmedMovieIdsOut != null) {
                confirmedMovieIdsOut.add(mediaId);
            }
        }

        PrePostEvaluation eval = PrePostEvaluation.ALLOW;
        if (spoilerModerationService != null) {
            // Check Spoiler-Free rooms (0,0) AND earlier TV episode rooms for forward-episode mentions
            boolean checkRisk = !isProtectedRoom || isSeries;
            if (checkRisk) {
                eval = spoilerModerationService.evaluatePrePostSubmission(
                        author, mediaId, content, isProtectedRoom && !isSeries,
                        coord.season(), coord.episode(), acknowledgeRiskWarning);
                if (eval.requiresConfirmation()) {
                    return new PostShieldOutcome(
                            new MutationResult(false, eval.nudgeMessage(), targetRoom, null),
                            true, eval.nudgeMessage());
                }
            }
        }

        boolean preShield = eval.autoPreShield() && !isProtectedRoom;
        Long postId = discussionRepository.insertPostWithShield(
                author.getId(), mediaId, coord.season(), coord.episode(), content,
                preShield,
                preShield ? "PRE_SHIELDED" : "CLEAN",
                eval.risk() != null ? eval.risk().score() : 0,
                eval.risk() != null ? eval.risk().cluesCsv() : null
        );

        String progressSuffix = "";
        if (isSeries && coord.season() > 0 && autoUpdateProgress) {
            boolean advanced = advanceSeriesProgressIfBehind(
                    author.getId(), mediaId, episodes, context.episodeProgress(), coord.season(), coord.episode());
            if (advanced) {
                progressSuffix = " (Episode Tracker caught up to " + targetRoom + ")";
            }
        }
        if (spoilerModerationService != null && isProtectedRoom) {
            spoilerModerationService.maybeAwardCleanEtiquetteRecovery(author, mediaId, media.getTitle(), true);
        }

        String msg = preShield
                ? "Comment saved in " + describeRoom(targetRoom, isSeries) + " (pre-shielded under your current Trust tier — Quick-Fix available on Spoiler Shield)."
                : "Comment posted in " + describeRoom(targetRoom, isSeries) + progressSuffix + ".";
        return new PostShieldOutcome(new MutationResult(true, msg, targetRoom, postId), false, null);
    }

    public MutationResult createPost(Long userId,
                                     Long mediaId,
                                     String rawCheckpointKey,
                                     String rawContent,
                                     boolean autoUpdateProgress,
                                     boolean confirmWatchedEnding,
                                     Set<Long> confirmedMovieIdsOut) {
        if (userId == null || mediaId == null) {
            return new MutationResult(false, "Invalid user or media item.", ROOM_SAFE, null);
        }
        Optional<MediaItem> mediaOpt = mediaItemRepository.findById(mediaId);
        if (mediaOpt.isEmpty()) {
            return new MutationResult(false, "Title not found.", ROOM_SAFE, null);
        }
        String content = sanitizeContent(rawContent);
        if (content == null) {
            return new MutationResult(false,
                    "Please enter a comment between 1 and " + MAX_POST_LENGTH + " characters.",
                    ROOM_SAFE, null);
        }

        MediaItem media = mediaOpt.get();
        boolean isSeries = isSeriesMedia(media);
        UserTitleContext context = discussionRepository.findUserTitleContext(userId, mediaId);
        hydrateMediaFromContext(media, context);
        List<Episode> episodes = isSeries ? episodeRepository.findEpisodesBySeriesId(mediaId) : List.of();

        Optional<CheckpointCoord> coordOpt = parseAndValidateCheckpoint(rawCheckpointKey, isSeries, episodes);
        if (coordOpt.isEmpty()) {
            String msg = (isSeries && episodes.isEmpty())
                    ? "Load episodes from TMDB first before tagging a specific episode, or post in Spoiler-Free General."
                    : "Invalid spoiler checkpoint selected.";
            return new MutationResult(false, msg, ROOM_SPOILER_FREE, null);
        }

        CheckpointCoord coord = coordOpt.get();
        String targetRoom = toRoomKey(coord, isSeries);

        if (!isSeries && coord.season() > 0) {
            boolean alreadyConfirmed = confirmedMovieIdsOut != null && confirmedMovieIdsOut.contains(mediaId);
            if (!context.movieReviewed() && !alreadyConfirmed && !confirmWatchedEnding) {
                return new MutationResult(
                        false,
                        "Tick \"I confirm I've watched the ending\" (or rate/review the movie) before posting in Ending & Plot Twists.",
                        ROOM_MOVIE_ENDING,
                        null
                );
            }
            if (confirmWatchedEnding && confirmedMovieIdsOut != null) {
                confirmedMovieIdsOut.add(mediaId);
            }
        }

        Long postId = discussionRepository.insertPost(userId, mediaId, coord.season(), coord.episode(), content);

        String progressSuffix = "";
        if (isSeries && coord.season() > 0 && autoUpdateProgress) {
            boolean advanced = advanceSeriesProgressIfBehind(
                    userId, mediaId, episodes, context.episodeProgress(), coord.season(), coord.episode());
            if (advanced) {
                progressSuffix = " (Episode Tracker caught up to " + targetRoom + ")";
            }
        }

        return new MutationResult(true, "Comment posted in " + describeRoom(targetRoom, isSeries) + progressSuffix + ".", targetRoom, postId);
    }

    public MutationResult updateOwnPost(Long userId,
                                        Long mediaId,
                                        Long postId,
                                        String rawCheckpointKey,
                                        String rawContent) {
        if (userId == null || mediaId == null || postId == null) {
            return new MutationResult(false, "Invalid post reference.", ROOM_SAFE, null);
        }
        Optional<MediaItem> mediaOpt = mediaItemRepository.findById(mediaId);
        if (mediaOpt.isEmpty()) {
            return new MutationResult(false, "Title not found.", ROOM_SAFE, null);
        }
        Optional<DiscussionAuthorPost> existingOpt = discussionRepository.findPostByIdAndMediaId(postId, mediaId);
        if (existingOpt.isEmpty() || !userId.equals(existingOpt.get().authorId())) {
            return new MutationResult(false, "You can only edit your own comments.", ROOM_SAFE, null);
        }

        String content = sanitizeContent(rawContent);
        if (content == null) {
            return new MutationResult(false,
                    "Comment must be between 1 and " + MAX_POST_LENGTH + " characters.",
                    ROOM_SAFE, postId);
        }

        boolean isSeries = isSeriesMedia(mediaOpt.get());
        List<Episode> episodes = isSeries ? episodeRepository.findEpisodesBySeriesId(mediaId) : List.of();
        Optional<CheckpointCoord> coordOpt = parseAndValidateCheckpoint(rawCheckpointKey, isSeries, episodes);
        if (coordOpt.isEmpty()) {
            // Allow keeping an existing legacy episode tag on an unsynced series
            DiscussionAuthorPost existing = existingOpt.get();
            String existingKey = toRoomKey(new CheckpointCoord(existing.checkpointSeason(), existing.checkpointEpisode()), isSeries);
            if (rawCheckpointKey != null && existingKey.equalsIgnoreCase(rawCheckpointKey.trim())) {
                coordOpt = Optional.of(new CheckpointCoord(existing.checkpointSeason(), existing.checkpointEpisode()));
            } else {
                return new MutationResult(false, "Invalid spoiler checkpoint selected.", ROOM_SAFE, postId);
            }
        }

        CheckpointCoord coord = coordOpt.get();
        int updated = discussionRepository.updateOwnPost(postId, userId, mediaId, coord.season(), coord.episode(), content);
        if (updated == 0) {
            return new MutationResult(false, "Could not update comment.", ROOM_SAFE, postId);
        }
        String targetRoom = toRoomKey(coord, isSeries);
        return new MutationResult(true, "Comment and spoiler tag updated.", targetRoom, postId);
    }

    public MutationResult deleteOwnPost(Long userId, Long mediaId, Long postId, String returnRoom) {
        String safeRoom = (returnRoom == null || returnRoom.isBlank()) ? ROOM_SAFE : returnRoom.trim().toUpperCase(Locale.ROOT);
        if (userId == null || mediaId == null || postId == null) {
            return new MutationResult(false, "Invalid post reference.", safeRoom, null);
        }
        int deleted = discussionRepository.deleteOwnPost(postId, userId, mediaId);
        if (deleted == 0) {
            return new MutationResult(false, "Could not delete comment (only the author can delete it).", safeRoom, null);
        }
        return new MutationResult(true, "Comment deleted.", safeRoom, null);
    }

    public MutationResult catchUpSeriesProgressMonotonic(Long userId,
                                                         Long seriesId,
                                                         int targetSeason,
                                                         int targetEpisode) {
        if (userId == null || seriesId == null || targetSeason <= 0 || targetEpisode <= 0) {
            return new MutationResult(false, "Invalid episode checkpoint.", ROOM_SAFE, null);
        }
        Optional<MediaItem> mediaOpt = mediaItemRepository.findById(seriesId);
        if (mediaOpt.isEmpty() || !isSeriesMedia(mediaOpt.get())) {
            return new MutationResult(false, "TV series not found.", ROOM_SAFE, null);
        }

        List<Episode> episodes = episodeRepository.findEpisodesBySeriesId(seriesId);
        if (!episodes.isEmpty() && !containsEpisode(episodes, targetSeason, targetEpisode)) {
            return new MutationResult(false, "Episode not found in this series.", ROOM_SAFE, null);
        }

        EpisodeProgress existing = episodeRepository.findProgressByUserAndSeries(userId, seriesId).orElse(null);
        String targetCode = formatEpisodeCode(targetSeason, targetEpisode);

        if (isCheckpointUnlockedForSeries(targetSeason, targetEpisode, existing)) {
            String currentSpot = formatSeriesViewerSpot(existing);
            return new MutationResult(true, "Your tracker is already at " + currentSpot + ".", targetCode, null);
        }

        advanceSeriesProgressIfBehind(userId, seriesId, episodes, existing, targetSeason, targetEpisode);
        return new MutationResult(true,
                "Episode Tracker updated to " + targetCode + " — discussions up to here are now unlocked!",
                targetCode, null);
    }

    private boolean advanceSeriesProgressIfBehind(Long userId,
                                                  Long seriesId,
                                                  List<Episode> episodes,
                                                  EpisodeProgress existing,
                                                  int targetSeason,
                                                  int targetEpisode) {
        if (isCheckpointUnlockedForSeries(targetSeason, targetEpisode, existing)) {
            return false;
        }
        EpisodeProgress progress = existing != null ? existing : new EpisodeProgress();
        progress.setUserId(userId);
        progress.setSeriesMediaId(seriesId);
        progress.setHighestSeason(targetSeason);
        progress.setHighestEpisode(targetEpisode);

        boolean atFinale = !episodes.isEmpty()
                && episodes.get(episodes.size() - 1).getSeasonNumber() == targetSeason
                && episodes.get(episodes.size() - 1).getEpisodeNumber() == targetEpisode;
        if (atFinale) {
            progress.setWatchStatus("COMPLETED");
        } else if (progress.getWatchStatus() == null || progress.getWatchStatus().isBlank()
                || "COMPLETED".equalsIgnoreCase(progress.getWatchStatus().trim())) {
            progress.setWatchStatus("WATCHING");
        }
        episodeRepository.upsertProgress(progress);
        return true;
    }

    private Optional<CheckpointCoord> parseAndValidateCheckpoint(String rawKey,
                                                                 boolean isSeries,
                                                                 List<Episode> episodes) {
        if (rawKey == null || rawKey.isBlank()) {
            return Optional.empty();
        }
        String norm = rawKey.trim().toUpperCase(Locale.ROOT);
        if (ROOM_SPOILER_FREE.equals(norm) || "SPOILER_FREE".equals(norm)) {
            return Optional.of(new CheckpointCoord(0, 0));
        }
        if (!isSeries) {
            if (ROOM_MOVIE_ENDING.equals(norm) || "S01E01".equals(norm)) {
                return Optional.of(new CheckpointCoord(1, 1));
            }
            return Optional.empty();
        }
        if (episodes.isEmpty()) {
            return Optional.empty();
        }
        Matcher matcher = EPISODE_ROOM_PATTERN.matcher(norm);
        if (!matcher.matches()) {
            return Optional.empty();
        }
        int s = Integer.parseInt(matcher.group(1));
        int e = Integer.parseInt(matcher.group(2));
        if (s <= 0 || e <= 0 || !containsEpisode(episodes, s, e)) {
            return Optional.empty();
        }
        return Optional.of(new CheckpointCoord(s, e));
    }

    private static boolean containsEpisode(List<Episode> episodes, int season, int episode) {
        for (Episode ep : episodes) {
            if (ep.getSeasonNumber() == season && ep.getEpisodeNumber() == episode) {
                return true;
            }
        }
        return false;
    }

    private static Episode findNextUnwatchedEpisode(List<Episode> episodes, EpisodeProgress progress) {
        if (episodes == null || episodes.isEmpty()) {
            return null;
        }
        if (progress != null && progress.getWatchStatus() != null
                && "COMPLETED".equalsIgnoreCase(progress.getWatchStatus().trim())) {
            return null;
        }
        for (Episode ep : episodes) {
            boolean watched = progress != null
                    && !(progress.getHighestSeason() <= 1 && progress.getHighestEpisode() <= 0)
                    && (ep.getSeasonNumber() < progress.getHighestSeason()
                    || (ep.getSeasonNumber() == progress.getHighestSeason()
                    && ep.getEpisodeNumber() <= progress.getHighestEpisode()));
            if (!watched) {
                return ep;
            }
        }
        return null;
    }

    private HubTitleCard buildHubCard(HubMediaRollup r, boolean isSeries, boolean personalActive) {
        String badge;
        String tone;
        if (isSeries) {
            if (!r.hasProgressRow()) {
                badge = "Not Tracked";
                tone = "neutral";
            } else if ("COMPLETED".equalsIgnoreCase(nullToEmpty(r.watchStatus()))) {
                badge = "Completed";
                tone = "safe";
            } else if (r.highestSeason() <= 1 && r.highestEpisode() <= 0) {
                badge = "Tracking • Not Started";
                tone = "accent";
            } else {
                badge = "At " + formatEpisodeCode(r.highestSeason(), r.highestEpisode());
                tone = "accent";
            }
        } else {
            if (r.movieReviewed()) {
                badge = r.userLatestScore() != null
                        ? String.format(Locale.ROOT, "Watched • %.1f", r.userLatestScore())
                        : "Watched";
                tone = "safe";
            } else {
                badge = "Pre-Watch Shield";
                tone = "neutral";
            }
        }

        String activityLabel = r.latestPostAt() != null
                ? formatRelativeTime(r.latestPostAt())
                : "No comments yet";

        return new HubTitleCard(
                r.media(),
                resolvePosterUrl(r.media().getPosterPath()),
                isSeries,
                badge,
                tone,
                r.totalPosts(),
                r.unlockedPosts(),
                r.lockedPosts(),
                r.participantCount(),
                activityLabel,
                personalActive
        );
    }

    private static int shelfPriorityRank(HubMediaRollup r, boolean isSeries) {
        if (isSeries && r.hasProgressRow() && "WATCHING".equalsIgnoreCase(nullToEmpty(r.watchStatus()))) {
            return r.totalPosts() > 0 ? 0 : 1;
        }
        if (r.totalPosts() > 0) {
            return 2;
        }
        return 3;
    }

    private static String resolveHubScope(String rawScope, int totalActiveThreads, boolean hasSearchQuery) {
        if (rawScope == null || rawScope.isBlank()) {
            if (hasSearchQuery || totalActiveThreads == 0) {
                return "all";
            }
            return "active";
        }
        String norm = rawScope.trim().toLowerCase(Locale.ROOT);
        return switch (norm) {
            case "active", "series", "movies", "all" -> norm;
            default -> totalActiveThreads > 0 ? "active" : "all";
        };
    }

    private static String normalizeHubSort(String rawSort) {
        if (rawSort == null || rawSort.isBlank()) {
            return "recent";
        }
        String norm = rawSort.trim().toLowerCase(Locale.ROOT);
        return switch (norm) {
            case "recent", "most_discussed", "unlocked", "title" -> norm;
            default -> "recent";
        };
    }

    private static boolean matchesHubScope(HubTitleCard card, String scope) {
        return switch (scope) {
            case "active" -> card.getTotalPosts() > 0;
            case "series" -> card.isSeries();
            case "movies" -> !card.isSeries();
            default -> true;
        };
    }

    private static void hydrateMediaFromContext(MediaItem media, UserTitleContext context) {
        if (media == null || context == null) {
            return;
        }
        if ((media.getBackdropPath() == null || media.getBackdropPath().isBlank()) && context.backdropPath() != null) {
            media.setBackdropPath(context.backdropPath());
        }
        if ((media.getDirector() == null || media.getDirector().isBlank()) && context.director() != null) {
            media.setDirector(context.director());
        }
        if ((media.getOriginalLanguage() == null || media.getOriginalLanguage().isBlank()) && context.originalLanguage() != null) {
            media.setOriginalLanguage(context.originalLanguage());
        }
        if ((media.getTopCast() == null || media.getTopCast().isBlank()) && context.topCast() != null) {
            media.setTopCast(context.topCast());
        }
    }

    private static boolean matchesSearch(MediaItem media, String lowerNeedle) {
        if (media == null || lowerNeedle.isEmpty()) {
            return true;
        }
        if (containsIgnoreCase(media.getTitle(), lowerNeedle)
                || containsIgnoreCase(media.getGenre(), lowerNeedle)
                || containsIgnoreCase(media.getVibeTags(), lowerNeedle)
                || containsIgnoreCase(media.getDirector(), lowerNeedle)
                || containsIgnoreCase(media.getTopCast(), lowerNeedle)
                || containsIgnoreCase(media.getOriginalLanguage(), lowerNeedle)) {
            return true;
        }
        String languageLabel = formatLanguageLabel(media.getOriginalLanguage());
        if (containsIgnoreCase(languageLabel, lowerNeedle)
                || ("bn".equalsIgnoreCase(nullToEmpty(media.getOriginalLanguage()))
                        && "bengali".contains(lowerNeedle))) {
            return true;
        }
        return media.getReleaseYear() != null
                && String.valueOf(media.getReleaseYear()).contains(lowerNeedle);
    }

    private static Comparator<HubTitleCard> buildHubCardComparator(String sortBy,
                                                                   Map<Long, HubMediaRollup> rollupById) {
        Comparator<HubTitleCard> byRecent = Comparator.comparing(
                (HubTitleCard c) -> {
                    HubMediaRollup r = rollupById.get(c.getMedia().getId());
                    return r != null ? r.latestPostAt() : null;
                },
                Comparator.nullsLast(Comparator.reverseOrder())
        );
        return switch (sortBy) {
            case "most_discussed" -> Comparator.comparingInt(HubTitleCard::getTotalPosts).reversed()
                    .thenComparing(byRecent)
                    .thenComparing(c -> c.getMedia().getTitle(), String.CASE_INSENSITIVE_ORDER);
            case "unlocked" -> Comparator.comparingInt(HubTitleCard::getUnlockedPosts).reversed()
                    .thenComparing(Comparator.comparingInt(HubTitleCard::getTotalPosts).reversed())
                    .thenComparing(c -> c.getMedia().getTitle(), String.CASE_INSENSITIVE_ORDER);
            case "title" -> Comparator.comparing(
                    (HubTitleCard c) -> c.getMedia().getTitle(), String.CASE_INSENSITIVE_ORDER);
            default -> byRecent
                    .thenComparing(Comparator.comparingInt(HubTitleCard::getTotalPosts).reversed())
                    .thenComparing(c -> c.getMedia().getTitle(), String.CASE_INSENSITIVE_ORDER);
        };
    }

    private static String normalizeRequestedRoom(String requestedRoom,
                                                 boolean isSeries,
                                                 Set<CheckpointCoord> validSeriesCoords) {
        if (requestedRoom == null || requestedRoom.isBlank()) {
            return ROOM_SAFE;
        }
        String norm = requestedRoom.trim().toUpperCase(Locale.ROOT);
        if (ROOM_SAFE.equals(norm) || ROOM_SPOILER_FREE.equals(norm)) {
            return norm;
        }
        if (!isSeries) {
            return ROOM_MOVIE_ENDING.equals(norm) ? ROOM_MOVIE_ENDING : ROOM_SAFE;
        }
        Matcher m = EPISODE_ROOM_PATTERN.matcher(norm);
        if (m.matches()) {
            int s = Integer.parseInt(m.group(1));
            int e = Integer.parseInt(m.group(2));
            if (validSeriesCoords.contains(new CheckpointCoord(s, e))) {
                return formatEpisodeCode(s, e);
            }
        }
        return ROOM_SAFE;
    }

    private static List<LockedRoomSummary> buildLockedSummaries(boolean isSeries,
                                                                Map<CheckpointCoord, String> allSeriesCoords,
                                                                Map<String, Integer> lockedCountByRoomKey) {
        List<LockedRoomSummary> summaries = new ArrayList<>();
        if (!isSeries) {
            int lockedEnding = lockedCountByRoomKey.getOrDefault(ROOM_MOVIE_ENDING, 0);
            if (lockedEnding > 0) {
                summaries.add(new LockedRoomSummary(
                        ROOM_MOVIE_ENDING, 1, 1, "Ending", "Ending & Plot Twists", lockedEnding));
            }
            return summaries;
        }
        for (Map.Entry<CheckpointCoord, String> entry : allSeriesCoords.entrySet()) {
            String code = formatEpisodeCode(entry.getKey().season(), entry.getKey().episode());
            int count = lockedCountByRoomKey.getOrDefault(code, 0);
            if (count > 0) {
                summaries.add(new LockedRoomSummary(
                        code, entry.getKey().season(), entry.getKey().episode(),
                        code, entry.getValue(), count));
            }
        }
        return summaries;
    }

    private static String resolveDefaultComposerRoom(String activeRoomKey,
                                                     boolean isSeries,
                                                     EpisodeProgress progress,
                                                     List<Episode> episodes,
                                                     boolean movieUnlocked,
                                                     List<CheckpointRoomTab> composerOptions) {
        Set<String> availableKeys = new LinkedHashSet<>();
        for (CheckpointRoomTab opt : composerOptions) {
            availableKeys.add(opt.getRoomKey());
        }
        if (!ROOM_SAFE.equals(activeRoomKey) && availableKeys.contains(activeRoomKey)) {
            return activeRoomKey;
        }
        if (!isSeries) {
            return (movieUnlocked && availableKeys.contains(ROOM_MOVIE_ENDING))
                    ? ROOM_MOVIE_ENDING
                    : ROOM_SPOILER_FREE;
        }
        if (progress != null) {
            if ("COMPLETED".equalsIgnoreCase(nullToEmpty(progress.getWatchStatus())) && !episodes.isEmpty()) {
                Episode last = episodes.get(episodes.size() - 1);
                String lastCode = formatEpisodeCode(last.getSeasonNumber(), last.getEpisodeNumber());
                if (availableKeys.contains(lastCode)) {
                    return lastCode;
                }
            }
            if (!(progress.getHighestSeason() <= 1 && progress.getHighestEpisode() <= 0)) {
                String currentCode = formatEpisodeCode(progress.getHighestSeason(), progress.getHighestEpisode());
                if (availableKeys.contains(currentCode)) {
                    return currentCode;
                }
            }
        }
        return ROOM_SPOILER_FREE;
    }

    private static String buildShieldHeadline(boolean isSeries,
                                              EpisodeProgress progress,
                                              List<Episode> episodes,
                                              boolean movieReviewed,
                                              Double userScore,
                                              boolean movieConfirmedInSession) {
        if (!isSeries) {
            if (movieReviewed) {
                return userScore != null
                        ? String.format(Locale.ROOT, "Ending Unlocked • You Rated This %.1f/10", userScore)
                        : "Ending Unlocked • Watched";
            }
            if (movieConfirmedInSession) {
                return "Ending Unlocked for This Session";
            }
            return "Pre-Watch Spoiler Shield Active";
        }
        if (progress != null && "COMPLETED".equalsIgnoreCase(nullToEmpty(progress.getWatchStatus()))) {
            return "All Episodes Unlocked • Series Completed";
        }
        if (progress != null && !(progress.getHighestSeason() <= 1 && progress.getHighestEpisode() <= 0)) {
            return "Spoiler Shield Active Past " + formatEpisodeCode(progress.getHighestSeason(), progress.getHighestEpisode());
        }
        return episodes.isEmpty()
                ? "Spoiler-Free Mode • Episodes Not Synced Yet"
                : "Spoiler Shield Active • Not Started Yet";
    }

    private static String buildShieldSubtext(boolean isSeries,
                                             EpisodeProgress progress,
                                             List<Episode> episodes,
                                             boolean movieReviewed,
                                             boolean movieConfirmedInSession,
                                             int unlockedCount,
                                             int lockedCount) {
        if (!isSeries) {
            if (movieReviewed) {
                return "Both Pre-Watch and Ending & Plot Twists rooms are open for you.";
            }
            if (movieConfirmedInSession) {
                return "You confirmed watching the ending. Log a review anytime to save this permanently.";
            }
            return "Ending & Plot Twists comments are blurred until you rate/log the movie (or choose to peek).";
        }
        if (episodes.isEmpty()) {
            return "Spoiler-Free General is open now. Load episodes from TMDB to unlock per-episode discussion rooms.";
        }
        return unlockedCount + " readable comment(s) • " + lockedCount + " future spoiler comment(s) shielded ahead.";
    }

    private static String resolveActiveRoomTitle(String activeRoomKey,
                                                 boolean isSeries,
                                                 Map<String, String> episodeTitleByCode) {
        if (ROOM_SAFE.equals(activeRoomKey)) {
            return "Safe For Me Right Now";
        }
        if (ROOM_SPOILER_FREE.equals(activeRoomKey)) {
            return isSeries ? "Spoiler-Free General" : "Spoiler-Free / Pre-Watch";
        }
        if (ROOM_MOVIE_ENDING.equals(activeRoomKey)) {
            return "Ending & Plot Twists";
        }
        String epTitle = episodeTitleByCode.get(activeRoomKey);
        return (epTitle != null && !epTitle.isBlank()) ? activeRoomKey + " — " + epTitle : activeRoomKey;
    }

    private static String describeRoom(String roomKey, boolean isSeries) {
        if (ROOM_SPOILER_FREE.equals(roomKey)) {
            return isSeries ? "Spoiler-Free General" : "Spoiler-Free / Pre-Watch";
        }
        if (ROOM_MOVIE_ENDING.equals(roomKey)) {
            return "Ending & Plot Twists";
        }
        return roomKey;
    }

    private static String toRoomKey(CheckpointCoord coord, boolean isSeries) {
        if (coord.season() <= 0 && coord.episode() <= 0) {
            return ROOM_SPOILER_FREE;
        }
        return isSeries ? formatEpisodeCode(coord.season(), coord.episode()) : ROOM_MOVIE_ENDING;
    }

    private static String formatSeriesViewerSpot(EpisodeProgress progress) {
        if (progress == null) {
            return "Not tracked";
        }
        if ("COMPLETED".equalsIgnoreCase(nullToEmpty(progress.getWatchStatus()))) {
            return "Completed";
        }
        return progress.getCheckpointLabel();
    }

    public static String formatEpisodeCode(int season, int episode) {
        return String.format(Locale.ROOT, "S%02dE%02d", season, episode);
    }

    private static String sanitizeContent(String rawContent) {
        if (rawContent == null) {
            return null;
        }
        String trimmed = rawContent.trim();
        if (trimmed.isEmpty() || trimmed.length() > MAX_POST_LENGTH) {
            return null;
        }
        return trimmed;
    }

    private static List<String> parseVibeTags(String rawVibes) {
        if (rawVibes == null || rawVibes.isBlank()) {
            return List.of();
        }
        Set<String> tags = new LinkedHashSet<>();
        for (String part : rawVibes.split(",")) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) {
                tags.add(trimmed);
            }
        }
        return new ArrayList<>(tags);
    }

    private static String computeInitials(String name) {
        if (name == null || name.isBlank()) {
            return "CC";
        }
        String[] parts = name.trim().split("\\s+");
        if (parts.length >= 2) {
            return ("" + parts[0].charAt(0) + parts[parts.length - 1].charAt(0)).toUpperCase(Locale.ROOT);
        }
        String single = parts[0];
        return single.substring(0, Math.min(2, single.length())).toUpperCase(Locale.ROOT);
    }

    private static String normalizeRoleLabel(String role) {
        if (role == null || role.isBlank()) {
            return "VIEWER";
        }
        String upper = role.trim().toUpperCase(Locale.ROOT);
        return upper.startsWith("ROLE_") ? upper.substring(5) : upper;
    }

    private static String formatTimestamp(LocalDateTime dt) {
        return dt != null ? dt.format(POST_TIME_FMT) : "Just now";
    }

    private static String formatRelativeTime(LocalDateTime dt) {
        if (dt == null) {
            return "No comments yet";
        }
        long minutes = Math.max(0L, Duration.between(dt, LocalDateTime.now()).toMinutes());
        if (minutes < 1L) {
            return "Active just now";
        }
        if (minutes < 60L) {
            return "Active " + minutes + "m ago";
        }
        long hours = minutes / 60L;
        if (hours < 24L) {
            return "Active " + hours + "h ago";
        }
        long days = hours / 24L;
        if (days < 30L) {
            return "Active " + days + "d ago";
        }
        return "Active " + dt.toLocalDate();
    }

    private static boolean containsIgnoreCase(String value, String lowerNeedle) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(lowerNeedle);
    }

    private static String nullToEmpty(String s) {
        return s != null ? s.trim() : "";
    }
}
