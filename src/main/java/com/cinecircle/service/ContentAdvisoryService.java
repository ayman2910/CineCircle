package com.cinecircle.service;

import com.cinecircle.model.AdvisoryViewModels;
import com.cinecircle.model.AdvisoryViewModels.AdvisoryCatalogPage;
import com.cinecircle.model.AdvisoryViewModels.AdvisoryCategory;
import com.cinecircle.model.AdvisoryViewModels.AdvisoryDetailView;
import com.cinecircle.model.AdvisoryViewModels.AdvisoryFilterState;
import com.cinecircle.model.AdvisoryViewModels.AdvisoryHubStats;
import com.cinecircle.model.AdvisoryViewModels.AudiencePreset;
import com.cinecircle.model.AdvisoryViewModels.BallotOutcome;
import com.cinecircle.model.AdvisoryViewModels.BallotSubmission;
import com.cinecircle.model.AdvisoryViewModels.CategoryTally;
import com.cinecircle.model.AdvisoryViewModels.CertificationTier;
import com.cinecircle.model.AdvisoryViewModels.FamilySafeCounts;
import com.cinecircle.model.AdvisoryViewModels.LanguageOption;
import com.cinecircle.model.AdvisoryViewModels.MediaAdvisorySummary;
import com.cinecircle.model.AdvisoryViewModels.RawMediaAdvisoryRow;
import com.cinecircle.model.AdvisoryViewModels.SafetyVerdict;
import com.cinecircle.model.AdvisoryViewModels.TriggerStatus;
import com.cinecircle.repository.AdvisoryRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

/**
 * Business logic for Feature F15 (Living-Room &amp; Trigger-Safety Guide / Parent &amp; Family Advisory Filter).
 */
@Service
public class ContentAdvisoryService {

    public static final int CATALOG_PAGE_SIZE = 25;
    public static final int QUICK_VERIFY_LIMIT = 4;

    private static final Set<String> SAFE_CERTIFICATIONS = Set.of(
            "G", "PG", "TV-Y", "TV-Y7", "TV-Y7-FV", "TV-G", "TV-PG", "U", "UA 7+", "U/A 7+"
    );
    private static final Set<String> MATURE_CERTIFICATIONS = Set.of(
            "R", "NC-17", "TV-MA", "A", "18", "18+", "X"
    );
    private static final Set<String> UNRATED_CERTIFICATIONS = Set.of(
            "NR", "NOT RATED", "UNRATED", "N/A"
    );

    public static final List<LanguageOption> LANGUAGE_OPTIONS = List.of(
            new LanguageOption("bn", "Bangla"),
            new LanguageOption("en", "English"),
            new LanguageOption("hi", "Hindi"),
            new LanguageOption("ja", "Japanese"),
            new LanguageOption("ko", "Korean"),
            new LanguageOption("fr", "French"),
            new LanguageOption("es", "Spanish")
    );

    private static final Map<String, String> LANGUAGE_LABELS = Map.ofEntries(
            Map.entry("bn", "Bangla"),
            Map.entry("en", "English"),
            Map.entry("hi", "Hindi"),
            Map.entry("ja", "Japanese"),
            Map.entry("ko", "Korean"),
            Map.entry("fr", "French"),
            Map.entry("es", "Spanish"),
            Map.entry("de", "German"),
            Map.entry("it", "Italian"),
            Map.entry("zh", "Chinese"),
            Map.entry("fa", "Persian"),
            Map.entry("ar", "Arabic"),
            Map.entry("tr", "Turkish"),
            Map.entry("pt", "Portuguese"),
            Map.entry("ta", "Tamil"),
            Map.entry("te", "Telugu"),
            Map.entry("ml", "Malayalam"),
            Map.entry("ur", "Urdu")
    );

    private final AdvisoryRepository advisoryRepository;

    public ContentAdvisoryService(AdvisoryRepository advisoryRepository) {
        this.advisoryRepository = advisoryRepository;
    }

    /**
     * Strict >75% consensus check using exact integer arithmetic (3/4 = 75.0% -> false, 4/5 = 80.0% -> true).
     */
    public static boolean isStrictMajoritySafe(int safeVotes, int totalVotes) {
        return totalVotes > 0 && (long) safeVotes * 4L > (long) totalVotes * 3L;
    }

    /**
     * Exact minimum number of additional Safe votes required to cross strictly >75%.
     */
    public static int calculateVotesNeededForSafe(int safeVotes, int totalVotes) {
        if (isStrictMajoritySafe(safeVotes, totalVotes)) {
            return 0;
        }
        if (totalVotes <= 0) {
            return 1;
        }
        return Math.max(1, (3 * totalVotes - 4 * safeVotes) + 1);
    }

