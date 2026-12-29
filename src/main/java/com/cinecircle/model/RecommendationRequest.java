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

    private boolean submitted;
    private boolean surpriseMode;
    private boolean editMode;
    private List<String> moods = new ArrayList<>();
    private List<String> genres = new ArrayList<>();
    private String commitment = "STANDARD_MOVIE";
    private Integer customMaxRuntime;
    private String company = "SOLO";
    private String language = "";
    private String era = "";
    private int offset;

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

    public boolean isSubmitted() { return submitted; }
    public void setSubmitted(boolean submitted) { this.submitted = submitted; }

    public boolean isSurpriseMode() { return surpriseMode; }
    public void setSurpriseMode(boolean surpriseMode) { this.surpriseMode = surpriseMode; }

    public boolean isEditMode() { return editMode; }
    public void setEditMode(boolean editMode) { this.editMode = editMode; }

    public List<String> getMoods() { return moods; }
    public void setMoods(List<String> moods) { this.moods = moods != null ? new ArrayList<>(moods) : new ArrayList<>(); }

    public List<String> getGenres() { return genres; }
    public void setGenres(List<String> genres) { this.genres = genres != null ? new ArrayList<>(genres) : new ArrayList<>(); }

    public String getCommitment() { return commitment; }
    public void setCommitment(String commitment) { this.commitment = commitment; }

    public Integer getCustomMaxRuntime() { return customMaxRuntime; }
    public void setCustomMaxRuntime(Integer customMaxRuntime) { this.customMaxRuntime = customMaxRuntime; }

    public String getCompany() { return company; }
    public void setCompany(String company) { this.company = company; }

    public String getLanguage() { return language; }
    public void setLanguage(String language) { this.language = language != null ? language : ""; }

    public String getEra() { return era; }
    public void setEra(String era) { this.era = era != null ? era : ""; }

    public int getOffset() { return offset; }
    public void setOffset(int offset) { this.offset = offset; }
}
