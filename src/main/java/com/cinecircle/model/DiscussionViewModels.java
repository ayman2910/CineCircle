package com.cinecircle.model;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * View models and repository projections for Feature F16
 * (Spoiler-Locked Episode &amp; Ending Discussion Threads).
 */
public final class DiscussionViewModels {

    private DiscussionViewModels() {
    }

    public enum LockState {
        UNLOCKED,
        PEEKED,
        SPOILER_LOCKED,
        QUARANTINED
    }

    public record HubMediaRollup(
            MediaItem media,
            int cachedEpisodeCount,
            boolean hasProgressRow,
            int highestSeason,
            int highestEpisode,
            String watchStatus,
            long progressRowId,
            boolean movieReviewed,
            Double userLatestScore,
            LocalDate userWatchedDate,
            int totalPosts,
            int spoilerFreePosts,
            int unlockedPosts,
            int lockedPosts,
            int participantCount,
            LocalDateTime latestPostAt
    ) {
    }

    public record UserTitleContext(
            boolean inActiveWatchlist,
            boolean movieReviewed,
            Double userLatestScore,
            LocalDate userWatchedDate,
            EpisodeProgress episodeProgress,
            String backdropPath,
            String director,
            String originalLanguage,
            String topCast
    ) {
        public UserTitleContext(boolean inActiveWatchlist,
                                boolean movieReviewed,
                                Double userLatestScore,
                                LocalDate userWatchedDate,
                                EpisodeProgress episodeProgress) {
            this(inActiveWatchlist, movieReviewed, userLatestScore, userWatchedDate, episodeProgress,
                    null, null, null, null);
        }
    }

    public record DiscussionAuthorPost(
            Long id,
            Long authorId,
            String authorName,
            String authorRole,
            Long mediaId,
            int checkpointSeason,
            int checkpointEpisode,
            String content,
            int reportCount,
            boolean quarantined,
            LocalDateTime createdAt,
            boolean reportedByViewer
    ) {
        public DiscussionAuthorPost(Long id, Long authorId, String authorName, String authorRole,
                                    Long mediaId, int checkpointSeason, int checkpointEpisode,
                                    String content, int reportCount, boolean quarantined, LocalDateTime createdAt) {
            this(id, authorId, authorName, authorRole, mediaId, checkpointSeason, checkpointEpisode,
                    content, reportCount, quarantined, createdAt, false);
        }
    }

    public record MutationResult(
            boolean success,
            String message,
            String targetRoomKey,
            Long postId
    ) {
    }

    public static final class HubTitleCard {
        private final MediaItem media;
        private final String resolvedPosterUrl;
        private final boolean series;
        private final String userProgressBadge;
        private final String progressTone;
        private final int totalPosts;
        private final int unlockedPosts;
        private final int lockedPosts;
        private final int participantCount;
        private final String latestActivityLabel;
        private final boolean personalActive;

        public HubTitleCard(MediaItem media,
                            String resolvedPosterUrl,
                            boolean series,
                            String userProgressBadge,
                            String progressTone,
                            int totalPosts,
                            int unlockedPosts,
                            int lockedPosts,
                            int participantCount,
                            String latestActivityLabel,
                            boolean personalActive) {
            this.media = media;
            this.resolvedPosterUrl = resolvedPosterUrl;
            this.series = series;
            this.userProgressBadge = userProgressBadge;
            this.progressTone = progressTone;
            this.totalPosts = totalPosts;
            this.unlockedPosts = unlockedPosts;
            this.lockedPosts = lockedPosts;
            this.participantCount = participantCount;
            this.latestActivityLabel = latestActivityLabel;
            this.personalActive = personalActive;
        }

