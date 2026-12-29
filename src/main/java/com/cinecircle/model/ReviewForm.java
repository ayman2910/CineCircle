package com.cinecircle.model;

import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDate;

/**
 * Form-binding DTO for creating, editing, or logging a rewatch 5-category review in Feature F6.
 */
public class ReviewForm {

    private Long editingReviewId;
    private Integer storyScore = 7;
    private Integer actingScore = 7;
    private Integer visualsScore = 7;
    private Integer musicScore = 7;
    private Integer rewatchScore = 7;
    private String reviewText;

    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate watchedDate = LocalDate.now();

    private boolean logAsRewatch = false;
    private boolean containsSpoilers = false;
    private boolean acknowledgeRiskWarning = false;

    public ReviewForm() {
    }

    public Long getEditingReviewId() {
        return editingReviewId;
    }

    public void setEditingReviewId(Long editingReviewId) {
        this.editingReviewId = editingReviewId;
    }

    public Integer getStoryScore() {
        return storyScore;
    }

    public void setStoryScore(Integer storyScore) {
        this.storyScore = storyScore;
    }

    public Integer getActingScore() {
        return actingScore;
    }

    public void setActingScore(Integer actingScore) {
        this.actingScore = actingScore;
    }

    public Integer getVisualsScore() {
        return visualsScore;
    }

    public void setVisualsScore(Integer visualsScore) {
        this.visualsScore = visualsScore;
    }

    public Integer getMusicScore() {
        return musicScore;
    }

    public void setMusicScore(Integer musicScore) {
        this.musicScore = musicScore;
    }

    public Integer getRewatchScore() {
        return rewatchScore;
    }

    public void setRewatchScore(Integer rewatchScore) {
        this.rewatchScore = rewatchScore;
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

    public boolean isLogAsRewatch() {
        return logAsRewatch;
    }

    public void setLogAsRewatch(boolean logAsRewatch) {
        this.logAsRewatch = logAsRewatch;
    }

    public boolean isContainsSpoilers() {
        return containsSpoilers;
    }

    public void setContainsSpoilers(boolean containsSpoilers) {
        this.containsSpoilers = containsSpoilers;
    }

    public boolean isAcknowledgeRiskWarning() {
        return acknowledgeRiskWarning;
    }

    public void setAcknowledgeRiskWarning(boolean acknowledgeRiskWarning) {
        this.acknowledgeRiskWarning = acknowledgeRiskWarning;
    }
}
