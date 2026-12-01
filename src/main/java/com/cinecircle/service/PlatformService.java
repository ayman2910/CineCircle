package com.cinecircle.service;

import com.cinecircle.model.MediaItem;
import com.cinecircle.model.MediaPlatformSummary;
import com.cinecircle.model.StreamingAvailability;
import com.cinecircle.repository.PlatformRepository;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Business logic for Feature F2 ("Where to Watch" streaming availability &amp; price tracker).
 */
@Service
public class PlatformService {

    public static final List<String> SUPPORTED_PLATFORMS = List.of(
            "Netflix",
            "Prime Video",
            "Chorki",
            "Hoichoi",
            "Disney+",
            "Apple TV+",
            "Bongo",
            "YouTube"
    );

    public static final List<String> ACCESS_TYPES = List.of(
            "SUBSCRIPTION",
            "RENT",
            "BUY",
            "FREE"
    );

    public record CatalogStats(int totalResults, int ownedMatchesCount, int leavingSoonCount) {
    }

    private static final String TMDB_IMAGE_BASE = "https://image.tmdb.org/t/p/w500";
    private static final long LEAVING_SOON_DAYS_THRESHOLD = 30L;
    private static final int MAX_PLATFORM_NAME_LENGTH = 50;

    private static final Map<String, String> CANONICAL_PLATFORM_MAP = buildCanonicalPlatformMap();
    private static final Set<String> VALID_ACCESS_TYPES = Set.copyOf(ACCESS_TYPES);

    private final PlatformRepository platformRepository;

    public PlatformService(PlatformRepository platformRepository) {
        this.platformRepository = platformRepository;
    }

    public List<String> getUserSubscriptions(Long userId) {
        return platformRepository.findUserSubscriptions(userId);
    }

    public List<String> canonicalizePlatforms(List<String> selectedPlatforms) {
        if (selectedPlatforms == null || selectedPlatforms.isEmpty()) {
            return List.of();
        }
        Set<String> canonical = new LinkedHashSet<>();
        for (String raw : selectedPlatforms) {
            if (raw == null || raw.isBlank()) {
                continue;
            }
            String matched = CANONICAL_PLATFORM_MAP.get(raw.trim().toLowerCase(Locale.ROOT));
            if (matched != null) {
                canonical.add(matched);
            }
        }
        return new ArrayList<>(canonical);
    }

    public void saveUserSubscriptions(Long userId, List<String> selectedPlatforms) {
        List<String> canonicalList = canonicalizePlatforms(selectedPlatforms);
        platformRepository.replaceUserSubscriptions(userId, canonicalList);
    }

    public List<MediaPlatformSummary> getFilteredCatalog(Long userId,
                                                         List<String> userSubscriptions,
                                                         String searchQuery,
                                                         String mediaType,
                                                         String platformFilter,
                                                         String accessTypeFilter,
                                                         BigDecimal maxPrice,
                                                         boolean onlyOwned,
                                                         boolean leavingSoonOnly,
                                                         String sortBy) {
        List<MediaPlatformSummary> allSummaries = platformRepository.findAllMediaWithAvailability(searchQuery, mediaType);
        Set<String> ownedLower = toLowerSet(userSubscriptions);
        LocalDate today = LocalDate.now();

        String trimmedPlatform = trimToNull(platformFilter);
        String trimmedAccessType = trimToNull(accessTypeFilter);
        boolean filterMaxPrice = maxPrice != null && maxPrice.compareTo(BigDecimal.ZERO) >= 0;

        List<MediaPlatformSummary> filtered = new ArrayList<>();
        for (MediaPlatformSummary summary : allSummaries) {
            enrichSummary(summary, ownedLower, today);
            if (matchesFilters(summary, trimmedPlatform, trimmedAccessType, maxPrice, filterMaxPrice,
                    onlyOwned, leavingSoonOnly)) {
                filtered.add(summary);
            }
        }

        filtered.sort(buildComparator(sortBy));
        return filtered;
    }

    public CatalogStats computeCatalogStats(List<MediaPlatformSummary> catalog) {
        if (catalog == null || catalog.isEmpty()) {
            return new CatalogStats(0, 0, 0);
        }
        int ownedMatchesCount = 0;
        int leavingSoonCount = 0;
        for (MediaPlatformSummary summary : catalog) {
            if (summary.isMatchesUserSubscription()) {
                ownedMatchesCount++;
            }
            if (isLeavingSoon(summary)) {
                leavingSoonCount++;
            }
        }
        return new CatalogStats(catalog.size(), ownedMatchesCount, leavingSoonCount);
    }