        public MediaItem getMedia() { return media; }
        public String getResolvedPosterUrl() { return resolvedPosterUrl; }
        public boolean isSeries() { return series; }
        public String getUserProgressBadge() { return userProgressBadge; }
        public String getProgressTone() { return progressTone; }
        public int getTotalPosts() { return totalPosts; }
        public int getUnlockedPosts() { return unlockedPosts; }
        public int getLockedPosts() { return lockedPosts; }
        public int getParticipantCount() { return participantCount; }
        public String getLatestActivityLabel() { return latestActivityLabel; }
        public boolean isPersonalActive() { return personalActive; }
    }

    public static final class HubPageView {
        private final List<HubTitleCard> continueDiscussingShelf;
        private final List<HubTitleCard> catalogCards;
        private final String activeScope;
        private final String sortBy;
        private final String searchQuery;
        private final int totalActiveThreads;
        private final int totalPostsAcrossCatalog;
        private final int trackedOrWatchedCount;
        private final int filteredCount;
        private final int currentPage;
        private final int totalPages;
        private final int showingFrom;
        private final int showingTo;

        public HubPageView(List<HubTitleCard> continueDiscussingShelf,
                           List<HubTitleCard> catalogCards,
                           String activeScope,
                           String sortBy,
                           String searchQuery,
                           int totalActiveThreads,
                           int totalPostsAcrossCatalog,
                           int trackedOrWatchedCount,
                           int filteredCount,
                           int currentPage,
                           int totalPages,
                           int showingFrom,
                           int showingTo) {
            this.continueDiscussingShelf = continueDiscussingShelf;
            this.catalogCards = catalogCards;
            this.activeScope = activeScope;
            this.sortBy = sortBy;
            this.searchQuery = searchQuery != null ? searchQuery : "";
            this.totalActiveThreads = totalActiveThreads;
            this.totalPostsAcrossCatalog = totalPostsAcrossCatalog;
            this.trackedOrWatchedCount = trackedOrWatchedCount;
            this.filteredCount = filteredCount;
            this.currentPage = currentPage;
            this.totalPages = totalPages;
            this.showingFrom = showingFrom;
            this.showingTo = showingTo;
        }

        public List<HubTitleCard> getContinueDiscussingShelf() { return continueDiscussingShelf; }
        public List<HubTitleCard> getCatalogCards() { return catalogCards; }
        public String getActiveScope() { return activeScope; }
        public String getSortBy() { return sortBy; }
        public String getSearchQuery() { return searchQuery; }
        public int getTotalActiveThreads() { return totalActiveThreads; }
        public int getTotalPostsAcrossCatalog() { return totalPostsAcrossCatalog; }
        public int getTrackedOrWatchedCount() { return trackedOrWatchedCount; }
        public int getFilteredCount() { return filteredCount; }
        public int getCurrentPage() { return currentPage; }
        public int getTotalPages() { return totalPages; }
        public int getShowingFrom() { return showingFrom; }
        public int getShowingTo() { return showingTo; }
        public boolean isHasPreviousPage() { return currentPage > 1; }
        public boolean isHasNextPage() { return currentPage < totalPages; }
    }

    public static final class CheckpointRoomTab {
        private final String roomKey;
        private final int seasonNumber;
        private final int episodeNumber;
        private final String codeLabel;
        private final String titleLabel;
        private final boolean unlockedForViewer;
        private final int postCount;
        private final boolean selected;

        public CheckpointRoomTab(String roomKey,
                                 int seasonNumber,
                                 int episodeNumber,
                                 String codeLabel,
                                 String titleLabel,
                                 boolean unlockedForViewer,
                                 int postCount,
                                 boolean selected) {
            this.roomKey = roomKey;
            this.seasonNumber = seasonNumber;
            this.episodeNumber = episodeNumber;
            this.codeLabel = codeLabel;
            this.titleLabel = titleLabel;
            this.unlockedForViewer = unlockedForViewer;
            this.postCount = postCount;
            this.selected = selected;
        }

        public String getRoomKey() { return roomKey; }
        public int getSeasonNumber() { return seasonNumber; }
        public int getEpisodeNumber() { return episodeNumber; }
        public String getCodeLabel() { return codeLabel; }
        public String getTitleLabel() { return titleLabel; }
        public boolean isUnlockedForViewer() { return unlockedForViewer; }
        public int getPostCount() { return postCount; }
        public boolean isSelected() { return selected; }
    }

