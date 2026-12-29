package com.cinecircle.repository;

import com.cinecircle.model.MediaItem;
import com.cinecircle.service.TmdbService.ProviderListing;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

@Repository
public class TmdbCatalogRepository {

    public record ExistingMediaRef(long mediaId, String tmdbId, String mediaType) {}

    public record CachedTmdbMedia(long mediaId, String tmdbId, String title, String mediaType) {}

    public record EnrichedMediaPatch(
            long mediaId,
            String genre,
            String country,
            String originalLanguage,
            String director,
            String posterPath,
            LocalDate releaseDate,
            LocalDate lastAirDate,
            String topCharacters,
            Double tmdbRating,
            Integer tmdbVoteCount,
            Double popularity,
            String topCast,
            String certification,
            String keywords,
            String backdropPath,
            String tagline,
            String trailerKey,
            String collectionName,
            String seriesStatus,
            Integer seasonCount,
            Integer episodeCount,
            Boolean familySafe
    ) {
        public EnrichedMediaPatch(long mediaId, String genre, String country,
                                  String originalLanguage, String director, String posterPath) {
            this(mediaId, genre, country, originalLanguage, director, posterPath,
                    null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null);
        }

        public EnrichedMediaPatch(long mediaId, String genre, String country,
                                  String originalLanguage, String director, String posterPath,
                                  LocalDate releaseDate, LocalDate lastAirDate, String topCharacters,
                                  Double tmdbRating, Integer tmdbVoteCount, Double popularity,
                                  String topCast, String certification, String keywords,
                                  String backdropPath, String tagline, String trailerKey,
                                  String collectionName, String seriesStatus,
                                  Integer seasonCount, Integer episodeCount) {
            this(mediaId, genre, country, originalLanguage, director, posterPath,
                    releaseDate, lastAirDate, topCharacters, tmdbRating, tmdbVoteCount, popularity,
                    topCast, certification, keywords, backdropPath, tagline, trailerKey,
                    collectionName, seriesStatus, seasonCount, episodeCount, null);
        }
    }

    public record AvailabilityRow(
            long mediaId,
            String platformName,
            String accessType,
            BigDecimal price
    ) {}

    public record BatchAvailabilityOutcome(int rowsInserted) {}

    private static final ResultSetExtractor<Map<String, ExistingMediaRef>> EXISTING_REF_EXTRACTOR = rs -> {
        Map<String, ExistingMediaRef> refs = new LinkedHashMap<>();
        while (rs.next()) {
            String tmdbId = rs.getString("tmdb_id");
            if (tmdbId != null && !tmdbId.isBlank()) {
                refs.put(tmdbId, new ExistingMediaRef(
                        rs.getLong("id"),
                        tmdbId,
                        rs.getString("media_type")
                ));
            }
        }
        return refs;
    };

    private static final ResultSetExtractor<Map<String, Long>> INSERTED_ID_BY_TMDB_EXTRACTOR = rs -> {
        Map<String, Long> inserted = new LinkedHashMap<>();
        while (rs.next()) {
            String tmdbId = rs.getString("tmdb_id");
            if (tmdbId != null && !tmdbId.isBlank()) {
                inserted.put(tmdbId, rs.getLong("id"));
            }
        }
        return inserted;
    };

    private final JdbcTemplate jdbcTemplate;

