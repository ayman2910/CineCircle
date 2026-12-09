package com.cinecircle.service;

import com.cinecircle.model.CatalogMoodOptions;
import com.cinecircle.model.MediaItem;
import com.cinecircle.model.RecommendationCandidate;
import com.cinecircle.model.RecommendationPick;
import com.cinecircle.model.StreamingAvailability;
import com.cinecircle.model.UserTasteProfile;
import com.cinecircle.model.UserTasteProfile.GenreAffinity;
import com.cinecircle.repository.RecommendRepository;
import org.springframework.stereotype.Service;
import org.springframework.web.util.UriComponentsBuilder;

import java.math.BigDecimal;
import java.math.RoundingMode;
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
 * Deterministic scoring, fallback, and pagination engine for Feature F03
 * ("What Should I Watch Tonight?" Personal Recommender).
 */
@Service
public class RecommendationService {

    public static final int PAGE_SIZE = 3;
    public static final String TMDB_IMAGE_BASE = "https://image.tmdb.org/t/p/w500";
    public static final double WATCHLIST_SYNERGY_BONUS = 6.0;
    public static final List<Integer> RUNTIME_PRESETS = List.of(90, 120, 150, 180);
    public static final List<String> MEDIA_TYPE_OPTIONS = List.of("MOVIE", "SERIES", "BOTH");
    public static final String FALLBACK_LABEL = "Closest match for your time";

    private static final double NEUTRAL_TASTE_SCORE = 0.50;
    private static final double NEUTRAL_COMMUNITY_SCORE = 0.62;
    private static final double BAYESIAN_PRIOR_MEAN = 7.0;
    private static final int MAX_REASON_CHIPS = 4;

    private final RecommendRepository recommendRepository;

    public RecommendationService(RecommendRepository recommendRepository) {
        this.recommendRepository = recommendRepository;
    }