    public static final class SeasonRoomGroup {
        private final int seasonNumber;
        private final List<CheckpointRoomTab> episodeTabs;
        private final int totalPostsInSeason;
        private final int unlockedInSeason;
        private final boolean containsSelectedTab;

        public SeasonRoomGroup(int seasonNumber,
                               List<CheckpointRoomTab> episodeTabs,
                               int totalPostsInSeason,
                               int unlockedInSeason,
                               boolean containsSelectedTab) {
            this.seasonNumber = seasonNumber;
            this.episodeTabs = episodeTabs;
            this.totalPostsInSeason = totalPostsInSeason;
            this.unlockedInSeason = unlockedInSeason;
            this.containsSelectedTab = containsSelectedTab;
        }

        public int getSeasonNumber() { return seasonNumber; }
        public List<CheckpointRoomTab> getEpisodeTabs() { return episodeTabs; }
        public int getTotalPostsInSeason() { return totalPostsInSeason; }
        public int getUnlockedInSeason() { return unlockedInSeason; }
        public boolean isContainsSelectedTab() { return containsSelectedTab; }
    }

    public static final class PostCardView {
        private final Long id;
        private final Long authorId;
        private final String authorName;
        private final String authorInitials;
        private final String authorRole;
        private final boolean ownedByViewer;
        private final int checkpointSeason;
        private final int checkpointEpisode;
        private final String checkpointKey;
        private final String checkpointBadgeLabel;
        private final LockState lockState;
        private final String visibleContent;
        private final String lockHeadline;
        private final String lockSubtext;
        private final boolean canCatchUpToUnlock;
        private final int reportCount;
        private final boolean quarantined;
        private final LocalDateTime createdAt;
        private final String formattedTimestamp;
        private final boolean editing;
        private final boolean reportedByViewer;

        public PostCardView(Long id,
                            Long authorId,
                            String authorName,
                            String authorInitials,
                            String authorRole,
                            boolean ownedByViewer,
                            int checkpointSeason,
                            int checkpointEpisode,
                            String checkpointKey,
                            String checkpointBadgeLabel,
                            LockState lockState,
                            String visibleContent,
                            String lockHeadline,
                            String lockSubtext,
                            boolean canCatchUpToUnlock,
                            int reportCount,
                            boolean quarantined,
                            LocalDateTime createdAt,
                            String formattedTimestamp,
                            boolean editing) {
            this(id, authorId, authorName, authorInitials, authorRole, ownedByViewer,
                    checkpointSeason, checkpointEpisode, checkpointKey, checkpointBadgeLabel,
                    lockState, visibleContent, lockHeadline, lockSubtext, canCatchUpToUnlock,
                    reportCount, quarantined, createdAt, formattedTimestamp, editing, false);
        }

        public PostCardView(Long id,
                            Long authorId,
                            String authorName,
                            String authorInitials,
                            String authorRole,
                            boolean ownedByViewer,
                            int checkpointSeason,
                            int checkpointEpisode,
                            String checkpointKey,
                            String checkpointBadgeLabel,
                            LockState lockState,
                            String visibleContent,
                            String lockHeadline,
                            String lockSubtext,
                            boolean canCatchUpToUnlock,
                            int reportCount,
                            boolean quarantined,
                            LocalDateTime createdAt,
                            String formattedTimestamp,
                            boolean editing,
                            boolean reportedByViewer) {
            this.id = id;
            this.authorId = authorId;
            this.authorName = authorName;
            this.authorInitials = authorInitials;
            this.authorRole = authorRole;
            this.ownedByViewer = ownedByViewer;
            this.checkpointSeason = checkpointSeason;
            this.checkpointEpisode = checkpointEpisode;
            this.checkpointKey = checkpointKey;
            this.checkpointBadgeLabel = checkpointBadgeLabel;
            this.lockState = lockState;
            this.visibleContent = visibleContent;
            this.lockHeadline = lockHeadline;
            this.lockSubtext = lockSubtext;
            this.canCatchUpToUnlock = canCatchUpToUnlock;
            this.reportCount = reportCount;
            this.quarantined = quarantined;
            this.createdAt = createdAt;
            this.formattedTimestamp = formattedTimestamp;
            this.editing = editing;
            this.reportedByViewer = reportedByViewer;
        }