    public TmdbCatalogRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    private final RowMapper<MediaItem> mediaRowMapper = (rs, rowNum) -> {
        MediaItem m = new MediaItem();
        m.setId(rs.getLong("id"));
        m.setTmdbId(rs.getString("tmdb_id"));
        m.setTitle(rs.getString("title"));
        m.setMediaType(rs.getString("media_type"));
        m.setGenre(rs.getString("genre"));
        m.setCountry(rs.getString("country"));
        m.setReleaseYear((Integer) rs.getObject("release_year"));
        m.setRuntimeMinutes(rs.getInt("runtime_minutes"));
        m.setVibeTags(rs.getString("vibe_tags"));
        m.setPosterPath(rs.getString("poster_path"));
        m.setOverview(rs.getString("overview"));
        m.setFamilySafe(rs.getBoolean("is_family_safe"));
        m.setOriginalLanguage(rs.getString("original_language"));
        m.setDirector(rs.getString("director"));
        Date relDate = rs.getDate("release_date");
        if (relDate != null) m.setReleaseDate(relDate.toLocalDate());
        Date lastAir = rs.getDate("last_air_date");
        if (lastAir != null) m.setLastAirDate(lastAir.toLocalDate());
        m.setTopCharacters(rs.getString("top_characters"));
        m.setTmdbRating(rs.getObject("tmdb_rating") != null ? rs.getDouble("tmdb_rating") : null);
        m.setTmdbVoteCount((Integer) rs.getObject("tmdb_vote_count"));
        m.setPopularity(rs.getObject("popularity") != null ? rs.getDouble("popularity") : null);
        m.setTopCast(rs.getString("top_cast"));
        m.setCertification(rs.getString("certification"));
        m.setKeywords(rs.getString("keywords"));
        m.setBackdropPath(rs.getString("backdrop_path"));
        m.setTagline(rs.getString("tagline"));
        m.setTrailerKey(rs.getString("trailer_key"));
        m.setCollectionName(rs.getString("collection_name"));
        m.setSeriesStatus(rs.getString("series_status"));
        m.setSeasonCount((Integer) rs.getObject("season_count"));
        m.setEpisodeCount((Integer) rs.getObject("episode_count"));
        m.setSpoilerAlertMode(rs.getString("spoiler_alert_mode"));
        Date alertUntil = rs.getDate("spoiler_alert_until");
        if (alertUntil != null) m.setSpoilerAlertUntil(alertUntil.toLocalDate());
        return m;
    };

    public boolean insertIfNotExists(MediaItem item) {
        if (item == null || item.getTitle() == null || item.getTitle().isBlank()) {
            return false;
        }
        String sql = "INSERT INTO media_items (tmdb_id, title, media_type, genre, country, release_year, "
                + "runtime_minutes, vibe_tags, poster_path, overview, is_family_safe, original_language, director, "
                + "release_date, last_air_date, top_characters, tmdb_rating, tmdb_vote_count, popularity, "
                + "top_cast, certification, keywords, backdrop_path, tagline, trailer_key, collection_name, "
                + "series_status, season_count, episode_count) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) "
                + "ON CONFLICT (tmdb_id) DO NOTHING";
        int rowsAffected = jdbcTemplate.update(
                sql,
                truncate(item.getTmdbId(), 50),
                truncate(item.getTitle(), 200),
                truncate(item.getMediaType(), 20),
                truncate(item.getGenre(), 100),
                truncate(item.getCountry(), 80),
                item.getReleaseYear(),
                item.getRuntimeMinutes(),
                truncate(item.getVibeTags(), 255),
                truncate(item.getPosterPath(), 255),
                item.getOverview(),
                item.isFamilySafe(),
                truncate(item.getOriginalLanguage(), 16),
                truncate(item.getDirector(), 150),
                toSqlDate(item.getReleaseDate()),
                toSqlDate(item.getLastAirDate()),
                truncate(item.getTopCharacters(), 300),
                item.getTmdbRating(),
                item.getTmdbVoteCount(),
                item.getPopularity(),
                truncate(item.getTopCast(), 255),
                truncate(item.getCertification(), 20),
                truncate(item.getKeywords(), 255),
                truncate(item.getBackdropPath(), 255),
                truncate(item.getTagline(), 255),
                truncate(item.getTrailerKey(), 32),
                truncate(item.getCollectionName(), 150),
                truncate(item.getSeriesStatus(), 30),
                item.getSeasonCount(),
                item.getEpisodeCount());
        return rowsAffected > 0;
    }

    public Optional<MediaItem> findByTmdbId(String tmdbId) {
        if (tmdbId == null || tmdbId.isBlank()) {
            return Optional.empty();
        }
        List<MediaItem> list = jdbcTemplate.query(
                "SELECT * FROM media_items WHERE tmdb_id = ?",
                mediaRowMapper,
                tmdbId.trim());
        return list.stream().findFirst();
    }

