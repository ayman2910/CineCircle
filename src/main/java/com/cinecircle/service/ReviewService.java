package com.cinecircle.service;

import com.cinecircle.model.ChallengeViewModels.ChallengeMetric;
import com.cinecircle.model.ChallengeViewModels.CriterionRow;
import com.cinecircle.model.MediaItem;
import com.cinecircle.model.MediaReviewSummary;
import com.cinecircle.model.MediaReviewSummary.JoinedChallengeChip;
import com.cinecircle.model.ModerationViewModels.PrePostEvaluation;
import com.cinecircle.model.Review;
import com.cinecircle.model.ReviewForm;
import com.cinecircle.model.User;
import com.cinecircle.repository.ReviewRepository;
import com.cinecircle.repository.ReviewRepository.JoinedChallengeCriterionRow;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * Business logic for Feature F6 (5-Category Breakdown Rating &amp; Review System).
 */
@Service
public class ReviewService {

    public static final double STORY_WEIGHT = 0.30;
    public static final double ACTING_WEIGHT = 0.20;
    public static final double VISUALS_WEIGHT = 0.20;
    public static final double MUSIC_WEIGHT = 0.15;
    public static final double REWATCH_WEIGHT = 0.15;

    public static final int MIN_SCORE = 1;
    public static final int MAX_SCORE = 10;
    public static final int MAX_REVIEW_TEXT_LENGTH = 2000;
    public static final int CATALOG_PAGE_SIZE = 25;
    private static final int MAX_JOINED_CHALLENGE_CHIPS = 4;

    public record MyReviewStats(int totalReviews, Double averageOverallScore, int rewatchCount) {
    }

    public record HubCatalogStats(int totalTitles, int communityRatedCount, int userRatedCount) {
    }

    public record CatalogPageResult(
            List<MediaReviewSummary> items,
            HubCatalogStats stats,
            int currentPage,
            int totalPages,
            int showingFrom,
            int showingTo,
            boolean hasPrevious,
            boolean hasNext
    ) {
    }

    private final ReviewRepository reviewRepository;
    private final SpoilerModerationService moderationService;

    public ReviewService(ReviewRepository reviewRepository) {
        this(reviewRepository, null);
    }

    @Autowired
    public ReviewService(ReviewRepository reviewRepository,
                         SpoilerModerationService moderationService) {
        this.reviewRepository = reviewRepository;
        this.moderationService = moderationService;
    }

    /**
     * Computes the exact weighted overall score across the 5 categories, rounded to 2 decimal places.
     */
    public double calculateWeightedScore(int story, int acting, int visuals, int music, int rewatch) {
        double raw = (story * STORY_WEIGHT)
                + (acting * ACTING_WEIGHT)
                + (visuals * VISUALS_WEIGHT)
                + (music * MUSIC_WEIGHT)
                + (rewatch * REWATCH_WEIGHT);
        return Math.round(raw * 100.0) / 100.0;
    }

    /**
     * Validates and normalizes an incoming {@link ReviewForm} before persistence.
     */
    public void validateForm(ReviewForm form) {
        if (form == null) {
            throw new IllegalArgumentException("Review submission cannot be empty.");
        }

        validateScore(form.getStoryScore(), "Story");
        validateScore(form.getActingScore(), "Acting");
        validateScore(form.getVisualsScore(), "Visuals");
        validateScore(form.getMusicScore(), "Music");
        validateScore(form.getRewatchScore(), "Rewatch Value");

        LocalDate today = LocalDate.now();
        if (form.getWatchedDate() == null) {
            form.setWatchedDate(today);
        } else if (form.getWatchedDate().isAfter(today)) {
            throw new IllegalArgumentException("Watched date cannot be in the future.");
        }

        String rawText = form.getReviewText();
        if (rawText != null) {
            String trimmed = rawText.trim();
            if (trimmed.isEmpty()) {
                form.setReviewText(null);
            } else if (trimmed.length() > MAX_REVIEW_TEXT_LENGTH) {
                throw new IllegalArgumentException(
                        "Written review must be " + MAX_REVIEW_TEXT_LENGTH + " characters or fewer.");
            } else {
                form.setReviewText(trimmed);
            }
        }
    }

