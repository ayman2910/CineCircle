package com.cinecircle.model;

import java.util.Collections;
import java.util.List;

public class CatalogPage {

    private List<MediaItem> items;
    private long totalCount;
    private int page;
    private int pageSize;

    public CatalogPage() {
        this.items = Collections.emptyList();
    }

    public CatalogPage(List<MediaItem> items, long totalCount, int page, int pageSize) {
        this.items = items != null ? items : Collections.emptyList();
        this.totalCount = Math.max(0L, totalCount);
        this.page = Math.max(0, page);
        this.pageSize = pageSize;
    }

    public List<MediaItem> getItems() {
        return items;
    }

    public void setItems(List<MediaItem> items) {
        this.items = items != null ? items : Collections.emptyList();
    }

    public long getTotalCount() {
        return totalCount;
    }

    public void setTotalCount(long totalCount) {
        this.totalCount = Math.max(0L, totalCount);
    }

    public int getPage() {
        return page;
    }

    public void setPage(int page) {
        this.page = Math.max(0, page);
    }

    public int getPageSize() {
        return pageSize;
    }

    public void setPageSize(int pageSize) {
        this.pageSize = pageSize;
    }

    public int getTotalPages() {
        if (pageSize <= 0 || totalCount <= 0) {
            return 0;
        }
        return (int) Math.ceil((double) totalCount / pageSize);
    }

    public boolean isHasNext() {
        return page + 1 < getTotalPages();
    }

    public boolean isHasPrevious() {
        return page > 0;
    }
}
