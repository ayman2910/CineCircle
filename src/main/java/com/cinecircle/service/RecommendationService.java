package com.cinecircle.service;

import com.cinecircle.model.AdvisoryViewModels.TriggerStatus;
import com.cinecircle.model.CatalogMoodOptions;
import com.cinecircle.model.ChallengeViewModels.ChallengeMetric;
import com.cinecircle.model.ChallengeViewModels.CriterionRow;
import com.cinecircle.model.MediaItem;
import com.cinecircle.model.RecommendationCandidate;
import com.cinecircle.model.RecommendationPick;
import com.cinecircle.model.RecommendationPick.ScoreBreakdown;
import com.cinecircle.model.RecommendationRequest;
import com.cinecircle.model.StreamingAvailability;
import com.cinecircle.model.UserTasteProfile;
import com.cinecircle.model.UserTasteProfile.GenreAffinity;
import com.cinecircle.model.UserTasteProfile.SignalAffinity;
import com.cinecircle.repository.RecommendRepository;
import com.cinecircle.repository.RecommendRepository.ActiveChallengeRule;
import org.springframework.stereotype.Service;
import org.springframework.web.util.UriComponentsBuilder;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 3-question concierge engine, non-monotonous 4-pillar scorer, and deterministic curated trio
 * builder for Feature F03 ("What Should I Watch Tonight?").
 */
@Service
public class RecommendationService {

    public static final int PAGE_SIZE = 3;
    public static final int MAX_MOOD_SELECTIONS = 3;
    public static final int MAX_GENRE_SELECTIONS = 3;
    public static final String TMDB_IMAGE_BASE = "https://image.tmdb.org/t/p/w500";
    public static final double WATCHLIST_SYNERGY_BONUS = 5.0;
    public static final double CHALLENGE_SYNERGY_BONUS = 4.0;
    public static final List<Integer> RUNTIME_PRESETS = List.of(90, 120, 150, 180);
    public static final List<String> MEDIA_TYPE_OPTIONS = List.of("MOVIE", "SERIES", "BOTH");
    public static final String FALLBACK_LABEL = "Closest Fit";

    private static final double TMDB_PRIOR_VOTES = 250.0;
    private static final double TMDB_PRIOR_MEAN = 6.6;
    private static final double DIRECTOR_CAST_MAX_POINTS = 5.0;
    private static final int MAX_REASON_CHIPS = 4;
    private static final Pattern TRAILER_KEY_PATTERN = Pattern.compile("^[A-Za-z0-9_-]{6,32}$");

    private static final Set<String> KID_SAFE_CERTS = Set.of(
            "G", "PG", "TV-Y", "TV-Y7", "TV-Y7-FV", "TV-G", "TV-PG", "U", "UA 7+", "U/A 7+"
    );
    private static final Set<String> PARENT_FRIENDLY_CERTS = Set.of(
            "G", "PG", "PG-13", "TV-Y", "TV-Y7", "TV-Y7-FV", "TV-G", "TV-PG", "TV-14",
            "U", "UA", "UA 7+", "U/A 7+", "UA 13+", "U/A 13+", "12", "12A"
    );
    private static final Set<String> MATURE_CERTS = Set.of(
            "R", "NC-17", "TV-MA", "A", "18", "18+", "X"
    );
    private static final Set<String> UNRATED_CERTS = Set.of(
            "NR", "NOT RATED", "UNRATED", "N/A"
    );

    public record CuratedMood(
            String key,
            String title,
            String subtitle,
            String iconKey,
            List<String> vibeTokens,
            List<String> genreTokens,
            List<String> keywordTokens
    ) {}

    public record ChoiceOption(String key, String title, String subtitle, String badge, String iconKey) {}

    public record FilterOption(String code, String label) {}

    public static final List<CuratedMood> CURATED_MOODS = List.of(
            new CuratedMood("edge-of-seat", "Edge of My Seat", "Tense, gripping & fast-paced twists", "bolt",
                    List.of("Fast-Paced Thriller", "Edge of Your Seat", "Gripping", "Binge-Worthy"),
                    List.of("Thriller", "Suspense"),
                    List.of("twist", "suspense", "chase", "survival", "conspiracy", "hostage", "escape")),
            new CuratedMood("cozy", "Cozy & Feel-Good", "Warm, comforting & easy to unwind to", "sun",
                    List.of("Feel-Good", "Comfort Watch", "Slice of Life", "Feel-Good Road Trip", "Friendship", "Family Night"),
                    List.of("Family"),
                    List.of("feel good", "friendship", "family", "road trip", "slice of life", "uplifting", "wholesome")),
            new CuratedMood("laugh", "Make Me Laugh", "Witty, playful & upbeat energy", "smile",
                    List.of("Laugh Out Loud", "Feel-Good Road Trip"),
                    List.of("Comedy"),
                    List.of("comedy", "buddy", "satire", "parody", "funny", "hilarious", "witty")),
            new CuratedMood("mind-bending", "Mind-Bending & Clever", "Smart plots, mysteries & puzzles", "compass",
                    List.of("Smart Plot", "Whodunit", "Psychological"),
                    List.of("Mystery"),
                    List.of("time travel", "heist", "mind", "detective", "mystery", "puzzle", "plot twist", "psychological")),
            new CuratedMood("emotional", "Emotional & Deep", "Moving, character-driven stories", "heart",
                    List.of("Heartwarming", "Slice of Life", "Smart Plot"),
                    List.of("Drama"),
                    List.of("coming of age", "grief", "redemption", "biography", "emotional", "family drama", "period")),
            new CuratedMood("spectacle", "Big Spectacle & Adventure", "Epic worlds, action & high energy", "flame",
                    List.of("Epic", "Fast-Paced Action", "Hype", "Edge of Your Seat"),
                    List.of("Action", "Adventure", "Sci-Fi", "Fantasy"),
                    List.of("superhero", "space", "quest", "epic", "battle", "dystopia", "martial arts")),
            new CuratedMood("dark-eerie", "Dark & Eerie", "Chills, shadows & unsettling thrills", "moon",
                    List.of("Psychological", "Supernatural", "Gripping"),
                    List.of("Horror", "Crime"),
                    List.of("haunted", "ghost", "murder", "serial killer", "vampire", "supernatural", "occult", "noir")),
            new CuratedMood("romance", "Heartwarming Romance", "Love stories, chemistry & tenderness", "sparkles",
                    List.of("Heartwarming", "Comfort Watch"),
                    List.of("Romance"),
                    List.of("romance", "love", "wedding", "rom-com", "relationship", "first love"))
    );

    private static final Map<String, CuratedMood> MOOD_BY_KEY = buildMoodMap();

    public static final List<ChoiceOption> COMMITMENT_OPTIONS = List.of(
            new ChoiceOption("QUICK_MOVIE", "Quick Movie", "Crisp feature that wraps up early", "Under 1h 40m", "clock"),
            new ChoiceOption("STANDARD_MOVIE", "Classic Movie Night", "Sweet-spot full movie experience", "Up to 2h 15m", "film"),
            new ChoiceOption("EPIC_MOVIE", "Epic Movie", "All night free — bring on the big runtimes", "No time limit", "sparkles"),
            new ChoiceOption("FINISHED_SERIES", "Finished Series / Miniseries", "Complete TV story you can actually finish", "Ended / Mini", "check"),
            new ChoiceOption("ANY_SERIES", "Any Bingeable Series", "Start a great ongoing or finished show", "TV Series", "tv"),
            new ChoiceOption("OPEN", "Open to Anything", "Movies or TV series, any length", "Flexible", "compass")
    );

    public static final List<ChoiceOption> COMPANY_OPTIONS = List.of(
            new ChoiceOption("SOLO", "Just Me", "Full catalog unlocked — anything goes", "Unfiltered", "user"),
            new ChoiceOption("FRIENDS_DATE", "Friends / Date Night", "Crowd-pleasing energy, strong hooks & buzz", "High Appeal", "users"),
            new ChoiceOption("PARENTS", "With Parents", "Family-safe & avoids flagged awkward scenes", "Safe Room", "shield"),
            new ChoiceOption("FAMILY_KIDS", "Family & Kids", "Strictly kid-friendly — no scares or heavy violence", "Kid-Safe", "heart"),
            new ChoiceOption("LATE_NIGHT", "Late-Night Chill", "Easygoing intensity — no horror, jump scares or gore", "Low Stress", "moon")
    );

    public static final List<FilterOption> LANGUAGE_OPTIONS = List.of(
            new FilterOption("bn", "Bangla"),
            new FilterOption("en", "English"),
            new FilterOption("hi", "Hindi"),
            new FilterOption("ja", "Japanese"),
            new FilterOption("ko", "Korean"),
            new FilterOption("fr", "French"),
            new FilterOption("es", "Spanish")
    );

    public static final List<FilterOption> ERA_OPTIONS = List.of(
            new FilterOption("RECENT", "Recent (2020+)"),
            new FilterOption("MODERN", "2000s–2010s"),
            new FilterOption("CLASSIC", "Classic (<= 1999)")
    );

    private static final Map<String, String> LANGUAGE_LABELS = buildLanguageLabelMap();

    private final RecommendRepository recommendRepository;

    public RecommendationService(RecommendRepository recommendRepository) {
        this.recommendRepository = recommendRepository;
    }

    /**
     * Quiz-entry fast path: runs only 2 tiny queries (taste context + catalog genres), zero candidate scan.
     */
    public TonightsPickResult loadQuizSetup(Long userId, RecommendationRequest prefill) {
        RecommendationRequest norm = normalizeRequest(prefill);
        UserTasteProfile tasteProfile = recommendRepository.findUserTasteProfile(userId);
        CatalogMoodOptions moodOptions = recommendRepository.findCatalogMoodOptions("BOTH");
        return TonightsPickResult.quizMode(norm, tasteProfile, moodOptions);
    }