    /**
     * Builds the deterministic top-3 slice (with offset cycling, smart mood fallback, and
     * reason chips) for the given user and filter inputs in at most 4 SQL round-trips.
     */
    public TonightsPickResult getTonightsPicks(Long userId,
                                               String mood,
                                               Integer maxRuntime,
                                               boolean familySafeOnly,
                                               String mediaType,
                                               int offset) {
        String activeMood = normalizeMood(mood);
        boolean hasMoodFilter = !activeMood.isEmpty();
        Integer normalizedMaxRuntime = (maxRuntime != null && maxRuntime > 0) ? maxRuntime : null;
        String normalizedMediaType = normalizeMediaType(mediaType);

        // Round-trip 1: unwatched candidates + deduplicated community stats
        List<RecommendationCandidate> candidates = recommendRepository.findUnwatchedCandidates(
                userId,
                normalizedMediaType,
                normalizedMaxRuntime,
                familySafeOnly
        );

        // Round-trip 2: user taste profile + subscriptions (1 query, or 0 if userId == null)
        UserTasteProfile tasteProfile = recommendRepository.findUserTasteProfile(userId);

        // Round-trip 3: bulk streaming availability for all candidates (0 queries if empty)
        if (!candidates.isEmpty()) {
            List<Long> candidateIds = new ArrayList<>(candidates.size());
            for (RecommendationCandidate candidate : candidates) {
                if (candidate.getMediaId() != null) {
                    candidateIds.add(candidate.getMediaId());
                }
            }
            if (!candidateIds.isEmpty()) {
                Map<Long, List<StreamingAvailability>> availabilityMap =
                        recommendRepository.findAvailabilityByMediaIds(candidateIds, userId);
                for (RecommendationCandidate candidate : candidates) {
                    Long mediaId = candidate.getMediaId();
                    if (mediaId != null) {
                        candidate.setAvailabilities(
                                availabilityMap.getOrDefault(mediaId, Collections.emptyList())
                        );
                    }
                }
            }
        }

        // Round-trip 4: dynamic catalog mood/genre options
        CatalogMoodOptions moodOptions = recommendRepository.findCatalogMoodOptions(normalizedMediaType);

        Set<String> ownedPlatforms = tasteProfile.getNormalizedOwnedPlatforms();
        Map<String, GenreAffinity> genreAffinityMap = tasteProfile.getGenreAffinityByNormalizedName();
        String topUserGenre = resolveTopUserGenre(tasteProfile);

        List<RecommendationPick> allScored = new ArrayList<>(candidates.size());
        for (RecommendationCandidate candidate : candidates) {
            if (candidate.getMedia() == null) {
                continue;
            }
            allScored.add(scoreCandidate(
                    candidate,
                    activeMood,
                    hasMoodFilter,
                    tasteProfile,
                    ownedPlatforms,
                    genreAffinityMap,
                    topUserGenre
            ));
        }

        Comparator<RecommendationPick> deterministicOrder = buildPickComparator();
        allScored.sort(deterministicOrder);

        List<RecommendationPick> rankedPool;
        int strictMoodMatchCount;
        boolean fallbackUsed = false;
        String fallbackNotice = null;

        if (hasMoodFilter) {
            List<RecommendationPick> primaryPicks = new ArrayList<>();
            List<RecommendationPick> fallbackPool = new ArrayList<>();
            for (RecommendationPick pick : allScored) {
                if (pick.isMoodMatched()) {
                    primaryPicks.add(pick);
                } else {
                    fallbackPool.add(pick);
                }
            }
            primaryPicks.sort(deterministicOrder);
            fallbackPool.sort(deterministicOrder);
            strictMoodMatchCount = primaryPicks.size();

            if (primaryPicks.size() >= PAGE_SIZE || fallbackPool.isEmpty()) {
                rankedPool = primaryPicks;
            } else {
                for (RecommendationPick fallbackPick : fallbackPool) {
                    markAsFallback(fallbackPick);
                }
                rankedPool = new ArrayList<>(primaryPicks.size() + fallbackPool.size());
                rankedPool.addAll(primaryPicks);
                rankedPool.addAll(fallbackPool);
                fallbackUsed = true;
                if (primaryPicks.isEmpty()) {
                    fallbackNotice = "No unwatched titles matched '" + activeMood
                            + "' within your constraints, so we filled your picks with the closest matches for your time.";
                } else {
                    fallbackNotice = "Only " + primaryPicks.size()
                            + (primaryPicks.size() == 1 ? " unwatched title matched '" : " unwatched titles matched '")
                            + activeMood + "'. Remaining slots show the closest matches for your time.";
                }
            }
        } else {
            rankedPool = allScored;
            strictMoodMatchCount = allScored.size();
        }

        for (int i = 0; i < rankedPool.size(); i++) {
            rankedPool.get(i).setRank(i + 1);
        }

        int totalCount = rankedPool.size();
        int effectiveOffset;
        int nextOffset;
        boolean hasMorePicks;
        boolean wrappedAround = false;
        List<RecommendationPick> pagePicks;
        int showingFrom = 0;
        int showingTo = 0;
        String emptyStateTitle = null;
        String emptyStateMessage = null;
        List<String> emptyStateSuggestions = List.of();

        if (totalCount == 0) {
            effectiveOffset = 0;
            nextOffset = 0;
            hasMorePicks = false;
            pagePicks = List.of();

            EmptyStateAdvice advice = buildEmptyStateAdvice(
                    normalizedMediaType,
                    normalizedMaxRuntime,
                    familySafeOnly,
                    hasMoodFilter,
                    tasteProfile
            );
            emptyStateTitle = advice.title();
            emptyStateMessage = advice.message();
            emptyStateSuggestions = advice.suggestions();
        } else {
            if (offset < 0) {
                effectiveOffset = 0;
            } else if (offset >= totalCount) {
                effectiveOffset = 0;
                wrappedAround = offset > 0;
            } else {
                effectiveOffset = offset;
            }

            int endIndex = Math.min(effectiveOffset + PAGE_SIZE, totalCount);
            pagePicks = new ArrayList<>(rankedPool.subList(effectiveOffset, endIndex));
            hasMorePicks = totalCount > PAGE_SIZE;
            nextOffset = (endIndex < totalCount) ? endIndex : 0;
            showingFrom = effectiveOffset + 1;
            showingTo = endIndex;
        }

        String currentPageUrl = buildCurrentPageUrl(
                activeMood,
                normalizedMaxRuntime,
                familySafeOnly,
                normalizedMediaType,
                effectiveOffset
        );

        return new TonightsPickResult(
                pagePicks,
                totalCount,
                strictMoodMatchCount,
                fallbackUsed,
                fallbackNotice,
                tasteProfile,
                moodOptions,
                activeMood,
                normalizedMaxRuntime,
                familySafeOnly,
                normalizedMediaType,
                effectiveOffset,
                nextOffset,
                showingFrom,
                showingTo,
                hasMorePicks,
                wrappedAround,
                emptyStateTitle,
                emptyStateMessage,
                emptyStateSuggestions,
                currentPageUrl
        );
    }

