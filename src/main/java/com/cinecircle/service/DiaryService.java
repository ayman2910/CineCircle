package com.cinecircle.service;

import com.cinecircle.model.MediaItem;
import com.cinecircle.model.Review;
import com.cinecircle.repository.MediaItemRepository;
import com.cinecircle.repository.ReviewRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Business logic for Feature F08 (Personal Watch Diary, Rewatch Logger and Calendar Timeline).
 *
 * <p>Every watch is one row in {@code reviews}. A rewatch is a new row with
 * {@code is_rewatch = TRUE}. The earlier rows are never changed, so the full history stays.
 * Every read and write is limited to one user id.
 */
@Service
public class DiaryService {

    // reviews.review_text is TEXT, but the F6 form uses the same limit.
    private static final int MAX_TEXT_LENGTH = 2000;
    private static final int RECENT_LIMIT = 8;
    private static final int MIN_SCORE = 1;
    private static final int MAX_SCORE = 10;

    // Same weights as the F6 review form, so both pages show the same overall score.
    private static final double STORY_WEIGHT = 0.30;
    private static final double ACTING_WEIGHT = 0.20;
    private static final double VISUALS_WEIGHT = 0.20;
    private static final double MUSIC_WEIGHT = 0.15;
    private static final double REWATCH_WEIGHT = 0.15;

    private final ReviewRepository reviewRepository;
    private final MediaItemRepository mediaItemRepository;

    public DiaryService(ReviewRepository reviewRepository,
                        MediaItemRepository mediaItemRepository) {
        this.reviewRepository = reviewRepository;
        this.mediaItemRepository = mediaItemRepository;
    }

    /**
     * One cell of the month grid. Days from the month before or after are shown greyed out, so
     * every week has seven cells.
     */
    public static class CalendarCell {

        private final LocalDate date;
        private final boolean inMonth;
        private final boolean today;
        private final List<Review> entries;

        public CalendarCell(LocalDate date, boolean inMonth, boolean today, List<Review> entries) {
            this.date = date;
            this.inMonth = inMonth;
            this.today = today;
            this.entries = entries;
        }

        public LocalDate getDate() {
            return date;
        }

        public boolean isInMonth() {
            return inMonth;
        }

        public boolean isToday() {
            return today;
        }

        public List<Review> getEntries() {
            return entries;
        }
    }

    // ---------------------------------------------------------------- reads

    /**
     * All entries of one user in one month, newest first.
     */
    public List<Review> entriesForMonth(Long userId, YearMonth month) {
        List<Review> result = new ArrayList<>();
        for (Review review : reviewRepository.findReviewsByUserId(userId)) {
            LocalDate date = review.getWatchedDate();
            if (date != null && YearMonth.from(date).equals(month)) {
                result.add(review);
            }
        }
        return result;
    }

    /**
     * The cells of the month grid, Monday first. Each cell holds the entries of that day.
     */
    public List<CalendarCell> buildCalendar(Long userId, YearMonth month) {
        Map<LocalDate, List<Review>> byDate = new LinkedHashMap<>();
        for (Review review : entriesForMonth(userId, month)) {
            byDate.computeIfAbsent(review.getWatchedDate(), key -> new ArrayList<>()).add(review);
        }

        LocalDate firstOfMonth = month.atDay(1);
        // DayOfWeek.MONDAY is 1, so this is the number of empty cells before day 1.
        int leading = firstOfMonth.getDayOfWeek().getValue() - 1;
        LocalDate gridStart = firstOfMonth.minusDays(leading);
        int used = leading + month.atEndOfMonth().getDayOfMonth();
        int trailing = (7 - used % 7) % 7;

        LocalDate today = LocalDate.now();
        List<CalendarCell> cells = new ArrayList<>();
        for (int i = 0; i < used + trailing; i++) {
            LocalDate date = gridStart.plusDays(i);
            List<Review> entries = byDate.get(date);
            cells.add(new CalendarCell(
                    date,
                    YearMonth.from(date).equals(month),
                    date.equals(today),
                    entries == null ? new ArrayList<>() : entries));
        }
        return cells;
    }

    /**
     * The newest entries of one user, for the list under the calendar.
     */
    public List<Review> recentEntries(Long userId) {
        List<Review> all = reviewRepository.findReviewsByUserId(userId);
        if (all.size() <= RECENT_LIMIT) {
            return all;
        }
        return new ArrayList<>(all.subList(0, RECENT_LIMIT));
    }

    /**
     * The whole catalog, sorted by title, for the title picker on the form.
     */
    public List<MediaItem> listCatalog() {
        List<MediaItem> items = mediaItemRepository.findAll();
        items.sort(Comparator.comparing(item -> item.getTitle() == null
                ? ""
                : item.getTitle().toLowerCase(Locale.ROOT)));
        return items;
    }

    /**
     * One title, or a clear error when the id is not in the catalog.
     */
    public MediaItem requireMedia(Long mediaId) {
        if (mediaId == null) {
            throw new IllegalArgumentException("Title not found.");
        }
        return mediaItemRepository.findById(mediaId)
                .orElseThrow(() -> new IllegalArgumentException("Title not found."));
    }

