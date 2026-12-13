package com.cinecircle.model;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Plain POJO representing a single 5-category review row in {@code episode_reviews}
 * along with the reviewer display name.
 */
public class EpisodeReview {

    private Long id;
    private Long userId;
    private Long episodeId;
    private int storyScore;
    private int actingScore;
    private int visualsScore;
    private int musicScore;
    private int rewatchScore;
    private double overallScore;
    private String reviewText;
    private LocalDate watchedDate;
    private LocalDateTime createdAt;

    private String authorName;

    // Feature F17: Episode Review Spoiler Shield & Moderation State
    private boolean containsSpoilers;
    private int reportCount;
    private boolean quarantined;
    private String moderationStatus = "CLEAN";
    private int riskScore;
    private String riskClues;
    private boolean reportedByViewer;
    private String visibleReviewText;
    private String spoilerMaskState = "VISIBLE";

    public EpisodeReview() {
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    public Long getEpisodeId() {
        return episodeId;
    }

    public void setEpisodeId(Long episodeId) {
        this.episodeId = episodeId;
    }

    public int getStoryScore() {
        return storyScore;
    }

    public void setStoryScore(int storyScore) {
        this.storyScore = storyScore;
    }

    public int getActingScore() {
        return actingScore;
    }

    public void setActingScore(int actingScore) {
        this.actingScore = actingScore;
    }

    public int getVisualsScore() {
        return visualsScore;
    }

    public void setVisualsScore(int visualsScore) {
        this.visualsScore = visualsScore;
    }

    public int getMusicScore() {
        return musicScore;
    }

    public void setMusicScore(int musicScore) {
        this.musicScore = musicScore;
    }

    public int getRewatchScore() {
        return rewatchScore;
    }

    public void setRewatchScore(int rewatchScore) {
        this.rewatchScore = rewatchScore;
    }

    public double getOverallScore() {
        return overallScore;
    }

    public void setOverallScore(double overallScore) {
        this.overallScore = overallScore;
    }

    public String getReviewText() {
        return reviewText;
    }

    public void setReviewText(String reviewText) {
        this.reviewText = reviewText;
    }

    public LocalDate getWatchedDate() {
        return watchedDate;
    }

    public void setWatchedDate(LocalDate watchedDate) {
        this.watchedDate = watchedDate;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public String getAuthorName() {
        return authorName;
    }

    public void setAuthorName(String authorName) {
        this.authorName = authorName;
    }

    public boolean isContainsSpoilers() { return containsSpoilers; }
    public void setContainsSpoilers(boolean containsSpoilers) { this.containsSpoilers = containsSpoilers; }

    public int getReportCount() { return reportCount; }
    public void setReportCount(int reportCount) { this.reportCount = reportCount; }

    public boolean isQuarantined() { return quarantined; }
    public void setQuarantined(boolean quarantined) { this.quarantined = quarantined; }

    public String getModerationStatus() { return moderationStatus; }
    public void setModerationStatus(String moderationStatus) { this.moderationStatus = moderationStatus; }

    public int getRiskScore() { return riskScore; }
    public void setRiskScore(int riskScore) { this.riskScore = riskScore; }

    public String getRiskClues() { return riskClues; }
    public void setRiskClues(String riskClues) { this.riskClues = riskClues; }

    public boolean isReportedByViewer() { return reportedByViewer; }
    public void setReportedByViewer(boolean reportedByViewer) { this.reportedByViewer = reportedByViewer; }

    public String getVisibleReviewText() {
        return "VISIBLE".equals(spoilerMaskState) || "REVEALED".equals(spoilerMaskState)
                ? (visibleReviewText != null ? visibleReviewText : reviewText)
                : null;
    }

    public void setVisibleReviewText(String visibleReviewText) { this.visibleReviewText = visibleReviewText; }

    public String getSpoilerMaskState() { return spoilerMaskState; }
    public void setSpoilerMaskState(String spoilerMaskState) { this.spoilerMaskState = spoilerMaskState; }

    public boolean isTextVisibleToViewer() {
        return "VISIBLE".equals(spoilerMaskState) || "REVEALED".equals(spoilerMaskState);
    }

    public boolean isRedactedByMod() {
        return "MOD_REDACTED".equalsIgnoreCase(moderationStatus) || "MOD_REDACTED".equals(spoilerMaskState);
    }
}
