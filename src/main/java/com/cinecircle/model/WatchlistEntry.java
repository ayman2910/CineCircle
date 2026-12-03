package com.cinecircle.model;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Aggregated and priority-scored watchlist ViewModel DTO for Feature F04
 * (Smart Watchlist &amp; "Leaving Soon" Priority Sorter).
 */
public class WatchlistEntry {

    private static final String TMDB_IMAGE_BASE = "https://image.tmdb.org/t/p/w500";

    private WatchlistItem watchlistItem;
    private MediaItem media;
    private Double circleAvgScore;
    private int circleReviewerCount;
    private boolean alreadyReviewedByUser;
    private Double userLatestScore;
    private LocalDate userLatestWatchedDate;
    private List<StreamingAvailability> availabilities = new ArrayList<>();

    private List<StreamingAvailability> ownedAvailabilities = new ArrayList<>();
    private String resolvedPosterUrl;
    private boolean series;
    private String formattedRuntime;
    private List<String> vibeTagList = new ArrayList<>();
    private double computedPriorityScore;
    private int priorityRank;
    private double urgencyComponent;
    private double circleBuzzComponent;
    private double availabilityComponent;
    private double freshnessComponent;
    private String urgencyTier = "NONE";
    private LocalDate earliestLeavingDate;
    private Long soonestLeavingDays;
    private String leavingPlatformName;
    private String leavingCountdownLabel;
    private boolean leavingOnOwnedPlatform;
    private boolean availableOnOwnedSubscription;
    private boolean freeToWatch;
    private BigDecimal cheapestPaidPrice;
    private long daysSinceLastInteraction;
    private long daysUntilAutoArchive;
    private boolean nearingArchive;
    private List<String> priorityReasons = new ArrayList<>();

    public WatchlistEntry() {
    }

    public WatchlistEntry(WatchlistItem watchlistItem,
                          MediaItem media,
                          Double circleAvgScore,
                          int circleReviewerCount,
                          boolean alreadyReviewedByUser,
                          Double userLatestScore,
                          LocalDate userLatestWatchedDate) {
        this.watchlistItem = watchlistItem;
        this.media = media;
        this.circleAvgScore = circleAvgScore;
        this.circleReviewerCount = circleReviewerCount;
        this.alreadyReviewedByUser = alreadyReviewedByUser;
        this.userLatestScore = userLatestScore;
        this.userLatestWatchedDate = userLatestWatchedDate;
        this.computedPriorityScore = watchlistItem != null ? watchlistItem.getPriorityScore() : 0.0;
        this.resolvedPosterUrl = media != null ? resolvePosterUrl(media.getPosterPath()) : null;
        this.series = media != null && isSeriesMediaType(media.getMediaType());
    }

    public WatchlistItem getWatchlistItem() {
        return watchlistItem;
    }

    public void setWatchlistItem(WatchlistItem watchlistItem) {
        this.watchlistItem = watchlistItem;
    }

    public MediaItem getMedia() {
        return media;
    }

    public void setMedia(MediaItem media) {
        this.media = media;
    }

    public Double getCircleAvgScore() {
        return circleAvgScore;
    }

    public void setCircleAvgScore(Double circleAvgScore) {
        this.circleAvgScore = circleAvgScore;
    }

    public int getCircleReviewerCount() {
        return circleReviewerCount;
    }

    public void setCircleReviewerCount(int circleReviewerCount) {
        this.circleReviewerCount = circleReviewerCount;
    }

    public boolean isAlreadyReviewedByUser() {
        return alreadyReviewedByUser;
    }

    public void setAlreadyReviewedByUser(boolean alreadyReviewedByUser) {
        this.alreadyReviewedByUser = alreadyReviewedByUser;
    }

    public Double getUserLatestScore() {
        return userLatestScore;
    }

    public void setUserLatestScore(Double userLatestScore) {
        this.userLatestScore = userLatestScore;
    }

    public LocalDate getUserLatestWatchedDate() {
        return userLatestWatchedDate;
    }

    public void setUserLatestWatchedDate(LocalDate userLatestWatchedDate) {
        this.userLatestWatchedDate = userLatestWatchedDate;
    }

