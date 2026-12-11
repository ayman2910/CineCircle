package com.cinecircle.repository;

import com.cinecircle.model.FranchiseGuide;
import com.cinecircle.model.FranchiseGuideItem;
import com.cinecircle.model.MediaItem;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.SqlParameterValue;
import org.springframework.stereotype.Repository;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.List;
import java.util.Optional;

/**
 * Explicit SQL repository for Feature F05 (Franchise &amp; Watch-Order Guide).
 *
 * <p>Reads guides with their items joined to {@code media_items}. The user's "watched" flag comes
 * from a read-only look at {@code reviews}. Item inserts and order changes are sent as one
 * batch query using PostgreSQL {@code UNNEST(...)} so nothing runs inside a Java loop.
 */
@Repository
public class FranchiseRepository {

    // Guide row plus two counts: how many titles it has and how many the user has reviewed.
    private static final String GUIDE_SELECT =
            "SELECT fg.id, fg.franchise_name, fg.description, "
                    + "COUNT(DISTINCT fgi.id) AS item_count, "
                    + "COUNT(DISTINCT CASE WHEN r.id IS NOT NULL THEN fgi.id END) AS watched_count "
                    + "FROM franchise_guides fg "
                    + "LEFT JOIN franchise_guide_items fgi ON fgi.franchise_id = fg.id "
                    + "LEFT JOIN reviews r ON r.media_id = fgi.media_id AND r.user_id = ? ";

    private static final String GUIDE_GROUP_BY =
            " GROUP BY fg.id, fg.franchise_name, fg.description ";

    private static final RowMapper<FranchiseGuide> GUIDE_ROW_MAPPER = (rs, rowNum) -> {
        FranchiseGuide guide = new FranchiseGuide();
        guide.setId(rs.getLong("id"));
        guide.setFranchiseName(rs.getString("franchise_name"));
        guide.setDescription(rs.getString("description"));
        guide.setItemCount(rs.getInt("item_count"));
        guide.setWatchedCount(rs.getInt("watched_count"));
        return guide;
    };

    private static final RowMapper<FranchiseGuideItem> ITEM_ROW_MAPPER = (rs, rowNum) -> {
        FranchiseGuideItem item = new FranchiseGuideItem();
        item.setId(rs.getLong("id"));
        item.setFranchiseId(rs.getLong("franchise_id"));
        item.setMediaId(rs.getLong("media_id"));
        item.setReleaseOrder(rs.getInt("release_order"));
        item.setChronologicalOrder(rs.getInt("chronological_order"));
        item.setWatchedByUser(rs.getBoolean("watched_by_user"));
        item.setMedia(mapMediaItem(rs));
        return item;
    };

    private final JdbcTemplate jdbcTemplate;

    public FranchiseRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * All guides with their item counts and the user's watched counts, sorted by name.
     */
    public List<FranchiseGuide> findAllGuides(Long userId) {
        String sql = GUIDE_SELECT
                + GUIDE_GROUP_BY
                + "ORDER BY LOWER(fg.franchise_name) ASC, fg.id ASC";
        return jdbcTemplate.query(sql, GUIDE_ROW_MAPPER,
                new SqlParameterValue(Types.BIGINT, userId));
    }

    /**
     * One guide with its item counts and the user's watched count, or empty if the id is unknown.
     */
    public Optional<FranchiseGuide> findGuideById(Long guideId, Long userId) {
        if (guideId == null) {
            return Optional.empty();
        }
        String sql = GUIDE_SELECT
                + "WHERE fg.id = ? "
                + GUIDE_GROUP_BY;
        List<FranchiseGuide> results = jdbcTemplate.query(sql, GUIDE_ROW_MAPPER,
                new SqlParameterValue(Types.BIGINT, userId),
                guideId);
        return results.stream().findFirst();
    }

