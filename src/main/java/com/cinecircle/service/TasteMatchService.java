package com.cinecircle.service;

import com.cinecircle.model.TasteMatchViewModels.CategoryComparison;
import com.cinecircle.model.TasteMatchViewModels.Comparison;
import com.cinecircle.model.TasteMatchViewModels.Member;
import com.cinecircle.model.TasteMatchViewModels.MemberMatch;
import com.cinecircle.model.TasteMatchViewModels.RatingRow;
import com.cinecircle.model.TasteMatchViewModels.SharedTitle;
import com.cinecircle.repository.TasteMatchRepository;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Pure calculation and thin loader service for Feature F11 (Friend Taste-Match Compatibility Engine).
 */
@Service
public class TasteMatchService {

    private static final int LIKED_GENRE_THRESHOLD_POINTS = 700;
    private static final int BOTH_LOVED_THRESHOLD_POINTS = 800;
    private static final int DISAGREEMENT_GAP_THRESHOLD_POINTS = 400;
    private static final int MAX_SHARED_TITLE_HIGHLIGHTS = 8;
    private static final int MAX_SHARED_GENRES = 3;
    private static final double RATING_WEIGHT = 0.75;
    private static final double GENRE_WEIGHT = 0.25;
    private static final double MAX_CATEGORY_DIFF = 9.0;

    private final TasteMatchRepository tasteMatchRepository;

    public TasteMatchService(TasteMatchRepository tasteMatchRepository) {
        this.tasteMatchRepository = tasteMatchRepository;
    }

    public List<Member> getOtherMembers(long currentUserId) {
        List<Member> members = tasteMatchRepository.findOtherMembers(currentUserId);
        return members == null ? List.of() : members;
    }

    public List<RatingRow> getAllLatestRatings() {
        List<RatingRow> ratings = tasteMatchRepository.findAllLatestRatings();
        return ratings == null ? List.of() : ratings;
    }