    /**
     * Returns the subset of {@code tmdbIds} already stored in {@code media_items} using a single query.
     */
    public Set<String> findExistingTmdbIds(Collection<String> tmdbIds) {
        if (tmdbIds == null || tmdbIds.isEmpty()) {
            return Collections.emptySet();
        }
        Set<String> cleanIds = new LinkedHashSet<>();
        for (String id : tmdbIds) {
            if (id != null && !id.isBlank()) {
                cleanIds.add(id.trim());
            }
        }
        if (cleanIds.isEmpty()) {
            return Collections.emptySet();
        }

        String[] idArray = cleanIds.toArray(new String[0]);
        List<String> existing = jdbcTemplate.query(
                "SELECT tmdb_id FROM media_items WHERE tmdb_id = ANY(?)",
                ps -> ps.setArray(1, ps.getConnection().createArrayOf("varchar", idArray)),
                (rs, rowNum) -> rs.getString("tmdb_id"));
        return new HashSet<>(existing);
    }

    /**
     * Inserts a single {@link MediaItem} idempotently and returns its generated {@code media_items.id}
     * if inserted (or empty on conflict / invalid input).
     */
    public Optional<Long> insertReturningId(MediaItem item) {
        if (item == null || item.getTmdbId() == null || item.getTmdbId().isBlank()
                || item.getTitle() == null || item.getTitle().isBlank()) {
            return Optional.empty();
        }
        String sql = "INSERT INTO media_items (tmdb_id, title, media_type, genre, country, release_year, "
                + "runtime_minutes, vibe_tags, poster_path, overview, is_family_safe, original_language, director, "
                + "release_date, last_air_date, top_characters, tmdb_rating, tmdb_vote_count, popularity, "
                + "top_cast, certification, keywords, backdrop_path, tagline, trailer_key, collection_name, "
                + "series_status, season_count, episode_count) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) "
                + "ON CONFLICT (tmdb_id) DO NOTHING "
                + "RETURNING id";
        List<Long> ids = jdbcTemplate.query(
                sql,
                (rs, rowNum) -> rs.getLong("id"),
                truncate(item.getTmdbId(), 50),
                truncate(item.getTitle(), 200),
                truncate(item.getMediaType(), 20),
                truncate(item.getGenre(), 100),
                truncate(item.getCountry(), 80),
                item.getReleaseYear(),
                item.getRuntimeMinutes(),
                truncate(item.getVibeTags(), 255),
                truncate(item.getPosterPath(), 255),
                item.getOverview(),
                item.isFamilySafe(),
                truncate(item.getOriginalLanguage(), 16),
                truncate(item.getDirector(), 150),
                toSqlDate(item.getReleaseDate()),
                toSqlDate(item.getLastAirDate()),
                truncate(item.getTopCharacters(), 300),
                item.getTmdbRating(),
                item.getTmdbVoteCount(),
                item.getPopularity(),
                truncate(item.getTopCast(), 255),
                truncate(item.getCertification(), 20),
                truncate(item.getKeywords(), 255),
                truncate(item.getBackdropPath(), 255),
                truncate(item.getTagline(), 255),
                truncate(item.getTrailerKey(), 32),
                truncate(item.getCollectionName(), 150),
                truncate(item.getSeriesStatus(), 30),
                item.getSeasonCount(),
                item.getEpisodeCount());
        return ids.stream().findFirst();
    }

    /**
     * Batch-looks up local {@code media_items} references keyed by exact {@code tmdb_id} in one query.
     */
    public Map<String, ExistingMediaRef> findExistingMediaRefsByTmdbIds(Collection<String> tmdbIds) {
        if (tmdbIds == null || tmdbIds.isEmpty()) {
            return Collections.emptyMap();
        }
        Set<String> cleanIds = new LinkedHashSet<>();
        for (String id : tmdbIds) {
            if (id != null && !id.isBlank()) {
                cleanIds.add(id.trim());
            }
        }
        if (cleanIds.isEmpty()) {
            return Collections.emptyMap();
        }
        String[] idArray = cleanIds.toArray(new String[0]);
        Map<String, ExistingMediaRef> result = jdbcTemplate.query(
                "SELECT id, tmdb_id, media_type FROM media_items WHERE tmdb_id = ANY(?)",
                ps -> ps.setArray(1, ps.getConnection().createArrayOf("varchar", idArray)),
                EXISTING_REF_EXTRACTOR);
        return result != null ? result : Collections.emptyMap();
    }