    /**
     * All items of one guide with their {@code media_items} details and the user's watched flag.
     * Sorted by release order or by chronological order, depending on {@code chronological}.
     */
    public List<FranchiseGuideItem> findItemsByFranchiseId(Long franchiseId,
                                                           Long userId,
                                                           boolean chronological) {
        if (franchiseId == null) {
            return List.of();
        }
        String orderBy = chronological
                ? "ORDER BY fgi.chronological_order ASC, fgi.id ASC"
                : "ORDER BY fgi.release_order ASC, fgi.id ASC";
        String sql = "SELECT fgi.id, fgi.franchise_id, fgi.media_id, "
                + "fgi.release_order, fgi.chronological_order, "
                + "m.tmdb_id, m.title, m.media_type, m.genre, m.country, m.release_year, "
                + "m.runtime_minutes, m.vibe_tags, m.poster_path, m.overview, m.is_family_safe, "
                + "EXISTS (SELECT 1 FROM reviews r "
                + "        WHERE r.media_id = fgi.media_id AND r.user_id = ?) AS watched_by_user "
                + "FROM franchise_guide_items fgi "
                + "JOIN media_items m ON m.id = fgi.media_id "
                + "WHERE fgi.franchise_id = ? "
                + orderBy;
        return jdbcTemplate.query(sql, ITEM_ROW_MAPPER,
                new SqlParameterValue(Types.BIGINT, userId),
                franchiseId);
    }

    /**
     * Inserts a new guide and returns the generated id.
     */
    public Long insertGuide(FranchiseGuide guide) {
        String sql = "INSERT INTO franchise_guides (franchise_name, description) "
                + "VALUES (?, ?) RETURNING id";
        Long generatedId = jdbcTemplate.queryForObject(sql, Long.class,
                guide.getFranchiseName(),
                guide.getDescription());
        if (generatedId != null) {
            guide.setId(generatedId);
        }
        return generatedId;
    }

    /**
     * Updates the name and description of an existing guide.
     */
    public int updateGuide(FranchiseGuide guide) {
        if (guide.getId() == null) {
            return 0;
        }
        String sql = "UPDATE franchise_guides "
                + "SET franchise_name = ?, description = ? "
                + "WHERE id = ?";
        return jdbcTemplate.update(sql,
                guide.getFranchiseName(),
                guide.getDescription(),
                guide.getId());
    }

    /**
     * Deletes a guide. Its items are removed by the ON DELETE CASCADE on franchise_guide_items.
     */
    public int deleteGuide(Long guideId) {
        if (guideId == null) {
            return 0;
        }
        String sql = "DELETE FROM franchise_guides WHERE id = ?";
        return jdbcTemplate.update(sql, guideId);
    }

    /**
     * Inserts all items of a guide in one UNNEST batch query.
     */
    public int batchInsertItems(Long franchiseId, List<FranchiseGuideItem> items) {
        if (franchiseId == null || items == null || items.isEmpty()) {
            return 0;
        }
        int size = items.size();
        Long[] mediaIds = new Long[size];
        Integer[] releaseOrders = new Integer[size];
        Integer[] chronologicalOrders = new Integer[size];
        for (int i = 0; i < size; i++) {
            FranchiseGuideItem item = items.get(i);
            mediaIds[i] = item.getMediaId();
            releaseOrders[i] = item.getReleaseOrder();
            chronologicalOrders[i] = item.getChronologicalOrder();
        }

        // NOT EXISTS blocks a title that a second request added at the same moment.
        String sql = "INSERT INTO franchise_guide_items "
                + "(franchise_id, media_id, release_order, chronological_order) "
                + "SELECT ?::bigint, v.media_id, v.release_order, v.chronological_order "
                + "FROM UNNEST(?::bigint[], ?::int[], ?::int[]) "
                + "     AS v(media_id, release_order, chronological_order) "
                + "WHERE NOT EXISTS (SELECT 1 FROM franchise_guide_items dup "
                + "                  WHERE dup.franchise_id = ?::bigint "
                + "                    AND dup.media_id = v.media_id)";
        return jdbcTemplate.update(sql, ps -> {
            Connection con = ps.getConnection();
            ps.setLong(1, franchiseId);
            ps.setArray(2, con.createArrayOf("bigint", mediaIds));
            ps.setArray(3, con.createArrayOf("int4", releaseOrders));
            ps.setArray(4, con.createArrayOf("int4", chronologicalOrders));
            ps.setLong(5, franchiseId);
        });
    }

