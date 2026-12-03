package com.cinecircle.service;

import com.cinecircle.model.MediaItem;
import com.cinecircle.model.StreamingAvailability;
import com.cinecircle.model.WatchlistCatalogOption;
import com.cinecircle.model.WatchlistEntry;
import com.cinecircle.repository.WatchlistRepository;
import com.cinecircle.repository.WatchlistRepository.SubscriptionAvailabilitySnapshot;
import org.springframework.stereotype.Service;
import org.springframework.web.util.UriComponentsBuilder;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Deterministic priority scoring, 180-day auto-archive orchestration, tab/sort filtering,
 * and PRG mutation workflows for Feature F04 (Smart Watchlist &amp; "Leaving Soon" Priority Sorter).
 */
@Service
public class WatchlistPriorityService {

    public static final String TMDB_IMAGE_BASE = "https://image.tmdb.org/t/p/w500";
    public static final long AUTO_ARCHIVE_DAYS = 180L;
    public static final long NEARING_ARCHIVE_THRESHOLD_DAYS = 150L;
    public static final long QUIET_NOTICE_DAYS = 14L;

    public static final long LEAVING_CRITICAL_DAYS = 7L;
    public static final long LEAVING_HIGH_DAYS = 14L;
    public static final long LEAVING_SOON_DAYS = 30L;

    public static final double URGENCY_CRITICAL_POINTS = 45.0;
    public static final double URGENCY_HIGH_POINTS = 35.0;
    public static final double URGENCY_SOON_POINTS = 22.0;
    public static final double URGENCY_OWNED_BONUS_POINTS = 5.0;

    public static final double CIRCLE_MAX_POINTS = 35.0;
    public static final double CIRCLE_NEUTRAL_POINTS = 15.0;

    public static final double OWNED_PLATFORM_READY_POINTS = 10.0;
    public static final double PARTIAL_PLATFORM_POINTS = 4.0;

    public static final double FRESHNESS_MAX_POINTS = 10.0;

    public static final List<String> VALID_TABS = List.of("active", "leaving", "archived");
    public static final List<String> VALID_SORTS = List.of("priority", "leaving", "rating", "recent");

    private static final double SCORE_PERSIST_EPSILON = 0.05;
    private static final int MAX_REASON_TAGS = 5;

    private final WatchlistRepository watchlistRepository;

    public WatchlistPriorityService(WatchlistRepository watchlistRepository) {
        this.watchlistRepository = watchlistRepository;
    }

    /**
     * Executes the 180-day auto-archive sweep, loads and scores the user's watchlist in minimal
     * Neon round-trips, persists changed active priority scores via a single {@code UNNEST} batch
     * update, and applies tab/search/sort presentation filters.
     */
    public WatchlistDashboardResult loadDashboard(Long userId,
                                                  String tab,
                                                  String sort,
                                                  String searchQuery,
                                                  String addQuery) {
        String activeTab = normalizeTab(tab);
        String activeSort = normalizeSort(sort);
        String trimmedQuery = searchQuery != null ? searchQuery.trim() : "";
        String trimmedAddQuery = addQuery != null ? addQuery.trim() : "";

        // Round-trip 1: 180-day auto-archive sweep
        int autoArchivedCount = watchlistRepository.autoArchiveStaleItems(userId);

        // Round-trips 2..3 (+ optional 1 batch update if scores changed): load, score & persist
        HydratedWatchlist hydrated = loadScoreAndPersist(userId);

        // Round-trip 4: lightweight quick-add catalog picker
        List<WatchlistCatalogOption> catalogOptions =
                watchlistRepository.findCatalogNotInWatchlist(userId, trimmedAddQuery);

        List<WatchlistEntry> allEntries = hydrated.entries();
        List<WatchlistEntry> activeEntries = new ArrayList<>();
        List<WatchlistEntry> leavingEntries = new ArrayList<>();
        List<WatchlistEntry> archivedEntries = new ArrayList<>();

        int criticalLeavingCount = 0;
        int ownedReadyCount = 0;
        int watchedStillQueuedCount = 0;
        int nearingArchiveCount = 0;
        double activePrioritySum = 0.0;

        for (WatchlistEntry entry : allEntries) {
            if (entry.isArchived()) {
                archivedEntries.add(entry);
            } else {
                activeEntries.add(entry);
                activePrioritySum += entry.getComputedPriorityScore();

                if (entry.hasUpcomingLeavingDate()) {
                    leavingEntries.add(entry);
                }
                Long leavingDays = entry.getSoonestLeavingDays();
                if (leavingDays != null && leavingDays >= 0 && leavingDays <= LEAVING_HIGH_DAYS) {
                    criticalLeavingCount++;
                }
                if (entry.isAvailableOnOwnedSubscription()) {
                    ownedReadyCount++;
                }
                if (entry.isAlreadyReviewedByUser()) {
                    watchedStillQueuedCount++;
                }
                if (entry.isNearingArchive()) {
                    nearingArchiveCount++;
                }
            }
        }

        // Assign true 1..N Smart Priority rank across all active items before tab/search slicing
        activeEntries.sort(buildPriorityComparator());
        for (int i = 0; i < activeEntries.size(); i++) {
            activeEntries.get(i).setPriorityRank(i + 1);
        }

        double averagePriorityScore = activeEntries.isEmpty()
                ? 0.0
                : roundOneDecimal(activePrioritySum / activeEntries.size());

        List<WatchlistEntry> tabPool = switch (activeTab) {
            case "leaving" -> new ArrayList<>(leavingEntries);
            case "archived" -> new ArrayList<>(archivedEntries);
            default -> new ArrayList<>(activeEntries);
        };

        List<WatchlistEntry> visibleItems;
        if (trimmedQuery.isEmpty()) {
            visibleItems = tabPool;
        } else {
            visibleItems = new ArrayList<>();
            for (WatchlistEntry entry : tabPool) {
                if (matchesSearchQuery(entry, trimmedQuery)) {
                    visibleItems.add(entry);
                }
            }
        }

        visibleItems.sort(resolveComparator(activeSort));

        return new WatchlistDashboardResult(
                visibleItems,
                catalogOptions,
                hydrated.ownedPlatforms(),
                activeTab,
                activeSort,
                trimmedQuery,
                trimmedAddQuery,
                autoArchivedCount,
                activeEntries.size(),
                leavingEntries.size(),
                archivedEntries.size(),
                criticalLeavingCount,
                ownedReadyCount,
                watchedStillQueuedCount,
                nearingArchiveCount,
                averagePriorityScore
        );
    }

