package com.cinecircle.repository;

import com.cinecircle.model.MediaItem;
import com.cinecircle.model.MediaPlatformSummary;
import com.cinecircle.model.StreamingAvailability;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Explicit SQL repository for Feature F2 ("Where to Watch" streaming availability &amp; user subscriptions).
 */
@Repository
public class PlatformRepository {

    public record CatalogPlatformRow(long mediaId, String platformName, String accessType) {
    }

    private static final String DEDUPED_AVAILABILITY_CTE =
            "WITH deduped_availability AS ("
                    + "    SELECT DISTINCT ON (sa.media_id, LOWER(TRIM(sa.platform_name)), UPPER(TRIM(sa.access_type))) "
                    + "        sa.id AS sa_id, "
                    + "        sa.media_id, "
                    + "        TRIM(sa.platform_name) AS platform_name, "
                    + "        UPPER(TRIM(sa.access_type)) AS access_type, "
                    + "        sa.price "
                    + "    FROM streaming_availability sa "
                    + "    WHERE sa.platform_name IS NOT NULL AND TRIM(sa.platform_name) <> '' "
                    + "      AND sa.access_type IS NOT NULL AND TRIM(sa.access_type) <> '' "
                    + "    ORDER BY sa.media_id ASC, "
                    + "             LOWER(TRIM(sa.platform_name)) ASC, "
                    + "             UPPER(TRIM(sa.access_type)) ASC, "
                    + "             sa.price ASC NULLS LAST, "
                    + "             sa.id ASC"
                    + ") ";

    private static final String DEDUPED_AVAILABILITY_BY_MEDIA_CTE =
            "WITH deduped_availability AS ("
                    + "    SELECT DISTINCT ON (sa.media_id, LOWER(TRIM(sa.platform_name)), UPPER(TRIM(sa.access_type))) "
                    + "        sa.id AS sa_id, "
                    + "        sa.media_id, "
                    + "        TRIM(sa.platform_name) AS platform_name, "
                    + "        UPPER(TRIM(sa.access_type)) AS access_type, "
                    + "        sa.price "
                    + "    FROM streaming_availability sa "
                    + "    WHERE sa.media_id = ? "
                    + "      AND sa.platform_name IS NOT NULL AND TRIM(sa.platform_name) <> '' "
                    + "      AND sa.access_type IS NOT NULL AND TRIM(sa.access_type) <> '' "
                    + "    ORDER BY sa.media_id ASC, "
                    + "             LOWER(TRIM(sa.platform_name)) ASC, "
                    + "             UPPER(TRIM(sa.access_type)) ASC, "
                    + "             sa.price ASC NULLS LAST, "
                    + "             sa.id ASC"
                    + ") ";

    private static final String BASE_MEDIA_AVAILABILITY_SELECT =
            "SELECT m.id AS media_id, m.tmdb_id, m.title, m.media_type, m.genre, m.country, "
                    + "m.release_year, m.runtime_minutes, m.vibe_tags, m.poster_path, m.overview, m.is_family_safe, "
                    + "m.original_language, m.director, m.release_date, m.tmdb_rating, m.tmdb_vote_count, "
                    + "m.top_cast, m.certification, m.backdrop_path, m.tagline, m.trailer_key, "
                    + "sa.sa_id, sa.platform_name, sa.access_type, sa.price "
                    + "FROM media_items m "
                    + "LEFT JOIN deduped_availability sa ON sa.media_id = m.id ";

    private static final ResultSetExtractor<List<MediaPlatformSummary>> MEDIA_SUMMARY_EXTRACTOR =
            PlatformRepository::extractMediaSummaries;

    private final JdbcTemplate jdbcTemplate;

    public PlatformRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public List<String> findUserSubscriptions(Long userId) {
        if (userId == null) {
            return List.of();
        }
        String sql = "SELECT platform_name FROM user_subscriptions WHERE user_id = ? ORDER BY platform_name ASC";
        return jdbcTemplate.query(sql, (rs, rowNum) -> rs.getString("platform_name"), userId);
    }

    @Transactional
    public void replaceUserSubscriptions(Long userId, List<String> platformNames) {
        if (userId == null) {
            return;
        }
        jdbcTemplate.update("DELETE FROM user_subscriptions WHERE user_id = ?", userId);

        if (platformNames == null || platformNames.isEmpty()) {
            return;
        }
        String[] cleanedPlatforms = platformNames.stream()
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(name -> !name.isEmpty())
                .distinct()
                .toArray(String[]::new);
        if (cleanedPlatforms.length == 0) {
            return;
        }

        String insertSql = "INSERT INTO user_subscriptions (user_id, platform_name) "
                + "SELECT ?, UNNEST(?::text[]) "
                + "ON CONFLICT (user_id, platform_name) DO NOTHING";

        jdbcTemplate.update(insertSql, ps -> {
            ps.setLong(1, userId);
            Connection con = ps.getConnection();
            ps.setArray(2, con.createArrayOf("text", cleanedPlatforms));
        });
    }

