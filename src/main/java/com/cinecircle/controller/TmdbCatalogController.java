package com.cinecircle.controller;

import com.cinecircle.model.MediaItem;
import com.cinecircle.model.User;
import com.cinecircle.repository.TmdbCatalogRepository;
import com.cinecircle.repository.TmdbCatalogRepository.BatchAvailabilityOutcome;
import com.cinecircle.repository.TmdbCatalogRepository.CachedTmdbMedia;
import com.cinecircle.repository.TmdbCatalogRepository.EnrichedMediaPatch;
import com.cinecircle.repository.TmdbCatalogRepository.ExistingMediaRef;
import com.cinecircle.repository.UserRepository;
import com.cinecircle.service.TmdbService;
import com.cinecircle.service.TmdbService.BulkFetchSummary;
import com.cinecircle.service.TmdbService.ImportedMediaBundle;
import com.cinecircle.service.TmdbService.ProviderListing;
import com.cinecircle.service.WatchlistPriorityService;
import com.cinecircle.service.WatchlistPriorityService.MutationOutcome;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.springframework.web.util.UriComponentsBuilder;

import java.security.Principal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Controller
@RequestMapping("/tmdb")
public class TmdbCatalogController {

    private final TmdbService tmdbService;
    private final TmdbCatalogRepository tmdbCatalogRepository;
    private final WatchlistPriorityService watchlistPriorityService;
    private final UserRepository userRepository;

    public TmdbCatalogController(TmdbService tmdbService,
                                 TmdbCatalogRepository tmdbCatalogRepository,
                                 WatchlistPriorityService watchlistPriorityService,
                                 UserRepository userRepository) {
        this.tmdbService = tmdbService;
        this.tmdbCatalogRepository = tmdbCatalogRepository;
        this.watchlistPriorityService = watchlistPriorityService;
        this.userRepository = userRepository;
    }

    @GetMapping("/search")
    public String searchPage(@RequestParam(required = false) String q,
                             @RequestParam(defaultValue = "ALL") String type,
                             Principal principal,
                             Model model) {
        User currentUser = resolveCurrentUser(principal);
        String trimmedQuery = q != null ? q.trim() : "";
        String normalizedType = normalizeType(type);

        List<MediaItem> results = List.of();
        Set<String> existingTmdbIds = new LinkedHashSet<>();
        Map<String, Long> importedMediaIds = new HashMap<>();

        if (!trimmedQuery.isEmpty()) {
            results = tmdbService.searchTmdb(trimmedQuery, normalizedType);
            Set<String> lookupKeys = new LinkedHashSet<>();
            for (MediaItem item : results) {
                String rawId = cleanInputId(item.getTmdbId());
                if (!rawId.isEmpty()) {
                    lookupKeys.add(rawId);
                    lookupKeys.add("movie-" + rawId);
                    lookupKeys.add("tv-" + rawId);
                }
            }
            Map<String, ExistingMediaRef> existingRefs = tmdbCatalogRepository.findExistingMediaRefsByTmdbIds(lookupKeys);
            for (MediaItem item : results) {
                String rawId = item.getTmdbId() != null ? item.getTmdbId().trim() : "";
                if (rawId.isEmpty()) {
                    continue;
                }
                String resultMediaType = isSeriesType(item.getMediaType()) ? "SERIES" : "MOVIE";
                Optional<ExistingMediaRef> matched = resolveExistingRef(rawId, resultMediaType, existingRefs);
                if (matched.isPresent()) {
                    existingTmdbIds.add(rawId);
                    importedMediaIds.put(resultMediaType + ":" + rawId, matched.get().mediaId());
                }
            }
        }

        String currentSearchReturnUrl = trimmedQuery.isEmpty()
                ? "/tmdb/search"
                : UriComponentsBuilder.fromPath("/tmdb/search")
                        .queryParam("q", trimmedQuery)
                        .queryParam("type", normalizedType)
                        .encode()
                        .toUriString();

        model.addAttribute("q", trimmedQuery);
        model.addAttribute("type", normalizedType);
        model.addAttribute("results", results);
        model.addAttribute("existingTmdbIds", existingTmdbIds);
        model.addAttribute("importedMediaIds", importedMediaIds);
        model.addAttribute("currentSearchReturnUrl", currentSearchReturnUrl);
        model.addAttribute("canManageCatalog", isAdminOrModerator(currentUser));
        model.addAttribute("cachedMediaCount", tmdbCatalogRepository.countTotalMediaItems());
        model.addAttribute("cachedWithProvidersCount", tmdbCatalogRepository.countMediaWithAvailability());
        return "tmdb/search";
    }

