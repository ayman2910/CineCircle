package com.cinecircle.model;

import java.math.BigDecimal;
import java.time.LocalDate;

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
    private LocalDate leavingDate;

    private boolean ownedByUser;
    private Long daysUntilLeaving;

    public StreamingAvailability() {
    }

    public StreamingAvailability(Long mediaId,
                                 String platformName,
                                 String accessType,
                                 BigDecimal price,
                                 LocalDate leavingDate) {
        this.mediaId = mediaId;
        this.platformName = platformName;
        this.accessType = accessType;
        this.price = price;
        this.leavingDate = leavingDate;
    }

    public StreamingAvailability(Long id,
                                 Long mediaId,
                                 String platformName,
                                 String accessType,
                                 BigDecimal price,
                                 LocalDate leavingDate) {
        this.id = id;
        this.mediaId = mediaId;
        this.platformName = platformName;
        this.accessType = accessType;
        this.price = price;
        this.leavingDate = leavingDate;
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

    public LocalDate getLeavingDate() {
        return leavingDate;
    }

    public void setLeavingDate(LocalDate leavingDate) {
        this.leavingDate = leavingDate;
    }

    public boolean isOwnedByUser() {
        return ownedByUser;
    }

    public void setOwnedByUser(boolean ownedByUser) {
        this.ownedByUser = ownedByUser;
    }

    /**
     * Days until {@code leavingDate}: {@code null} if unset or already passed,
     * otherwise {@code 0} or positive days when upcoming.
     */
    public Long getDaysUntilLeaving() {
        return daysUntilLeaving;
    }

    public void setDaysUntilLeaving(Long daysUntilLeaving) {
        this.daysUntilLeaving = daysUntilLeaving;
    }
}