    public List<StreamingAvailability> getAvailabilities() {
        return availabilities;
    }

    public void setAvailabilities(List<StreamingAvailability> availabilities) {
        this.availabilities = availabilities != null ? availabilities : new ArrayList<>();
    }

    public List<StreamingAvailability> getOwnedAvailabilities() {
        return ownedAvailabilities;
    }

    public void setOwnedAvailabilities(List<StreamingAvailability> ownedAvailabilities) {
        this.ownedAvailabilities = ownedAvailabilities != null ? ownedAvailabilities : new ArrayList<>();
    }

    public String getResolvedPosterUrl() {
        return resolvedPosterUrl;
    }

    public void setResolvedPosterUrl(String resolvedPosterUrl) {
        this.resolvedPosterUrl = resolvedPosterUrl;
    }

    public boolean isSeries() {
        return series;
    }

    public void setSeries(boolean series) {
        this.series = series;
    }

    public String getFormattedRuntime() {
        return formattedRuntime;
    }

    public void setFormattedRuntime(String formattedRuntime) {
        this.formattedRuntime = formattedRuntime;
    }

    public List<String> getVibeTagList() {
        return vibeTagList;
    }

    public void setVibeTagList(List<String> vibeTagList) {
        this.vibeTagList = vibeTagList != null ? vibeTagList : new ArrayList<>();
    }

    public double getComputedPriorityScore() {
        return computedPriorityScore;
    }

    public void setComputedPriorityScore(double computedPriorityScore) {
        this.computedPriorityScore = computedPriorityScore;
    }

    public int getPriorityRank() {
        return priorityRank;
    }

    public void setPriorityRank(int priorityRank) {
        this.priorityRank = priorityRank;
    }

    public double getUrgencyComponent() {
        return urgencyComponent;
    }

    public void setUrgencyComponent(double urgencyComponent) {
        this.urgencyComponent = urgencyComponent;
    }

    public double getCircleBuzzComponent() {
        return circleBuzzComponent;
    }

    public void setCircleBuzzComponent(double circleBuzzComponent) {
        this.circleBuzzComponent = circleBuzzComponent;
    }

    public double getAvailabilityComponent() {
        return availabilityComponent;
    }

    public void setAvailabilityComponent(double availabilityComponent) {
        this.availabilityComponent = availabilityComponent;
    }

    public double getFreshnessComponent() {
        return freshnessComponent;
    }

    public void setFreshnessComponent(double freshnessComponent) {
        this.freshnessComponent = freshnessComponent;
    }

    public String getUrgencyTier() {
        return urgencyTier;
    }

    public void setUrgencyTier(String urgencyTier) {
        this.urgencyTier = urgencyTier;
    }

    public LocalDate getEarliestLeavingDate() {
        return earliestLeavingDate;
    }

    public void setEarliestLeavingDate(LocalDate earliestLeavingDate) {
        this.earliestLeavingDate = earliestLeavingDate;
    }

    public Long getSoonestLeavingDays() {
        return soonestLeavingDays;
    }

    public void setSoonestLeavingDays(Long soonestLeavingDays) {
        this.soonestLeavingDays = soonestLeavingDays;
    }

    public String getLeavingPlatformName() {
        return leavingPlatformName;
    }

    public void setLeavingPlatformName(String leavingPlatformName) {
        this.leavingPlatformName = leavingPlatformName;
    }

    public String getLeavingCountdownLabel() {
        return leavingCountdownLabel;
    }

    public void setLeavingCountdownLabel(String leavingCountdownLabel) {
        this.leavingCountdownLabel = leavingCountdownLabel;
    }

    public boolean isLeavingOnOwnedPlatform() {
        return leavingOnOwnedPlatform;
    }

    public void setLeavingOnOwnedPlatform(boolean leavingOnOwnedPlatform) {
        this.leavingOnOwnedPlatform = leavingOnOwnedPlatform;
    }

    public boolean isAvailableOnOwnedSubscription() {
        return availableOnOwnedSubscription;
    }

    public void setAvailableOnOwnedSubscription(boolean availableOnOwnedSubscription) {
        this.availableOnOwnedSubscription = availableOnOwnedSubscription;
    }