    public List<MemberMatch> rankMembers(long currentUserId, List<Member> members, List<RatingRow> ratings) {
        if (members == null || members.isEmpty()) {
            return List.of();
        }
        Map<Long, Map<Long, RatingRow>> ratingsByUser = indexRatingsByUser(ratings);
        Map<Long, RatingRow> myRatings = ratingsByUser.getOrDefault(currentUserId, Map.of());
        GenreProfile myProfile = buildGenreProfile(myRatings);

        List<MemberMatch> ranked = new ArrayList<>(members.size());
        for (Member member : members) {
            if (member == null) {
                continue;
            }
            Map<Long, RatingRow> theirRatings = ratingsByUser.getOrDefault(member.getId(), Map.of());
            ScoreSummary summary = calculateScores(myRatings, theirRatings, myProfile, buildGenreProfile(theirRatings));
            ranked.add(new MemberMatch(member, summary.score, summary.sharedCount));
        }

        ranked.sort(Comparator
                .comparing(MemberMatch::getScore, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(Comparator.comparingInt(MemberMatch::getSharedCount).reversed())
                .thenComparing(m -> safeLower(m.getMember().getName()))
                .thenComparingLong(m -> m.getMember().getId()));
        return ranked;
    }

    public Comparison compare(long currentUserId, Member friend, List<RatingRow> ratings) {
        Map<Long, Map<Long, RatingRow>> ratingsByUser = indexRatingsByUser(ratings);
        Map<Long, RatingRow> myRatings = ratingsByUser.getOrDefault(currentUserId, Map.of());
        Map<Long, RatingRow> theirRatings = friend == null
                ? Map.of()
                : ratingsByUser.getOrDefault(friend.getId(), Map.of());

        GenreProfile myProfile = buildGenreProfile(myRatings);
        GenreProfile theirProfile = buildGenreProfile(theirRatings);
        ScoreSummary summary = calculateScores(myRatings, theirRatings, myProfile, theirProfile);

        List<String> sharedGenres = findTopSharedGenres(myProfile, theirProfile);
        List<CategoryComparison> categories = buildCategories(summary);
        List<SharedTitle> bothLoved = buildBothLoved(summary.sharedPairs);
        List<SharedTitle> disagreements = buildDisagreements(summary.sharedPairs);
        boolean lowConfidence = summary.sharedCount == 1 || summary.sharedCount == 2;

        return new Comparison(
                friend,
                summary.score,
                summary.ratingScore,
                summary.genreScore,
                summary.sharedCount,
                lowConfidence,
                sharedGenres,
                categories,
                bothLoved,
                disagreements
        );
    }

    private ScoreSummary calculateScores(Map<Long, RatingRow> myRatings,
                                         Map<Long, RatingRow> theirRatings,
                                         GenreProfile myProfile,
                                         GenreProfile theirProfile) {
        List<SharedPair> sharedPairs = new ArrayList<>();
        double similaritySum = 0.0;

        long myStorySum = 0L;
        long theirStorySum = 0L;
        long storyDiffSum = 0L;

        long myActingSum = 0L;
        long theirActingSum = 0L;
        long actingDiffSum = 0L;

        long myVisualsSum = 0L;
        long theirVisualsSum = 0L;
        long visualsDiffSum = 0L;

        long myMusicSum = 0L;
        long theirMusicSum = 0L;
        long musicDiffSum = 0L;

        long myRewatchSum = 0L;
        long theirRewatchSum = 0L;
        long rewatchDiffSum = 0L;

        for (Map.Entry<Long, RatingRow> entry : myRatings.entrySet()) {
            RatingRow mine = entry.getValue();
            RatingRow theirs = theirRatings.get(entry.getKey());
            if (theirs == null) {
                continue;
            }
            sharedPairs.add(new SharedPair(mine, theirs));

            int storyDiff = Math.abs(mine.getStoryScore() - theirs.getStoryScore());
            int actingDiff = Math.abs(mine.getActingScore() - theirs.getActingScore());
            int visualsDiff = Math.abs(mine.getVisualsScore() - theirs.getVisualsScore());
            int musicDiff = Math.abs(mine.getMusicScore() - theirs.getMusicScore());
            int rewatchDiff = Math.abs(mine.getRewatchScore() - theirs.getRewatchScore());

            double averageDiff = (storyDiff + actingDiff + visualsDiff + musicDiff + rewatchDiff) / 5.0;
            similaritySum += 1.0 - (averageDiff / MAX_CATEGORY_DIFF);

            myStorySum += mine.getStoryScore();
            theirStorySum += theirs.getStoryScore();
            storyDiffSum += storyDiff;

            myActingSum += mine.getActingScore();
            theirActingSum += theirs.getActingScore();
            actingDiffSum += actingDiff;

            myVisualsSum += mine.getVisualsScore();
            theirVisualsSum += theirs.getVisualsScore();
            visualsDiffSum += visualsDiff;

            myMusicSum += mine.getMusicScore();
            theirMusicSum += theirs.getMusicScore();
            musicDiffSum += musicDiff;

            myRewatchSum += mine.getRewatchScore();
            theirRewatchSum += theirs.getRewatchScore();
            rewatchDiffSum += rewatchDiff;
        }

        int sharedCount = sharedPairs.size();
        Double rawRatingScore = sharedCount == 0 ? null : 100.0 * (similaritySum / sharedCount);
        Double rawGenreScore = computeGenreCosineScore(myProfile.counts, theirProfile.counts);

        Integer finalScore;
        if (rawRatingScore == null) {
            finalScore = null;
        } else if (rawGenreScore == null) {
            finalScore = clampAndRound(rawRatingScore);
        } else {
            finalScore = clampAndRound(RATING_WEIGHT * rawRatingScore + GENRE_WEIGHT * rawGenreScore);
        }

        Integer ratingScore = rawRatingScore == null ? null : clampAndRound(rawRatingScore);
        Integer genreScore = rawGenreScore == null ? null : clampAndRound(rawGenreScore);

        return new ScoreSummary(
                sharedPairs,
                sharedCount,
                finalScore,
                ratingScore,
                genreScore,
                myStorySum, theirStorySum, storyDiffSum,
                myActingSum, theirActingSum, actingDiffSum,
                myVisualsSum, theirVisualsSum, visualsDiffSum,
                myMusicSum, theirMusicSum, musicDiffSum,
                myRewatchSum, theirRewatchSum, rewatchDiffSum
        );
    }

    private List<CategoryComparison> buildCategories(ScoreSummary summary) {
        if (summary.sharedCount == 0) {
            return List.of();
        }
        double n = summary.sharedCount;
        return List.of(
                buildCategory("Story", summary.myStorySum / n, summary.theirStorySum / n, summary.storyDiffSum / n),
                buildCategory("Acting", summary.myActingSum / n, summary.theirActingSum / n, summary.actingDiffSum / n),
                buildCategory("Visuals", summary.myVisualsSum / n, summary.theirVisualsSum / n, summary.visualsDiffSum / n),
                buildCategory("Music", summary.myMusicSum / n, summary.theirMusicSum / n, summary.musicDiffSum / n),
                buildCategory("Rewatch Value", summary.myRewatchSum / n, summary.theirRewatchSum / n, summary.rewatchDiffSum / n)
        );
    }

    private CategoryComparison buildCategory(String label, double myAverage, double theirAverage, double avgDiff) {
        int matchPercent = clampAndRound(100.0 * (1.0 - (avgDiff / MAX_CATEGORY_DIFF)));
        return new CategoryComparison(label, myAverage, theirAverage, matchPercent);
    }

    private List<SharedTitle> buildBothLoved(List<SharedPair> sharedPairs) {
        List<SharedPair> matches = new ArrayList<>();
        for (SharedPair pair : sharedPairs) {
            if (pair.mine.getOverallPoints() >= BOTH_LOVED_THRESHOLD_POINTS
                    && pair.theirs.getOverallPoints() >= BOTH_LOVED_THRESHOLD_POINTS) {
                matches.add(pair);
            }
        }
        matches.sort(Comparator
                .comparingInt((SharedPair p) -> p.mine.getOverallPoints() + p.theirs.getOverallPoints())
                .reversed()
                .thenComparing(p -> safeLower(p.mine.getTitle()))
                .thenComparingLong(p -> p.mine.getMediaId()));

        List<SharedTitle> results = new ArrayList<>(Math.min(matches.size(), MAX_SHARED_TITLE_HIGHLIGHTS));
        for (int i = 0; i < matches.size() && i < MAX_SHARED_TITLE_HIGHLIGHTS; i++) {
            results.add(toSharedTitle(matches.get(i)));
        }
        return results;
    }

    private List<SharedTitle> buildDisagreements(List<SharedPair> sharedPairs) {
        List<SharedPair> matches = new ArrayList<>();
        for (SharedPair pair : sharedPairs) {
            int gapPoints = Math.abs(pair.mine.getOverallPoints() - pair.theirs.getOverallPoints());
            if (gapPoints >= DISAGREEMENT_GAP_THRESHOLD_POINTS) {
                matches.add(pair);
            }
        }
        matches.sort(Comparator
                .comparingInt((SharedPair p) -> Math.abs(p.mine.getOverallPoints() - p.theirs.getOverallPoints()))
                .reversed()
                .thenComparing(p -> safeLower(p.mine.getTitle()))
                .thenComparingLong(p -> p.mine.getMediaId()));

        List<SharedTitle> results = new ArrayList<>(Math.min(matches.size(), MAX_SHARED_TITLE_HIGHLIGHTS));
        for (int i = 0; i < matches.size() && i < MAX_SHARED_TITLE_HIGHLIGHTS; i++) {
            results.add(toSharedTitle(matches.get(i)));
        }
        return results;
    }

    private SharedTitle toSharedTitle(SharedPair pair) {
        RatingRow mine = pair.mine;
        RatingRow theirs = pair.theirs;
        Integer releaseYear = mine.getReleaseYear() != null ? mine.getReleaseYear() : theirs.getReleaseYear();
        String posterPath = (mine.getPosterPath() != null && !mine.getPosterPath().isBlank())
                ? mine.getPosterPath()
                : theirs.getPosterPath();
        double gap = Math.abs(mine.getOverallPoints() - theirs.getOverallPoints()) / 100.0;
        return new SharedTitle(
                mine.getMediaId(),
                mine.getTitle(),
                mine.getMediaType(),
                releaseYear,
                posterPath,
                mine.getOverallScore(),
                theirs.getOverallScore(),
                gap
        );
    }

    private Map<Long, Map<Long, RatingRow>> indexRatingsByUser(List<RatingRow> ratings) {
        if (ratings == null || ratings.isEmpty()) {
            return Map.of();
        }
        Map<Long, Map<Long, RatingRow>> byUser = new HashMap<>();
        for (RatingRow row : ratings) {
            if (row == null) {
                continue;
            }
            byUser.computeIfAbsent(row.getUserId(), ignored -> new HashMap<>())
                    .putIfAbsent(row.getMediaId(), row);
        }
        return byUser;
    }

    private GenreProfile buildGenreProfile(Map<Long, RatingRow> userRatings) {
        Map<String, Integer> counts = new HashMap<>();
        Map<String, String> displayNames = new LinkedHashMap<>();

        for (RatingRow row : userRatings.values()) {
            if (row.getOverallPoints() < LIKED_GENRE_THRESHOLD_POINTS) {
                continue;
            }
            String rawGenre = row.getGenre();
            if (rawGenre == null || rawGenre.isBlank()) {
                continue;
            }
            String[] tokens = rawGenre.split(",");
            for (String token : tokens) {
                String trimmed = token.trim();
                if (trimmed.isEmpty()) {
                    continue;
                }
                String key = trimmed.toLowerCase(Locale.ROOT);
                counts.merge(key, 1, Integer::sum);
                displayNames.putIfAbsent(key, trimmed);
            }
        }
        return new GenreProfile(counts, displayNames);
    }

    private Double computeGenreCosineScore(Map<String, Integer> myCounts, Map<String, Integer> theirCounts) {
        if (myCounts.isEmpty() || theirCounts.isEmpty()) {
            return null;
        }
        double dot = 0.0;
        double myNormSq = 0.0;
        double theirNormSq = 0.0;

        for (Map.Entry<String, Integer> entry : myCounts.entrySet()) {
            int myCount = entry.getValue();
            myNormSq += (double) myCount * myCount;
            Integer theirCount = theirCounts.get(entry.getKey());
            if (theirCount != null) {
                dot += (double) myCount * theirCount;
            }
        }
        for (int theirCount : theirCounts.values()) {
            theirNormSq += (double) theirCount * theirCount;
        }
        if (myNormSq == 0.0 || theirNormSq == 0.0) {
            return null;
        }
        double cosine = dot / (Math.sqrt(myNormSq) * Math.sqrt(theirNormSq));
        return 100.0 * cosine;
    }

    private List<String> findTopSharedGenres(GenreProfile myProfile, GenreProfile theirProfile) {
        if (myProfile.counts.isEmpty() || theirProfile.counts.isEmpty()) {
            return List.of();
        }
        List<SharedGenreEntry> shared = new ArrayList<>();
        for (Map.Entry<String, Integer> entry : myProfile.counts.entrySet()) {
            String key = entry.getKey();
            Integer theirCount = theirProfile.counts.get(key);
            if (theirCount == null) {
                continue;
            }
            int minCount = Math.min(entry.getValue(), theirCount);
            String label = myProfile.displayNames.getOrDefault(key, theirProfile.displayNames.getOrDefault(key, key));
            shared.add(new SharedGenreEntry(label, minCount));
        }
        shared.sort(Comparator
                .comparingInt((SharedGenreEntry g) -> g.minCount)
                .reversed()
                .thenComparing(g -> safeLower(g.label)));

        List<String> results = new ArrayList<>(Math.min(shared.size(), MAX_SHARED_GENRES));
        for (int i = 0; i < shared.size() && i < MAX_SHARED_GENRES; i++) {
            results.add(shared.get(i).label);
        }
        return results;
    }

    private static int clampAndRound(double value) {
        long rounded = Math.round(value);
        if (rounded < 0L) {
            return 0;
        }
        if (rounded > 100L) {
            return 100;
        }
        return (int) rounded;
    }

    private static String safeLower(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT);
    }