    public static TriggerStatus computeTriggerStatus(int unsafeVotes, int totalVotes) {
        if (totalVotes <= 0) {
            return TriggerStatus.UNVOTED;
        }
        if ((long) unsafeVotes * 2L >= (long) totalVotes) {
            return TriggerStatus.FLAGGED;
        }
        if ((long) unsafeVotes * 4L >= (long) totalVotes) {
            return TriggerStatus.MILD;
        }
        return TriggerStatus.CLEAR;
    }

    public static String normalizeOfficialCertification(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String upper = raw.trim().toUpperCase(Locale.ROOT);
        if (UNRATED_CERTIFICATIONS.contains(upper)) {
            return null;
        }
        return upper;
    }

    public static CertificationTier classifyCertification(String raw) {
        String cert = normalizeOfficialCertification(raw);
        if (cert == null) {
            return CertificationTier.UNRATED;
        }
        if (SAFE_CERTIFICATIONS.contains(cert)) {
            return CertificationTier.SAFE;
        }
        if (MATURE_CERTIFICATIONS.contains(cert)) {
            return CertificationTier.MATURE;
        }
        return CertificationTier.TEEN;
    }

    /**
     * Step 0 parity: certification-first baseline when a title has 0 community FAMILY_SAFE votes.
     * Missing / NR / Not Rated falls back ONLY to Family genre (excluding Horror/Crime/Thriller/Anime, never Animation).
     */
    public static boolean deriveBaselineFamilySafe(String certification, String genre) {
        String cert = normalizeOfficialCertification(certification);
        if (cert != null) {
            return SAFE_CERTIFICATIONS.contains(cert);
        }
        if (genre == null || genre.isBlank()) {
            return false;
        }
        boolean hasFamily = false;
        for (String token : genre.split(",")) {
            String lower = token.trim().toLowerCase(Locale.ROOT);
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

    public static String resolveLanguageLabel(String code) {
        if (code == null || code.isBlank()) {
            return null;
        }
        String norm = code.trim().toLowerCase(Locale.ROOT);
        return LANGUAGE_LABELS.getOrDefault(norm, norm.toUpperCase(Locale.ROOT));
    }

    public static SafetyVerdict resolveVerdict(boolean isFamilySafe, CategoryTally familySafeTally) {
        if (familySafeTally.totalVotes() > 0) {
            if (isFamilySafe) {
                return SafetyVerdict.VERIFIED_SAFE;
            }
            return familySafeTally.safePercent() >= 40
                    ? SafetyVerdict.CAUTION_MIXED
                    : SafetyVerdict.NOT_FAMILY_SAFE;
        }
        return isFamilySafe ? SafetyVerdict.TMDB_BASELINE_SAFE : SafetyVerdict.UNVERIFIED;
    }

    public AdvisoryFilterState resolveFilterState(String rawPreset,
                                                  boolean customFilters,
                                                  String rawScope,
                                                  String rawSearch,
                                                  String rawMediaType,
                                                  String rawGenre,
                                                  boolean familySafeOnly,
                                                  boolean excludeAwkward,
                                                  boolean excludeJumpScares,
                                                  boolean excludeViolence,
                                                  boolean strictClearOnly,
                                                  boolean onlyOwnedPlans,
                                                  String rawSortBy,
                                                  int page) {
        return resolveFilterState(
                rawPreset, customFilters, rawScope, rawSearch, rawMediaType, rawGenre, null,
                familySafeOnly, excludeAwkward, excludeJumpScares, excludeViolence,
                strictClearOnly, onlyOwnedPlans, rawSortBy, page
        );
    }

    public AdvisoryFilterState resolveFilterState(String rawPreset,
                                                  boolean customFilters,
                                                  String rawScope,
                                                  String rawSearch,
                                                  String rawMediaType,
                                                  String rawGenre,
                                                  String rawLanguage,
                                                  boolean familySafeOnly,
                                                  boolean excludeAwkward,
                                                  boolean excludeJumpScares,
                                                  boolean excludeViolence,
                                                  boolean strictClearOnly,
                                                  boolean onlyOwnedPlans,
                                                  String rawSortBy,
                                                  int page) {
        String scope = normalizeScope(rawScope);
        String search = rawSearch != null ? rawSearch.trim() : "";
        String mediaType = normalizeMediaType(rawMediaType);
        String genre = rawGenre != null ? rawGenre.trim() : "";
        String language = normalizeLanguage(rawLanguage);
        String sortBy = normalizeSort(rawSortBy);

        AudiencePreset preset;
        boolean effFamilySafe = familySafeOnly;
        boolean effNoAwkward = excludeAwkward;
        boolean effNoScares = excludeJumpScares;
        boolean effNoViolence = excludeViolence;
        boolean effStrict = strictClearOnly;

        if (!customFilters) {
            preset = AudiencePreset.fromCode(rawPreset);
            switch (preset) {
                case PARENTS -> {
                    effFamilySafe = true;
                    effNoAwkward = true;
                    effNoScares = false;
                    effNoViolence = false;
                    effStrict = false;
                }
                case KIDS -> {
                    effFamilySafe = true;
                    effNoAwkward = true;
                    effNoScares = true;
                    effNoViolence = true;
                    effStrict = true;
                }
                case LATE_NIGHT -> {
                    effFamilySafe = false;
                    effNoAwkward = false;
                    effNoScares = true;
                    effNoViolence = true;
                    effStrict = false;
                }
                case NEEDS_VOTES -> {
                    effFamilySafe = false;
                    effNoAwkward = false;
                    effNoScares = false;
                    effNoViolence = false;
                    effStrict = false;
                    if (rawSortBy == null || rawSortBy.isBlank()) {
                        sortBy = "needs_votes";
                    }
                }
                default -> {
                    // ALL or CUSTOM: keep query booleans as provided
                }
            }
        } else {
            preset = inferPreset(effFamilySafe, effNoAwkward, effNoScares, effNoViolence, effStrict);
        }

        return new AdvisoryFilterState(
                preset,
                scope,
                search,
                mediaType,
                genre,
                language,
                effFamilySafe,
                effNoAwkward,
                effNoScares,
                effNoViolence,
                effStrict,
                onlyOwnedPlans,
                sortBy,
                Math.max(1, page)
        );
    }

    public AdvisoryCatalogPage getAdvisoryHubPage(Long userId, AdvisoryFilterState filters) {
        List<RawMediaAdvisoryRow> rawRows = advisoryRepository.findAllMediaAdvisorySnapshots(userId);
        List<MediaAdvisorySummary> allSummaries = rawRows.stream()
                .map(this::toSummary)
                .toList();

        AdvisoryHubStats stats = computeHubStats(allSummaries);
        List<String> genres = extractGenres(allSummaries);
        List<MediaAdvisorySummary> quickVerify = allSummaries.stream()
                .filter(item -> item.watchedByUser() && item.userVotedCategoryCount() == 0)
                .sorted(Comparator.comparingInt(MediaAdvisorySummary::totalVoterCount)
                        .thenComparing(MediaAdvisorySummary::title, String.CASE_INSENSITIVE_ORDER))
                .limit(QUICK_VERIFY_LIMIT)
                .toList();

        List<MediaAdvisorySummary> filtered = new ArrayList<>();
        for (MediaAdvisorySummary item : allSummaries) {
            if (matchesFilters(item, filters)) {
                filtered.add(item);
            }
        }
        filtered.sort(buildComparator(filters.sortBy(), filters.preset()));

        int totalFiltered = filtered.size();
        int totalPages = Math.max(1, (int) Math.ceil(totalFiltered / (double) CATALOG_PAGE_SIZE));
        int currentPage = Math.max(1, Math.min(filters.page(), totalPages));

        List<MediaAdvisorySummary> pageItems;
        int showingFrom;
        int showingTo;
        if (totalFiltered == 0) {
            pageItems = List.of();
            showingFrom = 0;
            showingTo = 0;
        } else {
            int start = (currentPage - 1) * CATALOG_PAGE_SIZE;
            int end = Math.min(start + CATALOG_PAGE_SIZE, totalFiltered);
            pageItems = filtered.subList(start, end);
            showingFrom = start + 1;
            showingTo = end;
        }

        AdvisoryFilterState clampedFilters = new AdvisoryFilterState(
                filters.preset(),
                filters.scope(),
                filters.search(),
                filters.mediaType(),
                filters.genre(),
                filters.language(),
                filters.familySafeOnly(),
                filters.excludeAwkward(),
                filters.excludeJumpScares(),
                filters.excludeViolence(),
                filters.strictClearOnly(),
                filters.onlyOwnedPlans(),
                filters.sortBy(),
                currentPage
        );

        return new AdvisoryCatalogPage(
                pageItems,
                quickVerify,
                genres,
                LANGUAGE_OPTIONS,
                stats,
                clampedFilters,
                totalFiltered,
                currentPage,
                totalPages,
                showingFrom,
                showingTo,
                currentPage > 1,
                currentPage < totalPages
        );
    }

    public Optional<AdvisoryDetailView> getMediaAdvisoryDetail(Long mediaId, Long userId) {
        return advisoryRepository.findMediaAdvisorySnapshotById(mediaId, userId)
                .map(this::toSummary)
                .map(this::toDetailView);
    }

    /**
     * Applies the user's 4-category advisory scorecard atomically.
     * Only touches {@code media_items.is_family_safe} when FAMILY_SAFE was cast, updated, or cleared.
     */
    @Transactional
    public Optional<BallotOutcome> submitBallot(Long userId, Long mediaId, BallotSubmission submission) {
        if (userId == null || mediaId == null || submission == null) {
            return Optional.empty();
        }
        Optional<RawMediaAdvisoryRow> existingOpt =
                advisoryRepository.findMediaAdvisorySnapshotById(mediaId, userId);
        if (existingOpt.isEmpty()) {
            return Optional.empty();
        }

        RawMediaAdvisoryRow existing = existingOpt.get();
        boolean familySafeBefore = existing.familySafe();

        int savedCount = 0;
        int clearedCount = 0;
        boolean familySafeTouched = false;

        int[] fsDelta = applyCategoryChoice(
                userId, mediaId, AdvisoryCategory.FAMILY_SAFE,
                submission.familySafeChoice(), existing.userFamilySafeVote()
        );
        savedCount += fsDelta[0];
        clearedCount += fsDelta[1];
        if (fsDelta[2] == 1) {
            familySafeTouched = true;
        }

        int[] awkwardDelta = applyCategoryChoice(
                userId, mediaId, AdvisoryCategory.AWKWARD_SCENES,
                submission.awkwardChoice(), existing.userAwkwardVote()
        );
        savedCount += awkwardDelta[0];
        clearedCount += awkwardDelta[1];

        int[] scaresDelta = applyCategoryChoice(
                userId, mediaId, AdvisoryCategory.JUMP_SCARES,
                submission.jumpScaresChoice(), existing.userJumpScaresVote()
        );
        savedCount += scaresDelta[0];
        clearedCount += scaresDelta[1];

        int[] violenceDelta = applyCategoryChoice(
                userId, mediaId, AdvisoryCategory.EXTREME_VIOLENCE,
                submission.violenceChoice(), existing.userViolenceVote()
        );
        savedCount += violenceDelta[0];
        clearedCount += violenceDelta[1];

        FamilySafeCounts counts = advisoryRepository.findFamilySafeCounts(mediaId);
        int safeVotes = counts != null ? counts.safeVotes() : 0;
        int totalVotes = counts != null ? counts.totalVotes() : 0;
        int safePercent = totalVotes > 0 ? (int) Math.round((safeVotes * 100.0) / totalVotes) : 0;

        boolean familySafeAfter = familySafeBefore;
        if (familySafeTouched) {
            // Reverts to certification-first baseline when 0 votes remain so Step 0 / F03 / F15 stay aligned.
            familySafeAfter = totalVotes == 0
                    ? deriveBaselineFamilySafe(existing.certification(), existing.genre())
                    : isStrictMajoritySafe(safeVotes, totalVotes);
            advisoryRepository.updateMediaFamilySafeFlag(mediaId, familySafeAfter);
        }

        return Optional.of(new BallotOutcome(
                mediaId,
                existing.title(),
                familySafeTouched,
                familySafeBefore,
                familySafeAfter,
                safeVotes,
                totalVotes,
                safePercent,
                savedCount,
                clearedCount
        ));
    }

    public String buildFlashMessage(BallotOutcome outcome) {
        if (outcome.savedCount() == 0 && outcome.clearedCount() == 0) {
            return "No advisory changes were submitted for \"" + outcome.mediaTitle() + "\".";
        }
        StringBuilder msg = new StringBuilder("Saved your advisory for \"")
                .append(outcome.mediaTitle())
                .append("\". ");

        if (outcome.familySafeTouched()) {
            if (outcome.totalVotes() == 0) {
                if (outcome.familySafeAfter()) {
                    msg.append("All Family-Safe votes were cleared; title reverted to its official certification / Family baseline.");
                } else {
                    msg.append("All Family-Safe votes were cleared; Family-Safe badge reset to unverified.");
                }
            } else if (outcome.familySafeAfter() && !outcome.familySafeBefore()) {
                msg.append("Family-Safe consensus reached ")
                        .append(outcome.safePercent()).append("% (")
                        .append(outcome.safeVotes()).append("/").append(outcome.totalVotes())
                        .append(") — now marked Family-Safe across Tonight's Pick, Watchlist, and Home.");
            } else if (!outcome.familySafeAfter() && outcome.familySafeBefore()) {
                msg.append("Family-Safe consensus is now ")
                        .append(outcome.safePercent()).append("% (")
                        .append(outcome.safeVotes()).append("/").append(outcome.totalVotes())
                        .append(", needs >75%) — Family-Safe badge removed across CineCircle.");
            } else {
                msg.append("Family-Safe consensus is ")
                        .append(outcome.safePercent()).append("% (")
                        .append(outcome.safeVotes()).append("/").append(outcome.totalVotes())
                        .append(").");
            }
        } else {
            msg.append("Trigger warnings updated without altering the overall Family-Safe verdict.");
        }
        return msg.toString();
    }

    public static String sanitizeReturnTo(String returnTo, String fallback) {
        if (returnTo == null || returnTo.isBlank()) {
            return fallback;
        }
        String trimmed = returnTo.trim();
        if (!trimmed.startsWith("/") || trimmed.startsWith("//") || trimmed.contains("://")
                || trimmed.contains("\r") || trimmed.contains("\n")) {
            return fallback;
        }
        return trimmed;
    }

    /**
     * Returns [savedDelta, clearedDelta, touchedFlag].
     */
    private int[] applyCategoryChoice(Long userId,
                                      Long mediaId,
                                      AdvisoryCategory category,
                                      String rawChoice,
                                      Boolean previousVote) {
        String normalized = normalizeChoice(rawChoice);
        return switch (normalized) {
            case "SAFE" -> {
                advisoryRepository.upsertVote(userId, mediaId, category.code(), true);
                yield new int[]{1, 0, 1};
            }
            case "WARN" -> {
                advisoryRepository.upsertVote(userId, mediaId, category.code(), false);
                yield new int[]{1, 0, 1};
            }
            case "CLEAR" -> {
                if (previousVote != null) {
                    advisoryRepository.deleteVote(userId, mediaId, category.code());
                    yield new int[]{0, 1, 1};
                }
                yield new int[]{0, 0, 0};
            }
            default -> new int[]{0, 0, 0};
        };
    }

    private static String normalizeChoice(String raw) {
        if (raw == null || raw.isBlank()) {
            return "KEEP";
        }
        String upper = raw.trim().toUpperCase(Locale.ROOT);
        if ("SAFE".equals(upper) || "WARN".equals(upper) || "CLEAR".equals(upper) || "KEEP".equals(upper)) {
            return upper;
        }
        return "KEEP";
    }

    private MediaAdvisorySummary toSummary(RawMediaAdvisoryRow row) {
        CategoryTally familySafeTally = buildTally(
                AdvisoryCategory.FAMILY_SAFE, row.familySafeYes(), row.familySafeNo(), row.userFamilySafeVote()
        );
        CategoryTally awkwardTally = buildTally(
                AdvisoryCategory.AWKWARD_SCENES, row.awkwardClear(), row.awkwardWarn(), row.userAwkwardVote()
        );
        CategoryTally jumpScaresTally = buildTally(
                AdvisoryCategory.JUMP_SCARES, row.jumpScaresClear(), row.jumpScaresWarn(), row.userJumpScaresVote()
        );
        CategoryTally violenceTally = buildTally(
                AdvisoryCategory.EXTREME_VIOLENCE, row.violenceClear(), row.violenceWarn(), row.userViolenceVote()
        );

        int userVotedCategories = 0;
        if (row.userFamilySafeVote() != null) userVotedCategories++;
        if (row.userAwkwardVote() != null) userVotedCategories++;
        if (row.userJumpScaresVote() != null) userVotedCategories++;
        if (row.userViolenceVote() != null) userVotedCategories++;

        boolean isSeries = row.mediaType() != null
                && ("SERIES".equalsIgnoreCase(row.mediaType().trim())
                || "TV".equalsIgnoreCase(row.mediaType().trim()));

        String officialCert = normalizeOfficialCertification(row.certification());
        CertificationTier certTier = classifyCertification(row.certification());
        String normalizedLang = normalizeLanguage(row.originalLanguage());
        String langLabel = resolveLanguageLabel(normalizedLang);

        boolean effectiveFamilySafe = familySafeTally.totalVotes() > 0
                ? row.familySafe()
                : deriveBaselineFamilySafe(row.certification(), row.genre());
        SafetyVerdict verdict = resolveVerdict(effectiveFamilySafe, familySafeTally);
        boolean streamable = row.ownedPlatforms() != null && !row.ownedPlatforms().isBlank();

        return new MediaAdvisorySummary(
                row.mediaId(),
                row.title(),
                row.mediaType(),
                isSeries,
                row.genre(),
                row.country(),
                row.releaseYear(),
                row.runtimeMinutes(),
                AdvisoryViewModels.parseVibeTags(row.vibeTags()),
                AdvisoryViewModels.resolvePosterUrl(row.posterPath()),
                row.overview(),
                effectiveFamilySafe,
                verdict,
                familySafeTally,
                awkwardTally,
                jumpScaresTally,
                violenceTally,
                row.totalVoterCount(),
                row.verifiedWatcherVoterCount(),
                userVotedCategories,
                row.inWatchlist(),
                row.watchedByUser(),
                streamable,
                streamable ? row.ownedPlatforms() : "",
                officialCert,
                certTier,
                normalizedLang,
                langLabel
        );
    }

    private CategoryTally buildTally(AdvisoryCategory category, int safeVotes, int unsafeVotes, Boolean userVote) {
        int total = safeVotes + unsafeVotes;
        int safePct = total > 0 ? (int) Math.round((safeVotes * 100.0) / total) : 0;
        int flagPct = total > 0 ? 100 - safePct : 0;
        TriggerStatus status = computeTriggerStatus(unsafeVotes, total);
        boolean lowSample = total > 0 && total < 3;
        return new CategoryTally(category, safeVotes, unsafeVotes, total, safePct, flagPct, status, userVote, lowSample);
    }

    private AdvisoryDetailView toDetailView(MediaAdvisorySummary summary) {
        CategoryTally fs = summary.familySafeTally();
        int votesNeeded = calculateVotesNeededForSafe(fs.safeVotes(), fs.totalVotes());
        boolean hasVotes = fs.totalVotes() > 0;

        boolean baselineSafe = deriveBaselineFamilySafe(summary.officialCertification(), summary.genre());
        String headline;
        String subtext;
        if (hasVotes && summary.familySafe()) {
            headline = fs.safePercent() + "% voted Family-Safe (" + fs.safeVotes() + " of " + fs.totalVotes() + ")";
            subtext = fs.lowSample()
                    ? "Early verdict (" + fs.totalVotes() + (fs.totalVotes() == 1 ? " vote" : " votes")
                    + ") — exceeds >75% threshold and is active across Tonight's Pick & Watchlist."
                    : "Community-verified above the >75% threshold and active across Tonight's Pick & Watchlist.";
        } else if (hasVotes) {
            headline = fs.safePercent() + "% voted Family-Safe (" + fs.safeVotes() + " of " + fs.totalVotes() + ")";
            subtext = "Needs strictly >75% Safe votes to unlock the Family-Safe badge ("
                    + votesNeeded + " more Safe " + (votesNeeded == 1 ? "vote" : "votes") + " needed).";
        } else if (summary.familySafe() && summary.hasOfficialCertification()) {
            headline = "Official Rating: " + summary.officialCertification() + " — No community votes yet";
            subtext = "Auto-marked Family-Safe from its " + summary.officialCertification()
                    + " certification. Cast the first Circle vote to verify or override it.";
        } else if (summary.familySafe()) {
            headline = "Family Genre Estimate — No community votes yet";
            subtext = "Unrated title marked Family-Safe from its Family genre. Cast the first Circle vote to verify or correct it.";
        } else if (summary.hasOfficialCertification()) {
            headline = "Official Rating: " + summary.officialCertification() + " — Unverified by Circle";
            subtext = "Rated " + summary.officialCertification()
                    + " (not auto-marked Family-Safe). Cast the first Family-Safe vote below; strictly >75% Safe unlocks the Family-Safe badge.";
        } else {
            headline = "Unrated — No community votes yet";
            subtext = "No official age rating on file. Cast the first Family-Safe vote below; strictly >75% Safe unlocks the Family-Safe badge.";
        }

        boolean consistencyHint = Boolean.TRUE.equals(fs.userVote())
                && (Boolean.FALSE.equals(summary.awkwardTally().userVote())
                || Boolean.FALSE.equals(summary.violenceTally().userVote()));

        return new AdvisoryDetailView(
                summary,
                List.of(summary.awkwardTally(), summary.jumpScaresTally(), summary.violenceTally()),
                votesNeeded,
                hasVotes,
                headline,
                subtext,
                consistencyHint,
                baselineSafe
        );
    }

    private AdvisoryHubStats computeHubStats(List<MediaAdvisorySummary> all) {
        int verifiedSafe = 0;
        int tmdbEstimateSafe = 0;
        int flagged = 0;
        int unvoted = 0;
        int userContributed = 0;
        int watchedUnvoted = 0;
        int watchlistSafe = 0;
        int watchlistTotal = 0;

        for (MediaAdvisorySummary item : all) {
            if (item.verdict() == SafetyVerdict.VERIFIED_SAFE) verifiedSafe++;
            if (item.verdict() == SafetyVerdict.TMDB_BASELINE_SAFE) tmdbEstimateSafe++;
            if (item.hasActiveTriggerFlag()) flagged++;
            if (item.familySafeTally().totalVotes() == 0) unvoted++;
            if (item.userVotedCategoryCount() > 0) userContributed++;
            if (item.watchedByUser() && item.userVotedCategoryCount() == 0) watchedUnvoted++;
            if (item.inWatchlist()) {
                watchlistTotal++;
                if (item.familySafe()) watchlistSafe++;
            }
        }
        return new AdvisoryHubStats(
                all.size(),
                verifiedSafe,
                tmdbEstimateSafe,
                flagged,
                unvoted,
                userContributed,
                watchedUnvoted,
                watchlistSafe,
                watchlistTotal
        );
    }

    private List<String> extractGenres(List<MediaAdvisorySummary> all) {
        Set<String> sorted = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (MediaAdvisorySummary item : all) {
            if (item.genre() != null && !item.genre().isBlank()) {
                for (String token : item.genre().split(",")) {
                    String trimmed = token.trim();
                    if (!trimmed.isEmpty()) {
                        sorted.add(trimmed);
                    }
                }
            }
        }
        return new ArrayList<>(new LinkedHashSet<>(sorted));
    }

    private boolean matchesFilters(MediaAdvisorySummary item, AdvisoryFilterState f) {
        if ("watchlist".equals(f.scope()) && !item.inWatchlist()) {
            return false;
        }
        if ("watched".equals(f.scope()) && !item.watchedByUser()) {
            return false;
        }
        if (f.preset() == AudiencePreset.NEEDS_VOTES && !item.needsMoreVotes()) {
            return false;
        }
        if (f.familySafeOnly() && !item.familySafe()) {
            return false;
        }
        if (f.excludeAwkward() && !passesTriggerExclusion(item.awkwardTally(), f.strictClearOnly())) {
            return false;
        }
        if (f.excludeJumpScares() && !passesTriggerExclusion(item.jumpScaresTally(), f.strictClearOnly())) {
            return false;
        }
        if (f.excludeViolence() && !passesTriggerExclusion(item.violenceTally(), f.strictClearOnly())) {
            return false;
        }
        if (f.onlyOwnedPlans() && !item.streamableOnOwnedPlan()) {
            return false;
        }
        if ("MOVIE".equals(f.mediaType()) && item.series()) {
            return false;
        }
        if ("SERIES".equals(f.mediaType()) && !item.series()) {
            return false;
        }
        if (!f.genre().isEmpty() && !containsGenre(item.genre(), f.genre())) {
            return false;
        }
        if (!f.language().isEmpty()
                && (item.originalLanguage() == null || !item.originalLanguage().equalsIgnoreCase(f.language()))) {
            return false;
        }
        if (!f.search().isEmpty()) {
            String q = f.search().toLowerCase(Locale.ROOT);
            boolean matchTitle = item.title() != null && item.title().toLowerCase(Locale.ROOT).contains(q);
            boolean matchGenre = item.genre() != null && item.genre().toLowerCase(Locale.ROOT).contains(q);
            boolean matchCert = item.officialCertification() != null
                    && item.officialCertification().toLowerCase(Locale.ROOT).contains(q);
            boolean matchLangCode = item.originalLanguage() != null
                    && item.originalLanguage().toLowerCase(Locale.ROOT).equals(q);
            boolean matchLangLabel = item.languageLabel() != null
                    && item.languageLabel().toLowerCase(Locale.ROOT).contains(q);
            if (!matchTitle && !matchGenre && !matchCert && !matchLangCode && !matchLangLabel) {
                return false;
            }
        }
        return true;
    }

    private boolean passesTriggerExclusion(CategoryTally tally, boolean strictClearOnly) {
        if (strictClearOnly) {
            return tally.status() == TriggerStatus.CLEAR;
        }
        return tally.status() != TriggerStatus.FLAGGED;
    }

    private boolean containsGenre(String rawGenres, String selectedGenre) {
        if (rawGenres == null || rawGenres.isBlank()) {
            return false;
        }
        for (String token : rawGenres.split(",")) {
            if (token.trim().equalsIgnoreCase(selectedGenre)) {
                return true;
            }
        }
        return false;
    }

    private Comparator<MediaAdvisorySummary> buildComparator(String sortBy, AudiencePreset preset) {
        if ("most_voted".equals(sortBy)) {
            return Comparator.comparingInt(MediaAdvisorySummary::totalVoterCount).reversed()
                    .thenComparingInt(item -> item.verdict().sortRank())
                    .thenComparing(MediaAdvisorySummary::title, String.CASE_INSENSITIVE_ORDER);
        }
        if ("needs_votes".equals(sortBy) || preset == AudiencePreset.NEEDS_VOTES) {
            return Comparator.comparing((MediaAdvisorySummary item) -> item.watchedByUser() && item.userVotedCategoryCount() == 0).reversed()
                    .thenComparingInt(item -> item.familySafeTally().totalVotes())
                    .thenComparingInt(MediaAdvisorySummary::totalVoterCount)
                    .thenComparing(MediaAdvisorySummary::title, String.CASE_INSENSITIVE_ORDER);
        }
        if ("flagged_first".equals(sortBy)) {
            return Comparator.comparing(MediaAdvisorySummary::hasActiveTriggerFlag, Comparator.reverseOrder())
                    .thenComparing(Comparator.comparingInt((MediaAdvisorySummary item) ->
                            item.awkwardTally().flagPercent()
                                    + item.jumpScaresTally().flagPercent()
                                    + item.violenceTally().flagPercent()).reversed())
                    .thenComparing(MediaAdvisorySummary::title, String.CASE_INSENSITIVE_ORDER);
        }
        if ("title".equals(sortBy)) {
            return Comparator.comparing(MediaAdvisorySummary::title, String.CASE_INSENSITIVE_ORDER);
        }
        // Default: safest_first — Community-Verified (>75%) first, then TMDB Estimate, then Caution/Unvoted/Unsafe
        return Comparator.comparingInt((MediaAdvisorySummary item) -> item.verdict().sortRank())
                .thenComparing(Comparator.comparingInt((MediaAdvisorySummary item) -> item.familySafeTally().safePercent()).reversed())
                .thenComparing(Comparator.comparingInt(MediaAdvisorySummary::totalVoterCount).reversed())
                .thenComparing(MediaAdvisorySummary::title, String.CASE_INSENSITIVE_ORDER);
    }

    private static AudiencePreset inferPreset(boolean familySafe,
                                              boolean noAwkward,
                                              boolean noScares,
                                              boolean noViolence,
                                              boolean strictClear) {
        if (!familySafe && !noAwkward && !noScares && !noViolence && !strictClear) {
            return AudiencePreset.ALL;
        }
        if (familySafe && noAwkward && !noScares && !noViolence && !strictClear) {
            return AudiencePreset.PARENTS;
        }
        if (familySafe && noAwkward && noScares && noViolence && strictClear) {
            return AudiencePreset.KIDS;
        }
        if (!familySafe && !noAwkward && noScares && noViolence && !strictClear) {
            return AudiencePreset.LATE_NIGHT;
        }
        return AudiencePreset.CUSTOM;
    }

    private static String normalizeScope(String raw) {
        if (raw == null || raw.isBlank()) {
            return "all";
        }
        String lower = raw.trim().toLowerCase(Locale.ROOT);
        return ("watchlist".equals(lower) || "watched".equals(lower)) ? lower : "all";
    }

    private static String normalizeMediaType(String raw) {
        if (raw == null || raw.isBlank()) {
            return "ALL";
        }
        String upper = raw.trim().toUpperCase(Locale.ROOT);
        if ("MOVIE".equals(upper)) return "MOVIE";
        if ("SERIES".equals(upper) || "TV".equals(upper)) return "SERIES";
        return "ALL";
    }

    private static String normalizeLanguage(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        return raw.trim().toLowerCase(Locale.ROOT);
    }

    private static String normalizeSort(String raw) {
        if (raw == null || raw.isBlank()) {
            return "safest_first";
        }
        String lower = raw.trim().toLowerCase(Locale.ROOT);
        return switch (lower) {
            case "most_voted", "needs_votes", "flagged_first", "title" -> lower;
            default -> "safest_first";
        };
    }
}
