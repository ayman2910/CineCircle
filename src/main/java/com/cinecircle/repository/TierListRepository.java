package com.cinecircle.repository;

import com.cinecircle.model.TierListViewModels.ListItemView;
import com.cinecircle.model.TierListViewModels.ListSummary;
import com.cinecircle.model.TierListViewModels.MediaOption;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Types;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Explicit PostgreSQL {@link JdbcTemplate} repository for Feature F9
 * (Custom Ranked Lists &amp; Tier-List Builder).
 *
 * <p>Every method executes at most one SQL statement with zero queries inside Java loops.
 */
@Repository
public class TierListRepository {

    private static final RowMapper<ListSummary> LIST_SUMMARY_ROW_MAPPER = (rs, rowNum) -> new ListSummary(
            rs.getLong("id"),
            rs.getString("title"),
            rs.getString("list_type"),
            rs.getLong("creator_id"),
            rs.getString("creator_name"),
            rs.getInt("item_count"),
            rs.getInt("watched_count")
    );

    private static final RowMapper<ListItemView> LIST_ITEM_VIEW_ROW_MAPPER = (rs, rowNum) -> new ListItemView(
            rs.getLong("item_id"),
            rs.getLong("media_id"),
            rs.getString("title"),
            rs.getString("poster_path"),
            rs.getObject("release_year", Integer.class),
            rs.getString("media_type"),
            rs.getObject("rank_position", Integer.class),
            rs.getString("tier_label"),
            rs.getBoolean("watched")
    );

    private static final RowMapper<MediaOption> MEDIA_OPTION_ROW_MAPPER = (rs, rowNum) -> new MediaOption(
            rs.getLong("id"),
            rs.getString("title"),
            rs.getObject("release_year", Integer.class),
            rs.getString("poster_path"),
            rs.getString("media_type")
    );

    private final JdbcTemplate jdbcTemplate;

    public TierListRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * Returns the reusable boolean SQL expression checking whether a viewer has watched
     * {@code mediaIdColumn} (an internal fixed SQL identifier, never user input) via either
     * a {@code reviews} row or a {@code COMPLETED} {@code episode_progress} row.
     * Uses {@code EXISTS} so multiple rewatch reviews never multiply rows.
     *
     * <p>Placeholders (2): {@code [viewerId, viewerId]}.
     */
    private static String watchedExpr(String mediaIdColumn) {
        return "(EXISTS (SELECT 1 FROM reviews r WHERE r.user_id = ? AND r.media_id = "
                + mediaIdColumn
                + ") OR EXISTS (SELECT 1 FROM episode_progress ep WHERE ep.user_id = ? "
                + "AND ep.series_media_id = "
                + mediaIdColumn
                + " AND ep.watch_status = 'COMPLETED'))";
    }

    /**
     * Shared {@code SELECT ... FROM ... LEFT JOIN ...} prefix for list summary queries.
     * Evaluates {@link #watchedExpr(String)} inside the joined subquery before {@code GROUP BY}
     * to avoid correlated subqueries inside aggregate functions in PostgreSQL.
     *
     * <p>Placeholders (2): {@code [viewerId, viewerId]}.
     */
    private static String summarySelectSql() {
        return "SELECT l.id, l.title, l.list_type, l.creator_id, u.name AS creator_name, "
                + "COUNT(i.id)::int AS item_count, "
                + "COALESCE(SUM(CASE WHEN i.id IS NOT NULL AND i.is_watched THEN 1 ELSE 0 END), 0)::int AS watched_count "
                + "FROM custom_lists l "
                + "JOIN users u ON u.id = l.creator_id "
                + "LEFT JOIN ("
                + "    SELECT i.id, i.list_id, " + watchedExpr("i.media_id") + " AS is_watched "
                + "    FROM custom_list_items i"
                + ") i ON i.list_id = l.id ";
    }

    // Arg order: [viewerId, viewerId, creatorId]
    public List<ListSummary> findSummariesByCreator(long creatorId, long viewerId) {
        String sql = summarySelectSql()
                + "WHERE l.creator_id = ? "
                + "GROUP BY l.id, u.name "
                + "ORDER BY l.created_at DESC, l.id DESC";
        Object[] args = {viewerId, viewerId, creatorId};
        return jdbcTemplate.query(sql, LIST_SUMMARY_ROW_MAPPER, args);
    }

