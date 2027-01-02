package com.cinecircle.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Plain view-model POJOs for Feature F9 (Custom Ranked Lists &amp; Tier-List Builder).
 */
public final class TierListViewModels {

    private TierListViewModels() {
    }

    private static boolean isSeriesType(String mediaType) {
        return mediaType != null
                && ("SERIES".equalsIgnoreCase(mediaType) || "TV".equalsIgnoreCase(mediaType));
    }

    public static class ListSummary {
        private Long id;
        private String title;
        private String listType;
        private Long creatorId;
        private String creatorName;
        private int itemCount;
        private int watchedCount;

        public ListSummary() {
        }

        public ListSummary(Long id,
                           String title,
                           String listType,
                           Long creatorId,
                           String creatorName,
                           int itemCount,
                           int watchedCount) {
            this.id = id;
            this.title = title;
            this.listType = listType;
            this.creatorId = creatorId;
            this.creatorName = creatorName;
            this.itemCount = itemCount;
            this.watchedCount = watchedCount;
        }

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }

        public String getTitle() { return title; }
        public void setTitle(String title) { this.title = title; }

        public String getListType() { return listType; }
        public void setListType(String listType) { this.listType = listType; }

        public Long getCreatorId() { return creatorId; }
        public void setCreatorId(Long creatorId) { this.creatorId = creatorId; }

        public String getCreatorName() { return creatorName; }
        public void setCreatorName(String creatorName) { this.creatorName = creatorName; }

        public int getItemCount() { return itemCount; }
        public void setItemCount(int itemCount) { this.itemCount = itemCount; }

        public int getWatchedCount() { return watchedCount; }
        public void setWatchedCount(int watchedCount) { this.watchedCount = watchedCount; }

        public int getWatchedPercent() {
            if (itemCount <= 0) {
                return 0;
            }
            return (int) Math.round(100.0 * watchedCount / itemCount);
        }

        public boolean isTier() {
            return "TIER".equals(listType);
        }
    }

    public static class ListItemView {
        private Long itemId;
        private Long mediaId;
        private String title;
        private String posterPath;
        private Integer releaseYear;
        private String mediaType;
        private Integer rankPosition;
        private String tierLabel;
        private boolean watched;

        public ListItemView() {
        }

        public ListItemView(Long itemId,
                            Long mediaId,
                            String title,
                            String posterPath,
                            Integer releaseYear,
                            String mediaType,
                            Integer rankPosition,
                            String tierLabel,
                            boolean watched) {
            this.itemId = itemId;
            this.mediaId = mediaId;
            this.title = title;
            this.posterPath = posterPath;
            this.releaseYear = releaseYear;
            this.mediaType = mediaType;
            this.rankPosition = rankPosition;
            this.tierLabel = tierLabel;
            this.watched = watched;
        }

        public Long getItemId() { return itemId; }
        public void setItemId(Long itemId) { this.itemId = itemId; }

        public Long getMediaId() { return mediaId; }
        public void setMediaId(Long mediaId) { this.mediaId = mediaId; }

        public String getTitle() { return title; }
        public void setTitle(String title) { this.title = title; }

        public String getPosterPath() { return posterPath; }
        public void setPosterPath(String posterPath) { this.posterPath = posterPath; }

        public Integer getReleaseYear() { return releaseYear; }
        public void setReleaseYear(Integer releaseYear) { this.releaseYear = releaseYear; }

        public String getMediaType() { return mediaType; }
        public void setMediaType(String mediaType) { this.mediaType = mediaType; }

        public Integer getRankPosition() { return rankPosition; }
        public void setRankPosition(Integer rankPosition) { this.rankPosition = rankPosition; }

        public String getTierLabel() { return tierLabel; }
        public void setTierLabel(String tierLabel) { this.tierLabel = tierLabel; }

        public boolean isWatched() { return watched; }
        public void setWatched(boolean watched) { this.watched = watched; }

        public boolean isSeries() {
            return isSeriesType(mediaType);
        }
    }

    public static class MediaOption {
        private Long id;
        private String title;
        private Integer releaseYear;
        private String posterPath;
        private String mediaType;

        public MediaOption() {
        }

        public MediaOption(Long id,
                           String title,
                           Integer releaseYear,
                           String posterPath,
                           String mediaType) {
            this.id = id;
            this.title = title;
            this.releaseYear = releaseYear;
            this.posterPath = posterPath;
            this.mediaType = mediaType;
        }

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }

        public String getTitle() { return title; }
        public void setTitle(String title) { this.title = title; }

        public Integer getReleaseYear() { return releaseYear; }
        public void setReleaseYear(Integer releaseYear) { this.releaseYear = releaseYear; }

        public String getPosterPath() { return posterPath; }
        public void setPosterPath(String posterPath) { this.posterPath = posterPath; }

        public String getMediaType() { return mediaType; }
        public void setMediaType(String mediaType) { this.mediaType = mediaType; }

        public boolean isSeries() {
            return isSeriesType(mediaType);
        }
    }

    public static class ListDetail {
        private ListSummary summary;
        private List<ListItemView> items;
        private Map<String, List<ListItemView>> itemsByTier;

        public ListDetail() {
            this.items = new ArrayList<>();
            this.itemsByTier = new LinkedHashMap<>();
        }

        public ListDetail(ListSummary summary,
                          List<ListItemView> items,
                          Map<String, List<ListItemView>> itemsByTier) {
            this.summary = summary;
            this.items = items != null ? items : new ArrayList<>();
            this.itemsByTier = itemsByTier != null ? new LinkedHashMap<>(itemsByTier) : new LinkedHashMap<>();
        }

        public ListSummary getSummary() { return summary; }
        public void setSummary(ListSummary summary) { this.summary = summary; }

        public List<ListItemView> getItems() {
            return items != null ? items : Collections.emptyList();
        }
        public void setItems(List<ListItemView> items) {
            this.items = items != null ? items : new ArrayList<>();
        }

        public Map<String, List<ListItemView>> getItemsByTier() {
            return itemsByTier != null ? itemsByTier : new LinkedHashMap<>();
        }
        public void setItemsByTier(Map<String, List<ListItemView>> itemsByTier) {
            this.itemsByTier = itemsByTier != null ? new LinkedHashMap<>(itemsByTier) : new LinkedHashMap<>();
        }
    }

    public static class ActionResult {
        private boolean ok;
        private String message;
        private Long id;

        public ActionResult() {
        }

        public ActionResult(boolean ok, String message, Long id) {
            this.ok = ok;
            this.message = message;
            this.id = id;
        }

        public static ActionResult ok(String message, Long id) {
            return new ActionResult(true, message, id);
        }

        public static ActionResult fail(String message) {
            return new ActionResult(false, message, null);
        }

        public boolean isOk() { return ok; }
        public void setOk(boolean ok) { this.ok = ok; }

        public String getMessage() { return message; }
        public void setMessage(String message) { this.message = message; }

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
    }
}