    /**
     * Loads all existing {@code (tmdb_id -> media_type)} pairs so bulk curation can avoid duplicate fetches
     * and resolve Movie/TV ID collisions in one query.
     */
    public Map<String, String> findAllExistingTmdbTypes() {
        Map<String, String> types = new HashMap<>();
        jdbcTemplate.query(
                "SELECT tmdb_id, media_type FROM media_items WHERE tmdb_id IS NOT NULL AND TRIM(tmdb_id) <> ''",
                rs -> {
                    String tmdbId = rs.getString("tmdb_id");
                    if (tmdbId != null && !tmdbId.isBlank()) {
                        types.put(tmdbId.trim(), rs.getString("media_type"));
                    }
                });
        return types;
    }

    /**
     * Returns all locally cached titles having a non-blank {@code tmdb_id} for live Watch Provider syncing.
     */
    public List<CachedTmdbMedia> findAllMediaWithTmdbId() {
        return jdbcTemplate.query(
                "SELECT id, tmdb_id, title, media_type FROM media_items "
                        + "WHERE tmdb_id IS NOT NULL AND TRIM(tmdb_id) <> '' ORDER BY id",
                (rs, rowNum) -> new CachedTmdbMedia(
                        rs.getLong("id"),
                        rs.getString("tmdb_id").trim(),
                        rs.getString("title"),
                        rs.getString("media_type")));
    }

    public int countTotalMediaItems() {
        Integer count = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM media_items", Integer.class);
        return count != null ? count : 0;
    }