    /**
     * Saves the new release/chronological positions of items in one UNNEST batch query.
     * Only items that belong to {@code franchiseId} are updated.
     */
    public int batchUpdateItemOrders(Long franchiseId, List<FranchiseGuideItem> items) {
        if (franchiseId == null || items == null || items.isEmpty()) {
            return 0;
        }
        int size = items.size();
        Long[] itemIds = new Long[size];
        Integer[] releaseOrders = new Integer[size];
        Integer[] chronologicalOrders = new Integer[size];
        for (int i = 0; i < size; i++) {
            FranchiseGuideItem item = items.get(i);
            itemIds[i] = item.getId();
            releaseOrders[i] = item.getReleaseOrder();
            chronologicalOrders[i] = item.getChronologicalOrder();
        }

        String sql = "UPDATE franchise_guide_items fgi "
                + "SET release_order = v.release_order, "
                + "    chronological_order = v.chronological_order "
                + "FROM UNNEST(?::bigint[], ?::int[], ?::int[]) "
                + "     AS v(item_id, release_order, chronological_order) "
                + "WHERE fgi.id = v.item_id AND fgi.franchise_id = ?";
        return jdbcTemplate.update(sql, ps -> {
            Connection con = ps.getConnection();
            ps.setArray(1, con.createArrayOf("bigint", itemIds));
            ps.setArray(2, con.createArrayOf("int4", releaseOrders));
            ps.setArray(3, con.createArrayOf("int4", chronologicalOrders));
            ps.setLong(4, franchiseId);
        });
    }

    /**
     * Removes one item from a guide. The guide id is checked so an item of another guide
     * cannot be deleted by mistake.
     */
    public int deleteItem(Long itemId, Long franchiseId) {
        if (itemId == null || franchiseId == null) {
            return 0;
        }
        String sql = "DELETE FROM franchise_guide_items "
                + "WHERE id = ? AND franchise_id = ?";
        return jdbcTemplate.update(sql, itemId, franchiseId);
    }

    /**
     * The ids from {@code ids} that exist in {@code media_items}. One query for the whole list.
     */
    public List<Long> findExistingMediaIds(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        Long[] array = ids.toArray(new Long[0]);
        String sql = "SELECT id FROM media_items WHERE id = ANY(?::bigint[])";
        return jdbcTemplate.query(sql, ps -> {
            Connection con = ps.getConnection();
            ps.setArray(1, con.createArrayOf("bigint", array));
        }, (rs, rowNum) -> rs.getLong("id"));
    }

    /**
     * Catalog titles that can be added to a guide, filtered by title or genre and capped to a page
     * of results. A blank query returns the start of the catalog alphabetically.
     */
    public List<MediaItem> searchCatalog(String query, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 100));
        String search = query == null ? "" : query.trim();
        boolean filtered = !search.isEmpty();

        String sql = "SELECT m.id, m.tmdb_id, m.title, m.media_type, m.genre, m.country, "
                + "m.release_year, m.runtime_minutes, m.vibe_tags, m.poster_path, m.overview, "
                + "m.is_family_safe "
                + "FROM media_items m "
                + (filtered ? "WHERE m.title ILIKE ? OR m.genre ILIKE ? " : "")
                + "ORDER BY LOWER(m.title) ASC, m.id ASC LIMIT ?";

        if (filtered) {
            String pattern = "%" + search + "%";
            return jdbcTemplate.query(sql, CATALOG_ROW_MAPPER, pattern, pattern, safeLimit);
        }
        return jdbcTemplate.query(sql, CATALOG_ROW_MAPPER, safeLimit);
    }

    private static final RowMapper<MediaItem> CATALOG_ROW_MAPPER = (rs, rowNum) -> {
        MediaItem media = new MediaItem();
        media.setId(rs.getLong("id"));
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
        return media;
    };

    private static MediaItem mapMediaItem(ResultSet rs) throws SQLException {
        MediaItem media = new MediaItem();
        media.setId(rs.getLong("media_id"));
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
        return media;
    }
}
