package com.cinecircle.repository;

import com.cinecircle.model.CatalogFilter;
import com.cinecircle.model.CatalogPage;
import com.cinecircle.model.MediaItem;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.List;

@Repository
public class CatalogRepository {

    public static final int PAGE_SIZE = 24;

    private final JdbcTemplate jdbcTemplate;

    private final RowMapper<MediaItem> mediaRowMapper = (rs, rowNum) -> {
        MediaItem item = new MediaItem();
        item.setId(rs.getLong("id"));
        item.setTmdbId(rs.getString("tmdb_id"));
        item.setTitle(rs.getString("title"));
        item.setMediaType(rs.getString("media_type"));
        item.setGenre(rs.getString("genre"));
        item.setCountry(rs.getString("country"));
        item.setReleaseYear(rs.getObject("release_year", Integer.class));
        item.setRuntimeMinutes(rs.getInt("runtime_minutes"));
        item.setVibeTags(rs.getString("vibe_tags"));
        item.setPosterPath(rs.getString("poster_path"));
        item.setOverview(rs.getString("overview"));
        item.setFamilySafe(rs.getBoolean("is_family_safe"));
        return item;
    };

    public CatalogRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public CatalogPage search(CatalogFilter f) {
        CatalogFilter filter = (f != null) ? f.normalized() : new CatalogFilter().normalized();

        StringBuilder whereClause = new StringBuilder(" WHERE 1=1");
        List<Object> args = new ArrayList<>();

        if (filter.getKeyword() != null) {
            whereClause.append(" AND (title ILIKE ? OR genre ILIKE ?)");
            String keywordPattern = "%" + filter.getKeyword() + "%";
            args.add(keywordPattern);
            args.add(keywordPattern);
        }

        if (filter.getVibeTag() != null) {
            whereClause.append(" AND vibe_tags ILIKE ?");
            args.add("%" + filter.getVibeTag() + "%");
        }

        if (filter.getMaxRuntime() != null) {
            whereClause.append(" AND runtime_minutes <= ?");
            args.add(filter.getMaxRuntime());
        }

        if ("MOVIE".equals(filter.getMediaType())) {
            whereClause.append(" AND UPPER(media_type) = 'MOVIE'");
        } else if ("SERIES".equals(filter.getMediaType())) {
            whereClause.append(" AND UPPER(media_type) IN ('SERIES', 'TV')");
        }

        String selectSql = "SELECT id, tmdb_id, title, media_type, genre, country, "
                + "release_year, runtime_minutes, vibe_tags, poster_path, overview, is_family_safe "
                + "FROM media_items"
                + whereClause
                + " ORDER BY title ASC, id ASC LIMIT ? OFFSET ?";

        List<Object> selectArgs = new ArrayList<>(args);
        selectArgs.add(PAGE_SIZE);
        selectArgs.add((long) filter.getPage() * PAGE_SIZE);

        List<MediaItem> items = jdbcTemplate.query(selectSql, mediaRowMapper, selectArgs.toArray());

        String countSql = "SELECT COUNT(*) FROM media_items" + whereClause;
        Long countResult = jdbcTemplate.queryForObject(countSql, Long.class, args.toArray());
        long totalCount = countResult != null ? countResult : 0L;

        return new CatalogPage(items, totalCount, filter.getPage(), PAGE_SIZE);
    }

    public List<String> findAllVibeTags() {
        String sql = "SELECT DISTINCT TRIM(raw_tag) AS vibe_tag "
                + "FROM media_items "
                + "CROSS JOIN LATERAL unnest(string_to_array(vibe_tags, ',')) AS raw_tag "
                + "WHERE vibe_tags IS NOT NULL "
                + "AND TRIM(raw_tag) <> '' "
                + "ORDER BY vibe_tag ASC";
        return jdbcTemplate.query(sql, (rs, rowNum) -> rs.getString("vibe_tag"));
    }
}