        public Long getId() { return id; }
        public Long getAuthorId() { return authorId; }
        public String getAuthorName() { return authorName; }
        public String getAuthorInitials() { return authorInitials; }
        public String getAuthorRole() { return authorRole; }
        public boolean isOwnedByViewer() { return ownedByViewer; }
        public int getCheckpointSeason() { return checkpointSeason; }
        public int getCheckpointEpisode() { return checkpointEpisode; }
        public String getCheckpointKey() { return checkpointKey; }
        public String getCheckpointBadgeLabel() { return checkpointBadgeLabel; }
        public LockState getLockState() { return lockState; }
        public String getVisibleContent() { return visibleContent; }
        public String getLockHeadline() { return lockHeadline; }
        public String getLockSubtext() { return lockSubtext; }
        public boolean isCanCatchUpToUnlock() { return canCatchUpToUnlock; }
        public int getReportCount() { return reportCount; }
        public boolean isQuarantined() { return quarantined; }
        public LocalDateTime getCreatedAt() { return createdAt; }
        public String getFormattedTimestamp() { return formattedTimestamp; }
        public boolean isEditing() { return editing; }
        public boolean isReportedByViewer() { return reportedByViewer; }

        public boolean isUnlocked() { return lockState == LockState.UNLOCKED; }
        public boolean isPeeked() { return lockState == LockState.PEEKED; }
        public boolean isSpoilerLocked() { return lockState == LockState.SPOILER_LOCKED; }
        public boolean isQuarantinedShield() { return lockState == LockState.QUARANTINED; }
        public boolean isReadable() {
            return lockState == LockState.UNLOCKED || lockState == LockState.PEEKED;
        }
    }

    public static final class LockedRoomSummary {
        private final String roomKey;
        private final int seasonNumber;
        private final int episodeNumber;
        private final String codeLabel;
        private final String titleLabel;
        private final int lockedPostCount;

        public LockedRoomSummary(String roomKey,
                                 int seasonNumber,
                                 int episodeNumber,
                                 String codeLabel,
                                 String titleLabel,
                                 int lockedPostCount) {
            this.roomKey = roomKey;
            this.seasonNumber = seasonNumber;
            this.episodeNumber = episodeNumber;
            this.codeLabel = codeLabel;
            this.titleLabel = titleLabel;
            this.lockedPostCount = lockedPostCount;
        }

        public String getRoomKey() { return roomKey; }
        public int getSeasonNumber() { return seasonNumber; }
        public int getEpisodeNumber() { return episodeNumber; }
        public String getCodeLabel() { return codeLabel; }
        public String getTitleLabel() { return titleLabel; }
        public int getLockedPostCount() { return lockedPostCount; }
    }

    public static final class ThreadPageView {
        private final MediaItem media;
        private final String resolvedPosterUrl;
        private final String resolvedBackdropUrl;
        private final String languageLabel;
        private final List<String> vibeTagList;
        private final boolean series;
        private final boolean inActiveWatchlist;
        private final boolean canSyncEpisodes;
        private final boolean hasCachedEpisodes;
        private final String shieldStatusHeadline;
        private final String shieldStatusSubtext;
        private final boolean fullyUnlocked;
        private final Episode nextEpisodeToUnlock;
        private final Double userMovieScore;
        private final boolean movieEndingConfirmedInSession;
        private final String activeRoomKey;
        private final String activeRoomTitle;
        private final CheckpointRoomTab safeForMeTab;
        private final CheckpointRoomTab spoilerFreeTab;
        private final CheckpointRoomTab movieEndingTab;
        private final List<SeasonRoomGroup> seasonGroups;
        private final List<CheckpointRoomTab> composerOptions;
        private final String defaultComposerRoomKey;
        private final boolean requireMovieEndingConfirmCheckbox;
        private final PostCardView editingPost;
        private final List<PostCardView> displayedPosts;
        private final List<PostCardView> lockedAheadPosts;
        private final List<LockedRoomSummary> lockedAheadSummaries;
        private final int totalPosts;
        private final int unlockedPostCount;
        private final int lockedPostCount;

