package com.cinecircle.model;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * ViewModel DTO combining a {@link MediaItem} with its {@link StreamingAvailability}
 * listings and per-user subscription / pricing summary fields for Feature F2.
 */
public class MediaPlatformSummary {

    private MediaItem media;
    private String resolvedPosterUrl;
    private List<StreamingAvailability> availabilities = new ArrayList<>();
    private boolean matchesUserSubscription;
    private BigDecimal cheapestPaidPrice;
    private LocalDate earliestLeavingDate;
    private Long soonestLeavingDays;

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

    public boolean isMatchesUserSubscription() {
        return matchesUserSubscription;
    }

    public void setMatchesUserSubscription(boolean matchesUserSubscription) {
        this.matchesUserSubscription = matchesUserSubscription;
    }

    public BigDecimal getCheapestPaidPrice() {
        return cheapestPaidPrice;
    }

    public void setCheapestPaidPrice(BigDecimal cheapestPaidPrice) {
        this.cheapestPaidPrice = cheapestPaidPrice;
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
}