    public List<MediaPlatformSummary> findAllMediaWithAvailability(String searchQuery, String mediaType) {
        StringBuilder sql = new StringBuilder(DEDUPED_AVAILABILITY_CTE)
                .append(BASE_MEDIA_AVAILABILITY_SELECT)
                .append("WHERE 1=1");
        List<Object> params = new ArrayList<>();

        if (searchQuery != null && !searchQuery.isBlank()) {
            sql.append(" AND (m.title ILIKE ? OR m.genre ILIKE ? OR m.director ILIKE ? OR m.top_cast ILIKE ?)");
            String pattern = "%" + searchQuery.trim() + "%";
            params.add(pattern);
            params.add(pattern);
            params.add(pattern);
            params.add(pattern);
        }

        if (mediaType != null && !mediaType.isBlank()) {
            String normalizedType = mediaType.trim().toUpperCase(Locale.ROOT);
            if ("MOVIE".equals(normalizedType)) {
                sql.append(" AND UPPER(m.media_type) = 'MOVIE'");
            } else if ("SERIES".equals(normalizedType) || "TV".equals(normalizedType)) {
                sql.append(" AND UPPER(m.media_type) IN ('SERIES', 'TV')");
            }
        }

        sql.append(" ORDER BY m.title ASC, sa.price ASC NULLS LAST, sa.platform_name ASC");

        List<MediaPlatformSummary> results = jdbcTemplate.query(
                sql.toString(),
                MEDIA_SUMMARY_EXTRACTOR,
                params.toArray()
        );
        return results != null ? results : List.of();
    }

    public Optional<MediaPlatformSummary> findMediaWithAvailabilityById(Long mediaId) {
        if (mediaId == null) {
            return Optional.empty();
        }
        String sql = DEDUPED_AVAILABILITY_BY_MEDIA_CTE
                + BASE_MEDIA_AVAILABILITY_SELECT
                + "WHERE m.id = ? "
                + "ORDER BY m.title ASC, sa.price ASC NULLS LAST, sa.platform_name ASC";

        List<MediaPlatformSummary> results = jdbcTemplate.query(sql, MEDIA_SUMMARY_EXTRACTOR, mediaId, mediaId);
        if (results == null || results.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(results.get(0));
    }

    @Transactional
    public void upsertAvailability(Long mediaId,
                                   String platformName,
                                   String accessType,
                                   BigDecimal price) {
        if (mediaId == null || platformName == null || platformName.isBlank()) {
            return;
        }
        String trimmedPlatform = platformName.trim();
        String normalizedAccessType = (accessType == null || accessType.isBlank())
                ? "SUBSCRIPTION"
                : accessType.trim().toUpperCase(Locale.ROOT);

        String updateSql = "UPDATE streaming_availability "
                + "SET platform_name = ?, access_type = ?, price = ? "
                + "WHERE media_id = ? AND LOWER(TRIM(platform_name)) = LOWER(?) AND UPPER(TRIM(access_type)) = UPPER(?)";

        int updatedRows = jdbcTemplate.update(
                updateSql,
                trimmedPlatform,
                normalizedAccessType,
                price,
                mediaId,
                trimmedPlatform,
                normalizedAccessType
        );

        if (updatedRows == 0) {
            String insertSql = "INSERT INTO streaming_availability "
                    + "(media_id, platform_name, access_type, price) "
                    + "VALUES (?, ?, ?, ?)";
            jdbcTemplate.update(
                    insertSql,
                    mediaId,
                    trimmedPlatform,
                    normalizedAccessType,
                    price
            );
        } else if (updatedRows > 1) {
            String cleanupSql = "WITH ranked AS ("
                    + "    SELECT id, ROW_NUMBER() OVER (ORDER BY id ASC) AS rn "
                    + "    FROM streaming_availability "
                    + "    WHERE media_id = ? "
                    + "      AND LOWER(TRIM(platform_name)) = LOWER(?) "
                    + "      AND UPPER(TRIM(access_type)) = UPPER(?)"
                    + ") "
                    + "DELETE FROM streaming_availability "
                    + "WHERE id IN (SELECT id FROM ranked WHERE rn > 1)";
            jdbcTemplate.update(cleanupSql, mediaId, trimmedPlatform, normalizedAccessType);
        }
    }

    public List<CatalogPlatformRow> findGlobalPlatformCoverage() {
        String sql = "SELECT DISTINCT media_id, TRIM(platform_name) AS platform_name, UPPER(TRIM(access_type)) AS access_type "
                + "FROM streaming_availability "
                + "WHERE platform_name IS NOT NULL AND TRIM(platform_name) <> '' "
                + "  AND access_type IS NOT NULL AND TRIM(access_type) <> ''";
        return jdbcTemplate.query(
                sql,
                (rs, rowNum) -> new CatalogPlatformRow(
                        rs.getLong("media_id"),
                        rs.getString("platform_name"),
                        rs.getString("access_type")
                )
        );
    }

    public boolean isMediaInActiveWatchlist(Long userId, Long mediaId) {
        if (userId == null || mediaId == null) {
            return false;
        }
        Boolean exists = jdbcTemplate.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM watchlist_items "
                        + "WHERE user_id = ? AND media_id = ? AND is_archived = FALSE)",
                Boolean.class,
                userId,
                mediaId
        );
        return Boolean.TRUE.equals(exists);
    }