    // Arg order: [viewerId, viewerId, viewerId, limit]
    public List<ListSummary> findCommunitySummaries(long viewerId, int limit) {
        if (limit <= 0) {
            return List.of();
        }
        String sql = summarySelectSql()
                + "WHERE l.creator_id <> ? "
                + "GROUP BY l.id, u.name "
                + "HAVING COUNT(i.id) > 0 "
                + "ORDER BY l.created_at DESC, l.id DESC "
                + "LIMIT ?";
        Object[] args = {viewerId, viewerId, viewerId, limit};
        return jdbcTemplate.query(sql, LIST_SUMMARY_ROW_MAPPER, args);
    }

    // Arg order: [viewerId, viewerId, listId]
    public Optional<ListSummary> findSummaryById(long listId, long viewerId) {
        String sql = summarySelectSql()
                + "WHERE l.id = ? "
                + "GROUP BY l.id, u.name";
        Object[] args = {viewerId, viewerId, listId};
        List<ListSummary> rows = jdbcTemplate.query(sql, LIST_SUMMARY_ROW_MAPPER, args);
        return rows.stream().findFirst();
    }

    // Arg order: [viewerId, viewerId, listId]
    public List<ListItemView> findItems(long listId, long viewerId) {
        String sql = "SELECT i.id AS item_id, m.id AS media_id, m.title, m.poster_path, "
                + "m.release_year, m.media_type, i.rank_position, i.tier_label, "
                + watchedExpr("m.id") + " AS watched "
                + "FROM custom_list_items i "
                + "JOIN media_items m ON m.id = i.media_id "
                + "WHERE i.list_id = ? "
                + "ORDER BY i.rank_position ASC NULLS LAST, i.id ASC";
        Object[] args = {viewerId, viewerId, listId};
        return jdbcTemplate.query(sql, LIST_ITEM_VIEW_ROW_MAPPER, args);
    }

    // Arg order: [listId]
    public List<Long> findItemIdsInOrder(long listId) {
        String sql = "SELECT id FROM custom_list_items "
                + "WHERE list_id = ? "
                + "ORDER BY rank_position ASC NULLS LAST, id ASC";
        Object[] args = {listId};
        return jdbcTemplate.query(sql, (rs, rowNum) -> rs.getLong("id"), args);
    }

    // Arg order: [creatorId]
    public int countListsByCreator(long creatorId) {
        String sql = "SELECT COUNT(*)::int FROM custom_lists WHERE creator_id = ?";
        Object[] args = {creatorId};
        Integer count = jdbcTemplate.queryForObject(sql, Integer.class, args);
        return count != null ? count : 0;
    }

    // Arg order: [creatorId, title, listType]
    public Long createList(long creatorId, String title, String listType) {
        String sql = "INSERT INTO custom_lists (creator_id, title, list_type) "
                + "VALUES (?, ?, ?) RETURNING id";
        Object[] args = {creatorId, title, listType};
        return jdbcTemplate.queryForObject(sql, Long.class, args);
    }

    // Arg order: [listId, listId, mediaId, listId, ownerId, listId, listId, maxItems]
    public int addItem(long listId, long mediaId, long ownerId, int maxItems) {
        String sql = "INSERT INTO custom_list_items (list_id, media_id, rank_position, tier_label) "
                + "SELECT ?, m.id, "
                + "    (SELECT COALESCE(MAX(cli.rank_position), 0) + 1 "
                + "     FROM custom_list_items cli "
                + "     WHERE cli.list_id = ?), "
                + "    NULL "
                + "FROM media_items m "
                + "WHERE m.id = ? "
                + "  AND EXISTS (SELECT 1 FROM custom_lists l WHERE l.id = ? AND l.creator_id = ?) "
                + "  AND NOT EXISTS (SELECT 1 FROM custom_list_items cli "
                + "                  WHERE cli.list_id = ? AND cli.media_id = m.id) "
                + "  AND (SELECT COUNT(*) FROM custom_list_items cli WHERE cli.list_id = ?) < ?";
        Object[] args = {listId, listId, mediaId, listId, ownerId, listId, listId, maxItems};
        return jdbcTemplate.update(sql, args);
    }

    // Arg order: [listId, itemId, ownerId]
    public int removeItem(long listId, long itemId, long ownerId) {
        String sql = "DELETE FROM custom_list_items i "
                + "USING custom_lists l "
                + "WHERE i.list_id = l.id "
                + "  AND i.list_id = ? "
                + "  AND i.id = ? "
                + "  AND l.creator_id = ?";
        Object[] args = {listId, itemId, ownerId};
        return jdbcTemplate.update(sql, args);
    }

