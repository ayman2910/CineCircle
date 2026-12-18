package com.cinecircle.model;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * Scored recommendation ViewModel DTO for Feature F03 ("What Should I Watch Tonight?").
 */
public class RecommendationPick {

    public record ScoreBreakdown(
            double vibeFitPoints,
            double vibeFitMax,
            int vibeFitPercent,
            double qualityPoints,
            double qualityMax,
            int qualityPercent,
            double tastePoints,
            double tasteMax,
            int tastePercent,
            double streamingPoints,
            double streamingMax,
            int streamingPercent,
            double synergyBonusPoints,
            String synergySummary
    ) {}

    private MediaItem media;
    private String resolvedPosterUrl;
    private int rank;
    private double matchScore;
    private int matchPercent;
    private Double communityAvgScore;
    private int communityReviewerCount;
    private List<StreamingAvailability> availabilities = new ArrayList<>();
    private List<StreamingAvailability> ownedAvailabilities = new ArrayList<>();
    private boolean availableOnOwnedSubscription;
    private boolean freeToWatch;
    private BigDecimal cheapestPaidPrice;
    private boolean inWatchlist;
    private List<String> matchReasons = new ArrayList<>();
    private List<String> vibeTagList = new ArrayList<>();

    private double moodScore;
    private double tasteScore;
    private double subscriptionScore;
    private double communityScore;

    private boolean series;
    private boolean moodMatched;
    private boolean fallbackPick;
    private String fallbackLabel;
    private String formattedRuntime;

    private String slotRoleLabel;
    private boolean hiddenGem;
    private String hookText;
    private boolean hasTaglineHook;
    private String trailerUrl;
    private String commitmentBadge;
    private boolean newRelease;
    private String collectionLabel;
    private String languageLabel;
    private String advancingChallengeTitle;
    private Long advancingChallengeId;
    private ScoreBreakdown scoreBreakdown;

    public RecommendationPick() {
    }

    public MediaItem getMedia() {
        return media;
    }

    public void setMedia(MediaItem media) {
        this.media = media;
    }

    public String getResolvedPosterUrl() {
        return resolvedPosterUrl;
    }

    public void setResolvedPosterUrl(String resolvedPosterUrl) {
        this.resolvedPosterUrl = resolvedPosterUrl;
    }

    public int getRank() {
        return rank;
    }

    public void setRank(int rank) {
        this.rank = rank;
    }

    public double getMatchScore() {
        return matchScore;
    }

    public void setMatchScore(double matchScore) {
        this.matchScore = matchScore;
    }

    public int getMatchPercent() {
        return matchPercent;
    }

    public void setMatchPercent(int matchPercent) {
        this.matchPercent = matchPercent;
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

    public boolean isInWatchlist() {
        return inWatchlist;
    }

    public void setInWatchlist(boolean inWatchlist) {
        this.inWatchlist = inWatchlist;
    }

    public List<String> getMatchReasons() {
        return matchReasons;
    }

    public void setMatchReasons(List<String> matchReasons) {
        this.matchReasons = matchReasons != null ? matchReasons : new ArrayList<>();
    }

    public List<String> getVibeTagList() {
        return vibeTagList;
    }

    public void setVibeTagList(List<String> vibeTagList) {
        this.vibeTagList = vibeTagList != null ? vibeTagList : new ArrayList<>();
    }

    public double getMoodScore() {
        return moodScore;
    }

    public void setMoodScore(double moodScore) {
        this.moodScore = moodScore;
    }

    public double getTasteScore() {
        return tasteScore;
    }

    public void setTasteScore(double tasteScore) {
        this.tasteScore = tasteScore;
    }

    public double getSubscriptionScore() {
        return subscriptionScore;
    }

    public void setSubscriptionScore(double subscriptionScore) {
        this.subscriptionScore = subscriptionScore;
    }

    public double getCommunityScore() {
        return communityScore;
    }

    public void setCommunityScore(double communityScore) {
        this.communityScore = communityScore;
    }

    public boolean isSeries() {
        return series;
    }

    public void setSeries(boolean series) {
        this.series = series;
    }

    public boolean isMoodMatched() {
        return moodMatched;
    }

    public void setMoodMatched(boolean moodMatched) {
        this.moodMatched = moodMatched;
    }

    public boolean isFallbackPick() {
        return fallbackPick;
    }

    public void setFallbackPick(boolean fallbackPick) {
        this.fallbackPick = fallbackPick;
    }

    public String getFallbackLabel() {
        return fallbackLabel;
    }

    public void setFallbackLabel(String fallbackLabel) {
        this.fallbackLabel = fallbackLabel;
    }

    public String getFormattedRuntime() {
        return formattedRuntime;
    }

    public void setFormattedRuntime(String formattedRuntime) {
        this.formattedRuntime = formattedRuntime;
    }

    public String getPlatformDetailUrl() {
        return media != null && media.getId() != null ? "/platforms/media/" + media.getId() : null;
    }

    public String getReviewDetailUrl() {
        return media != null && media.getId() != null ? "/reviews/media/" + media.getId() : null;
    }

    public String getEpisodeTrackerUrl() {
        return series && media != null && media.getId() != null ? "/episodes/" + media.getId() : null;
    }

    public String getSlotRoleLabel() { return slotRoleLabel; }
    public void setSlotRoleLabel(String slotRoleLabel) { this.slotRoleLabel = slotRoleLabel; }

    public boolean isHiddenGem() { return hiddenGem; }
    public void setHiddenGem(boolean hiddenGem) { this.hiddenGem = hiddenGem; }

    public String getHookText() { return hookText; }
    public void setHookText(String hookText) { this.hookText = hookText; }

    public boolean isHasTaglineHook() { return hasTaglineHook; }
    public void setHasTaglineHook(boolean hasTaglineHook) { this.hasTaglineHook = hasTaglineHook; }

    public String getTrailerUrl() { return trailerUrl; }
    public void setTrailerUrl(String trailerUrl) { this.trailerUrl = trailerUrl; }

    public String getCommitmentBadge() { return commitmentBadge; }
    public void setCommitmentBadge(String commitmentBadge) { this.commitmentBadge = commitmentBadge; }

    public boolean isNewRelease() { return newRelease; }
    public void setNewRelease(boolean newRelease) { this.newRelease = newRelease; }

    public String getCollectionLabel() { return collectionLabel; }
    public void setCollectionLabel(String collectionLabel) { this.collectionLabel = collectionLabel; }

    public String getLanguageLabel() { return languageLabel; }
    public void setLanguageLabel(String languageLabel) { this.languageLabel = languageLabel; }

    public String getAdvancingChallengeTitle() { return advancingChallengeTitle; }
    public void setAdvancingChallengeTitle(String advancingChallengeTitle) { this.advancingChallengeTitle = advancingChallengeTitle; }

    public Long getAdvancingChallengeId() { return advancingChallengeId; }
    public void setAdvancingChallengeId(Long advancingChallengeId) { this.advancingChallengeId = advancingChallengeId; }

    public ScoreBreakdown getScoreBreakdown() { return scoreBreakdown; }
    public void setScoreBreakdown(ScoreBreakdown scoreBreakdown) { this.scoreBreakdown = scoreBreakdown; }
}
