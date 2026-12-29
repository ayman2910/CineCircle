package com.cinecircle.service;

import com.cinecircle.model.MediaItem;
import com.cinecircle.model.MediaPlatformSummary;
import com.cinecircle.model.StreamingAvailability;
import com.cinecircle.repository.PlatformRepository;
import com.cinecircle.repository.PlatformRepository.CatalogPlatformRow;
import com.cinecircle.repository.TmdbCatalogRepository;
import com.cinecircle.repository.TmdbCatalogRepository.BatchAvailabilityOutcome;
import com.cinecircle.service.TmdbService.ProviderListing;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Business logic for Feature F2 ("Where to Watch" streaming availability, subscription coverage insights,
 * price comparison, and live TMDB provider synchronization).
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
            "YouTube",
            "Max",
            "Crunchyroll",
            "Hulu",
            "Paramount+",
            "MUBI",
            "ZEE5",
            "SonyLIV",
            "JioCinema"
    );

    public static final List<String> ACCESS_TYPES = List.of(
            "SUBSCRIPTION",
            "RENT",
            "BUY",
            "FREE"
    );

    public static final int PAGE_SIZE = 25;

    public record LanguageOption(String code, String label) {
    }

    public static final List<LanguageOption> LANGUAGE_OPTIONS = List.of(
            new LanguageOption("bn", "Bangla"),
            new LanguageOption("en", "English"),
            new LanguageOption("hi", "Hindi"),
            new LanguageOption("ja", "Japanese"),
            new LanguageOption("ko", "Korean"),
            new LanguageOption("fr", "French"),
            new LanguageOption("es", "Spanish")
    );

    public record CatalogStats(int totalResults, int ownedMatchesCount, int freeToWatchCount) {
    }

    public record PlatformCountOption(String platformName,
                                      int streamableCount,
                                      boolean owned,
                                      BigDecimal startingMonthlyPrice) {
    }

    public record NextPlanRecommendation(String platformName,
                                         int unlockedCount,
                                         BigDecimal startingMonthlyPrice) {
    }

    public record SubscriptionCoverage(
            List<PlatformCountOption> subscriptionOptions,
            List<String> filterPlatforms,
            int coveredStreamableCount,
            int totalStreamableCount,
            int coveragePercent,
            NextPlanRecommendation bestNextPlatform,
            BigDecimal estimatedMonthlySpend
    ) {
    }

    public record CatalogPageResult(
            List<MediaPlatformSummary> items,
            CatalogStats stats,
            int currentPage,
            int totalPages,
            int showingFrom,
            int showingTo,
            boolean hasPrevious,
            boolean hasNext
    ) {
    }

    public record ProviderRefreshOutcome(boolean success, String message) {
    }

    private static final String TMDB_IMAGE_BASE = "https://image.tmdb.org/t/p/w500";
    private static final String TMDB_BACKDROP_BASE = "https://image.tmdb.org/t/p/w1280";
    private static final int MAX_PLATFORM_NAME_LENGTH = 50;
    private static final int NEW_RELEASE_DAYS = 60;

    // shortcut: curated USD entry-tier plan estimates; upgrade to a DB table or regional API if live multi-currency billing is needed.
    private static final Map<String, BigDecimal> PLATFORM_MIN_MONTHLY_PRICE = Map.ofEntries(
            Map.entry("netflix", new BigDecimal("8.99")),
            Map.entry("prime video", new BigDecimal("8.99")),
            Map.entry("chorki", new BigDecimal("1.29")),
            Map.entry("hoichoi", new BigDecimal("1.99")),
            Map.entry("disney+", new BigDecimal("12.49")),
            Map.entry("apple tv+", new BigDecimal("14.99")),
            Map.entry("bongo", new BigDecimal("0.99")),
            Map.entry("youtube", new BigDecimal("8.99")),
            Map.entry("max", new BigDecimal("10.99")),
            Map.entry("crunchyroll", new BigDecimal("9.99")),
            Map.entry("hulu", new BigDecimal("11.99")),
            Map.entry("paramount+", new BigDecimal("8.99")),
            Map.entry("mubi", new BigDecimal("14.99")),
            Map.entry("zee5", new BigDecimal("4.99")),
            Map.entry("sonyliv", new BigDecimal("7.99")),
            Map.entry("jiocinema", new BigDecimal("0.99")),
            Map.entry("peacock", new BigDecimal("8.99"))
    );

    private static final Map<String, String> CANONICAL_PLATFORM_MAP = buildCanonicalPlatformMap();
    private static final Set<String> VALID_ACCESS_TYPES = Set.copyOf(ACCESS_TYPES);

    private final PlatformRepository platformRepository;
    private final TmdbService tmdbService;
    private final TmdbCatalogRepository tmdbCatalogRepository;

    public PlatformService(PlatformRepository platformRepository,
                           TmdbService tmdbService,
                           TmdbCatalogRepository tmdbCatalogRepository) {
        this.platformRepository = platformRepository;
        this.tmdbService = tmdbService;
        this.tmdbCatalogRepository = tmdbCatalogRepository;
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

    public SubscriptionCoverage getSubscriptionCoverage(List<String> userSubscriptions) {
        List<CatalogPlatformRow> rows = platformRepository.findGlobalPlatformCoverage();
        Set<String> ownedLower = toLowerSet(userSubscriptions);

        Map<String, String> displayByLower = new LinkedHashMap<>();
        for (String supported : SUPPORTED_PLATFORMS) {
            displayByLower.put(supported.toLowerCase(Locale.ROOT), supported);
        }

        Map<String, Set<Long>> streamableMediaByPlatformLower = new HashMap<>();
        Set<Long> allStreamableMediaIds = new HashSet<>();
        List<String> extraPlatforms = new ArrayList<>();

        for (CatalogPlatformRow row : rows) {
            String rawPlatform = row.platformName() != null ? row.platformName().trim() : "";
            if (rawPlatform.isEmpty()) {
                continue;
            }
            String lower = rawPlatform.toLowerCase(Locale.ROOT);
            if (!displayByLower.containsKey(lower)) {
                displayByLower.put(lower, rawPlatform);
                extraPlatforms.add(rawPlatform);
            }
            String access = row.accessType() != null ? row.accessType().trim().toUpperCase(Locale.ROOT) : "";
            if ("SUBSCRIPTION".equals(access) || "FREE".equals(access)) {
                allStreamableMediaIds.add(row.mediaId());
                streamableMediaByPlatformLower
                        .computeIfAbsent(lower, ignored -> new HashSet<>())
                        .add(row.mediaId());
            }
        }

        extraPlatforms.sort(String.CASE_INSENSITIVE_ORDER);
        List<String> filterPlatforms = new ArrayList<>(SUPPORTED_PLATFORMS.size() + extraPlatforms.size());
        filterPlatforms.addAll(SUPPORTED_PLATFORMS);
        filterPlatforms.addAll(extraPlatforms);

        Set<Long> coveredMediaIds = new HashSet<>();
        for (String owned : ownedLower) {
            coveredMediaIds.addAll(streamableMediaByPlatformLower.getOrDefault(owned, Set.of()));
        }

        int coveredCount = coveredMediaIds.size();
        int totalStreamable = allStreamableMediaIds.size();
        int coveragePercent = totalStreamable == 0
                ? 0
                : (int) Math.round((coveredCount * 100.0) / totalStreamable);

        List<PlatformCountOption> subscriptionOptions = new ArrayList<>(SUPPORTED_PLATFORMS.size());
        NextPlanRecommendation bestNext = null;
        int bestTotalForPlatform = -1;
        BigDecimal estimatedMonthlySpend = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

        for (String platform : SUPPORTED_PLATFORMS) {
            String lower = platform.toLowerCase(Locale.ROOT);
            Set<Long> platformMediaIds = streamableMediaByPlatformLower.getOrDefault(lower, Set.of());
            boolean isOwned = ownedLower.contains(lower);
            BigDecimal startingPrice = getStartingMonthlyPrice(platform);
            subscriptionOptions.add(new PlatformCountOption(platform, platformMediaIds.size(), isOwned, startingPrice));
            if (isOwned && startingPrice != null) {
                estimatedMonthlySpend = estimatedMonthlySpend.add(startingPrice);
            }

            if (!isOwned && !platformMediaIds.isEmpty()) {
                int unlocked = 0;
                for (Long mediaId : platformMediaIds) {
                    if (!coveredMediaIds.contains(mediaId)) {
                        unlocked++;
                    }
                }
                if (unlocked > 0) {
                    if (bestNext == null
                            || unlocked > bestNext.unlockedCount()
                            || (unlocked == bestNext.unlockedCount() && platformMediaIds.size() > bestTotalForPlatform)) {
                        bestNext = new NextPlanRecommendation(platform, unlocked, startingPrice);
                        bestTotalForPlatform = platformMediaIds.size();
                    }
                }
            }
        }

        return new SubscriptionCoverage(
                subscriptionOptions,
                filterPlatforms,
                coveredCount,
                totalStreamable,
                coveragePercent,
                bestNext,
                estimatedMonthlySpend
        );
    }

    public CatalogPageResult getFilteredCatalogPage(List<String> userSubscriptions,
                                                    String searchQuery,
                                                    String mediaType,
                                                    String platformFilter,
                                                    String accessTypeFilter,
                                                    BigDecimal maxPrice,
                                                    boolean onlyOwned,
                                                    boolean freeOnly,
                                                    String sortBy,
                                                    int page) {
        return getFilteredCatalogPage(
                userSubscriptions,
                searchQuery,
                mediaType,
                null,
                platformFilter,
                accessTypeFilter,
                maxPrice,
                onlyOwned,
                freeOnly,
                sortBy,
                page
        );
    }

    public CatalogPageResult getFilteredCatalogPage(List<String> userSubscriptions,
                                                    String searchQuery,
                                                    String mediaType,
                                                    String languageFilter,
                                                    String platformFilter,
                                                    String accessTypeFilter,
                                                    BigDecimal maxPrice,
                                                    boolean onlyOwned,
                                                    boolean freeOnly,
                                                    String sortBy,
                                                    int page) {
        List<MediaPlatformSummary> allSummaries = platformRepository.findAllMediaWithAvailability(searchQuery, mediaType);
        Set<String> ownedLower = toLowerSet(userSubscriptions);

        String trimmedLanguage = trimToNull(languageFilter);
        String trimmedPlatform = trimToNull(platformFilter);
        String trimmedAccessType = trimToNull(accessTypeFilter);
        boolean filterMaxPrice = maxPrice != null && maxPrice.compareTo(BigDecimal.ZERO) >= 0;

        List<MediaPlatformSummary> filtered = new ArrayList<>();
        for (MediaPlatformSummary summary : allSummaries) {
            enrichSummary(summary, ownedLower);
            if (matchesFilters(summary, trimmedLanguage, trimmedPlatform, trimmedAccessType, maxPrice, filterMaxPrice,
                    onlyOwned, freeOnly)) {
                if (trimmedPlatform != null) {
                    prioritizeFilteredPlatform(summary, trimmedPlatform);
                }
                filtered.add(summary);
            }
        }

        CatalogStats stats = computeCatalogStats(filtered);
        filtered.sort(buildComparator(sortBy));

        int total = filtered.size();
        int totalPages = total == 0 ? 1 : (int) Math.ceil((double) total / PAGE_SIZE);
        int safePage = Math.max(1, Math.min(page, totalPages));
        int startIndex = total == 0 ? 0 : (safePage - 1) * PAGE_SIZE;
        int endIndex = Math.min(startIndex + PAGE_SIZE, total);
        List<MediaPlatformSummary> pageItems = total == 0
                ? List.of()
                : new ArrayList<>(filtered.subList(startIndex, endIndex));

        int showingFrom = total == 0 ? 0 : startIndex + 1;
        int showingTo = total == 0 ? 0 : endIndex;

        return new CatalogPageResult(
                pageItems,
                stats,
                safePage,
                totalPages,
                showingFrom,
                showingTo,
                safePage > 1,
                safePage < totalPages
        );
    }

    public CatalogStats computeCatalogStats(List<MediaPlatformSummary> catalog) {
        if (catalog == null || catalog.isEmpty()) {
            return new CatalogStats(0, 0, 0);
        }
        int ownedMatchesCount = 0;
        int freeToWatchCount = 0;
        for (MediaPlatformSummary summary : catalog) {
            if (summary.isMatchesUserSubscription()) {
                ownedMatchesCount++;
            }
            if (summary.isFreeToWatch()) {
                freeToWatchCount++;
            }
        }
        return new CatalogStats(catalog.size(), ownedMatchesCount, freeToWatchCount);
    }

    public Optional<MediaPlatformSummary> getMediaDetail(Long mediaId,
                                                         Long userId,
                                                         List<String> userSubscriptions) {
        Optional<MediaPlatformSummary> summaryOpt = platformRepository.findMediaWithAvailabilityById(mediaId);
        if (summaryOpt.isEmpty()) {
            return Optional.empty();
        }
        Set<String> ownedLower = toLowerSet(userSubscriptions);
        MediaPlatformSummary summary = summaryOpt.get();
        enrichSummary(summary, ownedLower);
        summary.setInWatchlist(platformRepository.isMediaInActiveWatchlist(userId, mediaId));
        return Optional.of(summary);
    }

    public void upsertAvailability(Long mediaId,
                                   String platformName,
                                   String accessType,
                                   BigDecimal price) {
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

        platformRepository.upsertAvailability(mediaId, canonicalPlatform, normalizedAccess, normalizedPrice);
    }

    public void deleteAvailability(Long availabilityId, Long mediaId) {
        platformRepository.deleteAvailability(availabilityId, mediaId);
    }

    public ProviderRefreshOutcome syncProvidersForMedia(Long mediaId) {
        Optional<MediaPlatformSummary> summaryOpt = platformRepository.findMediaWithAvailabilityById(mediaId);
        if (summaryOpt.isEmpty() || summaryOpt.get().getMedia() == null) {
            return new ProviderRefreshOutcome(false, "Title not found.");
        }
        MediaItem media = summaryOpt.get().getMedia();
        if (media.getTmdbId() == null || media.getTmdbId().isBlank()) {
            return new ProviderRefreshOutcome(false, "Cannot refresh: this title has no TMDB ID.");
        }

        Optional<List<ProviderListing>> fetched =
                tmdbService.fetchWatchProvidersResult(media.getTmdbId(), media.getMediaType());
        if (fetched.isEmpty()) {
            return new ProviderRefreshOutcome(
                    false,
                    "Could not reach TMDB Watch Providers. Check tmdb.api.key and try again."
            );
        }

        BatchAvailabilityOutcome outcome =
                tmdbCatalogRepository.replaceAvailabilityForMediaBatch(Map.of(mediaId, fetched.get()));
        return new ProviderRefreshOutcome(
                true,
                "Refreshed live TMDB Watch Providers (" + outcome.rowsInserted() + " listing(s) saved)."
        );
    }

    public static BigDecimal getStartingMonthlyPrice(String platformName) {
        if (platformName == null || platformName.isBlank()) {
            return null;
        }
        return PLATFORM_MIN_MONTHLY_PRICE.get(platformName.trim().toLowerCase(Locale.ROOT));
    }

    // shortcut: title-search URLs since TMDB omits per-provider deep links; upgrade to Watchmode/Movie of the Night if exact playback URLs are needed.
    public static String buildPlatformWatchUrl(String platformName, MediaItem media) {
        if (platformName == null || platformName.isBlank() || media == null
                || media.getTitle() == null || media.getTitle().isBlank()) {
            return null;
        }
        String rawTitle = media.getTitle().trim();
        String q = URLEncoder.encode(rawTitle, StandardCharsets.UTF_8);
        String key = platformName.trim().toLowerCase(Locale.ROOT);
        return switch (key) {
            case "netflix" -> "https://www.netflix.com/search?q=" + q;
            case "prime video" -> "https://www.primevideo.com/search/ref=atv_nb_sr?phrase=" + q;
            case "chorki" -> "https://www.chorki.com/search?q=" + q;
            case "hoichoi" -> "https://www.hoichoi.tv/search?q=" + q;
            case "disney+" -> "https://www.disneyplus.com/search?q=" + q;
            case "apple tv+" -> "https://tv.apple.com/search?term=" + q;
            case "bongo" -> "https://bongobd.com/search?q=" + q;
            case "youtube" -> "https://www.youtube.com/results?search_query=" + encodeYoutubeQuery(media);
            case "max" -> "https://play.max.com/search?q=" + q;
            case "crunchyroll" -> "https://www.crunchyroll.com/search?q=" + q;
            case "hulu" -> "https://www.hulu.com/search?q=" + q;
            case "paramount+" -> "https://www.paramountplus.com/search/?q=" + q;
            case "mubi" -> "https://mubi.com/en/search/films?query=" + q;
            case "zee5" -> "https://www.zee5.com/search?q=" + q;
            case "sonyliv" -> "https://www.sonyliv.com/search?q=" + q;
            case "jiocinema" -> "https://www.jiocinema.com/search?q=" + q;
            case "google play", "google play movies" -> "https://play.google.com/store/search?q=" + q + "&c=movies";
            case "peacock" -> "https://www.peacocktv.com/search?q=" + q;
            case "tubi", "tubi tv" -> "https://tubitv.com/search/" + q.replace("+", "%20");
            case "pluto tv" -> "https://pluto.tv/search?q=" + q;
            case "kanopy" -> "https://www.kanopy.com/en/search?q=" + q;
            case "vudu", "fandango at home" -> "https://www.vudu.com/content/movies/search?searchString=" + q;
            case "rakuten tv" -> "https://www.rakuten.tv/search?q=" + q;
            case "microsoft store" -> "https://www.microsoft.com/en-us/search/shop/movies?q=" + q;
            default -> "https://www.google.com/search?q="
                    + URLEncoder.encode("watch " + rawTitle + " on " + platformName.trim(), StandardCharsets.UTF_8);
        };
    }

    public static String buildTmdbWatchUrl(MediaItem media) {
        if (media == null || media.getTmdbId() == null || media.getTmdbId().isBlank()) {
            return null;
        }
        String cleanId = media.getTmdbId().trim();
        if (cleanId.startsWith("tv-")) {
            cleanId = cleanId.substring(3);
        } else if (cleanId.startsWith("movie-")) {
            cleanId = cleanId.substring(6);
        }
        if (!cleanId.matches("\\d+")) {
            return null;
        }
        String segment = isSeriesTypeStatic(media.getMediaType()) ? "tv" : "movie";
        return "https://www.themoviedb.org/" + segment + "/" + cleanId + "/watch";
    }

    public static String buildTrailerUrl(String trailerKey) {
        if (trailerKey == null || trailerKey.isBlank()) {
            return null;
        }
        return "https://www.youtube.com/watch?v=" + URLEncoder.encode(trailerKey.trim(), StandardCharsets.UTF_8);
    }

    public static String formatLanguageLabel(String isoCode) {
        if (isoCode == null || isoCode.isBlank()) {
            return null;
        }
        return switch (isoCode.trim().toLowerCase(Locale.ROOT)) {
            case "bn" -> "Bangla";
            case "en" -> "English";
            case "hi" -> "Hindi";
            case "ja" -> "Japanese";
            case "ko" -> "Korean";
            case "fr" -> "French";
            case "es" -> "Spanish";
            case "fa" -> "Persian";
            case "ta" -> "Tamil";
            case "te" -> "Telugu";
            case "zh" -> "Chinese";
            default -> isoCode.trim().toUpperCase(Locale.ROOT);
        };
    }

    private void enrichSummary(MediaPlatformSummary summary, Set<String> ownedLower) {
        MediaItem media = summary.getMedia();
        summary.setResolvedPosterUrl(media != null ? resolveImageUrl(media.getPosterPath(), TMDB_IMAGE_BASE) : null);
        summary.setResolvedBackdropUrl(media != null ? resolveImageUrl(media.getBackdropPath(), TMDB_BACKDROP_BASE) : null);
        summary.setSeries(media != null && isSeriesType(media.getMediaType()));
        summary.setVibeTagList(media != null ? parseVibeTags(media.getVibeTags()) : List.of());
        summary.setTrailerUrl(media != null ? buildTrailerUrl(media.getTrailerKey()) : null);
        summary.setTmdbWatchUrl(buildTmdbWatchUrl(media));
        summary.setLanguageLabel(media != null ? formatLanguageLabel(media.getOriginalLanguage()) : null);
        summary.setNewRelease(media != null && media.getReleaseDate() != null
                && !media.getReleaseDate().isBefore(LocalDate.now().minusDays(NEW_RELEASE_DAYS)));
        summary.setFormattedTmdbRating(media != null && media.getTmdbRating() != null && media.getTmdbRating() > 0.0
                ? String.format(Locale.US, "%.1f", media.getTmdbRating())
                : null);

        List<StreamingAvailability> dedupedAvailabilities = deduplicateAvailabilities(summary.getAvailabilities());
        summary.setAvailabilities(dedupedAvailabilities);

        boolean matchesUserSubscription = false;
        boolean freeToWatch = false;
        BigDecimal cheapestPaidPrice = null;
        String cheapestPaidPlatform = null;

        for (StreamingAvailability sa : dedupedAvailabilities) {
            String platform = sa.getPlatformName();
            boolean owned = platform != null && !platform.isBlank()
                    && ownedLower.contains(platform.trim().toLowerCase(Locale.ROOT));
            sa.setOwnedByUser(owned);
            sa.setWatchUrl(buildPlatformWatchUrl(platform, media));

            String access = normalizeAccessType(sa.getAccessType());
            if ("SUBSCRIPTION".equals(access)) {
                sa.setPlanStartingPrice(getStartingMonthlyPrice(platform));
            }
            if ("FREE".equals(access)) {
                freeToWatch = true;
            }
            if (owned && ("SUBSCRIPTION".equals(access) || "FREE".equals(access))) {
                matchesUserSubscription = true;
            }
            if (("RENT".equals(access) || "BUY".equals(access)) && sa.getPrice() != null) {
                if (cheapestPaidPrice == null || sa.getPrice().compareTo(cheapestPaidPrice) < 0) {
                    cheapestPaidPrice = sa.getPrice();
                    cheapestPaidPlatform = platform;
                }
            }
        }

        dedupedAvailabilities.sort(buildAvailabilityComparator());

        String bestOwnedPlatform = null;
        String bestFreePlatform = null;
        String bestSubPlatform = null;
        String bestPaidPlatform = null;
        for (StreamingAvailability sa : dedupedAvailabilities) {
            String platform = sa.getPlatformName();
            String access = normalizeAccessType(sa.getAccessType());
            if (sa.isOwnedByUser() && ("SUBSCRIPTION".equals(access) || "FREE".equals(access))
                    && bestOwnedPlatform == null) {
                bestOwnedPlatform = platform;
            }
            if ("FREE".equals(access) && bestFreePlatform == null) {
                bestFreePlatform = platform;
            }
            if ("SUBSCRIPTION".equals(access) && bestSubPlatform == null) {
                bestSubPlatform = platform;
            }
            if (("RENT".equals(access) || "BUY".equals(access)) && bestPaidPlatform == null) {
                bestPaidPlatform = platform;
            }
        }

        String bestWayTone;
        String bestWayLabel;
        if (matchesUserSubscription && bestOwnedPlatform != null) {
            bestWayTone = "OWNED";
            bestWayLabel = "Included on " + bestOwnedPlatform;
        } else if (freeToWatch && bestFreePlatform != null) {
            bestWayTone = "FREE";
            bestWayLabel = "Free on " + bestFreePlatform;
        } else if (cheapestPaidPrice != null) {
            bestWayTone = "PAID";
            String paidPlatformLabel = cheapestPaidPlatform != null ? cheapestPaidPlatform : bestPaidPlatform;
            bestWayLabel = paidPlatformLabel != null
                    ? "From $" + formatPrice(cheapestPaidPrice) + " (" + paidPlatformLabel + ")"
                    : "From $" + formatPrice(cheapestPaidPrice);
        } else if (bestPaidPlatform != null) {
            bestWayTone = "PAID";
            bestWayLabel = "Rent / Buy on " + bestPaidPlatform;
        } else if (bestSubPlatform != null) {
            bestWayTone = "SUB";
            BigDecimal subStart = getStartingMonthlyPrice(bestSubPlatform);
            bestWayLabel = subStart != null
                    ? "Stream on " + bestSubPlatform + " (from $" + formatPrice(subStart) + "/mo)"
                    : "Stream on " + bestSubPlatform;
        } else {
            bestWayTone = "MUTED";
            bestWayLabel = "Not listed yet";
        }

        summary.setMatchesUserSubscription(matchesUserSubscription);
        summary.setFreeToWatch(freeToWatch);
        summary.setCheapestPaidPrice(cheapestPaidPrice);
        summary.setBestWayTone(bestWayTone);
        summary.setBestWayLabel(bestWayLabel);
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
            String trimmedPlatform = sa.getPlatformName() != null ? sa.getPlatformName().trim() : "";
            String normalizedAccess = normalizeAccessType(sa.getAccessType());
            if (trimmedPlatform.isEmpty() || normalizedAccess.isEmpty()) {
                continue;
            }
            String canonicalPlatform = CANONICAL_PLATFORM_MAP.getOrDefault(
                    trimmedPlatform.toLowerCase(Locale.ROOT),
                    trimmedPlatform
            );
            StreamingAvailability normalized = new StreamingAvailability(
                    sa.getId(),
                    sa.getMediaId(),
                    canonicalPlatform,
                    normalizedAccess,
                    sa.getPrice()
            );
            normalized.setOwnedByUser(sa.isOwnedByUser());

            String key = canonicalPlatform.toLowerCase(Locale.ROOT) + "|" + normalizedAccess;
            StreamingAvailability existing = byKey.get(key);
            if (existing == null || isBetterDuplicate(normalized, existing)) {
                byKey.put(key, normalized);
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
        if (candidatePrice == null && existingPrice != null) {
            return false;
        }
        if (candidatePrice != null) {
            int cmp = candidatePrice.compareTo(existingPrice);
            if (cmp != 0) {
                return cmp < 0;
            }
        }
        Long candidateId = candidate.getId();
        Long existingId = existing.getId();
        return candidateId != null && (existingId == null || candidateId < existingId);
    }

    private void prioritizeFilteredPlatform(MediaPlatformSummary summary, String trimmedPlatform) {
        List<StreamingAvailability> current = summary.getAvailabilities();
        if (current == null || current.size() <= 1) {
            return;
        }
        List<StreamingAvailability> matching = new ArrayList<>();
        List<StreamingAvailability> others = new ArrayList<>();
        for (StreamingAvailability sa : current) {
            if (sa.getPlatformName() != null && sa.getPlatformName().trim().equalsIgnoreCase(trimmedPlatform)) {
                matching.add(sa);
            } else {
                others.add(sa);
            }
        }
        if (!matching.isEmpty()) {
            matching.addAll(others);
            summary.setAvailabilities(matching);
        }
    }

    private Comparator<StreamingAvailability> buildAvailabilityComparator() {
        return Comparator.comparingInt(this::availabilityRank)
                .thenComparing(
                        StreamingAvailability::getPrice,
                        Comparator.nullsLast(Comparator.naturalOrder())
                )
                .thenComparing(
                        sa -> sa.getPlatformName() != null ? sa.getPlatformName() : "",
                        String.CASE_INSENSITIVE_ORDER
                );
    }

    private int availabilityRank(StreamingAvailability sa) {
        String access = normalizeAccessType(sa.getAccessType());
        if (sa.isOwnedByUser()) {
            if ("SUBSCRIPTION".equals(access)) {
                return 0;
            }
            if ("FREE".equals(access)) {
                return 1;
            }
        }
        return switch (access) {
            case "FREE" -> 2;
            case "SUBSCRIPTION" -> 3;
            case "RENT" -> 4;
            case "BUY" -> 5;
            default -> 6;
        };
    }

    private boolean matchesFilters(MediaPlatformSummary summary,
                                   String languageFilter,
                                   String platformFilter,
                                   String accessTypeFilter,
                                   BigDecimal maxPrice,
                                   boolean filterMaxPrice,
                                   boolean onlyOwned,
                                   boolean freeOnly) {
        if (onlyOwned && !summary.isMatchesUserSubscription()) {
            return false;
        }
        if (freeOnly && !summary.isFreeToWatch()) {
            return false;
        }
        if (languageFilter != null) {
            String mediaLang = summary.getMedia() != null ? summary.getMedia().getOriginalLanguage() : null;
            if (mediaLang == null || !mediaLang.trim().equalsIgnoreCase(languageFilter)) {
                return false;
            }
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
            case "most_platforms" -> Comparator.comparingInt(MediaPlatformSummary::getPlatformCount)
                    .reversed()
                    .thenComparing(MediaPlatformSummary::isMatchesUserSubscription, Comparator.reverseOrder())
                    .thenComparing(titleOrder);
            case "tmdb_rating" -> Comparator.comparing(
                    (MediaPlatformSummary summary) -> {
                        Double rating = summary.getMedia() != null ? summary.getMedia().getTmdbRating() : null;
                        return (rating != null && rating > 0.0) ? rating : null;
                    },
                    Comparator.nullsLast(Comparator.reverseOrder())
            ).thenComparing(
                    (MediaPlatformSummary summary) -> summary.getMedia() != null
                            ? summary.getMedia().getTmdbVoteCount()
                            : null,
                    Comparator.nullsLast(Comparator.reverseOrder())
            ).thenComparing(titleOrder);
            case "newest" -> Comparator.comparing(
                    (MediaPlatformSummary summary) -> effectiveReleaseDate(summary.getMedia()),
                    Comparator.nullsLast(Comparator.reverseOrder())
            ).thenComparing(titleOrder);
            case "owned_first" -> Comparator.comparing(
                    MediaPlatformSummary::isMatchesUserSubscription,
                    Comparator.reverseOrder()
            ).thenComparing(
                    MediaPlatformSummary::isFreeToWatch,
                    Comparator.reverseOrder()
            ).thenComparing(
                    summary -> summary.getAvailabilities() != null && !summary.getAvailabilities().isEmpty(),
                    Comparator.reverseOrder()
            ).thenComparing(titleOrder);
            default -> titleOrder;
        };
    }

    private LocalDate effectiveReleaseDate(MediaItem media) {
        if (media == null) {
            return null;
        }
        if (media.getReleaseDate() != null) {
            return media.getReleaseDate();
        }
        return media.getReleaseYear() != null ? LocalDate.of(media.getReleaseYear(), 1, 1) : null;
    }

    private static String encodeYoutubeQuery(MediaItem media) {
        StringBuilder sb = new StringBuilder(media.getTitle().trim());
        if (media.getReleaseYear() != null) {
            sb.append(' ').append(media.getReleaseYear());
        }
        sb.append(isSeriesTypeStatic(media.getMediaType()) ? " series" : " movie");
        return URLEncoder.encode(sb.toString(), StandardCharsets.UTF_8);
    }

    private boolean isSeriesType(String mediaType) {
        return isSeriesTypeStatic(mediaType);
    }

    private static boolean isSeriesTypeStatic(String mediaType) {
        if (mediaType == null || mediaType.isBlank()) {
            return false;
        }
        String normalized = mediaType.trim().toUpperCase(Locale.ROOT);
        return "SERIES".equals(normalized) || "TV".equals(normalized);
    }

    private List<String> parseVibeTags(String rawVibeTags) {
        if (rawVibeTags == null || rawVibeTags.isBlank()) {
            return List.of();
        }
        String[] parts = rawVibeTags.split(",");
        Map<String, String> uniqueByLower = new LinkedHashMap<>();
        for (String part : parts) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) {
                uniqueByLower.putIfAbsent(trimmed.toLowerCase(Locale.ROOT), trimmed);
            }
        }
        return new ArrayList<>(uniqueByLower.values());
    }

    private String normalizeAccessType(String accessType) {
        return accessType != null ? accessType.trim().toUpperCase(Locale.ROOT) : "";
    }

    private String formatPrice(BigDecimal price) {
        return price.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    private String resolveImageUrl(String path, String baseUrl) {
        if (path == null || path.isBlank()) {
            return null;
        }
        String trimmed = path.trim();
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            return trimmed;
        }
        if (trimmed.startsWith("/")) {
            return baseUrl + trimmed;
        }
        return baseUrl + "/" + trimmed;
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