    @PostMapping("/import")
    public String importMedia(@RequestParam String tmdbId,
                              @RequestParam String mediaType,
                              @RequestParam(defaultValue = "catalog") String nextAction,
                              @RequestParam(required = false) String q,
                              @RequestParam(defaultValue = "ALL") String type,
                              Principal principal,
                              RedirectAttributes redirectAttributes) {
        User currentUser = resolveCurrentUser(principal);
        String cleanId = cleanInputId(tmdbId);
        String targetDbMediaType = isSeriesType(mediaType) ? "SERIES" : "MOVIE";
        String action = normalizeNextAction(nextAction);

        if (cleanId.isEmpty()) {
            redirectAttributes.addFlashAttribute("errorMessage", "Invalid TMDB item ID.");
            return redirectToSearch(q, type, redirectAttributes);
        }

        Set<String> lookupKeys = Set.of(cleanId, "movie-" + cleanId, "tv-" + cleanId);
        Map<String, ExistingMediaRef> existingRefs = tmdbCatalogRepository.findExistingMediaRefsByTmdbIds(lookupKeys);
        Optional<ExistingMediaRef> existingRef = resolveExistingRef(cleanId, targetDbMediaType, existingRefs);

        Long mediaId = null;
        String resolvedTitle = null;
        boolean newlyImported = false;
        int providerCount = 0;

        if (existingRef.isPresent()) {
            mediaId = existingRef.get().mediaId();
        } else {
            Map<String, String> existingTypeByTmdbId = new HashMap<>();
            for (Map.Entry<String, ExistingMediaRef> entry : existingRefs.entrySet()) {
                existingTypeByTmdbId.put(entry.getKey(), entry.getValue().mediaType());
            }
            String storageTmdbId = tmdbService.resolveDbTmdbIdForStorage(cleanId, targetDbMediaType, existingTypeByTmdbId);
            Optional<ImportedMediaBundle> bundleOpt =
                    tmdbService.fetchFullMediaDetailsWithProviders(cleanId, targetDbMediaType, storageTmdbId);
            if (bundleOpt.isEmpty()) {
                redirectAttributes.addFlashAttribute("errorMessage",
                        "Could not fetch full details from TMDB. Please try again.");
                return redirectToSearch(q, type, redirectAttributes);
            }

            ImportedMediaBundle bundle = bundleOpt.get();
            MediaItem item = bundle.item();
            resolvedTitle = item.getTitle();
            Optional<Long> insertedId = tmdbCatalogRepository.insertReturningId(item);
            if (insertedId.isPresent()) {
                mediaId = insertedId.get();
                newlyImported = true;
                if (!bundle.providers().isEmpty()) {
                    BatchAvailabilityOutcome avail = tmdbCatalogRepository.replaceAvailabilityForMediaBatch(
                            Map.of(mediaId, bundle.providers()));
                    providerCount = avail.rowsInserted();
                }
            } else {
                mediaId = tmdbCatalogRepository.findByTmdbId(item.getTmdbId())
                        .map(MediaItem::getId)
                        .orElse(null);
            }
        }

        if (mediaId == null) {
            redirectAttributes.addFlashAttribute("errorMessage",
                    "Could not resolve imported media item. Please try again.");
            return redirectToSearch(q, type, redirectAttributes);
        }

        String displayTitle = resolvedTitle != null ? "'" + resolvedTitle + "'" : "Title";
        switch (action) {
            case "watchlist" -> {
                MutationOutcome outcome = watchlistPriorityService.addToWatchlist(currentUser.getId(), mediaId);
                if (outcome.isSuccess()) {
                    String prefix = newlyImported
                            ? "Imported " + displayTitle + providerSummarySuffix(providerCount) + " and added to watchlist."
                            : outcome.getMessage();
                    redirectAttributes.addFlashAttribute("successMessage", prefix);
                } else {
                    if (newlyImported) {
                        redirectAttributes.addFlashAttribute("infoMessage",
                                "Imported " + displayTitle + providerSummarySuffix(providerCount)
                                        + " — " + outcome.getMessage());
                    } else {
                        redirectAttributes.addFlashAttribute("warningMessage", outcome.getMessage());
                    }
                }
                return redirectToSearch(q, type, redirectAttributes);
            }
            case "review" -> {
                if (newlyImported) {
                    redirectAttributes.addFlashAttribute("successMessage",
                            "Imported " + displayTitle + providerSummarySuffix(providerCount)
                                    + " — ready for your review!");
                }
                return "redirect:/reviews/media/" + mediaId;
            }
            case "platforms" -> {
                if (newlyImported) {
                    redirectAttributes.addFlashAttribute("successMessage",
                            "Imported " + displayTitle + providerSummarySuffix(providerCount) + "!");
                }
                return "redirect:/platforms/media/" + mediaId;
            }
            case "episodes" -> {
                if ("SERIES".equals(targetDbMediaType)) {
                    if (newlyImported) {
                        redirectAttributes.addFlashAttribute("successMessage",
                                "Imported " + displayTitle + providerSummarySuffix(providerCount)
                                        + " — episode tracker ready!");
                    }
                    return "redirect:/episodes/" + mediaId;
                }
                redirectAttributes.addFlashAttribute("infoMessage",
                        newlyImported
                                ? "Imported " + displayTitle + " (Movies do not use Episode Tracker)."
                                : "Movies do not use Episode Tracker.");
                return redirectToSearch(q, type, redirectAttributes);
            }
            default -> {
                if (newlyImported) {
                    redirectAttributes.addFlashAttribute("successMessage",
                            "Imported " + displayTitle + " into CineCircle" + providerSummarySuffix(providerCount) + "!");
                } else {
                    redirectAttributes.addFlashAttribute("infoMessage", "Already in CineCircle catalog.");
                }
                return redirectToSearch(q, type, redirectAttributes);
            }
        }
    }

