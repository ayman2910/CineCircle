package com.cinecircle.service;

import com.cinecircle.model.Episode;
import com.cinecircle.model.ModerationViewModels.*;
import com.cinecircle.model.User;
import com.cinecircle.repository.EpisodeRepository;
import com.cinecircle.repository.SpoilerReportRepository;
import com.cinecircle.repository.SpoilerReportRepository.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Core business logic for Feature F17 (Community Spoiler Shield &amp; Trust Center).
 *
 * <p>Owns 4-tier Trust Score math (0..150), Premiere High-Alert detection,
 * deterministic Smart Spoiler-Risk Radar, Author Quick-Fix, and 3-verdict Moderator resolution.
 */
@Service
public class SpoilerModerationService {

    public static final int TRUST_MIN = 0;
    public static final int TRUST_MAX = 150;
    public static final int TIER_SENTINEL_MIN = 115;
    public static final int TIER_TRUSTED_MIN = 70;
    public static final int TIER_WATCH_MIN = 40;

    public static final double STANDARD_QUARANTINE_THRESHOLD = 3.0;
    public static final double HIGH_ALERT_QUARANTINE_THRESHOLD = 2.0;
    public static final double HIGH_ALERT_HIGH_RISK_THRESHOLD = 1.0;

    public static final int DELTA_QUICK_FIX_AUTHOR = 0;
    public static final int DELTA_QUICK_FIX_REPORTER = 2;
    public static final int DELTA_MOD_RETAG_AUTHOR = -5;
    public static final int DELTA_MOD_REMOVE_AUTHOR = -20;
    public static final int DELTA_MOD_CONFIRMED_REPORTER = 3;
    public static final int DELTA_MOD_ABUSIVE_REPORTER = -5;
    public static final int DELTA_CLEAN_RECOVERY = 1;

    private static final String TMDB_IMAGE_BASE = "https://image.tmdb.org/t/p/w500";
    private static final DateTimeFormatter SHORT_TS =
            DateTimeFormatter.ofPattern("MMM d, h:mm a", Locale.ENGLISH);

