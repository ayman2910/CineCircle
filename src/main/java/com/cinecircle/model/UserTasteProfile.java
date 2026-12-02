package com.cinecircle.model;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Per-user taste profile (deduplicated genre affinities, review counts, and owned streaming
 * subscriptions) used for Feature F03 personalization and cold-start handling.
 */
public class UserTasteProfile {

    private Long userId;
    private int totalReviewedCount;
    private Double overallAvgScore;
    private List<GenreAffinity> genreAffinities = new ArrayList<>();
    private List<String> ownedPlatforms = new ArrayList<>();

    public UserTasteProfile() {
    }

    public UserTasteProfile(Long userId) {
        this.userId = userId;
    }

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    public int getTotalReviewedCount() {
        return totalReviewedCount;
    }

    public void setTotalReviewedCount(int totalReviewedCount) {
        this.totalReviewedCount = totalReviewedCount;
    }

    public Double getOverallAvgScore() {
        return overallAvgScore;
    }

    public void setOverallAvgScore(Double overallAvgScore) {
        this.overallAvgScore = overallAvgScore;
    }

    public List<GenreAffinity> getGenreAffinities() {
        return genreAffinities;
    }

    public void setGenreAffinities(List<GenreAffinity> genreAffinities) {
        this.genreAffinities = genreAffinities != null ? genreAffinities : new ArrayList<>();
    }

    public List<String> getOwnedPlatforms() {
        return ownedPlatforms;
    }

    public void setOwnedPlatforms(List<String> ownedPlatforms) {
        this.ownedPlatforms = ownedPlatforms != null ? ownedPlatforms : new ArrayList<>();
    }

    public boolean isColdStart() {
        return totalReviewedCount <= 0;
    }

    public boolean isPersonalized() {
        return totalReviewedCount > 0;
    }

    public boolean hasSubscriptions() {
        return ownedPlatforms != null && !ownedPlatforms.isEmpty();
    }

    /**
     * Returns trimmed, lowercased platform names for O(1) case-insensitive F02 matching.
     */
    public Set<String> getNormalizedOwnedPlatforms() {
        Set<String> normalized = new LinkedHashSet<>();
        if (ownedPlatforms == null) {
            return normalized;
        }
        for (String platform : ownedPlatforms) {
            if (platform != null) {
                String trimmed = platform.trim();
                if (!trimmed.isEmpty()) {
                    normalized.add(trimmed.toLowerCase(Locale.ROOT));
                }
            }
        }
        return normalized;
    }

    /**
     * Returns genre affinities keyed by trimmed, lowercased genre name.
     */
    public Map<String, GenreAffinity> getGenreAffinityByNormalizedName() {
        Map<String, GenreAffinity> byName = new LinkedHashMap<>();
        if (genreAffinities == null) {
            return byName;
        }
        for (GenreAffinity affinity : genreAffinities) {
            if (affinity != null && affinity.getGenre() != null) {
                String trimmed = affinity.getGenre().trim();
                if (!trimmed.isEmpty()) {
                    byName.putIfAbsent(trimmed.toLowerCase(Locale.ROOT), affinity);
                }
            }
        }
        return byName;
    }

    /**
     * Aggregated user rating affinity for a single catalog genre.
     */
    public static class GenreAffinity {

        private String genre;
        private double avgScore;
        private int watchCount;

        public GenreAffinity() {
        }

        public GenreAffinity(String genre, double avgScore, int watchCount) {
            this.genre = genre;
            this.avgScore = avgScore;
            this.watchCount = watchCount;
        }

        public String getGenre() {
            return genre;
        }

        public void setGenre(String genre) {
            this.genre = genre;
        }

        public double getAvgScore() {
            return avgScore;
        }

        public void setAvgScore(double avgScore) {
            this.avgScore = avgScore;
        }

        public int getWatchCount() {
            return watchCount;
        }

        public void setWatchCount(int watchCount) {
            this.watchCount = watchCount;
        }
    }
}
