package com.cinecircle.model;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * ViewModel DTO combining a {@link MediaItem} with its {@link StreamingAvailability}
 * listings and per-user subscription / pricing summary fields for Feature F2.
 */
public class MediaPlatformSummary {

    public static final int MAX_CARD_LISTINGS = 3;

    private MediaItem media;
    private String resolvedPosterUrl;
    private List<StreamingAvailability> availabilities = new ArrayList<>();
    private List<String> vibeTagList = new ArrayList<>();
    private boolean matchesUserSubscription;
    private boolean freeToWatch;
    private boolean series;
    private BigDecimal cheapestPaidPrice;
    private String bestWayLabel = "Not listed yet";
    private String bestWayTone = "MUTED";
    private boolean inWatchlist;
    private String resolvedBackdropUrl;
    private String trailerUrl;
    private String tmdbWatchUrl;
    private String languageLabel;
    private boolean newRelease;
    private String formattedTmdbRating;

    public MediaPlatformSummary() {
    }

    public MediaPlatformSummary(MediaItem media) {
        this.media = media;
    }

    public MediaPlatformSummary(MediaItem media,
                                String resolvedPosterUrl,
                                List<StreamingAvailability> availabilities) {
        this.media = media;
        this.resolvedPosterUrl = resolvedPosterUrl;
        this.availabilities = availabilities != null ? availabilities : new ArrayList<>();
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

    public List<StreamingAvailability> getAvailabilities() {
        return availabilities;
    }

    public void setAvailabilities(List<StreamingAvailability> availabilities) {
        this.availabilities = availabilities != null ? availabilities : new ArrayList<>();
    }

    public List<StreamingAvailability> getCardAvailabilities() {
        if (availabilities == null || availabilities.isEmpty()) {
            return List.of();
        }
        List<StreamingAvailability> preview = new ArrayList<>(MAX_CARD_LISTINGS);
        Set<String> seenPlatforms = new LinkedHashSet<>();
        for (StreamingAvailability sa : availabilities) {
            if (sa == null) {
                continue;
            }
            String key = sa.getPlatformName() != null
                    ? sa.getPlatformName().trim().toLowerCase(Locale.ROOT)
                    : "";
            if (seenPlatforms.add(key)) {
                preview.add(sa);
                if (preview.size() == MAX_CARD_LISTINGS) {
                    break;
                }
            }
        }
        return preview;
    }

    public int getExtraCardAvailabilityCount() {
        if (availabilities == null || availabilities.isEmpty()) {
            return 0;
        }
        return Math.max(0, availabilities.size() - getCardAvailabilities().size());
    }

    public List<String> getVibeTagList() {
        return vibeTagList;
    }

    public void setVibeTagList(List<String> vibeTagList) {
        this.vibeTagList = vibeTagList != null ? vibeTagList : new ArrayList<>();
    }

    public String getFormattedVibeTags() {
        if (vibeTagList == null || vibeTagList.isEmpty()) {
            return "";
        }
        return String.join(", ", vibeTagList);
    }

    public boolean isMatchesUserSubscription() {
        return matchesUserSubscription;
    }

    public void setMatchesUserSubscription(boolean matchesUserSubscription) {
        this.matchesUserSubscription = matchesUserSubscription;
    }

    public boolean isFreeToWatch() {
        return freeToWatch;
    }

    public void setFreeToWatch(boolean freeToWatch) {
        this.freeToWatch = freeToWatch;
    }

    public boolean isSeries() {
        return series;
    }

    public void setSeries(boolean series) {
        this.series = series;
    }

    public BigDecimal getCheapestPaidPrice() {
        return cheapestPaidPrice;
    }

    public void setCheapestPaidPrice(BigDecimal cheapestPaidPrice) {
        this.cheapestPaidPrice = cheapestPaidPrice;
    }

    public String getBestWayLabel() {
        return bestWayLabel;
    }

    public void setBestWayLabel(String bestWayLabel) {
        this.bestWayLabel = bestWayLabel;
    }

    public String getBestWayTone() {
        return bestWayTone;
    }

    public void setBestWayTone(String bestWayTone) {
        this.bestWayTone = bestWayTone;
    }

    public boolean isInWatchlist() {
        return inWatchlist;
    }

    public void setInWatchlist(boolean inWatchlist) {
        this.inWatchlist = inWatchlist;
    }

    public String getResolvedBackdropUrl() {
        return resolvedBackdropUrl;
    }

    public void setResolvedBackdropUrl(String resolvedBackdropUrl) {
        this.resolvedBackdropUrl = resolvedBackdropUrl;
    }

    public String getTrailerUrl() {
        return trailerUrl;
    }

    public void setTrailerUrl(String trailerUrl) {
        this.trailerUrl = trailerUrl;
    }

    public String getTmdbWatchUrl() {
        return tmdbWatchUrl;
    }

    public void setTmdbWatchUrl(String tmdbWatchUrl) {
        this.tmdbWatchUrl = tmdbWatchUrl;
    }

    public String getLanguageLabel() {
        return languageLabel;
    }

    public void setLanguageLabel(String languageLabel) {
        this.languageLabel = languageLabel;
    }

    public boolean isNewRelease() {
        return newRelease;
    }

    public void setNewRelease(boolean newRelease) {
        this.newRelease = newRelease;
    }

    public String getFormattedTmdbRating() {
        return formattedTmdbRating;
    }

    public void setFormattedTmdbRating(String formattedTmdbRating) {
        this.formattedTmdbRating = formattedTmdbRating;
    }

    public String getDirectorLabel() {
        return series ? "Creator" : "Director";
    }

    public boolean isWatchableNow() {
        return matchesUserSubscription || freeToWatch;
    }

    public int getPlatformCount() {
        return availabilities != null ? availabilities.size() : 0;
    }

    public String getReviewDetailUrl() {
        return media != null && media.getId() != null ? "/reviews/media/" + media.getId() : null;
    }

    public String getEpisodeTrackerUrl() {
        return series && media != null && media.getId() != null ? "/episodes/" + media.getId() : null;
    }
}
