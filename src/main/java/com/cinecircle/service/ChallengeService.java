package com.cinecircle.service;

import com.cinecircle.model.ChallengeViewModels.*;
import com.cinecircle.model.MediaItem;
import com.cinecircle.model.User;
import com.cinecircle.repository.ChallengeRepository;
import com.cinecircle.repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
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
import java.util.regex.Pattern;

/**
 * Core F20 business logic: normalized multi-genre/country/language/director matching,
 * exact 9-cell branch-and-bound Bingo solver, permanent tier progression, pace calculator,
 * Help-Me-Finish recommendations, and 20 cross-feature lifetime milestone badges.
 */
@Service
public class ChallengeService {

    public static final double RING_CIRCUMFERENCE = 263.89; // 2 * PI * 42
    private static final String TMDB_POSTER_BASE = "https://image.tmdb.org/t/p/w500";
    private static final double TMDB_PRIOR_VOTES = 250.0;
    private static final double TMDB_PRIOR_MEAN = 6.6;
    private static final Pattern TRAILER_KEY_PATTERN = Pattern.compile("^[A-Za-z0-9_-]{6,32}$");
    private static final DateTimeFormatter SHORT_DATE = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH);
    private static final DateTimeFormatter MONTH_DAY = DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH);

    private static final int[] BINGO_LINE_MASKS = {
            0b000_000_111, // Row 1
            0b000_111_000, // Row 2
            0b111_000_000, // Row 3
            0b001_001_001, // Col 1
            0b010_010_010, // Col 2
            0b100_100_100, // Col 3
            0b100_010_001, // Diag 1 (0, 4, 8)
            0b001_010_100  // Diag 2 (2, 4, 6)
    };

    private static final String[] BINGO_LINE_NAMES = {
            "Row 1", "Row 2", "Row 3", "Col 1", "Col 2", "Col 3", "Main Diagonal", "Cross Diagonal"
    };

    private static final String[] BINGO_CODES = {
            "A1", "A2", "A3", "B1", "B2", "B3", "C1", "C2", "C3"
    };

    private static final Set<String> SOUTH_ASIA = Set.of("Bangladesh", "India", "Pakistan", "Sri Lanka", "Nepal");
    private static final Set<String> EAST_ASIA = Set.of("Japan", "South Korea", "China", "Hong Kong", "Taiwan");
    private static final Set<String> ENGLISH_MAJORITY_COUNTRIES = Set.of("USA", "UK", "Canada", "Australia", "New Zealand", "Ireland");

    private record MilestoneSpec(
            String code,
            String title,
            String description,
            String category,
            String icon,
            int target,
            String unit
    ) {}

    private static final List<MilestoneSpec> MILESTONE_SPECS = List.of(
            new MilestoneSpec("LOGS_1",      "First Frame",          "Log your very first movie or series review.",                 "Watch Volume",   "sparkles", 1,   "logs"),
            new MilestoneSpec("LOGS_10",     "Regular Patron",       "Log 10 watch entries in your CineCircle ledger.",             "Watch Volume",   "film",     10,  "logs"),
            new MilestoneSpec("LOGS_50",     "Dedicated Cinephile",  "Reach 50 total watch logs across movies and series.",         "Watch Volume",   "film",     50,  "logs"),
            new MilestoneSpec("LOGS_100",    "Centurion",            "Hit 100 lifetime logged screenings.",                         "Watch Volume",   "trophy",   100, "logs"),
            new MilestoneSpec("HOURS_24",    "Marathoner I",         "Accumulate 24 hours of logged film and episode screen-time.", "Screen Time",    "bolt",     24,  "hrs"),
            new MilestoneSpec("HOURS_100",   "Marathoner II",        "Cross 100 hours of total tracked cinema and TV runtime.",     "Screen Time",    "bolt",     100, "hrs"),
            new MilestoneSpec("COUNTRIES_5", "Globetrotter I",       "Watch stories from 5 distinct countries.",                    "World Cinema",   "compass",  5,   "countries"),
            new MilestoneSpec("COUNTRIES_10","Globetrotter II",      "Stamp 10 distinct countries in your lifetime history.",       "World Cinema",   "compass",  10,  "countries"),
            new MilestoneSpec("LANGUAGES_5", "Polyglot Viewer",      "Experience titles across 5 original languages.",              "World Cinema",   "compass",  5,   "languages"),
            new MilestoneSpec("AUTEUR_3",    "Auteur Devotee",       "Watch 3 distinct titles by the same director or creator.",    "Craft & Era",    "sparkles", 3,   "by 1 auteur"),
            new MilestoneSpec("DECADES_5",   "Time Traveler",        "Watch cinema spanning 5 different release decades.",          "Craft & Era",    "moon",     5,   "decades"),
            new MilestoneSpec("GENRES_8",    "Genre Omnivore",       "Explore 8 distinct film and series genres.",                  "Craft & Era",    "flame",    8,   "genres"),
            new MilestoneSpec("SERIES_1",    "Series Finisher I",    "Complete every episode of a tracked TV series.",              "TV & Habits",    "trophy",   1,   "series"),
            new MilestoneSpec("SERIES_5",    "Series Finisher II",   "Finish 5 full TV series in Episode Tracker.",                 "TV & Habits",    "trophy",   5,   "series"),
            new MilestoneSpec("REWATCH_5",   "Comfort Encore",       "Log 5 rewatches of beloved favorites.",                       "TV & Habits",    "sofa",     5,   "rewatches"),
            new MilestoneSpec("CRITIC_10",   "Thoughtful Critic",    "Write 10 thoughtful reviews of 200+ characters.",             "Community",      "film",     10,  "critiques"),
            new MilestoneSpec("BACKLOG_10",  "Backlog Buster",       "Finish and review 10 titles queued on your Watchlist.",       "TV & Habits",    "bolt",     10,  "cleared"),
            new MilestoneSpec("POSTS_10",    "Spoiler-Safe Citizen", "Contribute 10 posts in Spoiler-Locked Discussions.",          "Community",      "shield",   10,  "posts"),
            new MilestoneSpec("GUARDIAN_10", "Living-Room Guardian", "Cast family & trigger advisory ballots on 10 titles.",        "Community",      "shield",   10,  "ballots"),
            new MilestoneSpec("FRANCHISE_1", "Franchise Completionist","Complete every entry in any Franchise Watch-Order Guide.",  "Craft & Era",    "trophy",   1,   "franchises")
    );

    private final ChallengeRepository challengeRepository;
    private final UserRepository userRepository;
    private final Clock clock;

    @Autowired
    public ChallengeService(ChallengeRepository challengeRepository, UserRepository userRepository) {
        this(challengeRepository, userRepository, Clock.systemDefaultZone());
    }

    public ChallengeService(ChallengeRepository challengeRepository, UserRepository userRepository, Clock clock) {
        this.challengeRepository = challengeRepository;
        this.userRepository = userRepository;
        this.clock = clock != null ? clock : Clock.systemDefaultZone();
    }

    public HubPageView buildHubPage(User viewer, String rawTab) {
        LocalDate today = LocalDate.now(clock);
        LocalDateTime now = LocalDateTime.now(clock);
        String activeTab = normalizeTab(rawTab);

        List<ChallengeBundle> bundles = challengeRepository.loadChallengesBundle(viewer.getId());
        List<UserWatchLogRow> watchLogs = challengeRepository.findUserWatchLogsWithSignals(viewer.getId());
        CrossFeatureSignals signals = challengeRepository.findUserCrossFeatureSignals(viewer.getId());

        EvaluationPass pass = evaluateAndSync(viewer.getId(), bundles, watchLogs, signals, today, now, null);

        int liveCount = 0;
        int myCount = 0;
        int upcomingCount = 0;
        int endedCount = 0;
        List<ChallengeCardView> filtered = new ArrayList<>();

        for (EvaluatedChallenge ec : pass.challenges) {
            ChallengeCardView card = ec.card;
            if (card.windowState() == SeasonWindowState.LIVE) liveCount++;
            if (card.windowState() == SeasonWindowState.UPCOMING) upcomingCount++;
            if (card.windowState() == SeasonWindowState.ENDED) endedCount++;
            if (card.joined() || card.permanentTier().isEarned()) myCount++;

            boolean include = switch (activeTab) {
                case "mine" -> card.joined() || card.permanentTier().isEarned();
                case "upcoming" -> card.windowState() == SeasonWindowState.UPCOMING;
                case "ended" -> card.windowState() == SeasonWindowState.ENDED;
                default -> card.windowState() == SeasonWindowState.LIVE;
            };
            if (include) {
                filtered.add(card);
            }
        }

        filtered.sort(Comparator
                .comparing(ChallengeCardView::joined).reversed()
                .thenComparingInt(c -> -c.progressPercent())
                .thenComparingLong(ChallengeCardView::id));

        List<MilestoneBadgeView> spotlightMilestones = selectSpotlightMilestones(pass.milestones);
        List<PinnedSlotView> pinnedShowcase = resolvePinnedShowcase(signals.pinnedBadges(), pass.challenges, pass.milestones);

        return new HubPageView(
                activeTab,
                liveCount,
                myCount,
                upcomingCount,
                endedCount,
                pass.totalEarnedBadges,
                pass.goldBadgesCount,
                pass.uncelebratedUnlocks,
                pinnedShowcase,
                spotlightMilestones,
                filtered
        );
    }

    public Optional<DetailPageView> buildDetailPage(User viewer, long challengeId, Integer selectedCell) {
        Optional<ChallengeBundle> bundleOpt = challengeRepository.loadSingleChallengeBundle(challengeId, viewer.getId());
        if (bundleOpt.isEmpty()) {
            return Optional.empty();
        }
        LocalDate today = LocalDate.now(clock);
        LocalDateTime now = LocalDateTime.now(clock);

        ChallengeBundle bundle = bundleOpt.get();
        List<UserWatchLogRow> watchLogs = challengeRepository.findUserWatchLogsWithSignals(viewer.getId());
        CrossFeatureSignals signals = challengeRepository.findUserCrossFeatureSignals(viewer.getId());
        List<CatalogCandidateRow> candidates = challengeRepository.findUnwatchedCatalogCandidates(viewer.getId());
        List<FinisherRow> finishers = challengeRepository.findRecentFinishers(challengeId, 10);

        EvaluationPass pass = evaluateAndSync(viewer.getId(), List.of(bundle), watchLogs, signals, today, now, candidates);
        EvaluatedChallenge ec = pass.challenges.get(0);
        ChallengeCardView card = ec.card;

        Integer cleanCell = (selectedCell != null && selectedCell >= 0 && selectedCell < ec.bingoCells.size())
                ? selectedCell
                : null;

        RecommendationResult recs = buildRecommendations(bundle, ec, candidates, cleanCell);
        int needed = Math.max(0, card.goldTarget() - card.liveProgress());
        boolean lowFeasibility = card.windowState() != SeasonWindowState.ENDED
                && !card.bingo()
                && recs.totalEligibleCount < needed;

        String recapHead = null;
        String recapBody = null;
        if (card.windowState() == SeasonWindowState.ENDED) {
            if (ec.qualifyingWatches.isEmpty() && !card.permanentTier().isEarned()) {
                recapHead = "Season Archive · Completed Window";
                recapBody = "This seasonal event wrapped on "
                        + (bundle.challenge().endDate() != null ? bundle.challenge().endDate().format(SHORT_DATE) : "schedule")
                        + ". Browse the Circle finishers below.";
            } else {
                Set<String> countries = new LinkedHashSet<>();
                for (QualifyingWatchView qw : ec.qualifyingWatches) {
                    countries.add(qw.title());
                }
                recapHead = "Season Finale Recap · "
                        + (card.permanentTier().isEarned() ? card.permanentTier().label() + " Medallion Permanently Unlocked" : "Season Complete");
                recapBody = "You logged " + ec.qualifyingWatches.size()
                        + (ec.qualifyingWatches.size() == 1 ? " qualifying title" : " qualifying titles")
                        + " during " + (card.seasonLabel() != null ? card.seasonLabel() : "this window") + ".";
            }
        }

        List<FinisherView> finisherViews = new ArrayList<>(finishers.size());
        for (FinisherRow f : finishers) {
            finisherViews.add(new FinisherView(
                    f.userId(),
                    f.userName(),
                    computeInitials(f.userName()),
                    f.tier(),
                    f.earnedAt() != null ? f.earnedAt().toLocalDate().format(MONTH_DAY) : "Earned"
            ));
        }

        LocalDate baseStart = bundle.challenge().startDate() != null ? bundle.challenge().startDate() : today;
        LocalDate baseEnd = bundle.challenge().endDate() != null ? bundle.challenge().endDate() : today.plusDays(30);
        long spanDays = Math.max(7, ChronoUnit.DAYS.between(baseStart, baseEnd));
        LocalDate nextStart = baseEnd.plusDays(1);
        LocalDate nextEnd = nextStart.plusDays(spanDays);

        return Optional.of(new DetailPageView(
                card,
                buildRulePills(bundle),
                ec.bingoCells,
                ec.bingoLines,
                cleanCell,
                ec.qualifyingWatches,
                ec.nearMisses,
                recs.picks,
                recs.totalEligibleCount,
                recs.ownedEligibleCount,
                lowFeasibility,
                recapHead,
                recapBody,
                finisherViews,
                isAdminOrModerator(viewer),
                nextStart.getMonth().name().charAt(0)
                        + nextStart.getMonth().name().substring(1).toLowerCase(Locale.ROOT)
                        + " " + nextStart.getYear(),
                nextStart.toString(),
                nextEnd.toString()
        ));
    }

    public TrophyCabinetView buildTrophyCabinet(User viewer, Long requestedUserId) {
        LocalDate today = LocalDate.now(clock);
        LocalDateTime now = LocalDateTime.now(clock);

        User targetUser = viewer;
        if (requestedUserId != null && !requestedUserId.equals(viewer.getId())) {
            targetUser = userRepository.findById(requestedUserId).orElse(viewer);
        }
        boolean ownCabinet = targetUser.getId().equals(viewer.getId());

        List<ChallengeBundle> targetBundles = challengeRepository.loadChallengesBundle(targetUser.getId());
        List<UserWatchLogRow> targetLogs = challengeRepository.findUserWatchLogsWithSignals(targetUser.getId());
        CrossFeatureSignals targetSignals = challengeRepository.findUserCrossFeatureSignals(targetUser.getId());
        Map<String, Integer> milestoneEarnCounts = challengeRepository.findGlobalMilestoneEarnCounts();

        Set<String> viewerEarnedKeys = ownCabinet
                ? Set.of()
                : challengeRepository.findUserEarnedBadgeKeys(viewer.getId());

        EvaluationPass pass = evaluateAndSync(
                targetUser.getId(),
                targetBundles,
                targetLogs,
                targetSignals,
                today,
                now,
                null,
                milestoneEarnCounts,
                viewerEarnedKeys
        );

        Map<String, Integer> pinSlotByKey = new HashMap<>();
        for (PinnedBadgeRow pin : targetSignals.pinnedBadges()) {
            pinSlotByKey.put(pin.badgeKey(), pin.slot());
        }

        List<SeasonalBadgeView> seasonalBadges = new ArrayList<>(pass.challenges.size());
        int sharedCount = 0;
        String rarestLabel = "None unlocked yet";
        int lowestRarityPct = Integer.MAX_VALUE;

        for (EvaluatedChallenge ec : pass.challenges) {
            ChallengeBundle b = ec.bundle;
            ChallengeCardView c = ec.card;
            String badgeKey = "CHALLENGE:" + c.id();
            boolean earned = c.permanentTier().isEarned();
            boolean shared = !ownCabinet && earned && viewerEarnedKeys.contains(badgeKey);
            if (shared) sharedCount++;

            RarityInfo rarity = computeRarity(b.anyTierEarnerCount(), targetSignals.activeWatchersCount());
            if (earned && rarity.percent < lowestRarityPct) {
                lowestRarityPct = rarity.percent;
                rarestLabel = c.badgeName() + " (" + rarity.percent + "%)";
            }

            seasonalBadges.add(new SeasonalBadgeView(
                    c.id(),
                    badgeKey,
                    c.badgeName(),
                    c.title(),
                    c.seasonLabel() != null ? c.seasonLabel() : c.windowState().label(),
                    c.badgeIcon(),
                    earned,
                    c.permanentTier(),
                    c.permanentEarnedDateLabel(),
                    b.anyTierEarnerCount(),
                    rarity.percent,
                    rarity.label,
                    rarity.tone,
                    pinSlotByKey.get(badgeKey),
                    shared
            ));
        }

        List<MilestoneBadgeView> milestonesWithPins = new ArrayList<>(pass.milestones.size());
        for (MilestoneBadgeView m : pass.milestones) {
            if (m.earned() && m.sharedWithViewer()) {
                sharedCount++;
            }
            if (m.earned() && m.rarityPercent() < lowestRarityPct) {
                lowestRarityPct = m.rarityPercent();
                rarestLabel = m.title() + " (" + m.rarityPercent() + "%)";
            }
            milestonesWithPins.add(new MilestoneBadgeView(
                    m.code(), m.badgeKey(), m.title(), m.description(), m.categoryLabel(), m.badgeIcon(),
                    m.earned(), m.earnedDateLabel(), m.detailNote(), m.currentValue(), m.targetValue(),
                    m.progressPercent(), m.progressLabel(), m.earnerCount(), m.rarityPercent(),
                    m.rarityLabel(), m.rarityTone(), pinSlotByKey.get(m.badgeKey()), m.sharedWithViewer()
            ));
        }

        List<PinnedSlotView> pinnedShowcase = resolvePinnedShowcase(targetSignals.pinnedBadges(), pass.challenges, milestonesWithPins);

        return new TrophyCabinetView(
                targetUser,
                ownCabinet,
                pass.totalEarnedBadges,
                seasonalBadges.size() + milestonesWithPins.size(),
                pass.goldBadgesCount,
                sharedCount,
                rarestLabel,
                ownCabinet ? pass.uncelebratedUnlocks : List.of(),
                pinnedShowcase,
                seasonalBadges,
                milestonesWithPins
        );
    }

    public MutationResult joinChallenge(User viewer, long challengeId) {
        Optional<ChallengeBundle> bundleOpt = challengeRepository.loadSingleChallengeBundle(challengeId, viewer.getId());
        if (bundleOpt.isEmpty()) {
            return new MutationResult(false, "Challenge not found.");
        }
        SeasonWindowState state = computeWindowState(bundleOpt.get().challenge(), LocalDate.now(clock));
        if (state == SeasonWindowState.ENDED) {
            return new MutationResult(false, "This seasonal challenge has already ended.");
        }
        int rows = challengeRepository.joinChallenge(viewer.getId(), challengeId);
        return rows > 0
                ? new MutationResult(true, "Joined '" + bundleOpt.get().challenge().title() + "'! Qualifying watches in this window count automatically.")
                : new MutationResult(false, "Could not join challenge.");
    }

    public MutationResult leaveChallenge(User viewer, long challengeId) {
        int rows = challengeRepository.softLeaveChallenge(viewer.getId(), challengeId);
        return rows > 0
                ? new MutationResult(true, "Left active tracking for this challenge. Any medallions you already earned remain in your Trophy Cabinet.")
                : new MutationResult(false, "You are not currently enrolled in this challenge.");
    }

    public void dismissCelebrations(User viewer) {
        challengeRepository.markAllUnlocksCelebrated(viewer.getId());
    }

    public MutationResult pinBadge(User viewer, int slot, String badgeKey) {
        if (slot < 1 || slot > 3) {
            return new MutationResult(false, "Showcase slot must be 1, 2, or 3.");
        }
        if (badgeKey == null || badgeKey.isBlank()) {
            return new MutationResult(false, "Invalid badge selection.");
        }
        String trimmedKey = badgeKey.trim();
        Set<String> earnedKeys = challengeRepository.findUserEarnedBadgeKeys(viewer.getId());
        if (!earnedKeys.contains(trimmedKey)) {
            return new MutationResult(false, "Unlock this medallion first before pinning it to your Showcase.");
        }
        challengeRepository.pinBadgeToShowcase(viewer.getId(), slot, trimmedKey);
        return new MutationResult(true, "Pinned medallion to Showcase Slot #" + slot + ".");
    }

    public MutationResult unpinBadge(User viewer, int slot) {
        if (slot < 1 || slot > 3) {
            return new MutationResult(false, "Invalid Showcase slot.");
        }
        challengeRepository.unpinBadgeSlot(viewer.getId(), slot);
        return new MutationResult(true, "Cleared Showcase Slot #" + slot + ".");
    }

    public Optional<Long> duplicateForNextSeason(User actor,
                                                 long sourceChallengeId,
                                                 String customTitle,
                                                 String seasonLabel,
                                                 LocalDate startDate,
                                                 LocalDate endDate) {
        if (!isAdminOrModerator(actor) || startDate == null || endDate == null || endDate.isBefore(startDate)) {
            return Optional.empty();
        }
        Optional<ChallengeBundle> srcOpt = challengeRepository.loadSingleChallengeBundle(sourceChallengeId, actor.getId());
        if (srcOpt.isEmpty()) {
            return Optional.empty();
        }
        String cleanLabel = (seasonLabel == null || seasonLabel.isBlank())
                ? startDate.format(SHORT_DATE)
                : seasonLabel.trim();
        String newTitle = (customTitle == null || customTitle.isBlank())
                ? srcOpt.get().challenge().title() + " (" + cleanLabel + ")"
                : customTitle.trim();
        if (newTitle.length() > 150) {
            newTitle = newTitle.substring(0, 150);
        }
        return challengeRepository.duplicateChallengeForSeason(
                sourceChallengeId,
                newTitle,
                cleanLabel.length() > 60 ? cleanLabel.substring(0, 60) : cleanLabel,
                startDate,
                endDate,
                actor.getId()
        );
    }

    // --- Evaluation & Persistence Core ---

    private EvaluationPass evaluateAndSync(long userId,
                                           List<ChallengeBundle> bundles,
                                           List<UserWatchLogRow> watchLogs,
                                           CrossFeatureSignals signals,
                                           LocalDate today,
                                           LocalDateTime now,
                                           List<CatalogCandidateRow> optionalCandidates) {
        return evaluateAndSync(userId, bundles, watchLogs, signals, today, now, optionalCandidates, Map.of(), Set.of());
    }

    private EvaluationPass evaluateAndSync(long userId,
                                           List<ChallengeBundle> bundles,
                                           List<UserWatchLogRow> watchLogs,
                                           CrossFeatureSignals signals,
                                           LocalDate today,
                                           LocalDateTime now,
                                           List<CatalogCandidateRow> optionalCandidates,
                                           Map<String, Integer> globalMilestoneCounts,
                                           Set<String> viewerEarnedKeys) {
        List<ChallengeSyncPatch> challengePatches = new ArrayList<>();
        List<UnlockToastView> uncelebrated = new ArrayList<>();
        List<EvaluatedChallenge> evaluatedChallenges = new ArrayList<>(bundles.size());

        int totalEarned = 0;
        int goldCount = 0;

        for (ChallengeBundle bundle : bundles) {
            EvaluatedChallenge ec = evaluateSingleChallenge(bundle, watchLogs, signals, today, now, optionalCandidates);
            evaluatedChallenges.add(ec);

            ChallengeCardView card = ec.card;
            if (card.permanentTier().isEarned()) {
                totalEarned++;
                if (card.permanentTier() == TierLevel.GOLD) {
                    goldCount++;
                }
            }

            UserChallengeRow uc = bundle.membership();
            if (uc != null) {
                boolean tierPromoted = ec.newPermanentTier.rank() > uc.currentTier().rank();
                boolean nextCelebrated = tierPromoted ? false : uc.celebrated();
                LocalDateTime nextEarnedAt = tierPromoted
                        ? now
                        : (uc.tierEarnedAt() != null ? uc.tierEarnedAt() : (ec.newPermanentTier.isEarned() ? now : null));
                boolean nextBadgeUnlocked = uc.badgeUnlocked() || ec.newPermanentTier == TierLevel.GOLD;

                if (uc.active() && (uc.completedCount() != card.liveProgress()
                        || tierPromoted
                        || nextBadgeUnlocked != uc.badgeUnlocked())) {
                    challengePatches.add(new ChallengeSyncPatch(
                            card.id(),
                            card.liveProgress(),
                            nextBadgeUnlocked,
                            ec.newPermanentTier.toDbValue(),
                            nextEarnedAt,
                            nextCelebrated
                    ));
                }

                if (!nextCelebrated && ec.newPermanentTier.isEarned()) {
                    uncelebrated.add(new UnlockToastView(
                            "CHALLENGE:" + card.id(),
                            card.badgeName(),
                            card.title() + " · " + ec.newPermanentTier.label() + " Medallion",
                            ec.newPermanentTier.tone(),
                            ec.newPermanentTier.label(),
                            card.badgeIcon()
                    ));
                }
            }
        }

        if (!challengePatches.isEmpty()) {
            challengeRepository.batchSyncUserChallengeProgress(userId, challengePatches);
        }

        MilestonePass mPass = evaluateMilestones(watchLogs, signals, now, globalMilestoneCounts, viewerEarnedKeys);
        if (!mPass.patches.isEmpty()) {
            challengeRepository.batchUpsertUserMilestones(userId, mPass.patches);
        }
        uncelebrated.addAll(mPass.uncelebratedToasts);
        totalEarned += mPass.earnedCount;
        goldCount += mPass.earnedCount; // Milestones are full gold-grade medallions

        return new EvaluationPass(evaluatedChallenges, mPass.views, uncelebrated, totalEarned, goldCount);
    }

    private EvaluatedChallenge evaluateSingleChallenge(ChallengeBundle bundle,
                                                       List<UserWatchLogRow> watchLogs,
                                                       CrossFeatureSignals signals,
                                                       LocalDate today,
                                                       LocalDateTime now,
                                                       List<CatalogCandidateRow> optionalCandidates) {
        ChallengeRow ch = bundle.challenge();
        List<CriterionRow> criteria = ensureCriteria(ch, bundle.criteria());
        UserChallengeRow uc = bundle.membership();
        boolean joined = uc != null && uc.active();
        SeasonWindowState windowState = computeWindowState(ch, today);

        String icon = (ch.badgeIcon() == null || ch.badgeIcon().isBlank()) ? "trophy" : ch.badgeIcon().trim();

        if (ch.format() == ChallengeFormat.BINGO) {
            return evaluateBingoChallenge(bundle, ch, criteria, uc, joined, windowState, watchLogs, signals, today, now, icon, optionalCandidates);
        }

        CriterionRow primary = criteria.get(0);
        int goldTarget = ch.tierGold() != null && ch.tierGold() > 0 ? ch.tierGold() : Math.max(1, ch.requiredCount());
        int silverTarget = ch.tierSilver() != null && ch.tierSilver() > 0
                ? Math.min(goldTarget, ch.tierSilver())
                : Math.max(1, (int) Math.ceil(goldTarget * 0.66));
        int bronzeTarget = ch.tierBronze() != null && ch.tierBronze() > 0
                ? Math.min(silverTarget, ch.tierBronze())
                : Math.max(1, (int) Math.ceil(goldTarget * 0.34));

        List<QualifyingWatchView> qualifying = new ArrayList<>();
        List<NearMissView> nearMisses = new ArrayList<>();

        if (primary.metric() == ChallengeMetric.SERIES_FINISHED) {
            Set<Long> baseline = uc != null ? uc.baselineSeriesIds() : Set.of();
            for (CompletedSeriesRow cs : signals.completedSeries()) {
                if (seriesCompletedInWindow(cs, ch.startDate(), ch.endDate(), baseline)) {
                    qualifying.add(new QualifyingWatchView(
                            cs.seriesMediaId(),
                            cs.title(),
                            "SERIES",
                            true,
                            resolvePosterUrl(cs.posterPath()),
                            cs.completedAt() != null ? "Finished " + cs.completedAt().toLocalDate().format(MONTH_DAY) : "Completed Series",
                            "Full TV Series Completed"
                    ));
                }
            }
        } else {
            Set<Long> seenMediaIds = new HashSet<>();
            Set<String> seenCountries = new LinkedHashSet<>();

            for (UserWatchLogRow log : watchLogs) {
                MediaItem m = log.media();
                if (m == null || m.getId() == null) {
                    continue;
                }
                List<String> failures = checkLogAgainstCriterion(log, ch, primary, bundle.poolMediaIds());
                if (failures.isEmpty()) {
                    if (!seenMediaIds.add(m.getId())) {
                        continue;
                    }
                    if (primary.metric() == ChallengeMetric.DISTINCT_COUNTRIES) {
                        String normCountry = TmdbService.canonicalizeCountry(m.getCountry());
                        if (!seenCountries.add(normCountry.toLowerCase(Locale.ROOT))) {
                            continue;
                        }
                        qualifying.add(toQualifyingWatch(log, "Stamp: " + normCountry));
                    } else {
                        qualifying.add(toQualifyingWatch(log, describeMatchChip(m, log, primary)));
                    }
                } else if (failures.size() == 1 && nearMisses.size() < 4 && !seenMediaIds.contains(m.getId())) {
                    String singleFail = failures.get(0);
                    if (!singleFail.isEmpty()) {
                        nearMisses.add(new NearMissView(m.getId(), m.getTitle(), isSeriesType(m.getMediaType()), singleFail));
                    }
                }
            }
        }

        int liveProgress = qualifying.size();
        TierLevel liveTier = computeTier(liveProgress, bronzeTarget, silverTarget, goldTarget);
        TierLevel storedTier = uc != null ? uc.currentTier() : TierLevel.NONE;
        TierLevel permanentTier = joined || storedTier.isEarned()
                ? (joined ? TierLevel.max(storedTier, liveTier) : storedTier)
                : TierLevel.NONE;

        LocalDateTime effectiveEarnedAt = uc != null && uc.tierEarnedAt() != null
                ? uc.tierEarnedAt()
                : (permanentTier.rank() > storedTier.rank() ? now : null);

        int pct = Math.min(100, (int) Math.round(liveProgress * 100.0 / Math.max(1, goldTarget)));
        double dashOffset = computeDashOffset(pct);
        String unit = switch (primary.metric()) {
            case DISTINCT_COUNTRIES -> "countries";
            case SERIES_FINISHED -> "series";
            case TITLES -> "titles";
        };

        PaceView pace = computePace(windowState, today, ch.endDate(), liveProgress, bronzeTarget, silverTarget, goldTarget, unit);

        ChallengeCardView card = new ChallengeCardView(
                ch.id(),
                ch.title(),
                ch.description(),
                ch.badgeName(),
                icon,
                ch.format(),
                false,
                ch.seasonLabel(),
                formatDateRange(ch.startDate(), ch.endDate()),
                windowState,
                joined,
                !joined && windowState != SeasonWindowState.ENDED,
                joined,
                liveProgress,
                bronzeTarget,
                silverTarget,
                goldTarget,
                unit,
                pct,
                dashOffset,
                liveTier,
                permanentTier,
                effectiveEarnedAt != null ? effectiveEarnedAt.toLocalDate().format(SHORT_DATE) : null,
                permanentTier.rank() > liveTier.rank(),
                pace,
                bundle.activeParticipantCount(),
                bundle.goldEarnerCount(),
                List.of(),
                0,
                qualifying.size() > 4 ? qualifying.subList(0, 4) : qualifying
        );

        return new EvaluatedChallenge(bundle, card, permanentTier, qualifying, nearMisses, List.of(), List.of());
    }

    private EvaluatedChallenge evaluateBingoChallenge(ChallengeBundle bundle,
                                                      ChallengeRow ch,
                                                      List<CriterionRow> criteria,
                                                      UserChallengeRow uc,
                                                      boolean joined,
                                                      SeasonWindowState windowState,
                                                      List<UserWatchLogRow> watchLogs,
                                                      CrossFeatureSignals signals,
                                                      LocalDate today,
                                                      LocalDateTime now,
                                                      String icon,
                                                      List<CatalogCandidateRow> optionalCandidates) {
        CriterionRow[] grid = new CriterionRow[9];
        for (CriterionRow cr : criteria) {
            if (cr.position() >= 0 && cr.position() < 9) {
                grid[cr.position()] = cr;
            }
        }
        for (int i = 0; i < 9; i++) {
            if (grid[i] == null) {
                grid[i] = new CriterionRow(0L, ch.id(), i, "Free Cinema Choice", ChallengeMetric.TITLES,
                        null, null, null, null, null, null, null, null, null, null, null,
                        false, false, false, RewatchPolicy.ALLOW, null, 1);
            }
        }

        Set<Long> baselineSeries = uc != null ? uc.baselineSeriesIds() : Set.of();
        @SuppressWarnings("unchecked")
        List<QualifyingWatchView>[] cellCandidates = new List[9];

        for (int pos = 0; pos < 9; pos++) {
            CriterionRow cr = grid[pos];
            List<QualifyingWatchView> matches = new ArrayList<>();
            Set<Long> seenMedia = new HashSet<>();

            if (cr.metric() == ChallengeMetric.SERIES_FINISHED) {
                for (CompletedSeriesRow cs : signals.completedSeries()) {
                    if (seriesCompletedInWindow(cs, ch.startDate(), ch.endDate(), baselineSeries)
                            && seenMedia.add(cs.seriesMediaId())) {
                        matches.add(new QualifyingWatchView(
                                cs.seriesMediaId(),
                                cs.title(),
                                "SERIES",
                                true,
                                resolvePosterUrl(cs.posterPath()),
                                cs.completedAt() != null ? "Finished " + cs.completedAt().toLocalDate().format(MONTH_DAY) : "Completed",
                                cr.label()
                        ));
                        if (matches.size() >= 9) break;
                    }
                }
            } else {
                for (UserWatchLogRow log : watchLogs) {
                    if (log.media() == null || log.media().getId() == null) continue;
                    if (seenMedia.contains(log.media().getId())) continue;
                    if (checkLogAgainstCriterion(log, ch, cr, bundle.poolMediaIds()).isEmpty()) {
                        seenMedia.add(log.media().getId());
                        matches.add(toQualifyingWatch(log, cr.label()));
                        if (matches.size() >= 9) break;
                    }
                }
            }
            cellCandidates[pos] = matches;
        }

        BingoSolution solution = solveBingoOptimal(cellCandidates);

        List<BingoCellView> cellViews = new ArrayList<>(9);
        List<QualifyingWatchView> matchedWatches = new ArrayList<>();
        for (int pos = 0; pos < 9; pos++) {
            QualifyingWatchView assigned = solution.assigned[pos];
            if (assigned != null) {
                matchedWatches.add(assigned);
            }
            int pickCount = 0;
            if (assigned == null && optionalCandidates != null) {
                CriterionRow cr = grid[pos];
                for (CatalogCandidateRow cand : optionalCandidates) {
                    if (matchesCandidateMedia(cand, cr, bundle.poolMediaIds(), Set.of())) {
                        pickCount++;
                    }
                }
            }
            cellViews.add(new BingoCellView(
                    pos,
                    BINGO_CODES[pos],
                    grid[pos].label(),
                    assigned != null,
                    assigned,
                    pickCount
            ));
        }

        List<BingoLineView> lineViews = new ArrayList<>(8);
        for (int li = 0; li < BINGO_LINE_MASKS.length; li++) {
            int mask = BINGO_LINE_MASKS[li];
            boolean done = (solution.filledBitmask & mask) == mask;
            List<Integer> positions = new ArrayList<>(3);
            for (int bit = 0; bit < 9; bit++) {
                if ((mask & (1 << bit)) != 0) {
                    positions.add(bit);
                }
            }
            lineViews.add(new BingoLineView(BINGO_LINE_NAMES[li], done, positions));
        }

        int bronzeLines = ch.tierBronze() != null && ch.tierBronze() > 0 ? ch.tierBronze() : 1;
        int silverLines = ch.tierSilver() != null && ch.tierSilver() > 0 ? ch.tierSilver() : 3;
        int goldLines = ch.tierGold() != null && ch.tierGold() > 0 ? ch.tierGold() : 8;

        int completedLines = solution.completedLines;
        TierLevel liveTier = computeTier(completedLines, bronzeLines, silverLines, goldLines);
        TierLevel storedTier = uc != null ? uc.currentTier() : TierLevel.NONE;
        TierLevel permanentTier = joined || storedTier.isEarned()
                ? (joined ? TierLevel.max(storedTier, liveTier) : storedTier)
                : TierLevel.NONE;

        LocalDateTime effectiveEarnedAt = uc != null && uc.tierEarnedAt() != null
                ? uc.tierEarnedAt()
                : (permanentTier.rank() > storedTier.rank() ? now : null);

        int pct = solution.filledCount == 9
                ? 100
                : Math.min(96, (int) Math.round(solution.filledCount * 100.0 / 9.0));
        PaceView pace = computePace(windowState, today, ch.endDate(), completedLines, bronzeLines, silverLines, goldLines, "lines");

        ChallengeCardView card = new ChallengeCardView(
                ch.id(),
                ch.title(),
                ch.description(),
                ch.badgeName(),
                icon,
                ChallengeFormat.BINGO,
                true,
                ch.seasonLabel(),
                formatDateRange(ch.startDate(), ch.endDate()),
                windowState,
                joined,
                !joined && windowState != SeasonWindowState.ENDED,
                joined,
                completedLines,
                bronzeLines,
                silverLines,
                goldLines,
                "lines",
                pct,
                computeDashOffset(pct),
                liveTier,
                permanentTier,
                effectiveEarnedAt != null ? effectiveEarnedAt.toLocalDate().format(SHORT_DATE) : null,
                permanentTier.rank() > liveTier.rank(),
                pace,
                bundle.activeParticipantCount(),
                bundle.goldEarnerCount(),
                cellViews,
                completedLines,
                matchedWatches.size() > 4 ? matchedWatches.subList(0, 4) : matchedWatches
        );

        return new EvaluatedChallenge(bundle, card, permanentTier, matchedWatches, List.of(), cellViews, lineViews);
    }

    /**
     * Exact 9-cell branch-and-bound solver: each distinct media_id can fill at most 1 square,
     * maximizing (filledCount, completedLines) so a valid 3-in-a-row line is never missed.
     */
    static BingoSolution solveBingoOptimal(List<QualifyingWatchView>[] cellCandidates) {
        BingoSearchState state = new BingoSearchState();
        QualifyingWatchView[] current = new QualifyingWatchView[9];
        Set<Long> usedMediaIds = new HashSet<>(16);
        searchBingo(0, 0, 0, cellCandidates, usedMediaIds, current, state);
        return new BingoSolution(state.bestAssigned, state.bestFilled, state.bestLines, state.bestMask);
    }

    private static void searchBingo(int idx,
                                    int filledCount,
                                    int mask,
                                    List<QualifyingWatchView>[] cellCandidates,
                                    Set<Long> usedMediaIds,
                                    QualifyingWatchView[] current,
                                    BingoSearchState state) {
        if (filledCount + (9 - idx) < state.bestFilled) {
            return;
        }
        if (idx == 9) {
            int lines = countBingoLines(mask);
            int score = filledCount * 100 + lines * 10;
            if (score > state.bestScore) {
                state.bestScore = score;
                state.bestFilled = filledCount;
                state.bestLines = lines;
                state.bestMask = mask;
                System.arraycopy(current, 0, state.bestAssigned, 0, 9);
            }
            return;
        }

        List<QualifyingWatchView> options = cellCandidates[idx];
        if (options != null) {
            for (QualifyingWatchView opt : options) {
                if (usedMediaIds.add(opt.mediaId())) {
                    current[idx] = opt;
                    searchBingo(idx + 1, filledCount + 1, mask | (1 << idx), cellCandidates, usedMediaIds, current, state);
                    current[idx] = null;
                    usedMediaIds.remove(opt.mediaId());
                    if (state.bestFilled == 9) {
                        return;
                    }
                }
            }
        }
        searchBingo(idx + 1, filledCount, mask, cellCandidates, usedMediaIds, current, state);
    }

    static int countBingoLines(int bitmask) {
        int lines = 0;
        for (int lineMask : BINGO_LINE_MASKS) {
            if ((bitmask & lineMask) == lineMask) {
                lines++;
            }
        }
        return lines;
    }

    // --- Rule & Constraint Matching ---

    List<String> checkLogAgainstCriterion(UserWatchLogRow log,
                                          ChallengeRow ch,
                                          CriterionRow cr,
                                          Set<Long> poolMediaIds) {
        List<String> failures = new ArrayList<>(2);
        MediaItem m = log.media();

        // 1. Seasonal window + 24h UTC opening-night grace buffer
        if (ch.startDate() != null && log.watchedDate() != null && log.watchedDate().isBefore(ch.startDate())) {
            long daysEarly = ChronoUnit.DAYS.between(log.watchedDate(), ch.startDate());
            failures.add(daysEarly <= 45
                    ? "Watched " + log.watchedDate().format(MONTH_DAY) + " (before " + ch.startDate().format(MONTH_DAY) + " season start)"
                    : "");
        } else if (ch.endDate() != null && log.watchedDate() != null && log.watchedDate().isAfter(ch.endDate())) {
            failures.add("Watched after season ended (" + ch.endDate().format(MONTH_DAY) + ")");
        } else if (ch.startDate() != null && log.createdAt() != null
                && log.createdAt().isBefore(ch.startDate().atStartOfDay().minusHours(24))) {
            failures.add("Logged before the season opened");
        }

        // 2. Rewatch policy
        if (cr.rewatchPolicy() == RewatchPolicy.FIRST_WATCH_ONLY && log.rewatch()) {
            failures.add("Logged as a rewatch (requires first-time watch)");
        } else if (cr.rewatchPolicy() == RewatchPolicy.REWATCH_ONLY && !log.rewatch()) {
            failures.add("Requires a rewatch entry");
        }

        // 3. Review critique length
        if (cr.minReviewChars() != null && cr.minReviewChars() > 0 && log.reviewCharCount() < cr.minReviewChars()) {
            failures.add("Review is " + log.reviewCharCount() + " chars (needs " + cr.minReviewChars() + "+ chars)");
        }

        // 4. Owned subscription check
        if (cr.ownedPlatformOnly() && !log.onOwnedPlatform()) {
            failures.add("Not on one of your active subscription platforms");
        }

        // 5. Media metadata constraints
        checkMediaMetadataConstraints(m, cr, poolMediaIds, failures);
        return failures;
    }

    private boolean matchesCandidateMedia(CatalogCandidateRow cand,
                                          CriterionRow cr,
                                          Set<Long> poolMediaIds,
                                          Set<String> excludedLowerCountries) {
        if (cr.rewatchPolicy() == RewatchPolicy.REWATCH_ONLY) {
            return false; // Unwatched catalog items cannot be rewatches yet
        }
        if (cr.ownedPlatformOnly() && !cand.onOwnedPlatform()) {
            return false;
        }
        if (cr.metric() == ChallengeMetric.SERIES_FINISHED) {
            return isSeriesType(cand.media().getMediaType());
        }
        List<String> failures = new ArrayList<>(1);
        checkMediaMetadataConstraints(cand.media(), cr, poolMediaIds, failures);
        if (!failures.isEmpty()) {
            return false;
        }
        if (cr.metric() == ChallengeMetric.DISTINCT_COUNTRIES && !excludedLowerCountries.isEmpty()) {
            String normCountry = TmdbService.canonicalizeCountry(cand.media().getCountry()).toLowerCase(Locale.ROOT);
            return !excludedLowerCountries.contains(normCountry);
        }
        return true;
    }

    static void checkMediaMetadataConstraints(MediaItem m,
                                              CriterionRow cr,
                                              Set<Long> poolMediaIds,
                                              List<String> failures) {
        boolean isSeries = isSeriesType(m.getMediaType());

        if (cr.poolOnly() && (m.getId() == null || !poolMediaIds.contains(m.getId()))) {
            failures.add("Not in this challenge's curated selection pool");
        }

        if (cr.mediaType() != null && !cr.mediaType().isBlank()) {
            String reqType = cr.mediaType().trim().toUpperCase(Locale.ROOT);
            if ("MOVIE".equals(reqType) && isSeries) {
                failures.add("TV series excluded (movies only)");
            } else if (("SERIES".equals(reqType) || "TV".equals(reqType)) && !isSeries) {
                failures.add("Movies excluded (TV series only)");
            }
        }

        // Movie-only runtime rule (Q9): TV runtime_minutes is per-episode
        if (cr.minRuntime() != null || cr.maxRuntime() != null) {
            boolean explicitlyAllowsSeries = cr.mediaType() != null
                    && ("SERIES".equalsIgnoreCase(cr.mediaType().trim()) || "TV".equalsIgnoreCase(cr.mediaType().trim()));
            if (isSeries && !explicitlyAllowsSeries) {
                failures.add("Runtime challenges apply to feature movies only");
            } else {
                int rt = m.getRuntimeMinutes();
                if (cr.maxRuntime() != null && rt > cr.maxRuntime()) {
                    failures.add(rt + "m exceeds the <= " + cr.maxRuntime() + "m limit");
                }
                if (cr.minRuntime() != null && rt < cr.minRuntime()) {
                    failures.add(rt + "m is shorter than the " + cr.minRuntime() + "m minimum");
                }
            }
        }

        if (cr.minYear() != null || cr.maxYear() != null) {
            Integer yr = m.getReleaseYear();
            if (yr == null) {
                failures.add("Missing release year");
            } else {
                if (cr.minYear() != null && yr < cr.minYear()) {
                    failures.add("Released in " + yr + " (requires " + cr.minYear() + "+)");
                }
                if (cr.maxYear() != null && yr > cr.maxYear()) {
                    failures.add("Released in " + yr + " (requires <= " + cr.maxYear() + ")");
                }
            }
        }

        if (cr.familySafeOnly() && !m.isFamilySafe()) {
            failures.add("Not marked Family-Safe");
        }

        boolean hasGenreRule = cr.genre() != null && !cr.genre().isBlank();
        boolean hasVibeRule = cr.vibeTag() != null && !cr.vibeTag().isBlank();
        if (hasGenreRule || hasVibeRule) {
            boolean genreOk = hasGenreRule && matchesGenreOrSafeVibe(m, cr.genre().trim());
            boolean vibeOk = hasVibeRule && hasVibeToken(m.getVibeTags(), cr.vibeTag().trim());
            // When both genre & vibe are specified (e.g. Comedy OR Comfort Watch), accept either
            boolean passed = (hasGenreRule && hasVibeRule) ? (genreOk || vibeOk) : (hasGenreRule ? genreOk : vibeOk);
            if (!passed) {
                String target = hasGenreRule ? cr.genre().trim() : cr.vibeTag().trim();
                failures.add("Does not match " + target + " genre/vibe");
            }
        }

        if (cr.country() != null && !cr.country().isBlank()) {
            String itemCountry = TmdbService.canonicalizeCountry(m.getCountry());
            String reqCountry = TmdbService.canonicalizeCountry(cr.country());
            if (!itemCountry.equalsIgnoreCase(reqCountry)) {
                failures.add("Country is " + itemCountry + " (requires " + reqCountry + ")");
            }
        }

        if (cr.region() != null && !cr.region().isBlank()) {
            String itemCountry = TmdbService.canonicalizeCountry(m.getCountry());
            if (!matchesRegion(itemCountry, cr.region())) {
                failures.add("Country " + itemCountry + " is outside " + cr.region());
            }
        }

        if (cr.originalLanguage() != null && !cr.originalLanguage().isBlank()) {
            if (!matchesOriginalLanguage(m, cr.originalLanguage().trim())) {
                failures.add("Language does not match " + cr.originalLanguage());
            }
        }

        if (cr.director() != null && !cr.director().isBlank()) {
            String dir = m.getDirector();
            if (dir == null || !dir.toLowerCase(Locale.ROOT).contains(cr.director().trim().toLowerCase(Locale.ROOT))) {
                failures.add("Not directed/created by " + cr.director().trim());
            }
        }
    }

    static boolean matchesGenreOrSafeVibe(MediaItem m, String requiredGenre) {
        String req = requiredGenre.trim().toLowerCase(Locale.ROOT);
        Set<String> canonicalGenres = extractCanonicalGenreTokens(m);

        if ("anime".equals(req)) {
            return canonicalGenres.contains("anime") || canonicalGenres.contains("animation");
        }
        if ("sci-fi".equals(req) || "science fiction".equals(req)) {
            return canonicalGenres.contains("sci-fi");
        }
        if (canonicalGenres.contains(req)) {
            return true;
        }

        // Strictly unambiguous 1-to-1 vibe fallbacks (no Psychological -> Horror false positives)
        return switch (req) {
            case "thriller", "mystery" -> hasVibeToken(m.getVibeTags(), "Fast-Paced Thriller")
                    || hasVibeToken(m.getVibeTags(), "Whodunit");
            case "romance" -> hasVibeToken(m.getVibeTags(), "Heartwarming");
            case "comedy" -> hasVibeToken(m.getVibeTags(), "Laugh Out Loud");
            default -> false;
        };
    }

    static Set<String> extractCanonicalGenreTokens(MediaItem m) {
        Set<String> tokens = new LinkedHashSet<>();
        if (m.getGenre() == null || m.getGenre().isBlank()) {
            return tokens;
        }
        String canonicalCountry = TmdbService.canonicalizeCountry(m.getCountry());
        boolean isJapanese = "Japan".equalsIgnoreCase(canonicalCountry)
                || "ja".equalsIgnoreCase(m.getOriginalLanguage());

        for (String raw : m.getGenre().split(",")) {
            String g = raw.trim().toLowerCase(Locale.ROOT);
            if (g.isEmpty()) continue;
            switch (g) {
                case "action & adventure" -> {
                    tokens.add("action");
                    tokens.add("adventure");
                }
                case "sci-fi & fantasy" -> {
                    tokens.add("sci-fi");
                    tokens.add("fantasy");
                }
                case "science fiction" -> tokens.add("sci-fi");
                case "war & politics" -> tokens.add("war");
                case "animation" -> {
                    tokens.add("animation");
                    if (isJapanese) tokens.add("anime");
                }
                default -> tokens.add(g);
            }
        }
        return tokens;
    }

    static boolean matchesOriginalLanguage(MediaItem m, String ruleLang) {
        String resolvedLang = resolveNormalizedLanguage(m);
        if ("NON_ENGLISH".equalsIgnoreCase(ruleLang)) {
            if (resolvedLang != null) {
                return !"en".equalsIgnoreCase(resolvedLang);
            }
            String country = TmdbService.canonicalizeCountry(m.getCountry());
            return !ENGLISH_MAJORITY_COUNTRIES.contains(country);
        }
        if (resolvedLang != null && resolvedLang.equalsIgnoreCase(ruleLang)) {
            return true;
        }
        // Safe country fallback when language is missing on un-enriched rows
        if ("bn".equalsIgnoreCase(ruleLang)) {
            return "Bangladesh".equalsIgnoreCase(TmdbService.canonicalizeCountry(m.getCountry()));
        }
        return false;
    }

    static String resolveNormalizedLanguage(MediaItem m) {
        if (m.getOriginalLanguage() != null && !m.getOriginalLanguage().isBlank()) {
            return m.getOriginalLanguage().trim().toLowerCase(Locale.ROOT);
        }
        String country = TmdbService.canonicalizeCountry(m.getCountry());
        return switch (country) {
            case "Bangladesh" -> "bn";
            case "Japan" -> "ja";
            case "South Korea" -> "ko";
            case "USA", "UK", "Australia", "Canada" -> "en";
            case "France" -> "fr";
            case "Spain", "Mexico" -> "es";
            case "Iran" -> "fa";
            default -> null;
        };
    }

    private static boolean matchesRegion(String canonicalCountry, String region) {
        return switch (region.trim().toUpperCase(Locale.ROOT)) {
            case "SOUTH_ASIA" -> SOUTH_ASIA.contains(canonicalCountry);
            case "EAST_ASIA" -> EAST_ASIA.contains(canonicalCountry);
            default -> false;
        };
    }

    private static boolean hasVibeToken(String vibeTags, String target) {
        if (vibeTags == null || vibeTags.isBlank()) return false;
        String lowerTarget = target.trim().toLowerCase(Locale.ROOT);
        for (String tok : vibeTags.split(",")) {
            if (tok.trim().toLowerCase(Locale.ROOT).contains(lowerTarget)) {
                return true;
            }
        }
        return false;
    }

    private static boolean seriesCompletedInWindow(CompletedSeriesRow cs,
                                                   LocalDate startDate,
                                                   LocalDate endDate,
                                                   Set<Long> baselineSeriesIds) {
        if (cs.completedAt() != null) {
            LocalDate compDate = cs.completedAt().toLocalDate();
            if (startDate != null && compDate.isBefore(startDate)) return false;
            if (endDate != null && compDate.isAfter(endDate)) return false;
            return true;
        }
        return !baselineSeriesIds.contains(cs.seriesMediaId());
    }

    // --- Lifetime Milestones (20 Badges across 14 Families) ---

    private MilestonePass evaluateMilestones(List<UserWatchLogRow> watchLogs,
                                             CrossFeatureSignals signals,
                                             LocalDateTime now,
                                             Map<String, Integer> globalCounts,
                                             Set<String> viewerEarnedKeys) {
        int totalLogs = watchLogs.size();
        int movieMinutes = 0;
        int rewatchCount = 0;
        int criticCount = 0;
        Set<Long> backlogMediaIds = new HashSet<>();
        Set<String> distinctCountries = new HashSet<>();
        Set<String> distinctLanguages = new HashSet<>();
        Set<Integer> distinctDecades = new HashSet<>();
        Set<String> distinctGenres = new HashSet<>();
        Map<String, Set<Long>> mediaIdsByDirector = new LinkedHashMap<>();
        Map<String, String> displayDirectorByKey = new HashMap<>();

        for (UserWatchLogRow log : watchLogs) {
            MediaItem m = log.media();
            if (m == null) continue;

            if (!isSeriesType(m.getMediaType())) {
                movieMinutes += Math.max(0, m.getRuntimeMinutes());
            }
            if (log.rewatch()) rewatchCount++;
            if (log.reviewCharCount() >= 200) criticCount++;
            if (log.wasOnWatchlistBefore() && m.getId() != null) {
                backlogMediaIds.add(m.getId());
            }
            if (m.getCountry() != null && !m.getCountry().isBlank()) {
                distinctCountries.add(TmdbService.canonicalizeCountry(m.getCountry()).toLowerCase(Locale.ROOT));
            }
            String lang = resolveNormalizedLanguage(m);
            if (lang != null) {
                distinctLanguages.add(lang);
            }
            if (m.getReleaseYear() != null && m.getReleaseYear() >= 1880) {
                distinctDecades.add((m.getReleaseYear() / 10) * 10);
            }
            distinctGenres.addAll(extractCanonicalGenreTokens(m));

            if (m.getDirector() != null && !m.getDirector().isBlank() && m.getId() != null) {
                for (String rawDir : m.getDirector().split(",")) {
                    String cleanDir = rawDir.trim();
                    if (!cleanDir.isEmpty()) {
                        String key = cleanDir.toLowerCase(Locale.ROOT);
                        displayDirectorByKey.putIfAbsent(key, cleanDir);
                        mediaIdsByDirector.computeIfAbsent(key, k -> new LinkedHashSet<>()).add(m.getId());
                    }
                }
            }
        }

        int totalHours = (movieMinutes + Math.max(0, signals.episodeMinutesWatched())) / 60;

        int maxAuteurCount = 0;
        String topAuteurName = null;
        for (Map.Entry<String, Set<Long>> entry : mediaIdsByDirector.entrySet()) {
            int cnt = entry.getValue().size();
            if (cnt > maxAuteurCount) {
                maxAuteurCount = cnt;
                topAuteurName = displayDirectorByKey.get(entry.getKey());
            }
        }
        String auteurNote = (topAuteurName != null && maxAuteurCount >= 3)
                ? topAuteurName + " · " + maxAuteurCount + " titles"
                : null;

        Map<String, EarnedMilestoneRow> existingMap = new HashMap<>();
        for (EarnedMilestoneRow em : signals.earnedMilestones()) {
            existingMap.put(em.code(), em);
        }

        List<MilestoneSyncPatch> patches = new ArrayList<>();
        List<UnlockToastView> toasts = new ArrayList<>();
        List<MilestoneBadgeView> views = new ArrayList<>(MILESTONE_SPECS.size());
        int earnedTotal = 0;

        for (MilestoneSpec spec : MILESTONE_SPECS) {
            int val = switch (spec.code) {
                case "LOGS_1", "LOGS_10", "LOGS_50", "LOGS_100" -> totalLogs;
                case "HOURS_24", "HOURS_100" -> totalHours;
                case "COUNTRIES_5", "COUNTRIES_10" -> distinctCountries.size();
                case "LANGUAGES_5" -> distinctLanguages.size();
                case "AUTEUR_3" -> maxAuteurCount;
                case "DECADES_5" -> distinctDecades.size();
                case "GENRES_8" -> distinctGenres.size();
                case "SERIES_1", "SERIES_5" -> signals.completedSeries().size();
                case "REWATCH_5" -> rewatchCount;
                case "CRITIC_10" -> criticCount;
                case "BACKLOG_10" -> backlogMediaIds.size();
                case "POSTS_10" -> signals.discussionPostCount();
                case "GUARDIAN_10" -> signals.advisoryMediaCount();
                case "FRANCHISE_1" -> signals.completedFranchiseCount();
                default -> 0;
            };

            EarnedMilestoneRow existing = existingMap.get(spec.code);
            boolean newlyEarned = existing == null && val >= spec.target;
            boolean isEarned = existing != null || newlyEarned;
            String note = "AUTEUR_3".equals(spec.code)
                    ? (auteurNote != null ? auteurNote : (existing != null ? existing.detailNote() : null))
                    : (existing != null ? existing.detailNote() : null);

            if (newlyEarned) {
                patches.add(new MilestoneSyncPatch(spec.code, now, false, note));
            } else if (existing != null && note != null && !note.equals(existing.detailNote())) {
                patches.add(new MilestoneSyncPatch(spec.code, existing.earnedAt() != null ? existing.earnedAt() : now, existing.celebrated(), note));
            }

            boolean celebrated = existing != null ? existing.celebrated() : false;
            if (isEarned) {
                earnedTotal++;
                if (newlyEarned || !celebrated) {
                    toasts.add(new UnlockToastView(
                            "MILESTONE:" + spec.code,
                            spec.title,
                            note != null ? note : spec.description,
                            "gold",
                            "Milestone",
                            spec.icon
                    ));
                }
            }

            LocalDateTime earnedAt = existing != null && existing.earnedAt() != null
                    ? existing.earnedAt()
                    : (newlyEarned ? now : null);
            int globalCnt = globalCounts.getOrDefault(spec.code, 0) + (newlyEarned ? 1 : 0);
            if (isEarned && globalCnt == 0) globalCnt = 1;
            RarityInfo rarity = computeRarity(globalCnt, signals.activeWatchersCount());

            int clamped = Math.min(val, spec.target);
            int pct = Math.min(100, (int) Math.round(clamped * 100.0 / Math.max(1, spec.target)));
            String badgeKey = "MILESTONE:" + spec.code;

            views.add(new MilestoneBadgeView(
                    spec.code,
                    badgeKey,
                    spec.title,
                    spec.description,
                    spec.category,
                    spec.icon,
                    isEarned,
                    earnedAt != null ? earnedAt.toLocalDate().format(SHORT_DATE) : null,
                    note,
                    val,
                    spec.target,
                    pct,
                    Math.min(val, spec.target) + " / " + spec.target + " " + spec.unit,
                    globalCnt,
                    rarity.percent,
                    rarity.label,
                    rarity.tone,
                    null,
                    viewerEarnedKeys.contains(badgeKey)
            ));
        }

        return new MilestonePass(views, patches, toasts, earnedTotal);
    }

    // --- Help-Me-Finish Recommendations ---

    private RecommendationResult buildRecommendations(ChallengeBundle bundle,
                                                      EvaluatedChallenge ec,
                                                      List<CatalogCandidateRow> candidates,
                                                      Integer selectedBingoCell) {
        Comparator<CatalogCandidateRow> ranker = Comparator
                .comparing(CatalogCandidateRow::onOwnedPlatform).reversed()
                .thenComparing(Comparator.comparing(CatalogCandidateRow::inActiveWatchlist).reversed())
                .thenComparing((CatalogCandidateRow c) -> c.circleAvgScore() != null ? c.circleAvgScore() : -1.0, Comparator.reverseOrder())
                .thenComparing(Comparator.comparingDouble((CatalogCandidateRow c) -> computeBayesianTmdbScore(c.media())).reversed())
                .thenComparingInt(c -> c.media().getRuntimeMinutes() > 0 ? c.media().getRuntimeMinutes() : 999)
                .thenComparingLong(c -> c.media().getId());

        List<CatalogCandidateRow> sorted = new ArrayList<>(candidates);
        sorted.sort(ranker);

        List<CriterionRow> criteria = ensureCriteria(bundle.challenge(), bundle.criteria());
        List<HelpMeFinishPickView> picks = new ArrayList<>();
        int totalEligible = 0;
        int ownedEligible = 0;

        if (bundle.challenge().format() == ChallengeFormat.BINGO) {
            Set<Integer> openPositions = new LinkedHashSet<>();
            for (BingoCellView cell : ec.bingoCells) {
                if (!cell.filled()) {
                    if (selectedBingoCell == null || selectedBingoCell.equals(cell.position())) {
                        openPositions.add(cell.position());
                    }
                }
            }

            Map<Integer, CriterionRow> criterionByPos = new HashMap<>();
            for (CriterionRow cr : criteria) {
                criterionByPos.put(cr.position(), cr);
            }

            Set<Long> anyEligibleIds = new HashSet<>();
            Set<Long> ownedEligibleIds = new HashSet<>();
            Set<Long> pickedMediaIds = new HashSet<>();

            int maxPerCell = selectedBingoCell != null ? 6 : 2;
            for (int pos : openPositions) {
                CriterionRow cr = criterionByPos.get(pos);
                if (cr == null) continue;
                int addedForCell = 0;
                for (CatalogCandidateRow cand : sorted) {
                    if (matchesCandidateMedia(cand, cr, bundle.poolMediaIds(), Set.of())) {
                        anyEligibleIds.add(cand.media().getId());
                        if (cand.onOwnedPlatform()) ownedEligibleIds.add(cand.media().getId());
                        if (addedForCell < maxPerCell && picks.size() < 6 && pickedMediaIds.add(cand.media().getId())) {
                            picks.add(toPickView(cand, BINGO_CODES[pos] + " · " + cr.label(), pos));
                            addedForCell++;
                        }
                    }
                }
            }
            totalEligible = anyEligibleIds.size();
            ownedEligible = ownedEligibleIds.size();
        } else {
            CriterionRow primary = criteria.get(0);
            Set<String> stampedCountries = new HashSet<>();
            if (primary.metric() == ChallengeMetric.DISTINCT_COUNTRIES) {
                for (QualifyingWatchView qw : ec.qualifyingWatches) {
                    if (qw.whyItCounted() != null && qw.whyItCounted().startsWith("Stamp: ")) {
                        stampedCountries.add(qw.whyItCounted().substring(7).trim().toLowerCase(Locale.ROOT));
                    }
                }
            }

            for (CatalogCandidateRow cand : sorted) {
                if (matchesCandidateMedia(cand, primary, bundle.poolMediaIds(), stampedCountries)) {
                    totalEligible++;
                    if (cand.onOwnedPlatform()) ownedEligible++;
                    if (picks.size() < 4) {
                        String highlight = primary.metric() == ChallengeMetric.DISTINCT_COUNTRIES
                                ? "New Stamp: " + TmdbService.canonicalizeCountry(cand.media().getCountry())
                                : buildCandidateHighlight(cand.media(), primary);
                        picks.add(toPickView(cand, highlight, 0));
                    }
                }
            }
        }

        return new RecommendationResult(picks, totalEligible, ownedEligible);
    }

    // --- Formatting & Helpers ---

    private static PaceView computePace(SeasonWindowState state,
                                        LocalDate today,
                                        LocalDate endDate,
                                        int liveProgress,
                                        int bronze,
                                        int silver,
                                        int gold,
                                        String unit) {
        if (liveProgress >= gold) {
            return new PaceView("Gold Complete", "Maximum seasonal tier achieved", 0L, 0, "Gold");
        }
        int nextTarget = liveProgress < bronze ? bronze : (liveProgress < silver ? silver : gold);
        String nextLabel = liveProgress < bronze ? "Bronze" : (liveProgress < silver ? "Silver" : "Gold");
        int needed = Math.max(1, nextTarget - liveProgress);

        if (state == SeasonWindowState.ENDED) {
            return new PaceView("Season Ended", "Final score: " + liveProgress + " / " + gold + " " + unit, 0L, needed, nextLabel);
        }
        if (state == SeasonWindowState.UPCOMING) {
            return new PaceView(needed + " " + unit + " for " + nextLabel, "Join early — watches count once season opens", 0L, needed, nextLabel);
        }
        if (endDate == null) {
            return new PaceView(needed + " more for " + nextLabel, "Open-ended seasonal challenge", 365L, needed, nextLabel);
        }

        long daysLeft = ChronoUnit.DAYS.between(today, endDate) + 1;
        if (daysLeft <= 1) {
            return new PaceView("Final Day · " + needed + " to " + nextLabel, "Closes tonight", 1L, needed, nextLabel);
        }
        double cadenceDays = (double) daysLeft / needed;
        String cadenceText = cadenceDays >= 2.0
                ? String.format(Locale.ENGLISH, "~1 every %.1f days", cadenceDays)
                : String.format(Locale.ENGLISH, "~%.1f per day", (double) needed / daysLeft);
        return new PaceView(
                needed + " to " + nextLabel + " · " + daysLeft + "d left",
                cadenceText,
                daysLeft,
                needed,
                nextLabel
        );
    }

    static TierLevel computeTier(int progress, int bronze, int silver, int gold) {
        if (progress >= gold) return TierLevel.GOLD;
        if (progress >= silver) return TierLevel.SILVER;
        if (progress >= bronze) return TierLevel.BRONZE;
        return TierLevel.NONE;
    }

    static SeasonWindowState computeWindowState(ChallengeRow ch, LocalDate today) {
        if (ch.startDate() != null && today.isBefore(ch.startDate())) {
            return SeasonWindowState.UPCOMING;
        }
        if (ch.endDate() != null && today.isAfter(ch.endDate())) {
            return SeasonWindowState.ENDED;
        }
        return SeasonWindowState.LIVE;
    }

    private static List<CriterionRow> ensureCriteria(ChallengeRow ch, List<CriterionRow> existing) {
        if (existing != null && !existing.isEmpty()) {
            return existing;
        }
        return List.of(new CriterionRow(
                0L, ch.id(), 0, ch.title(), ChallengeMetric.TITLES,
                ch.legacyRequiredGenre(), null, null, null, null,
                ch.legacyMaxRuntime() != null ? "MOVIE" : null,
                null, null, null, ch.legacyMaxRuntime(), null,
                false, false, false, RewatchPolicy.ALLOW, null,
                Math.max(1, ch.requiredCount())
        ));
    }

    private static List<String> buildRulePills(ChallengeBundle bundle) {
        ChallengeRow ch = bundle.challenge();
        if (ch.format() == ChallengeFormat.BINGO) {
            return List.of(
                    "3x3 Cinema Bingo",
                    "1 Title = Max 1 Square",
                    "1 Line = Bronze · 3 Lines = Silver · Blackout = Gold"
            );
        }
        CriterionRow cr = ensureCriteria(ch, bundle.criteria()).get(0);
        List<String> pills = new ArrayList<>();
        if (cr.metric() == ChallengeMetric.DISTINCT_COUNTRIES) pills.add("Distinct Countries");
        if (cr.metric() == ChallengeMetric.SERIES_FINISHED) pills.add("Completed TV Series");
        if (cr.poolOnly()) pills.add("Curated Selection (" + bundle.poolMediaIds().size() + " titles)");
        if (cr.genre() != null && !cr.genre().isBlank()) pills.add("Genre: " + cr.genre());
        if (cr.vibeTag() != null && !cr.vibeTag().isBlank()) pills.add("Vibe: " + cr.vibeTag());
        if (cr.country() != null && !cr.country().isBlank()) pills.add("Country: " + TmdbService.canonicalizeCountry(cr.country()));
        if (cr.region() != null && !cr.region().isBlank()) pills.add("Region: " + cr.region().replace('_', ' '));
        if (cr.originalLanguage() != null && !cr.originalLanguage().isBlank()) {
            pills.add("NON_ENGLISH".equalsIgnoreCase(cr.originalLanguage())
                    ? "Non-English Original Language"
                    : "Language: " + languageDisplayName(cr.originalLanguage()));
        }
        if (cr.director() != null && !cr.director().isBlank()) pills.add("Director: " + cr.director());
        if (cr.maxRuntime() != null) pills.add("Movies <= " + cr.maxRuntime() + "m");
        if (cr.minRuntime() != null) pills.add("Movies >= " + cr.minRuntime() + "m");
        if (cr.minYear() != null || cr.maxYear() != null) {
            pills.add((cr.minYear() != null ? cr.minYear() : "Any") + "–" + (cr.maxYear() != null ? cr.maxYear() : "Present"));
        }
        if (cr.familySafeOnly()) pills.add("Family-Safe Verified");
        if (cr.ownedPlatformOnly()) pills.add("On Your Subscriptions");
        if (cr.rewatchPolicy() == RewatchPolicy.FIRST_WATCH_ONLY) pills.add("First-Time Watches Only");
        if (cr.rewatchPolicy() == RewatchPolicy.REWATCH_ONLY) pills.add("Rewatches Only");
        pills.add("1 Credit Per Unique Title");
        return pills;
    }

    private static QualifyingWatchView toQualifyingWatch(UserWatchLogRow log, String chip) {
        MediaItem m = log.media();
        boolean series = isSeriesType(m.getMediaType());
        return new QualifyingWatchView(
                m.getId(),
                m.getTitle(),
                series ? "SERIES" : "MOVIE",
                series,
                resolvePosterUrl(m.getPosterPath()),
                log.watchedDate() != null ? "Watched " + log.watchedDate().format(MONTH_DAY) : "Logged",
                chip
        );
    }

    static double computeBayesianTmdbScore(MediaItem m) {
        if (m == null || m.getTmdbRating() == null || m.getTmdbRating() <= 0.0) {
            return 0.0;
        }
        int votes = m.getTmdbVoteCount() != null ? Math.max(0, m.getTmdbVoteCount()) : 0;
        if (votes <= 0) {
            return 0.0;
        }
        double rating = Math.max(0.0, Math.min(10.0, m.getTmdbRating()));
        return (votes / (votes + TMDB_PRIOR_VOTES)) * rating
                + (TMDB_PRIOR_VOTES / (votes + TMDB_PRIOR_VOTES)) * TMDB_PRIOR_MEAN;
    }

    static String resolveTrailerUrl(String trailerKey) {
        if (trailerKey == null) {
            return null;
        }
        String trimmed = trailerKey.trim();
        return TRAILER_KEY_PATTERN.matcher(trimmed).matches()
                ? "https://www.youtube.com/watch?v=" + trimmed
                : null;
    }

    private static HelpMeFinishPickView toPickView(CatalogCandidateRow cand, String highlight, int pos) {
        MediaItem m = cand.media();
        boolean series = isSeriesType(m.getMediaType());
        String scoreLabel;
        if (cand.circleAvgScore() != null) {
            scoreLabel = String.format(Locale.ENGLISH, "%.2f Circle", cand.circleAvgScore());
        } else if (m.getTmdbRating() != null && m.getTmdbRating() > 0.0
                && m.getTmdbVoteCount() != null && m.getTmdbVoteCount() > 0) {
            scoreLabel = String.format(Locale.ENGLISH, "%.1f TMDB", m.getTmdbRating());
        } else {
            scoreLabel = "Unrated";
        }
        return new HelpMeFinishPickView(
                m,
                resolvePosterUrl(m.getPosterPath()),
                series,
                cand.onOwnedPlatform(),
                cand.inActiveWatchlist(),
                scoreLabel,
                highlight,
                pos,
                resolveTrailerUrl(m.getTrailerKey())
        );
    }

    private static String describeMatchChip(MediaItem m, UserWatchLogRow log, CriterionRow cr) {
        List<String> parts = new ArrayList<>(3);
        if (cr.director() != null && m.getDirector() != null) {
            parts.add("Dir. " + m.getDirector());
        } else if (m.getGenre() != null && !m.getGenre().isBlank()) {
            String firstGenre = m.getGenre().split(",")[0].trim();
            parts.add(firstGenre);
        }
        if (!isSeriesType(m.getMediaType()) && m.getRuntimeMinutes() > 0) {
            parts.add(m.getRuntimeMinutes() + "m");
        }
        if (cr.originalLanguage() != null && m.getOriginalLanguage() != null) {
            parts.add(languageDisplayName(m.getOriginalLanguage()));
        } else if (m.getCountry() != null && !m.getCountry().isBlank()) {
            parts.add(TmdbService.canonicalizeCountry(m.getCountry()));
        }
        if (log.rewatch()) {
            parts.add("Rewatch");
        }
        return String.join(" · ", parts);
    }

    private static String buildCandidateHighlight(MediaItem m, CriterionRow cr) {
        List<String> parts = new ArrayList<>(3);
        if (cr.originalLanguage() != null && m.getOriginalLanguage() != null) {
            parts.add(languageDisplayName(m.getOriginalLanguage()));
        } else if (m.getGenre() != null && !m.getGenre().isBlank()) {
            parts.add(m.getGenre().split(",")[0].trim());
        }
        if (!isSeriesType(m.getMediaType()) && m.getRuntimeMinutes() > 0) {
            parts.add(m.getRuntimeMinutes() + "m");
        }
        if (m.getCountry() != null && !m.getCountry().isBlank()) {
            parts.add(TmdbService.canonicalizeCountry(m.getCountry()));
        }
        return String.join(" · ", parts);
    }

    private static String languageDisplayName(String code) {
        if (code == null) return "Unknown";
        return switch (code.trim().toLowerCase(Locale.ROOT)) {
            case "bn" -> "Bangla";
            case "en" -> "English";
            case "ja" -> "Japanese";
            case "ko" -> "Korean";
            case "hi" -> "Hindi";
            case "fr" -> "French";
            case "es" -> "Spanish";
            case "fa" -> "Persian";
            default -> code.toUpperCase(Locale.ROOT);
        };
    }

    private static List<MilestoneBadgeView> selectSpotlightMilestones(List<MilestoneBadgeView> all) {
        List<MilestoneBadgeView> earned = new ArrayList<>();
        List<MilestoneBadgeView> closest = new ArrayList<>();
        for (MilestoneBadgeView m : all) {
            if (m.earned()) {
                earned.add(m);
            } else {
                closest.add(m);
            }
        }
        closest.sort(Comparator.comparingInt(MilestoneBadgeView::progressPercent).reversed());
        List<MilestoneBadgeView> spotlight = new ArrayList<>(5);
        for (int i = earned.size() - 1; i >= 0 && spotlight.size() < 3; i--) {
            spotlight.add(earned.get(i));
        }
        for (MilestoneBadgeView c : closest) {
            if (spotlight.size() >= 5) break;
            spotlight.add(c);
        }
        return spotlight;
    }

    private static List<PinnedSlotView> resolvePinnedShowcase(List<PinnedBadgeRow> pins,
                                                              List<EvaluatedChallenge> challenges,
                                                              List<MilestoneBadgeView> milestones) {
        Map<Integer, String> keyBySlot = new HashMap<>();
        for (PinnedBadgeRow p : pins) {
            keyBySlot.put(p.slot(), p.badgeKey());
        }
        Map<String, PinnedSlotView> catalog = new HashMap<>();
        for (EvaluatedChallenge ec : challenges) {
            ChallengeCardView c = ec.card;
            if (c.permanentTier().isEarned()) {
                String k = "CHALLENGE:" + c.id();
                catalog.put(k, new PinnedSlotView(
                        0, true, k, c.badgeName(), c.badgeIcon(),
                        c.permanentTier().tone(), c.permanentTier().label(), c.title()
                ));
            }
        }
        for (MilestoneBadgeView m : milestones) {
            if (m.earned()) {
                catalog.put(m.badgeKey(), new PinnedSlotView(
                        0, true, m.badgeKey(), m.title(), m.badgeIcon(),
                        "gold", "Milestone", m.detailNote() != null ? m.detailNote() : m.categoryLabel()
                ));
            }
        }

        List<PinnedSlotView> slots = new ArrayList<>(3);
        for (int slot = 1; slot <= 3; slot++) {
            String key = keyBySlot.get(slot);
            PinnedSlotView resolved = key != null ? catalog.get(key) : null;
            if (resolved != null) {
                slots.add(new PinnedSlotView(
                        slot, true, resolved.badgeKey(), resolved.badgeName(), resolved.badgeIcon(),
                        resolved.tierTone(), resolved.tierLabel(), resolved.subtitle()
                ));
            } else {
                slots.add(new PinnedSlotView(
                        slot, false, null, "Empty Showcase Slot #" + slot, "sparkles",
                        "locked", "Slot " + slot, "Pin an earned medallion in your Trophy Cabinet"
                ));
            }
        }
        return slots;
    }

    static RarityInfo computeRarity(int earnerCount, int activeWatchersCount) {
        if (earnerCount <= 0) {
            return new RarityInfo(0, "Unclaimed · Legendary", "legendary");
        }
        int denom = Math.max(1, Math.max(activeWatchersCount, earnerCount));
        int pct = Math.min(100, (int) Math.round(earnerCount * 100.0 / denom));
        if (pct < 15) return new RarityInfo(pct, pct + "% of Circle · Legendary", "legendary");
        if (pct < 35) return new RarityInfo(pct, pct + "% of Circle · Rare", "rare");
        if (pct < 65) return new RarityInfo(pct, pct + "% of Circle · Uncommon", "uncommon");
        return new RarityInfo(pct, pct + "% of Circle · Common", "common");
    }

    public static String resolvePosterUrl(String posterPath) {
        if (posterPath == null || posterPath.isBlank()) {
            return null;
        }
        String trimmed = posterPath.trim();
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            return trimmed;
        }
        return trimmed.startsWith("/") ? TMDB_POSTER_BASE + trimmed : TMDB_POSTER_BASE + "/" + trimmed;
    }

    private static double computeDashOffset(int progressPercent) {
        int clamped = Math.max(0, Math.min(100, progressPercent));
        return Math.round(RING_CIRCUMFERENCE * (1.0 - clamped / 100.0) * 100.0) / 100.0;
    }

    private static String formatDateRange(LocalDate start, LocalDate end) {
        if (start == null && end == null) return "Always Open";
        if (start != null && end != null) {
            return start.getYear() == end.getYear()
                    ? start.format(MONTH_DAY) + " – " + end.format(SHORT_DATE)
                    : start.format(SHORT_DATE) + " – " + end.format(SHORT_DATE);
        }
        return start != null ? "Starts " + start.format(SHORT_DATE) : "Ends " + end.format(SHORT_DATE);
    }

    private static String normalizeTab(String rawTab) {
        if (rawTab == null || rawTab.isBlank()) return "live";
        return switch (rawTab.trim().toLowerCase(Locale.ROOT)) {
            case "mine", "my" -> "mine";
            case "upcoming" -> "upcoming";
            case "ended", "archive" -> "ended";
            default -> "live";
        };
    }

    private static boolean isSeriesType(String mediaType) {
        if (mediaType == null) return false;
        String upper = mediaType.trim().toUpperCase(Locale.ROOT);
        return "SERIES".equals(upper) || "TV".equals(upper);
    }

    private static boolean isAdminOrModerator(User user) {
        if (user == null || user.getRole() == null) return false;
        String role = user.getRole().trim().toUpperCase(Locale.ROOT);
        return "ADMIN".equals(role) || "MODERATOR".equals(role)
                || "ROLE_ADMIN".equals(role) || "ROLE_MODERATOR".equals(role);
    }

    private static String computeInitials(String name) {
        if (name == null || name.isBlank()) return "CC";
        String[] parts = name.trim().split("\\s+");
        if (parts.length >= 2) {
            return ("" + parts[0].charAt(0) + parts[parts.length - 1].charAt(0)).toUpperCase(Locale.ROOT);
        }
        String single = parts[0];
        return single.substring(0, Math.min(2, single.length())).toUpperCase(Locale.ROOT);
    }

    // --- Internal Evaluation Containers ---

    record BingoSolution(QualifyingWatchView[] assigned, int filledCount, int completedLines, int filledBitmask) {}

    record RarityInfo(int percent, String label, String tone) {}

    private static final class BingoSearchState {
        int bestScore = -1;
        int bestFilled = -1;
        int bestLines = -1;
        int bestMask = 0;
        final QualifyingWatchView[] bestAssigned = new QualifyingWatchView[9];
    }

    private record EvaluatedChallenge(
            ChallengeBundle bundle,
            ChallengeCardView card,
            TierLevel newPermanentTier,
            List<QualifyingWatchView> qualifyingWatches,
            List<NearMissView> nearMisses,
            List<BingoCellView> bingoCells,
            List<BingoLineView> bingoLines
    ) {}

    private record MilestonePass(
            List<MilestoneBadgeView> views,
            List<MilestoneSyncPatch> patches,
            List<UnlockToastView> uncelebratedToasts,
            int earnedCount
    ) {}

    private record EvaluationPass(
            List<EvaluatedChallenge> challenges,
            List<MilestoneBadgeView> milestones,
            List<UnlockToastView> uncelebratedUnlocks,
            int totalEarnedBadges,
            int goldBadgesCount
    ) {}

    private record RecommendationResult(
            List<HelpMeFinishPickView> picks,
            int totalEligibleCount,
            int ownedEligibleCount
    ) {}
}