    public int countMediaWithAvailability() {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(DISTINCT media_id) FROM streaming_availability",
                Integer.class);
        return count != null ? count : 0;
    }

    /**
     * Inserts curated TMDB titles in a single PostgreSQL {@code UNNEST} round-trip and returns
     * newly inserted {@code (tmdb_id -> generated id)} mappings.
     */
    public Map<String, Long> batchInsertMediaItems(List<MediaItem> items) {
        if (items == null || items.isEmpty()) {
            return Collections.emptyMap();
        }
        List<MediaItem> valid = new ArrayList<>(items.size());
        Set<String> seenTmdbIds = new HashSet<>();
        for (MediaItem item : items) {
            if (item == null || item.getTmdbId() == null || item.getTmdbId().isBlank()
                    || item.getTitle() == null || item.getTitle().isBlank()) {
                continue;
            }
            String key = truncate(item.getTmdbId().trim(), 50);
            if (seenTmdbIds.add(key)) {
                valid.add(item);
            }
        }
        if (valid.isEmpty()) {
            return Collections.emptyMap();
        }

        int n = valid.size();
        String[] tmdbIds = new String[n];
        String[] titles = new String[n];
        String[] mediaTypes = new String[n];
        String[] genres = new String[n];
        String[] countries = new String[n];
        Integer[] releaseYears = new Integer[n];
        Integer[] runtimeMinutes = new Integer[n];
        String[] vibeTags = new String[n];
        String[] posterPaths = new String[n];
        String[] overviews = new String[n];
        Boolean[] familySafe = new Boolean[n];
        String[] originalLanguages = new String[n];
        String[] directors = new String[n];
        Date[] releaseDates = new Date[n];
        Date[] lastAirDates = new Date[n];
        String[] topCharacters = new String[n];
        Double[] tmdbRatings = new Double[n];
        Integer[] tmdbVoteCounts = new Integer[n];
        Double[] popularities = new Double[n];
        String[] topCasts = new String[n];
        String[] certifications = new String[n];
        String[] keywords = new String[n];
        String[] backdropPaths = new String[n];
        String[] taglines = new String[n];
        String[] trailerKeys = new String[n];
        String[] collectionNames = new String[n];
        String[] seriesStatuses = new String[n];
        Integer[] seasonCounts = new Integer[n];
        Integer[] episodeCounts = new Integer[n];

        for (int i = 0; i < n; i++) {
            MediaItem item = valid.get(i);
            tmdbIds[i] = truncate(item.getTmdbId().trim(), 50);
            titles[i] = truncate(item.getTitle(), 200);
            mediaTypes[i] = truncate(item.getMediaType(), 20);
            genres[i] = truncate(item.getGenre(), 100);
            countries[i] = truncate(item.getCountry(), 80);
            releaseYears[i] = item.getReleaseYear();
            runtimeMinutes[i] = item.getRuntimeMinutes();
            vibeTags[i] = truncate(item.getVibeTags(), 255);
            posterPaths[i] = truncate(item.getPosterPath(), 255);
            overviews[i] = item.getOverview();
            familySafe[i] = item.isFamilySafe();
            originalLanguages[i] = truncate(item.getOriginalLanguage(), 16);
            directors[i] = truncate(item.getDirector(), 150);
            releaseDates[i] = toSqlDate(item.getReleaseDate());
            lastAirDates[i] = toSqlDate(item.getLastAirDate());
            topCharacters[i] = truncate(item.getTopCharacters(), 300);
            tmdbRatings[i] = item.getTmdbRating();
            tmdbVoteCounts[i] = item.getTmdbVoteCount();
            popularities[i] = item.getPopularity();
            topCasts[i] = truncate(item.getTopCast(), 255);
            certifications[i] = truncate(item.getCertification(), 20);
            keywords[i] = truncate(item.getKeywords(), 255);
            backdropPaths[i] = truncate(item.getBackdropPath(), 255);
            taglines[i] = truncate(item.getTagline(), 255);
            trailerKeys[i] = truncate(item.getTrailerKey(), 32);
            collectionNames[i] = truncate(item.getCollectionName(), 150);
            seriesStatuses[i] = truncate(item.getSeriesStatus(), 30);
            seasonCounts[i] = item.getSeasonCount();
            episodeCounts[i] = item.getEpisodeCount();
        }

        String sql = "INSERT INTO media_items (tmdb_id, title, media_type, genre, country, release_year, "
                + "runtime_minutes, vibe_tags, poster_path, overview, is_family_safe, original_language, director, "
                + "release_date, last_air_date, top_characters, tmdb_rating, tmdb_vote_count, popularity, "
                + "top_cast, certification, keywords, backdrop_path, tagline, trailer_key, collection_name, "
                + "series_status, season_count, episode_count) "
                + "SELECT * FROM UNNEST("
                + "?::varchar[], ?::varchar[], ?::varchar[], ?::varchar[], ?::varchar[], ?::integer[], "
                + "?::integer[], ?::varchar[], ?::varchar[], ?::text[], ?::boolean[], ?::varchar[], ?::varchar[], "
                + "?::date[], ?::date[], ?::varchar[], ?::double precision[], ?::integer[], ?::double precision[], "
                + "?::varchar[], ?::varchar[], ?::varchar[], ?::varchar[], ?::varchar[], ?::varchar[], ?::varchar[], "
                + "?::varchar[], ?::integer[], ?::integer[]"
                + ") "
                + "ON CONFLICT (tmdb_id) DO NOTHING "
                + "RETURNING id, tmdb_id";

        Map<String, Long> inserted = jdbcTemplate.query(
                sql,
                ps -> {
                    var con = ps.getConnection();
                    ps.setArray(1, con.createArrayOf("varchar", tmdbIds));
                    ps.setArray(2, con.createArrayOf("varchar", titles));
                    ps.setArray(3, con.createArrayOf("varchar", mediaTypes));
                    ps.setArray(4, con.createArrayOf("varchar", genres));
                    ps.setArray(5, con.createArrayOf("varchar", countries));
                    ps.setArray(6, con.createArrayOf("integer", releaseYears));
                    ps.setArray(7, con.createArrayOf("integer", runtimeMinutes));
                    ps.setArray(8, con.createArrayOf("varchar", vibeTags));
                    ps.setArray(9, con.createArrayOf("varchar", posterPaths));
                    ps.setArray(10, con.createArrayOf("text", overviews));
                    ps.setArray(11, con.createArrayOf("boolean", familySafe));
                    ps.setArray(12, con.createArrayOf("varchar", originalLanguages));
                    ps.setArray(13, con.createArrayOf("varchar", directors));
                    ps.setArray(14, con.createArrayOf("date", releaseDates));
                    ps.setArray(15, con.createArrayOf("date", lastAirDates));
                    ps.setArray(16, con.createArrayOf("varchar", topCharacters));
                    ps.setArray(17, con.createArrayOf("float8", tmdbRatings));
                    ps.setArray(18, con.createArrayOf("integer", tmdbVoteCounts));
                    ps.setArray(19, con.createArrayOf("float8", popularities));
                    ps.setArray(20, con.createArrayOf("varchar", topCasts));
                    ps.setArray(21, con.createArrayOf("varchar", certifications));
                    ps.setArray(22, con.createArrayOf("varchar", keywords));
                    ps.setArray(23, con.createArrayOf("varchar", backdropPaths));
                    ps.setArray(24, con.createArrayOf("varchar", taglines));
                    ps.setArray(25, con.createArrayOf("varchar", trailerKeys));
                    ps.setArray(26, con.createArrayOf("varchar", collectionNames));
                    ps.setArray(27, con.createArrayOf("varchar", seriesStatuses));
                    ps.setArray(28, con.createArrayOf("integer", seasonCounts));
                    ps.setArray(29, con.createArrayOf("integer", episodeCounts));
                },
                INSERTED_ID_BY_TMDB_EXTRACTOR);
        return inserted != null ? inserted : Collections.emptyMap();
    }

    public List<CachedTmdbMedia> findMediaMissingEnrichedMetadata() {
        return jdbcTemplate.query(
                "SELECT id, tmdb_id, title, media_type FROM media_items "
                        + "WHERE tmdb_id IS NOT NULL AND TRIM(tmdb_id) <> '' "
                        + "  AND (tmdb_rating IS NULL "
                        + "       OR (release_date IS NULL AND release_year IS NULL) "
                        + "       OR original_language IS NULL OR TRIM(original_language) = '' "
                        + "       OR poster_path IS NULL OR TRIM(poster_path) = '') "
                        + "ORDER BY id",
                (rs, rowNum) -> new CachedTmdbMedia(
                        rs.getLong("id"),
                        rs.getString("tmdb_id").trim(),
                        rs.getString("title"),
                        rs.getString("media_type")));
    }

    public int batchUpdateEnrichedMetadata(List<EnrichedMediaPatch> patches) {
        if (patches == null || patches.isEmpty()) {
            return 0;
        }
        int n = patches.size();
        Long[] ids = new Long[n];
        String[] genres = new String[n];
        String[] countries = new String[n];
        String[] langs = new String[n];
        String[] directors = new String[n];
        String[] posters = new String[n];
        Date[] releaseDates = new Date[n];
        Date[] lastAirDates = new Date[n];
        String[] topCharacters = new String[n];
        Double[] tmdbRatings = new Double[n];
        Integer[] tmdbVoteCounts = new Integer[n];
        Double[] popularities = new Double[n];
        String[] topCasts = new String[n];
        String[] certifications = new String[n];
        String[] keywords = new String[n];
        String[] backdropPaths = new String[n];
        String[] taglines = new String[n];
        String[] trailerKeys = new String[n];
        String[] collectionNames = new String[n];
        String[] seriesStatuses = new String[n];
        Integer[] seasonCounts = new Integer[n];
        Integer[] episodeCounts = new Integer[n];
        Boolean[] familySafes = new Boolean[n];

        for (int i = 0; i < n; i++) {
            EnrichedMediaPatch p = patches.get(i);
            ids[i] = p.mediaId();
            genres[i] = truncate(p.genre(), 100);
            countries[i] = truncate(p.country(), 80);
            langs[i] = truncate(p.originalLanguage(), 16);
            directors[i] = truncate(p.director(), 150);
            posters[i] = truncate(p.posterPath(), 255);
            releaseDates[i] = toSqlDate(p.releaseDate());
            lastAirDates[i] = toSqlDate(p.lastAirDate());
            topCharacters[i] = truncate(p.topCharacters(), 300);
            tmdbRatings[i] = p.tmdbRating();
            tmdbVoteCounts[i] = p.tmdbVoteCount();
            popularities[i] = p.popularity();
            topCasts[i] = truncate(p.topCast(), 255);
            certifications[i] = truncate(p.certification(), 20);
            keywords[i] = truncate(p.keywords(), 255);
            backdropPaths[i] = truncate(p.backdropPath(), 255);
            taglines[i] = truncate(p.tagline(), 255);
            trailerKeys[i] = truncate(p.trailerKey(), 32);
            collectionNames[i] = truncate(p.collectionName(), 150);
            seriesStatuses[i] = truncate(p.seriesStatus(), 30);
            seasonCounts[i] = p.seasonCount();
            episodeCounts[i] = p.episodeCount();
            familySafes[i] = p.familySafe();
        }

        String sql = "UPDATE media_items m SET "
                + "genre = COALESCE(NULLIF(u.genre, ''), m.genre), "
                + "country = COALESCE(NULLIF(u.country, ''), m.country), "
                + "original_language = COALESCE(NULLIF(u.orig_lang, ''), m.original_language), "
                + "director = COALESCE(NULLIF(u.director, ''), m.director), "
                + "poster_path = COALESCE(NULLIF(m.poster_path, ''), u.poster_path), "
                + "release_date = COALESCE(u.rel_date, m.release_date), "
                + "last_air_date = COALESCE(u.last_air, m.last_air_date), "
                + "top_characters = COALESCE(NULLIF(u.top_chars, ''), m.top_characters), "
                + "tmdb_rating = COALESCE(u.rating, m.tmdb_rating), "
                + "tmdb_vote_count = COALESCE(u.votes, m.tmdb_vote_count), "
                + "popularity = COALESCE(u.pop, m.popularity), "
                + "top_cast = COALESCE(NULLIF(u.cast_names, ''), m.top_cast), "
                + "certification = COALESCE(NULLIF(u.cert, ''), m.certification), "
                + "keywords = COALESCE(NULLIF(u.kws, ''), m.keywords), "
                + "backdrop_path = COALESCE(NULLIF(u.backdrop, ''), m.backdrop_path), "
                + "tagline = COALESCE(NULLIF(u.tagline, ''), m.tagline), "
                + "trailer_key = COALESCE(NULLIF(u.trailer, ''), m.trailer_key), "
                + "collection_name = COALESCE(NULLIF(u.col_name, ''), m.collection_name), "
                + "series_status = COALESCE(NULLIF(u.s_status, ''), m.series_status), "
                + "season_count = COALESCE(u.seasons, m.season_count), "
                + "episode_count = COALESCE(u.episodes, m.episode_count), "
                + "is_family_safe = CASE WHEN u.family_safe IS NOT NULL "
                + "  AND NOT EXISTS (SELECT 1 FROM content_advisory_votes v "
                + "                  WHERE v.media_id = m.id AND v.warning_category = 'FAMILY_SAFE') "
                + "  THEN u.family_safe ELSE m.is_family_safe END "
                + "FROM UNNEST("
                + "?::bigint[], ?::varchar[], ?::varchar[], ?::varchar[], ?::varchar[], ?::varchar[], "
                + "?::date[], ?::date[], ?::varchar[], ?::double precision[], ?::integer[], ?::double precision[], "
                + "?::varchar[], ?::varchar[], ?::varchar[], ?::varchar[], ?::varchar[], ?::varchar[], "
                + "?::varchar[], ?::varchar[], ?::integer[], ?::integer[], ?::boolean[]"
                + ") AS u(id, genre, country, orig_lang, director, poster_path, rel_date, last_air, top_chars, "
                + "rating, votes, pop, cast_names, cert, kws, backdrop, tagline, trailer, col_name, s_status, seasons, episodes, family_safe) "
                + "WHERE m.id = u.id";

        return jdbcTemplate.update(sql, ps -> {
            var con = ps.getConnection();
            ps.setArray(1, con.createArrayOf("bigint", ids));
            ps.setArray(2, con.createArrayOf("varchar", genres));
            ps.setArray(3, con.createArrayOf("varchar", countries));
            ps.setArray(4, con.createArrayOf("varchar", langs));
            ps.setArray(5, con.createArrayOf("varchar", directors));
            ps.setArray(6, con.createArrayOf("varchar", posters));
            ps.setArray(7, con.createArrayOf("date", releaseDates));
            ps.setArray(8, con.createArrayOf("date", lastAirDates));
            ps.setArray(9, con.createArrayOf("varchar", topCharacters));
            ps.setArray(10, con.createArrayOf("float8", tmdbRatings));
            ps.setArray(11, con.createArrayOf("integer", tmdbVoteCounts));
            ps.setArray(12, con.createArrayOf("float8", popularities));
            ps.setArray(13, con.createArrayOf("varchar", topCasts));
            ps.setArray(14, con.createArrayOf("varchar", certifications));
            ps.setArray(15, con.createArrayOf("varchar", keywords));
            ps.setArray(16, con.createArrayOf("varchar", backdropPaths));
            ps.setArray(17, con.createArrayOf("varchar", taglines));
            ps.setArray(18, con.createArrayOf("varchar", trailerKeys));
            ps.setArray(19, con.createArrayOf("varchar", collectionNames));
            ps.setArray(20, con.createArrayOf("varchar", seriesStatuses));
            ps.setArray(21, con.createArrayOf("integer", seasonCounts));
            ps.setArray(22, con.createArrayOf("integer", episodeCounts));
            ps.setArray(23, con.createArrayOf("boolean", familySafes));
        });
    }

    /**
     * Atomically replaces {@code streaming_availability} rows ONLY for the given {@code mediaId} keys.
     */
    @Transactional
    public BatchAvailabilityOutcome replaceAvailabilityForMediaBatch(
            Map<Long, List<ProviderListing>> listingsByMediaId) {
        if (listingsByMediaId == null || listingsByMediaId.isEmpty()) {
            return new BatchAvailabilityOutcome(0);
        }

        List<Long> mediaIds = new ArrayList<>();
        for (Long mediaId : listingsByMediaId.keySet()) {
            if (mediaId != null && mediaId > 0L) {
                mediaIds.add(mediaId);
            }
        }
        if (mediaIds.isEmpty()) {
            return new BatchAvailabilityOutcome(0);
        }

        Long[] mediaIdArray = mediaIds.toArray(new Long[0]);

        jdbcTemplate.update(
                "DELETE FROM streaming_availability WHERE media_id = ANY(?::bigint[])",
                ps -> ps.setArray(1, ps.getConnection().createArrayOf("bigint", mediaIdArray)));

        List<AvailabilityRow> dedupedRows = new ArrayList<>();
        Set<String> seenKeys = new HashSet<>();

        for (Long mediaId : mediaIds) {
            List<ProviderListing> listings = listingsByMediaId.get(mediaId);
            if (listings == null || listings.isEmpty()) {
                continue;
            }
            for (ProviderListing listing : listings) {
                if (listing == null || listing.platformName() == null || listing.platformName().isBlank()
                        || listing.accessType() == null || listing.accessType().isBlank()) {
                    continue;
                }
                String platformName = truncate(listing.platformName().trim(), 50);
                String accessType = truncate(listing.accessType().trim().toUpperCase(Locale.ROOT), 30);
                String pairKey = platformName.toLowerCase(Locale.ROOT) + "|" + accessType;
                String rowKey = mediaId + "|" + pairKey;
                if (!seenKeys.add(rowKey)) {
                    continue;
                }
                dedupedRows.add(new AvailabilityRow(mediaId, platformName, accessType, listing.price()));
            }
        }

        if (dedupedRows.isEmpty()) {
            return new BatchAvailabilityOutcome(0);
        }

        int n = dedupedRows.size();
        Long[] rowMediaIds = new Long[n];
        String[] platformNames = new String[n];
        String[] accessTypes = new String[n];
        BigDecimal[] prices = new BigDecimal[n];

        for (int i = 0; i < n; i++) {
            AvailabilityRow row = dedupedRows.get(i);
            rowMediaIds[i] = row.mediaId();
            platformNames[i] = row.platformName();
            accessTypes[i] = row.accessType();
            prices[i] = row.price();
        }

        String insertSql = "INSERT INTO streaming_availability (media_id, platform_name, access_type, price) "
                + "SELECT * FROM UNNEST(?::bigint[], ?::varchar[], ?::varchar[], ?::numeric[])";
        int rowsInserted = jdbcTemplate.update(
                insertSql,
                ps -> {
                    var con = ps.getConnection();
                    ps.setArray(1, con.createArrayOf("bigint", rowMediaIds));
                    ps.setArray(2, con.createArrayOf("varchar", platformNames));
                    ps.setArray(3, con.createArrayOf("varchar", accessTypes));
                    ps.setArray(4, con.createArrayOf("numeric", prices));
                });

        return new BatchAvailabilityOutcome(rowsInserted);
    }

    private Date toSqlDate(LocalDate value) {
        return value != null ? Date.valueOf(value) : null;
    }

    private String truncate(String value, int maxLength) {
        if (value == null || value.length() <= maxLength) {
            return value;
        }
        return value.substring(0, maxLength);
    }
}
