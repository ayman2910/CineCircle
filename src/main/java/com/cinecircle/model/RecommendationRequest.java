package com.cinecircle.model;

import java.util.ArrayList;
import java.util.List;

/**
 * Filter and preference payload for Feature F03 ("What Should I Watch Tonight?").
 */
public class RecommendationRequest {

    private String mood;
    private Integer maxRuntime;
    private boolean familySafeOnly;
    private String mediaType = "MOVIE";
    private boolean onlyOwnedSubscriptions;
    private List<Long> excludedMediaIds = new ArrayList<>();

    public RecommendationRequest() {
    }

    public RecommendationRequest(String mood,
                                 Integer maxRuntime,
                                 boolean familySafeOnly,
                                 String mediaType) {
        this.mood = mood;
        this.maxRuntime = maxRuntime;
        this.familySafeOnly = familySafeOnly;
        this.mediaType = mediaType;
    }

    public String getMood() {
        return mood;
    }

    public void setMood(String mood) {
        this.mood = mood;
    }

    public Integer getMaxRuntime() {
        return maxRuntime;
    }

    public void setMaxRuntime(Integer maxRuntime) {
        this.maxRuntime = maxRuntime;
    }

    public boolean isFamilySafeOnly() {
        return familySafeOnly;
    }

    public void setFamilySafeOnly(boolean familySafeOnly) {
        this.familySafeOnly = familySafeOnly;
    }

    public String getMediaType() {
        return mediaType;
    }

    public void setMediaType(String mediaType) {
        this.mediaType = mediaType;
    }

    public boolean isOnlyOwnedSubscriptions() {
        return onlyOwnedSubscriptions;
    }

    public void setOnlyOwnedSubscriptions(boolean onlyOwnedSubscriptions) {
        this.onlyOwnedSubscriptions = onlyOwnedSubscriptions;
    }

    public List<Long> getExcludedMediaIds() {
        return excludedMediaIds;
    }

    public void setExcludedMediaIds(List<Long> excludedMediaIds) {
        this.excludedMediaIds = excludedMediaIds != null ? excludedMediaIds : new ArrayList<>();
    }
}
