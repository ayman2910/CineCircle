package com.cinecircle.model;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Locale;

/**
 * Plain POJO representing a 5-category review row in {@code reviews}
 * along with joined author and media display fields for F6 views.
 */
public class Review {

    private static final String TMDB_IMAGE_BASE = "https://image.tmdb.org/t/p/w500";

    private Long id;
    private Long userId;
    private Long mediaId;
    private int storyScore;
    private int actingScore;
    private int visualsScore;
    private int musicScore;
    private int rewatchScore;
    private double overallScore;
    private String reviewText;
    private boolean rewatch;
    private LocalDate watchedDate;
    private LocalDateTime createdAt;

    private String authorName;
    private String mediaTitle;
    private String mediaType;
    private Integer mediaReleaseYear;
    private String mediaPosterPath;

    // Feature F17: Review Spoiler Shield & Moderation State
    private boolean containsSpoilers;
    private int reportCount;
    private boolean quarantined;
    private String moderationStatus = "CLEAN";
    private int riskScore;
    private String riskClues;
    private boolean reportedByViewer;
    private String visibleReviewText;
    private String spoilerMaskState = "VISIBLE";

    public Review() {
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

    public Long getMediaId() {
        return mediaId;
    }

    public void setMediaId(Long mediaId) {
        this.mediaId = mediaId;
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

    public boolean isRewatch() {
        return rewatch;
    }

    public void setRewatch(boolean rewatch) {
        this.rewatch = rewatch;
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

    public String getMediaTitle() {
        return mediaTitle;
    }

    public void setMediaTitle(String mediaTitle) {
        this.mediaTitle = mediaTitle;
    }

    public String getMediaType() {
        return mediaType;
    }

    public void setMediaType(String mediaType) {
        this.mediaType = mediaType;
    }

    public Integer getMediaReleaseYear() {
        return mediaReleaseYear;
    }

    public void setMediaReleaseYear(Integer mediaReleaseYear) {
        this.mediaReleaseYear = mediaReleaseYear;
    }

    public String getMediaPosterPath() {
        return mediaPosterPath;
    }

    public void setMediaPosterPath(String mediaPosterPath) {
        this.mediaPosterPath = mediaPosterPath;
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

    /**
     * Resolves {@link #mediaPosterPath} into a displayable poster URL or {@code null}.
     */
    public String getResolvedPosterUrl() {
        return resolvePosterUrl(mediaPosterPath);
    }

    /**
     * Resolves a TMDB relative poster path or full URL into a displayable URL.
     */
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
