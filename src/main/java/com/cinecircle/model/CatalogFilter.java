package com.cinecircle.model;

import java.util.Locale;

public class CatalogFilter {

    private String keyword;
    private String vibeTag;
    private Integer maxRuntime;
    private String mediaType = "ALL";
    private int page = 0;

    public CatalogFilter() {
    }

    public CatalogFilter(String keyword, String vibeTag, Integer maxRuntime, String mediaType, int page) {
        this.keyword = keyword;
        this.vibeTag = vibeTag;
        this.maxRuntime = maxRuntime;
        this.mediaType = mediaType;
        this.page = page;
    }

    public String getKeyword() {
        return keyword;
    }

    public void setKeyword(String keyword) {
        this.keyword = keyword;
    }

    public String getVibeTag() {
        return vibeTag;
    }

    public void setVibeTag(String vibeTag) {
        this.vibeTag = vibeTag;
    }

    public Integer getMaxRuntime() {
        return maxRuntime;
    }

    public void setMaxRuntime(Integer maxRuntime) {
        this.maxRuntime = maxRuntime;
    }

    public String getMediaType() {
        return mediaType;
    }

    public void setMediaType(String mediaType) {
        this.mediaType = mediaType;
    }

    public int getPage() {
        return page;
    }

    public void setPage(int page) {
        this.page = page;
    }

    public CatalogFilter normalized() {
        String normKeyword = normalizeBlankToNull(this.keyword);
        String normVibeTag = normalizeBlankToNull(this.vibeTag);
        Integer normMaxRuntime = (this.maxRuntime != null && this.maxRuntime > 0) ? this.maxRuntime : null;
        String normMediaType = normalizeMediaType(this.mediaType);
        int normPage = Math.max(0, this.page);
        return new CatalogFilter(normKeyword, normVibeTag, normMaxRuntime, normMediaType, normPage);
    }

    private static String normalizeBlankToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String normalizeMediaType(String value) {
        if (value == null) {
            return "ALL";
        }
        String trimmed = value.trim().toUpperCase(Locale.ROOT);
        if ("MOVIE".equals(trimmed)) {
            return "MOVIE";
        }
        if ("SERIES".equals(trimmed) || "TV".equals(trimmed)) {
            return "SERIES";
        }
        return "ALL";
    }
}
