package com.cinecircle.model;

import java.time.LocalDateTime;

/**
 * Plain POJO representing a row in {@code watchlist_items} for Feature F04
 * (Smart Watchlist &amp; "Leaving Soon" Priority Sorter).
 */
public class WatchlistItem {

    private Long id;
    private Long userId;
    private Long mediaId;
    private LocalDateTime addedAt;
    private LocalDateTime lastInteractedAt;
    private double priorityScore;
    private boolean archived;

    public WatchlistItem() {
    }

    public WatchlistItem(Long id,
                         Long userId,
                         Long mediaId,
                         LocalDateTime addedAt,
                         LocalDateTime lastInteractedAt,
                         double priorityScore,
                         boolean archived) {
        this.id = id;
        this.userId = userId;
        this.mediaId = mediaId;
        this.addedAt = addedAt;
        this.lastInteractedAt = lastInteractedAt;
        this.priorityScore = priorityScore;
        this.archived = archived;
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    public Long getMediaId() {
        return mediaId;
    }

    public void setMediaId(Long mediaId) {
        this.mediaId = mediaId;
    }

    public LocalDateTime getAddedAt() {
        return addedAt;
    }

    public void setAddedAt(LocalDateTime addedAt) {
        this.addedAt = addedAt;
    }

    public LocalDateTime getLastInteractedAt() {
        return lastInteractedAt;
    }

    public void setLastInteractedAt(LocalDateTime lastInteractedAt) {
        this.lastInteractedAt = lastInteractedAt;
    }

    public double getPriorityScore() {
        return priorityScore;
    }

    public void setPriorityScore(double priorityScore) {
        this.priorityScore = priorityScore;
    }

    public boolean isArchived() {
        return archived;
    }

    public void setArchived(boolean archived) {
        this.archived = archived;
    }
}