    /**
     * Every entry of one user for one title, oldest first. The first row is the first watch and
     * the last row is the latest watch or rewatch.
     */
    public List<Review> titleEntries(Long userId, Long mediaId) {
        List<Review> entries = new ArrayList<>();
        for (Review review : reviewRepository.findReviewsByUserId(userId)) {
            if (mediaId != null && mediaId.equals(review.getMediaId())) {
                entries.add(review);
            }
        }
        entries.sort(Comparator
                .comparing(Review::getWatchedDate, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(Review::getId, Comparator.nullsLast(Comparator.naturalOrder())));
        return entries;
    }

    /**
     * How many entries are rewatches.
     */
    public int countRewatches(List<Review> entries) {
        int count = 0;
        for (Review review : entries) {
            if (review.isRewatch()) {
                count++;
            }
        }
        return count;
    }

    /**
     * How many different titles are in the list.
     */
    public int countTitles(List<Review> entries) {
        Set<Long> ids = new LinkedHashSet<>();
        for (Review review : entries) {
            ids.add(review.getMediaId());
        }
        return ids.size();
    }

    /**
     * The entry the rating change is measured against: the latest rewatch when there is one,
     * otherwise the latest entry. Null when the list is empty.
     */
    public Review comparisonEntry(List<Review> entries) {
        if (entries == null || entries.isEmpty()) {
            return null;
        }
        Review latestRewatch = null;
        for (Review review : entries) {
            if (review.isRewatch()) {
                latestRewatch = review;
            }
        }
        return latestRewatch == null ? entries.get(entries.size() - 1) : latestRewatch;
    }

    /**
     * Latest rewatch score minus the first watch score. Null when there is only one entry,
     * because then there is nothing to compare.
     */
    public Double ratingDelta(List<Review> entries) {
        if (entries == null || entries.size() < 2) {
            return null;
        }
        Review first = entries.get(0);
        Review latest = comparisonEntry(entries);
        if (latest == null) {
            return null;
        }
        return Math.round((latest.getOverallScore() - first.getOverallScore()) * 100.0) / 100.0;
    }

    /**
     * The delta as a short sentence, for example "+1.50 since first watch".
     */
    public String deltaText(Double delta) {
        if (delta == null) {
            return "Log a rewatch to see the change.";
        }
        if (Math.abs(delta) < 0.005) {
            return "No change since first watch.";
        }
        return String.format(Locale.ROOT, "%+.2f since first watch", delta);
    }

    // --------------------------------------------------------------- writes

    /**
     * Saves one watch or one rewatch as a new row.
     *
     * <p>A rewatch needs an earlier entry for the same title, so the history always starts with a
     * first watch. Nothing is overwritten.
     *
     * @throws IllegalArgumentException when a value is missing or out of range
     */
    @Transactional
    public Review logWatch(Long userId,
                           Long mediaId,
                           LocalDate watchedDate,
                           Integer storyScore,
                           Integer actingScore,
                           Integer visualsScore,
                           Integer musicScore,
                           Integer rewatchScore,
                           String reviewText,
                           boolean isRewatch) {
        if (userId == null) {
            throw new IllegalArgumentException("You must be logged in to log a watch.");
        }
        requireMedia(mediaId);

        LocalDate date = watchedDate == null ? LocalDate.now() : watchedDate;
        if (date.isAfter(LocalDate.now())) {
            throw new IllegalArgumentException("The watch date cannot be in the future.");
        }

        int story = requireScore(storyScore, "Story");
        int acting = requireScore(actingScore, "Acting");
        int visuals = requireScore(visualsScore, "Visuals");
        int music = requireScore(musicScore, "Music");
        int rewatch = requireScore(rewatchScore, "Rewatch value");

        if (isRewatch && !hasEarlierEntry(userId, mediaId)) {
            throw new IllegalArgumentException(
                    "Log the first watch before you add a rewatch.");
        }

        Review review = new Review();
        review.setUserId(userId);
        review.setMediaId(mediaId);
        review.setStoryScore(story);
        review.setActingScore(acting);
        review.setVisualsScore(visuals);
        review.setMusicScore(music);
        review.setRewatchScore(rewatch);
        review.setOverallScore(weightedScore(story, acting, visuals, music, rewatch));
        review.setReviewText(optionalText(reviewText));
        review.setRewatch(isRewatch);
        review.setWatchedDate(date);

        reviewRepository.insertReview(review);
        return review;
    }

    // -------------------------------------------------------------- helpers

    private boolean hasEarlierEntry(Long userId, Long mediaId) {
        for (Review review : reviewRepository.findReviewsByUserId(userId)) {
            if (mediaId.equals(review.getMediaId())) {
                return true;
            }
        }
        return false;
    }

    private double weightedScore(int story, int acting, int visuals, int music, int rewatch) {
        double raw = (story * STORY_WEIGHT)
                + (acting * ACTING_WEIGHT)
                + (visuals * VISUALS_WEIGHT)
                + (music * MUSIC_WEIGHT)
                + (rewatch * REWATCH_WEIGHT);
        return Math.round(raw * 100.0) / 100.0;
    }

    private int requireScore(Integer value, String label) {
        if (value == null) {
            throw new IllegalArgumentException(label + " score is required.");
        }
        if (value < MIN_SCORE || value > MAX_SCORE) {
            throw new IllegalArgumentException(label + " score must be between 1 and 10.");
        }
        return value;
    }

    private String optionalText(String reviewText) {
        String text = reviewText == null ? "" : reviewText.trim();
        if (text.isEmpty()) {
            return null; // one clear state for "no note"
        }
        if (text.length() > MAX_TEXT_LENGTH) {
            throw new IllegalArgumentException(
                    "The note must be " + MAX_TEXT_LENGTH + " characters or fewer.");
        }
        return text;
    }
}