    @PostMapping("/bulk-import")
    public String bulkImportPost(@RequestParam(required = false) Integer target,
                                 @RequestParam(required = false) Integer pages,
                                 @RequestParam(required = false) String q,
                                 @RequestParam(defaultValue = "ALL") String type,
                                 Principal principal,
                                 RedirectAttributes redirectAttributes) {
        return runBulkImport(target, pages, q, type, principal, redirectAttributes);
    }

    @GetMapping("/bulk-import")
    public String bulkImportGet(@RequestParam(required = false) Integer target,
                                @RequestParam(required = false) Integer pages,
                                @RequestParam(required = false) String q,
                                @RequestParam(defaultValue = "ALL") String type,
                                Principal principal,
                                RedirectAttributes redirectAttributes) {
        return runBulkImport(target, pages, q, type, principal, redirectAttributes);
    }

    @PostMapping("/sync-providers")
    public String syncProvidersPost(@RequestParam(required = false) String q,
                                    @RequestParam(defaultValue = "ALL") String type,
                                    Principal principal,
                                    RedirectAttributes redirectAttributes) {
        return runSyncProviders(q, type, principal, redirectAttributes);
    }

    @GetMapping("/sync-providers")
    public String syncProvidersGet(@RequestParam(required = false) String q,
                                   @RequestParam(defaultValue = "ALL") String type,
                                   Principal principal,
                                   RedirectAttributes redirectAttributes) {
        return runSyncProviders(q, type, principal, redirectAttributes);
    }

    @PostMapping("/sync-metadata")
    public String syncMetadataPost(@RequestParam(required = false) String q,
                                   @RequestParam(defaultValue = "ALL") String type,
                                   @RequestParam(defaultValue = "250") int limit,
                                   Principal principal,
                                   RedirectAttributes redirectAttributes) {
        return runSyncMetadata(q, type, limit, principal, redirectAttributes);
    }

    @GetMapping("/sync-metadata")
    public String syncMetadataGet(@RequestParam(required = false) String q,
                                  @RequestParam(defaultValue = "ALL") String type,
                                  @RequestParam(defaultValue = "250") int limit,
                                  Principal principal,
                                  RedirectAttributes redirectAttributes) {
        return runSyncMetadata(q, type, limit, principal, redirectAttributes);
    }

