package com.cinecircle.model;

import java.time.LocalDate;

public class MediaItem {
    private Long id;
    private String tmdbId;
    private String title;
    private String mediaType;
    private String genre;
    private String country;
    private Integer releaseYear;
    private int runtimeMinutes;
    private String vibeTags;
    private String posterPath;
    private String overview;
    private boolean familySafe;
    private String originalLanguage;
    private String director;
    private LocalDate releaseDate;
    private LocalDate lastAirDate;
    private String topCharacters;
    private Double tmdbRating;
    private Integer tmdbVoteCount;
    private Double popularity;
    private String topCast;
    private String certification;
    private String keywords;
    private String backdropPath;
    private String tagline;
    private String trailerKey;
    private String collectionName;
    private String seriesStatus;
    private Integer seasonCount;
    private Integer episodeCount;
    private String spoilerAlertMode;
    private LocalDate spoilerAlertUntil;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getTmdbId() { return tmdbId; }
    public void setTmdbId(String tmdbId) { this.tmdbId = tmdbId; }

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }

    public String getMediaType() { return mediaType; }
    public void setMediaType(String mediaType) { this.mediaType = mediaType; }

    public String getGenre() { return genre; }
    public void setGenre(String genre) { this.genre = genre; }

    public String getCountry() { return country; }
    public void setCountry(String country) { this.country = country; }

    public Integer getReleaseYear() { return releaseYear; }
    public void setReleaseYear(Integer releaseYear) { this.releaseYear = releaseYear; }

    public int getRuntimeMinutes() { return runtimeMinutes; }
    public void setRuntimeMinutes(int runtimeMinutes) { this.runtimeMinutes = runtimeMinutes; }

    public String getVibeTags() { return vibeTags; }
    public void setVibeTags(String vibeTags) { this.vibeTags = vibeTags; }

    public String getPosterPath() { return posterPath; }
    public void setPosterPath(String posterPath) { this.posterPath = posterPath; }

    public String getOverview() { return overview; }
    public void setOverview(String overview) { this.overview = overview; }

    public boolean isFamilySafe() { return familySafe; }
    public void setFamilySafe(boolean familySafe) { this.familySafe = familySafe; }

    public String getOriginalLanguage() { return originalLanguage; }
    public void setOriginalLanguage(String originalLanguage) { this.originalLanguage = originalLanguage; }

    public String getDirector() { return director; }
    public void setDirector(String director) { this.director = director; }

    public LocalDate getReleaseDate() { return releaseDate; }
    public void setReleaseDate(LocalDate releaseDate) { this.releaseDate = releaseDate; }

    public LocalDate getLastAirDate() { return lastAirDate; }
    public void setLastAirDate(LocalDate lastAirDate) { this.lastAirDate = lastAirDate; }

    public String getTopCharacters() { return topCharacters; }
    public void setTopCharacters(String topCharacters) { this.topCharacters = topCharacters; }

    public Double getTmdbRating() { return tmdbRating; }
    public void setTmdbRating(Double tmdbRating) { this.tmdbRating = tmdbRating; }

    public Integer getTmdbVoteCount() { return tmdbVoteCount; }
    public void setTmdbVoteCount(Integer tmdbVoteCount) { this.tmdbVoteCount = tmdbVoteCount; }

    public Double getPopularity() { return popularity; }
    public void setPopularity(Double popularity) { this.popularity = popularity; }

    public String getTopCast() { return topCast; }
    public void setTopCast(String topCast) { this.topCast = topCast; }

    public String getCertification() { return certification; }
    public void setCertification(String certification) { this.certification = certification; }

    public String getKeywords() { return keywords; }
    public void setKeywords(String keywords) { this.keywords = keywords; }

    public String getBackdropPath() { return backdropPath; }
    public void setBackdropPath(String backdropPath) { this.backdropPath = backdropPath; }

    public String getTagline() { return tagline; }
    public void setTagline(String tagline) { this.tagline = tagline; }

    public String getTrailerKey() { return trailerKey; }
    public void setTrailerKey(String trailerKey) { this.trailerKey = trailerKey; }

    public String getCollectionName() { return collectionName; }
    public void setCollectionName(String collectionName) { this.collectionName = collectionName; }

    public String getSeriesStatus() { return seriesStatus; }
    public void setSeriesStatus(String seriesStatus) { this.seriesStatus = seriesStatus; }

    public Integer getSeasonCount() { return seasonCount; }
    public void setSeasonCount(Integer seasonCount) { this.seasonCount = seasonCount; }

    public Integer getEpisodeCount() { return episodeCount; }
    public void setEpisodeCount(Integer episodeCount) { this.episodeCount = episodeCount; }

    public String getSpoilerAlertMode() { return spoilerAlertMode; }
    public void setSpoilerAlertMode(String spoilerAlertMode) { this.spoilerAlertMode = spoilerAlertMode; }

    public LocalDate getSpoilerAlertUntil() { return spoilerAlertUntil; }
    public void setSpoilerAlertUntil(LocalDate spoilerAlertUntil) { this.spoilerAlertUntil = spoilerAlertUntil; }
}