    public void deleteAvailability(Long availabilityId, Long mediaId) {
        if (availabilityId == null || mediaId == null) {
            return;
        }
        String sql = "DELETE FROM streaming_availability sa "
                + "USING streaming_availability target "
                + "WHERE target.id = ? "
                + "  AND target.media_id = ? "
                + "  AND sa.media_id = target.media_id "
                + "  AND LOWER(TRIM(sa.platform_name)) = LOWER(TRIM(target.platform_name)) "
                + "  AND UPPER(TRIM(sa.access_type)) = UPPER(TRIM(target.access_type))";
        jdbcTemplate.update(sql, availabilityId, mediaId);
    }

    private static List<MediaPlatformSummary> extractMediaSummaries(ResultSet rs) throws SQLException {
        Map<Long, MediaPlatformSummary> summaryMap = new LinkedHashMap<>();
        while (rs.next()) {
            long mediaId = rs.getLong("media_id");
            MediaPlatformSummary summary = summaryMap.get(mediaId);
            if (summary == null) {
                MediaItem media = mapMediaItem(rs, mediaId);
                summary = new MediaPlatformSummary(media);
                summaryMap.put(mediaId, summary);
            }

            long saId = rs.getLong("sa_id");
            if (!rs.wasNull()) {
                StreamingAvailability availability = mapStreamingAvailability(rs, saId, mediaId);
                summary.getAvailabilities().add(availability);
            }
        }
        return new ArrayList<>(summaryMap.values());
    }

    private static MediaItem mapMediaItem(ResultSet rs, long mediaId) throws SQLException {
        MediaItem media = new MediaItem();
        media.setId(mediaId);
        media.setTmdbId(rs.getString("tmdb_id"));
        media.setTitle(rs.getString("title"));
        media.setMediaType(rs.getString("media_type"));
        media.setGenre(rs.getString("genre"));
        media.setCountry(rs.getString("country"));
        media.setReleaseYear((Integer) rs.getObject("release_year"));
        media.setRuntimeMinutes(rs.getInt("runtime_minutes"));
        media.setVibeTags(rs.getString("vibe_tags"));
        media.setPosterPath(rs.getString("poster_path"));
        media.setOverview(rs.getString("overview"));
        media.setFamilySafe(rs.getBoolean("is_family_safe"));
        media.setOriginalLanguage(rs.getString("original_language"));
        media.setDirector(rs.getString("director"));
        java.sql.Date releaseDate = rs.getDate("release_date");
        if (releaseDate != null) {
            media.setReleaseDate(releaseDate.toLocalDate());
        }
        Object tmdbRatingObj = rs.getObject("tmdb_rating");
        if (tmdbRatingObj instanceof Number num) {
            media.setTmdbRating(num.doubleValue());
        }
        media.setTmdbVoteCount((Integer) rs.getObject("tmdb_vote_count"));
        media.setTopCast(rs.getString("top_cast"));
        media.setCertification(rs.getString("certification"));
        media.setBackdropPath(rs.getString("backdrop_path"));
        media.setTagline(rs.getString("tagline"));
        media.setTrailerKey(rs.getString("trailer_key"));
        return media;
    }

    private static StreamingAvailability mapStreamingAvailability(ResultSet rs, long saId, long mediaId)
            throws SQLException {
        StreamingAvailability availability = new StreamingAvailability();
        availability.setId(saId);
        availability.setMediaId(mediaId);
        availability.setPlatformName(rs.getString("platform_name"));
        availability.setAccessType(rs.getString("access_type"));
        availability.setPrice(rs.getBigDecimal("price"));
        return availability;
    }
}