    public Optional<MediaPlatformSummary> getMediaDetail(Long mediaId, List<String> userSubscriptions) {
        Optional<MediaPlatformSummary> summaryOpt = platformRepository.findMediaWithAvailabilityById(mediaId);
        if (summaryOpt.isEmpty()) {
            return Optional.empty();
        }
        Set<String> ownedLower = toLowerSet(userSubscriptions);
        enrichSummary(summaryOpt.get(), ownedLower, LocalDate.now());
        return summaryOpt;
    }

    public void upsertAvailability(Long mediaId,
                                   String platformName,
                                   String accessType,
                                   BigDecimal price,
                                   LocalDate leavingDate) {
        if (mediaId == null) {
            throw new IllegalArgumentException("Media ID is required.");
        }
        if (platformName == null || platformName.isBlank()) {
            throw new IllegalArgumentException("Platform name is required.");
        }
        String trimmedPlatform = platformName.trim();
        String canonicalPlatform = CANONICAL_PLATFORM_MAP.getOrDefault(
                trimmedPlatform.toLowerCase(Locale.ROOT),
                trimmedPlatform
        );
        if (canonicalPlatform.length() > MAX_PLATFORM_NAME_LENGTH) {
            throw new IllegalArgumentException("Platform name must be 50 characters or fewer.");
        }

        if (accessType == null || accessType.isBlank()) {
            throw new IllegalArgumentException("Access type is required.");
        }
        String normalizedAccess = accessType.trim().toUpperCase(Locale.ROOT);
        if (!VALID_ACCESS_TYPES.contains(normalizedAccess)) {
            throw new IllegalArgumentException("Invalid access type: " + normalizedAccess);
        }

        if (price != null && price.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("Price cannot be negative");
        }
        BigDecimal normalizedPrice = price;
        if (normalizedPrice == null && ("SUBSCRIPTION".equals(normalizedAccess) || "FREE".equals(normalizedAccess))) {
            normalizedPrice = BigDecimal.ZERO;
        }

        platformRepository.upsertAvailability(mediaId, canonicalPlatform, normalizedAccess, normalizedPrice, leavingDate);
    }

    public void deleteAvailability(Long availabilityId, Long mediaId) {
        platformRepository.deleteAvailability(availabilityId, mediaId);
    }

    private void enrichSummary(MediaPlatformSummary summary, Set<String> ownedLower, LocalDate today) {
        MediaItem media = summary.getMedia();
        summary.setResolvedPosterUrl(media != null ? resolvePosterUrl(media.getPosterPath()) : null);

        boolean matchesUserSubscription = false;
        BigDecimal cheapestPaidPrice = null;
        LocalDate earliestLeavingDate = null;
        Long soonestLeavingDays = null;

        for (StreamingAvailability sa : summary.getAvailabilities()) {
            String platform = sa.getPlatformName();
            boolean owned = platform != null && !platform.isBlank()
                    && ownedLower.contains(platform.trim().toLowerCase(Locale.ROOT));
            sa.setOwnedByUser(owned);

            String access = sa.getAccessType() != null
                    ? sa.getAccessType().trim().toUpperCase(Locale.ROOT)
                    : "";

            if (owned) {
                matchesUserSubscription = true;
            }

            if (sa.getLeavingDate() != null) {
                long days = ChronoUnit.DAYS.between(today, sa.getLeavingDate());
                if (days >= 0) {
                    sa.setDaysUntilLeaving(days);
                    if (earliestLeavingDate == null || sa.getLeavingDate().isBefore(earliestLeavingDate)) {
                        earliestLeavingDate = sa.getLeavingDate();
                        soonestLeavingDays = days;
                    }
                } else {
                    sa.setDaysUntilLeaving(null);
                }
            } else {
                sa.setDaysUntilLeaving(null);
            }

            if (("RENT".equals(access) || "BUY".equals(access)) && sa.getPrice() != null) {
                if (cheapestPaidPrice == null || sa.getPrice().compareTo(cheapestPaidPrice) < 0) {
                    cheapestPaidPrice = sa.getPrice();
                }
            }
        }

        summary.setMatchesUserSubscription(matchesUserSubscription);
        summary.setCheapestPaidPrice(cheapestPaidPrice);
        summary.setEarliestLeavingDate(earliestLeavingDate);
        summary.setSoonestLeavingDays(soonestLeavingDays);
    }