        public ThreadPageView(MediaItem media,
                              String resolvedPosterUrl,
                              List<String> vibeTagList,
                              boolean series,
                              boolean inActiveWatchlist,
                              boolean canSyncEpisodes,
                              boolean hasCachedEpisodes,
                              String shieldStatusHeadline,
                              String shieldStatusSubtext,
                              boolean fullyUnlocked,
                              Episode nextEpisodeToUnlock,
                              Double userMovieScore,
                              boolean movieEndingConfirmedInSession,
                              String activeRoomKey,
                              String activeRoomTitle,
                              CheckpointRoomTab safeForMeTab,
                              CheckpointRoomTab spoilerFreeTab,
                              CheckpointRoomTab movieEndingTab,
                              List<SeasonRoomGroup> seasonGroups,
                              List<CheckpointRoomTab> composerOptions,
                              String defaultComposerRoomKey,
                              boolean requireMovieEndingConfirmCheckbox,
                              PostCardView editingPost,
                              List<PostCardView> displayedPosts,
                              List<PostCardView> lockedAheadPosts,
                              List<LockedRoomSummary> lockedAheadSummaries,
                              int totalPosts,
                              int unlockedPostCount,
                              int lockedPostCount) {
            this(media, resolvedPosterUrl, null, null, vibeTagList, series, inActiveWatchlist,
                    canSyncEpisodes, hasCachedEpisodes, shieldStatusHeadline, shieldStatusSubtext,
                    fullyUnlocked, nextEpisodeToUnlock, userMovieScore, movieEndingConfirmedInSession,
                    activeRoomKey, activeRoomTitle, safeForMeTab, spoilerFreeTab, movieEndingTab,
                    seasonGroups, composerOptions, defaultComposerRoomKey, requireMovieEndingConfirmCheckbox,
                    editingPost, displayedPosts, lockedAheadPosts, lockedAheadSummaries,
                    totalPosts, unlockedPostCount, lockedPostCount);
        }

