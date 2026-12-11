package com.cinecircle.model;

/**
 * Plain POJO representing a row in {@code franchise_guides} for Feature F05
 * (Franchise &amp; Watch-Order Guide).
 *
 * <p>{@code itemCount} and {@code watchedCount} are filled in by the repository when the
 * logged-in user's progress is requested. They are not columns of the table.
 */
public class FranchiseGuide {

    private Long id;
    private String franchiseName;
    private String description;

    private int itemCount;
    private int watchedCount;
    /** Filled in by FranchiseService, which owns the percentage rule. */
    private int completionPercent;

    public FranchiseGuide() {
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getFranchiseName() {
        return franchiseName;
    }

    public void setFranchiseName(String franchiseName) {
        this.franchiseName = franchiseName;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public int getItemCount() {
        return itemCount;
    }

    public void setItemCount(int itemCount) {
        this.itemCount = itemCount;
    }

    public int getWatchedCount() {
        return watchedCount;
    }

    public void setWatchedCount(int watchedCount) {
        this.watchedCount = watchedCount;
    }

    public int getCompletionPercent() {
        return completionPercent;
    }

    public void setCompletionPercent(int completionPercent) {
        this.completionPercent = completionPercent;
    }
}
