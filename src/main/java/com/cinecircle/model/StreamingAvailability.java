package com.cinecircle.model;

import java.math.BigDecimal;

/**
 * Plain POJO representing a platform listing in {@code streaming_availability}
 * along with transient UI state populated by the service layer.
 */
public class StreamingAvailability {

    private Long id;
    private Long mediaId;
    private String platformName;
    private String accessType;
    private BigDecimal price;

    private boolean ownedByUser;

    public StreamingAvailability() {
    }

    public StreamingAvailability(Long mediaId,
                                 String platformName,
                                 String accessType,
                                 BigDecimal price) {
        this.mediaId = mediaId;
        this.platformName = platformName;
        this.accessType = accessType;
        this.price = price;
    }

    public StreamingAvailability(Long id,
                                 Long mediaId,
                                 String platformName,
                                 String accessType,
                                 BigDecimal price) {
        this.id = id;
        this.mediaId = mediaId;
        this.platformName = platformName;
        this.accessType = accessType;
        this.price = price;
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getMediaId() {
        return mediaId;
    }

    public void setMediaId(Long mediaId) {
        this.mediaId = mediaId;
    }

    public String getPlatformName() {
        return platformName;
    }

    public void setPlatformName(String platformName) {
        this.platformName = platformName;
    }

    public String getAccessType() {
        return accessType;
    }

    public void setAccessType(String accessType) {
        this.accessType = accessType;
    }

    public BigDecimal getPrice() {
        return price;
    }

    public void setPrice(BigDecimal price) {
        this.price = price;
    }

    public boolean isOwnedByUser() {
        return ownedByUser;
    }

    public void setOwnedByUser(boolean ownedByUser) {
        this.ownedByUser = ownedByUser;
    }
}