    public boolean isFreeToWatch() {
        return freeToWatch;
    }

    public void setFreeToWatch(boolean freeToWatch) {
        this.freeToWatch = freeToWatch;
    }

    public BigDecimal getCheapestPaidPrice() {
        return cheapestPaidPrice;
    }

    public void setCheapestPaidPrice(BigDecimal cheapestPaidPrice) {
        this.cheapestPaidPrice = cheapestPaidPrice;
    }

    public long getDaysSinceLastInteraction() {
        return daysSinceLastInteraction;
    }

    public void setDaysSinceLastInteraction(long daysSinceLastInteraction) {
        this.daysSinceLastInteraction = daysSinceLastInteraction;
    }

    public long getDaysUntilAutoArchive() {
        return daysUntilAutoArchive;
    }

    public void setDaysUntilAutoArchive(long daysUntilAutoArchive) {
        this.daysUntilAutoArchive = daysUntilAutoArchive;
    }

    public boolean isNearingArchive() {
        return nearingArchive;
    }

    public void setNearingArchive(boolean nearingArchive) {
        this.nearingArchive = nearingArchive;
    }

    public List<String> getPriorityReasons() {
        return priorityReasons;
    }

    public void setPriorityReasons(List<String> priorityReasons) {
        this.priorityReasons = priorityReasons != null ? priorityReasons : new ArrayList<>();
    }

    public Long getWatchlistId() {
        return watchlistItem != null ? watchlistItem.getId() : null;
    }

    public Long getMediaId() {
        if (media != null && media.getId() != null) {
            return media.getId();
        }
        return watchlistItem != null ? watchlistItem.getMediaId() : null;
    }

    public boolean isArchived() {
        return watchlistItem != null && watchlistItem.isArchived();
    }

    public LocalDateTime getAddedAt() {
        return watchlistItem != null ? watchlistItem.getAddedAt() : null;
    }

    public LocalDateTime getLastInteractedAt() {
        return watchlistItem != null ? watchlistItem.getLastInteractedAt() : null;
    }

    public double getPersistedPriorityScore() {
        return watchlistItem != null ? watchlistItem.getPriorityScore() : 0.0;
    }

    public boolean hasCircleRating() {
        return circleReviewerCount > 0 && circleAvgScore != null;
    }

    public boolean hasUpcomingLeavingDate() {
        return soonestLeavingDays != null && soonestLeavingDays >= 0;
    }

    public boolean isLeavingSoon() {
        return soonestLeavingDays != null && soonestLeavingDays >= 0 && soonestLeavingDays <= 30L;
    }

    public int getPriorityPercent() {
        return (int) Math.max(0L, Math.min(100L, Math.round(computedPriorityScore)));
    }

    public String getPlatformDetailUrl() {
        Long mediaId = getMediaId();
        return mediaId != null ? "/platforms/media/" + mediaId : null;
    }

    public String getReviewDetailUrl() {
        Long mediaId = getMediaId();
        return mediaId != null ? "/reviews/media/" + mediaId : null;
    }

    public String getEpisodeTrackerUrl() {
        Long mediaId = getMediaId();
        return series && mediaId != null ? "/episodes/" + mediaId : null;
    }

    public static boolean isSeriesMediaType(String mediaType) {
        if (mediaType == null || mediaType.isBlank()) {
            return false;
        }
        String normalized = mediaType.trim().toUpperCase(Locale.ROOT);
        return "SERIES".equals(normalized) || "TV".equals(normalized);
    }

    public static String resolvePosterUrl(String posterPath) {
        if (posterPath == null || posterPath.isBlank()) {
            return null;
        }
        String trimmed = posterPath.trim();
        String lower = trimmed.toLowerCase(Locale.ROOT);
        if (lower.startsWith("http://") || lower.startsWith("https://")) {
            return trimmed;
        }
        String cleanPath = trimmed.replaceFirst("^/+", "");
        if (cleanPath.isEmpty()) {
            return null;
        }
        return TMDB_IMAGE_BASE + "/" + cleanPath;
    }
}