    // Arg order: [orderedItemIds (bigint[]), listId, ownerId]
    public int updateRankOrder(long listId, long ownerId, List<Long> orderedItemIds) {
        if (orderedItemIds == null || orderedItemIds.isEmpty()) {
            return 0;
        }
        List<Long> cleanIds = new ArrayList<>(orderedItemIds.size());
        for (Long id : orderedItemIds) {
            if (id != null) {
                cleanIds.add(id);
            }
        }
        if (cleanIds.isEmpty()) {
            return 0;
        }
        Long[] idArray = cleanIds.toArray(new Long[0]);

        String sql = "UPDATE custom_list_items i "
                + "SET rank_position = v.pos::int "
                + "FROM UNNEST(?::bigint[]) WITH ORDINALITY AS v(item_id, pos) "
                + "WHERE i.id = v.item_id "
                + "  AND i.list_id = ? "
                + "  AND EXISTS (SELECT 1 FROM custom_lists l WHERE l.id = i.list_id AND l.creator_id = ?)";
        return jdbcTemplate.update(sql, ps -> {
            ps.setArray(1, ps.getConnection().createArrayOf("bigint", idArray));
            ps.setLong(2, listId);
            ps.setLong(3, ownerId);
        });
    }

    // Arg order: [tierLabelOrNull (VARCHAR or NULL), listId, itemId, ownerId]
    public int setTier(long listId, long itemId, long ownerId, String tierLabelOrNull) {
        String sql = "UPDATE custom_list_items i "
                + "SET tier_label = ? "
                + "WHERE i.list_id = ? "
                + "  AND i.id = ? "
                + "  AND EXISTS (SELECT 1 FROM custom_lists l WHERE l.id = i.list_id AND l.creator_id = ?)";
        return jdbcTemplate.update(sql, ps -> {
            if (tierLabelOrNull == null) {
                ps.setNull(1, Types.VARCHAR);
            } else {
                ps.setString(1, tierLabelOrNull);
            }
            ps.setLong(2, listId);
            ps.setLong(3, itemId);
            ps.setLong(4, ownerId);
        });
    }

    // Arg order: [listId, ownerId]
    public int deleteList(long listId, long ownerId) {
        String sql = "DELETE FROM custom_lists WHERE id = ? AND creator_id = ?";
        Object[] args = {listId, ownerId};
        return jdbcTemplate.update(sql, args);
    }

    // Arg order: [newOwnerId, sourceListId]
    public Long cloneListHeader(long sourceListId, long newOwnerId) {
        String sql = "INSERT INTO custom_lists (creator_id, title, list_type) "
                + "SELECT ?, LEFT('Copy of ' || title, 150), list_type "
                + "FROM custom_lists "
                + "WHERE id = ? "
                + "RETURNING id";
        Object[] args = {newOwnerId, sourceListId};
        List<Long> ids = jdbcTemplate.query(sql, (rs, rowNum) -> rs.getLong("id"), args);
        return ids.isEmpty() ? null : ids.get(0);
    }

    // Arg order: [newListId, sourceListId]
    public int cloneListItems(long sourceListId, long newListId) {
        String sql = "INSERT INTO custom_list_items (list_id, media_id, rank_position, tier_label) "
                + "SELECT ?, media_id, rank_position, tier_label "
                + "FROM custom_list_items "
                + "WHERE list_id = ?";
        Object[] args = {newListId, sourceListId};
        return jdbcTemplate.update(sql, args);
    }

    // Arg order: [keywordPattern (%keyword%), listId, limit]
    public List<MediaOption> searchMediaNotInList(String keyword, long listId, int limit) {
        if (limit <= 0) {
            return List.of();
        }
        String pattern = "%" + (keyword == null ? "" : keyword.trim()) + "%";
        String sql = "SELECT m.id, m.title, m.release_year, m.poster_path, m.media_type "
                + "FROM media_items m "
                + "WHERE m.title ILIKE ? "
                + "  AND NOT EXISTS ("
                + "      SELECT 1 FROM custom_list_items i "
                + "      WHERE i.list_id = ? AND i.media_id = m.id"
                + "  ) "
                + "ORDER BY m.title ASC, m.id ASC "
                + "LIMIT ?";
        Object[] args = {pattern, listId, limit};
        return jdbcTemplate.query(sql, MEDIA_OPTION_ROW_MAPPER, args);
    }
}
