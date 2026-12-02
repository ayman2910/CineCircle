package com.cinecircle.model;

import java.util.Locale;

/**
 * ViewModel DTO combining a single TV episode with its parent series metadata,
 * community 5-category {@code episode_reviews} averages, the current user's score,
 * and adjacent episode IDs for Prev/Next navigation.
 */
public class EpisodeReviewSummary {

    private Long episodeId;
    private Long seriesMediaId;
    private int seasonNumber;
    private int episodeNumber;
    private String title;
    private int runtimeMinutes;

    private String seriesTitle;
    private String seriesPosterPath;
    private Integer seriesReleaseYear;

    private int reviewCount;
    private Double avgOverall;
    private Double avgStory;
    private Double avgActing;
    private Double avgVisuals;
    private Double avgMusic;
    private Double avgRewatch;

    private Double userOverallScore;

    private Long prevEpisodeId;
    private Long nextEpisodeId;

    public EpisodeReviewSummary() {
    }

    public Long getEpisodeId() {
        return episodeId;
    }

    public void setEpisodeId(Long episodeId) {
        this.episodeId = episodeId;
    }

    public Long getSeriesMediaId() {
        return seriesMediaId;
    }

    public void setSeriesMediaId(Long seriesMediaId) {
        this.seriesMediaId = seriesMediaId;
    }

    public int getSeasonNumber() {
        return seasonNumber;
    }

    public void setSeasonNumber(int seasonNumber) {
        this.seasonNumber = seasonNumber;
    }

    public int getEpisodeNumber() {
        return episodeNumber;
    }

    public void setEpisodeNumber(int episodeNumber) {
        this.episodeNumber = episodeNumber;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public int getRuntimeMinutes() {
        return runtimeMinutes;
    }

    public void setRuntimeMinutes(int runtimeMinutes) {
        this.runtimeMinutes = runtimeMinutes;
    }

    public String getSeriesTitle() {
        return seriesTitle;
    }

    public void setSeriesTitle(String seriesTitle) {
        this.seriesTitle = seriesTitle;
    }

    public String getSeriesPosterPath() {
        return seriesPosterPath;
    }

    public void setSeriesPosterPath(String seriesPosterPath) {
        this.seriesPosterPath = seriesPosterPath;
    }

    public Integer getSeriesReleaseYear() {
        return seriesReleaseYear;
    }

    public void setSeriesReleaseYear(Integer seriesReleaseYear) {
        this.seriesReleaseYear = seriesReleaseYear;
    }

    public int getReviewCount() {
        return reviewCount;
    }

    public void setReviewCount(int reviewCount) {
        this.reviewCount = reviewCount;
    }

    public Double getAvgOverall() {
        return avgOverall;
    }

    public void setAvgOverall(Double avgOverall) {
        this.avgOverall = avgOverall;
    }

    public Double getAvgStory() {
        return avgStory;
    }

    public void setAvgStory(Double avgStory) {
        this.avgStory = avgStory;
    }

    public Double getAvgActing() {
        return avgActing;
    }

    public void setAvgActing(Double avgActing) {
        this.avgActing = avgActing;
    }

    public Double getAvgVisuals() {
        return avgVisuals;
    }

    public void setAvgVisuals(Double avgVisuals) {
        this.avgVisuals = avgVisuals;
    }

    public Double getAvgMusic() {
        return avgMusic;
    }

    public void setAvgMusic(Double avgMusic) {
        this.avgMusic = avgMusic;
    }

    public Double getAvgRewatch() {
        return avgRewatch;
    }

    public void setAvgRewatch(Double avgRewatch) {
        this.avgRewatch = avgRewatch;
    }

    public Double getUserOverallScore() {
        return userOverallScore;
    }

    public void setUserOverallScore(Double userOverallScore) {
        this.userOverallScore = userOverallScore;
    }

    public Long getPrevEpisodeId() {
        return prevEpisodeId;
    }

    public void setPrevEpisodeId(Long prevEpisodeId) {
        this.prevEpisodeId = prevEpisodeId;
    }

    public Long getNextEpisodeId() {
        return nextEpisodeId;
    }

    public void setNextEpisodeId(Long nextEpisodeId) {
        this.nextEpisodeId = nextEpisodeId;
    }

    /**
     * Formats the episode identifier in standard {@code S01E04} form.
     */
    public String getEpisodeCode() {
        return String.format(Locale.ROOT, "S%02dE%02d", seasonNumber, episodeNumber);
    }

    /**
     * Returns {@code true} when at least one community member has rated this episode.
     */
    public boolean hasReviews() {
        return reviewCount > 0;
    }

    /**
     * Returns {@code true} when the logged-in user has rated this episode.
     */
    public boolean isRatedByUser() {
        return userOverallScore != null;
    }

    /**
     * Resolves {@link #seriesPosterPath} into a displayable TMDB poster URL or {@code null}.
     */
    public String getResolvedSeriesPosterUrl() {
        return Review.resolvePosterUrl(seriesPosterPath);
    }
}
