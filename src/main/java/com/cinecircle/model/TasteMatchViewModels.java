package com.cinecircle.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class TasteMatchViewModels {

    private TasteMatchViewModels() {
    }

    public static class Member {
        private final long id;
        private final String name;

        public Member(long id, String name) {
            this.id = id;
            this.name = name;
        }

        public long getId() {
            return id;
        }

        public String getName() {
            return name;
        }
    }

    public static class RatingRow {
        private final long userId;
        private final long mediaId;
        private final String title;
        private final String mediaType;
        private final Integer releaseYear;
        private final String posterPath;
        private final String genre;
        private final int storyScore;
        private final int actingScore;
        private final int visualsScore;
        private final int musicScore;
        private final int rewatchScore;

        public RatingRow(long userId,
                         long mediaId,
                         String title,
                         String mediaType,
                         Integer releaseYear,
                         String posterPath,
                         String genre,
                         int storyScore,
                         int actingScore,
                         int visualsScore,
                         int musicScore,
                         int rewatchScore) {
            this.userId = userId;
            this.mediaId = mediaId;
            this.title = title;
            this.mediaType = mediaType;
            this.releaseYear = releaseYear;
            this.posterPath = posterPath;
            this.genre = genre;
            this.storyScore = storyScore;
            this.actingScore = actingScore;
            this.visualsScore = visualsScore;
            this.musicScore = musicScore;
            this.rewatchScore = rewatchScore;
        }

        public long getUserId() {
            return userId;
        }

        public long getMediaId() {
            return mediaId;
        }

        public String getTitle() {
            return title;
        }

        public String getMediaType() {
            return mediaType;
        }

        public Integer getReleaseYear() {
            return releaseYear;
        }

        public String getPosterPath() {
            return posterPath;
        }

        public String getGenre() {
            return genre;
        }

        public int getStoryScore() {
            return storyScore;
        }

        public int getActingScore() {
            return actingScore;
        }

        public int getVisualsScore() {
            return visualsScore;
        }

        public int getMusicScore() {
            return musicScore;
        }

        public int getRewatchScore() {
            return rewatchScore;
        }

        public int getOverallPoints() {
            return 30 * storyScore
                    + 20 * actingScore
                    + 20 * visualsScore
                    + 15 * musicScore
                    + 15 * rewatchScore;
        }

        public double getOverallScore() {
            return getOverallPoints() / 100.0;
        }
    }

    public static class MemberMatch {
        private final Member member;
        private final Integer score;
        private final int sharedCount;

        public MemberMatch(Member member, Integer score, int sharedCount) {
            this.member = member;
            this.score = score;
            this.sharedCount = sharedCount;
        }

        public Member getMember() {
            return member;
        }

        public Integer getScore() {
            return score;
        }

        public int getSharedCount() {
            return sharedCount;
        }
    }

    public static class SharedTitle {
        private final long mediaId;
        private final String title;
        private final String mediaType;
        private final Integer releaseYear;
        private final String posterPath;
        private final double myScore;
        private final double theirScore;
        private final double gap;

        public SharedTitle(long mediaId,
                           String title,
                           String mediaType,
                           Integer releaseYear,
                           String posterPath,
                           double myScore,
                           double theirScore,
                           double gap) {
            this.mediaId = mediaId;
            this.title = title;
            this.mediaType = mediaType;
            this.releaseYear = releaseYear;
            this.posterPath = posterPath;
            this.myScore = myScore;
            this.theirScore = theirScore;
            this.gap = gap;
        }

        public long getMediaId() {
            return mediaId;
        }

        public String getTitle() {
            return title;
        }

        public String getMediaType() {
            return mediaType;
        }

        public Integer getReleaseYear() {
            return releaseYear;
        }

        public String getPosterPath() {
            return posterPath;
        }

        public double getMyScore() {
            return myScore;
        }

        public double getTheirScore() {
            return theirScore;
        }

        public double getGap() {
            return gap;
        }
    }

    public static class CategoryComparison {
        private final String label;
        private final double myAverage;
        private final double theirAverage;
        private final int matchPercent;

        public CategoryComparison(String label, double myAverage, double theirAverage, int matchPercent) {
            this.label = label;
            this.myAverage = myAverage;
            this.theirAverage = theirAverage;
            this.matchPercent = matchPercent;
        }

        public String getLabel() {
            return label;
        }

        public double getMyAverage() {
            return myAverage;
        }

        public double getTheirAverage() {
            return theirAverage;
        }

        public int getMatchPercent() {
            return matchPercent;
        }
    }

    public static class Comparison {
        private final Member friend;
        private final Integer score;
        private final Integer ratingScore;
        private final Integer genreScore;
        private final int sharedCount;
        private final boolean lowConfidence;
        private final List<String> sharedGenres;
        private final List<CategoryComparison> categories;
        private final List<SharedTitle> bothLoved;
        private final List<SharedTitle> disagreements;

        public Comparison(Member friend,
                          Integer score,
                          Integer ratingScore,
                          Integer genreScore,
                          int sharedCount,
                          boolean lowConfidence,
                          List<String> sharedGenres,
                          List<CategoryComparison> categories,
                          List<SharedTitle> bothLoved,
                          List<SharedTitle> disagreements) {
            this.friend = friend;
            this.score = score;
            this.ratingScore = ratingScore;
            this.genreScore = genreScore;
            this.sharedCount = sharedCount;
            this.lowConfidence = lowConfidence;
            this.sharedGenres = copyList(sharedGenres);
            this.categories = copyList(categories);
            this.bothLoved = copyList(bothLoved);
            this.disagreements = copyList(disagreements);
        }

        public Member getFriend() {
            return friend;
        }

        public Integer getScore() {
            return score;
        }

        public Integer getRatingScore() {
            return ratingScore;
        }

        public Integer getGenreScore() {
            return genreScore;
        }

        public int getSharedCount() {
            return sharedCount;
        }

        public boolean isLowConfidence() {
            return lowConfidence;
        }

        public List<String> getSharedGenres() {
            return sharedGenres;
        }

        public List<CategoryComparison> getCategories() {
            return categories;
        }

        public List<SharedTitle> getBothLoved() {
            return bothLoved;
        }

        public List<SharedTitle> getDisagreements() {
            return disagreements;
        }

        private static <T> List<T> copyList(List<T> source) {
            if (source == null || source.isEmpty()) {
                return List.of();
            }
            return Collections.unmodifiableList(new ArrayList<>(source));
        }
    }
}
