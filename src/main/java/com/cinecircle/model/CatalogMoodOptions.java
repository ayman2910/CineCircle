package com.cinecircle.model;

import java.util.ArrayList;
import java.util.List;

/**
 * Distinct catalog mood/vibe tags and genres extracted dynamically from {@code media_items}
 * for Feature F03 mood chip rendering.
 */
public class CatalogMoodOptions {

    public static final int PRIMARY_VIBE_LIMIT = 8;

    private List<MoodOption> vibeOptions = new ArrayList<>();
    private List<MoodOption> genreOptions = new ArrayList<>();

    public CatalogMoodOptions() {
    }

    public List<MoodOption> getVibeOptions() {
        return vibeOptions;
    }

    public void setVibeOptions(List<MoodOption> vibeOptions) {
        this.vibeOptions = vibeOptions != null ? vibeOptions : new ArrayList<>();
    }

    public List<MoodOption> getGenreOptions() {
        return genreOptions;
    }

    public void setGenreOptions(List<MoodOption> genreOptions) {
        this.genreOptions = genreOptions != null ? genreOptions : new ArrayList<>();
    }

    public List<MoodOption> getPrimaryVibeOptions() {
        if (vibeOptions == null || vibeOptions.isEmpty()) {
            return List.of();
        }
        int end = Math.min(PRIMARY_VIBE_LIMIT, vibeOptions.size());
        return vibeOptions.subList(0, end);
    }

    public List<MoodOption> getMoreVibeOptions() {
        if (vibeOptions == null || vibeOptions.size() <= PRIMARY_VIBE_LIMIT) {
            return List.of();
        }
        return vibeOptions.subList(PRIMARY_VIBE_LIMIT, vibeOptions.size());
    }

    public boolean hasOverflowOptions() {
        return !getMoreVibeOptions().isEmpty() || (genreOptions != null && !genreOptions.isEmpty());
    }

    public int getOverflowOptionCount() {
        int moreVibes = getMoreVibeOptions().size();
        int genres = genreOptions != null ? genreOptions.size() : 0;
        return moreVibes + genres;
    }

    public String getOverflowToggleLabel() {
        int moreVibes = getMoreVibeOptions().size();
        int genres = genreOptions != null ? genreOptions.size() : 0;
        int total = moreVibes + genres;
        if (moreVibes > 0 && genres > 0) {
            return "Genres & More Vibes (+" + total + ")";
        }
        if (genres > 0) {
            return "Genres (+" + genres + ")";
        }
        if (moreVibes > 0) {
            return "More Vibes (+" + moreVibes + ")";
        }
        return "";
    }

    public boolean isActiveInOverflow(String activeMood) {
        if (activeMood == null || activeMood.isBlank()) {
            return false;
        }
        String trimmed = activeMood.trim();
        for (MoodOption opt : getMoreVibeOptions()) {
            if (opt != null && opt.getLabel() != null && opt.getLabel().equalsIgnoreCase(trimmed)) {
                return true;
            }
        }
        if (genreOptions != null) {
            for (MoodOption opt : genreOptions) {
                if (opt != null && opt.getLabel() != null && opt.getLabel().equalsIgnoreCase(trimmed)) {
                    return true;
                }
            }
        }
        return false;
    }

    public List<String> getVibeLabels() {
        return extractLabels(vibeOptions);
    }

    public List<String> getGenreLabels() {
        return extractLabels(genreOptions);
    }

    private static List<String> extractLabels(List<MoodOption> options) {
        List<String> labels = new ArrayList<>();
        if (options == null) {
            return labels;
        }
        for (MoodOption option : options) {
            if (option != null && option.getLabel() != null && !option.getLabel().isBlank()) {
                labels.add(option.getLabel());
            }
        }
        return labels;
    }

    /**
     * Single mood or genre chip option paired with its catalog title frequency.
     */
    public static class MoodOption {

        private String label;
        private String sourceType;
        private int titleCount;

        public MoodOption() {
        }

        public MoodOption(String label, String sourceType, int titleCount) {
            this.label = label;
            this.sourceType = sourceType;
            this.titleCount = titleCount;
        }

        public String getLabel() {
            return label;
        }

        public void setLabel(String label) {
            this.label = label;
        }

        public String getSourceType() {
            return sourceType;
        }

        public void setSourceType(String sourceType) {
            this.sourceType = sourceType;
        }

        public int getTitleCount() {
            return titleCount;
        }

        public void setTitleCount(int titleCount) {
            this.titleCount = titleCount;
        }
    }
}
