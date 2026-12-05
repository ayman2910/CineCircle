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

    public record AvailabilityRow(
            long mediaId,
            String platformName,
            String accessType,
            BigDecimal price,
            LocalDate leavingDate
    ) {}

    public record BatchAvailabilityOutcome(int rowsInserted, int leavingDatesPreserved) {}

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

    private static final ResultSetExtractor<Map<Long, Map<String, LocalDate>>> PRESERVED_LEAVING_DATE_EXTRACTOR = rs -> {
        Map<Long, Map<String, LocalDate>> preserved = new HashMap<>();
        while (rs.next()) {
            Date rawDate = rs.getDate("leaving_date");
            if (rawDate == null) {
                continue;
            }
            long mediaId = rs.getLong("media_id");
            String platformKey = rs.getString("p_key");
            String accessKey = rs.getString("a_key");
            if (platformKey == null || accessKey == null) {
                continue;
            }
            preserved.computeIfAbsent(mediaId, k -> new HashMap<>())
                    .put(platformKey + "|" + accessKey, rawDate.toLocalDate());
        }
        return preserved;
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
        return m;
    };

    public boolean insertIfNotExists(MediaItem item) {
        if (item == null || item.getTitle() == null || item.getTitle().isBlank()) {
            return false;
        }
        String sql = "INSERT INTO media_items (tmdb_id, title, media_type, genre, country, release_year, "
                + "runtime_minutes, vibe_tags, poster_path, overview, is_family_safe) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) "
                + "ON CONFLICT (tmdb_id) DO NOTHING";
        int rowsAffected = jdbcTemplate.update(
                sql,
                item.getTmdbId(),
                item.getTitle(),
                item.getMediaType(),
                item.getGenre(),
                item.getCountry(),
                item.getReleaseYear(),
                item.getRuntimeMinutes(),
                item.getVibeTags(),
                item.getPosterPath(),
                item.getOverview(),
                item.isFamilySafe());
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
                + "runtime_minutes, vibe_tags, poster_path, overview, is_family_safe) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) "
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
                item.isFamilySafe());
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
        }

        String sql = "INSERT INTO media_items (tmdb_id, title, media_type, genre, country, release_year, "
                + "runtime_minutes, vibe_tags, poster_path, overview, is_family_safe) "
                + "SELECT * FROM UNNEST("
                + "?::varchar[], ?::varchar[], ?::varchar[], ?::varchar[], ?::varchar[], ?::integer[], "
                + "?::integer[], ?::varchar[], ?::varchar[], ?::text[], ?::boolean[]"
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
                },
                INSERTED_ID_BY_TMDB_EXTRACTOR);
        return inserted != null ? inserted : Collections.emptyMap();
    }

    /**
     * Atomically replaces {@code streaming_availability} rows ONLY for the given {@code mediaId} keys,
     * preserving any moderator/seed future {@code leaving_date >= CURRENT_DATE} whose
     * {@code (LOWER(platform_name), UPPER(access_type))} still matches a refreshed provider listing.
     */
    @Transactional
    public BatchAvailabilityOutcome replaceAvailabilityForMediaBatch(
            Map<Long, List<ProviderListing>> listingsByMediaId) {
        if (listingsByMediaId == null || listingsByMediaId.isEmpty()) {
            return new BatchAvailabilityOutcome(0, 0);
        }

        List<Long> mediaIds = new ArrayList<>();
        for (Long mediaId : listingsByMediaId.keySet()) {
            if (mediaId != null && mediaId > 0L) {
                mediaIds.add(mediaId);
            }
        }
        if (mediaIds.isEmpty()) {
            return new BatchAvailabilityOutcome(0, 0);
        }

        Long[] mediaIdArray = mediaIds.toArray(new Long[0]);

        Map<Long, Map<String, LocalDate>> preservedLeavingDates = jdbcTemplate.query(
                "SELECT media_id, LOWER(platform_name) AS p_key, UPPER(access_type) AS a_key, "
                        + "MIN(leaving_date) AS leaving_date "
                        + "FROM streaming_availability "
                        + "WHERE media_id = ANY(?::bigint[]) "
                        + "AND leaving_date IS NOT NULL AND leaving_date >= CURRENT_DATE "
                        + "GROUP BY media_id, LOWER(platform_name), UPPER(access_type)",
                ps -> ps.setArray(1, ps.getConnection().createArrayOf("bigint", mediaIdArray)),
                PRESERVED_LEAVING_DATE_EXTRACTOR);
        Map<Long, Map<String, LocalDate>> preserved = preservedLeavingDates != null
                ? preservedLeavingDates
                : Collections.emptyMap();

        jdbcTemplate.update(
                "DELETE FROM streaming_availability WHERE media_id = ANY(?::bigint[])",
                ps -> ps.setArray(1, ps.getConnection().createArrayOf("bigint", mediaIdArray)));

        List<AvailabilityRow> dedupedRows = new ArrayList<>();
        Set<String> seenKeys = new HashSet<>();
        int leavingDatesPreserved = 0;

        for (Long mediaId : mediaIds) {
            List<ProviderListing> listings = listingsByMediaId.get(mediaId);
            if (listings == null || listings.isEmpty()) {
                continue;
            }
            Map<String, LocalDate> preservedForMedia = preserved.getOrDefault(mediaId, Collections.emptyMap());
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
                LocalDate leavingDate = preservedForMedia.get(pairKey);
                if (leavingDate != null) {
                    leavingDatesPreserved++;
                }
                dedupedRows.add(new AvailabilityRow(mediaId, platformName, accessType, listing.price(), leavingDate));
            }
        }

        if (dedupedRows.isEmpty()) {
            return new BatchAvailabilityOutcome(0, 0);
        }

        int n = dedupedRows.size();
        Long[] rowMediaIds = new Long[n];
        String[] platformNames = new String[n];
        String[] accessTypes = new String[n];
        BigDecimal[] prices = new BigDecimal[n];
        Date[] leavingDates = new Date[n];

        for (int i = 0; i < n; i++) {
            AvailabilityRow row = dedupedRows.get(i);
            rowMediaIds[i] = row.mediaId();
            platformNames[i] = row.platformName();
            accessTypes[i] = row.accessType();
            prices[i] = row.price();
            leavingDates[i] = row.leavingDate() != null ? Date.valueOf(row.leavingDate()) : null;
        }

        String insertSql = "INSERT INTO streaming_availability (media_id, platform_name, access_type, price, leaving_date) "
                + "SELECT * FROM UNNEST(?::bigint[], ?::varchar[], ?::varchar[], ?::numeric[], ?::date[])";
        int rowsInserted = jdbcTemplate.update(
                insertSql,
                ps -> {
                    var con = ps.getConnection();
                    ps.setArray(1, con.createArrayOf("bigint", rowMediaIds));
                    ps.setArray(2, con.createArrayOf("varchar", platformNames));
                    ps.setArray(3, con.createArrayOf("varchar", accessTypes));
                    ps.setArray(4, con.createArrayOf("numeric", prices));
                    ps.setArray(5, con.createArrayOf("date", leavingDates));
                });

        return new BatchAvailabilityOutcome(rowsInserted, leavingDatesPreserved);
    }

    private String truncate(String value, int maxLength) {
        if (value == null || value.length() <= maxLength) {
            return value;
        }
        return value.substring(0, maxLength);
    }
}