    /**
     * Adds or restores {@code mediaId} in {@code userId}'s active watchlist and recalculates
     * persisted priority scores.
     */
    public MutationOutcome addToWatchlist(Long userId, Long mediaId) {
        if (userId == null) {
            return MutationOutcome.warning("Please sign in to update your watchlist.");
        }
        if (mediaId == null || mediaId <= 0L) {
            return MutationOutcome.warning("Please choose a valid movie or series to add.");
        }

        int affected = watchlistRepository.upsertWatchlistItem(userId, mediaId);
        if (affected <= 0) {
            return MutationOutcome.warning("Selected title was not found in the CineCircle catalog.");
        }

        HydratedWatchlist refreshed = loadScoreAndPersist(userId);
        for (WatchlistEntry entry : refreshed.entries()) {
            if (mediaId.equals(entry.getMediaId()) && entry.getMedia() != null) {
                return MutationOutcome.success("Added '" + entry.getMedia().getTitle()
                        + "' to your watchlist (Priority " + formatScore(entry.getComputedPriorityScore()) + ").");
            }
        }
        return MutationOutcome.success("Title added to your active watchlist.");
    }

    /**
     * Refreshes {@code last_interacted_at} for a user-owned watchlist item and recalculates
     * persisted priority scores.
     */
    public MutationOutcome bumpWatchlistItem(Long userId, Long watchlistId) {
        if (userId == null || watchlistId == null || watchlistId <= 0L) {
            return MutationOutcome.warning("Watchlist item not found.");
        }

        int updated = watchlistRepository.bumpItem(watchlistId, userId);
        if (updated <= 0) {
            return MutationOutcome.warning("Watchlist item not found or already removed.");
        }

        HydratedWatchlist refreshed = loadScoreAndPersist(userId);
        for (WatchlistEntry entry : refreshed.entries()) {
            if (watchlistId.equals(entry.getWatchlistId()) && entry.getMedia() != null) {
                return MutationOutcome.success("Bumped '" + entry.getMedia().getTitle()
                        + "' — freshness reset (Priority " + formatScore(entry.getComputedPriorityScore()) + ").");
            }
        }
        return MutationOutcome.success("Interaction timestamp refreshed and priority recalculated.");
    }

    /**
     * Moves a user-owned watchlist item into the Archived tab.
     */
    public MutationOutcome archiveWatchlistItem(Long userId, Long watchlistId) {
        if (userId == null || watchlistId == null || watchlistId <= 0L) {
            return MutationOutcome.warning("Watchlist item not found.");
        }

        int updated = watchlistRepository.setArchived(watchlistId, userId, true);
        if (updated <= 0) {
            return MutationOutcome.warning("Watchlist item not found or already removed.");
        }
        return MutationOutcome.success("Moved title to your Archived watchlist.");
    }

