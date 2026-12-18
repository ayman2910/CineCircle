package com.cinecircle.service;

import com.cinecircle.model.MediaItem;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import java.math.BigDecimal;
import java.net.URI;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

@Service
public class TmdbService {

    private static final Logger log = LoggerFactory.getLogger(TmdbService.class);
    private static final ParameterizedTypeReference<Map<String, Object>> MAP_TYPE =
            new ParameterizedTypeReference<>() {};

    @Value("${tmdb.api.key}")
    private String apiKey;

    @Value("${tmdb.api.base-url}")
    private String baseUrl;

    @Value("${tmdb.image.base-url}")
    private String imageBaseUrl;

    private static final Pattern API_KEY_PATTERN = Pattern.compile("(api_key=)[^&\\s\"']+");
    private static final int CONNECT_TIMEOUT_MS = 5_000;
    private static final int READ_TIMEOUT_MS = 10_000;

    public static final int DEFAULT_BULK_TARGET = 350;
    public static final int MAX_BULK_TARGET = 500;
    public static final int BULK_REQUEST_DELAY_MS = 35;
    private static final long DEFAULT_RATE_LIMIT_BACKOFF_MS = 1_000L;
    private static final long MAX_RATE_LIMIT_BACKOFF_MS = 10_000L;
    private static final int MAX_CURATED_PAGES = 6;
    private static final int MAX_NON_CANONICAL_PER_BUCKET = 3;
    private static final List<String> WATCH_PROVIDER_REGIONS = List.of("BD", "IN", "US");
    private static final BigDecimal ZERO_PRICE = new BigDecimal("0.00");

    public record ProviderListing(String platformName, String accessType, BigDecimal price) {}

    public record ImportedMediaBundle(MediaItem item, List<ProviderListing> providers) {}

    public record BulkFetchSummary(
            List<ImportedMediaBundle> imported,
            int skippedAlreadyCached,
            int pagesScanned,
            int failedFetches,
            int providersFetchedCount
    ) {}

    private record FeedSpec(
            String label,
            String pathSegmentA,
            String pathSegmentB,
            String mediaSegment,
            String mediaType,
            int minVoteCount,
            Map<String, String> queryParams
    ) {}

    private record CandidateStub(String mediaSegment, String mediaType, String rawId, String dbTmdbId) {}

    private final RestClient restClient = RestClient.builder()
            .requestFactory(createRequestFactory())
            .build();

    public Map<String, Object> searchMovies(String query) {
        if (!hasValidConfig() || query == null || query.isBlank()) {
            return Map.of();
        }
        URI uri = UriComponentsBuilder.fromUriString(normalizedBaseUrl())
                .pathSegment("search", "movie")
                .queryParam("api_key", "{apiKey}")
                .queryParam("query", "{query}")
                .encode()
                .buildAndExpand(Map.of("apiKey", apiKey.trim(), "query", query.trim()))
                .toUri();
        return getJsonMap(uri, "search/movie");
    }

    /**
     * Fetches the TMDB {@code poster_path} (e.g. {@code /abc123.jpg}) for a media item.
     * Tries {@code /movie/{tmdbId}} or {@code /tv/{tmdbId}} first, then falls back to title search.
     */
    public String fetchPosterPath(MediaItem item) {
        if (item == null || !hasValidConfig()) {
            return null;
        }
        String mediaSegment = isTvSeries(item) ? "tv" : "movie";

        String byId = fetchPosterById(mediaSegment, item.getTmdbId());
        if (byId != null) {
            return byId;
        }
        return fetchPosterByTitleSearch(mediaSegment, item.getTitle());
    }

