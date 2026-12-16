package com.cinecircle.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;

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
    private BigDecimal planStartingPrice;
    private String watchUrl;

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

    public BigDecimal getPlanStartingPrice() {
        return planStartingPrice;
    }

    public void setPlanStartingPrice(BigDecimal planStartingPrice) {
        this.planStartingPrice = planStartingPrice;
    }

    public String getWatchUrl() {
        return watchUrl;
    }

    public void setWatchUrl(String watchUrl) {
        this.watchUrl = watchUrl;
    }

    public String getWatchCtaLabel() {
        return switch (normalizedAccessType()) {
            case "SUBSCRIPTION" -> "Stream";
            case "FREE" -> "Watch Free";
            case "RENT" -> "Rent";
            case "BUY" -> "Buy";
            default -> "Open";
        };
    }

    public boolean isUnpricedPaidListing() {
        String access = normalizedAccessType();
        return ("RENT".equals(access) || "BUY".equals(access))
                && (price == null || price.signum() <= 0);
    }

    public boolean isPlanEstimatePrice() {
        return "SUBSCRIPTION".equals(normalizedAccessType())
                && !ownedByUser
                && (price == null || price.signum() <= 0)
                && planStartingPrice != null
                && planStartingPrice.signum() > 0;
    }

    /**
     * Returns {@code true} only when the user owns this platform AND watching is included
     * without an extra pay-per-title charge ({@code SUBSCRIPTION} or {@code FREE}).
     */
    public boolean isIncludedInOwnedPlan() {
        if (!ownedByUser) {
            return false;
        }
        String normalizedAccess = normalizedAccessType();
        return "SUBSCRIPTION".equals(normalizedAccess) || "FREE".equals(normalizedAccess);
    }

    /**
     * Compact secondary price/inclusion label for catalog cards alongside the access-type chip.
     * Returns {@code null} when the access chip alone is sufficient (unpriced RENT/BUY, FREE,
     * or unowned SUBSCRIPTION), avoiding redundant labels like {@code [RENT] Rent} or {@code [FREE] Free}.
     */
    public String getCardPriceLabel() {
        String normalizedAccess = normalizedAccessType();
        if (price != null && price.signum() > 0) {
            return "$" + formatPrice(price);
        }
        if ("SUBSCRIPTION".equals(normalizedAccess)) {
            if (ownedByUser) {
                return "Included";
            }
            return (planStartingPrice != null && planStartingPrice.signum() > 0)
                    ? "From $" + formatPrice(planStartingPrice) + "/mo"
                    : null;
        }
        if ("FREE".equals(normalizedAccess)) {
            return null;
        }
        return price != null ? "$" + formatPrice(price) : null;
    }

    /**
     * Non-redundant price column text for the detail comparison table.
     */
    public String getTablePriceLabel() {
        String normalizedAccess = normalizedAccessType();
        if (price != null && price.signum() > 0) {
            return "$" + formatPrice(price);
        }
        if ("FREE".equals(normalizedAccess)) {
            return "$0.00";
        }
        if ("SUBSCRIPTION".equals(normalizedAccess)) {
            if (ownedByUser) {
                return "Included";
            }
            return (planStartingPrice != null && planStartingPrice.signum() > 0)
                    ? "From $" + formatPrice(planStartingPrice) + "/mo"
                    : "\u2014";
        }
        if (("RENT".equals(normalizedAccess) || "BUY".equals(normalizedAccess))
                && price == null
                && watchUrl != null
                && !watchUrl.isBlank()) {
            return "Check price";
        }
        return price != null ? "$" + formatPrice(price) : "\u2014";
    }

    public boolean isMutedTablePrice() {
        String label = getTablePriceLabel();
        return "\u2014".equals(label) || "Check price".equals(label);
    }

    private String normalizedAccessType() {
        return accessType != null ? accessType.trim().toUpperCase(Locale.ROOT) : "";
    }

    private static String formatPrice(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }
}