    private boolean matchesFilters(MediaPlatformSummary summary,
                                   String platformFilter,
                                   String accessTypeFilter,
                                   BigDecimal maxPrice,
                                   boolean filterMaxPrice,
                                   boolean onlyOwned,
                                   boolean leavingSoonOnly) {
        if (onlyOwned && !summary.isMatchesUserSubscription()) {
            return false;
        }
        if (leavingSoonOnly && !isLeavingSoon(summary)) {
            return false;
        }
        if (platformFilter != null && !hasPlatform(summary, platformFilter)) {
            return false;
        }
        if (accessTypeFilter != null && !hasAccessType(summary, accessTypeFilter)) {
            return false;
        }
        if (filterMaxPrice && !hasListingWithinPrice(summary, maxPrice)) {
            return false;
        }
        return true;
    }

    private boolean hasPlatform(MediaPlatformSummary summary, String platformFilter) {
        for (StreamingAvailability sa : summary.getAvailabilities()) {
            if (sa.getPlatformName() != null && sa.getPlatformName().trim().equalsIgnoreCase(platformFilter)) {
                return true;
            }
        }
        return false;
    }

    private boolean hasAccessType(MediaPlatformSummary summary, String accessTypeFilter) {
        for (StreamingAvailability sa : summary.getAvailabilities()) {
            if (sa.getAccessType() != null && sa.getAccessType().trim().equalsIgnoreCase(accessTypeFilter)) {
                return true;
            }
        }
        return false;
    }

    private boolean hasListingWithinPrice(MediaPlatformSummary summary, BigDecimal maxPrice) {
        for (StreamingAvailability sa : summary.getAvailabilities()) {
            if (sa.getPrice() != null && sa.getPrice().compareTo(maxPrice) <= 0) {
                return true;
            }
        }
        return false;
    }

    private boolean isLeavingSoon(MediaPlatformSummary summary) {
        return summary.getSoonestLeavingDays() != null
                && summary.getSoonestLeavingDays() <= LEAVING_SOON_DAYS_THRESHOLD;
    }

    private Comparator<MediaPlatformSummary> buildComparator(String sortBy) {
        Comparator<MediaPlatformSummary> titleOrder = Comparator.comparing(
                summary -> summary.getMedia() != null && summary.getMedia().getTitle() != null
                        ? summary.getMedia().getTitle()
                        : "",
                String.CASE_INSENSITIVE_ORDER
        );

        String normalizedSort = (sortBy == null || sortBy.isBlank())
                ? "owned_first"
                : sortBy.trim().toLowerCase(Locale.ROOT);
        return switch (normalizedSort) {
            case "cheapest" -> Comparator.comparing(
                    MediaPlatformSummary::getCheapestPaidPrice,
                    Comparator.nullsLast(Comparator.naturalOrder())
            ).thenComparing(titleOrder);
            case "leaving_soon" -> Comparator.comparing(
                    MediaPlatformSummary::getSoonestLeavingDays,
                    Comparator.nullsLast(Comparator.naturalOrder())
            ).thenComparing(titleOrder);
            case "owned_first" -> Comparator.comparing(
                    MediaPlatformSummary::isMatchesUserSubscription,
                    Comparator.reverseOrder()
            ).thenComparing(
                    summary -> summary.getAvailabilities() != null && !summary.getAvailabilities().isEmpty(),
                    Comparator.reverseOrder()
            ).thenComparing(titleOrder);
            default -> titleOrder;
        };
    }

    private String resolvePosterUrl(String posterPath) {
        if (posterPath == null || posterPath.isBlank()) {
            return null;
        }
        String trimmed = posterPath.trim();
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            return trimmed;
        }
        if (trimmed.startsWith("/")) {
            return TMDB_IMAGE_BASE + trimmed;
        }
        return TMDB_IMAGE_BASE + "/" + trimmed;
    }

    private Set<String> toLowerSet(List<String> platforms) {
        if (platforms == null || platforms.isEmpty()) {
            return Set.of();
        }
        Set<String> lower = new HashSet<>();
        for (String p : platforms) {
            if (p != null && !p.isBlank()) {
                lower.add(p.trim().toLowerCase(Locale.ROOT));
            }
        }
        return lower;
    }

    private String trimToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }

    private static Map<String, String> buildCanonicalPlatformMap() {
        Map<String, String> map = new HashMap<>();
        for (String platform : SUPPORTED_PLATFORMS) {
            map.put(platform.toLowerCase(Locale.ROOT), platform);
        }
        return Map.copyOf(map);
    }
}