        public ThreadPageView(MediaItem media,
                              String resolvedPosterUrl,
                              String resolvedBackdropUrl,
                              String languageLabel,
                              List<String> vibeTagList,
                              boolean series,
                              boolean inActiveWatchlist,
                              boolean canSyncEpisodes,
                              boolean hasCachedEpisodes,
                              String shieldStatusHeadline,
                              String shieldStatusSubtext,
                              boolean fullyUnlocked,
                              Episode nextEpisodeToUnlock,
                              Double userMovieScore,
                              boolean movieEndingConfirmedInSession,
                              String activeRoomKey,
                              String activeRoomTitle,
                              CheckpointRoomTab safeForMeTab,
                              CheckpointRoomTab spoilerFreeTab,
                              CheckpointRoomTab movieEndingTab,
                              List<SeasonRoomGroup> seasonGroups,
                              List<CheckpointRoomTab> composerOptions,
                              String defaultComposerRoomKey,
                              boolean requireMovieEndingConfirmCheckbox,
                              PostCardView editingPost,
                              List<PostCardView> displayedPosts,
                              List<PostCardView> lockedAheadPosts,
                              List<LockedRoomSummary> lockedAheadSummaries,
                              int totalPosts,
                              int unlockedPostCount,
                              int lockedPostCount) {
            this.media = media;
            this.resolvedPosterUrl = resolvedPosterUrl;
            this.resolvedBackdropUrl = resolvedBackdropUrl;
            this.languageLabel = languageLabel;
            this.vibeTagList = vibeTagList;
            this.series = series;
            this.inActiveWatchlist = inActiveWatchlist;
            this.canSyncEpisodes = canSyncEpisodes;
            this.hasCachedEpisodes = hasCachedEpisodes;
            this.shieldStatusHeadline = shieldStatusHeadline;
            this.shieldStatusSubtext = shieldStatusSubtext;
            this.fullyUnlocked = fullyUnlocked;
            this.nextEpisodeToUnlock = nextEpisodeToUnlock;
            this.userMovieScore = userMovieScore;
            this.movieEndingConfirmedInSession = movieEndingConfirmedInSession;
            this.activeRoomKey = activeRoomKey;
            this.activeRoomTitle = activeRoomTitle;
            this.safeForMeTab = safeForMeTab;
            this.spoilerFreeTab = spoilerFreeTab;
            this.movieEndingTab = movieEndingTab;
            this.seasonGroups = seasonGroups;
            this.composerOptions = composerOptions;
            this.defaultComposerRoomKey = defaultComposerRoomKey;
            this.requireMovieEndingConfirmCheckbox = requireMovieEndingConfirmCheckbox;
            this.editingPost = editingPost;
            this.displayedPosts = displayedPosts;
            this.lockedAheadPosts = lockedAheadPosts;
            this.lockedAheadSummaries = lockedAheadSummaries;
            this.totalPosts = totalPosts;
            this.unlockedPostCount = unlockedPostCount;
            this.lockedPostCount = lockedPostCount;
        }

        public MediaItem getMedia() { return media; }
        public String getResolvedPosterUrl() { return resolvedPosterUrl; }
        public String getResolvedBackdropUrl() { return resolvedBackdropUrl; }
        public String getLanguageLabel() { return languageLabel; }
        public List<String> getVibeTagList() { return vibeTagList; }
        public boolean isSeries() { return series; }
        public boolean isInActiveWatchlist() { return inActiveWatchlist; }
        public boolean isCanSyncEpisodes() { return canSyncEpisodes; }
        public boolean isHasCachedEpisodes() { return hasCachedEpisodes; }
        public String getShieldStatusHeadline() { return shieldStatusHeadline; }
        public String getShieldStatusSubtext() { return shieldStatusSubtext; }
        public boolean isFullyUnlocked() { return fullyUnlocked; }
        public Episode getNextEpisodeToUnlock() { return nextEpisodeToUnlock; }
        public Double getUserMovieScore() { return userMovieScore; }
        public boolean isMovieEndingConfirmedInSession() { return movieEndingConfirmedInSession; }
        public String getActiveRoomKey() { return activeRoomKey; }
        public String getActiveRoomTitle() { return activeRoomTitle; }
        public CheckpointRoomTab getSafeForMeTab() { return safeForMeTab; }
        public CheckpointRoomTab getSpoilerFreeTab() { return spoilerFreeTab; }
        public CheckpointRoomTab getMovieEndingTab() { return movieEndingTab; }
        public List<SeasonRoomGroup> getSeasonGroups() { return seasonGroups; }
        public List<CheckpointRoomTab> getComposerOptions() { return composerOptions; }
        public String getDefaultComposerRoomKey() { return defaultComposerRoomKey; }
        public boolean isRequireMovieEndingConfirmCheckbox() { return requireMovieEndingConfirmCheckbox; }
        public PostCardView getEditingPost() { return editingPost; }
        public List<PostCardView> getDisplayedPosts() { return displayedPosts; }
        public List<PostCardView> getLockedAheadPosts() { return lockedAheadPosts; }
        public List<LockedRoomSummary> getLockedAheadSummaries() { return lockedAheadSummaries; }
        public int getTotalPosts() { return totalPosts; }
        public int getUnlockedPostCount() { return unlockedPostCount; }
        public int getLockedPostCount() { return lockedPostCount; }
    }
}