    private String runBulkImport(Integer target,
                                 Integer pages,
                                 String q,
                                 String type,
                                 Principal principal,
                                 RedirectAttributes redirectAttributes) {
        User currentUser = resolveCurrentUser(principal);
        if (!isAdminOrModerator(currentUser)) {
            redirectAttributes.addFlashAttribute("errorMessage",
                    "Only ADMIN or MODERATOR accounts can run catalog bulk imports.");
            return redirectToSearch(q, type, redirectAttributes);
        }

        int effectiveTarget;
        if (pages != null && pages > 0) {
            effectiveTarget = Math.max(10, Math.min(TmdbService.MAX_BULK_TARGET, pages * 40));
        } else if (target != null) {
            effectiveTarget = Math.max(10, Math.min(TmdbService.MAX_BULK_TARGET, target));
        } else {
            effectiveTarget = TmdbService.DEFAULT_BULK_TARGET;
        }

        Map<String, String> existingTypeByTmdbId = tmdbCatalogRepository.findAllExistingTmdbTypes();
        BulkFetchSummary summary = tmdbService.fetchCuratedCatalog(effectiveTarget, existingTypeByTmdbId);

        if (summary.imported().isEmpty()) {
            if (summary.pagesScanned() == 0
                    || (summary.failedFetches() >= summary.pagesScanned() && summary.pagesScanned() > 0)) {
                redirectAttributes.addFlashAttribute("errorMessage",
                        "TMDB API request failed or API key is unconfigured. Verify tmdb.api.key before bulk importing.");
            } else {
                redirectAttributes.addFlashAttribute("infoMessage",
                        "Curated catalog already includes these TMDB titles (" + summary.skippedAlreadyCached()
                                + " cached titles skipped across " + summary.pagesScanned() + " feed pages).");
            }
            return redirectToSearch(q, type, redirectAttributes);
        }

        List<MediaItem> itemsToInsert = new ArrayList<>(summary.imported().size());
        Map<String, List<ProviderListing>> providersByTmdbId = new HashMap<>(summary.imported().size());
        for (ImportedMediaBundle bundle : summary.imported()) {
            itemsToInsert.add(bundle.item());
            if (!bundle.providers().isEmpty()) {
                providersByTmdbId.put(bundle.item().getTmdbId(), bundle.providers());
            }
        }

        Map<String, Long> insertedIds = tmdbCatalogRepository.batchInsertMediaItems(itemsToInsert);
        Map<Long, List<ProviderListing>> providersByMediaId = new LinkedHashMap<>();
        for (Map.Entry<String, Long> entry : insertedIds.entrySet()) {
            List<ProviderListing> providers = providersByTmdbId.get(entry.getKey());
            if (providers != null && !providers.isEmpty()) {
                providersByMediaId.put(entry.getValue(), providers);
            }
        }

        BatchAvailabilityOutcome availOutcome = providersByMediaId.isEmpty()
                ? new BatchAvailabilityOutcome(0)
                : tmdbCatalogRepository.replaceAvailabilityForMediaBatch(providersByMediaId);

        redirectAttributes.addFlashAttribute("successMessage",
                "Curated bulk import complete: inserted " + insertedIds.size() + " new titles ("
                        + summary.skippedAlreadyCached() + " cached skipped, "
                        + summary.providersFetchedCount() + " titles with TMDB Watch Providers, "
                        + availOutcome.rowsInserted() + " streaming listings saved).");
        return redirectToSearch(q, type, redirectAttributes);
    }

    private String runSyncProviders(String q,
                                    String type,
                                    Principal principal,
                                    RedirectAttributes redirectAttributes) {
        User currentUser = resolveCurrentUser(principal);
        if (!isAdminOrModerator(currentUser)) {
            redirectAttributes.addFlashAttribute("errorMessage",
                    "Only ADMIN or MODERATOR accounts can sync TMDB streaming providers.");
            return redirectToSearch(q, type, redirectAttributes);
        }

        List<CachedTmdbMedia> allCached = tmdbCatalogRepository.findAllMediaWithTmdbId();
        if (allCached.isEmpty()) {
            redirectAttributes.addFlashAttribute("infoMessage",
                    "No cached media_items with tmdb_id found to sync.");
            return redirectToSearch(q, type, redirectAttributes);
        }

        Map<Long, List<ProviderListing>> listingsByMediaId = new LinkedHashMap<>();
        int syncedTitles = 0;
        int titlesWithListings = 0;
        int failedTitles = 0;

        for (int i = 0; i < allCached.size(); i++) {
            CachedTmdbMedia cached = allCached.get(i);
            if (i > 0) {
                TmdbService.pauseQuietly(TmdbService.BULK_REQUEST_DELAY_MS);
            }
            Optional<List<ProviderListing>> fetched =
                    tmdbService.fetchWatchProvidersResult(cached.tmdbId(), cached.mediaType());
            if (fetched.isPresent()) {
                List<ProviderListing> listings = fetched.get();
                listingsByMediaId.put(cached.mediaId(), listings);
                syncedTitles++;
                if (!listings.isEmpty()) {
                    titlesWithListings++;
                }
            } else {
                failedTitles++;
            }
        }

        if (syncedTitles == 0) {
            redirectAttributes.addFlashAttribute("errorMessage",
                    "Could not sync TMDB Watch Providers (" + failedTitles
                            + " lookup failures). Verify tmdb.api.key and network connectivity.");
            return redirectToSearch(q, type, redirectAttributes);
        }

        BatchAvailabilityOutcome outcome = tmdbCatalogRepository.replaceAvailabilityForMediaBatch(listingsByMediaId);
        String failureNote = failedTitles > 0 ? ", " + failedTitles + " failed lookups skipped" : "";
        redirectAttributes.addFlashAttribute("successMessage",
                "Synced Watch Providers for " + syncedTitles + "/" + allCached.size() + " titles ("
                        + titlesWithListings + " with regional listings, "
                        + outcome.rowsInserted() + " rows saved"
                        + failureNote + ").");
        return redirectToSearch(q, type, redirectAttributes);
    }