    /**
     * Restores a user-owned archived item back to Active, refreshes {@code last_interacted_at},
     * and recalculates persisted priority scores.
     */
    public MutationOutcome restoreWatchlistItem(Long userId, Long watchlistId) {
        if (userId == null || watchlistId == null || watchlistId <= 0L) {
            return MutationOutcome.warning("Watchlist item not found.");
        }

        int updated = watchlistRepository.setArchived(watchlistId, userId, false);
        if (updated <= 0) {
            return MutationOutcome.warning("Watchlist item not found or already removed.");
        }

        HydratedWatchlist refreshed = loadScoreAndPersist(userId);
        for (WatchlistEntry entry : refreshed.entries()) {
            if (watchlistId.equals(entry.getWatchlistId()) && entry.getMedia() != null) {
                return MutationOutcome.success("Restored '" + entry.getMedia().getTitle()
                        + "' to your active watchlist (Priority "
                        + formatScore(entry.getComputedPriorityScore()) + ").");
            }
        }
        return MutationOutcome.success("Restored title to your active watchlist.");
    }

    /**
     * Permanently deletes a user-owned watchlist entry.
     */
    public MutationOutcome removeWatchlistItem(Long userId, Long watchlistId) {
        if (userId == null || watchlistId == null || watchlistId <= 0L) {
            return MutationOutcome.warning("Watchlist item not found.");
        }

        int deleted = watchlistRepository.removeItem(watchlistId, userId);
        if (deleted <= 0) {
            return MutationOutcome.warning("Watchlist item not found or already removed.");
        }
        return MutationOutcome.success("Removed title from your watchlist.");
    }

    public String normalizeTab(String tab) {
        if (tab == null || tab.isBlank()) {
            return "active";
        }
        String normalized = tab.trim().toLowerCase(Locale.ROOT);
        return VALID_TABS.contains(normalized) ? normalized : "active";
    }

    public String normalizeSort(String sort) {
        if (sort == null || sort.isBlank()) {
            return "priority";
        }
        String normalized = sort.trim().toLowerCase(Locale.ROOT);
        return VALID_SORTS.contains(normalized) ? normalized : "priority";
    }

    /**
     * Validates {@code returnTo} strictly as a safe internal path (starts with {@code /} and does
     * NOT start with {@code //}), falling back to {@code /watchlist} with current view state.
     */
    public String resolveSafeReturnPath(String returnTo,
                                        String fallbackTab,
                                        String fallbackSort,
                                        String fallbackQuery) {
        if (isSafeInternalPath(returnTo)) {
            return returnTo.trim();
        }
        return buildWatchlistPath(fallbackTab, fallbackSort, fallbackQuery);
    }

    public boolean isSafeInternalPath(String path) {
        if (path == null) {
            return false;
        }
        String trimmed = path.trim();
        return !trimmed.isEmpty()
                && trimmed.startsWith("/")
                && !trimmed.startsWith("//")
                && !trimmed.contains("\\")
                && !trimmed.contains("\r")
                && !trimmed.contains("\n")
                && !trimmed.contains("{")
                && !trimmed.contains("}");
    }

    public String buildWatchlistPath(String tab, String sort, String searchQuery) {
        String normalizedTab = normalizeTab(tab);
        String normalizedSort = normalizeSort(sort);
        String trimmedQuery = searchQuery != null ? searchQuery.trim() : "";

        UriComponentsBuilder builder = UriComponentsBuilder.fromPath("/watchlist");
        if (!"active".equals(normalizedTab)) {
            builder.queryParam("tab", normalizedTab);
        }
        if (!"priority".equals(normalizedSort)) {
            builder.queryParam("sort", normalizedSort);
        }
        if (!trimmedQuery.isEmpty()) {
            builder.queryParam("q", trimmedQuery);
        }
        return builder.build().encode().toUriString();
    }

    public String resolvePosterUrl(String posterPath) {
        return WatchlistEntry.resolvePosterUrl(posterPath);
    }

    public String formatRuntime(int runtimeMinutes, boolean isSeries) {
        if (runtimeMinutes <= 0) {
            return isSeries ? "Series" : "Runtime N/A";
        }
        if (isSeries) {
            return runtimeMinutes + "m / ep";
        }
        int hours = runtimeMinutes / 60;
        int mins = runtimeMinutes % 60;
        if (hours == 0) {
            return mins + "m";
        }
        if (mins == 0) {
            return hours + "h";
        }
        return hours + "h " + mins + "m";
    }

