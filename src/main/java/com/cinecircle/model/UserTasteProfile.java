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

    public record SignalAffinity(String key, double avgScore, int watchCount) {}

    private Long userId;
    private int totalReviewedCount;
    private Double overallAvgScore;
    private List<GenreAffinity> genreAffinities = new ArrayList<>();
    private List<SignalAffinity> languageAffinities = new ArrayList<>();
    private List<SignalAffinity> directorAffinities = new ArrayList<>();
    private List<SignalAffinity> actorAffinities = new ArrayList<>();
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

    public List<SignalAffinity> getLanguageAffinities() {
        return languageAffinities;
    }

    public void setLanguageAffinities(List<SignalAffinity> languageAffinities) {
        this.languageAffinities = languageAffinities != null ? languageAffinities : new ArrayList<>();
    }

    public List<SignalAffinity> getDirectorAffinities() {
        return directorAffinities;
    }

    public void setDirectorAffinities(List<SignalAffinity> directorAffinities) {
        this.directorAffinities = directorAffinities != null ? directorAffinities : new ArrayList<>();
    }

    public List<SignalAffinity> getActorAffinities() {
        return actorAffinities;
    }

    public void setActorAffinities(List<SignalAffinity> actorAffinities) {
        this.actorAffinities = actorAffinities != null ? actorAffinities : new ArrayList<>();
    }

    public Map<String, SignalAffinity> getLanguageAffinityMap() {
        return toNormalizedSignalMap(languageAffinities);
    }

    public Map<String, SignalAffinity> getDirectorAffinityMap() {
        return toNormalizedSignalMap(directorAffinities);
    }

    public Map<String, SignalAffinity> getActorAffinityMap() {
        return toNormalizedSignalMap(actorAffinities);
    }

    private static Map<String, SignalAffinity> toNormalizedSignalMap(List<SignalAffinity> list) {
        Map<String, SignalAffinity> byKey = new LinkedHashMap<>();
        if (list == null) {
            return byKey;
        }
        for (SignalAffinity affinity : list) {
            if (affinity != null && affinity.key() != null && !affinity.key().isBlank()) {
                byKey.putIfAbsent(affinity.key().trim().toLowerCase(Locale.ROOT), affinity);
            }
        }
        return byKey;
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