    public String getFullPosterUrl(String posterPath) {
        if (posterPath == null || posterPath.isBlank()) {
            return "https://via.placeholder.com/500x750?text=No+Poster";
        }
        String trimmed = posterPath.trim();
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            return trimmed;
        }
        String normalizedImageBase = (imageBaseUrl != null && imageBaseUrl.endsWith("/"))
                ? imageBaseUrl.substring(0, imageBaseUrl.length() - 1)
                : imageBaseUrl;
        return normalizedImageBase + (trimmed.startsWith("/") ? trimmed : "/" + trimmed);
    }

    /**
     * Searches TMDB v3 ({@code /search/movie}, {@code /search/tv}, or {@code /search/multi})
     * and returns up to 16 lightweight {@link MediaItem} results.
     */
    public List<MediaItem> searchTmdb(String query, String type) {
        if (!hasValidConfig() || query == null || query.isBlank()) {
            return List.of();
        }
        String normalizedType = type == null ? "ALL" : type.trim().toUpperCase(Locale.ROOT);
        String searchSegment;
        if ("MOVIE".equals(normalizedType)) {
            searchSegment = "movie";
        } else if ("TV".equals(normalizedType) || "SERIES".equals(normalizedType)) {
            searchSegment = "tv";
        } else {
            searchSegment = "multi";
        }

        try {
            URI uri = UriComponentsBuilder.fromUriString(normalizedBaseUrl())
                    .pathSegment("search", searchSegment)
                    .queryParam("api_key", "{apiKey}")
                    .queryParam("query", "{query}")
                    .encode()
                    .buildAndExpand(Map.of("apiKey", apiKey.trim(), "query", query.trim()))
                    .toUri();

            Map<String, Object> response = getJsonMap(uri, "search/" + searchSegment);
            Object resultsObj = response.get("results");
            if (!(resultsObj instanceof List<?> results)) {
                return List.of();
            }

            List<MediaItem> items = new ArrayList<>();
            for (Object entry : results) {
                if (items.size() >= 16) {
                    break;
                }
                if (!(entry instanceof Map<?, ?> resultMap)) {
                    continue;
                }
                MediaItem item = mapSearchResult(resultMap, searchSegment);
                if (item != null) {
                    items.add(item);
                }
            }
            return items;
        } catch (Exception ex) {
            log.warn("TMDB live search failed for type={}, query='{}': {}", searchSegment, query, safeMessage(ex));
            return List.of();
        }
    }

    /**
     * Fetches full metadata for a single movie or TV show from {@code /movie/{id}} or {@code /tv/{id}},
     * appending {@code watch/providers} in the same TMDB HTTP request.
     */
    public Optional<MediaItem> fetchFullMediaDetails(String tmdbId, String mediaType) {
        return fetchFullMediaDetailsWithProviders(tmdbId, mediaType)
                .map(ImportedMediaBundle::item);
    }

    /**
     * Fetches full metadata plus normalized regional Watch Providers ({@code BD -> IN -> US})
     * for a single movie or TV show in one TMDB v3 HTTP call.
     */
    public Optional<ImportedMediaBundle> fetchFullMediaDetailsWithProviders(String tmdbId, String mediaType) {
        if (tmdbId == null || tmdbId.isBlank()) {
            return Optional.empty();
        }
        return fetchFullMediaDetailsWithProviders(tmdbId, mediaType, truncate(tmdbId.trim(), 50));
    }

    /**
     * Fetches full metadata plus Watch Providers while storing the resulting {@link MediaItem}
     * under an explicit collision-safe {@code storageTmdbId} (e.g., {@code tv-550}).
     */
    public Optional<ImportedMediaBundle> fetchFullMediaDetailsWithProviders(String rawOrPrefixedTmdbId,
                                                                            String mediaType,
                                                                            String storageTmdbId) {
        if (!hasValidConfig() || rawOrPrefixedTmdbId == null || rawOrPrefixedTmdbId.isBlank()
                || storageTmdbId == null || storageTmdbId.isBlank()) {
            return Optional.empty();
        }
        boolean isTv = isTvTypeString(mediaType);
        String mediaSegment = isTv ? "tv" : "movie";
        String dbMediaType = isTv ? "SERIES" : "MOVIE";
        String cleanId = stripKnownPrefix(rawOrPrefixedTmdbId.trim());
        if (cleanId.isEmpty()) {
            return Optional.empty();
        }
        return fetchAndMapDetailWithProviders(mediaSegment, cleanId, truncate(storageTmdbId.trim(), 50), dbMediaType);
    }

    /**
     * Fetches live TMDB Watch Providers for an existing cached title, distinguishing a failed TMDB request
     * ({@link Optional#empty()}) from a title that genuinely has no provider listings ({@code Optional.of(List.of())}).
     */
    public Optional<List<ProviderListing>> fetchWatchProvidersResult(String tmdbId, String mediaType) {
        if (!hasValidConfig() || tmdbId == null || tmdbId.isBlank()) {
            return Optional.empty();
        }
        boolean isTv = isTvTypeString(mediaType);
        String mediaSegment = isTv ? "tv" : "movie";
        String cleanId = stripKnownPrefix(tmdbId.trim());
        if (cleanId.isEmpty()) {
            return Optional.empty();
        }
        URI uri = UriComponentsBuilder.fromUriString(normalizedBaseUrl())
                .pathSegment(mediaSegment, cleanId, "watch", "providers")
                .queryParam("api_key", "{apiKey}")
                .encode()
                .buildAndExpand(Map.of("apiKey", apiKey.trim()))
                .toUri();
        Optional<Map<String, Object>> response = getJsonMapStrict(uri, mediaSegment + "/" + cleanId + "/watch/providers");
        if (response.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(extractWatchProvidersFromResults(response.get().get("results")));
    }

    /**
     * Convenience wrapper returning extracted TMDB Watch Providers for {@code tmdbId} (or empty list on lookup failure).
     */
    public List<ProviderListing> fetchWatchProviders(String tmdbId, String mediaType) {
        return fetchWatchProvidersResult(tmdbId, mediaType).orElse(List.of());
    }

    /**
     * Checks whether a TMDB numeric/prefixed ID for {@code mediaType} is already represented in the local catalog.
     */
    public boolean isAlreadyImported(String rawId,
                                     String mediaType,
                                     Map<String, String> existingMediaTypeByTmdbId) {
        if (rawId == null || rawId.isBlank() || existingMediaTypeByTmdbId == null || existingMediaTypeByTmdbId.isEmpty()) {
            return false;
        }
        String trimmed = truncate(rawId.trim(), 50);
        String targetDbType = isTvTypeString(mediaType) ? "SERIES" : "MOVIE";
        String mediaSegment = "SERIES".equals(targetDbType) ? "tv" : "movie";
        String cleanId = stripKnownPrefix(trimmed);

        if (sameMediaFamily(existingMediaTypeByTmdbId.get(trimmed), targetDbType)) {
            return true;
        }
        if (sameMediaFamily(existingMediaTypeByTmdbId.get(truncate(cleanId, 50)), targetDbType)) {
            return true;
        }
        String prefixed = truncate(mediaSegment + "-" + cleanId, 50);
        return sameMediaFamily(existingMediaTypeByTmdbId.get(prefixed), targetDbType);
    }

    /**
     * Resolves a collision-safe {@code media_items.tmdb_id} value, keeping raw numeric IDs when uncontested
     * and prefixing {@code movie-} / {@code tv-} when the opposite media type already claims that numeric ID.
     */
    public String resolveDbTmdbIdForStorage(String rawId,
                                            String mediaType,
                                            Map<String, String> existingMediaTypeByTmdbId) {
        String cleanId = stripKnownPrefix(rawId == null ? "" : rawId.trim());
        String candidate = truncate(cleanId, 50);
        if (existingMediaTypeByTmdbId == null || existingMediaTypeByTmdbId.isEmpty()) {
            return candidate;
        }
        String targetDbType = isTvTypeString(mediaType) ? "SERIES" : "MOVIE";
        String mediaSegment = "SERIES".equals(targetDbType) ? "tv" : "movie";
        String existingType = existingMediaTypeByTmdbId.get(candidate);
        if (existingType == null || sameMediaFamily(existingType, targetDbType)) {
            return candidate;
        }
        return truncate(mediaSegment + "-" + cleanId, 50);
    }

    /**
     * Curates 300-500 diverse popular, top-rated, regional, anime, thriller, comedy, family, and drama titles
     * in round-robin order across TMDB feeds, skipping already-cached titles before calling detail endpoints
     * and fetching Watch Providers via {@code append_to_response=watch/providers}.
     */
    public BulkFetchSummary fetchCuratedCatalog(int targetCount, Map<String, String> existingMediaTypeByTmdbId) {
        if (!hasValidConfig()) {
            return new BulkFetchSummary(List.of(), 0, 0, 0, 0);
        }
        int safeTarget = Math.max(10, Math.min(MAX_BULK_TARGET, targetCount));
        Map<String, String> seenTypeByTmdbId = existingMediaTypeByTmdbId != null
                ? new HashMap<>(existingMediaTypeByTmdbId)
                : new HashMap<>();

        List<FeedSpec> feeds = buildCuratedFeeds();
        List<ImportedMediaBundle> bundles = new ArrayList<>();
        int skippedAlreadyCached = 0;
        int pagesScanned = 0;
        int failedFetches = 0;
        int providersFetchedCount = 0;

        for (int page = 1; page <= MAX_CURATED_PAGES && bundles.size() < safeTarget; page++) {
            for (FeedSpec feed : feeds) {
                if (bundles.size() >= safeTarget) {
                    break;
                }
                URI listUri = buildFeedUri(feed, page);
                pauseQuietly(BULK_REQUEST_DELAY_MS);
                pagesScanned++;

                Optional<Map<String, Object>> listResponseOpt = getJsonMapStrict(listUri, feed.label() + " page=" + page);
                if (listResponseOpt.isEmpty()) {
                    failedFetches++;
                    continue;
                }
                Object resultsObj = listResponseOpt.get().get("results");
                if (!(resultsObj instanceof List<?> results) || results.isEmpty()) {
                    continue;
                }

                List<CandidateStub> pageCandidates = new ArrayList<>();
                for (Object entry : results) {
                    if (!(entry instanceof Map<?, ?> summary)) {
                        continue;
                    }
                    if (!passesCuratedQualityGate(summary, feed.minVoteCount())) {
                        continue;
                    }
                    String rawId = extractIdString(summary.get("id"));
                    if (rawId == null || rawId.isBlank()) {
                        continue;
                    }
                    if (isAlreadyImported(rawId, feed.mediaType(), seenTypeByTmdbId)) {
                        skippedAlreadyCached++;
                        continue;
                    }
                    String dbTmdbId = resolveDbTmdbIdForStorage(rawId, feed.mediaType(), seenTypeByTmdbId);
                    seenTypeByTmdbId.put(dbTmdbId, feed.mediaType());
                    pageCandidates.add(new CandidateStub(feed.mediaSegment(), feed.mediaType(), rawId, dbTmdbId));
                }

                for (CandidateStub candidate : pageCandidates) {
                    if (bundles.size() >= safeTarget) {
                        break;
                    }
                    pauseQuietly(BULK_REQUEST_DELAY_MS);
                    Optional<ImportedMediaBundle> bundleOpt = fetchAndMapDetailWithProviders(
                            candidate.mediaSegment(),
                            candidate.rawId(),
                            candidate.dbTmdbId(),
                            candidate.mediaType()
                    );
                    if (bundleOpt.isPresent()) {
                        ImportedMediaBundle bundle = bundleOpt.get();
                        bundles.add(bundle);
                        if (!bundle.providers().isEmpty()) {
                            providersFetchedCount++;
                        }
                    } else {
                        failedFetches++;
                    }
                }
            }
        }

        return new BulkFetchSummary(bundles, skippedAlreadyCached, pagesScanned, failedFetches, providersFetchedCount);
    }

    /**
     * Fetches popular Movies and TV Series from TMDB v3 across {@code 1..3} pages
     * and hydrates each entry from its detail endpoint.
     */
    public List<MediaItem> fetchPopularCatalog(int pages) {
        if (!hasValidConfig()) {
            return List.of();
        }
        int safePages = Math.max(1, Math.min(3, pages));
        List<MediaItem> catalog = new ArrayList<>();
        Set<String> seenTmdbIds = new LinkedHashSet<>();

        for (int page = 1; page <= safePages; page++) {
            collectPopularPage("movie", "MOVIE", page, catalog, seenTmdbIds);
            collectPopularPage("tv", "SERIES", page, catalog, seenTmdbIds);
        }
        return catalog;
    }

    private void collectPopularPage(String mediaSegment,
                                    String mediaType,
                                    int page,
                                    List<MediaItem> catalog,
                                    Set<String> seenTmdbIds) {
        URI listUri = UriComponentsBuilder.fromUriString(normalizedBaseUrl())
                .pathSegment(mediaSegment, "popular")
                .queryParam("api_key", "{apiKey}")
                .queryParam("page", "{page}")
                .encode()
                .buildAndExpand(Map.of("apiKey", apiKey.trim(), "page", page))
                .toUri();

        Map<String, Object> listResponse = getJsonMap(listUri, mediaSegment + "/popular?page=" + page);
        Object resultsObj = listResponse.get("results");
        if (!(resultsObj instanceof List<?> results)) {
            return;
        }

        for (Object entry : results) {
            if (!(entry instanceof Map<?, ?> summary)) {
                continue;
            }
            String rawId = extractIdString(summary.get("id"));
            if (rawId == null || rawId.isBlank()) {
                continue;
            }
            String dbTmdbId = resolveDbTmdbId(rawId, mediaSegment, seenTmdbIds);
            if (!seenTmdbIds.add(dbTmdbId)) {
                continue;
            }

            fetchAndMapDetailWithProviders(mediaSegment, rawId, dbTmdbId, mediaType)
                    .map(ImportedMediaBundle::item)
                    .ifPresent(catalog::add);
        }
    }

    private Optional<ImportedMediaBundle> fetchAndMapDetailWithProviders(String mediaSegment,
                                                                       String rawTmdbId,
                                                                       String dbTmdbId,
                                                                       String dbMediaType) {
        try {
            String appendValue = "tv".equals(mediaSegment)
                    ? "watch/providers,credits,content_ratings,keywords,videos"
                    : "watch/providers,credits,release_dates,keywords,videos";
            URI detailUri = UriComponentsBuilder.fromUriString(normalizedBaseUrl())
                    .pathSegment(mediaSegment, rawTmdbId)
                    .queryParam("api_key", "{apiKey}")
                    .queryParam("append_to_response", appendValue)
                    .encode()
                    .buildAndExpand(Map.of("apiKey", apiKey.trim()))
                    .toUri();
            Optional<Map<String, Object>> detailOpt = getJsonMapStrict(detailUri, mediaSegment + "/" + rawTmdbId);
            if (detailOpt.isEmpty() || detailOpt.get().isEmpty()) {
                return Optional.empty();
            }
            Map<String, Object> detail = detailOpt.get();
            MediaItem item = mapDetailToMediaItem(detail, dbTmdbId, dbMediaType);
            if (item == null) {
                return Optional.empty();
            }
            List<ProviderListing> providers = extractWatchProvidersFromWrapper(detail.get("watch/providers"));
            return Optional.of(new ImportedMediaBundle(item, providers));
        } catch (Exception ex) {
            log.warn("Failed to map TMDB {} id={}: {}", mediaSegment, rawTmdbId, safeMessage(ex));
            return Optional.empty();
        }
    }

    private List<FeedSpec> buildCuratedFeeds() {
        return List.of(
                new FeedSpec("movie/popular", "movie", "popular", "movie", "MOVIE", 200, Map.of()),
                new FeedSpec("tv/popular", "tv", "popular", "tv", "SERIES", 100, Map.of()),
                new FeedSpec("movie/top_rated", "movie", "top_rated", "movie", "MOVIE", 300, Map.of()),
                new FeedSpec("tv/top_rated", "tv", "top_rated", "tv", "SERIES", 150, Map.of()),
                new FeedSpec("discover/movie (Bangladesh)", "discover", "movie", "movie", "MOVIE", 3,
                        Map.of("with_origin_country", "BD", "sort_by", "popularity.desc")),
                new FeedSpec("discover/movie (BD/IN)", "discover", "movie", "movie", "MOVIE", 30,
                        Map.of("with_origin_country", "IN|BD", "sort_by", "popularity.desc")),
                new FeedSpec("discover/tv (Anime)", "discover", "tv", "tv", "SERIES", 80,
                        Map.of("with_genres", "16", "with_origin_country", "JP", "sort_by", "popularity.desc")),
                new FeedSpec("discover/movie (Thriller)", "discover", "movie", "movie", "MOVIE", 150,
                        Map.of("with_genres", "53|9648", "sort_by", "vote_count.desc")),
                new FeedSpec("discover/movie (Comedy/Romance)", "discover", "movie", "movie", "MOVIE", 150,
                        Map.of("with_genres", "35|10749", "sort_by", "popularity.desc")),
                new FeedSpec("discover/movie (Family/Anim)", "discover", "movie", "movie", "MOVIE", 150,
                        Map.of("with_genres", "16|10751", "sort_by", "popularity.desc")),
                new FeedSpec("discover/tv (Drama/Crime)", "discover", "tv", "tv", "SERIES", 100,
                        Map.of("with_genres", "18|80", "sort_by", "popularity.desc"))
        );
    }

    private URI buildFeedUri(FeedSpec feed, int page) {
        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(normalizedBaseUrl())
                .pathSegment(feed.pathSegmentA(), feed.pathSegmentB())
                .queryParam("api_key", "{apiKey}")
                .queryParam("page", "{page}");
        Map<String, Object> vars = new HashMap<>();
        vars.put("apiKey", apiKey.trim());
        vars.put("page", page);
        for (Map.Entry<String, String> entry : feed.queryParams().entrySet()) {
            String key = entry.getKey();
            builder.queryParam(key, "{" + key + "}");
            vars.put(key, entry.getValue());
        }
        return builder.encode().buildAndExpand(vars).toUri();
    }

    private boolean passesCuratedQualityGate(Map<?, ?> summary, int minVoteCount) {
        if (Boolean.TRUE.equals(summary.get("adult"))) {
            return false;
        }
        if (extractPosterPath(summary) == null) {
            return false;
        }
        if (firstNonBlankString(summary.get("overview")) == null) {
            return false;
        }
        return extractIntValue(summary.get("vote_count")) >= minVoteCount;
    }

    private List<ProviderListing> extractWatchProvidersFromWrapper(Object wrapperObj) {
        if (!(wrapperObj instanceof Map<?, ?> wrapper)) {
            return List.of();
        }
        return extractWatchProvidersFromResults(wrapper.get("results"));
    }

    private List<ProviderListing> extractWatchProvidersFromResults(Object resultsObj) {
        if (!(resultsObj instanceof Map<?, ?> regionsMap) || regionsMap.isEmpty()) {
            return List.of();
        }
        for (String regionCode : WATCH_PROVIDER_REGIONS) {
            Object regionObj = regionsMap.get(regionCode);
            if (!(regionObj instanceof Map<?, ?> regionMap) || regionMap.isEmpty()) {
                continue;
            }
            List<ProviderListing> parsed = parseRegionProviders(regionMap);
            if (!parsed.isEmpty()) {
                return parsed;
            }
        }
        return List.of();
    }

    private List<ProviderListing> parseRegionProviders(Map<?, ?> regionMap) {
        List<ProviderListing> listings = new ArrayList<>();
        Set<String> seenKeys = new LinkedHashSet<>();

        collectProviderBucket(regionMap.get("flatrate"), "SUBSCRIPTION", ZERO_PRICE, listings, seenKeys);
        collectProviderBucket(regionMap.get("free"), "FREE", ZERO_PRICE, listings, seenKeys);
        collectProviderBucket(regionMap.get("ads"), "FREE", ZERO_PRICE, listings, seenKeys);
        collectProviderBucket(regionMap.get("rent"), "RENT", null, listings, seenKeys);
        collectProviderBucket(regionMap.get("buy"), "BUY", null, listings, seenKeys);
        return listings;
    }

    private void collectProviderBucket(Object bucketObj,
                                       String accessType,
                                       BigDecimal price,
                                       List<ProviderListing> target,
                                       Set<String> seenKeys) {
        if (!(bucketObj instanceof List<?> providers) || providers.isEmpty()) {
            return;
        }
        int nonCanonicalCount = 0;
        for (Object entry : providers) {
            if (!(entry instanceof Map<?, ?> providerMap)) {
                continue;
            }
            String rawName = firstNonBlankString(providerMap.get("provider_name"));
            String normalized = normalizeProviderName(rawName);
            if (normalized == null) {
                continue;
            }
            boolean isCanonical = PlatformService.SUPPORTED_PLATFORMS.contains(normalized);
            if (!isCanonical) {
                if (nonCanonicalCount >= MAX_NON_CANONICAL_PER_BUCKET) {
                    continue;
                }
                nonCanonicalCount++;
            }
            String dedupKey = normalized.toLowerCase(Locale.ROOT) + "|" + accessType;
            if (seenKeys.add(dedupKey)) {
                target.add(new ProviderListing(normalized, accessType, price));
            }
        }
    }

    private String normalizeProviderName(String rawName) {
        if (rawName == null || rawName.isBlank()) {
            return null;
        }
        String collapsed = rawName.trim().replaceAll("\\s+", " ");
        String lower = collapsed.toLowerCase(Locale.ROOT);
        if (lower.contains("amazon channel")
                || lower.contains("apple tv channel")
                || lower.contains("roku premium channel")) {
            return null;
        }

        if ("netflix".equals(lower) || lower.startsWith("netflix ")) {
            return "Netflix";
        }
        if ("amazon prime video".equals(lower)
                || "prime video".equals(lower)
                || "amazon video".equals(lower)
                || "amazon prime video with ads".equals(lower)) {
            return "Prime Video";
        }
        if (lower.contains("chorki")) {
            return "Chorki";
        }
        if (lower.contains("hoichoi")) {
            return "Hoichoi";
        }
        if ("disney+".equals(lower)
                || "disney plus".equals(lower)
                || "disney+ hotstar".equals(lower)
                || "hotstar".equals(lower)
                || "jiohotstar".equals(lower)) {
            return "Disney+";
        }
        if ("apple tv+".equals(lower)
                || "apple tv plus".equals(lower)
                || "apple tv".equals(lower)
                || "apple itunes".equals(lower)
                || "apple tv store".equals(lower)) {
            return "Apple TV+";
        }
        if ("bongo".equals(lower) || "bongo bd".equals(lower)) {
            return "Bongo";
        }
        if ("youtube".equals(lower)
                || "youtube movies".equals(lower)
                || "youtube free".equals(lower)
                || "youtube premium".equals(lower)
                || "youtube tv".equals(lower)) {
            return "YouTube";
        }
        if ("max".equals(lower) || "hbo max".equals(lower) || lower.startsWith("max ")) {
            return "Max";
        }
        if ("google play movies".equals(lower) || "google play".equals(lower)) {
            return "Google Play";
        }
        if ("paramount+".equals(lower) || "paramount plus".equals(lower)) {
            return "Paramount+";
        }
        if ("peacock".equals(lower) || lower.startsWith("peacock premium")) {
            return "Peacock";
        }
        if ("crunchyroll".equals(lower)) {
            return "Crunchyroll";
        }
        if ("hulu".equals(lower)) {
            return "Hulu";
        }
        if ("mubi".equals(lower)) {
            return "MUBI";
        }
        if ("zee5".equals(lower)) {
            return "ZEE5";
        }
        if ("sonyliv".equals(lower) || "sony liv".equals(lower)) {
            return "SonyLIV";
        }
        if ("jiocinema".equals(lower)) {
            return "JioCinema";
        }
        return truncate(collapsed, 50);
    }

    private boolean sameMediaFamily(String existingMediaType, String targetDbMediaType) {
        if (existingMediaType == null || targetDbMediaType == null) {
            return false;
        }
        return isTvTypeString(existingMediaType) == isTvTypeString(targetDbMediaType);
    }

    private int extractIntValue(Object value) {
        if (value instanceof Number num) {
            return num.intValue();
        }
        if (value instanceof String s && !s.isBlank()) {
            try {
                return Integer.parseInt(s.trim());
            } catch (NumberFormatException ignored) {
                return 0;
            }
        }
        return 0;
    }

    public static void pauseQuietly(long millis) {
        if (millis <= 0L) {
            return;
        }
        try {
            Thread.sleep(millis);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    private MediaItem mapSearchResult(Map<?, ?> entry, String searchSegment) {
        String kind;
        if ("multi".equals(searchSegment)) {
            String rawMediaType = firstNonBlankString(entry.get("media_type"));
            if (rawMediaType == null) {
                return null;
            }
            String lower = rawMediaType.toLowerCase(Locale.ROOT);
            if (!"movie".equals(lower) && !"tv".equals(lower)) {
                return null;
            }
            kind = lower;
        } else {
            kind = searchSegment;
        }

        String idStr = extractIdString(entry.get("id"));
        if (idStr == null || idStr.isBlank()) {
            return null;
        }

        boolean isTv = "tv".equals(kind);
        String title = isTv
                ? firstNonBlankString(entry.get("name"), entry.get("original_name"))
                : firstNonBlankString(entry.get("title"), entry.get("original_title"));
        if (title == null) {
            return null;
        }

        MediaItem item = new MediaItem();
        item.setTmdbId(truncate(idStr, 50));
        item.setTitle(truncate(title, 200));
        item.setMediaType(isTv ? "SERIES" : "MOVIE");
        item.setReleaseYear(extractReleaseYear(isTv ? entry.get("first_air_date") : entry.get("release_date")));
        item.setPosterPath(truncate(extractPosterPath(entry), 255));
        item.setOverview(firstNonBlankString(entry.get("overview")));
        return item;
    }

    private boolean isTvTypeString(String mediaType) {
        if (mediaType == null) {
            return false;
        }
        String type = mediaType.trim().toUpperCase(Locale.ROOT);
        return "SERIES".equals(type) || "TV".equals(type);
    }

    private String stripKnownPrefix(String tmdbId) {
        if (tmdbId.startsWith("tv-")) {
            return tmdbId.substring(3);
        }
        if (tmdbId.startsWith("movie-")) {
            return tmdbId.substring(6);
        }
        return tmdbId;
    }

    private String resolveDbTmdbId(String rawId, String mediaSegment, Set<String> seenTmdbIds) {
        String candidate = truncate(rawId, 50);
        // Keep data.sql numeric ID convention unless Movie and TV collide on the same ID.
        if (seenTmdbIds.contains(candidate)) {
            return truncate(mediaSegment + "-" + rawId, 50);
        }
        return candidate;
    }

    private MediaItem mapDetailToMediaItem(Map<String, Object> detail, String dbTmdbId, String mediaType) {
        boolean isTv = "SERIES".equals(mediaType);
        String title = isTv
                ? firstNonBlankString(detail.get("name"), detail.get("original_name"))
                : firstNonBlankString(detail.get("title"), detail.get("original_title"));
        if (title == null) {
            return null;
        }

        List<String> genreNames = extractGenreNames(detail.get("genres"));
        String originalLanguage = extractOriginalLanguage(detail);
        String country = extractCountry(detail);
        String canonicalGenres = formatCanonicalGenres(genreNames, country, originalLanguage);
        String director = extractDirectorOrCreator(detail, isTv);
        Integer releaseYear = extractReleaseYear(isTv ? detail.get("first_air_date") : detail.get("release_date"));
        int runtimeMinutes = extractRuntimeMinutes(detail, isTv);
        String vibeTags = mapGenresToVibeTags(genreNames);
        String posterPath = extractPosterPath(detail);
        String overview = firstNonBlankString(detail.get("overview"));
        boolean isAdult = Boolean.TRUE.equals(detail.get("adult"));
        String certification = truncate(extractCertification(detail, isTv), 20);
        boolean isFamilySafe = deriveInitialFamilySafe(isAdult, certification, genreNames);

        MediaItem item = new MediaItem();
        item.setTmdbId(truncate(dbTmdbId, 50));
        item.setTitle(truncate(title, 200));
        item.setMediaType(truncate(mediaType, 20));
        item.setGenre(truncate(canonicalGenres, 100));
        item.setCountry(truncate(country, 80));
        item.setReleaseYear(releaseYear);
        item.setRuntimeMinutes(runtimeMinutes);
        item.setVibeTags(truncate(vibeTags, 255));
        item.setPosterPath(truncate(posterPath, 255));
        item.setOverview(overview);
        item.setFamilySafe(isFamilySafe);
        item.setOriginalLanguage(truncate(originalLanguage, 16));
        item.setDirector(truncate(director, 150));
        item.setReleaseDate(extractLocalDate(isTv ? detail.get("first_air_date") : detail.get("release_date")));
        item.setLastAirDate(isTv ? extractLocalDate(detail.get("last_air_date")) : null);
        item.setTopCharacters(truncate(extractTopCharacters(detail), 300));
        item.setTmdbRating(extractDoubleValue(detail.get("vote_average")));
        item.setTmdbVoteCount(extractNullableIntValue(detail.get("vote_count")));
        item.setPopularity(extractDoubleValue(detail.get("popularity")));
        item.setTopCast(truncate(extractTopCast(detail), 255));
        item.setCertification(certification);
        item.setKeywords(truncate(extractKeywords(detail, isTv), 255));
        item.setBackdropPath(truncate(extractNormalizedPath(detail.get("backdrop_path")), 255));
        item.setTagline(truncate(firstNonBlankString(detail.get("tagline")), 255));
        item.setTrailerKey(truncate(extractOfficialTrailerKey(detail), 32));
        item.setCollectionName(truncate(extractCollectionName(detail, isTv), 150));
        item.setSeriesStatus(isTv ? truncate(firstNonBlankString(detail.get("status")), 30) : null);
        item.setSeasonCount(isTv ? extractNullableIntValue(detail.get("number_of_seasons")) : null);
        item.setEpisodeCount(isTv ? extractNullableIntValue(detail.get("number_of_episodes")) : null);
        return item;
    }

    public static LocalDate extractLocalDate(Object dateObj) {
        if (!(dateObj instanceof String raw) || raw.isBlank()) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.length() < 10) {
            return null;
        }
        try {
            return LocalDate.parse(trimmed.substring(0, 10));
        } catch (DateTimeParseException ex) {
            return null;
        }
    }

    public static String extractTopCharacters(Map<String, Object> detail) {
        if (detail == null || !(detail.get("credits") instanceof Map<?, ?> credits)) {
            return null;
        }
        if (!(credits.get("cast") instanceof List<?> castList) || castList.isEmpty()) {
            return null;
        }
        LinkedHashSet<String> characters = new LinkedHashSet<>();
        for (Object entry : castList) {
            if (!(entry instanceof Map<?, ?> member)) {
                continue;
            }
            if (!(member.get("character") instanceof String raw) || raw.isBlank()) {
                continue;
            }
            String cleaned = raw.replaceAll("\\s*\\([^)]*\\)", " ").trim();
            for (String part : cleaned.split("/")) {
                String candidate = part.trim().replaceAll("\\s+", " ");
                String lower = candidate.toLowerCase(Locale.ROOT);
                if (candidate.length() < 3
                        || "self".equals(lower)
                        || "himself".equals(lower)
                        || "herself".equals(lower)
                        || "narrator".equals(lower)
                        || "uncredited".equals(lower)) {
                    continue;
                }
                characters.add(candidate);
                if (characters.size() >= 6) {
                    return String.join(", ", characters);
                }
            }
        }
        return characters.isEmpty() ? null : String.join(", ", characters);
    }

    public static String extractTopCast(Map<String, Object> detail) {
        if (detail == null || !(detail.get("credits") instanceof Map<?, ?> credits)) {
            return null;
        }
        if (!(credits.get("cast") instanceof List<?> castList) || castList.isEmpty()) {
            return null;
        }
        LinkedHashSet<String> names = new LinkedHashSet<>();
        for (Object entry : castList) {
            if (entry instanceof Map<?, ?> member && member.get("name") instanceof String name && !name.isBlank()) {
                names.add(name.trim());
                if (names.size() >= 4) {
                    break;
                }
            }
        }
        return names.isEmpty() ? null : String.join(", ", names);
    }

    public static String extractKeywords(Map<String, Object> detail, boolean isTv) {
        if (detail == null || !(detail.get("keywords") instanceof Map<?, ?> kwMap)) {
            return null;
        }
        Object listObj = isTv ? kwMap.get("results") : kwMap.get("keywords");
        if (!(listObj instanceof List<?> kwList) || kwList.isEmpty()) {
            return null;
        }
        LinkedHashSet<String> words = new LinkedHashSet<>();
        for (Object entry : kwList) {
            if (entry instanceof Map<?, ?> item && item.get("name") instanceof String name && !name.isBlank()) {
                words.add(name.trim().toLowerCase(Locale.ROOT));
                if (words.size() >= 8) {
                    break;
                }
            }
        }
        return words.isEmpty() ? null : String.join(", ", words);
    }

    public static String extractCertification(Map<String, Object> detail, boolean isTv) {
        if (detail == null) {
            return null;
        }
        List<String> regions = List.of("US", "IN", "GB");
        if (isTv) {
            if (!(detail.get("content_ratings") instanceof Map<?, ?> wrapper)
                    || !(wrapper.get("results") instanceof List<?> results)) {
                return null;
            }
            for (String iso : regions) {
                for (Object entry : results) {
                    if (entry instanceof Map<?, ?> row
                            && iso.equalsIgnoreCase(String.valueOf(row.get("iso_3166_1")))
                            && row.get("rating") instanceof String rating && !rating.isBlank()) {
                        return rating.trim();
                    }
                }
            }
            return null;
        }
        if (!(detail.get("release_dates") instanceof Map<?, ?> wrapper)
                || !(wrapper.get("results") instanceof List<?> results)) {
            return null;
        }
        for (String iso : regions) {
            for (Object entry : results) {
                if (entry instanceof Map<?, ?> row
                        && iso.equalsIgnoreCase(String.valueOf(row.get("iso_3166_1")))
                        && row.get("release_dates") instanceof List<?> dates) {
                    for (Object d : dates) {
                        if (d instanceof Map<?, ?> dm && dm.get("certification") instanceof String cert && !cert.isBlank()) {
                            return cert.trim();
                        }
                    }
                }
            }
        }
        return null;
    }

    public static String extractOfficialTrailerKey(Map<String, Object> detail) {
        if (detail == null || !(detail.get("videos") instanceof Map<?, ?> videos)
                || !(videos.get("results") instanceof List<?> results)) {
            return null;
        }
        String fallbackKey = null;
        for (Object entry : results) {
            if (!(entry instanceof Map<?, ?> vid)) {
                continue;
            }
            String site = vid.get("site") instanceof String s ? s.trim() : "";
            String type = vid.get("type") instanceof String t ? t.trim() : "";
            String key = vid.get("key") instanceof String k ? k.trim() : "";
            if (!"YouTube".equalsIgnoreCase(site) || !"Trailer".equalsIgnoreCase(type) || key.isEmpty()) {
                continue;
            }
            if (Boolean.TRUE.equals(vid.get("official"))) {
                return key;
            }
            if (fallbackKey == null) {
                fallbackKey = key;
            }
        }
        return fallbackKey;
    }

    private static String extractCollectionName(Map<String, Object> detail, boolean isTv) {
        if (isTv || detail == null || !(detail.get("belongs_to_collection") instanceof Map<?, ?> col)) {
            return null;
        }
        return col.get("name") instanceof String name && !name.isBlank() ? name.trim() : null;
    }

    private static Double extractDoubleValue(Object value) {
        if (value instanceof Number num) {
            double d = num.doubleValue();
            return Double.isFinite(d) ? d : null;
        }
        return null;
    }

    private static Integer extractNullableIntValue(Object value) {
        if (value instanceof Number num) {
            return num.intValue();
        }
        return null;
    }

    private static String extractNormalizedPath(Object pathObj) {
        if (pathObj instanceof String s && !s.isBlank()) {
            String trimmed = s.trim();
            if (!trimmed.startsWith("/") && !trimmed.startsWith("http://") && !trimmed.startsWith("https://")) {
                return "/" + trimmed;
            }
            return trimmed;
        }
        return null;
    }

    private String extractIdString(Object idObj) {
        if (idObj instanceof Number num) {
            return String.valueOf(num.longValue());
        }
        if (idObj instanceof String str && !str.isBlank()) {
            return str.trim();
        }
        return null;
    }

    private List<String> extractGenreNames(Object genresObj) {
        if (!(genresObj instanceof List<?> genres)) {
            return List.of();
        }
        List<String> names = new ArrayList<>();
        for (Object g : genres) {
            if (g instanceof Map<?, ?> gMap) {
                String name = firstNonBlankString(gMap.get("name"));
                if (name != null) {
                    names.add(name);
                }
            }
        }
        return names;
    }

    private String extractCountry(Map<String, Object> detail) {
        Object originObj = detail.get("origin_country");
        if (originObj instanceof List<?> origins && !origins.isEmpty()) {
            for (Object entry : origins) {
                String iso = firstNonBlankString(entry);
                if (iso != null) {
                    String mapped = canonicalizeCountry(iso);
                    if (!"USA".equals(mapped) && !"UK".equals(mapped)) {
                        return mapped;
                    }
                }
            }
        }
        Object prodObj = detail.get("production_countries");
        if (prodObj instanceof List<?> countries && !countries.isEmpty()) {
            Object first = countries.get(0);
            if (first instanceof Map<?, ?> countryMap) {
                String country = firstNonBlankString(countryMap.get("iso_3166_1"), countryMap.get("name"));
                if (country != null) {
                    return canonicalizeCountry(country);
                }
            }
        }
        if (originObj instanceof List<?> origins && !origins.isEmpty()) {
            String iso = firstNonBlankString(origins.get(0));
            if (iso != null) {
                return canonicalizeCountry(iso);
            }
        }
        return "USA";
    }

    public static String canonicalizeCountry(String raw) {
        if (raw == null || raw.isBlank()) {
            return "USA";
        }
        String cleaned = raw.trim();
        String lower = cleaned.toLowerCase(Locale.ROOT);
        return switch (lower) {
            case "us", "usa", "united states", "united states of america" -> "USA";
            case "gb", "uk", "united kingdom", "great britain" -> "UK";
            case "bd", "bangladesh" -> "Bangladesh";
            case "in", "india" -> "India";
            case "jp", "japan" -> "Japan";
            case "kr", "south korea", "korea, republic of", "republic of korea" -> "South Korea";
            case "fr", "france" -> "France";
            case "es", "spain" -> "Spain";
            case "ir", "iran", "iran, islamic republic of" -> "Iran";
            case "pk", "pakistan" -> "Pakistan";
            case "np", "nepal" -> "Nepal";
            case "lk", "sri lanka" -> "Sri Lanka";
            case "cn", "china" -> "China";
            case "hk", "hong kong" -> "Hong Kong";
            case "tw", "taiwan" -> "Taiwan";
            case "de", "germany" -> "Germany";
            case "it", "italy" -> "Italy";
            case "ca", "canada" -> "Canada";
            case "au", "australia" -> "Australia";
            case "mx", "mexico" -> "Mexico";
            case "br", "brazil" -> "Brazil";
            case "tr", "turkey", "türkiye" -> "Turkey";
            case "th", "thailand" -> "Thailand";
            case "id", "indonesia" -> "Indonesia";
            default -> cleaned;
        };
    }

    public static String formatCanonicalGenres(List<String> rawGenres, String canonicalCountry, String originalLanguage) {
        if (rawGenres == null || rawGenres.isEmpty()) {
            return "Drama";
        }
        List<String> expanded = new ArrayList<>();
        boolean hasAnimation = false;
        for (String raw : rawGenres) {
            if (raw == null || raw.isBlank()) {
                continue;
            }
            String g = raw.trim();
            String lower = g.toLowerCase(Locale.ROOT);
            if ("action & adventure".equals(lower)) {
                expanded.add("Action");
                expanded.add("Adventure");
            } else if ("sci-fi & fantasy".equals(lower)) {
                expanded.add("Sci-Fi");
                expanded.add("Fantasy");
            } else if ("science fiction".equals(lower)) {
                expanded.add("Sci-Fi");
            } else if ("war & politics".equals(lower)) {
                expanded.add("War");
            } else {
                expanded.add(g);
            }
            if (lower.contains("animation") || lower.equals("anime")) {
                hasAnimation = true;
            }
        }
        boolean isJapanese = "Japan".equalsIgnoreCase(canonicalCountry)
                || "ja".equalsIgnoreCase(originalLanguage);
        LinkedHashMap<String, String> unique = new LinkedHashMap<>();
        if (hasAnimation && isJapanese) {
            unique.put("anime", "Anime");
        }
        for (String token : expanded) {
            String key = token.toLowerCase(Locale.ROOT);
            if (hasAnimation && isJapanese && "animation".equals(key)) {
                continue;
            }
            unique.putIfAbsent(key, token);
            if (unique.size() >= 3) {
                break;
            }
        }
        return unique.isEmpty() ? "Drama" : String.join(", ", unique.values());
    }

    public static String extractOriginalLanguage(Map<String, Object> detail) {
        if (detail == null) {
            return null;
        }
        Object raw = detail.get("original_language");
        if (raw instanceof String s && !s.isBlank()) {
            return s.trim().toLowerCase(Locale.ROOT);
        }
        return null;
    }

    public static String extractDirectorOrCreator(Map<String, Object> detail, boolean isTv) {
        if (detail == null) {
            return null;
        }
        LinkedHashSet<String> names = new LinkedHashSet<>();
        if (isTv) {
            Object createdByObj = detail.get("created_by");
            if (createdByObj instanceof List<?> creators) {
                for (Object c : creators) {
                    if (c instanceof Map<?, ?> cMap && cMap.get("name") instanceof String name && !name.isBlank()) {
                        names.add(name.trim());
                        if (names.size() >= 2) {
                            break;
                        }
                    }
                }
            }
        }
        Object creditsObj = detail.get("credits");
        if (names.isEmpty() && creditsObj instanceof Map<?, ?> creditsMap) {
            Object crewObj = creditsMap.get("crew");
            if (crewObj instanceof List<?> crewList) {
                for (Object member : crewList) {
                    if (member instanceof Map<?, ?> mMap) {
                        Object jobObj = mMap.get("job");
                        Object nameObj = mMap.get("name");
                        if (jobObj instanceof String job && nameObj instanceof String name
                                && !name.isBlank()
                                && ("Director".equalsIgnoreCase(job.trim())
                                    || (isTv && "Series Director".equalsIgnoreCase(job.trim())))) {
                            names.add(name.trim());
                            if (names.size() >= 2) {
                                break;
                            }
                        }
                    }
                }
            }
        }
        return names.isEmpty() ? null : String.join(", ", names);
    }

    private Integer extractReleaseYear(Object dateObj) {
        if (!(dateObj instanceof String dateStr)) {
            return null;
        }
        String trimmed = dateStr.trim();
        if (trimmed.length() < 4) {
            return null;
        }
        String yearPart = trimmed.substring(0, 4);
        try {
            return Integer.parseInt(yearPart);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private int extractRuntimeMinutes(Map<String, Object> detail, boolean isTv) {
        if (!isTv) {
            Object runtimeObj = detail.get("runtime");
            if (runtimeObj instanceof Number num && num.intValue() > 0) {
                return num.intValue();
            }
            return 110;
        }
        Object episodeRunTimeObj = detail.get("episode_run_time");
        if (episodeRunTimeObj instanceof List<?> runtimes && !runtimes.isEmpty()) {
            for (Object rt : runtimes) {
                if (rt instanceof Number num && num.intValue() > 0) {
                    return num.intValue();
                }
            }
        }
        return 45;
    }

    private String mapGenresToVibeTags(List<String> genreNames) {
        Set<String> tags = new LinkedHashSet<>();
        for (String rawGenre : genreNames) {
            String g = rawGenre.trim().toLowerCase(Locale.ROOT);
            if (g.contains("thriller") || g.contains("mystery")) {
                addTags(tags, "Fast-Paced Thriller", "Whodunit");
            } else if (g.contains("animation")) {
                addTags(tags, "Feel-Good", "Family Night");
            } else if (g.contains("comedy") || g.contains("family") || g.contains("kids")) {
                addTags(tags, "Feel-Good", "Comfort Watch");
            } else if (g.contains("romance")) {
                addTags(tags, "Heartwarming", "Comfort Watch");
            } else if (g.contains("action") || g.contains("sci-fi") || g.contains("science fiction")
                    || g.contains("adventure") || g.contains("fantasy")) {
                addTags(tags, "Edge of Your Seat", "Epic");
            } else if (g.contains("horror")) {
                addTags(tags, "Edge of Your Seat", "Psychological");
            } else if (g.contains("crime") || g.contains("drama") || g.contains("war")
                    || g.contains("history") || g.contains("documentary") || g.contains("politics")) {
                addTags(tags, "Smart Plot", "Gripping");
            }
            if (tags.size() >= 3) {
                break;
            }
        }
        if (tags.isEmpty()) {
            addTags(tags, "Smart Plot", "Gripping");
        }
        List<String> capped = new ArrayList<>(tags);
        if (capped.size() > 3) {
            capped = capped.subList(0, 3);
        }
        return String.join(",", capped);
    }

    private void addTags(Set<String> target, String... candidates) {
        for (String c : candidates) {
            if (target.size() >= 3) {
                return;
            }
            target.add(c);
        }
    }

    private static final Set<String> SAFE_FAMILY_CERTIFICATIONS = Set.of(
            "G", "PG", "TV-Y", "TV-Y7", "TV-Y7-FV", "TV-G", "TV-PG", "U", "UA 7+", "U/A 7+"
    );
    private static final Set<String> UNRATED_CERTIFICATIONS = Set.of(
            "NR", "NOT RATED", "UNRATED", "N/A"
    );

    public static boolean deriveInitialFamilySafe(boolean isAdult, String certification, List<String> genreNames) {
        if (isAdult) {
            return false;
        }
        String cert = certification != null ? certification.trim().toUpperCase(Locale.ROOT) : "";
        if (!cert.isEmpty() && !UNRATED_CERTIFICATIONS.contains(cert)) {
            return SAFE_FAMILY_CERTIFICATIONS.contains(cert);
        }
        if (genreNames == null || genreNames.isEmpty()) {
            return false;
        }
        boolean hasFamily = false;
        for (String raw : genreNames) {
            if (raw == null) {
                continue;
            }
            String lower = raw.trim().toLowerCase(Locale.ROOT);
            if ("horror".equals(lower) || "crime".equals(lower)
                    || "thriller".equals(lower) || "anime".equals(lower)) {
                return false;
            }
            if ("family".equals(lower)) {
                hasFamily = true;
            }
        }
        return hasFamily;
    }

    private String firstNonBlankString(Object... values) {
        for (Object val : values) {
            if (val instanceof String s && !s.isBlank()) {
                return s.trim();
            }
        }
        return null;
    }

    private String truncate(String value, int maxLength) {
        if (value == null || value.length() <= maxLength) {
            return value;
        }
        return value.substring(0, maxLength);
    }

    private String fetchPosterById(String mediaSegment, String tmdbId) {
        if (tmdbId == null || tmdbId.isBlank()) {
            return null;
        }
        URI uri = UriComponentsBuilder.fromUriString(normalizedBaseUrl())
                .pathSegment(mediaSegment, tmdbId.trim())
                .queryParam("api_key", "{apiKey}")
                .encode()
                .buildAndExpand(Map.of("apiKey", apiKey.trim()))
                .toUri();
        Map<String, Object> response = getJsonMap(uri, mediaSegment + "/" + tmdbId.trim());
        return extractPosterPath(response);
    }

    private String fetchPosterByTitleSearch(String mediaSegment, String title) {
        if (title == null || title.isBlank()) {
            return null;
        }
        URI uri = UriComponentsBuilder.fromUriString(normalizedBaseUrl())
                .pathSegment("search", mediaSegment)
                .queryParam("api_key", "{apiKey}")
                .queryParam("query", "{query}")
                .encode()
                .buildAndExpand(Map.of("apiKey", apiKey.trim(), "query", title.trim()))
                .toUri();
        Map<String, Object> response = getJsonMap(uri, "search/" + mediaSegment + " (" + title.trim() + ")");
        Object resultsObj = response.get("results");
        if (resultsObj instanceof List<?> results && !results.isEmpty()) {
            Object first = results.get(0);
            if (first instanceof Map<?, ?> firstMap) {
                return extractPosterPath(firstMap);
            }
        }
        return null;
    }

    private Map<String, Object> getJsonMap(URI uri, String context) {
        return getJsonMapStrict(uri, context).orElse(Map.of());
    }

    private Optional<Map<String, Object>> getJsonMapStrict(URI uri, String context) {
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                Map<String, Object> response = restClient.get()
                        .uri(uri)
                        .retrieve()
                        .body(MAP_TYPE);
                return Optional.of(response != null ? response : Map.of());
            } catch (HttpClientErrorException ex) {
                if (attempt == 0 && ex.getStatusCode().value() == 429) {
                    long backoffMs = resolveRetryAfterMillis(ex.getResponseHeaders());
                    log.warn("TMDB rate limited on {}; backing off {} ms", context, backoffMs);
                    pauseQuietly(backoffMs);
                    continue;
                }
                log.warn("TMDB HTTP error for {}: {}", context, safeMessage(ex));
                return Optional.empty();
            } catch (Exception ex) {
                log.warn("TMDB lookup failed for {}: {}", context, safeMessage(ex));
                return Optional.empty();
            }
        }
        return Optional.empty();
    }

    private long resolveRetryAfterMillis(HttpHeaders headers) {
        if (headers != null) {
            String raw = headers.getFirst(HttpHeaders.RETRY_AFTER);
            if (raw != null && !raw.isBlank()) {
                try {
                    long seconds = Long.parseLong(raw.trim());
                    return Math.max(250L, Math.min(MAX_RATE_LIMIT_BACKOFF_MS, seconds * 1_000L));
                } catch (NumberFormatException ignored) {
                    return DEFAULT_RATE_LIMIT_BACKOFF_MS;
                }
            }
        }
        return DEFAULT_RATE_LIMIT_BACKOFF_MS;
    }

    private String extractPosterPath(Map<?, ?> body) {
        if (body == null) {
            return null;
        }
        Object posterObj = body.get("poster_path");
        if (posterObj instanceof String posterPath && !posterPath.isBlank()) {
            String trimmed = posterPath.trim();
            if (!trimmed.startsWith("/") && !trimmed.startsWith("http://") && !trimmed.startsWith("https://")) {
                return "/" + trimmed;
            }
            return trimmed;
        }
        return null;
    }

    private boolean isTvSeries(MediaItem item) {
        if (item.getMediaType() == null) {
            return false;
        }
        String type = item.getMediaType().trim().toUpperCase(Locale.ROOT);
        return "SERIES".equals(type) || "TV".equals(type);
    }

    private boolean hasValidConfig() {
        return baseUrl != null && !baseUrl.isBlank()
                && apiKey != null && !apiKey.isBlank()
                && !"YOUR_TMDB_API_KEY_HERE".equals(apiKey.trim());
    }

    private String normalizedBaseUrl() {
        String trimmed = baseUrl.trim();
        return trimmed.endsWith("/") ? trimmed.substring(0, trimmed.length() - 1) : trimmed;
    }

    private static SimpleClientHttpRequestFactory createRequestFactory() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(CONNECT_TIMEOUT_MS);
        factory.setReadTimeout(READ_TIMEOUT_MS);
        return factory;
    }

    /**
     * Returns a log-safe exception summary with any {@code api_key} query value redacted.
     */
    private static String safeMessage(Exception ex) {
        String message = ex.getMessage();
        if (message == null || message.isBlank()) {
            return ex.getClass().getSimpleName();
        }
        return ex.getClass().getSimpleName() + ": " + API_KEY_PATTERN.matcher(message).replaceAll("$1***");
    }
}