    /**
     * Backward-compatible 6-arg overload mapping legacy URL/test calls into the new concierge engine.
     */
    public TonightsPickResult getTonightsPicks(Long userId,
                                               String mood,
                                               Integer maxRuntime,
                                               boolean familySafeOnly,
                                               String mediaType,
                                               int offset) {
        RecommendationRequest req = new RecommendationRequest();
        req.setSubmitted(true);
        if (mood != null && !mood.isBlank()) {
            String trimmed = mood.trim();
            if (!"ANY".equalsIgnoreCase(trimmed) && !"ALL".equalsIgnoreCase(trimmed)) {
                CuratedMood matchedPreset = findCuratedMoodByKeyOrTitle(trimmed);
                if (matchedPreset != null) {
                    req.setMoods(List.of(matchedPreset.key()));
                } else {
                    req.setGenres(List.of(trimmed));
                    req.setMood(trimmed);
                }
            }
        }
        String normType = normalizeMediaType(mediaType);
        if ("SERIES".equals(normType)) {
            req.setCommitment("ANY_SERIES");
        } else if ("BOTH".equals(normType)) {
            req.setCommitment("OPEN");
        } else if (maxRuntime != null && maxRuntime <= 100) {
            req.setCommitment("QUICK_MOVIE");
        } else if (maxRuntime != null && maxRuntime <= 135) {
            req.setCommitment("STANDARD_MOVIE");
        } else {
            req.setCommitment("EPIC_MOVIE");
        }
        req.setCustomMaxRuntime(maxRuntime);
        req.setCompany(familySafeOnly ? "PARENTS" : "SOLO");
        req.setOffset(offset);
        return getTonightsPicks(userId, req);
    }

    /**
     * Runs the 3-RTT concierge recommendation pipeline: filtered candidates + F15 tallies +
     * inline availability, multi-dimensional taste profile, and active joined F20 challenge criteria.
     */
    public TonightsPickResult getTonightsPicks(Long userId, RecommendationRequest rawRequest) {
        RecommendationRequest req = normalizeRequest(rawRequest);
        if (req.isSurpriseMode()) {
            req.setMoods(List.of());
            req.setGenres(List.of());
            req.setMood("");
            req.setCommitment("OPEN");
            req.setCustomMaxRuntime(null);
            req.setCompany("SOLO");
        }

        CommitmentSpec commitmentSpec = resolveCommitment(req.getCommitment(), req.getCustomMaxRuntime());
        boolean hasExtraSqlFilters = commitmentSpec.finishedSeriesOnly()
                || !req.getLanguage().isEmpty()
                || !req.getEra().isEmpty()
                || req.isOnlyOwnedSubscriptions();

        // RTT 1: filtered unwatched candidates + inline pre-deduped availability + F15 tallies
        List<RecommendationCandidate> rawCandidates = hasExtraSqlFilters
                ? recommendRepository.findUnwatchedCandidates(
                        userId,
                        commitmentSpec.mediaType(),
                        commitmentSpec.effectiveMaxRuntime(),
                        false,
                        commitmentSpec.finishedSeriesOnly(),
                        req.getLanguage(),
                        req.getEra(),
                        req.isOnlyOwnedSubscriptions())
                : recommendRepository.findUnwatchedCandidates(
                        userId,
                        commitmentSpec.mediaType(),
                        commitmentSpec.effectiveMaxRuntime(),
                        false);

        // RTT 2: multi-dimensional user taste profile + owned subscriptions
        UserTasteProfile tasteProfile = recommendRepository.findUserTasteProfile(userId);

        // Fallback availability hydration ONLY for stubbed tests whose candidates weren't inline-hydrated
        List<Long> unhydratedIds = new ArrayList<>();
        for (RecommendationCandidate c : rawCandidates) {
            if (c.getMediaId() != null && !c.isAvailabilityHydrated()) {
                unhydratedIds.add(c.getMediaId());
            }
        }
        if (!unhydratedIds.isEmpty()) {
            Map<Long, List<StreamingAvailability>> availabilityMap =
                    recommendRepository.findAvailabilityByMediaIds(unhydratedIds, userId);
            for (RecommendationCandidate c : rawCandidates) {
                if (c.getMediaId() != null && !c.isAvailabilityHydrated()) {
                    c.setAvailabilities(availabilityMap.getOrDefault(c.getMediaId(), Collections.emptyList()));
                    c.setAvailabilityHydrated(true);
                }
            }
        }

        // RTT 3: active joined F20 challenge criteria (0 overhead if user has no active challenges)
        List<ActiveChallengeRule> activeChallenges = recommendRepository.findJoinedActiveChallengeCriteria(userId);

        // Hard room safety filter (Q3) — never violated even in fallback
        List<RecommendationCandidate> safeCandidates = new ArrayList<>(rawCandidates.size());
        for (RecommendationCandidate candidate : rawCandidates) {
            if (candidate.getMedia() != null && passesCompanySafety(candidate, req.getCompany())) {
                safeCandidates.add(candidate);
            }
        }

        Set<String> ownedPlatforms = tasteProfile.getNormalizedOwnedPlatforms();
        Map<String, GenreAffinity> genreAffinityMap = tasteProfile.getGenreAffinityByNormalizedName();
        Map<String, SignalAffinity> languageAffinityMap = tasteProfile.getLanguageAffinityMap();
        Map<String, SignalAffinity> directorAffinityMap = tasteProfile.getDirectorAffinityMap();
        Map<String, SignalAffinity> actorAffinityMap = tasteProfile.getActorAffinityMap();
        String topUserGenre = resolveTopUserGenre(tasteProfile);

        List<CuratedMood> selectedMoodPresets = resolveSelectedMoods(req.getMoods());
        List<String> selectedGenres = req.getGenres();
        boolean hasVibeOrGenreFilter = !selectedMoodPresets.isEmpty() || !selectedGenres.isEmpty();

        List<ScoredItem> strictItems = new ArrayList<>();
        List<ScoredItem> fallbackItems = new ArrayList<>();

        for (RecommendationCandidate candidate : safeCandidates) {
            ScoredItem scored = scoreCandidate(
                    candidate,
                    req,
                    commitmentSpec,
                    selectedMoodPresets,
                    selectedGenres,
                    hasVibeOrGenreFilter,
                    tasteProfile,
                    ownedPlatforms,
                    genreAffinityMap,
                    languageAffinityMap,
                    directorAffinityMap,
                    actorAffinityMap,
                    topUserGenre,
                    activeChallenges
            );
            if (!hasVibeOrGenreFilter || scored.strictMatched()) {
                strictItems.add(scored);
            } else {
                fallbackItems.add(scored);
            }
        }

        Comparator<ScoredItem> order = buildScoredComparator();
        strictItems.sort(order);
        fallbackItems.sort(order);

        int strictMatchCount = strictItems.size();
        boolean fallbackUsed = false;
        String fallbackNotice = null;
        List<RecommendationPick> curatedPool;

        if (!hasVibeOrGenreFilter) {
            curatedPool = curateInTrios(strictItems, 0);
        } else if (strictItems.size() >= PAGE_SIZE || fallbackItems.isEmpty()) {
            curatedPool = curateInTrios(strictItems, 0);
        } else {
            fallbackUsed = true;
            for (ScoredItem fb : fallbackItems) {
                markAsFallback(fb.pick());
            }
            List<ScoredItem> combined = new ArrayList<>(strictItems.size() + fallbackItems.size());
            combined.addAll(strictItems);
            combined.addAll(fallbackItems);
            curatedPool = curateInTrios(combined, strictItems.size());

            String selectionSummary = buildVibeGenreSummary(selectedMoodPresets, selectedGenres);
            fallbackNotice = strictItems.isEmpty()
                    ? "No unwatched titles strictly matched " + selectionSummary
                    + " within your time & room settings, so we filled your trio with the closest safe fits."
                    : "Only " + strictItems.size()
                    + (strictItems.size() == 1 ? " unwatched title strictly matched " : " unwatched titles strictly matched ")
                    + selectionSummary + ". Remaining slots are badged Closest Fit while protecting your time & room settings.";
        }

        int totalCount = curatedPool.size();
        int effectiveOffset;
        int nextOffset;
        int previousOffset;
        boolean hasPreviousPicks;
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
            previousOffset = 0;
            hasPreviousPicks = false;
            hasMorePicks = false;
            pagePicks = List.of();
            EmptyStateAdvice advice = buildEmptyStateAdvice(req, commitmentSpec, tasteProfile);
            emptyStateTitle = advice.title();
            emptyStateMessage = advice.message();
            emptyStateSuggestions = advice.suggestions();
        } else {
            if (req.getOffset() < 0) {
                effectiveOffset = 0;
            } else if (req.getOffset() >= totalCount) {
                effectiveOffset = 0;
                wrappedAround = req.getOffset() > 0;
            } else {
                effectiveOffset = req.getOffset();
            }

            int endIndex = Math.min(effectiveOffset + PAGE_SIZE, totalCount);
            pagePicks = new ArrayList<>(curatedPool.subList(effectiveOffset, endIndex));
            hasPreviousPicks = effectiveOffset > 0;
            previousOffset = Math.max(0, effectiveOffset - PAGE_SIZE);
            hasMorePicks = totalCount > PAGE_SIZE;
            nextOffset = (endIndex < totalCount) ? endIndex : 0;
            showingFrom = effectiveOffset + 1;
            showingTo = endIndex;
        }