    public List<String> parseCommaTokens(String rawValue) {
        if (rawValue == null || rawValue.isBlank()) {
            return List.of();
        }
        String[] parts = rawValue.split(",");
        Set<String> cleaned = new LinkedHashSet<>();
        for (String part : parts) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) {
                cleaned.add(trimmed);
            }
        }
        return new ArrayList<>(cleaned);
    }

    private HydratedWatchlist loadScoreAndPersist(Long userId) {
        List<WatchlistEntry> entries = watchlistRepository.findUserWatchlistEntries(userId);
        List<Long> mediaIds = new ArrayList<>(entries.size());
        for (WatchlistEntry entry : entries) {
            if (entry.getMediaId() != null) {
                mediaIds.add(entry.getMediaId());
            }
        }

        SubscriptionAvailabilitySnapshot subSnapshot =
                watchlistRepository.findSubscriptionsAndAvailability(userId, mediaIds);
        List<String> ownedPlatforms = subSnapshot.ownedPlatforms();
        Set<String> normalizedOwnedPlatforms = normalizePlatformSet(ownedPlatforms);
        Map<Long, List<StreamingAvailability>> availabilityByMediaId = subSnapshot.availabilityByMediaId();

        LocalDate today = LocalDate.now();
        LocalDateTime now = LocalDateTime.now();
        Map<Long, Double> scoresToPersist = new LinkedHashMap<>();

        for (WatchlistEntry entry : entries) {
            Long mediaId = entry.getMediaId();
            List<StreamingAvailability> availabilities = mediaId != null
                    ? availabilityByMediaId.getOrDefault(mediaId, Collections.emptyList())
                    : Collections.emptyList();

            enrichAndScoreEntry(entry, availabilities, normalizedOwnedPlatforms, today, now);

            if (!entry.isArchived() && entry.getWatchlistId() != null) {
                double computed = entry.getComputedPriorityScore();
                if (Math.abs(entry.getPersistedPriorityScore() - computed) >= SCORE_PERSIST_EPSILON) {
                    scoresToPersist.put(entry.getWatchlistId(), computed);
                    if (entry.getWatchlistItem() != null) {
                        entry.getWatchlistItem().setPriorityScore(computed);
                    }
                }
            }
        }

        if (!scoresToPersist.isEmpty()) {
            watchlistRepository.batchUpdatePriorityScores(userId, scoresToPersist);
        }

        return new HydratedWatchlist(entries, ownedPlatforms);
    }

    private void enrichAndScoreEntry(WatchlistEntry entry,
                                     List<StreamingAvailability> rawAvailabilities,
                                     Set<String> normalizedOwnedPlatforms,
                                     LocalDate today,
                                     LocalDateTime now) {
        MediaItem media = entry.getMedia();
        boolean series = media != null && WatchlistEntry.isSeriesMediaType(media.getMediaType());
        entry.setSeries(series);
        entry.setResolvedPosterUrl(media != null ? resolvePosterUrl(media.getPosterPath()) : null);
        entry.setFormattedRuntime(media != null ? formatRuntime(media.getRuntimeMinutes(), series) : "Runtime N/A");
        entry.setVibeTagList(media != null ? parseCommaTokens(media.getVibeTags()) : List.of());

        AvailabilitySignals availSignals = evaluateAvailabilityAndUrgency(
                rawAvailabilities,
                normalizedOwnedPlatforms,
                today
        );
        entry.setAvailabilities(availSignals.allAvailabilities());
        entry.setOwnedAvailabilities(availSignals.ownedAvailabilities());
        entry.setAvailableOnOwnedSubscription(availSignals.availableOnOwnedSubscription());
        entry.setFreeToWatch(availSignals.freeToWatch());
        entry.setCheapestPaidPrice(availSignals.cheapestPaidPrice());
        entry.setEarliestLeavingDate(availSignals.earliestLeavingDate());
        entry.setSoonestLeavingDays(availSignals.soonestLeavingDays());
        entry.setLeavingPlatformName(availSignals.leavingPlatformName());
        entry.setLeavingOnOwnedPlatform(availSignals.leavingOnOwnedPlatform());
        entry.setLeavingCountdownLabel(availSignals.leavingCountdownLabel());
        entry.setUrgencyTier(availSignals.urgencyTier());

        // 1. Leaving Soon Urgency (0..45 base + 5 owned-platform bonus = up to 50 pts)
        double urgencyRaw = availSignals.urgencyPoints();

        // 2. Circle Peer Rating Signal (0..35 pts; 15.0 neutral baseline if unrated by peers)
        double circleRaw = entry.hasCircleRating()
                ? clamp((entry.getCircleAvgScore() / 10.0) * CIRCLE_MAX_POINTS, 0.0, CIRCLE_MAX_POINTS)
                : CIRCLE_NEUTRAL_POINTS;

        // 3. Owned Platform Readiness (10 pts owned SUBSCRIPTION/FREE, 4 pts partial, 0 pts none)
        double availabilityRaw;
        if (availSignals.availableOnOwnedSubscription()) {
            availabilityRaw = OWNED_PLATFORM_READY_POINTS;
        } else if (!availSignals.allAvailabilities().isEmpty()) {
            availabilityRaw = PARTIAL_PLATFORM_POINTS;
        } else {
            availabilityRaw = 0.0;
        }

        // 4. Freshness / Engagement Decay (linearly 10 -> 0 pts over 0..180 days since last_interacted_at)
        LocalDateTime referenceInteraction = entry.getLastInteractedAt() != null
                ? entry.getLastInteractedAt()
                : entry.getAddedAt();
        long daysIdle = 0L;
        if (referenceInteraction != null) {
            daysIdle = Math.max(0L, Duration.between(referenceInteraction, now).toDays());
        }
        long daysUntilArchive = entry.isArchived()
                ? 0L
                : Math.max(0L, AUTO_ARCHIVE_DAYS - daysIdle);
        boolean nearingArchive = !entry.isArchived() && daysIdle >= NEARING_ARCHIVE_THRESHOLD_DAYS;

        double freshnessRaw = clamp(
                FRESHNESS_MAX_POINTS * ((AUTO_ARCHIVE_DAYS - daysIdle) / (double) AUTO_ARCHIVE_DAYS),
                0.0,
                FRESHNESS_MAX_POINTS
        );

        double totalPriority = roundOneDecimal(
                clamp(urgencyRaw + circleRaw + availabilityRaw + freshnessRaw, 0.0, 100.0)
        );

        entry.setUrgencyComponent(roundOneDecimal(urgencyRaw));
        entry.setCircleBuzzComponent(roundOneDecimal(circleRaw));
        entry.setAvailabilityComponent(roundOneDecimal(availabilityRaw));
        entry.setFreshnessComponent(roundOneDecimal(freshnessRaw));
        entry.setComputedPriorityScore(totalPriority);
        entry.setDaysSinceLastInteraction(daysIdle);
        entry.setDaysUntilAutoArchive(daysUntilArchive);
        entry.setNearingArchive(nearingArchive);

        entry.setPriorityReasons(buildReasonTags(entry, availSignals));
    }

    private AvailabilitySignals evaluateAvailabilityAndUrgency(List<StreamingAvailability> rawAvailabilities,
                                                               Set<String> normalizedOwnedPlatforms,
                                                               LocalDate today) {
        List<StreamingAvailability> allList = rawAvailabilities != null
                ? new ArrayList<>(rawAvailabilities)
                : new ArrayList<>();
        List<StreamingAvailability> ownedList = new ArrayList<>();

        boolean hasOwnedSubOrFree = false;
        boolean hasFree = false;
        String primaryOwnedPlatform = null;
        String primaryFreePlatform = null;
        String firstAnyPlatform = null;
        BigDecimal cheapestPaidPrice = null;

        LocalDate earliestLeavingDate = null;
        Long soonestLeavingDays = null;
        String leavingPlatformName = null;
        boolean leavingOnOwnedPlatform = false;

        for (StreamingAvailability sa : allList) {
            String platform = sa.getPlatformName() != null ? sa.getPlatformName().trim() : "";
            String normalizedPlatform = platform.toLowerCase(Locale.ROOT);
            boolean owned = sa.isOwnedByUser()
                    || (!normalizedPlatform.isEmpty() && normalizedOwnedPlatforms.contains(normalizedPlatform));
            sa.setOwnedByUser(owned);

            if (firstAnyPlatform == null && !platform.isEmpty()) {
                firstAnyPlatform = platform;
            }
            if (owned) {
                ownedList.add(sa);
            }

            String access = sa.getAccessType() != null
                    ? sa.getAccessType().trim().toUpperCase(Locale.ROOT)
                    : "";

            if ("SUBSCRIPTION".equals(access)) {
                if (owned) {
                    hasOwnedSubOrFree = true;
                    if (primaryOwnedPlatform == null && !platform.isEmpty()) {
                        primaryOwnedPlatform = platform;
                    }
                }
            } else if ("FREE".equals(access)) {
                hasFree = true;
                if (primaryFreePlatform == null && !platform.isEmpty()) {
                    primaryFreePlatform = platform;
                }
                if (owned) {
                    hasOwnedSubOrFree = true;
                    if (primaryOwnedPlatform == null && !platform.isEmpty()) {
                        primaryOwnedPlatform = platform;
                    }
                }
            } else if ("RENT".equals(access) || "BUY".equals(access)) {
                if (sa.getPrice() != null) {
                    if (cheapestPaidPrice == null || sa.getPrice().compareTo(cheapestPaidPrice) < 0) {
                        cheapestPaidPrice = sa.getPrice();
                    }
                }
            }

            if (sa.getLeavingDate() != null) {
                long days = ChronoUnit.DAYS.between(today, sa.getLeavingDate());
                if (days >= 0L) {
                    sa.setDaysUntilLeaving(days);
                    if (earliestLeavingDate == null || sa.getLeavingDate().isBefore(earliestLeavingDate)) {
                        earliestLeavingDate = sa.getLeavingDate();
                        soonestLeavingDays = days;
                        leavingPlatformName = !platform.isEmpty() ? platform : "Streaming";
                        leavingOnOwnedPlatform = owned;
                    } else if (sa.getLeavingDate().isEqual(earliestLeavingDate)
                            && !leavingOnOwnedPlatform
                            && owned) {
                        leavingPlatformName = !platform.isEmpty() ? platform : leavingPlatformName;
                        leavingOnOwnedPlatform = true;
                    }
                } else {
                    sa.setDaysUntilLeaving(null);
                }
            } else {
                sa.setDaysUntilLeaving(null);
            }
        }

        double urgencyPoints = 0.0;
        String urgencyTier = "NONE";
        String countdownLabel = null;

        if (soonestLeavingDays != null && soonestLeavingDays >= 0L) {
            String safePlatform = (leavingPlatformName != null && !leavingPlatformName.isBlank())
                    ? leavingPlatformName
                    : "Streaming";
            countdownLabel = buildLeavingLabel(safePlatform, soonestLeavingDays);

            if (soonestLeavingDays <= LEAVING_CRITICAL_DAYS) {
                urgencyPoints = URGENCY_CRITICAL_POINTS;
                urgencyTier = "CRITICAL";
            } else if (soonestLeavingDays <= LEAVING_HIGH_DAYS) {
                urgencyPoints = URGENCY_HIGH_POINTS;
                urgencyTier = "HIGH";
            } else if (soonestLeavingDays <= LEAVING_SOON_DAYS) {
                urgencyPoints = URGENCY_SOON_POINTS;
                urgencyTier = "SOON";
            } else {
                urgencyTier = "UPCOMING";
            }

            if (soonestLeavingDays <= LEAVING_SOON_DAYS && leavingOnOwnedPlatform) {
                urgencyPoints += URGENCY_OWNED_BONUS_POINTS;
            }
        }

        return new AvailabilitySignals(
                allList,
                ownedList,
                hasOwnedSubOrFree,
                hasFree,
                primaryOwnedPlatform,
                primaryFreePlatform,
                firstAnyPlatform,
                cheapestPaidPrice,
                earliestLeavingDate,
                soonestLeavingDays,
                leavingPlatformName,
                leavingOnOwnedPlatform,
                countdownLabel,
                urgencyTier,
                urgencyPoints
        );
    }

    private List<String> buildReasonTags(WatchlistEntry entry, AvailabilitySignals availSignals) {
        Set<String> reasons = new LinkedHashSet<>();

        if (entry.isAlreadyReviewedByUser()) {
            reasons.add("Watched — Remove?");
        }

        if (availSignals.soonestLeavingDays() != null
                && availSignals.soonestLeavingDays() >= 0L
                && availSignals.soonestLeavingDays() <= LEAVING_SOON_DAYS
                && availSignals.leavingCountdownLabel() != null) {
            reasons.add(availSignals.leavingCountdownLabel());
        }

        if (entry.hasCircleRating()) {
            int peers = entry.getCircleReviewerCount();
            reasons.add(String.format(
                    Locale.US,
                    "Circle %.1f/10 (%d %s)",
                    entry.getCircleAvgScore(),
                    peers,
                    peers == 1 ? "peer" : "peers"
            ));
        } else {
            reasons.add("Unrated by Circle");
        }

        if (availSignals.availableOnOwnedSubscription() && availSignals.primaryOwnedPlatform() != null) {
            reasons.add("On " + availSignals.primaryOwnedPlatform());
        } else if (availSignals.freeToWatch() && availSignals.primaryFreePlatform() != null) {
            reasons.add("Free on " + availSignals.primaryFreePlatform());
        } else if (availSignals.cheapestPaidPrice() != null) {
            reasons.add("Rent/Buy from $" + formatPrice(availSignals.cheapestPaidPrice()));
        } else if (availSignals.firstAnyPlatform() != null) {
            reasons.add("On " + availSignals.firstAnyPlatform() + " (unowned)");
        }

        if (entry.isArchived()) {
            reasons.add("Archived · idle " + entry.getDaysSinceLastInteraction() + "d");
        } else if (entry.isNearingArchive()) {
            reasons.add("Auto-archives in " + entry.getDaysUntilAutoArchive() + "d");
        } else if (entry.getDaysSinceLastInteraction() >= QUIET_NOTICE_DAYS) {
            reasons.add("Quiet for " + entry.getDaysSinceLastInteraction() + "d");
        } else if (entry.getDaysSinceLastInteraction() == 0L) {
            reasons.add("Active today");
        }

        List<String> result = new ArrayList<>(reasons);
        if (result.size() > MAX_REASON_TAGS) {
            return new ArrayList<>(result.subList(0, MAX_REASON_TAGS));
        }
        return result;
    }

    private String buildLeavingLabel(String platformName, long days) {
        if (days <= 0L) {
            return "Leaves " + platformName + " today";
        }
        if (days == 1L) {
            return "Leaves " + platformName + " tomorrow";
        }
        return "Leaves " + platformName + " in " + days + "d";
    }

    private boolean matchesSearchQuery(WatchlistEntry entry, String rawQuery) {
        if (rawQuery == null || rawQuery.isBlank()) {
            return true;
        }
        String needle = rawQuery.trim().toLowerCase(Locale.ROOT);
        MediaItem media = entry.getMedia();
        if (media != null) {
            if (containsIgnoreCase(media.getTitle(), needle)
                    || containsIgnoreCase(media.getGenre(), needle)
                    || containsIgnoreCase(media.getVibeTags(), needle)) {
                return true;
            }
        }
        for (StreamingAvailability sa : entry.getAvailabilities()) {
            if (containsIgnoreCase(sa.getPlatformName(), needle)) {
                return true;
            }
        }
        return false;
    }

    private boolean containsIgnoreCase(String value, String lowerNeedle) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(lowerNeedle);
    }

    private Comparator<WatchlistEntry> resolveComparator(String normalizedSort) {
        return switch (normalizedSort) {
            case "leaving" -> buildLeavingComparator();
            case "rating" -> buildRatingComparator();
            case "recent" -> buildRecentComparator();
            default -> buildPriorityComparator();
        };
    }

    private Comparator<WatchlistEntry> buildPriorityComparator() {
        return Comparator.comparingDouble(WatchlistEntry::getComputedPriorityScore).reversed()
                .thenComparing(
                        WatchlistEntry::getSoonestLeavingDays,
                        Comparator.nullsLast(Comparator.naturalOrder())
                )
                .thenComparing(WatchlistEntry::isAvailableOnOwnedSubscription, Comparator.reverseOrder())
                .thenComparing(
                        WatchlistEntry::getCircleAvgScore,
                        Comparator.nullsLast(Comparator.reverseOrder())
                )
                .thenComparing(
                        WatchlistEntry::getLastInteractedAt,
                        Comparator.nullsLast(Comparator.reverseOrder())
                )
                .thenComparing(
                        entry -> entry.getMedia() != null && entry.getMedia().getTitle() != null
                                ? entry.getMedia().getTitle()
                                : "",
                        String.CASE_INSENSITIVE_ORDER
                )
                .thenComparing(
                        WatchlistEntry::getWatchlistId,
                        Comparator.nullsLast(Comparator.naturalOrder())
                );
    }

    private Comparator<WatchlistEntry> buildLeavingComparator() {
        return Comparator.comparing(
                        WatchlistEntry::getSoonestLeavingDays,
                        Comparator.nullsLast(Comparator.naturalOrder())
                )
                .thenComparing(WatchlistEntry::isLeavingOnOwnedPlatform, Comparator.reverseOrder())
                .thenComparing(
                        Comparator.comparingDouble(WatchlistEntry::getComputedPriorityScore).reversed()
                )
                .thenComparing(
                        entry -> entry.getMedia() != null && entry.getMedia().getTitle() != null
                                ? entry.getMedia().getTitle()
                                : "",
                        String.CASE_INSENSITIVE_ORDER
                )
                .thenComparing(
                        WatchlistEntry::getWatchlistId,
                        Comparator.nullsLast(Comparator.naturalOrder())
                );
    }

    private Comparator<WatchlistEntry> buildRatingComparator() {
        return Comparator.comparing(
                        WatchlistEntry::getCircleAvgScore,
                        Comparator.nullsLast(Comparator.reverseOrder())
                )
                .thenComparing(WatchlistEntry::getCircleReviewerCount, Comparator.reverseOrder())
                .thenComparing(
                        Comparator.comparingDouble(WatchlistEntry::getComputedPriorityScore).reversed()
                )
                .thenComparing(
                        entry -> entry.getMedia() != null && entry.getMedia().getTitle() != null
                                ? entry.getMedia().getTitle()
                                : "",
                        String.CASE_INSENSITIVE_ORDER
                )
                .thenComparing(
                        WatchlistEntry::getWatchlistId,
                        Comparator.nullsLast(Comparator.naturalOrder())
                );
    }

    private Comparator<WatchlistEntry> buildRecentComparator() {
        return Comparator.comparing(
                        WatchlistEntry::getAddedAt,
                        Comparator.nullsLast(Comparator.reverseOrder())
                )
                .thenComparing(
                        WatchlistEntry::getLastInteractedAt,
                        Comparator.nullsLast(Comparator.reverseOrder())
                )
                .thenComparing(
                        WatchlistEntry::getWatchlistId,
                        Comparator.nullsLast(Comparator.reverseOrder())
                );
    }

    private Set<String> normalizePlatformSet(List<String> platforms) {
        Set<String> normalized = new LinkedHashSet<>();
        if (platforms == null) {
            return normalized;
        }
        for (String platform : platforms) {
            if (platform != null) {
                String trimmed = platform.trim();
                if (!trimmed.isEmpty()) {
                    normalized.add(trimmed.toLowerCase(Locale.ROOT));
                }
            }
        }
        return normalized;
    }

    private String formatPrice(BigDecimal price) {
        if (price == null) {
            return "0.00";
        }
        return price.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    private String formatScore(double score) {
        return String.format(Locale.US, "%.1f", score);
    }

    private double roundOneDecimal(double value) {
        return Math.round(value * 10.0) / 10.0;
    }

    private double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    private record HydratedWatchlist(List<WatchlistEntry> entries, List<String> ownedPlatforms) {
    }

    private record AvailabilitySignals(List<StreamingAvailability> allAvailabilities,
                                       List<StreamingAvailability> ownedAvailabilities,
                                       boolean availableOnOwnedSubscription,
                                       boolean freeToWatch,
                                       String primaryOwnedPlatform,
                                       String primaryFreePlatform,
                                       String firstAnyPlatform,
                                       BigDecimal cheapestPaidPrice,
                                       LocalDate earliestLeavingDate,
                                       Long soonestLeavingDays,
                                       String leavingPlatformName,
                                       boolean leavingOnOwnedPlatform,
                                       String leavingCountdownLabel,
                                       String urgencyTier,
                                       double urgencyPoints) {
    }

    /**
     * Outcome of a user-scoped watchlist mutation for PRG flash messaging.
     */
    public static class MutationOutcome {
        private final boolean success;
        private final String message;

        public MutationOutcome(boolean success, String message) {
            this.success = success;
            this.message = message;
        }

        public static MutationOutcome success(String message) {
            return new MutationOutcome(true, message);
        }

        public static MutationOutcome warning(String message) {
            return new MutationOutcome(false, message);
        }

        public boolean isSuccess() {
            return success;
        }

        public String getMessage() {
            return message;
        }
    }

    /**
     * Full ViewModel payload returned by {@link WatchlistPriorityService#loadDashboard}.
     */
    public static class WatchlistDashboardResult {
        private final List<WatchlistEntry> items;
        private final List<WatchlistCatalogOption> catalogOptions;
        private final List<String> ownedPlatforms;
        private final String activeTab;
        private final String activeSort;
        private final String searchQuery;
        private final String addQuery;
        private final int autoArchivedCount;
        private final int activeCount;
        private final int leavingSoonCount;
        private final int archivedCount;
        private final int criticalLeavingCount;
        private final int ownedReadyCount;
        private final int watchedStillQueuedCount;
        private final int nearingArchiveCount;
        private final double averagePriorityScore;

        public WatchlistDashboardResult(List<WatchlistEntry> items,
                                        List<WatchlistCatalogOption> catalogOptions,
                                        List<String> ownedPlatforms,
                                        String activeTab,
                                        String activeSort,
                                        String searchQuery,
                                        String addQuery,
                                        int autoArchivedCount,
                                        int activeCount,
                                        int leavingSoonCount,
                                        int archivedCount,
                                        int criticalLeavingCount,
                                        int ownedReadyCount,
                                        int watchedStillQueuedCount,
                                        int nearingArchiveCount,
                                        double averagePriorityScore) {
            this.items = items != null ? items : List.of();
            this.catalogOptions = catalogOptions != null ? catalogOptions : List.of();
            this.ownedPlatforms = ownedPlatforms != null ? ownedPlatforms : List.of();
            this.activeTab = activeTab != null ? activeTab : "active";
            this.activeSort = activeSort != null ? activeSort : "priority";
            this.searchQuery = searchQuery != null ? searchQuery : "";
            this.addQuery = addQuery != null ? addQuery : "";
            this.autoArchivedCount = autoArchivedCount;
            this.activeCount = activeCount;
            this.leavingSoonCount = leavingSoonCount;
            this.archivedCount = archivedCount;
            this.criticalLeavingCount = criticalLeavingCount;
            this.ownedReadyCount = ownedReadyCount;
            this.watchedStillQueuedCount = watchedStillQueuedCount;
            this.nearingArchiveCount = nearingArchiveCount;
            this.averagePriorityScore = averagePriorityScore;
        }

        public List<WatchlistEntry> getItems() {
            return items;
        }

        public List<WatchlistCatalogOption> getCatalogOptions() {
            return catalogOptions;
        }

        public List<String> getOwnedPlatforms() {
            return ownedPlatforms;
        }

        public String getActiveTab() {
            return activeTab;
        }

        public String getActiveSort() {
            return activeSort;
        }

        public String getSearchQuery() {
            return searchQuery;
        }

        public String getAddQuery() {
            return addQuery;
        }

        public int getAutoArchivedCount() {
            return autoArchivedCount;
        }

        public boolean isHasAutoArchivedNotice() {
            return autoArchivedCount > 0;
        }

        public int getActiveCount() {
            return activeCount;
        }

        public int getLeavingSoonCount() {
            return leavingSoonCount;
        }

        public int getArchivedCount() {
            return archivedCount;
        }

        public int getTotalWatchlistCount() {
            return activeCount + archivedCount;
        }

        public int getVisibleCount() {
            return items.size();
        }

        public int getCriticalLeavingCount() {
            return criticalLeavingCount;
        }

        public int getOwnedReadyCount() {
            return ownedReadyCount;
        }

        public int getWatchedStillQueuedCount() {
            return watchedStillQueuedCount;
        }

        public int getNearingArchiveCount() {
            return nearingArchiveCount;
        }

        public double getAveragePriorityScore() {
            return averagePriorityScore;
        }
    }
}