    private String runSyncMetadata(String q,
                                   String type,
                                   int limit,
                                   Principal principal,
                                   RedirectAttributes redirectAttributes) {
        User currentUser = resolveCurrentUser(principal);
        if (!isAdminOrModerator(currentUser)) {
            redirectAttributes.addFlashAttribute("errorMessage",
                    "Only ADMIN or MODERATOR accounts can sync TMDB catalog metadata.");
            return redirectToSearch(q, type, redirectAttributes);
        }

        List<CachedTmdbMedia> allMissing = tmdbCatalogRepository.findMediaMissingEnrichedMetadata();
        if (allMissing.isEmpty()) {
            redirectAttributes.addFlashAttribute("infoMessage",
                    "All cached catalog titles already have full enriched metadata.");
            return redirectToSearch(q, type, redirectAttributes);
        }

        int safeLimit = Math.max(10, Math.min(500, limit));
        List<CachedTmdbMedia> batchTarget = allMissing.size() > safeLimit
                ? allMissing.subList(0, safeLimit)
                : allMissing;

        final int chunkSize = 50;
        int totalUpdated = 0;
        int failed = 0;
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            for (int start = 0; start < batchTarget.size(); start += chunkSize) {
                int end = Math.min(start + chunkSize, batchTarget.size());
                List<CachedTmdbMedia> chunk = batchTarget.subList(start, end);
                List<CompletableFuture<Optional<EnrichedMediaPatch>>> futures = new ArrayList<>(chunk.size());
                for (int i = 0; i < chunk.size(); i++) {
                    CachedTmdbMedia cached = chunk.get(i);
                    boolean pace = i >= 4;
                    futures.add(CompletableFuture.supplyAsync(() -> {
                        if (pace) {
                            TmdbService.pauseQuietly(70L);
                        }
                        return tmdbService.fetchFullMediaDetails(cached.tmdbId(), cached.mediaType())
                                .map(item -> new EnrichedMediaPatch(
                                        cached.mediaId(),
                                        item.getGenre(),
                                        item.getCountry(),
                                        item.getOriginalLanguage(),
                                        item.getDirector(),
                                        item.getPosterPath(),
                                        item.getReleaseDate(),
                                        item.getLastAirDate(),
                                        item.getTopCharacters(),
                                        item.getTmdbRating(),
                                        item.getTmdbVoteCount(),
                                        item.getPopularity(),
                                        item.getTopCast(),
                                        item.getCertification(),
                                        item.getKeywords(),
                                        item.getBackdropPath(),
                                        item.getTagline(),
                                        item.getTrailerKey(),
                                        item.getCollectionName(),
                                        item.getSeriesStatus(),
                                        item.getSeasonCount(),
                                        item.getEpisodeCount(),
                                        item.isFamilySafe()
                                ));
                    }, pool));
                }

                List<EnrichedMediaPatch> chunkPatches = new ArrayList<>(chunk.size());
                for (CompletableFuture<Optional<EnrichedMediaPatch>> f : futures) {
                    Optional<EnrichedMediaPatch> patchOpt = f.join();
                    if (patchOpt.isPresent()) {
                        chunkPatches.add(patchOpt.get());
                    } else {
                        failed++;
                    }
                }
                if (!chunkPatches.isEmpty()) {
                    totalUpdated += tmdbCatalogRepository.batchUpdateEnrichedMetadata(chunkPatches);
                }
            }
        } finally {
            pool.shutdownNow();
        }

