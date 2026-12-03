package com.cinecircle.model;

/**
 * Lightweight catalog option DTO for the Feature F04 "Add to Watchlist" picker,
 * representing a {@code media_items} entry not yet in the user's watchlist.
 */
public class WatchlistCatalogOption {

    private MediaItem media;
    private boolean alreadyReviewedByUser;
    private Double userLatestScore;
    private String resolvedPosterUrl;

    public WatchlistCatalogOption() {
    }

    public WatchlistCatalogOption(MediaItem media,
                                  boolean alreadyReviewedByUser,
                                  Double userLatestScore) {
        this.media = media;
        this.alreadyReviewedByUser = alreadyReviewedByUser;
        this.userLatestScore = userLatestScore;
        this.resolvedPosterUrl = media != null ? WatchlistEntry.resolvePosterUrl(media.getPosterPath()) : null;
    }

    public MediaItem getMedia() {
        return media;
    }

    public void setMedia(MediaItem media) {
        this.media = media;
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

    public String getResolvedPosterUrl() {
        return resolvedPosterUrl;
    }

    public void setResolvedPosterUrl(String resolvedPosterUrl) {
        this.resolvedPosterUrl = resolvedPosterUrl;
    }

    public Long getMediaId() {
        return media != null ? media.getId() : null;
    }

    public String getTitle() {
        return media != null ? media.getTitle() : null;
    }

    public boolean isSeries() {
        return media != null && WatchlistEntry.isSeriesMediaType(media.getMediaType());
    }
}
