package com.cinecircle.service;

import com.cinecircle.model.MediaReviewSummary;
import com.cinecircle.model.Review;
import com.cinecircle.model.ReviewForm;
import com.cinecircle.repository.ReviewRepository;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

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

    public ReviewService(ReviewRepository reviewRepository) {
        this.reviewRepository = reviewRepository;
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
        summaryOpt.ifPresent(summary ->
                summary.setInWatchlist(reviewRepository.isMediaInActiveWatchlist(currentUserId, mediaId)));
        return summaryOpt;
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
        return form;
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