    private static final class SharedPair {
        private final RatingRow mine;
        private final RatingRow theirs;

        private SharedPair(RatingRow mine, RatingRow theirs) {
            this.mine = mine;
            this.theirs = theirs;
        }
    }

    private static final class GenreProfile {
        private final Map<String, Integer> counts;
        private final Map<String, String> displayNames;

        private GenreProfile(Map<String, Integer> counts, Map<String, String> displayNames) {
            this.counts = counts;
            this.displayNames = displayNames;
        }
    }

    private static final class SharedGenreEntry {
        private final String label;
        private final int minCount;

        private SharedGenreEntry(String label, int minCount) {
            this.label = label;
            this.minCount = minCount;
        }
    }

    private static final class ScoreSummary {
        private final List<SharedPair> sharedPairs;
        private final int sharedCount;
        private final Integer score;
        private final Integer ratingScore;
        private final Integer genreScore;
        private final long myStorySum;
        private final long theirStorySum;
        private final long storyDiffSum;
        private final long myActingSum;
        private final long theirActingSum;
        private final long actingDiffSum;
        private final long myVisualsSum;
        private final long theirVisualsSum;
        private final long visualsDiffSum;
        private final long myMusicSum;
        private final long theirMusicSum;
        private final long musicDiffSum;
        private final long myRewatchSum;
        private final long theirRewatchSum;
        private final long rewatchDiffSum;

