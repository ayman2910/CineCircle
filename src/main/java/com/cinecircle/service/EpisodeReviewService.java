package com.cinecircle.service;

import com.cinecircle.model.EpisodeProgress;
import com.cinecircle.model.EpisodeReview;
import com.cinecircle.model.EpisodeReviewSummary;
import com.cinecircle.model.MediaItem;
import com.cinecircle.model.ModerationViewModels.PrePostEvaluation;
import com.cinecircle.model.ReviewForm;
import com.cinecircle.model.User;
import com.cinecircle.repository.EpisodeRepository;
import com.cinecircle.repository.EpisodeReviewRepository;
import com.cinecircle.repository.MediaItemRepository;
import com.cinecircle.service.EpisodeTmdbSyncService.SyncResult;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Business logic for isolated per-episode 5-category ratings &amp; reviews ({@code episode_reviews}).
 * Reuses {@link ReviewService} for weighted score math/validation and {@link EpisodeTmdbSyncService}
 * for read-only TMDB season/episode caching into {@code episodes}.
 */
@Service
public class EpisodeReviewService {

    private final EpisodeReviewRepository episodeReviewRepository;
    private final ReviewService reviewService;
    private final EpisodeTmdbSyncService episodeTmdbSyncService;
    private final MediaItemRepository mediaItemRepository;
    private final EpisodeRepository episodeRepository;
    private final SpoilerModerationService moderationService;

    public EpisodeReviewService(EpisodeReviewRepository episodeReviewRepository,
                                ReviewService reviewService,
                                EpisodeTmdbSyncService episodeTmdbSyncService,
                                MediaItemRepository mediaItemRepository) {
        this(episodeReviewRepository, reviewService, episodeTmdbSyncService, mediaItemRepository, null, null);
    }

    @Autowired
    public EpisodeReviewService(EpisodeReviewRepository episodeReviewRepository,
                                ReviewService reviewService,
                                EpisodeTmdbSyncService episodeTmdbSyncService,
                                MediaItemRepository mediaItemRepository,
                                EpisodeRepository episodeRepository,
                                SpoilerModerationService moderationService) {
        this.episodeReviewRepository = episodeReviewRepository;
        this.reviewService = reviewService;
        this.episodeTmdbSyncService = episodeTmdbSyncService;
        this.mediaItemRepository = mediaItemRepository;
        this.episodeRepository = episodeRepository;
        this.moderationService = moderationService;
    }

    /**
     * Defensive series check matching {@code SERIES} or {@code TV} (case-insensitive).
     */
    public boolean isSeries(String mediaType) {
        if (mediaType == null || mediaType.isBlank()) {
            return false;
        }
        String normalized = mediaType.trim().toUpperCase(Locale.ROOT);
        return "SERIES".equals(normalized) || "TV".equals(normalized);
    }

    /**
     * Loads all regular episodes ({@code season_number > 0}) with optional community averages
     * and the current user's score in 1 query, grouped into a season-ordered map.
     */
    public Map<Integer, List<EpisodeReviewSummary>> getEpisodesGroupedBySeason(Long seriesMediaId,
                                                                               Long currentUserId) {
        List<EpisodeReviewSummary> episodes =
                episodeReviewRepository.findEpisodeSummariesBySeriesId(seriesMediaId, currentUserId);
        Map<Integer, List<EpisodeReviewSummary>> grouped = new LinkedHashMap<>();
        for (EpisodeReviewSummary episode : episodes) {
            grouped.computeIfAbsent(episode.getSeasonNumber(), ignored -> new ArrayList<>()).add(episode);
        }
        return grouped;
    }

    public Optional<EpisodeReviewSummary> getEpisodeSummary(Long seriesMediaId,
                                                            Long episodeId,
                                                            Long currentUserId) {
        return episodeReviewRepository.findEpisodeSummaryById(seriesMediaId, episodeId, currentUserId);
    }

    public List<EpisodeReview> getEpisodeReviews(Long episodeId) {
        return episodeReviewRepository.findReviewsByEpisodeId(episodeId);
    }

    /**
     * Builds the initial episode review form strictly in memory from already-loaded
     * {@code episodeReviews} without issuing extra database queries.
     */
    public ReviewForm buildInitialEpisodeForm(List<EpisodeReview> episodeReviews, Long currentUserId) {
        if (episodeReviews == null || episodeReviews.isEmpty() || currentUserId == null) {
            return new ReviewForm();
        }
        for (EpisodeReview review : episodeReviews) {
            if (currentUserId.equals(review.getUserId())) {
                ReviewForm form = new ReviewForm();
                form.setEditingReviewId(review.getId());
                form.setStoryScore(review.getStoryScore());
                form.setActingScore(review.getActingScore());
                form.setVisualsScore(review.getVisualsScore());
                form.setMusicScore(review.getMusicScore());
                form.setRewatchScore(review.getRewatchScore());
                form.setReviewText(review.getReviewText());
                form.setWatchedDate(review.getWatchedDate() != null ? review.getWatchedDate() : LocalDate.now());
                form.setLogAsRewatch(false);
                form.setContainsSpoilers(review.isContainsSpoilers());
                return form;
            }
        }
        return new ReviewForm();
    }