        String currentPageUrl = buildRequestUrl(req, effectiveOffset, false);
        String previousPageUrl = hasPreviousPicks ? buildRequestUrl(req, previousOffset, false) : null;
        String nextPageUrl = hasMorePicks ? buildRequestUrl(req, nextOffset, false) : null;
        String editAnswersUrl = buildRequestUrl(req, 0, true);

        return new TonightsPickResult(
                false,
                req,
                pagePicks,
                totalCount,
                strictMatchCount,
                fallbackUsed,
                fallbackNotice,
                tasteProfile,
                null,
                effectiveOffset,
                previousOffset,
                nextOffset,
                showingFrom,
                showingTo,
                hasPreviousPicks,
                hasMorePicks,
                wrappedAround,
                emptyStateTitle,
                emptyStateMessage,
                emptyStateSuggestions,
                currentPageUrl,
                previousPageUrl,
                nextPageUrl,
                editAnswersUrl,
                buildVibeGenreSummary(selectedMoodPresets, selectedGenres),
                resolveCommitmentLabel(req.getCommitment(), req.getCustomMaxRuntime()),
                resolveCompanyLabel(req.getCompany())
        );
    }

    public boolean passesCompanySafety(RecommendationCandidate candidate, String company) {
        if (candidate == null || candidate.getMedia() == null) {
            return false;
        }
        String normCompany = normalizeCompany(company);
        if ("SOLO".equals(normCompany) || "FRIENDS_DATE".equals(normCompany)) {
            return true;
        }

        MediaItem m = candidate.getMedia();
        Set<String> lowerGenres = toLowerTokenSet(m.getGenre());
        String cert = m.getCertification() != null ? m.getCertification().trim().toUpperCase(Locale.ROOT) : "";
        boolean hasKnownCert = !cert.isEmpty() && !UNRATED_CERTS.contains(cert);

        int familyTotal = candidate.getFamilySafeYes() + candidate.getFamilySafeNo();
        boolean awkwardFlagged = candidate.getAwkwardTotal() > 0
                && ContentAdvisoryService.computeTriggerStatus(candidate.getAwkwardWarn(), candidate.getAwkwardTotal())
                == TriggerStatus.FLAGGED;
        boolean scaresFlagged = candidate.getJumpScaresTotal() > 0
                && ContentAdvisoryService.computeTriggerStatus(candidate.getJumpScaresWarn(), candidate.getJumpScaresTotal())
                == TriggerStatus.FLAGGED;
        boolean violenceFlagged = candidate.getViolenceTotal() > 0
                && ContentAdvisoryService.computeTriggerStatus(candidate.getViolenceWarn(), candidate.getViolenceTotal())
                == TriggerStatus.FLAGGED;

        if ("LATE_NIGHT".equals(normCompany)) {
            return !lowerGenres.contains("horror") && !scaresFlagged && !violenceFlagged;
        }

        if ("PARENTS".equals(normCompany)) {
            if (awkwardFlagged) {
                return false;
            }
            if (familyTotal > 0) {
                return ContentAdvisoryService.isStrictMajoritySafe(candidate.getFamilySafeYes(), familyTotal);
            }
            if (hasKnownCert) {
                return !MATURE_CERTS.contains(cert) && PARENT_FRIENDLY_CERTS.contains(cert);
            }
            return m.isFamilySafe() && !lowerGenres.contains("horror");
        }

        // FAMILY_KIDS
        if (awkwardFlagged || scaresFlagged || violenceFlagged || lowerGenres.contains("horror")) {
            return false;
        }
        if (familyTotal > 0) {
            return ContentAdvisoryService.isStrictMajoritySafe(candidate.getFamilySafeYes(), familyTotal);
        }
        if (hasKnownCert) {
            return KID_SAFE_CERTS.contains(cert);
        }
        return m.isFamilySafe()
                && lowerGenres.contains("family")
                && !lowerGenres.contains("crime")
                && !lowerGenres.contains("thriller")
                && !lowerGenres.contains("anime");
    }

    private ScoredItem scoreCandidate(RecommendationCandidate candidate,
                                      RecommendationRequest req,
                                      CommitmentSpec commitmentSpec,
                                      List<CuratedMood> selectedMoods,
                                      List<String> selectedGenres,
                                      boolean hasVibeOrGenreFilter,
                                      UserTasteProfile tasteProfile,
                                      Set<String> ownedPlatforms,
                                      Map<String, GenreAffinity> genreAffinityMap,
                                      Map<String, SignalAffinity> languageAffinityMap,
                                      Map<String, SignalAffinity> directorAffinityMap,
                                      Map<String, SignalAffinity> actorAffinityMap,
                                      String topUserGenre,
                                      List<ActiveChallengeRule> activeChallenges) {
        MediaItem media = candidate.getMedia();
        boolean series = isSeriesType(media.getMediaType());
        List<String> vibeTagList = parseCommaTokens(media.getVibeTags());
        List<String> genreList = parseCommaTokens(media.getGenre());
        List<String> keywordList = parseCommaTokens(media.getKeywords());

        // Pillar 1: Vibe + Genre + Runtime/Room Fit
        VibeGenreEvaluation vgEval = evaluateVibeAndGenres(
                selectedMoods, selectedGenres, vibeTagList, genreList, keywordList);
        double fitUnit = evaluateRuntimeAndRoomFit(candidate, req.getCommitment(), req.getCompany(), vibeTagList, genreList);

        // Pillar 2: Quality & Acclaim (Bayesian TMDB + Circle + log-popularity)
        double qualityUnit = evaluateQualityUnit(
                media.getTmdbRating(),
                media.getTmdbVoteCount(),
                media.getPopularity(),
                candidate.getCommunityAvgScore(),
                candidate.getCommunityReviewerCount()
        );

        // Pillar 3: Multi-Dimensional Personal Taste
        TasteEvaluation tasteEval = evaluatePersonalTaste(
                tasteProfile,
                genreList,
                media.getOriginalLanguage(),
                media.getDirector(),
                media.getTopCast(),
                genreAffinityMap,
                languageAffinityMap,
                directorAffinityMap,
                actorAffinityMap,
                topUserGenre
        );

        // Pillar 4: Streaming Readiness
        PlatformEvaluation platformEval = evaluatePlatformAvailability(
                candidate.getAvailabilities(),
                ownedPlatforms,
                tasteProfile.hasSubscriptions()
        );

        // Dynamic pillar weights (always sum to 100 base points)
        boolean personalized = tasteProfile.isPersonalized();
        double vibeWeight;
        double fitWeight;
        double qualityWeight;
        double tasteWeight;
        double streamingWeight;

        if (hasVibeOrGenreFilter && personalized) {
            vibeWeight = 30.0;
            fitWeight = 5.0;
            qualityWeight = 25.0;
            tasteWeight = 22.0;
            streamingWeight = 18.0;
        } else if (hasVibeOrGenreFilter) {
            vibeWeight = 36.0;
            fitWeight = 6.0;
            qualityWeight = 34.0;
            tasteWeight = 0.0;
            streamingWeight = 24.0;
        } else if (personalized) {
            vibeWeight = 0.0;
            fitWeight = 8.0;
            qualityWeight = 36.0;
            tasteWeight = 34.0;
            streamingWeight = 22.0;
        } else {
            vibeWeight = 0.0;
            fitWeight = 12.0;
            qualityWeight = 54.0;
            tasteWeight = 0.0;
            streamingWeight = 34.0;
        }

        double vibeFitMax = vibeWeight + fitWeight;
        double vibeFitPoints = roundOneDecimal((vgEval.unitScore() * vibeWeight) + (fitUnit * fitWeight));
        double qualityPoints = roundOneDecimal(qualityUnit * qualityWeight);
        double tastePoints = roundOneDecimal(computeCappedTastePoints(tasteEval, tasteWeight));
        double streamingPoints = roundOneDecimal(platformEval.unitScore() * streamingWeight);

        // Additive personal synergy (Watchlist + Active Joined F20 Challenge)
        boolean inWatchlist = candidate.isInWatchlist();
        double watchlistBonus = inWatchlist ? WATCHLIST_SYNERGY_BONUS : 0.0;
        ActiveChallengeRule matchedChallenge = findMatchingActiveChallenge(
                media, series, platformEval.availableOnOwnedSubscription(), activeChallenges);
        double challengeBonus = matchedChallenge != null ? CHALLENGE_SYNERGY_BONUS : 0.0;
        double synergyTotal = watchlistBonus + challengeBonus;

        double rawTotal = clamp(
                vibeFitPoints + qualityPoints + tastePoints + streamingPoints + synergyTotal,
                15.0,
                98.0
        );
        double totalScore = roundOneDecimal(rawTotal);
        int matchPercent = (int) Math.round(rawTotal);

        String synergySummary = buildSynergySummary(inWatchlist, matchedChallenge);
        ScoreBreakdown breakdown = new ScoreBreakdown(
                vibeFitPoints,
                vibeFitMax,
                toPercent(vibeFitPoints, vibeFitMax),
                qualityPoints,
                qualityWeight,
                toPercent(qualityPoints, qualityWeight),
                tastePoints,
                tasteWeight,
                tasteWeight > 0 ? toPercent(tastePoints, tasteWeight) : 0,
                streamingPoints,
                streamingWeight,
                toPercent(streamingPoints, streamingWeight),
                synergyTotal,
                synergySummary
        );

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

        pick.setMoodMatched(vgEval.strictMatched());
        pick.setMoodScore(vibeFitPoints);
        pick.setSubscriptionScore(streamingPoints);
        pick.setTasteScore(tastePoints);
        pick.setCommunityScore(qualityPoints);
        pick.setMatchScore(totalScore);
        pick.setMatchPercent(matchPercent);
        pick.setScoreBreakdown(breakdown);

        String tagline = media.getTagline() != null ? media.getTagline().trim() : "";
        if (!tagline.isEmpty()) {
            pick.setHookText(tagline);
            pick.setHasTaglineHook(true);
        } else {
            pick.setHookText(media.getOverview());
            pick.setHasTaglineHook(false);
        }
        pick.setTrailerUrl(buildSafeTrailerUrl(media.getTrailerKey()));
        pick.setCommitmentBadge(buildCommitmentBadge(media, series));
        pick.setNewRelease(media.getReleaseDate() != null
                && !media.getReleaseDate().isBefore(LocalDate.now().minusDays(60)));
        if (media.getCollectionName() != null && !media.getCollectionName().isBlank()) {
            pick.setCollectionLabel("Part of " + media.getCollectionName().trim());
        }
        pick.setLanguageLabel(resolveLanguageLabel(media.getOriginalLanguage()));
        if (matchedChallenge != null) {
            pick.setAdvancingChallengeId(matchedChallenge.challengeId());
            pick.setAdvancingChallengeTitle(matchedChallenge.challengeTitle());
        }

        pick.setMatchReasons(buildReasonChips(
                media,
                series,
                inWatchlist,
                matchedChallenge,
                vgEval,
                platformEval,
                tasteEval,
                candidate.getCommunityAvgScore(),
                candidate.getCommunityReviewerCount()
        ));

        boolean hiddenGemCandidate = qualityUnit >= 0.72
                && (media.getTmdbVoteCount() == null || media.getTmdbVoteCount() < 1500)
                && (media.getPopularity() == null || media.getPopularity() < 35.0);

        return new ScoredItem(
                pick,
                vgEval.strictMatched(),
                qualityUnit,
                hiddenGemCandidate,
                normalizeLower(media.getCollectionName()),
                extractPrimaryToken(media.getDirector()),
                extractPrimaryToken(media.getGenre()),
                normalizeLower(media.getGenre()),
                normalizeLower(media.getOriginalLanguage())
        );
    }

    private VibeGenreEvaluation evaluateVibeAndGenres(List<CuratedMood> selectedMoods,
                                                      List<String> selectedGenres,
                                                      List<String> mediaVibes,
                                                      List<String> mediaGenres,
                                                      List<String> mediaKeywords) {
        boolean hasMoods = !selectedMoods.isEmpty();
        boolean hasGenres = !selectedGenres.isEmpty();
        if (!hasMoods && !hasGenres) {
            return new VibeGenreEvaluation(0.0, true, List.of());
        }

        List<String> matchedLabels = new ArrayList<>();

        double moodSum = 0.0;
        int matchedMoodCount = 0;
        if (hasMoods) {
            for (CuratedMood mood : selectedMoods) {
                double mScore = scoreSingleCuratedMood(mood, mediaVibes, mediaGenres, mediaKeywords);
                if (mScore > 0.0) {
                    matchedMoodCount++;
                    matchedLabels.add(mood.title());
                }
                moodSum += mScore;
            }
        }
        double moodRatio = hasMoods ? (moodSum / selectedMoods.size()) : 0.0;

        int matchedGenreCount = 0;
        if (hasGenres) {
            for (String reqGenre : selectedGenres) {
                if (matchesGenreOrLegacyVibe(reqGenre, mediaGenres, mediaVibes, mediaKeywords)) {
                    matchedGenreCount++;
                    matchedLabels.add(reqGenre);
                }
            }
        }
        double genreRatio = hasGenres ? ((double) matchedGenreCount / selectedGenres.size()) : 0.0;

        if (hasMoods && hasGenres) {
            double base = (0.55 * moodRatio) + (0.45 * genreRatio);
            if (matchedMoodCount > 0 && matchedGenreCount > 0) {
                return new VibeGenreEvaluation(Math.min(1.0, base + 0.12), true, matchedLabels);
            }
            if (matchedMoodCount > 0 || matchedGenreCount > 0) {
                return new VibeGenreEvaluation(base * 0.55, false, matchedLabels);
            }
            return new VibeGenreEvaluation(0.0, false, List.of());
        }
        if (hasMoods) {
            return new VibeGenreEvaluation(moodRatio, matchedMoodCount > 0, matchedLabels);
        }
        return new VibeGenreEvaluation(genreRatio, matchedGenreCount > 0, matchedLabels);
    }

    private double scoreSingleCuratedMood(CuratedMood mood,
                                          List<String> mediaVibes,
                                          List<String> mediaGenres,
                                          List<String> mediaKeywords) {
        double best = 0.0;
        for (String targetVibe : mood.vibeTokens()) {
            for (String mv : mediaVibes) {
                if (mv.equalsIgnoreCase(targetVibe)) {
                    return 1.0;
                }
                if (mv.toLowerCase(Locale.ROOT).contains(targetVibe.toLowerCase(Locale.ROOT))) {
                    best = Math.max(best, 0.85);
                }
            }
        }
        for (String targetGenre : mood.genreTokens()) {
            for (String mg : mediaGenres) {
                if (mg.equalsIgnoreCase(targetGenre)) {
                    best = Math.max(best, 0.92);
                }
            }
        }
        for (String kw : mood.keywordTokens()) {
            String kwLower = kw.toLowerCase(Locale.ROOT);
            for (String mk : mediaKeywords) {
                String mkLower = mk.toLowerCase(Locale.ROOT);
                if (mkLower.equals(kwLower) || mkLower.contains(kwLower)) {
                    best = Math.max(best, 0.85);
                }
            }
        }
        return best;
    }

    private boolean matchesGenreOrLegacyVibe(String query,
                                             List<String> mediaGenres,
                                             List<String> mediaVibes,
                                             List<String> mediaKeywords) {
        String qLower = query.trim().toLowerCase(Locale.ROOT);
        for (String g : mediaGenres) {
            if (g.equalsIgnoreCase(query) || g.toLowerCase(Locale.ROOT).contains(qLower)) {
                return true;
            }
        }
        for (String v : mediaVibes) {
            if (v.equalsIgnoreCase(query) || v.toLowerCase(Locale.ROOT).contains(qLower)) {
                return true;
            }
        }
        for (String k : mediaKeywords) {
            if (k.toLowerCase(Locale.ROOT).contains(qLower)) {
                return true;
            }
        }
        return false;
    }

    private double evaluateRuntimeAndRoomFit(RecommendationCandidate candidate,
                                             String commitment,
                                             String company,
                                             List<String> vibes,
                                             List<String> genres) {
        MediaItem m = candidate.getMedia();
        int rt = m.getRuntimeMinutes();
        double fit = 0.65;

        switch (commitment) {
            case "QUICK_MOVIE" -> {
                if (rt >= 78 && rt <= 100) fit = 1.0;
                else if (rt > 0) fit = clamp(1.0 - Math.abs(rt - 90) / 55.0, 0.35, 0.95);
            }
            case "STANDARD_MOVIE" -> {
                if (rt >= 98 && rt <= 128) fit = 1.0;
                else if (rt > 0) fit = clamp(1.0 - Math.abs(rt - 115) / 65.0, 0.35, 0.95);
            }
            case "EPIC_MOVIE" -> {
                if (rt >= 140) fit = 1.0;
                else if (rt >= 120) fit = 0.85;
                else if (rt > 0) fit = clamp(0.45 + (rt / 240.0), 0.45, 0.80);
            }
            case "FINISHED_SERIES" -> {
                String status = m.getSeriesStatus() != null ? m.getSeriesStatus().trim() : "";
                if ("Miniseries".equalsIgnoreCase(status)
                        || (m.getEpisodeCount() != null && m.getEpisodeCount() > 0 && m.getEpisodeCount() <= 12)) {
                    fit = 1.0;
                } else {
                    fit = 0.82;
                }
            }
            default -> fit = 0.72;
        }

        if ("FRIENDS_DATE".equals(company)) {
            boolean crowdPleaser = (m.getTmdbVoteCount() != null && m.getTmdbVoteCount() >= 500
                    && m.getTmdbRating() != null && m.getTmdbRating() >= 7.0)
                    || candidate.getCommunityReviewerCount() > 0;
            fit = crowdPleaser ? Math.min(1.0, fit + 0.22) : Math.max(0.25, fit - 0.15);
        } else if ("LATE_NIGHT".equals(company)) {
            boolean calm = containsAnyIgnoreCase(vibes, "Feel-Good", "Comfort Watch", "Heartwarming", "Slice of Life")
                    || containsAnyIgnoreCase(genres, "Comedy", "Romance", "Drama");
            if (calm) {
                fit = Math.min(1.0, fit + 0.20);
            }
        } else if ("PARENTS".equals(company) || "FAMILY_KIDS".equals(company)) {
            int familyTotal = candidate.getFamilySafeYes() + candidate.getFamilySafeNo();
            if (familyTotal > 0 && ContentAdvisoryService.isStrictMajoritySafe(candidate.getFamilySafeYes(), familyTotal)) {
                fit = Math.min(1.0, fit + 0.18);
            }
        }
        return clamp(fit, 0.15, 1.0);
    }

    private double evaluateQualityUnit(Double tmdbRating,
                                       Integer tmdbVoteCount,
                                       Double popularity,
                                       Double communityAvgScore,
                                       int communityReviewerCount) {
        double qTmdb;
        if (tmdbRating != null && tmdbRating > 0.0) {
            int v = tmdbVoteCount != null ? Math.max(0, tmdbVoteCount) : 0;
            double bayesian = ((v * tmdbRating) + (TMDB_PRIOR_VOTES * TMDB_PRIOR_MEAN))
                    / (v + TMDB_PRIOR_VOTES);
            qTmdb = clamp((bayesian - 5.2) / 3.6, 0.08, 1.0);
        } else {
            qTmdb = 0.45;
        }

        double baseQuality;
        if (communityAvgScore != null && communityReviewerCount > 0) {
            double qCircle = clamp((communityAvgScore - 4.5) / 5.5, 0.05, 1.0);
            double wCircle = communityReviewerCount / (communityReviewerCount + 2.0);
            baseQuality = (wCircle * qCircle) + ((1.0 - wCircle) * qTmdb);
        } else {
            baseQuality = qTmdb;
        }

        double popBonus = (popularity != null && popularity > 0.0)
                ? Math.min(0.06, Math.log10(popularity + 1.0) * 0.025)
                : 0.0;
        return clamp(baseQuality + popBonus, 0.05, 1.0);
    }

    private TasteEvaluation evaluatePersonalTaste(UserTasteProfile profile,
                                                  List<String> candidateGenres,
                                                  String originalLanguage,
                                                  String director,
                                                  String topCast,
                                                  Map<String, GenreAffinity> genreMap,
                                                  Map<String, SignalAffinity> languageMap,
                                                  Map<String, SignalAffinity> directorMap,
                                                  Map<String, SignalAffinity> actorMap,
                                                  String topUserGenre) {
        if (!profile.isPersonalized()) {
            return new TasteEvaluation(0.0, 0.0, null, null, false, null);
        }
        double uMean = profile.getOverallAvgScore() != null ? profile.getOverallAvgScore() : 7.0;

        // 1. Multi-genre Bayesian-shrunk average across ALL genres
        double genreUnit = 0.50;
        GenreAffinity bestGenre = null;
        if (!candidateGenres.isEmpty() && !genreMap.isEmpty()) {
            double sum = 0.0;
            for (String g : candidateGenres) {
                GenreAffinity aff = genreMap.get(g.toLowerCase(Locale.ROOT));
                if (aff != null) {
                    double shrunk = ((aff.getWatchCount() * aff.getAvgScore()) + (1.5 * uMean))
                            / (aff.getWatchCount() + 1.5);
                    sum += clamp(shrunk / 10.0, 0.1, 1.0);
                    if (bestGenre == null || aff.getAvgScore() > bestGenre.getAvgScore()) {
                        bestGenre = aff;
                    }
                } else {
                    sum += clamp((uMean * 0.85) / 10.0, 0.2, 0.72);
                }
            }
            genreUnit = sum / candidateGenres.size();
        }

        // 2. Language shrunk affinity
        double langUnit = 0.55;
        if (originalLanguage != null && !originalLanguage.isBlank()) {
            SignalAffinity langAff = languageMap.get(originalLanguage.trim().toLowerCase(Locale.ROOT));
            if (langAff != null) {
                double shrunk = ((langAff.watchCount() * langAff.avgScore()) + (2.0 * uMean))
                        / (langAff.watchCount() + 2.0);
                langUnit = clamp(shrunk / 10.0, 0.15, 1.0);
            }
        }

        // 3. Director + Actor shrunk affinity (heavily shrunk k=2.5 so single 9/10 never floods picks)
        double peopleUnit = 0.0;
        String matchedPerson = null;
        for (String dir : parseCommaTokens(director)) {
            SignalAffinity aff = directorMap.get(dir.toLowerCase(Locale.ROOT));
            if (aff != null) {
                double shrunk = ((aff.watchCount() * aff.avgScore()) + (2.5 * uMean))
                        / (aff.watchCount() + 2.5);
                double candidateUnit = clamp((shrunk - 5.5) / 4.5, 0.0, 1.0);
                if (candidateUnit > peopleUnit) {
                    peopleUnit = candidateUnit;
                    matchedPerson = dir;
                }
            }
        }
        for (String actor : parseCommaTokens(topCast)) {
            SignalAffinity aff = actorMap.get(actor.toLowerCase(Locale.ROOT));
            if (aff != null) {
                double shrunk = ((aff.watchCount() * aff.avgScore()) + (2.5 * uMean))
                        / (aff.watchCount() + 2.5);
                double candidateUnit = clamp((shrunk - 5.5) / 4.5, 0.0, 0.90);
                if (candidateUnit > peopleUnit) {
                    peopleUnit = candidateUnit;
                    matchedPerson = actor;
                }
            }
        }

        double baseUnit = (0.73 * genreUnit) + (0.27 * langUnit);
        boolean isTopGenre = bestGenre != null && topUserGenre != null
                && topUserGenre.equalsIgnoreCase(bestGenre.getGenre());
        return new TasteEvaluation(
                clamp(baseUnit, 0.0, 1.0),
                peopleUnit,
                bestGenre != null ? bestGenre.getGenre() : null,
                bestGenre != null ? bestGenre.getAvgScore() : null,
                isTopGenre,
                matchedPerson
        );
    }

    private double computeCappedTastePoints(TasteEvaluation tasteEval, double tasteWeight) {
        if (tasteWeight <= 0.0) {
            return 0.0;
        }
        double peopleMax = Math.min(DIRECTOR_CAST_MAX_POINTS, tasteWeight * 0.25);
        double coreMax = tasteWeight - peopleMax;
        return (tasteEval.coreUnit() * coreMax) + (tasteEval.peopleUnit() * peopleMax);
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

    /**
     * Deterministically orders the ranked pool in curated batches of 3:
     * Slot 1 = Top Match, Slot 2 = Strong Runner-Up (diverse collection/director/genre-set),
     * Slot 3 = Hidden Gem or fresh Wildcard — preserving strict-before-fallback ordering.
     */
    private List<RecommendationPick> curateInTrios(List<ScoredItem> ordered, int strictBoundaryCount) {
        if (ordered.isEmpty()) {
            return List.of();
        }
        List<ScoredItem> remaining = new ArrayList<>(ordered);
        List<RecommendationPick> curated = new ArrayList<>(ordered.size());
        int batchIndex = 0;

        while (!remaining.isEmpty()) {
            // Slot 1: highest-scoring remaining title
            ScoredItem slot1 = remaining.remove(0);
            int rank1 = curated.size() + 1;
            slot1.pick().setRank(rank1);
            slot1.pick().setSlotRoleLabel(batchIndex == 0 ? "#1 Best Match" : "#" + rank1 + " Top Pick");
            curated.add(slot1.pick());

            if (remaining.isEmpty()) {
                break;
            }

            // Slot 2: highest-scoring distinct collection / director / genre set within 6 pts (same strict tier)
            int slot2Idx = pickDiverseRunnerUpIndex(remaining, slot1);
            ScoredItem slot2 = remaining.remove(slot2Idx);
            int rank2 = curated.size() + 1;
            slot2.pick().setRank(rank2);
            slot2.pick().setSlotRoleLabel(batchIndex == 0 ? "#2 Strong Runner-Up" : "#" + rank2 + " Runner-Up");
            curated.add(slot2.pick());

            if (remaining.isEmpty()) {
                break;
            }

            // Slot 3: Hidden Gem or fresh Wildcard within 10 pts (same strict tier)
            WildcardChoice slot3Choice = pickWildcardIndex(remaining, slot1, slot2);
            ScoredItem slot3 = remaining.remove(slot3Choice.index());
            int rank3 = curated.size() + 1;
            slot3.pick().setRank(rank3);
            slot3.pick().setHiddenGem(slot3Choice.isHiddenGem());
            if (slot3Choice.isHiddenGem()) {
                slot3.pick().setSlotRoleLabel(batchIndex == 0 ? "#3 Hidden Gem" : "#" + rank3 + " Hidden Gem");
            } else {
                slot3.pick().setSlotRoleLabel(batchIndex == 0 ? "#3 Wildcard" : "#" + rank3 + " Wildcard");
            }
            curated.add(slot3.pick());
            batchIndex++;
        }
        return curated;
    }

    private int pickDiverseRunnerUpIndex(List<ScoredItem> remaining, ScoredItem slot1) {
        double anchorScore = remaining.get(0).pick().getMatchScore();
        boolean anchorStrict = remaining.get(0).strictMatched();
        int limit = Math.min(remaining.size(), 12);

        for (int i = 0; i < limit; i++) {
            ScoredItem cand = remaining.get(i);
            if (cand.strictMatched() != anchorStrict) {
                break;
            }
            if (anchorScore - cand.pick().getMatchScore() > 6.0) {
                break;
            }
            boolean sameCollection = !slot1.collectionKey().isEmpty()
                    && slot1.collectionKey().equals(cand.collectionKey());
            boolean sameDirector = !slot1.primaryDirector().isEmpty()
                    && slot1.primaryDirector().equals(cand.primaryDirector());
            boolean sameGenreSet = !slot1.genreSetKey().isEmpty()
                    && slot1.genreSetKey().equals(cand.genreSetKey());
            if (!sameCollection && !sameDirector && !sameGenreSet) {
                return i;
            }
        }
        for (int i = 0; i < limit; i++) {
            ScoredItem cand = remaining.get(i);
            if (cand.strictMatched() != anchorStrict || anchorScore - cand.pick().getMatchScore() > 6.0) {
                break;
            }
            boolean sameCollection = !slot1.collectionKey().isEmpty()
                    && slot1.collectionKey().equals(cand.collectionKey());
            boolean sameDirector = !slot1.primaryDirector().isEmpty()
                    && slot1.primaryDirector().equals(cand.primaryDirector());
            if (!sameCollection && !sameDirector) {
                return i;
            }
        }
        return 0;
    }

    private WildcardChoice pickWildcardIndex(List<ScoredItem> remaining, ScoredItem slot1, ScoredItem slot2) {
        double anchorScore = remaining.get(0).pick().getMatchScore();
        boolean anchorStrict = remaining.get(0).strictMatched();
        int limit = Math.min(remaining.size(), 20);

        int bestIdx = 0;
        double bestComposite = Double.NEGATIVE_INFINITY;
        boolean bestIsHiddenGem = remaining.get(0).hiddenGemCandidate();

        for (int i = 0; i < limit; i++) {
            ScoredItem cand = remaining.get(i);
            if (cand.strictMatched() != anchorStrict) {
                break;
            }
            if (anchorScore - cand.pick().getMatchScore() > 10.0) {
                break;
            }
            boolean dupCollection = (!slot1.collectionKey().isEmpty() && slot1.collectionKey().equals(cand.collectionKey()))
                    || (!slot2.collectionKey().isEmpty() && slot2.collectionKey().equals(cand.collectionKey()));
            boolean dupDirector = (!slot1.primaryDirector().isEmpty() && slot1.primaryDirector().equals(cand.primaryDirector()))
                    || (!slot2.primaryDirector().isEmpty() && slot2.primaryDirector().equals(cand.primaryDirector()));
            if (dupCollection || dupDirector) {
                continue;
            }

            double bonus = 0.0;
            if (cand.hiddenGemCandidate()) {
                bonus += 4.0;
            }
            if (!cand.languageKey().isEmpty()
                    && !cand.languageKey().equals(slot1.languageKey())
                    && !cand.languageKey().equals(slot2.languageKey())) {
                bonus += 2.5;
            }
            if (!cand.primaryGenre().isEmpty()
                    && !cand.primaryGenre().equals(slot1.primaryGenre())
                    && !cand.primaryGenre().equals(slot2.primaryGenre())) {
                bonus += 2.0;
            }

            double composite = cand.pick().getMatchScore() + bonus;
            if (composite > bestComposite) {
                bestComposite = composite;
                bestIdx = i;
                bestIsHiddenGem = cand.hiddenGemCandidate();
            }
        }
        return new WildcardChoice(bestIdx, bestIsHiddenGem);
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
                if (sa.getPrice() != null
                        && (cheapestPaidPrice == null || sa.getPrice().compareTo(cheapestPaidPrice) < 0)) {
                    cheapestPaidPrice = sa.getPrice();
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
                unitScore = 0.78;
            } else if (hasOwnedPaid) {
                unitScore = 0.50;
            } else if (hasAnyPaid) {
                boolean budgetRent = cheapestPaidPrice != null
                        && cheapestPaidPrice.compareTo(new BigDecimal("4.99")) <= 0;
                unitScore = budgetRent ? 0.38 : 0.34;
            } else if (hasAnySubscription) {
                unitScore = 0.22;
            } else {
                unitScore = 0.10;
            }
        } else {
            if (hasFree) {
                unitScore = 0.92;
            } else if (hasAnySubscription) {
                unitScore = 0.72;
            } else if (hasAnyPaid) {
                unitScore = 0.48;
            } else {
                unitScore = 0.25;
            }
        }

        return new PlatformEvaluation(
                unitScore, availabilities, ownedList, hasOwnedSubOrFree, hasFree,
                primaryIncludedPlatform, primaryFreePlatform, cheapestPaidPrice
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
        BigDecimal cp = candidate.getPrice();
        BigDecimal ep = existing.getPrice();
        if (cp != null && ep == null) return true;
        return cp != null && ep != null && cp.compareTo(ep) < 0;
    }

    private Comparator<StreamingAvailability> buildAvailabilityComparator() {
        return Comparator.comparingInt(RecommendationService::availabilityDisplayPriority)
                .thenComparing(StreamingAvailability::getPrice, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(sa -> sa.getPlatformName() != null ? sa.getPlatformName().trim() : "", String.CASE_INSENSITIVE_ORDER);
    }

    private static int availabilityDisplayPriority(StreamingAvailability sa) {
        String access = sa.getAccessType() != null ? sa.getAccessType().trim().toUpperCase(Locale.ROOT) : "";
        boolean owned = sa.isOwnedByUser();
        if (owned && ("SUBSCRIPTION".equals(access) || "FREE".equals(access))) return 1;
        if ("FREE".equals(access)) return 2;
        if (owned && ("RENT".equals(access) || "BUY".equals(access))) return 3;
        if ("RENT".equals(access) || "BUY".equals(access)) return 4;
        if ("SUBSCRIPTION".equals(access)) return 5;
        return 6;
    }

    private List<String> buildReasonChips(MediaItem media,
                                          boolean series,
                                          boolean inWatchlist,
                                          ActiveChallengeRule matchedChallenge,
                                          VibeGenreEvaluation vgEval,
                                          PlatformEvaluation platformEval,
                                          TasteEvaluation tasteEval,
                                          Double communityAvgScore,
                                          int communityReviewerCount) {
        Set<String> reasons = new LinkedHashSet<>();

        if (!vgEval.matchedLabels().isEmpty()) {
            String joined = String.join(" + ", vgEval.matchedLabels().subList(0, Math.min(2, vgEval.matchedLabels().size())));
            reasons.add("Matches " + joined);
        }
        if (matchedChallenge != null) {
            reasons.add("Advances " + matchedChallenge.challengeTitle());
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
        if (tasteEval.matchedPerson() != null && tasteEval.peopleUnit() >= 0.45) {
            reasons.add("You like " + tasteEval.matchedPerson());
        } else if (tasteEval.matchedGenre() != null && tasteEval.avgScore() != null && tasteEval.avgScore() >= 7.0) {
            reasons.add(tasteEval.isTopGenre()
                    ? "Your top genre: " + tasteEval.matchedGenre()
                    : "You rate " + tasteEval.matchedGenre() + " " + formatScore(tasteEval.avgScore()) + "/10");
        }
        if (communityAvgScore != null && communityReviewerCount > 0) {
            reasons.add("Circle " + formatScore(communityAvgScore) + "/10");
        } else if (media.getTmdbRating() != null && media.getTmdbRating() >= 7.2) {
            reasons.add("TMDB " + formatScore(media.getTmdbRating()) + "/10");
        }
        if (reasons.size() < 2 && media.getRuntimeMinutes() > 0) {
            reasons.add("Fits tonight (" + formatRuntime(media.getRuntimeMinutes(), series) + ")");
        }

        List<String> result = new ArrayList<>(reasons);
        return result.size() > MAX_REASON_CHIPS ? new ArrayList<>(result.subList(0, MAX_REASON_CHIPS)) : result;
    }

    private void markAsFallback(RecommendationPick pick) {
        pick.setFallbackPick(true);
        pick.setFallbackLabel(FALLBACK_LABEL);
        List<String> updated = new ArrayList<>();
        updated.add(FALLBACK_LABEL);
        for (String existing : pick.getMatchReasons()) {
            if (!FALLBACK_LABEL.equalsIgnoreCase(existing) && updated.size() < MAX_REASON_CHIPS) {
                updated.add(existing);
            }
        }
        pick.setMatchReasons(updated);
    }

    private Comparator<ScoredItem> buildScoredComparator() {
        return Comparator.comparingDouble((ScoredItem s) -> s.pick().getMatchScore()).reversed()
                .thenComparing(s -> s.pick().isAvailableOnOwnedSubscription(), Comparator.reverseOrder())
                .thenComparing(s -> s.pick().isInWatchlist(), Comparator.reverseOrder())
                .thenComparing(s -> s.pick().getCommunityAvgScore(), Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(s -> s.pick().getMedia().getTmdbRating(), Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(s -> s.pick().getMedia().getTitle() != null ? s.pick().getMedia().getTitle() : "", String.CASE_INSENSITIVE_ORDER)
                .thenComparing(s -> s.pick().getMedia().getId() != null ? s.pick().getMedia().getId() : Long.MAX_VALUE);
    }

    public String buildRequestUrl(RecommendationRequest req, int offset, boolean editMode) {
        UriComponentsBuilder b = UriComponentsBuilder.fromPath("/tonights-pick");
        if (editMode) {
            b.queryParam("edit", 1);
        } else if (req.isSurpriseMode()) {
            b.queryParam("surprise", 1);
        } else {
            b.queryParam("submitted", 1);
        }
        for (String m : req.getMoods()) {
            b.queryParam("moods", m);
        }
        for (String g : req.getGenres()) {
            b.queryParam("genres", g);
        }
        if (req.getCommitment() != null && !req.getCommitment().isBlank()) {
            b.queryParam("commitment", req.getCommitment());
        }
        if (req.getCustomMaxRuntime() != null && req.getCustomMaxRuntime() > 0) {
            b.queryParam("customMaxRuntime", req.getCustomMaxRuntime());
        }
        if (req.getCompany() != null && !"SOLO".equals(req.getCompany())) {
            b.queryParam("company", req.getCompany());
        }
        if (req.getLanguage() != null && !req.getLanguage().isBlank()) {
            b.queryParam("language", req.getLanguage());
        }
        if (req.getEra() != null && !req.getEra().isBlank()) {
            b.queryParam("era", req.getEra());
        }
        if (req.isOnlyOwnedSubscriptions()) {
            b.queryParam("onlyOwned", true);
        }
        if (!editMode && offset > 0) {
            b.queryParam("offset", offset);
        }
        return b.build().encode().toUriString();
    }

    public RecommendationRequest normalizeRequest(RecommendationRequest raw) {
        RecommendationRequest norm = new RecommendationRequest();
        if (raw == null) {
            return norm;
        }
        norm.setSubmitted(raw.isSubmitted());
        norm.setSurpriseMode(raw.isSurpriseMode());
        norm.setEditMode(raw.isEditMode());

        LinkedHashSet<String> cleanMoods = new LinkedHashSet<>();
        if (raw.getMoods() != null) {
            for (String m : raw.getMoods()) {
                if (m == null || m.isBlank()) continue;
                String key = m.trim().toLowerCase(Locale.ROOT);
                if (MOOD_BY_KEY.containsKey(key) && cleanMoods.size() < MAX_MOOD_SELECTIONS) {
                    cleanMoods.add(key);
                }
            }
        }
        norm.setMoods(new ArrayList<>(cleanMoods));

        LinkedHashSet<String> cleanGenres = new LinkedHashSet<>();
        if (raw.getGenres() != null) {
            for (String g : raw.getGenres()) {
                if (g == null || g.isBlank()) continue;
                String trimmed = g.trim();
                if (!"ANY".equalsIgnoreCase(trimmed) && cleanGenres.size() < MAX_GENRE_SELECTIONS) {
                    cleanGenres.add(trimmed);
                }
            }
        }
        norm.setGenres(new ArrayList<>(cleanGenres));
        norm.setCommitment(normalizeCommitment(raw.getCommitment()));
        norm.setCustomMaxRuntime(raw.getCustomMaxRuntime() != null && raw.getCustomMaxRuntime() > 0
                ? Math.min(600, raw.getCustomMaxRuntime())
                : null);
        norm.setCompany(normalizeCompany(raw.getCompany()));
        norm.setLanguage(raw.getLanguage() != null ? raw.getLanguage().trim().toLowerCase(Locale.ROOT) : "");
        norm.setEra(normalizeEra(raw.getEra()));
        norm.setOnlyOwnedSubscriptions(raw.isOnlyOwnedSubscriptions());
        norm.setOffset(Math.max(0, raw.getOffset()));
        return norm;
    }

    private CommitmentSpec resolveCommitment(String commitment, Integer customMaxRuntime) {
        return switch (normalizeCommitment(commitment)) {
            case "QUICK_MOVIE" -> new CommitmentSpec("MOVIE",
                    customMaxRuntime != null ? customMaxRuntime : 100, false);
            case "STANDARD_MOVIE" -> new CommitmentSpec("MOVIE",
                    customMaxRuntime != null ? customMaxRuntime : 135, false);
            case "EPIC_MOVIE" -> new CommitmentSpec("MOVIE", customMaxRuntime, false);
            case "FINISHED_SERIES" -> new CommitmentSpec("SERIES", customMaxRuntime, true);
            case "ANY_SERIES" -> new CommitmentSpec("SERIES", customMaxRuntime, false);
            default -> new CommitmentSpec("BOTH", customMaxRuntime, false);
        };
    }

    private EmptyStateAdvice buildEmptyStateAdvice(RecommendationRequest req,
                                                   CommitmentSpec spec,
                                                   UserTasteProfile tasteProfile) {
        List<String> tips = new ArrayList<>();
        if (req.isOnlyOwnedSubscriptions()) {
            tips.add("Turn off 'Only on My Platforms' to include rentable and free titles.");
        }
        if (!req.getLanguage().isEmpty()) {
            tips.add("Switch Language back to Any.");
        }
        if (!req.getEra().isEmpty()) {
            tips.add("Switch Era back to Any.");
        }
        if (spec.finishedSeriesOnly()) {
            tips.add("Try 'Any Bingeable Series' (some series may not have synced TMDB status yet).");
        }
        if (!"SOLO".equals(req.getCompany())) {
            tips.add("Adjust 'Who's Watching' if you want a broader catalog.");
        }
        if (spec.effectiveMaxRuntime() != null) {
            tips.add("Increase or clear your runtime cap (" + spec.effectiveMaxRuntime() + "m).");
        }
        if (tips.isEmpty() && tasteProfile.isPersonalized()) {
            tips.add("Import more movies or TV shows via TMDB Search to expand your unwatched pool.");
        }
        return new EmptyStateAdvice(
                "No unwatched titles fit all of tonight's constraints",
                "We kept your room safety, time commitment, and quick tweaks strict so nothing unsuitable slipped through.",
                tips
        );
    }

    public String resolvePosterUrl(String posterPath) {
        if (posterPath == null || posterPath.isBlank()) return null;
        String trimmed = posterPath.trim();
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) return trimmed;
        return TMDB_IMAGE_BASE + (trimmed.startsWith("/") ? trimmed : "/" + trimmed);
    }

    public boolean isSeriesType(String mediaType) {
        if (mediaType == null || mediaType.isBlank()) return false;
        String n = mediaType.trim().toUpperCase(Locale.ROOT);
        return "SERIES".equals(n) || "TV".equals(n);
    }

    public String formatRuntime(int runtimeMinutes, boolean isSeries) {
        if (runtimeMinutes <= 0) return isSeries ? "Series" : "Runtime N/A";
        if (isSeries) return runtimeMinutes + "m / ep";
        int hours = runtimeMinutes / 60;
        int mins = runtimeMinutes % 60;
        if (hours == 0) return mins + "m";
        return mins == 0 ? hours + "h" : hours + "h " + mins + "m";
    }

    public List<String> parseCommaTokens(String rawValue) {
        if (rawValue == null || rawValue.isBlank()) return List.of();
        Set<String> cleaned = new LinkedHashSet<>();
        for (String part : rawValue.split(",")) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) cleaned.add(trimmed);
        }
        return new ArrayList<>(cleaned);
    }

    public static CuratedMood findCuratedMoodByKeyOrTitle(String input) {
        if (input == null || input.isBlank()) return null;
        String lower = input.trim().toLowerCase(Locale.ROOT);
        if (MOOD_BY_KEY.containsKey(lower)) return MOOD_BY_KEY.get(lower);
        for (CuratedMood m : CURATED_MOODS) {
            if (m.title().equalsIgnoreCase(lower)) return m;
        }
        return null;
    }

    private static List<CuratedMood> resolveSelectedMoods(List<String> keys) {
        List<CuratedMood> list = new ArrayList<>();
        if (keys == null) return list;
        for (String k : keys) {
            CuratedMood m = MOOD_BY_KEY.get(k.toLowerCase(Locale.ROOT));
            if (m != null) list.add(m);
        }
        return list;
    }

    private static String buildVibeGenreSummary(List<CuratedMood> moods, List<String> genres) {
        List<String> parts = new ArrayList<>();
        for (CuratedMood m : moods) parts.add(m.title());
        parts.addAll(genres);
        return parts.isEmpty() ? "Open Vibe" : String.join(" + ", parts);
    }

    private static String resolveCommitmentLabel(String commitment, Integer customMaxRuntime) {
        for (ChoiceOption opt : COMMITMENT_OPTIONS) {
            if (opt.key().equals(commitment)) {
                return customMaxRuntime != null
                        ? opt.title() + " (<= " + customMaxRuntime + "m)"
                        : opt.title();
            }
        }
        return "Classic Movie Night";
    }

    private static String resolveCompanyLabel(String company) {
        for (ChoiceOption opt : COMPANY_OPTIONS) {
            if (opt.key().equals(company)) return opt.title();
        }
        return "Just Me";
    }

    private static String buildSafeTrailerUrl(String trailerKey) {
        if (trailerKey == null) return null;
        String trimmed = trailerKey.trim();
        return TRAILER_KEY_PATTERN.matcher(trimmed).matches()
                ? "https://www.youtube.com/watch?v=" + trimmed
                : null;
    }

    private static String buildCommitmentBadge(MediaItem m, boolean isSeries) {
        if (!isSeries) return null;
        String status = m.getSeriesStatus() != null ? m.getSeriesStatus().trim() : "";
        Integer eps = m.getEpisodeCount();
        Integer seasons = m.getSeasonCount();
        if ("Miniseries".equalsIgnoreCase(status)) {
            return eps != null && eps > 0 ? "Miniseries · " + eps + " eps" : "Miniseries";
        }
        if (seasons != null && seasons > 0 && eps != null && eps > 0) {
            return seasons + (seasons == 1 ? " Season" : " Seasons") + " · " + eps + " eps";
        }
        if (eps != null && eps > 0) {
            return eps + " eps";
        }
        return status.isEmpty() ? null : status;
    }

    private static String buildSynergySummary(boolean inWatchlist, ActiveChallengeRule challenge) {
        if (inWatchlist && challenge != null) {
            return "+5 Watchlist · +4 " + challenge.challengeTitle();
        }
        if (inWatchlist) return "+5 On Your Watchlist";
        if (challenge != null) return "+4 Advances " + challenge.challengeTitle();
        return null;
    }

    private static String resolveLanguageLabel(String code) {
        if (code == null || code.isBlank()) return null;
        String lower = code.trim().toLowerCase(Locale.ROOT);
        return LANGUAGE_LABELS.getOrDefault(lower, lower.toUpperCase(Locale.ROOT));
    }

    private static String normalizeCommitment(String raw) {
        if (raw == null || raw.isBlank()) return "STANDARD_MOVIE";
        String u = raw.trim().toUpperCase(Locale.ROOT);
        for (ChoiceOption opt : COMMITMENT_OPTIONS) {
            if (opt.key().equals(u)) return u;
        }
        return "STANDARD_MOVIE";
    }

    private static String normalizeCompany(String raw) {
        if (raw == null || raw.isBlank()) return "SOLO";
        String u = raw.trim().toUpperCase(Locale.ROOT);
        for (ChoiceOption opt : COMPANY_OPTIONS) {
            if (opt.key().equals(u)) return u;
        }
        return "SOLO";
    }

    private static String normalizeEra(String raw) {
        if (raw == null || raw.isBlank()) return "";
        String u = raw.trim().toUpperCase(Locale.ROOT);
        return ("RECENT".equals(u) || "MODERN".equals(u) || "CLASSIC".equals(u)) ? u : "";
    }

    private static String normalizeMediaType(String mediaType) {
        if (mediaType == null || mediaType.isBlank()) return "MOVIE";
        String n = mediaType.trim().toUpperCase(Locale.ROOT);
        if ("SERIES".equals(n) || "TV".equals(n)) return "SERIES";
        if ("BOTH".equals(n) || "ALL".equals(n)) return "BOTH";
        return "MOVIE";
    }

    private static Set<String> toLowerTokenSet(String csv) {
        Set<String> set = new HashSet<>();
        if (csv == null || csv.isBlank()) return set;
        for (String p : csv.split(",")) {
            String t = p.trim().toLowerCase(Locale.ROOT);
            if (!t.isEmpty()) set.add(t);
        }
        return set;
    }

    private static boolean containsAnyIgnoreCase(List<String> list, String... needles) {
        for (String item : list) {
            for (String n : needles) {
                if (item.equalsIgnoreCase(n)) return true;
            }
        }
        return false;
    }

    private static String resolveTopUserGenre(UserTasteProfile profile) {
        if (profile == null || profile.getGenreAffinities().isEmpty()) return null;
        GenreAffinity first = profile.getGenreAffinities().get(0);
        return first != null ? first.getGenre() : null;
    }

    private static String extractPrimaryToken(String csv) {
        if (csv == null || csv.isBlank()) return "";
        int comma = csv.indexOf(',');
        return (comma >= 0 ? csv.substring(0, comma) : csv).trim().toLowerCase(Locale.ROOT);
    }

    private static String normalizeLower(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    private static Map<String, CuratedMood> buildMoodMap() {
        Map<String, CuratedMood> map = new LinkedHashMap<>();
        for (CuratedMood m : CURATED_MOODS) {
            map.put(m.key(), m);
        }
        return Collections.unmodifiableMap(map);
    }

    private static Map<String, String> buildLanguageLabelMap() {
        Map<String, String> map = new HashMap<>();
        for (FilterOption opt : LANGUAGE_OPTIONS) {
            map.put(opt.code(), opt.label());
        }
        return Collections.unmodifiableMap(map);
    }

    private static int toPercent(double val, double max) {
        if (max <= 0.0) return 0;
        return (int) Math.round(clamp((val / max) * 100.0, 0.0, 100.0));
    }

    private static String formatPrice(BigDecimal price) {
        return price == null ? "0.00" : price.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    private static String formatScore(double score) {
        return String.format(Locale.US, "%.1f", score);
    }

    private static double roundOneDecimal(double value) {
        return Math.round(value * 10.0) / 10.0;
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    private record CommitmentSpec(String mediaType, Integer effectiveMaxRuntime, boolean finishedSeriesOnly) {}
    private record VibeGenreEvaluation(double unitScore, boolean strictMatched, List<String> matchedLabels) {}
    private record PlatformEvaluation(double unitScore, List<StreamingAvailability> allAvailabilities,
                                      List<StreamingAvailability> ownedAvailabilities,
                                      boolean availableOnOwnedSubscription, boolean freeToWatch,
                                      String primaryIncludedPlatform, String primaryFreePlatform,
                                      BigDecimal cheapestPaidPrice) {}
    private record TasteEvaluation(double coreUnit, double peopleUnit, String matchedGenre,
                                   Double avgScore, boolean isTopGenre, String matchedPerson) {}
    private record ScoredItem(RecommendationPick pick, boolean strictMatched, double qualityUnit,
                              boolean hiddenGemCandidate, String collectionKey, String primaryDirector,
                              String primaryGenre, String genreSetKey, String languageKey) {}
    private record WildcardChoice(int index, boolean isHiddenGem) {}
    private record EmptyStateAdvice(String title, String message, List<String> suggestions) {}

    public static class TonightsPickResult {
        private final boolean quizMode;
        private final RecommendationRequest request;
        private final List<RecommendationPick> picks;
        private final int totalMatchingCount;
        private final int strictMoodMatchCount;
        private final boolean fallbackUsed;
        private final String fallbackNotice;
        private final UserTasteProfile tasteProfile;
        private final CatalogMoodOptions moodOptions;
        private final int offset;
        private final int previousOffset;
        private final int nextOffset;
        private final int showingFrom;
        private final int showingTo;
        private final boolean hasPreviousPicks;
        private final boolean hasMorePicks;
        private final boolean wrappedAround;
        private final String emptyStateTitle;
        private final String emptyStateMessage;
        private final List<String> emptyStateSuggestions;
        private final String currentPageUrl;
        private final String previousPageUrl;
        private final String nextPageUrl;
        private final String editAnswersUrl;
        private final String vibeSummaryLabel;
        private final String commitmentSummaryLabel;
        private final String companySummaryLabel;

        public static TonightsPickResult quizMode(RecommendationRequest request,
                                                  UserTasteProfile tasteProfile,
                                                  CatalogMoodOptions moodOptions) {
            return new TonightsPickResult(
                    true, request, List.of(), 0, 0, false, null, tasteProfile, moodOptions,
                    0, 0, 0, 0, 0, false, false, false, null, null, List.of(),
                    "/tonights-pick", null, null, "/tonights-pick",
                    "Open Vibe", resolveCommitmentLabel(request.getCommitment(), request.getCustomMaxRuntime()),
                    resolveCompanyLabel(request.getCompany())
            );
        }

        public TonightsPickResult(boolean quizMode,
                                  RecommendationRequest request,
                                  List<RecommendationPick> picks,
                                  int totalMatchingCount,
                                  int strictMoodMatchCount,
                                  boolean fallbackUsed,
                                  String fallbackNotice,
                                  UserTasteProfile tasteProfile,
                                  CatalogMoodOptions moodOptions,
                                  int offset,
                                  int previousOffset,
                                  int nextOffset,
                                  int showingFrom,
                                  int showingTo,
                                  boolean hasPreviousPicks,
                                  boolean hasMorePicks,
                                  boolean wrappedAround,
                                  String emptyStateTitle,
                                  String emptyStateMessage,
                                  List<String> emptyStateSuggestions,
                                  String currentPageUrl,
                                  String previousPageUrl,
                                  String nextPageUrl,
                                  String editAnswersUrl,
                                  String vibeSummaryLabel,
                                  String commitmentSummaryLabel,
                                  String companySummaryLabel) {
            this.quizMode = quizMode;
            this.request = request;
            this.picks = picks != null ? picks : List.of();
            this.totalMatchingCount = totalMatchingCount;
            this.strictMoodMatchCount = strictMoodMatchCount;
            this.fallbackUsed = fallbackUsed;
            this.fallbackNotice = fallbackNotice;
            this.tasteProfile = tasteProfile;
            this.moodOptions = moodOptions;
            this.offset = offset;
            this.previousOffset = previousOffset;
            this.nextOffset = nextOffset;
            this.showingFrom = showingFrom;
            this.showingTo = showingTo;
            this.hasPreviousPicks = hasPreviousPicks;
            this.hasMorePicks = hasMorePicks;
            this.wrappedAround = wrappedAround;
            this.emptyStateTitle = emptyStateTitle;
            this.emptyStateMessage = emptyStateMessage;
            this.emptyStateSuggestions = emptyStateSuggestions != null ? emptyStateSuggestions : List.of();
            this.currentPageUrl = currentPageUrl != null ? currentPageUrl : "/tonights-pick";
            this.previousPageUrl = previousPageUrl;
            this.nextPageUrl = nextPageUrl;
            this.editAnswersUrl = editAnswersUrl != null ? editAnswersUrl : "/tonights-pick";
            this.vibeSummaryLabel = vibeSummaryLabel;
            this.commitmentSummaryLabel = commitmentSummaryLabel;
            this.companySummaryLabel = companySummaryLabel;
        }

        public boolean isQuizMode() { return quizMode; }
        public RecommendationRequest getRequest() { return request; }
        public List<RecommendationPick> getPicks() { return picks; }
        public int getTotalMatchingCount() { return totalMatchingCount; }
        public int getStrictMoodMatchCount() { return strictMoodMatchCount; }
        public boolean isFallbackUsed() { return fallbackUsed; }
        public String getFallbackNotice() { return fallbackNotice; }
        public UserTasteProfile getTasteProfile() { return tasteProfile; }
        public CatalogMoodOptions getMoodOptions() { return moodOptions; }
        public int getOffset() { return offset; }
        public int getPreviousOffset() { return previousOffset; }
        public int getNextOffset() { return nextOffset; }
        public int getShowingFrom() { return showingFrom; }
        public int getShowingTo() { return showingTo; }
        public boolean isHasPreviousPicks() { return hasPreviousPicks; }
        public boolean isHasMorePicks() { return hasMorePicks; }
        public boolean isWrappedAround() { return wrappedAround; }
        public String getEmptyStateTitle() { return emptyStateTitle; }
        public String getEmptyStateMessage() { return emptyStateMessage; }
        public List<String> getEmptyStateSuggestions() { return emptyStateSuggestions; }
        public String getCurrentPageUrl() { return currentPageUrl; }
        public String getPreviousPageUrl() { return previousPageUrl; }
        public String getNextPageUrl() { return nextPageUrl; }
        public String getEditAnswersUrl() { return editAnswersUrl; }
        public String getVibeSummaryLabel() { return vibeSummaryLabel; }
        public String getCommitmentSummaryLabel() { return commitmentSummaryLabel; }
        public String getCompanySummaryLabel() { return companySummaryLabel; }
    }
}
