package com.cinecircle.model;

/**
 * Plain POJO representing a row in {@code franchise_guide_items} for Feature F05
 * (Franchise &amp; Watch-Order Guide).
 *
 * <p>{@code media} and {@code watchedByUser} are filled in by the repository when the item is
 * read with its {@code media_items} details. {@code watchedByUser} means the logged-in user has
 * at least one row in {@code reviews} for this title.
 */
public class FranchiseGuideItem {

    private Long id;
    private Long franchiseId;
    private Long mediaId;
    private int releaseOrder;
    private int chronologicalOrder;

    private MediaItem media;
    private boolean watchedByUser;

    public FranchiseGuideItem() {
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getFranchiseId() {
        return franchiseId;
    }

    public void setFranchiseId(Long franchiseId) {
        this.franchiseId = franchiseId;
    }

    public Long getMediaId() {
        return mediaId;
    }

    public void setMediaId(Long mediaId) {
        this.mediaId = mediaId;
    }

    public int getReleaseOrder() {
        return releaseOrder;
    }

    public void setReleaseOrder(int releaseOrder) {
        this.releaseOrder = releaseOrder;
    }

    public int getChronologicalOrder() {
        return chronologicalOrder;
    }

    public void setChronologicalOrder(int chronologicalOrder) {
        this.chronologicalOrder = chronologicalOrder;
    }

    public MediaItem getMedia() {
        return media;
    }

    public void setMedia(MediaItem media) {
        this.media = media;
    }

    public boolean isWatchedByUser() {
        return watchedByUser;
    }

    public void setWatchedByUser(boolean watchedByUser) {
        this.watchedByUser = watchedByUser;
    }
}