    public List<MediaReviewSummary> getHubCatalog(Long currentUserId,
                                                  String search,
                                                  String mediaType,
                                                  String sort) {
        String normalizedSearch = (search == null || search.isBlank()) ? null : search.trim();
        String normalizedType = normalizeMediaType(mediaType);
        String normalizedSort = normalizeSort(sort);
        return reviewRepository.findHubCatalogSummaries(
                currentUserId,
                normalizedSearch,
                normalizedType,
                normalizedSort
        );
    }

    public CatalogPageResult getHubCatalogPage(Long currentUserId,
                                               String search,
                                               String mediaType,
                                               String sort,
                                               int page) {
        List<MediaReviewSummary> allItems = getHubCatalog(currentUserId, search, mediaType, sort);
        HubCatalogStats stats = computeHubCatalogStats(allItems);

        int total = allItems != null ? allItems.size() : 0;
        int totalPages = total == 0 ? 1 : (int) Math.ceil((double) total / CATALOG_PAGE_SIZE);
        int safePage = Math.max(1, Math.min(page, totalPages));
        int startIndex = total == 0 ? 0 : (safePage - 1) * CATALOG_PAGE_SIZE;
        int endIndex = Math.min(startIndex + CATALOG_PAGE_SIZE, total);
        List<MediaReviewSummary> pageItems = total == 0
                ? List.of()
                : new ArrayList<>(allItems.subList(startIndex, endIndex));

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

    public List<Review> getMyReviews(Long currentUserId) {
        return reconcileReviewScores(reviewRepository.findReviewsByUserId(currentUserId));
    }

    public Optional<MediaReviewSummary> getMediaSummary(Long mediaId, Long currentUserId) {
        Optional<MediaReviewSummary> summaryOpt = reviewRepository.findMediaSummaryById(mediaId, currentUserId);
        summaryOpt.ifPresent(summary -> {
            summary.setInWatchlist(reviewRepository.isMediaInActiveWatchlist(currentUserId, mediaId));
            summary.setMatchingJoinedChallenges(findMatchingJoinedChallenges(currentUserId, summary));
        });
        return summaryOpt;
    }

    public List<JoinedChallengeChip> findMatchingJoinedChallenges(Long userId, MediaReviewSummary summary) {
        if (userId == null || summary == null || summary.getMediaId() == null || reviewRepository == null) {
            return List.of();
        }
        List<JoinedChallengeCriterionRow> rows =
                reviewRepository.findJoinedActiveChallengeCriteria(userId, summary.getMediaId());
        if (rows == null || rows.isEmpty()) {
            return List.of();
        }

        MediaItem media = new MediaItem();
        media.setId(summary.getMediaId());
        media.setTitle(summary.getTitle());
        media.setMediaType(summary.getMediaType());
        media.setGenre(summary.getGenre());
        media.setCountry(summary.getCountry());
        media.setReleaseYear(summary.getReleaseYear());
        media.setRuntimeMinutes(summary.getRuntimeMinutes());
        media.setVibeTags(summary.getVibeTags());
        media.setFamilySafe(summary.isFamilySafe());
        media.setOriginalLanguage(summary.getOriginalLanguage());
        media.setDirector(summary.getDirector());

        List<JoinedChallengeChip> chips = new ArrayList<>();
        Set<Long> seenChallengeIds = new LinkedHashSet<>();
        for (JoinedChallengeCriterionRow row : rows) {
            if (row == null || row.criterion() == null || seenChallengeIds.contains(row.challengeId())) {
                continue;
            }
            CriterionRow cr = row.criterion();
            if (cr.ownedPlatformOnly() && !row.onOwnedPlatform()) {
                continue;
            }
            if (cr.metric() == ChallengeMetric.SERIES_FINISHED) {
                if (!summary.isSeries()) {
                    continue;
                }
            } else {
                List<String> failures = new ArrayList<>(1);
                Set<Long> poolIds = row.inPool() ? Set.of(summary.getMediaId()) : Set.of();
                ChallengeService.checkMediaMetadataConstraints(media, cr, poolIds, failures);
                if (!failures.isEmpty()) {
                    continue;
                }
            }
            seenChallengeIds.add(row.challengeId());
            chips.add(new JoinedChallengeChip(row.challengeId(), row.challengeTitle(), "/challenges/" + row.challengeId()));
            if (chips.size() >= MAX_JOINED_CHALLENGE_CHIPS) {
                break;
            }
        }
        return List.copyOf(chips);
    }

    public List<Review> getMediaReviews(Long mediaId) {
        return reconcileReviewScores(reviewRepository.findReviewsByMediaId(mediaId));
    }

    /**
     * Builds the initial {@link ReviewForm} strictly in memory from already-loaded {@code mediaReviews}
     * without issuing any extra database queries.
     */
    public ReviewForm buildInitialForm(List<Review> mediaReviews, Long currentUserId, Long requestedEditId) {
        if (mediaReviews == null || mediaReviews.isEmpty() || currentUserId == null) {
            return new ReviewForm();
        }

        Review target = null;
        if (requestedEditId != null) {
            for (Review review : mediaReviews) {
                if (requestedEditId.equals(review.getId()) && currentUserId.equals(review.getUserId())) {
                    target = review;
                    break;
                }
            }
        }

        if (target == null) {
            for (Review review : mediaReviews) {
                if (currentUserId.equals(review.getUserId())) {
                    target = review;
                    break;
                }
            }
        }

        if (target == null) {
            return new ReviewForm();
        }

        ReviewForm form = new ReviewForm();
        form.setEditingReviewId(target.getId());
        form.setStoryScore(target.getStoryScore());
        form.setActingScore(target.getActingScore());
        form.setVisualsScore(target.getVisualsScore());
        form.setMusicScore(target.getMusicScore());
        form.setRewatchScore(target.getRewatchScore());
        form.setReviewText(target.getReviewText());
        form.setWatchedDate(target.getWatchedDate() != null ? target.getWatchedDate() : LocalDate.now());
        form.setLogAsRewatch(false);
        form.setContainsSpoilers(target.isContainsSpoilers());
        return form;
    }

    /**
     * Applies server-side F17 spoiler &amp; quarantine stripping to community reviews.
     * Call strictly AFTER {@link #buildInitialForm} so authors always edit their own raw prose.
     */
    public void applyViewerSpoilerShield(List<Review> reviews,
                                         Long viewerUserId,
                                         boolean viewerWatchedTitle,
                                         Set<Long> revealedReviewIds,
                                         Long mediaId) {
        if (reviews == null || reviews.isEmpty()) {
            return;
        }
        Set<Long> reportedIds = (viewerUserId != null && mediaId != null && reviewRepository != null)
                ? reviewRepository.findPendingReportedReviewIdsByUser(viewerUserId, mediaId)
                : Set.of();

        for (Review r : reviews) {
            boolean isAuthor = viewerUserId != null && viewerUserId.equals(r.getUserId());
            boolean revealed = revealedReviewIds != null && r.getId() != null && revealedReviewIds.contains(r.getId());
            r.setReportedByViewer(r.getId() != null && reportedIds.contains(r.getId()));

            if ("MOD_REDACTED".equalsIgnoreCase(r.getModerationStatus())) {
                r.setSpoilerMaskState("MOD_REDACTED");
                r.setVisibleReviewText(null);
            } else if (r.getReviewText() == null || r.getReviewText().isBlank()) {
                r.setSpoilerMaskState("VISIBLE");
                r.setVisibleReviewText(null);
            } else if (isAuthor) {
                r.setSpoilerMaskState("VISIBLE");
                r.setVisibleReviewText(r.getReviewText());
            } else if (r.isQuarantined()) {
                if (revealed) {
                    r.setSpoilerMaskState("REVEALED");
                    r.setVisibleReviewText(r.getReviewText());
                } else {
                    r.setSpoilerMaskState("QUARANTINED");
                    r.setVisibleReviewText(null);
                }
            } else if (r.isContainsSpoilers() && !viewerWatchedTitle) {
                if (revealed) {
                    r.setSpoilerMaskState("REVEALED");
                    r.setVisibleReviewText(r.getReviewText());
                } else {
                    r.setSpoilerMaskState("SPOILER_SHIELDED");
                    r.setVisibleReviewText(null);
                }
            } else {
                r.setSpoilerMaskState("VISIBLE");
                r.setVisibleReviewText(r.getReviewText());
            }
        }
    }

    public boolean hasViewerWatchedTitle(Long viewerUserId, MediaReviewSummary summary, boolean isSeries) {
        if (summary == null || viewerUserId == null) {
            return false;
        }
        if (summary.isRatedByUser()) {
            return true;
        }
        return isSeries && reviewRepository.hasUserCompletedSeries(viewerUserId, summary.getMediaId());
    }

    public record ReviewSaveOutcome(boolean saved, boolean needsRiskConfirmation, String message, PrePostEvaluation prePost) {
    }

    public ReviewSaveOutcome saveOrUpdateReviewWithShield(Long mediaId, User author, ReviewForm form) {
        if (mediaId == null) {
            throw new IllegalArgumentException("Media item ID is required.");
        }
        if (author == null || author.getId() == null) {
            throw new IllegalArgumentException("Authenticated user is required.");
        }
        validateForm(form);

        Optional<MediaReviewSummary> summaryOpt = reviewRepository.findMediaSummaryById(mediaId, author.getId());
        if (summaryOpt.isEmpty()) {
            throw new IllegalArgumentException("Media item not found.");
        }

        PrePostEvaluation eval = PrePostEvaluation.ALLOW;
        if (moderationService != null && form.getReviewText() != null && !form.getReviewText().isBlank()) {
            eval = moderationService.evaluatePrePostSubmission(
                    author, mediaId, form.getReviewText(),
                    form.isContainsSpoilers(), 0, 0, form.isAcknowledgeRiskWarning());
            if (eval.requiresConfirmation()) {
                return new ReviewSaveOutcome(false, true, eval.nudgeMessage(), eval);
            }
        }

        double overallScore = calculateWeightedScore(
                form.getStoryScore(), form.getActingScore(), form.getVisualsScore(),
                form.getMusicScore(), form.getRewatchScore());

        Review review = new Review();
        review.setUserId(author.getId());
        review.setMediaId(mediaId);
        review.setStoryScore(form.getStoryScore());
        review.setActingScore(form.getActingScore());
        review.setVisualsScore(form.getVisualsScore());
        review.setMusicScore(form.getMusicScore());
        review.setRewatchScore(form.getRewatchScore());
        review.setOverallScore(overallScore);
        review.setReviewText(form.getReviewText());
        review.setWatchedDate(form.getWatchedDate());
        review.setContainsSpoilers(form.isContainsSpoilers());
        review.setQuarantined(eval.autoPreShield());
        review.setModerationStatus(eval.autoPreShield() ? "PRE_SHIELDED" : "CLEAN");
        if (eval.risk() != null) {
            review.setRiskScore(eval.risk().score());
            review.setRiskClues(eval.risk().cluesCsv());
        }

        String msg;
        if (form.getEditingReviewId() != null && !form.isLogAsRewatch()) {
            review.setId(form.getEditingReviewId());
            int updated = reviewRepository.updateReview(review);
            if (updated == 0) {
                throw new IllegalArgumentException("Review not found or you do not have permission to edit it.");
            }
            msg = eval.autoPreShield()
                    ? "Review updated — text starts pre-shielded under your current Trust tier (tag as Spoiler to clear)."
                    : "Your review has been updated!";
        } else {
            review.setRewatch(form.isLogAsRewatch());
            reviewRepository.insertReview(review);
            msg = eval.autoPreShield()
                    ? "Review saved — text starts pre-shielded under your current Trust tier (Quick-Fix available on Spoiler Shield)."
                    : (form.isLogAsRewatch() ? "Rewatch review logged!" : "Your 5-category review has been published!");
        }

        if (moderationService != null && form.isContainsSpoilers()) {
            moderationService.maybeAwardCleanEtiquetteRecovery(author, mediaId, summaryOpt.get().getTitle(), true);
        }
        return new ReviewSaveOutcome(true, false, msg, eval);
    }

    /**
     * Validates, computes weighted overall score server-side, verifies the media title exists,
     * and creates or updates the review.
     */
    public String saveOrUpdateReview(Long mediaId, Long currentUserId, ReviewForm form) {
        if (mediaId == null) {
            throw new IllegalArgumentException("Media item ID is required.");
        }
        if (currentUserId == null) {
            throw new IllegalArgumentException("Authenticated user is required.");
        }

        validateForm(form);

        double overallScore = calculateWeightedScore(
                form.getStoryScore(),
                form.getActingScore(),
                form.getVisualsScore(),
                form.getMusicScore(),
                form.getRewatchScore()
        );

        if (reviewRepository.findMediaSummaryById(mediaId, currentUserId).isEmpty()) {
            throw new IllegalArgumentException("Media item not found.");
        }

        Review review = new Review();
        review.setUserId(currentUserId);
        review.setMediaId(mediaId);
        review.setStoryScore(form.getStoryScore());
        review.setActingScore(form.getActingScore());
        review.setVisualsScore(form.getVisualsScore());
        review.setMusicScore(form.getMusicScore());
        review.setRewatchScore(form.getRewatchScore());
        review.setOverallScore(overallScore);
        review.setReviewText(form.getReviewText());
        review.setWatchedDate(form.getWatchedDate());

        if (form.getEditingReviewId() != null && !form.isLogAsRewatch()) {
            review.setId(form.getEditingReviewId());
            int updated = reviewRepository.updateReview(review);
            if (updated == 0) {
                throw new IllegalArgumentException("Review not found or you do not have permission to edit it.");
            }
            return "Your review has been updated!";
        }

        review.setRewatch(form.isLogAsRewatch());
        reviewRepository.insertReview(review);
        return form.isLogAsRewatch()
                ? "Rewatch review logged!"
                : "Your 5-category review has been published!";
    }

    public boolean deleteReview(Long reviewId, Long currentUserId) {
        return reviewRepository.deleteReview(reviewId, currentUserId) > 0;
    }

    public int countUserReviews(List<Review> mediaReviews, Long currentUserId) {
        if (mediaReviews == null || mediaReviews.isEmpty() || currentUserId == null) {
            return 0;
        }
        int count = 0;
        for (Review review : mediaReviews) {
            if (currentUserId.equals(review.getUserId())) {
                count++;
            }
        }
        return count;
    }

    public MyReviewStats computeMyReviewStats(List<Review> myReviews) {
        if (myReviews == null || myReviews.isEmpty()) {
            return new MyReviewStats(0, null, 0);
        }
        double sum = 0.0;
        int rewatchCount = 0;
        for (Review review : myReviews) {
            sum += review.getOverallScore();
            if (review.isRewatch()) {
                rewatchCount++;
            }
        }
        double average = Math.round((sum / myReviews.size()) * 100.0) / 100.0;
        return new MyReviewStats(myReviews.size(), average, rewatchCount);
    }

    public HubCatalogStats computeHubCatalogStats(List<MediaReviewSummary> catalogItems) {
        if (catalogItems == null || catalogItems.isEmpty()) {
            return new HubCatalogStats(0, 0, 0);
        }
        int communityRatedCount = 0;
        int userRatedCount = 0;
        for (MediaReviewSummary item : catalogItems) {
            if (item.hasReviews()) {
                communityRatedCount++;
            }
            if (item.isRatedByUser()) {
                userRatedCount++;
            }
        }
        return new HubCatalogStats(catalogItems.size(), communityRatedCount, userRatedCount);
    }

    public String normalizeMediaType(String mediaType) {
        if (mediaType == null || mediaType.isBlank()) {
            return "ALL";
        }
        String upper = mediaType.trim().toUpperCase(Locale.ROOT);
        if ("MOVIE".equals(upper)) {
            return "MOVIE";
        }
        if ("SERIES".equals(upper) || "TV".equals(upper)) {
            return "SERIES";
        }
        return "ALL";
    }

    public String normalizeSort(String sort) {
        if (sort == null || sort.isBlank()) {
            return "highest";
        }
        return switch (sort.trim().toLowerCase(Locale.ROOT)) {
            case "most_reviewed" -> "most_reviewed";
            case "unrated" -> "unrated";
            default -> "highest";
        };
    }

    private List<Review> reconcileReviewScores(List<Review> reviews) {
        if (reviews == null || reviews.isEmpty()) {
            return List.of();
        }
        for (Review review : reviews) {
            if (review != null && hasValidCategoryScores(review)) {
                review.setOverallScore(calculateWeightedScore(
                        review.getStoryScore(),
                        review.getActingScore(),
                        review.getVisualsScore(),
                        review.getMusicScore(),
                        review.getRewatchScore()
                ));
            }
        }
        return reviews;
    }

    private boolean hasValidCategoryScores(Review review) {
        return isScoreInRange(review.getStoryScore())
                && isScoreInRange(review.getActingScore())
                && isScoreInRange(review.getVisualsScore())
                && isScoreInRange(review.getMusicScore())
                && isScoreInRange(review.getRewatchScore());
    }

    private boolean isScoreInRange(int score) {
        return score >= MIN_SCORE && score <= MAX_SCORE;
    }

    private void validateScore(Integer score, String categoryName) {
        if (score == null || score < MIN_SCORE || score > MAX_SCORE) {
            throw new IllegalArgumentException(
                    categoryName + " score must be between " + MIN_SCORE + " and " + MAX_SCORE + ".");
        }
    }
}
