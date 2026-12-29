package com.cinecircle.model;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * ViewModel DTO combining a catalog item with aggregated community 5-category
 * review averages and the logged-in user's latest overall rating for Feature F6.
 */
public class MediaReviewSummary {

    private static final String TMDB_BACKDROP_BASE = "https://image.tmdb.org/t/p/w1280";

    public record JoinedChallengeChip(long challengeId, String title, String url) {
    }

    private Long mediaId;
    private String title;
    private String mediaType;
    private String genre;
    private String country;
    private Integer releaseYear;
    private int runtimeMinutes;
    private String vibeTags;
    private String posterPath;
    private String overview;

    private int reviewerCount;
    private int totalReviewCount;
    private Double avgOverall;
    private Double avgStory;
    private Double avgActing;
    private Double avgVisuals;
    private Double avgMusic;
    private Double avgRewatch;

    private Double userOverallScore;
    private boolean inWatchlist;
    private boolean familySafe;

    private String director;
    private String topCast;
    private String originalLanguage;
    private String tagline;
    private String certification;
    private String trailerKey;
    private String backdropPath;
    private List<JoinedChallengeChip> matchingJoinedChallenges = List.of();

    public MediaReviewSummary() {
    }

    public Long getMediaId() {
        return mediaId;
    }

    public void setMediaId(Long mediaId) {
        this.mediaId = mediaId;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getMediaType() {
        return mediaType;
    }

    public void setMediaType(String mediaType) {
        this.mediaType = mediaType;
    }

    public String getGenre() {
        return genre;
    }

    public void setGenre(String genre) {
        this.genre = genre;
    }

    public String getCountry() {
        return country;
    }

    public void setCountry(String country) {
        this.country = country;
    }

    public Integer getReleaseYear() {
        return releaseYear;
    }

    public void setReleaseYear(Integer releaseYear) {
        this.releaseYear = releaseYear;
    }

    public int getRuntimeMinutes() {
        return runtimeMinutes;
    }

    public void setRuntimeMinutes(int runtimeMinutes) {
        this.runtimeMinutes = runtimeMinutes;
    }

    public String getVibeTags() {
        return vibeTags;
    }

    public void setVibeTags(String vibeTags) {
        this.vibeTags = vibeTags;
    }

    public String getPosterPath() {
        return posterPath;
    }

    public void setPosterPath(String posterPath) {
        this.posterPath = posterPath;
    }

    public String getOverview() {
        return overview;
    }

    public void setOverview(String overview) {
        this.overview = overview;
    }

    public int getReviewerCount() {
        return reviewerCount;
    }

    public void setReviewerCount(int reviewerCount) {
        this.reviewerCount = reviewerCount;
    }

    public int getTotalReviewCount() {
        return totalReviewCount;
    }

    public void setTotalReviewCount(int totalReviewCount) {
        this.totalReviewCount = totalReviewCount;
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

    public boolean isInWatchlist() {
        return inWatchlist;
    }

    public void setInWatchlist(boolean inWatchlist) {
        this.inWatchlist = inWatchlist;
    }

    public boolean isFamilySafe() {
        return familySafe;
    }

    public void setFamilySafe(boolean familySafe) {
        this.familySafe = familySafe;
    }

    public String getDirector() {
        return director;
    }

    public void setDirector(String director) {
        this.director = director;
    }

    public String getTopCast() {
        return topCast;
    }

    public void setTopCast(String topCast) {
        this.topCast = topCast;
    }

    public String getOriginalLanguage() {
        return originalLanguage;
    }

    public void setOriginalLanguage(String originalLanguage) {
        this.originalLanguage = originalLanguage;
    }

    public String getTagline() {
        return tagline;
    }

    public void setTagline(String tagline) {
        this.tagline = tagline;
    }

    public String getCertification() {
        return certification;
    }

    public void setCertification(String certification) {
        this.certification = certification;
    }

    public String getTrailerKey() {
        return trailerKey;
    }

    public void setTrailerKey(String trailerKey) {
        this.trailerKey = trailerKey;
    }

    public String getBackdropPath() {
        return backdropPath;
    }

    public void setBackdropPath(String backdropPath) {
        this.backdropPath = backdropPath;
    }

    public List<JoinedChallengeChip> getMatchingJoinedChallenges() {
        return matchingJoinedChallenges;
    }

    public void setMatchingJoinedChallenges(List<JoinedChallengeChip> matchingJoinedChallenges) {
        this.matchingJoinedChallenges = matchingJoinedChallenges != null ? matchingJoinedChallenges : List.of();
    }

    public String getDirectorLabel() {
        return isSeries() ? "Creator" : "Director";
    }

    public String getResolvedBackdropUrl() {
        if (backdropPath == null || backdropPath.isBlank()) {
            return null;
        }
        String trimmed = backdropPath.trim();
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            return trimmed;
        }
        return TMDB_BACKDROP_BASE + (trimmed.startsWith("/") ? trimmed : "/" + trimmed);
    }

    public String getTrailerUrl() {
        if (trailerKey == null || trailerKey.isBlank()) {
            return null;
        }
        return "https://www.youtube.com/watch?v=" + URLEncoder.encode(trailerKey.trim(), StandardCharsets.UTF_8);
    }

    public String getLanguageLabel() {
        if (originalLanguage == null || originalLanguage.isBlank()) {
            return null;
        }
        return switch (originalLanguage.trim().toLowerCase(Locale.ROOT)) {
            case "bn" -> "Bangla";
            case "en" -> "English";
            case "hi" -> "Hindi";
            case "ja" -> "Japanese";
            case "ko" -> "Korean";
            case "fr" -> "French";
            case "es" -> "Spanish";
            case "fa" -> "Persian";
            case "ta" -> "Tamil";
            case "te" -> "Telugu";
            case "zh" -> "Chinese";
            case "de" -> "German";
            case "it" -> "Italian";
            case "ml" -> "Malayalam";
            default -> originalLanguage.trim().toUpperCase(Locale.ROOT);
        };
    }

    public String getAdvisoryDetailUrl() {
        return mediaId != null ? "/advisories/media/" + mediaId : null;
    }

    public boolean isSeries() {
        if (mediaType == null || mediaType.isBlank()) {
            return false;
        }
        String normalized = mediaType.trim().toUpperCase(Locale.ROOT);
        return "SERIES".equals(normalized) || "TV".equals(normalized);
    }

    public String getPlatformDetailUrl() {
        return mediaId != null ? "/platforms/media/" + mediaId : null;
    }

    public String getEpisodeTrackerUrl() {
        return isSeries() && mediaId != null ? "/episodes/" + mediaId : null;
    }

    public List<String> getVibeTagList() {
        if (vibeTags == null || vibeTags.isBlank()) {
            return List.of();
        }
        String[] parts = vibeTags.split(",");
        Map<String, String> uniqueByLower = new LinkedHashMap<>();
        for (String part : parts) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) {
                uniqueByLower.putIfAbsent(trimmed.toLowerCase(Locale.ROOT), trimmed);
            }
        }
        return new ArrayList<>(uniqueByLower.values());
    }

    public String getFormattedVibeTags() {
        List<String> tags = getVibeTagList();
        return tags.isEmpty() ? "" : String.join(", ", tags);
    }

    /**
     * Resolves {@link #posterPath} into a displayable poster URL or {@code null}.
     */
    public String getResolvedPosterUrl() {
        return Review.resolvePosterUrl(posterPath);
    }

    /**
     * Returns {@code true} when the logged-in user has submitted at least one rating for this title.
     */
    public boolean isRatedByUser() {
        return userOverallScore != null;
    }

    /**
     * Returns {@code true} when at least one community member has reviewed this title.
     */
    public boolean hasReviews() {
        return reviewerCount > 0;
    }
}