    public boolean hasViewerReachedEpisode(Long viewerUserId, EpisodeReviewSummary epSummary) {
        if (epSummary == null || viewerUserId == null) return false;
        if (epSummary.isRatedByUser()) return true;
        if (episodeRepository == null) return false;
        Optional<EpisodeProgress> progOpt = episodeRepository.findProgressByUserAndSeries(viewerUserId, epSummary.getSeriesMediaId());
        if (progOpt.isEmpty()) return false;
        EpisodeProgress p = progOpt.get();
        if (p.getWatchStatus() != null && "COMPLETED".equalsIgnoreCase(p.getWatchStatus().trim())) return true;
        if (p.getHighestSeason() <= 1 && p.getHighestEpisode() <= 0) return false;
        return epSummary.getSeasonNumber() < p.getHighestSeason()
                || (epSummary.getSeasonNumber() == p.getHighestSeason() && epSummary.getEpisodeNumber() <= p.getHighestEpisode());
    }

    public void applyViewerEpisodeSpoilerShield(List<EpisodeReview> reviews,
                                                Long viewerUserId,
                                                boolean viewerReachedEpisode,
                                                Set<Long> revealedIds,
                                                Long episodeId) {
        if (reviews == null || reviews.isEmpty()) return;
        Set<Long> reportedIds = (viewerUserId != null && episodeId != null)
                ? episodeReviewRepository.findPendingReportedEpisodeReviewIdsByUser(viewerUserId, episodeId)
                : Set.of();

        for (EpisodeReview r : reviews) {
            boolean isAuthor = viewerUserId != null && viewerUserId.equals(r.getUserId());
            boolean revealed = revealedIds != null && r.getId() != null && revealedIds.contains(r.getId());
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
                r.setSpoilerMaskState(revealed ? "REVEALED" : "QUARANTINED");
                r.setVisibleReviewText(revealed ? r.getReviewText() : null);
            } else if (r.isContainsSpoilers() && !viewerReachedEpisode) {
                r.setSpoilerMaskState(revealed ? "REVEALED" : "SPOILER_SHIELDED");
                r.setVisibleReviewText(revealed ? r.getReviewText() : null);
            } else {
                r.setSpoilerMaskState("VISIBLE");
                r.setVisibleReviewText(r.getReviewText());
            }
        }
    }

    public ReviewService.ReviewSaveOutcome saveOrUpdateEpisodeReviewWithShield(Long seriesMediaId,
                                                                               Long episodeId,
                                                                               User author,
                                                                               ReviewForm form) {
        if (seriesMediaId == null || episodeId == null) {
            throw new IllegalArgumentException("Series ID and episode ID are required.");
        }
        if (author == null || author.getId() == null) {
            throw new IllegalArgumentException("Authenticated user is required.");
        }
        reviewService.validateForm(form);
        Optional<EpisodeReviewSummary> episodeOpt =
                episodeReviewRepository.findEpisodeSummaryById(seriesMediaId, episodeId, author.getId());
        if (episodeOpt.isEmpty()) {
            throw new IllegalArgumentException("Episode not found for this series.");
        }

        EpisodeReviewSummary epSum = episodeOpt.get();
        PrePostEvaluation eval = PrePostEvaluation.ALLOW;
        if (moderationService != null && form.getReviewText() != null && !form.getReviewText().isBlank()) {
            eval = moderationService.evaluatePrePostSubmission(
                    author, seriesMediaId, form.getReviewText(),
                    form.isContainsSpoilers(), epSum.getSeasonNumber(), epSum.getEpisodeNumber(),
                    form.isAcknowledgeRiskWarning());
            if (eval.requiresConfirmation()) {
                return new ReviewService.ReviewSaveOutcome(false, true, eval.nudgeMessage(), eval);
            }
        }

        double overallScore = reviewService.calculateWeightedScore(
                form.getStoryScore(), form.getActingScore(), form.getVisualsScore(),
                form.getMusicScore(), form.getRewatchScore());

        EpisodeReview review = new EpisodeReview();
        review.setUserId(author.getId());
        review.setEpisodeId(episodeId);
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

        boolean updating = form.getEditingReviewId() != null || epSum.isRatedByUser();
        episodeReviewRepository.upsertEpisodeReview(review);

        if (moderationService != null && form.isContainsSpoilers()) {
            moderationService.maybeAwardCleanEtiquetteRecovery(author, seriesMediaId, epSum.getSeriesTitle(), true);
        }
        String msg = eval.autoPreShield()
                ? "Episode review saved — text starts pre-shielded under your Trust tier."
                : (updating ? "Your episode review has been updated!" : "Your 5-category episode review has been published!");
        return new ReviewService.ReviewSaveOutcome(true, false, msg, eval);
    }

    /**
     * Syncs regular episodes ({@code season_number > 0}) from TMDB into shared {@code episodes}
     * only if no episodes are currently cached for the series.
     */
    public String syncEpisodesIfMissing(Long seriesMediaId) {
        if (seriesMediaId == null) {
            throw new IllegalArgumentException("Series ID is required.");
        }

        MediaItem series = mediaItemRepository.findById(seriesMediaId)
                .filter(item -> isSeries(item.getMediaType()))
                .orElseThrow(() -> new IllegalArgumentException("TV series not found."));

        int existingCount = episodeReviewRepository.countEpisodesForSeries(seriesMediaId);
        if (existingCount > 0) {
            return "Episodes are already synced (" + existingCount + " episodes available).";
        }

        if (!episodeTmdbSyncService.hasValidTmdbId(series)) {
            throw new IllegalArgumentException(
                    "Cannot sync episodes because this series does not have a valid TMDB ID.");
        }

        SyncResult result = episodeTmdbSyncService.syncEpisodesForSeries(series);
        if (!result.isSuccess() || result.getSyncedCount() <= 0) {
            throw new IllegalArgumentException(result.getMessage());
        }
        return result.getMessage();
    }

    /**
     * Validates the 5-category scores and dates, verifies the episode belongs to {@code seriesMediaId},
     * computes the weighted overall score using {@link ReviewService}, and upserts into {@code episode_reviews}.
     */
    public String saveOrUpdateEpisodeReview(Long seriesMediaId,
                                            Long episodeId,
                                            Long currentUserId,
                                            ReviewForm form) {
        if (seriesMediaId == null || episodeId == null) {
            throw new IllegalArgumentException("Series ID and episode ID are required.");
        }
        if (currentUserId == null) {
            throw new IllegalArgumentException("Authenticated user is required.");
        }

        reviewService.validateForm(form);

        Optional<EpisodeReviewSummary> episodeOpt =
                episodeReviewRepository.findEpisodeSummaryById(seriesMediaId, episodeId, currentUserId);
        if (episodeOpt.isEmpty()) {
            throw new IllegalArgumentException("Episode not found for this series.");
        }

        double overallScore = reviewService.calculateWeightedScore(
                form.getStoryScore(),
                form.getActingScore(),
                form.getVisualsScore(),
                form.getMusicScore(),
                form.getRewatchScore()
        );

        EpisodeReview review = new EpisodeReview();
        review.setUserId(currentUserId);
        review.setEpisodeId(episodeId);
        review.setStoryScore(form.getStoryScore());
        review.setActingScore(form.getActingScore());
        review.setVisualsScore(form.getVisualsScore());
        review.setMusicScore(form.getMusicScore());
        review.setRewatchScore(form.getRewatchScore());
        review.setOverallScore(overallScore);
        review.setReviewText(form.getReviewText());
        review.setWatchedDate(form.getWatchedDate());

        boolean updating = form.getEditingReviewId() != null || episodeOpt.get().isRatedByUser();
        episodeReviewRepository.upsertEpisodeReview(review);

        return updating
                ? "Your episode review has been updated!"
                : "Your 5-category episode review has been published!";
    }

    public boolean deleteEpisodeReview(Long episodeReviewId, Long currentUserId) {
        return episodeReviewRepository.deleteEpisodeReview(episodeReviewId, currentUserId) > 0;
    }

    public int countEpisodes(Map<Integer, List<EpisodeReviewSummary>> episodesBySeason) {
        if (episodesBySeason == null || episodesBySeason.isEmpty()) {
            return 0;
        }
        int total = 0;
        for (List<EpisodeReviewSummary> seasonEpisodes : episodesBySeason.values()) {
            total += seasonEpisodes.size();
        }
        return total;
    }

    public int countRatedEpisodesByUser(Map<Integer, List<EpisodeReviewSummary>> episodesBySeason) {
        if (episodesBySeason == null || episodesBySeason.isEmpty()) {
            return 0;
        }
        int rated = 0;
        for (List<EpisodeReviewSummary> seasonEpisodes : episodesBySeason.values()) {
            for (EpisodeReviewSummary episode : seasonEpisodes) {
                if (episode.isRatedByUser()) {
                    rated++;
                }
            }
        }
        return rated;
    }

    public double calculatePreviewScore(ReviewForm form) {
        if (form == null) {
            return 7.0;
        }
        return reviewService.calculateWeightedScore(
                form.getStoryScore(),
                form.getActingScore(),
                form.getVisualsScore(),
                form.getMusicScore(),
                form.getRewatchScore()
        );
    }
}