    private static final Pattern EP_CODE_PATTERN = Pattern.compile("\\bs(\\d{1,2})e(\\d{1,3})\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern EP_WORD_PATTERN = Pattern.compile("\\bepisode\\s+(\\d{1,3})\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern SEASON_WORD_PATTERN = Pattern.compile("\\bseason\\s+(\\d{1,2})\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern CHECKPOINT_KEY_PATTERN = Pattern.compile("^S(\\d{1,3})E(\\d{1,4})$");

    private static final List<String> FATE_PHRASES = List.of(
            "dies", "died", "killed", "kills", "murdered", "dead all along", "sacrifices", "sacrifice", "survives"
    );
    private static final List<String> TWIST_PHRASES = List.of(
            "killer is", "culprit is", "traitor is", "turns out to be", "revealed to be",
            "was behind", "plot twist", "staged", "fake death", "secretly her", "secretly his"
    );
    private static final List<String> ENDING_PHRASES = List.of(
            "in the ending", "at the end", "final scene", "post-credits", "end credits",
            "season finale", "series finale", "finale", "cliffhanger", "ending twist"
    );
    private static final Set<String> SPOILER_SENSITIVE_KEYWORDS = Set.of(
            "plot twist", "murder", "kidnapping", "betrayal", "secret identity", "serial killer",
            "whodunit", "disappearance", "murder mystery", "revenge", "twist ending", "time travel"
    );

    private final SpoilerReportRepository spoilerReportRepository;
    private final EpisodeRepository episodeRepository;
    private final Clock clock;

    @Autowired
    public SpoilerModerationService(SpoilerReportRepository spoilerReportRepository,
                                    EpisodeRepository episodeRepository) {
        this(spoilerReportRepository, episodeRepository, Clock.systemDefaultZone());
    }

    public SpoilerModerationService(SpoilerReportRepository spoilerReportRepository,
                                    EpisodeRepository episodeRepository,
                                    Clock clock) {
        this.spoilerReportRepository = spoilerReportRepository;
        this.episodeRepository = episodeRepository;
        this.clock = clock != null ? clock : Clock.systemDefaultZone();
    }

    // ------------------------------------------------------------------ Trust Tiers & High-Alert

    public TrustTier resolveTrustTier(int rawTrustScore) {
        int score = clampTrust(rawTrustScore);
        if (score >= TIER_SENTINEL_MIN) return TrustTier.SENTINEL;
        if (score >= TIER_TRUSTED_MIN) return TrustTier.TRUSTED;
        if (score >= TIER_WATCH_MIN) return TrustTier.WATCH;
        return TrustTier.PROBATION;
    }

    public double resolveReportWeight(int rawTrustScore) {
        return resolveTrustTier(rawTrustScore).getReportWeight();
    }

    public static int clampTrust(int score) {
        return Math.max(TRUST_MIN, Math.min(TRUST_MAX, score));
    }

    public boolean isHighAlertTitle(SpoilerMediaMeta media) {
        return isHighAlertTitle(media, LocalDate.now(clock));
    }

    public boolean isHighAlertTitle(SpoilerMediaMeta media, LocalDate today) {
        if (media == null) {
            return false;
        }
        LocalDate ref = today != null ? today : LocalDate.now(clock);
        HighAlertMode mode = media.spoilerAlertMode() != null ? media.spoilerAlertMode() : HighAlertMode.AUTO;
        if (mode == HighAlertMode.NORMAL) {
            return false;
        }
        if (mode == HighAlertMode.FORCE_HIGH) {
            return media.spoilerAlertUntil() == null || !media.spoilerAlertUntil().isBefore(ref);
        }
        if (media.isSeries()) {
            if (media.lastAirDate() != null && !media.lastAirDate().isBefore(ref.minusDays(45))) {
                return true;
            }
            if (media.seriesStatus() != null
                    && "RETURNING SERIES".equalsIgnoreCase(media.seriesStatus().trim())
                    && media.releaseYear() != null
                    && media.releaseYear() >= ref.getYear() - 1) {
                return true;
            }
            return media.releaseDate() != null && !media.releaseDate().isBefore(ref.minusDays(60));
        }
        return media.releaseDate() != null && !media.releaseDate().isBefore(ref.minusDays(60));
    }

    public double computeQuarantineThreshold(SpoilerMediaMeta media, RiskAssessment risk) {
        return computeQuarantineThreshold(media, risk, LocalDate.now(clock));
    }

    public double computeQuarantineThreshold(SpoilerMediaMeta media, RiskAssessment risk, LocalDate today) {
        if (!isHighAlertTitle(media, today)) {
            return STANDARD_QUARANTINE_THRESHOLD;
        }
        if (risk != null && risk.level() == RiskLevel.HIGH) {
            return HIGH_ALERT_HIGH_RISK_THRESHOLD;
        }
        return HIGH_ALERT_QUARANTINE_THRESHOLD;
    }

    // ------------------------------------------------------------------ Smart Spoiler-Risk Radar

    public RiskAssessment assessSpoilerRisk(SpoilerMediaMeta media,
                                            String rawText,
                                            boolean alreadyProtected,
                                            int currentSeason,
                                            int currentEpisode) {
        if (alreadyProtected || rawText == null || rawText.isBlank()) {
            return RiskAssessment.CLEAR;
        }

        String text = rawText.trim();
        String lower = text.toLowerCase(Locale.ROOT);
        int score = 0;
        List<String> clues = new ArrayList<>();

        // 1. Forward-episode mismatch in TV rooms
        if (media != null && media.isSeries()) {
            Matcher epCode = EP_CODE_PATTERN.matcher(text);
            if (epCode.find()) {
                int s = Integer.parseInt(epCode.group(1));
                int e = Integer.parseInt(epCode.group(2));
                if (s > currentSeason || (s == currentSeason && e > currentEpisode)) {
                    score += 60;
                    clues.add("References " + formatEpisodeCode(s, e));
                }
            } else {
                Matcher epWord = EP_WORD_PATTERN.matcher(text);
                if (epWord.find()) {
                    int e = Integer.parseInt(epWord.group(1));
                    if (currentSeason == 0 || e > currentEpisode) {
                        score += 60;
                        clues.add("References Episode " + e);
                    }
                } else {
                    Matcher seasonWord = SEASON_WORD_PATTERN.matcher(text);
                    if (seasonWord.find()) {
                        int s = Integer.parseInt(seasonWord.group(1));
                        if (s > Math.max(1, currentSeason)) {
                            score += 60;
                            clues.add("References Season " + s);
                        }
                    }
                }
            }
        }

        // 2. Character names from TMDB top_characters
        if (media != null && media.topCharacters() != null && !media.topCharacters().isBlank()) {
            String matchedChar = findCharacterMatch(media.topCharacters(), lower);
            if (matchedChar != null) {
                score += 30;
                clues.add("Character: " + matchedChar);
            }
        }

        // 3. Twist / Culprit / Fate / Ending lexicon
        String twistHit = findFirstPhrase(lower, TWIST_PHRASES);
        if (twistHit != null) {
            score += 45;
            clues.add("Twist: '" + twistHit + "'");
        }
        String fateHit = findFirstPhrase(lower, FATE_PHRASES);
        if (fateHit != null) {
            score += 35;
            clues.add("Fate: '" + fateHit + "'");
        }
        String endingHit = findFirstPhrase(lower, ENDING_PHRASES);
        if (endingHit != null) {
            score += 35;
            clues.add("Ending: '" + endingHit + "'");
        }

        // 4. Spoiler-sensitive TMDB keywords context bonus (only boosts when another clue exists)
        if (score > 0 && media != null && media.keywords() != null && !media.keywords().isBlank()) {
            for (String kw : media.keywords().split(",")) {
                String clean = kw.trim().toLowerCase(Locale.ROOT);
                if (SPOILER_SENSITIVE_KEYWORDS.contains(clean) && clues.size() < 4) {
                    score += 15;
                    clues.add("Theme: " + clean);
                    break;
                }
            }
        }

        int capped = Math.min(100, score);
        RiskLevel level = capped >= 60 ? RiskLevel.HIGH : (capped >= 30 ? RiskLevel.MODERATE : RiskLevel.NONE);
        List<String> trimmedClues = clues.size() > 4 ? clues.subList(0, 4) : clues;
        return new RiskAssessment(capped, level, trimmedClues);
    }

    public PrePostEvaluation evaluatePrePostSubmission(User author,
                                                       long mediaId,
                                                       String rawText,
                                                       boolean alreadyProtected,
                                                       int currentSeason,
                                                       int currentEpisode,
                                                       boolean acknowledgedWarning) {
        if (author == null) {
            return PrePostEvaluation.ALLOW;
        }
        SpoilerMediaMeta media = spoilerReportRepository.findSpoilerMediaMeta(mediaId).orElse(null);
        return evaluatePrePostSubmission(author, media, rawText, alreadyProtected, currentSeason, currentEpisode, acknowledgedWarning);
    }

    public PrePostEvaluation evaluatePrePostSubmission(User author,
                                                       SpoilerMediaMeta media,
                                                       String rawText,
                                                       boolean alreadyProtected,
                                                       int currentSeason,
                                                       int currentEpisode,
                                                       boolean acknowledgedWarning) {
        if (author == null || alreadyProtected) {
            return PrePostEvaluation.ALLOW;
        }

        RiskAssessment risk = assessSpoilerRisk(media, rawText, false, currentSeason, currentEpisode);
        TrustTier tier = resolveTrustTier(author.getTrustScore());

        if (tier == TrustTier.PROBATION) {
            return new PrePostEvaluation(false, true, risk,
                    "Your account is under Probation Shield: untagged posts start pre-shielded until tagged or cleared.");
        }
        if (tier == TrustTier.WATCH && risk.level() == RiskLevel.HIGH) {
            return new PrePostEvaluation(false, true, risk,
                    "High spoiler-risk details detected while On Watch: your post was auto-shielded until tagged or reviewed.");
        }
        if (risk.level() == RiskLevel.HIGH && !acknowledgedWarning) {
            String cluesText = String.join(" · ", risk.matchedClues());
            return new PrePostEvaluation(true, false, risk,
                    "Heads up — this looks like plot details (" + cluesText + "). Wrap it in a Spoiler Shield or confirm it's spoiler-free.");
        }
        return new PrePostEvaluation(false, false, risk, null);
    }

    public void maybeAwardCleanEtiquetteRecovery(User author, long mediaId, String mediaTitle, boolean properlySpoilerTagged) {
        if (author == null || !properlySpoilerTagged || author.getTrustScore() >= 100) {
            return;
        }
        if (spoilerReportRepository.hasCleanRecoveryForMedia(author.getId(), mediaId)) {
            return;
        }
        String label = (mediaTitle != null && !mediaTitle.isBlank()) ? mediaTitle : "a title";
        spoilerReportRepository.applyTrustDeltasBatch(List.of(new TrustDeltaCommand(
                author.getId(),
                author.getId(),
                DELTA_CLEAN_RECOVERY,
                "CLEAN_ETIQUETTE_RECOVERY",
                "Clean spoiler-tagged contribution on " + label,
                mediaId,
                null
        )));
    }

    // ------------------------------------------------------------------ Report, Quick-Fix & Mod Verdicts

    public ActionOutcome submitSpoilerReport(User reporter,
                                             TargetType targetType,
                                             long targetId,
                                             ReasonCategory reasonCategory,
                                             String suggestedCheckpointKey) {
        if (reporter == null || targetType == null || targetId <= 0) {
            return ActionOutcome.fail("Invalid report target.");
        }
        Optional<TargetSnapshot> snapOpt = spoilerReportRepository.findTargetSnapshot(targetType, targetId);
        if (snapOpt.isEmpty()) {
            return ActionOutcome.fail("Post or review not found.");
        }
        TargetSnapshot snap = snapOpt.get();
        if (snap.authorId() == reporter.getId()) {
            return ActionOutcome.fail("You cannot report your own post or review.");
        }

        ReasonCategory safeReason = reasonCategory != null ? reasonCategory : ReasonCategory.OTHER_SPOILER;
        int[] suggested = parseSuggestedCheckpoint(suggestedCheckpointKey, snap.media());
        Integer sugSeason = suggested != null ? suggested[0] : null;
        Integer sugEpisode = suggested != null ? suggested[1] : null;

        RiskAssessment risk = assessSpoilerRisk(
                snap.media(), snap.contentText(), snap.isAlreadySpoilerProtected(),
                snap.checkpointSeason(), snap.checkpointEpisode());
        double weight = resolveReportWeight(reporter.getTrustScore());
        double threshold = computeQuarantineThreshold(snap.media(), risk);

        ReportWriteResult write = spoilerReportRepository.recordReportAtomically(
                targetType,
                targetId,
                reporter.getId(),
                safeReason,
                sugSeason,
                sugEpisode,
                weight,
                threshold,
                risk.score(),
                risk.cluesCsv()
        );

        if (!write.accepted()) {
            return ActionOutcome.fail(write.rejectMessage());
        }
        if (write.autoQuarantinedNow()) {
            return new ActionOutcome(true,
                    "Spoiler reported — auto-quarantined immediately to protect other viewers!",
                    true);
        }
        if (weight <= 0.0) {
            return ActionOutcome.ok("Report queued for moderator review.");
        }
        return ActionOutcome.ok("Spoiler reported (" + String.format(Locale.ROOT, "%.1f / %.1f", write.pendingWeightSum(), threshold)
                + " shield weight toward auto-quarantine).");
    }

    public ActionOutcome authorQuickFix(User author,
                                        TargetType targetType,
                                        long targetId,
                                        String newCheckpointKey) {
        if (author == null || targetType == null || targetId <= 0) {
            return ActionOutcome.fail("Invalid item to fix.");
        }
        Optional<TargetSnapshot> snapOpt = spoilerReportRepository.findTargetSnapshot(targetType, targetId);
        if (snapOpt.isEmpty()) {
            return ActionOutcome.fail("Item not found.");
        }
        TargetSnapshot snap = snapOpt.get();
        if (snap.authorId() != author.getId()) {
            return ActionOutcome.fail("You can only Quick-Fix your own flagged posts or reviews.");
        }
        if (snap.moderationStatus() == ModerationStatus.MOD_HIDDEN || snap.moderationStatus() == ModerationStatus.MOD_REDACTED) {
            return ActionOutcome.fail("This item was already finalized by a moderator.");
        }

        Integer targetSeason = null;
        Integer targetEpisode = null;
        if (targetType == TargetType.DISCUSSION_POST) {
            int[] parsed = parseSuggestedCheckpoint(newCheckpointKey, snap.media());
            if (parsed == null || parsed[0] <= 0 || parsed[1] <= 0) {
                return ActionOutcome.fail("Pick an Episode or Ending spoiler checkpoint to clear the flag.");
            }
            if (parsed[0] < snap.checkpointSeason()
                    || (parsed[0] == snap.checkpointSeason() && parsed[1] <= snap.checkpointEpisode())) {
                return ActionOutcome.fail("Quick-Fix must move the spoiler tag forward to a later checkpoint.");
            }
            targetSeason = parsed[0];
            targetEpisode = parsed[1];
        }

        List<PendingReporterRow> reporters = spoilerReportRepository.findPendingReportersForTarget(targetType, targetId);
        List<TrustDeltaCommand> deltas = new ArrayList<>();
        deltas.add(new TrustDeltaCommand(
                author.getId(),
                author.getId(),
                DELTA_QUICK_FIX_AUTHOR,
                "AUTHOR_QUICK_FIX",
                "Self-fixed spoiler tag on " + snap.media().title() + " (0 penalty)",
                snap.mediaId(),
                null
        ));
        for (PendingReporterRow rep : reporters) {
            if (rep.reportWeight() > 0.0) {
                deltas.add(new TrustDeltaCommand(
                        rep.reporterId(),
                        author.getId(),
                        DELTA_QUICK_FIX_REPORTER,
                        "HELPFUL_REPORT_SELF_FIXED",
                        "Helpful spoiler catch on " + snap.media().title() + " (author fixed tag)",
                        snap.mediaId(),
                        rep.reportId()
                ));
            }
        }

        spoilerReportRepository.applyAuthorQuickFix(targetType, targetId, author.getId(), targetSeason, targetEpisode, deltas);
        String msg = targetType == TargetType.DISCUSSION_POST
                ? "Moved to " + formatLocationLabel(snap.media().isSeries(), targetSeason, targetEpisode) + " with 0 Trust penalty."
                : "Locked under Spoiler Shield with 0 Trust penalty.";
        return ActionOutcome.ok(msg);
    }

    public ActionOutcome resolveModerationCase(User moderator,
                                               TargetType targetType,
                                               long targetId,
                                               ResolutionAction verdict,
                                               String newCheckpointKey) {
        if (moderator == null || !isModeratorOrAdmin(moderator)) {
            return ActionOutcome.fail("Moderator or Admin role required.");
        }
        if (targetType == null || targetId <= 0 || verdict == null) {
            return ActionOutcome.fail("Invalid moderation action.");
        }
        Optional<TargetSnapshot> snapOpt = spoilerReportRepository.findTargetSnapshot(targetType, targetId);
        if (snapOpt.isEmpty()) {
            return ActionOutcome.fail("Moderation case not found.");
        }
        TargetSnapshot snap = snapOpt.get();

        Integer moveSeason = null;
        Integer moveEpisode = null;
        if (verdict == ResolutionAction.MOD_RETAGGED && targetType == TargetType.DISCUSSION_POST) {
            int[] parsed = parseSuggestedCheckpoint(newCheckpointKey, snap.media());
            if (parsed == null || parsed[0] <= 0 || parsed[1] <= 0) {
                if (!snap.media().isSeries()) {
                    parsed = new int[]{1, 1};
                } else {
                    return ActionOutcome.fail("Select a target episode checkpoint before moving this comment.");
                }
            }
            moveSeason = parsed[0];
            moveEpisode = parsed[1];
        }

        List<PendingReporterRow> reporters = spoilerReportRepository.findPendingReportersForTarget(targetType, targetId);
        List<TrustDeltaCommand> deltas = new ArrayList<>();

        switch (verdict) {
            case MOD_RETAGGED -> {
                deltas.add(new TrustDeltaCommand(
                        snap.authorId(),
                        moderator.getId(),
                        DELTA_MOD_RETAG_AUTHOR,
                        "MOD_RETAGGED",
                        "Moderator moved/locked untagged spoiler on " + snap.media().title(),
                        snap.mediaId(),
                        null
                ));
                for (PendingReporterRow rep : reporters) {
                    if (rep.reportWeight() > 0.0) {
                        deltas.add(new TrustDeltaCommand(
                                rep.reporterId(),
                                moderator.getId(),
                                DELTA_MOD_CONFIRMED_REPORTER,
                                "HELPFUL_REPORT_CONFIRMED",
                                "Confirmed spoiler report on " + snap.media().title(),
                                snap.mediaId(),
                                rep.reportId()
                        ));
                    }
                }
            }
            case MOD_REMOVED -> {
                deltas.add(new TrustDeltaCommand(
                        snap.authorId(),
                        moderator.getId(),
                        DELTA_MOD_REMOVE_AUTHOR,
                        "MOD_REMOVED",
                        "Confirmed deliberate untagged spoiler removed on " + snap.media().title(),
                        snap.mediaId(),
                        null
                ));
                for (PendingReporterRow rep : reporters) {
                    if (rep.reportWeight() > 0.0) {
                        deltas.add(new TrustDeltaCommand(
                                rep.reporterId(),
                                moderator.getId(),
                                DELTA_MOD_CONFIRMED_REPORTER,
                                "HELPFUL_REPORT_CONFIRMED",
                                "Confirmed spoiler report on " + snap.media().title(),
                                snap.mediaId(),
                                rep.reportId()
                        ));
                    }
                }
            }
            case MOD_DISMISSED_ABUSIVE -> {
                for (PendingReporterRow rep : reporters) {
                    deltas.add(new TrustDeltaCommand(
                            rep.reporterId(),
                            moderator.getId(),
                            DELTA_MOD_ABUSIVE_REPORTER,
                            "ABUSIVE_FALSE_REPORT",
                            "Dismissed abusive false spoiler report on " + snap.media().title(),
                            snap.mediaId(),
                            rep.reportId()
                    ));
                }
            }
            case MOD_DISMISSED -> {
                // 0 penalty for both author and well-meaning reporters
            }
            default -> {
                return ActionOutcome.fail("Unsupported moderator verdict.");
            }
        }

        spoilerReportRepository.applyModeratorVerdict(
                targetType, targetId, moderator.getId(), verdict, moveSeason, moveEpisode, deltas);

        return switch (verdict) {
            case MOD_RETAGGED -> ActionOutcome.ok(targetType == TargetType.DISCUSSION_POST
                    ? "Moved comment to " + formatLocationLabel(snap.media().isSeries(), moveSeason, moveEpisode) + " (-5 Author, +3 Reporters)."
                    : "Locked review under Spoiler Shield (-5 Author, +3 Reporters). Numeric rating preserved.");
            case MOD_REMOVED -> ActionOutcome.ok(targetType == TargetType.DISCUSSION_POST
                    ? "Hidden deliberate spoiler post (-20 Author, +3 Reporters)."
                    : "Redacted review prose (-20 Author, +3 Reporters). Author's numeric rating & watch log preserved.");
            case MOD_DISMISSED -> ActionOutcome.ok("Report dismissed and content restored (0 Trust change).");
            case MOD_DISMISSED_ABUSIVE -> ActionOutcome.ok("Report dismissed as abusive (-5 Reporter Trust) and content restored.");
            default -> ActionOutcome.ok("Case resolved.");
        };
    }

    public ActionOutcome updateHighAlertPin(User moderator, long mediaId, String rawMode, Integer durationDays) {
        if (moderator == null || !isModeratorOrAdmin(moderator)) {
            return ActionOutcome.fail("Moderator or Admin role required.");
        }
        HighAlertMode mode = HighAlertMode.fromDb(rawMode);
        LocalDate until = null;
        if (mode == HighAlertMode.FORCE_HIGH) {
            int days = (durationDays == null || durationDays <= 0) ? 14 : Math.min(90, durationDays);
            until = LocalDate.now(clock).plusDays(days);
        }
        int updated = spoilerReportRepository.updateMediaHighAlertPin(mediaId, mode, until);
        if (updated == 0) {
            return ActionOutcome.fail("Title not found.");
        }
        return switch (mode) {
            case FORCE_HIGH -> ActionOutcome.ok("Pinned title to Premiere High-Alert Shield through " + until + ".");
            case NORMAL -> ActionOutcome.ok("Disabled High-Alert Shield for this title.");
            case AUTO -> ActionOutcome.ok("Restored automatic TMDB High-Alert detection for this title.");
        };
    }

    // ------------------------------------------------------------------ Page Builders

    public ShieldHubPageView buildMemberShieldHub(User currentUser, String rawView) {
        boolean canMod = isModeratorOrAdmin(currentUser);
        MemberRawSnapshot raw = spoilerReportRepository.loadMemberShieldSnapshot(currentUser.getId(), canMod);
        int score = clampTrust(currentUser.getTrustScore());
        TrustTier tier = resolveTrustTier(score);
        int pct = (int) Math.round((score / (double) TRUST_MAX) * 100.0);

        int pointsToNext = 0;
        String nextLabel = "Max Tier";
        if (score < TIER_WATCH_MIN) {
            pointsToNext = TIER_WATCH_MIN - score;
            nextLabel = "On Watch";
        } else if (score < TIER_TRUSTED_MIN) {
            pointsToNext = TIER_TRUSTED_MIN - score;
            nextLabel = "Trusted";
        } else if (score < TIER_SENTINEL_MIN) {
            pointsToNext = TIER_SENTINEL_MIN - score;
            nextLabel = "Sentinel (2.0x)";
        }

        TrustStandingView standing = new TrustStandingView(
                score, tier, pct, pointsToNext, nextLabel, raw.helpfulReportsCount());

        Map<Long, List<CheckpointOption>> seriesOptionsCache = new HashMap<>();
        List<FlaggedOwnItemView> flaggedOwn = new ArrayList<>();
        for (RawOwnFlaggedRow row : raw.flaggedOwn()) {
            boolean isSeries = isSeriesType(row.mediaType());
            List<CheckpointOption> fixOpts = List.of();
            String sugKey = null;
            if (row.targetType() == TargetType.DISCUSSION_POST) {
                fixOpts = resolveCheckpointOptions(row.mediaId(), isSeries, seriesOptionsCache);
                if (row.suggestedSeason() != null && row.suggestedEpisode() != null) {
                    sugKey = isSeries ? formatEpisodeCode(row.suggestedSeason(), row.suggestedEpisode()) : "ENDING";
                } else if (!fixOpts.isEmpty()) {
                    sugKey = fixOpts.get(fixOpts.size() - 1).key();
                }
            }
            flaggedOwn.add(new FlaggedOwnItemView(
                    row.targetType(),
                    row.targetId(),
                    row.mediaId(),
                    row.mediaTitle(),
                    isSeries,
                    row.targetType() == TargetType.DISCUSSION_POST
                            ? formatLocationLabel(isSeries, row.checkpointSeason(), row.checkpointEpisode())
                            : (row.targetType() == TargetType.EPISODE_REVIEW
                                ? formatEpisodeCode(row.checkpointSeason(), row.checkpointEpisode()) + " Review"
                                : "Untagged Review"),
                    excerpt(row.contentText(), 140),
                    row.status(),
                    row.reportCount(),
                    sugKey,
                    fixOpts,
                    buildDetailUrl(row.targetType(), row.mediaId(), row.episodeId())
            ));
        }

        List<SubmittedReportView> reports = new ArrayList<>();
        for (RawSubmittedReportRow row : raw.submittedReports()) {
            String[] statusMeta = describeReportStatus(row.resolutionStatus(), row.resolutionAction());
            reports.add(new SubmittedReportView(
                    row.reportId(),
                    row.targetType(),
                    row.targetId(),
                    row.mediaId(),
                    row.mediaTitle(),
                    row.reasonCategory(),
                    row.resolutionStatus(),
                    row.resolutionAction(),
                    statusMeta[0],
                    statusMeta[1],
                    formatTs(row.createdAt()),
                    buildDetailUrl(row.targetType(), row.mediaId(), row.episodeId())
            ));
        }

        List<TrustEventRow> ledger = new ArrayList<>();
        for (RawTrustEventRow row : raw.trustEvents()) {
            ledger.add(new TrustEventRow(
                    row.id(),
                    row.delta(),
                    row.resultingScore(),
                    row.eventType(),
                    row.summary(),
                    row.relatedMediaId(),
                    row.mediaTitle(),
                    formatTs(row.createdAt())
            ));
        }

        LocalDate today = LocalDate.now(clock);
        List<HighAlertMediaCard> highAlertCards = raw.highAlertMedia().stream()
                .map(m -> toHighAlertCard(m, today))
                .toList();

        String activeView;
        if ("history".equalsIgnoreCase(rawView)) {
            activeView = "history";
        } else if ("reports".equalsIgnoreCase(rawView)) {
            activeView = "reports";
        } else {
            activeView = reports.isEmpty() && !ledger.isEmpty() ? "history" : "reports";
        }

        return new ShieldHubPageView(
                standing,
                flaggedOwn,
                reports,
                ledger,
                highAlertCards,
                activeView,
                canMod,
                raw.pendingTriageCount()
        );
    }

    public ModeratorDeskPageView buildModeratorDesk(String rawTab, String rawSource, String rawQuery) {
        String activeTab = normalizeModTab(rawTab);
        String sourceFilter = normalizeSourceFilter(rawSource);
        String query = rawQuery != null ? rawQuery.trim() : "";

        ModeratorRawSnapshot raw = spoilerReportRepository.loadModeratorDeskSnapshot(activeTab, sourceFilter, query);
        LocalDate today = LocalDate.now(clock);
        Map<Long, List<CheckpointOption>> seriesOptionsCache = new HashMap<>();

        List<ModerationCaseView> caseViews = new ArrayList<>(raw.cases().size());
        for (ModeratorRawCaseRow row : raw.cases()) {
            boolean isSeries = isSeriesType(row.mediaType());
            String key = row.targetType().name() + ":" + row.targetId();
            List<PendingReporterRow> reporters = raw.reportsByTargetKey().getOrDefault(key, List.of());

            Map<String, Integer> reasonCounts = new LinkedHashMap<>();
            Integer suggestedS = null;
            Integer suggestedE = null;
            for (PendingReporterRow rep : reporters) {
                reasonCounts.merge(rep.reasonCategory().getLabel(), 1, Integer::sum);
                if (suggestedS == null && rep.suggestedSeason() != null && rep.suggestedEpisode() != null) {
                    suggestedS = rep.suggestedSeason();
                    suggestedE = rep.suggestedEpisode();
                }
            }
            List<String> reasonSummaries = new ArrayList<>();
            for (Map.Entry<String, Integer> e : reasonCounts.entrySet()) {
                reasonSummaries.add(e.getValue() + "x " + e.getKey());
            }

            List<CheckpointOption> opts = row.targetType() == TargetType.DISCUSSION_POST
                    ? resolveCheckpointOptions(row.mediaId(), isSeries, seriesOptionsCache)
                    : List.of();
            String sugKey = null;
            if (row.targetType() == TargetType.DISCUSSION_POST) {
                if (suggestedS != null && suggestedE != null) {
                    sugKey = isSeries ? formatEpisodeCode(suggestedS, suggestedE) : "ENDING";
                } else if (!opts.isEmpty()) {
                    sugKey = opts.get(opts.size() - 1).key();
                }
            }

            List<String> riskClues = parseCluesCsv(row.riskClues());
            RiskLevel riskLevel = row.riskScore() >= 60 ? RiskLevel.HIGH
                    : (row.riskScore() >= 30 ? RiskLevel.MODERATE : RiskLevel.NONE);
            String[] statusMeta = describeModStatus(row.status(), row.quarantined(), row.reportCount());

            String resolvedNote = null;
            if (row.moderatedAt() != null && row.moderatorName() != null) {
                resolvedNote = statusMeta[0] + " by " + row.moderatorName() + " · " + formatTs(row.moderatedAt());
            }

            caseViews.add(new ModerationCaseView(
                    row.targetType(),
                    row.targetId(),
                    row.mediaId(),
                    row.mediaTitle(),
                    isSeries,
                    resolvePosterUrl(row.posterPath()),
                    row.authorId(),
                    row.authorName(),
                    row.authorTrustScore(),
                    resolveTrustTier(row.authorTrustScore()).getLabel(),
                    row.targetType() == TargetType.DISCUSSION_POST
                            ? "Posted in " + formatLocationLabel(isSeries, row.checkpointSeason(), row.checkpointEpisode())
                            : (row.targetType() == TargetType.EPISODE_REVIEW
                                ? formatEpisodeCode(row.checkpointSeason(), row.checkpointEpisode()) + " Review"
                                : "Title Review"),
                    row.contentText(),
                    row.archivedSpoilerText(),
                    row.status(),
                    statusMeta[0],
                    statusMeta[1],
                    row.reportCount(),
                    row.reportWeightSum(),
                    isHighAlertTitle(row.mediaMeta(), today),
                    row.riskScore(),
                    riskLevel,
                    riskClues,
                    reasonSummaries,
                    sugKey,
                    opts,
                    resolvedNote,
                    formatTs(row.createdAt()),
                    buildDetailUrl(row.targetType(), row.mediaId(), row.episodeId())
            ));
        }

        List<HighAlertMediaCard> highAlertCards = raw.highAlertMedia().stream()
                .map(m -> toHighAlertCard(m, today))
                .toList();
        List<HighAlertMediaCard> pinCandidates = raw.pinCandidates().stream()
                .map(m -> toHighAlertCard(m, today))
                .toList();

        return new ModeratorDeskPageView(
                activeTab,
                sourceFilter,
                query,
                raw.needsTriageCount(),
                raw.quarantinedCount(),
                raw.preShieldedCount(),
                highAlertCards.size(),
                caseViews,
                highAlertCards,
                pinCandidates
        );
    }

    // ------------------------------------------------------------------ Helpers

    public static boolean isModeratorOrAdmin(User user) {
        if (user == null || user.getRole() == null) return false;
        String upper = user.getRole().trim().toUpperCase(Locale.ROOT);
        return "ADMIN".equals(upper) || "MODERATOR".equals(upper)
                || "ROLE_ADMIN".equals(upper) || "ROLE_MODERATOR".equals(upper);
    }

    public static String resolvePosterUrl(String posterPath) {
        if (posterPath == null || posterPath.isBlank()) return null;
        String trimmed = posterPath.trim();
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) return trimmed;
        return trimmed.startsWith("/") ? TMDB_IMAGE_BASE + trimmed : TMDB_IMAGE_BASE + "/" + trimmed;
    }

    public static String formatEpisodeCode(int season, int episode) {
        return String.format(Locale.ROOT, "S%02dE%02d", Math.max(0, season), Math.max(0, episode));
    }

    private List<CheckpointOption> resolveCheckpointOptions(long mediaId,
                                                            boolean isSeries,
                                                            Map<Long, List<CheckpointOption>> cache) {
        if (!isSeries) {
            return List.of(new CheckpointOption("ENDING", "Ending & Plot Twists"));
        }
        return cache.computeIfAbsent(mediaId, id -> {
            List<Episode> eps = episodeRepository != null ? episodeRepository.findEpisodesBySeriesId(id) : List.of();
            List<CheckpointOption> opts = new ArrayList<>();
            for (Episode ep : eps) {
                if (ep.getSeasonNumber() > 0 && ep.getEpisodeNumber() > 0) {
                    String code = formatEpisodeCode(ep.getSeasonNumber(), ep.getEpisodeNumber());
                    String title = (ep.getTitle() != null && !ep.getTitle().isBlank()) ? code + " — " + ep.getTitle() : code;
                    opts.add(new CheckpointOption(code, title));
                }
            }
            if (opts.isEmpty()) {
                opts.add(new CheckpointOption("S01E01", "S01E01 (Episode 1+)"));
            }
            return opts;
        });
    }

    private int[] parseSuggestedCheckpoint(String key, SpoilerMediaMeta media) {
        if (key == null || key.isBlank()) {
            return null;
        }
        String norm = key.trim().toUpperCase(Locale.ROOT);
        if ("ENDING".equals(norm)) {
            return new int[]{1, 1};
        }
        Matcher m = CHECKPOINT_KEY_PATTERN.matcher(norm);
        if (m.matches()) {
            int s = Integer.parseInt(m.group(1));
            int e = Integer.parseInt(m.group(2));
            if (s > 0 && e > 0) {
                return new int[]{s, e};
            }
        }
        if (media != null && !media.isSeries() && "SPOILER".equals(norm)) {
            return new int[]{1, 1};
        }
        return null;
    }

    private HighAlertMediaCard toHighAlertCard(SpoilerMediaMeta m, LocalDate today) {
        String reason = "Standard";
        if (m.spoilerAlertMode() == HighAlertMode.FORCE_HIGH
                && (m.spoilerAlertUntil() == null || !m.spoilerAlertUntil().isBefore(today))) {
            reason = m.spoilerAlertUntil() != null ? "Pinned until " + m.spoilerAlertUntil() : "Pinned High-Alert";
        } else if (m.isSeries() && m.lastAirDate() != null && !m.lastAirDate().isBefore(today.minusDays(45))) {
            reason = "Airing Now";
        } else if (m.isSeries() && "RETURNING SERIES".equalsIgnoreCase(m.seriesStatus())) {
            reason = "Returning Series";
        } else if (m.releaseDate() != null && !m.releaseDate().isBefore(today.minusDays(60))) {
            reason = "New Release";
        }
        return new HighAlertMediaCard(
                m.mediaId(),
                m.title(),
                m.mediaType(),
                m.releaseYear(),
                resolvePosterUrl(m.posterPath()),
                reason,
                m.spoilerAlertMode(),
                m.spoilerAlertUntil(),
                "/discussions/media/" + m.mediaId(),
                "/reviews/media/" + m.mediaId()
        );
    }

    private static String findCharacterMatch(String topCharacters, String lowerText) {
        for (String rawName : topCharacters.split(",")) {
            String name = rawName.trim();
            if (name.length() < 3) continue;
            if (containsWord(lowerText, name.toLowerCase(Locale.ROOT))) {
                return name;
            }
            for (String part : name.split("\\s+")) {
                String cleanPart = part.replaceAll("[^a-zA-Z0-9']", "");
                if (cleanPart.length() >= 4 && !isGenericTitleWord(cleanPart)
                        && containsWord(lowerText, cleanPart.toLowerCase(Locale.ROOT))) {
                    return cleanPart;
                }
            }
        }
        return null;
    }

    private static boolean isGenericTitleWord(String word) {
        String w = word.toLowerCase(Locale.ROOT);
        return Set.of("detective", "officer", "agent", "doctor", "captain", "young", "older", "mrs", "miss", "professor").contains(w);
    }

    private static boolean containsWord(String lowerText, String token) {
        int idx = lowerText.indexOf(token);
        while (idx >= 0) {
            boolean startOk = idx == 0 || !Character.isLetterOrDigit(lowerText.charAt(idx - 1));
            int end = idx + token.length();
            boolean endOk = end == lowerText.length() || !Character.isLetterOrDigit(lowerText.charAt(end));
            if (startOk && endOk) {
                return true;
            }
            idx = lowerText.indexOf(token, idx + 1);
        }
        return false;
    }

    private static String findFirstPhrase(String lowerText, List<String> phrases) {
        for (String phrase : phrases) {
            if (containsWord(lowerText, phrase)) {
                return phrase;
            }
        }
        return null;
    }

    private static String formatLocationLabel(boolean isSeries, int s, int e) {
        if (s <= 0 && e <= 0) return "Spoiler-Free";
        return isSeries ? formatEpisodeCode(s, e) : "Ending & Plot Twists";
    }

    private static String[] describeReportStatus(String resStatus, ResolutionAction action) {
        if ("PENDING".equalsIgnoreCase(resStatus)) {
            return new String[]{"Under Review", "warning"};
        }
        if (action == ResolutionAction.AUTHOR_SELF_FIXED) return new String[]{"Author Fixed (+2)", "safe"};
        if (action == ResolutionAction.MOD_RETAGGED) return new String[]{"Moved / Locked (+3)", "safe"};
        if (action == ResolutionAction.MOD_REMOVED) return new String[]{"Removed (+3)", "safe"};
        if (action == ResolutionAction.MOD_DISMISSED_ABUSIVE) return new String[]{"Flagged Abusive (-5)", "danger"};
        return new String[]{"Cleared", "neutral"};
    }

    private static String[] describeModStatus(ModerationStatus status, boolean quarantined, int reportCount) {
        return switch (status) {
            case QUARANTINED -> new String[]{"Quarantined", "danger"};
            case PRE_SHIELDED -> new String[]{"Pre-Shielded", "warning"};
            case MOD_RETAGGED -> new String[]{"Moved to Spoiler Room", "safe"};
            case MOD_LOCKED_SPOILER -> new String[]{"Locked as Spoiler", "safe"};
            case MOD_HIDDEN -> new String[]{"Hidden by Mod", "danger"};
            case MOD_REDACTED -> new String[]{"Text Redacted", "danger"};
            case CLEAN -> quarantined
                    ? new String[]{"Quarantined", "danger"}
                    : (reportCount > 0 ? new String[]{"Pending Review", "warning"} : new String[]{"Clean", "safe"});
        };
    }

    private static String buildDetailUrl(TargetType type, long mediaId, Long episodeId) {
        if (type == TargetType.DISCUSSION_POST) return "/discussions/media/" + mediaId;
        if (type == TargetType.EPISODE_REVIEW && episodeId != null) return "/reviews/media/" + mediaId + "/episodes/" + episodeId;
        return "/reviews/media/" + mediaId;
    }

    private static List<String> parseCluesCsv(String csv) {
        if (csv == null || csv.isBlank()) return List.of();
        List<String> list = new ArrayList<>();
        for (String part : csv.split("\\|")) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) list.add(trimmed);
        }
        return list;
    }

    private static boolean isSeriesType(String mediaType) {
        if (mediaType == null) return false;
        String upper = mediaType.trim().toUpperCase(Locale.ROOT);
        return "SERIES".equals(upper) || "TV".equals(upper);
    }

    private static String normalizeModTab(String raw) {
        if (raw == null || raw.isBlank()) return "triage";
        return switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case "resolved" -> "resolved";
            case "high-alert" -> "high-alert";
            default -> "triage";
        };
    }

    private static String normalizeSourceFilter(String raw) {
        if (raw == null || raw.isBlank()) return "ALL";
        return switch (raw.trim().toUpperCase(Locale.ROOT)) {
            case "DISCUSSION_POST", "MEDIA_REVIEW", "EPISODE_REVIEW" -> raw.trim().toUpperCase(Locale.ROOT);
            default -> "ALL";
        };
    }

    private static String excerpt(String text, int max) {
        if (text == null || text.isBlank()) return "";
        String clean = text.trim();
        return clean.length() <= max ? clean : clean.substring(0, max - 1) + "…";
    }

    private static String formatTs(LocalDateTime dt) {
        return dt != null ? dt.format(SHORT_TS) : "";
    }
}
