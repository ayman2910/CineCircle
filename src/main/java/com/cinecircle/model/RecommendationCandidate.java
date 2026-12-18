package com.cinecircle.model;

import java.util.ArrayList;
import java.util.List;

/**
 * Unwatched candidate title paired with deduplicated community rating stats
 * and bulk-loaded streaming availability listings for Feature F03.
 */
public class RecommendationCandidate {

    private MediaItem media;
    private Double communityAvgScore;
    private int communityReviewerCount;
    private boolean inWatchlist;
    private List<StreamingAvailability> availabilities = new ArrayList<>();
    private boolean availabilityHydrated;

    private int familySafeYes;
    private int familySafeNo;
    private int awkwardWarn;
    private int awkwardTotal;
    private int jumpScaresWarn;
    private int jumpScaresTotal;
    private int violenceWarn;
    private int violenceTotal;

    public RecommendationCandidate() {
    }

    public RecommendationCandidate(MediaItem media,
                                   Double communityAvgScore,
                                   int communityReviewerCount) {
        this(media, communityAvgScore, communityReviewerCount, false);
    }

    public RecommendationCandidate(MediaItem media,
                                   Double communityAvgScore,
                                   int communityReviewerCount,
                                   boolean inWatchlist) {
        this.media = media;
        this.communityAvgScore = communityAvgScore;
        this.communityReviewerCount = communityReviewerCount;
        this.inWatchlist = inWatchlist;
    }

    public MediaItem getMedia() {
        return media;
    }

    public void setMedia(MediaItem media) {
        this.media = media;
    }

    public Double getCommunityAvgScore() {
        return communityAvgScore;
    }

    public void setCommunityAvgScore(Double communityAvgScore) {
        this.communityAvgScore = communityAvgScore;
    }

    public int getCommunityReviewerCount() {
        return communityReviewerCount;
    }

    public void setCommunityReviewerCount(int communityReviewerCount) {
        this.communityReviewerCount = communityReviewerCount;
    }

    public boolean isInWatchlist() {
        return inWatchlist;
    }

    public void setInWatchlist(boolean inWatchlist) {
        this.inWatchlist = inWatchlist;
    }

    public List<StreamingAvailability> getAvailabilities() {
        return availabilities;
    }

    public void setAvailabilities(List<StreamingAvailability> availabilities) {
        this.availabilities = availabilities != null ? availabilities : new ArrayList<>();
    }

    public Long getMediaId() {
        return media != null ? media.getId() : null;
    }

    public boolean hasCommunityRating() {
        return communityReviewerCount > 0 && communityAvgScore != null;
    }

    public boolean isAvailabilityHydrated() { return availabilityHydrated; }
    public void setAvailabilityHydrated(boolean availabilityHydrated) { this.availabilityHydrated = availabilityHydrated; }

    public int getFamilySafeYes() { return familySafeYes; }
    public void setFamilySafeYes(int familySafeYes) { this.familySafeYes = familySafeYes; }

    public int getFamilySafeNo() { return familySafeNo; }
    public void setFamilySafeNo(int familySafeNo) { this.familySafeNo = familySafeNo; }

    public int getAwkwardWarn() { return awkwardWarn; }
    public void setAwkwardWarn(int awkwardWarn) { this.awkwardWarn = awkwardWarn; }

    public int getAwkwardTotal() { return awkwardTotal; }
    public void setAwkwardTotal(int awkwardTotal) { this.awkwardTotal = awkwardTotal; }

    public int getJumpScaresWarn() { return jumpScaresWarn; }
    public void setJumpScaresWarn(int jumpScaresWarn) { this.jumpScaresWarn = jumpScaresWarn; }

    public int getJumpScaresTotal() { return jumpScaresTotal; }
    public void setJumpScaresTotal(int jumpScaresTotal) { this.jumpScaresTotal = jumpScaresTotal; }

    public int getViolenceWarn() { return violenceWarn; }
    public void setViolenceWarn(int violenceWarn) { this.violenceWarn = violenceWarn; }

    public int getViolenceTotal() { return violenceTotal; }
    public void setViolenceTotal(int violenceTotal) { this.violenceTotal = violenceTotal; }
}