        if (totalUpdated == 0) {
            redirectAttributes.addFlashAttribute("errorMessage",
                    "Could not fetch TMDB metadata (" + failed + " failed lookups). Verify tmdb.api.key and network connectivity.");
            return redirectToSearch(q, type, redirectAttributes);
        }

        int remaining = Math.max(0, allMissing.size() - batchTarget.size());
        String failNote = failed > 0 ? " (" + failed + " skipped)" : "";
        String remNote = remaining > 0 ? " — " + remaining + " remaining, click Sync Enriched Metadata again to finish." : ".";
        redirectAttributes.addFlashAttribute("successMessage",
                "Enriched TMDB metadata for " + totalUpdated + "/" + batchTarget.size() + " titles" + failNote + remNote);
        return redirectToSearch(q, type, redirectAttributes);
    }

    private Optional<ExistingMediaRef> resolveExistingRef(String rawOrPrefixedId,
                                                            String expectedDbType,
                                                            Map<String, ExistingMediaRef> existingRefs) {
        if (existingRefs == null || existingRefs.isEmpty()) {
            return Optional.empty();
        }
        String cleanId = cleanInputId(rawOrPrefixedId);
        String prefix = "SERIES".equals(expectedDbType) ? "tv-" : "movie-";

        ExistingMediaRef prefixedRef = existingRefs.get(prefix + cleanId);
        if (prefixedRef != null && sameMediaFamily(prefixedRef.mediaType(), expectedDbType)) {
            return Optional.of(prefixedRef);
        }
        ExistingMediaRef directRef = existingRefs.get(cleanId);
        if (directRef != null && sameMediaFamily(directRef.mediaType(), expectedDbType)) {
            return Optional.of(directRef);
        }
        return Optional.empty();
    }

    private String cleanInputId(String tmdbId) {
        if (tmdbId == null) {
            return "";
        }
        String trimmed = tmdbId.trim();
        if (trimmed.startsWith("tv-")) {
            return trimmed.substring(3).trim();
        }
        if (trimmed.startsWith("movie-")) {
            return trimmed.substring(6).trim();
        }
        return trimmed;
    }

    private boolean isSeriesType(String mediaType) {
        if (mediaType == null) {
            return false;
        }
        String upper = mediaType.trim().toUpperCase(Locale.ROOT);
        return "SERIES".equals(upper) || "TV".equals(upper);
    }

    private boolean sameMediaFamily(String existingMediaType, String expectedDbType) {
        if (existingMediaType == null || expectedDbType == null) {
            return false;
        }
        return isSeriesType(existingMediaType) == isSeriesType(expectedDbType);
    }

    private String normalizeNextAction(String nextAction) {
        if (nextAction == null) {
            return "catalog";
        }
        return switch (nextAction.trim().toLowerCase(Locale.ROOT)) {
            case "watchlist" -> "watchlist";
            case "review" -> "review";
            case "platforms" -> "platforms";
            case "episodes" -> "episodes";
            default -> "catalog";
        };
    }

    private String providerSummarySuffix(int providerCount) {
        return providerCount > 0 ? " (" + providerCount + " streaming listings)" : "";
    }

    private String redirectToSearch(String q, String type, RedirectAttributes redirectAttributes) {
        if (q != null && !q.isBlank()) {
            redirectAttributes.addAttribute("q", q.trim());
        }
        redirectAttributes.addAttribute("type", normalizeType(type));
        return "redirect:/tmdb/search";
    }

    private String normalizeType(String type) {
        if (type == null) {
            return "ALL";
        }
        String upper = type.trim().toUpperCase(Locale.ROOT);
        if ("MOVIE".equals(upper)) {
            return "MOVIE";
        }
        if ("TV".equals(upper) || "SERIES".equals(upper)) {
            return "TV";
        }
        return "ALL";
    }

    private boolean isAdminOrModerator(User user) {
        if (user == null || user.getRole() == null) {
            return false;
        }
        String upper = user.getRole().trim().toUpperCase(Locale.ROOT);
        return "ADMIN".equals(upper)
                || "MODERATOR".equals(upper)
                || "ROLE_ADMIN".equals(upper)
                || "ROLE_MODERATOR".equals(upper);
    }

    private User resolveCurrentUser(Principal principal) {
        if (principal == null || principal.getName() == null) {
            throw new IllegalStateException("Authenticated user not found");
        }
        return userRepository.findByEmail(UserRepository.normalizeEmail(principal.getName()))
                .orElseThrow(() -> new IllegalStateException("Authenticated user not found"));
    }
}
