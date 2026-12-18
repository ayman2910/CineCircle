package com.cinecircle.service;

import com.cinecircle.model.ChallengeViewModels.ChallengeMetric;
import com.cinecircle.model.ChallengeViewModels.CriterionRow;
import com.cinecircle.model.MediaItem;
import com.cinecircle.model.StreamingAvailability;
import com.cinecircle.model.WatchlistCatalogOption;
import com.cinecircle.model.WatchlistEntry;
import com.cinecircle.repository.RecommendRepository;
import com.cinecircle.repository.RecommendRepository.ActiveChallengeRule;
import com.cinecircle.repository.WatchlistRepository;
import com.cinecircle.repository.WatchlistRepository.SubscriptionAvailabilitySnapshot;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.web.util.UriComponentsBuilder;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Deterministic priority scoring, 180-day auto-archive orchestration, tab/sort filtering,
 * and PRG mutation workflows for Feature F04 (Smart Watchlist &amp; Priority Queue).
 */
@Service
public class WatchlistPriorityService {

    public static final String TMDB_IMAGE_BASE = "https://image.tmdb.org/t/p/w500";
    public static final long AUTO_ARCHIVE_DAYS = 180L;
    public static final long NEARING_ARCHIVE_THRESHOLD_DAYS = 150L;
    public static final long QUIET_NOTICE_DAYS = 14L;

    public static final double CIRCLE_RATING_MAX_POINTS = 40.0;
    public static final double TMDB_PRIOR_MIN_POINTS = 10.0;
    public static final double TMDB_PRIOR_MAX_POINTS = 26.0;
    public static final double TMDB_PRIOR_FALLBACK_POINTS = 18.0;
    private static final double TMDB_PRIOR_VOTES = 250.0;
    private static final double TMDB_PRIOR_MEAN = 6.6;

    public static final double CIRCLE_BUZZ_PER_PEER_POINTS = 3.5;
    public static final double CIRCLE_BUZZ_COUNT_CAP_POINTS = 10.5;
    public static final double CIRCLE_TRENDING_BONUS_POINTS = 2.5;
    public static final long CIRCLE_TRENDING_WINDOW_DAYS = 14L;

    public static final double OWNED_PLATFORM_READY_POINTS = 30.0;
    public static final double FREE_PLATFORM_READY_POINTS = 20.0;
    public static final double PARTIAL_PLATFORM_POINTS = 10.0;

    public static final double FRESHNESS_MAX_POINTS = 12.0;

    public static final double PERSONAL_TIEBREAKER_MAX_POINTS = 5.0;
    public static final double CHALLENGE_BONUS_POINTS = 3.0;
    public static final double TASTE_BONUS_MAX_POINTS = 2.5;

    public static final List<String> VALID_TABS = List.of("active", "ready", "buzz", "archived");
    public static final List<String> VALID_SORTS = List.of("priority", "streamable", "rating", "shortest", "recent");

    private static final double SCORE_PERSIST_EPSILON = 0.05;
    private static final int MAX_REASON_TAGS = 5;
    private static final Pattern TRAILER_KEY_PATTERN = Pattern.compile("^[A-Za-z0-9_-]{6,32}$");
    private static final Map<String, String> LANGUAGE_LABELS = Map.of(
            "bn", "Bangla",
            "en", "English",
            "hi", "Hindi",
            "ja", "Japanese",
            "ko", "Korean",
            "fr", "French",
            "es", "Spanish"
    );

    private final WatchlistRepository watchlistRepository;
    private final RecommendRepository recommendRepository;

    public WatchlistPriorityService(WatchlistRepository watchlistRepository) {
        this(watchlistRepository, null);
    }