        private ScoreSummary(List<SharedPair> sharedPairs,
                             int sharedCount,
                             Integer score,
                             Integer ratingScore,
                             Integer genreScore,
                             long myStorySum,
                             long theirStorySum,
                             long storyDiffSum,
                             long myActingSum,
                             long theirActingSum,
                             long actingDiffSum,
                             long myVisualsSum,
                             long theirVisualsSum,
                             long visualsDiffSum,
                             long myMusicSum,
                             long theirMusicSum,
                             long musicDiffSum,
                             long myRewatchSum,
                             long theirRewatchSum,
                             long rewatchDiffSum) {
            this.sharedPairs = sharedPairs;
            this.sharedCount = sharedCount;
            this.score = score;
            this.ratingScore = ratingScore;
            this.genreScore = genreScore;
            this.myStorySum = myStorySum;
            this.theirStorySum = theirStorySum;
            this.storyDiffSum = storyDiffSum;
            this.myActingSum = myActingSum;
            this.theirActingSum = theirActingSum;
            this.actingDiffSum = actingDiffSum;
            this.myVisualsSum = myVisualsSum;
            this.theirVisualsSum = theirVisualsSum;
            this.visualsDiffSum = visualsDiffSum;
            this.myMusicSum = myMusicSum;
            this.theirMusicSum = theirMusicSum;
            this.musicDiffSum = musicDiffSum;
            this.myRewatchSum = myRewatchSum;
            this.theirRewatchSum = theirRewatchSum;
            this.rewatchDiffSum = rewatchDiffSum;
        }
    }
}