    public String buildCurrentPageUrl(String activeMood,
                                      Integer maxRuntime,
                                      boolean familySafeOnly,
                                      String mediaType,
                                      int offset) {
        UriComponentsBuilder builder = UriComponentsBuilder.fromPath("/tonights-pick");
        if (activeMood != null && !activeMood.isBlank()) {
            builder.queryParam("mood", activeMood.trim());
        }
        if (maxRuntime != null && maxRuntime > 0) {
            builder.queryParam("maxRuntime", maxRuntime);
        }
        if (familySafeOnly) {
            builder.queryParam("familySafe", true);
        }
        String normalizedType = normalizeMediaType(mediaType);
        if (!"MOVIE".equals(normalizedType)) {
            builder.queryParam("mediaType", normalizedType);
        }
        if (offset > 0) {
            builder.queryParam("offset", offset);
        }
        return builder.build().encode().toUriString();
    }

    public String resolvePosterUrl(String posterPath) {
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

    public boolean isSeriesType(String mediaType) {
        if (mediaType == null || mediaType.isBlank()) {
            return false;
        }
        String normalized = mediaType.trim().toUpperCase(Locale.ROOT);
        return "SERIES".equals(normalized) || "TV".equals(normalized);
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

    private RecommendationPick scoreCandidate(RecommendationCandidate candidate,
                                              String activeMood,
                                              boolean hasMoodFilter,
                                              UserTasteProfile tasteProfile,
                                              Set<String> ownedPlatforms,
                                              Map<String, GenreAffinity> genreAffinityMap,
                                              String topUserGenre) {
        MediaItem media = candidate.getMedia();
        boolean series = isSeriesType(media.getMediaType());
        List<String> vibeTagList = parseCommaTokens(media.getVibeTags());
        List<String> genreList = parseCommaTokens(media.getGenre());

        // 1. Mood component (0.0 .. 1.0)
        MoodEvaluation moodEval = hasMoodFilter
                ? evaluateMoodMatch(activeMood, vibeTagList, genreList)
                : new MoodEvaluation(0.0, false, null);

        // 2. Platform readiness component (0.0 .. 1.0)
        PlatformEvaluation platformEval = evaluatePlatformAvailability(
                candidate.getAvailabilities(),
                ownedPlatforms,
                tasteProfile.hasSubscriptions()
        );

        // 3. Personal taste component (0.0 .. 1.0)
        TasteEvaluation tasteEval = evaluateTasteAffinity(
                tasteProfile.isPersonalized(),
                genreList,
                genreAffinityMap,
                topUserGenre
        );

        // 4. Community rating component (0.0 .. 1.0)
        double communityUnit = evaluateCommunityScore(
                candidate.getCommunityAvgScore(),
                candidate.getCommunityReviewerCount()
        );

        // Dynamic weight normalization (base weights always sum to 100.0)
        boolean personalized = tasteProfile.isPersonalized();
        double moodWeight;
        double platformWeight;
        double tasteWeight;
        double communityWeight;

        if (hasMoodFilter && personalized) {
            moodWeight = 30.0;
            platformWeight = 25.0;
            tasteWeight = 25.0;
            communityWeight = 20.0;
        } else if (hasMoodFilter) {
            moodWeight = 40.0;
            platformWeight = 32.0;
            tasteWeight = 0.0;
            communityWeight = 28.0;
        } else if (personalized) {
            moodWeight = 0.0;
            platformWeight = 35.0;
            tasteWeight = 38.0;
            communityWeight = 27.0;
        } else {
            moodWeight = 0.0;
            platformWeight = 52.0;
            tasteWeight = 0.0;
            communityWeight = 48.0;
        }

        double moodPoints = roundTwoDecimals(moodEval.unitScore() * moodWeight);
        double platformPoints = roundTwoDecimals(platformEval.unitScore() * platformWeight);
        double tastePoints = roundTwoDecimals(tasteEval.unitScore() * tasteWeight);
        double communityPoints = roundTwoDecimals(communityUnit * communityWeight);

        boolean inWatchlist = candidate.isInWatchlist();
        double watchlistBonus = inWatchlist ? WATCHLIST_SYNERGY_BONUS : 0.0;

        double rawTotal = clamp(
                (moodEval.unitScore() * moodWeight)
                        + (platformEval.unitScore() * platformWeight)
                        + (tasteEval.unitScore() * tasteWeight)
                        + (communityUnit * communityWeight)
                        + watchlistBonus,
                0.0,
                100.0
        );
        double totalScore = roundOneDecimal(rawTotal);
        int matchPercent = (int) Math.round(rawTotal);

        RecommendationPick pick = new RecommendationPick();
        pick.setMedia(media);
        pick.setResolvedPosterUrl(resolvePosterUrl(media.getPosterPath()));
        pick.setSeries(series);
        pick.setFormattedRuntime(formatRuntime(media.getRuntimeMinutes(), series));
        pick.setVibeTagList(vibeTagList);
        pick.setCommunityAvgScore(candidate.getCommunityAvgScore());
        pick.setCommunityReviewerCount(candidate.getCommunityReviewerCount());
        pick.setAvailabilities(platformEval.allAvailabilities());
        pick.setOwnedAvailabilities(platformEval.ownedAvailabilities());
        pick.setAvailableOnOwnedSubscription(platformEval.availableOnOwnedSubscription());
        pick.setFreeToWatch(platformEval.freeToWatch());
        pick.setCheapestPaidPrice(platformEval.cheapestPaidPrice());
        pick.setInWatchlist(inWatchlist);

        pick.setMoodMatched(moodEval.matched());
        pick.setMoodScore(moodPoints);
        pick.setSubscriptionScore(platformPoints);
        pick.setTasteScore(tastePoints);
        pick.setCommunityScore(communityPoints);
        pick.setMatchScore(totalScore);
        pick.setMatchPercent(matchPercent);

        pick.setMatchReasons(buildReasonChips(
                media,
                series,
                activeMood,
                inWatchlist,
                moodEval,
                platformEval,
                tasteEval,
                candidate.getCommunityAvgScore(),
                candidate.getCommunityReviewerCount()
        ));

        return pick;
    }

    private MoodEvaluation evaluateMoodMatch(String activeMood,
                                             List<String> vibeTags,
                                             List<String> genres) {
        String normalizedQuery = activeMood.toLowerCase(Locale.ROOT);
        List<String> allTokens = new ArrayList<>(vibeTags.size() + genres.size());
        allTokens.addAll(vibeTags);
        allTokens.addAll(genres);

        for (String token : allTokens) {
            if (token.equalsIgnoreCase(activeMood)) {
                return new MoodEvaluation(1.0, true, token);
            }
        }

        for (String token : allTokens) {
            String normalizedToken = token.toLowerCase(Locale.ROOT);
            if (normalizedToken.contains(normalizedQuery) || normalizedQuery.contains(normalizedToken)) {
                return new MoodEvaluation(0.85, true, token);
            }
        }

        Set<String> queryWords = splitSignificantWords(normalizedQuery);
        if (!queryWords.isEmpty()) {
            for (String token : allTokens) {
                Set<String> tokenWords = splitSignificantWords(token.toLowerCase(Locale.ROOT));
                for (String qw : queryWords) {
                    if (tokenWords.contains(qw)) {
                        return new MoodEvaluation(0.65, true, token);
                    }
                }
            }
        }

        return new MoodEvaluation(0.0, false, null);
    }

    private PlatformEvaluation evaluatePlatformAvailability(List<StreamingAvailability> rawAvailabilities,
                                                            Set<String> ownedPlatforms,
                                                            boolean userHasSubscriptions) {
        List<StreamingAvailability> availabilities = deduplicateAvailabilities(rawAvailabilities);
        List<StreamingAvailability> ownedList = new ArrayList<>();

        boolean hasOwnedSubOrFree = false;
        boolean hasFree = false;
        boolean hasAnySubscription = false;
        boolean hasOwnedPaid = false;
        boolean hasAnyPaid = false;
        String primaryIncludedPlatform = null;
        String primaryFreePlatform = null;
        BigDecimal cheapestPaidPrice = null;

        for (StreamingAvailability sa : availabilities) {
            String platform = sa.getPlatformName() != null ? sa.getPlatformName().trim() : "";
            String normalizedPlatform = platform.toLowerCase(Locale.ROOT);
            boolean owned = !normalizedPlatform.isEmpty() && ownedPlatforms.contains(normalizedPlatform);
            sa.setOwnedByUser(owned);

            String access = sa.getAccessType() != null
                    ? sa.getAccessType().trim().toUpperCase(Locale.ROOT)
                    : "";
            sa.setAccessType(access);

            if (owned) {
                ownedList.add(sa);
            }

            if ("FREE".equals(access)) {
                hasFree = true;
                if (primaryFreePlatform == null && !platform.isEmpty()) {
                    primaryFreePlatform = platform;
                }
                if (owned) {
                    hasOwnedSubOrFree = true;
                    if (primaryIncludedPlatform == null && !platform.isEmpty()) {
                        primaryIncludedPlatform = platform;
                    }
                }
            } else if ("SUBSCRIPTION".equals(access)) {
                hasAnySubscription = true;
                if (owned) {
                    hasOwnedSubOrFree = true;
                    if (primaryIncludedPlatform == null && !platform.isEmpty()) {
                        primaryIncludedPlatform = platform;
                    }
                }
            } else if ("RENT".equals(access) || "BUY".equals(access)) {
                hasAnyPaid = true;
                if (owned) {
                    hasOwnedPaid = true;
                }
                if (sa.getPrice() != null) {
                    if (cheapestPaidPrice == null || sa.getPrice().compareTo(cheapestPaidPrice) < 0) {
                        cheapestPaidPrice = sa.getPrice();
                    }
                }
            }
        }

        availabilities.sort(buildAvailabilityComparator());
        ownedList.sort(buildAvailabilityComparator());

        double unitScore;
        if (userHasSubscriptions) {
            if (hasOwnedSubOrFree) {
                unitScore = 1.00;
            } else if (hasFree) {
                unitScore = 0.82;
            } else if (hasOwnedPaid) {
                unitScore = 0.55;
            } else if (hasAnyPaid) {
                boolean budgetRent = cheapestPaidPrice != null
                        && cheapestPaidPrice.compareTo(new BigDecimal("4.99")) <= 0;
                unitScore = 0.35 + (budgetRent ? 0.05 : 0.0);
            } else if (hasAnySubscription) {
                unitScore = 0.25;
            } else {
                unitScore = 0.15;
            }
        } else {
            if (hasFree) {
                unitScore = 0.95;
            } else if (hasAnySubscription) {
                unitScore = 0.75;
            } else if (hasAnyPaid) {
                unitScore = 0.50;
            } else {
                unitScore = 0.30;
            }
        }

        return new PlatformEvaluation(
                unitScore,
                availabilities,
                ownedList,
                hasOwnedSubOrFree,
                hasFree,
                primaryIncludedPlatform,
                primaryFreePlatform,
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
        return Comparator.comparingInt(RecommendationService::availabilityDisplayPriority)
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

    private TasteEvaluation evaluateTasteAffinity(boolean personalized,
                                                  List<String> candidateGenres,
                                                  Map<String, GenreAffinity> affinityMap,
                                                  String topUserGenre) {
        if (!personalized || affinityMap.isEmpty()) {
            return new TasteEvaluation(0.0, null, null, false);
        }

        GenreAffinity bestMatch = null;
        for (String genre : candidateGenres) {
            GenreAffinity candidateAffinity = affinityMap.get(genre.toLowerCase(Locale.ROOT));
            if (candidateAffinity != null) {
                if (bestMatch == null || candidateAffinity.getAvgScore() > bestMatch.getAvgScore()) {
                    bestMatch = candidateAffinity;
                }
            }
        }

        if (bestMatch == null) {
            return new TasteEvaluation(NEUTRAL_TASTE_SCORE, null, null, false);
        }

        double confidenceNudge = 0.0;
        if (bestMatch.getAvgScore() >= 7.0) {
            if (bestMatch.getWatchCount() >= 4) {
                confidenceNudge = 0.07;
            } else if (bestMatch.getWatchCount() >= 2) {
                confidenceNudge = 0.04;
            }
        }

        double unitScore = clamp((bestMatch.getAvgScore() / 10.0) + confidenceNudge, 0.0, 1.0);
        boolean isTopGenre = topUserGenre != null && topUserGenre.equalsIgnoreCase(bestMatch.getGenre());
        return new TasteEvaluation(unitScore, bestMatch.getGenre(), bestMatch.getAvgScore(), isTopGenre);
    }

    private double evaluateCommunityScore(Double communityAvgScore, int reviewerCount) {
        if (communityAvgScore == null || reviewerCount <= 0) {
            return NEUTRAL_COMMUNITY_SCORE;
        }
        double bayesianTenScale = ((communityAvgScore * reviewerCount) + BAYESIAN_PRIOR_MEAN)
                / (reviewerCount + 1.0);
        return clamp(bayesianTenScale / 10.0, 0.0, 1.0);
    }

    private List<String> buildReasonChips(MediaItem media,
                                          boolean series,
                                          String activeMood,
                                          boolean inWatchlist,
                                          MoodEvaluation moodEval,
                                          PlatformEvaluation platformEval,
                                          TasteEvaluation tasteEval,
                                          Double communityAvgScore,
                                          int communityReviewerCount) {
        Set<String> reasons = new LinkedHashSet<>();

        if (moodEval.matched()) {
            reasons.add("Matches " + activeMood);
        }

        if (inWatchlist) {
            reasons.add("On Your Watchlist");
        }

        if (platformEval.availableOnOwnedSubscription() && platformEval.primaryIncludedPlatform() != null) {
            reasons.add("Included on " + platformEval.primaryIncludedPlatform());
        } else if (platformEval.freeToWatch() && platformEval.primaryFreePlatform() != null) {
            reasons.add("Free on " + platformEval.primaryFreePlatform());
        } else if (platformEval.cheapestPaidPrice() != null) {
            reasons.add("Rent/Buy from $" + formatPrice(platformEval.cheapestPaidPrice()));
        }

        if (tasteEval.matchedGenre() != null && tasteEval.avgScore() != null && tasteEval.avgScore() >= 7.0) {
            if (tasteEval.isTopGenre()) {
                reasons.add("Your top genre: " + tasteEval.matchedGenre());
            } else {
                reasons.add("You rate " + tasteEval.matchedGenre() + " " + formatScore(tasteEval.avgScore()) + "/10");
            }
        }

        if (communityAvgScore != null && communityReviewerCount > 0) {
            reasons.add("Community " + formatScore(communityAvgScore) + "/10");
        }

        if (reasons.size() < 2) {
            if (media.isFamilySafe()) {
                reasons.add("Family-safe pick");
            }
        }
        if (reasons.size() < 2 && media.getRuntimeMinutes() > 0) {
            reasons.add("Fits your time (" + formatRuntime(media.getRuntimeMinutes(), series) + ")");
        }
        if (reasons.size() < 2 && media.getGenre() != null && !media.getGenre().isBlank()) {
            reasons.add(media.getGenre().trim() + " spotlight");
        }

        List<String> result = new ArrayList<>(reasons);
        if (result.size() > MAX_REASON_CHIPS) {
            return new ArrayList<>(result.subList(0, MAX_REASON_CHIPS));
        }
        return result;
    }

    private void markAsFallback(RecommendationPick pick) {
        pick.setFallbackPick(true);
        pick.setFallbackLabel(FALLBACK_LABEL);

        List<String> updatedReasons = new ArrayList<>();
        updatedReasons.add(FALLBACK_LABEL);
        for (String existing : pick.getMatchReasons()) {
            if (!FALLBACK_LABEL.equalsIgnoreCase(existing) && updatedReasons.size() < MAX_REASON_CHIPS) {
                updatedReasons.add(existing);
            }
        }
        pick.setMatchReasons(updatedReasons);
    }

    private Comparator<RecommendationPick> buildPickComparator() {
        return Comparator.comparingDouble(RecommendationPick::getMatchScore).reversed()
                .thenComparing(RecommendationPick::isAvailableOnOwnedSubscription, Comparator.reverseOrder())
                .thenComparing(RecommendationPick::isInWatchlist, Comparator.reverseOrder())
                .thenComparing(
                        RecommendationPick::getCommunityAvgScore,
                        Comparator.nullsLast(Comparator.reverseOrder())
                )
                .thenComparing(RecommendationPick::getCommunityReviewerCount, Comparator.reverseOrder())
                .thenComparingInt(pick -> pick.getMedia() != null ? pick.getMedia().getRuntimeMinutes() : Integer.MAX_VALUE)
                .thenComparing(
                        pick -> pick.getMedia() != null && pick.getMedia().getTitle() != null
                                ? pick.getMedia().getTitle()
                                : "",
                        String.CASE_INSENSITIVE_ORDER
                )
                .thenComparing(
                        pick -> pick.getMedia() != null && pick.getMedia().getId() != null
                                ? pick.getMedia().getId()
                                : Long.MAX_VALUE
                );
    }

    private EmptyStateAdvice buildEmptyStateAdvice(String mediaType,
                                                     Integer maxRuntime,
                                                     boolean familySafeOnly,
                                                     boolean hasMoodFilter,
                                                     UserTasteProfile tasteProfile) {
        List<String> suggestions = new ArrayList<>();
        if (maxRuntime != null) {
            suggestions.add("Increase or clear your max runtime cap (" + maxRuntime + "m).");
        }
        if (familySafeOnly) {
            suggestions.add("Switch from Family-Safe Only to Solo / Any Audience.");
        }
        if (!"BOTH".equals(mediaType)) {
            suggestions.add("Try switching format to Both (Movies & Series).");
        }
        if (hasMoodFilter) {
            suggestions.add("Reset the mood chip to Any Mood.");
        }
        if (suggestions.isEmpty() && tasteProfile.isPersonalized()) {
            suggestions.add("Import more movies or TV shows via TMDB Search to expand your unwatched pool.");
        }

        String title;
        String message;
        if (maxRuntime != null || familySafeOnly) {
            title = "No unwatched titles fit these hard constraints";
            message = "Every unwatched title in your catalog was outside your runtime or audience settings.";
        } else if ("SERIES".equals(mediaType)) {
            title = "No unwatched TV series available";
            message = "You have already reviewed all series currently matching your filters.";
        } else {
            title = "You've reviewed all matching titles";
            message = "There are no unwatched titles left in this view right now.";
        }
        return new EmptyStateAdvice(title, message, suggestions);
    }

    private String resolveTopUserGenre(UserTasteProfile profile) {
        if (profile == null || profile.getGenreAffinities().isEmpty()) {
            return null;
        }
        GenreAffinity first = profile.getGenreAffinities().get(0);
        return first != null ? first.getGenre() : null;
    }

    private String normalizeMood(String mood) {
        if (mood == null || mood.isBlank()) {
            return "";
        }
        String trimmed = mood.trim();
        if ("ANY".equalsIgnoreCase(trimmed) || "ALL".equalsIgnoreCase(trimmed)) {
            return "";
        }
        return trimmed;
    }

    private String normalizeMediaType(String mediaType) {
        if (mediaType == null || mediaType.isBlank()) {
            return "MOVIE";
        }
        String normalized = mediaType.trim().toUpperCase(Locale.ROOT);
        if ("SERIES".equals(normalized) || "TV".equals(normalized)) {
            return "SERIES";
        }
        if ("BOTH".equals(normalized) || "ALL".equals(normalized)) {
            return "BOTH";
        }
        return "MOVIE";
    }

    private Set<String> splitSignificantWords(String text) {
        Set<String> words = new LinkedHashSet<>();
        if (text == null || text.isBlank()) {
            return words;
        }
        for (String part : text.split("[^\\p{Alnum}]+")) {
            if (part.length() >= 3) {
                words.add(part);
            }
        }
        return words;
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

    private double roundTwoDecimals(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    private double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    private record MoodEvaluation(double unitScore, boolean matched, String matchedToken) {
    }

    private record PlatformEvaluation(double unitScore,
                                      List<StreamingAvailability> allAvailabilities,
                                      List<StreamingAvailability> ownedAvailabilities,
                                      boolean availableOnOwnedSubscription,
                                      boolean freeToWatch,
                                      String primaryIncludedPlatform,
                                      String primaryFreePlatform,
                                      BigDecimal cheapestPaidPrice) {
    }

    private record TasteEvaluation(double unitScore,
                                   String matchedGenre,
                                   Double avgScore,
                                   boolean isTopGenre) {
    }

    private record EmptyStateAdvice(String title, String message, List<String> suggestions) {
    }

    /**
     * Full ViewModel payload returned by {@link RecommendationService#getTonightsPicks}.
     */
    public static class TonightsPickResult {
        private final List<RecommendationPick> picks;
        private final int totalMatchingCount;
        private final int strictMoodMatchCount;
        private final boolean fallbackUsed;
        private final String fallbackNotice;
        private final UserTasteProfile tasteProfile;
        private final CatalogMoodOptions moodOptions;
        private final String activeMood;
        private final Integer maxRuntime;
        private final boolean familySafe;
        private final String mediaType;
        private final int offset;
        private final int nextOffset;
        private final int showingFrom;
        private final int showingTo;
        private final boolean hasMorePicks;
        private final boolean wrappedAround;
        private final String emptyStateTitle;
        private final String emptyStateMessage;
        private final List<String> emptyStateSuggestions;
        private final String currentPageUrl;

        public TonightsPickResult(List<RecommendationPick> picks,
                                  int totalMatchingCount,
                                  int strictMoodMatchCount,
                                  boolean fallbackUsed,
                                  String fallbackNotice,
                                  UserTasteProfile tasteProfile,
                                  CatalogMoodOptions moodOptions,
                                  String activeMood,
                                  Integer maxRuntime,
                                  boolean familySafe,
                                  String mediaType,
                                  int offset,
                                  int nextOffset,
                                  int showingFrom,
                                  int showingTo,
                                  boolean hasMorePicks,
                                  boolean wrappedAround,
                                  String emptyStateTitle,
                                  String emptyStateMessage,
                                  List<String> emptyStateSuggestions,
                                  String currentPageUrl) {
            this.picks = picks != null ? picks : List.of();
            this.totalMatchingCount = totalMatchingCount;
            this.strictMoodMatchCount = strictMoodMatchCount;
            this.fallbackUsed = fallbackUsed;
            this.fallbackNotice = fallbackNotice;
            this.tasteProfile = tasteProfile;
            this.moodOptions = moodOptions;
            this.activeMood = activeMood != null ? activeMood : "";
            this.maxRuntime = maxRuntime;
            this.familySafe = familySafe;
            this.mediaType = mediaType;
            this.offset = offset;
            this.nextOffset = nextOffset;
            this.showingFrom = showingFrom;
            this.showingTo = showingTo;
            this.hasMorePicks = hasMorePicks;
            this.wrappedAround = wrappedAround;
            this.emptyStateTitle = emptyStateTitle;
            this.emptyStateMessage = emptyStateMessage;
            this.emptyStateSuggestions = emptyStateSuggestions != null ? emptyStateSuggestions : List.of();
            this.currentPageUrl = currentPageUrl != null ? currentPageUrl : "/tonights-pick";
        }

        public List<RecommendationPick> getPicks() {
            return picks;
        }

        public int getTotalMatchingCount() {
            return totalMatchingCount;
        }

        public int getStrictMoodMatchCount() {
            return strictMoodMatchCount;
        }

        public boolean isFallbackUsed() {
            return fallbackUsed;
        }

        public String getFallbackNotice() {
            return fallbackNotice;
        }

        public UserTasteProfile getTasteProfile() {
            return tasteProfile;
        }

        public CatalogMoodOptions getMoodOptions() {
            return moodOptions;
        }

        public String getActiveMood() {
            return activeMood;
        }

        public Integer getMaxRuntime() {
            return maxRuntime;
        }

        public boolean isFamilySafe() {
            return familySafe;
        }

        public String getMediaType() {
            return mediaType;
        }

        public int getOffset() {
            return offset;
        }

        public int getNextOffset() {
            return nextOffset;
        }

        public int getShowingFrom() {
            return showingFrom;
        }

        public int getShowingTo() {
            return showingTo;
        }

        public boolean isHasMorePicks() {
            return hasMorePicks;
        }

        public boolean isWrappedAround() {
            return wrappedAround;
        }

        public String getEmptyStateTitle() {
            return emptyStateTitle;
        }

        public String getEmptyStateMessage() {
            return emptyStateMessage;
        }

        public List<String> getEmptyStateSuggestions() {
            return emptyStateSuggestions;
        }

        public String getCurrentPageUrl() {
            return currentPageUrl;
        }
    }
}