    @Autowired
    public WatchlistPriorityService(WatchlistRepository watchlistRepository,
                                    RecommendRepository recommendRepository) {
        this.watchlistRepository = watchlistRepository;
        this.recommendRepository = recommendRepository;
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
        List<WatchlistEntry> readyEntries = new ArrayList<>();
        List<WatchlistEntry> buzzEntries = new ArrayList<>();
        List<WatchlistEntry> archivedEntries = new ArrayList<>();

        int trendingInCircleCount = 0;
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

                if (entry.isReadyToStream()) {
                    readyEntries.add(entry);
                }
                if (entry.getCircleReviewerCount() > 0) {
                    buzzEntries.add(entry);
                }
                if (entry.isTrendingInCircle()) {
                    trendingInCircleCount++;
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
            case "ready" -> new ArrayList<>(readyEntries);
            case "buzz" -> new ArrayList<>(buzzEntries);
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
                readyEntries.size(),
                buzzEntries.size(),
                trendingInCircleCount,
                archivedEntries.size(),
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
        Map<String, Double> genreAvgByLower = subSnapshot.genreAvgByLower();
        Map<String, Double> languageAvgByLower = subSnapshot.languageAvgByLower();
        List<ActiveChallengeRule> activeChallenges = (recommendRepository != null && !entries.isEmpty())
                ? recommendRepository.findJoinedActiveChallengeCriteria(userId)
                : List.of();

        LocalDate today = LocalDate.now();
        LocalDateTime now = LocalDateTime.now();
        Map<Long, Double> scoresToPersist = new LinkedHashMap<>();

        for (WatchlistEntry entry : entries) {
            Long mediaId = entry.getMediaId();
            List<StreamingAvailability> availabilities = mediaId != null
                    ? availabilityByMediaId.getOrDefault(mediaId, Collections.emptyList())
                    : Collections.emptyList();

            enrichAndScoreEntry(
                    entry,
                    availabilities,
                    normalizedOwnedPlatforms,
                    genreAvgByLower,
                    languageAvgByLower,
                    activeChallenges,
                    today,
                    now
            );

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
                                     Map<String, Double> genreAvgByLower,
                                     Map<String, Double> languageAvgByLower,
                                     List<ActiveChallengeRule> activeChallenges,
                                     LocalDate today,
                                     LocalDateTime now) {
        MediaItem media = entry.getMedia();
        boolean series = media != null && WatchlistEntry.isSeriesMediaType(media.getMediaType());
        entry.setSeries(series);
        entry.setResolvedPosterUrl(media != null ? resolvePosterUrl(media.getPosterPath()) : null);
        entry.setFormattedRuntime(media != null ? formatRuntime(media.getRuntimeMinutes(), series) : "Runtime N/A");
        entry.setVibeTagList(media != null ? parseCommaTokens(media.getVibeTags()) : List.of());
        entry.setTrailerUrl(media != null ? buildSafeTrailerUrl(media.getTrailerKey()) : null);
        entry.setLanguageLabel(media != null ? resolveLanguageLabel(media.getOriginalLanguage()) : null);

        AvailabilitySignals availSignals = evaluateAvailability(
                rawAvailabilities,
                normalizedOwnedPlatforms
        );
        entry.setAvailabilities(availSignals.allAvailabilities());
        entry.setOwnedAvailabilities(availSignals.ownedAvailabilities());
        entry.setAvailableOnOwnedSubscription(availSignals.availableOnOwnedSubscription());
        entry.setFreeToWatch(availSignals.freeToWatch());
        entry.setCheapestPaidPrice(availSignals.cheapestPaidPrice());

        // 1. Circle / TMDB Quality Signal (0..40 pts; Bayesian TMDB prior 10..26 pts when Circle count == 0)
        double circleRatingRaw;
        boolean tmdbQualityUsed = false;
        if (entry.hasCircleRating()) {
            circleRatingRaw = clamp((entry.getCircleAvgScore() / 10.0) * CIRCLE_RATING_MAX_POINTS, 0.0, CIRCLE_RATING_MAX_POINTS);
        } else if (media != null && media.getTmdbRating() != null && media.getTmdbRating() > 0.0) {
            int v = media.getTmdbVoteCount() != null ? Math.max(0, media.getTmdbVoteCount()) : 0;
            double bayesian = ((v * media.getTmdbRating()) + (TMDB_PRIOR_VOTES * TMDB_PRIOR_MEAN))
                    / (v + TMDB_PRIOR_VOTES);
            double norm = clamp((bayesian - 5.0) / 3.8, 0.0, 1.0);
            circleRatingRaw = TMDB_PRIOR_MIN_POINTS + (norm * (TMDB_PRIOR_MAX_POINTS - TMDB_PRIOR_MIN_POINTS));
            tmdbQualityUsed = true;
        } else {
            circleRatingRaw = TMDB_PRIOR_FALLBACK_POINTS;
        }

        // 2. Circle Buzz Signal (0..10.5 pts reviewer depth + 2.5 pts trending within 14d = 0..13 pts)
        int peerCount = Math.max(0, entry.getCircleReviewerCount());
        double buzzVolume = Math.min(CIRCLE_BUZZ_COUNT_CAP_POINTS, peerCount * CIRCLE_BUZZ_PER_PEER_POINTS);
        LocalDate latestPeerWatched = entry.getLatestPeerWatchedDate();
        boolean trendingInCircle = peerCount > 0
                && latestPeerWatched != null
                && !latestPeerWatched.isBefore(today.minusDays(CIRCLE_TRENDING_WINDOW_DAYS))
                && !latestPeerWatched.isAfter(today.plusDays(1L));
        double circleBuzzRaw = buzzVolume + (trendingInCircle ? CIRCLE_TRENDING_BONUS_POINTS : 0.0);

        // 3. Streaming Readiness (30 pts owned SUBSCRIPTION/FREE, 20 pts non-owned FREE, 10 pts partial, 0 pts none)
        double availabilityRaw;
        if (availSignals.availableOnOwnedSubscription()) {
            availabilityRaw = OWNED_PLATFORM_READY_POINTS;
        } else if (availSignals.freeToWatch()) {
            availabilityRaw = FREE_PLATFORM_READY_POINTS;
        } else if (!availSignals.allAvailabilities().isEmpty()) {
            availabilityRaw = PARTIAL_PLATFORM_POINTS;
        } else {
            availabilityRaw = 0.0;
        }

        // 4. Freshness Decay (linearly 12 -> 0 pts over 0..180 days since last_interacted_at)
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

        // 5. Personal Taste & Active F20 Challenge Tie-Breaker (0..5 pts; total natural ceiling = 100.0)
        ActiveChallengeRule matchedChallenge = media != null
                ? findMatchingActiveChallenge(media, series, availSignals.availableOnOwnedSubscription(), activeChallenges)
                : null;
        double challengeBonus = matchedChallenge != null ? CHALLENGE_BONUS_POINTS : 0.0;
        entry.setAdvancingChallengeId(matchedChallenge != null ? matchedChallenge.challengeId() : null);
        entry.setAdvancingChallengeTitle(matchedChallenge != null ? matchedChallenge.challengeTitle() : null);

        TasteMatchResult tasteMatch = evaluatePersonalTasteTieBreaker(media, genreAvgByLower, languageAvgByLower);
        double personalBonusRaw = Math.min(PERSONAL_TIEBREAKER_MAX_POINTS, challengeBonus + tasteMatch.points());

        double totalPriority = roundOneDecimal(
                clamp(circleRatingRaw + circleBuzzRaw + availabilityRaw + freshnessRaw + personalBonusRaw, 0.0, 100.0)
        );

        entry.setTmdbQualityUsed(tmdbQualityUsed);
        entry.setTrendingInCircle(trendingInCircle);
        entry.setCircleRatingComponent(roundOneDecimal(circleRatingRaw));
        entry.setCircleBuzzComponent(roundOneDecimal(circleBuzzRaw));
        entry.setAvailabilityComponent(roundOneDecimal(availabilityRaw));
        entry.setFreshnessComponent(roundOneDecimal(freshnessRaw));
        entry.setPersonalBonusComponent(roundOneDecimal(personalBonusRaw));
        entry.setComputedPriorityScore(totalPriority);
        entry.setDaysSinceLastInteraction(daysIdle);
        entry.setDaysUntilAutoArchive(daysUntilArchive);
        entry.setNearingArchive(nearingArchive);

        entry.setPriorityReasons(buildReasonTags(entry, availSignals, tasteMatch.matchedGenre()));
    }

    private AvailabilitySignals evaluateAvailability(List<StreamingAvailability> rawAvailabilities,
                                                     Set<String> normalizedOwnedPlatforms) {
        List<StreamingAvailability> allList = deduplicateAvailabilities(rawAvailabilities);
        List<StreamingAvailability> ownedList = new ArrayList<>();

        for (StreamingAvailability sa : allList) {
            String platform = sa.getPlatformName() != null ? sa.getPlatformName().trim() : "";
            String normalizedPlatform = platform.toLowerCase(Locale.ROOT);
            boolean owned = sa.isOwnedByUser()
                    || (!normalizedPlatform.isEmpty() && normalizedOwnedPlatforms.contains(normalizedPlatform));
            sa.setOwnedByUser(owned);

            String access = sa.getAccessType() != null
                    ? sa.getAccessType().trim().toUpperCase(Locale.ROOT)
                    : "";
            sa.setAccessType(access);

            if (owned) {
                ownedList.add(sa);
            }
        }

        allList.sort(buildAvailabilityComparator());
        ownedList.sort(buildAvailabilityComparator());

        boolean hasOwnedSubOrFree = false;
        boolean hasFree = false;
        String primaryOwnedPlatform = null;
        String primaryFreePlatform = null;
        String primaryPaidPlatform = null;
        String primaryPaidAccessType = null;
        String primaryUnownedSubPlatform = null;
        BigDecimal cheapestPaidPrice = null;

        for (StreamingAvailability sa : allList) {
            String platform = sa.getPlatformName() != null ? sa.getPlatformName().trim() : "";
            String access = sa.getAccessType() != null ? sa.getAccessType() : "";
            boolean owned = sa.isOwnedByUser();

            if ("SUBSCRIPTION".equals(access)) {
                if (owned) {
                    hasOwnedSubOrFree = true;
                    if (primaryOwnedPlatform == null && !platform.isEmpty()) {
                        primaryOwnedPlatform = platform;
                    }
                } else if (primaryUnownedSubPlatform == null && !platform.isEmpty()) {
                    primaryUnownedSubPlatform = platform;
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
                if (primaryPaidPlatform == null && !platform.isEmpty()) {
                    primaryPaidPlatform = platform;
                    primaryPaidAccessType = access;
                }
                if (sa.getPrice() != null) {
                    if (cheapestPaidPrice == null || sa.getPrice().compareTo(cheapestPaidPrice) < 0) {
                        cheapestPaidPrice = sa.getPrice();
                    }
                }
            }
        }

        return new AvailabilitySignals(
                allList,
                ownedList,
                hasOwnedSubOrFree,
                hasFree,
                primaryOwnedPlatform,
                primaryFreePlatform,
                primaryPaidPlatform,
                primaryPaidAccessType,
                primaryUnownedSubPlatform,
                cheapestPaidPrice
        );
    }

    private List<StreamingAvailability> deduplicateAvailabilities(List<StreamingAvailability> rawAvailabilities) {
        if (rawAvailabilities == null || rawAvailabilities.isEmpty()) {
            return new ArrayList<>();
        }
        Map<String, StreamingAvailability> byKey = new LinkedHashMap<>();
        for (StreamingAvailability sa : rawAvailabilities) {
            if (sa == null) {
                continue;
            }
            String platform = sa.getPlatformName() != null ? sa.getPlatformName().trim() : "";
            String access = sa.getAccessType() != null ? sa.getAccessType().trim().toUpperCase(Locale.ROOT) : "";
            if (platform.isEmpty() || access.isEmpty()) {
                continue;
            }
            String key = platform.toLowerCase(Locale.ROOT) + "|" + access;
            StreamingAvailability existing = byKey.get(key);
            if (existing == null || isBetterDuplicate(sa, existing)) {
                byKey.put(key, sa);
            }
        }
        return new ArrayList<>(byKey.values());
    }

    private boolean isBetterDuplicate(StreamingAvailability candidate, StreamingAvailability existing) {
        BigDecimal candidatePrice = candidate.getPrice();
        BigDecimal existingPrice = existing.getPrice();
        if (candidatePrice != null && existingPrice == null) {
            return true;
        }
        if (candidatePrice != null && existingPrice != null) {
            return candidatePrice.compareTo(existingPrice) < 0;
        }
        return false;
    }

    private Comparator<StreamingAvailability> buildAvailabilityComparator() {
        return Comparator.comparingInt(WatchlistPriorityService::availabilityDisplayPriority)
                .thenComparing(StreamingAvailability::getPrice, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(
                        sa -> sa.getPlatformName() != null ? sa.getPlatformName().trim() : "",
                        String.CASE_INSENSITIVE_ORDER
                );
    }

    private static int availabilityDisplayPriority(StreamingAvailability sa) {
        String access = sa.getAccessType() != null ? sa.getAccessType().trim().toUpperCase(Locale.ROOT) : "";
        boolean owned = sa.isOwnedByUser();
        if (owned && ("SUBSCRIPTION".equals(access) || "FREE".equals(access))) {
            return 1;
        }
        if ("FREE".equals(access)) {
            return 2;
        }
        if (owned && ("RENT".equals(access) || "BUY".equals(access))) {
            return 3;
        }
        if ("RENT".equals(access) || "BUY".equals(access)) {
            return 4;
        }
        if ("SUBSCRIPTION".equals(access)) {
            return 5;
        }
        return 6;
    }

    private List<String> buildReasonTags(WatchlistEntry entry,
                                         AvailabilitySignals availSignals,
                                         String matchedTasteGenre) {
        Set<String> reasons = new LinkedHashSet<>();

        if (entry.isAlreadyReviewedByUser()) {
            reasons.add("Watched — Remove?");
        }

        if (entry.getAdvancingChallengeTitle() != null && !entry.getAdvancingChallengeTitle().isBlank()) {
            reasons.add("Advances " + entry.getAdvancingChallengeTitle());
        }

        if (entry.isTrendingInCircle()) {
            reasons.add("Trending in Circle");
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
        } else if (entry.isTmdbQualityUsed() && entry.getMedia() != null && entry.getMedia().getTmdbRating() != null) {
            reasons.add(String.format(Locale.US, "TMDB %.1f", entry.getMedia().getTmdbRating()));
        } else {
            reasons.add("Unrated by Circle");
        }

        if (availSignals.availableOnOwnedSubscription() && availSignals.primaryOwnedPlatform() != null) {
            reasons.add("Included on " + availSignals.primaryOwnedPlatform());
        } else if (availSignals.freeToWatch() && availSignals.primaryFreePlatform() != null) {
            reasons.add("Free on " + availSignals.primaryFreePlatform());
        } else if (availSignals.cheapestPaidPrice() != null) {
            reasons.add("Rent/Buy from $" + formatPrice(availSignals.cheapestPaidPrice()));
        } else if (availSignals.primaryPaidPlatform() != null) {
            String actionLabel = "BUY".equals(availSignals.primaryPaidAccessType()) ? "Buy" : "Rent";
            reasons.add(actionLabel + " on " + availSignals.primaryPaidPlatform());
        } else if (availSignals.primaryUnownedSubPlatform() != null) {
            reasons.add("On " + availSignals.primaryUnownedSubPlatform() + " (unowned)");
        }

        if (matchedTasteGenre != null && !matchedTasteGenre.isBlank()) {
            reasons.add("Matches your " + matchedTasteGenre + " taste");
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

    private ActiveChallengeRule findMatchingActiveChallenge(MediaItem media,
                                                            boolean isSeries,
                                                            boolean onOwnedPlatform,
                                                            List<ActiveChallengeRule> activeChallenges) {
        if (activeChallenges == null || activeChallenges.isEmpty()) {
            return null;
        }
        for (ActiveChallengeRule rule : activeChallenges) {
            CriterionRow cr = rule.criterion();
            if (cr == null) {
                continue;
            }
            if (cr.ownedPlatformOnly() && !onOwnedPlatform) {
                continue;
            }
            if (cr.metric() == ChallengeMetric.SERIES_FINISHED) {
                if (isSeries) {
                    return rule;
                }
                continue;
            }
            List<String> failures = new ArrayList<>(1);
            ChallengeService.checkMediaMetadataConstraints(media, cr, rule.poolMediaIds(), failures);
            if (failures.isEmpty()) {
                return rule;
            }
        }
        return null;
    }

    private TasteMatchResult evaluatePersonalTasteTieBreaker(MediaItem media,
                                                             Map<String, Double> genreAvgByLower,
                                                             Map<String, Double> languageAvgByLower) {
        if (media == null) {
            return new TasteMatchResult(0.0, null);
        }
        double genrePoints = 0.0;
        String topMatchedGenre = null;
        double topMatchedAvg = 0.0;
        if (genreAvgByLower != null && !genreAvgByLower.isEmpty()) {
            List<String> genres = parseCommaTokens(media.getGenre());
            double sum = 0.0;
            int count = 0;
            for (String g : genres) {
                Double avg = genreAvgByLower.get(g.toLowerCase(Locale.ROOT));
                if (avg != null) {
                    sum += avg;
                    count++;
                    if (avg > topMatchedAvg) {
                        topMatchedAvg = avg;
                        topMatchedGenre = g;
                    }
                }
            }
            if (count > 0) {
                double meanGenreAvg = sum / count;
                genrePoints = clamp(((meanGenreAvg - 6.5) / 3.0) * 2.0, 0.0, 2.0);
            }
        }

        double langPoints = 0.0;
        if (languageAvgByLower != null && !languageAvgByLower.isEmpty()
                && media.getOriginalLanguage() != null && !media.getOriginalLanguage().isBlank()) {
            Double langAvg = languageAvgByLower.get(media.getOriginalLanguage().trim().toLowerCase(Locale.ROOT));
            if (langAvg != null && langAvg >= 7.5) {
                langPoints = 0.5;
            }
        }

        double total = Math.min(TASTE_BONUS_MAX_POINTS, genrePoints + langPoints);
        return new TasteMatchResult(total, total >= 1.2 ? topMatchedGenre : null);
    }

    private static String buildSafeTrailerUrl(String trailerKey) {
        if (trailerKey == null) {
            return null;
        }
        String trimmed = trailerKey.trim();
        return TRAILER_KEY_PATTERN.matcher(trimmed).matches()
                ? "https://www.youtube.com/watch?v=" + trimmed
                : null;
    }

    private static String resolveLanguageLabel(String code) {
        if (code == null || code.isBlank()) {
            return null;
        }
        String lower = code.trim().toLowerCase(Locale.ROOT);
        return LANGUAGE_LABELS.getOrDefault(lower, lower.toUpperCase(Locale.ROOT));
    }

    private record TasteMatchResult(double points, String matchedGenre) {}

    private boolean matchesSearchQuery(WatchlistEntry entry, String rawQuery) {
        if (rawQuery == null || rawQuery.isBlank()) {
            return true;
        }
        String needle = rawQuery.trim().toLowerCase(Locale.ROOT);
        MediaItem media = entry.getMedia();
        if (media != null) {
            if (containsIgnoreCase(media.getTitle(), needle)
                    || containsIgnoreCase(media.getGenre(), needle)
                    || containsIgnoreCase(media.getVibeTags(), needle)
                    || containsIgnoreCase(media.getDirector(), needle)
                    || containsIgnoreCase(media.getTopCast(), needle)
                    || containsIgnoreCase(media.getOriginalLanguage(), needle)
                    || containsIgnoreCase(entry.getLanguageLabel(), needle)) {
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
            case "streamable" -> buildStreamableComparator();
            case "rating" -> buildRatingComparator();
            case "shortest" -> buildShortestComparator();
            case "recent" -> buildRecentComparator();
            default -> buildPriorityComparator();
        };
    }

    private Comparator<WatchlistEntry> buildPriorityComparator() {
        return Comparator.comparingDouble(WatchlistEntry::getComputedPriorityScore).reversed()
                .thenComparing(WatchlistEntry::isAvailableOnOwnedSubscription, Comparator.reverseOrder())
                .thenComparing(WatchlistEntry::isTrendingInCircle, Comparator.reverseOrder())
                .thenComparing(
                        WatchlistEntry::getCircleAvgScore,
                        Comparator.nullsLast(Comparator.reverseOrder())
                )
                .thenComparing(WatchlistEntry::getCircleReviewerCount, Comparator.reverseOrder())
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

    private Comparator<WatchlistEntry> buildStreamableComparator() {
        return Comparator.comparing(WatchlistEntry::isAvailableOnOwnedSubscription, Comparator.reverseOrder())
                .thenComparing(WatchlistEntry::isFreeToWatch, Comparator.reverseOrder())
                .thenComparing(
                        entry -> !entry.getAvailabilities().isEmpty(),
                        Comparator.reverseOrder()
                )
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
                        WatchlistPriorityService::extractEffectiveRating,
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

    private static Double extractEffectiveRating(WatchlistEntry entry) {
        if (entry == null) {
            return null;
        }
        if (entry.hasCircleRating()) {
            return entry.getCircleAvgScore();
        }
        if (entry.getMedia() != null && entry.getMedia().getTmdbRating() != null && entry.getMedia().getTmdbRating() > 0.0) {
            return entry.getMedia().getTmdbRating();
        }
        return null;
    }

    private Comparator<WatchlistEntry> buildShortestComparator() {
        return Comparator.comparing(
                        WatchlistPriorityService::extractPositiveRuntime,
                        Comparator.nullsLast(Comparator.naturalOrder())
                )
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

    private static Integer extractPositiveRuntime(WatchlistEntry entry) {
        if (entry == null || entry.getMedia() == null) {
            return null;
        }
        int runtime = entry.getMedia().getRuntimeMinutes();
        return runtime > 0 ? runtime : null;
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
                                       String primaryPaidPlatform,
                                       String primaryPaidAccessType,
                                       String primaryUnownedSubPlatform,
                                       BigDecimal cheapestPaidPrice) {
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
        private final int readyToStreamCount;
        private final int circleBuzzCount;
        private final int trendingInCircleCount;
        private final int archivedCount;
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
                                        int readyToStreamCount,
                                        int circleBuzzCount,
                                        int trendingInCircleCount,
                                        int archivedCount,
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
            this.readyToStreamCount = readyToStreamCount;
            this.circleBuzzCount = circleBuzzCount;
            this.trendingInCircleCount = trendingInCircleCount;
            this.archivedCount = archivedCount;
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

        public int getReadyToStreamCount() {
            return readyToStreamCount;
        }

        public int getCircleBuzzCount() {
            return circleBuzzCount;
        }

        public int getTrendingInCircleCount() {
            return trendingInCircleCount;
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
