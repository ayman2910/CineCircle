package com.cinecircle.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Date;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * Explicit SQL repository for Feature F14 (buddy watch requests).
 *
 * The buddy_watches table is locked (schema.sql). It holds:
 * id, sender_id, receiver_id, media_id, deadline, status, is_comparison_unlocked.
 * There is no created_at column, so rows are ordered by id (newest id last).
 * The status column uses PROPOSED, ACCEPTED and DECLINED.
 */
@Repository
public class BuddyWatchRepository {

    public static final String STATUS_PROPOSED = "PROPOSED";
    public static final String STATUS_ACCEPTED = "ACCEPTED";
    public static final String STATUS_DECLINED = "DECLINED";

    private final JdbcTemplate jdbcTemplate;

    public BuddyWatchRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    private static final String SELECT_BASE =
            "SELECT b.id, b.sender_id, b.receiver_id, b.media_id, b.deadline, b.status, "
            + "s.name AS sender_name, r.name AS receiver_name, "
            + "m.title AS media_title, m.poster_path "
            + "FROM buddy_watches b "
            + "JOIN users s ON s.id = b.sender_id "
            + "JOIN users r ON r.id = b.receiver_id "
            + "JOIN media_items m ON m.id = b.media_id ";

    private static final RowMapper<BuddyWatchRow> ROW_MAPPER = (rs, rowNum) -> {
        BuddyWatchRow row = new BuddyWatchRow();
        row.setId(rs.getLong("id"));
        row.setSenderId(rs.getLong("sender_id"));
        row.setSenderName(rs.getString("sender_name"));
        row.setReceiverId(rs.getLong("receiver_id"));
        row.setReceiverName(rs.getString("receiver_name"));
        row.setMediaId(rs.getLong("media_id"));
        row.setTitle(rs.getString("media_title"));
        row.setPosterPath(rs.getString("poster_path"));
        Date deadline = rs.getDate("deadline");
        if (deadline != null) {
            row.setDeadline(deadline.toLocalDate());
        }
        row.setStatus(rs.getString("status"));
        row.setComparisonUnlocked(rs.getBoolean("is_comparison_unlocked"));
        return row;
    };

    /**
     * Returns every request that the user sent or received, newest first.
     */
    public List<BuddyWatchRow> findForUser(Long userId) {
        if (userId == null) {
            return List.of();
        }
        String sql = SELECT_BASE
                + "WHERE b.sender_id = ? OR b.receiver_id = ? "
                + "ORDER BY b.id DESC";
        return jdbcTemplate.query(sql, ROW_MAPPER, userId, userId);
    }

    public Optional<BuddyWatchRow> findById(Long watchId) {
        if (watchId == null) {
            return Optional.empty();
        }
        String sql = SELECT_BASE + "WHERE b.id = ?";
        return jdbcTemplate.query(sql, ROW_MAPPER, watchId).stream().findFirst();
    }

    /**
     * True when these two members already have a request for this title, in either direction.
     */
    public boolean existsForPair(Long firstUserId, Long secondUserId, Long mediaId) {
        if (firstUserId == null || secondUserId == null || mediaId == null) {
            return false;
        }
        String sql = "SELECT COUNT(*) FROM buddy_watches "
                + "WHERE media_id = ? "
                + "AND ((sender_id = ? AND receiver_id = ?) OR (sender_id = ? AND receiver_id = ?))";
        Integer count = jdbcTemplate.queryForObject(sql, Integer.class,
                mediaId, firstUserId, secondUserId, secondUserId, firstUserId);
        return count != null && count > 0;
    }

    /**
     * Saves one new request. The table default status is PROPOSED; it is set here as well.
     */
    public Long insert(Long senderId, Long receiverId, Long mediaId, LocalDate deadline) {
        String sql = "INSERT INTO buddy_watches (sender_id, receiver_id, media_id, deadline, status) "
                + "VALUES (?, ?, ?, ?, 'PROPOSED') RETURNING id";
        return jdbcTemplate.queryForObject(sql, Long.class, senderId, receiverId, mediaId,
                deadline == null ? null : Date.valueOf(deadline));
    }

    /**
     * Changes the status of one request. Returns the number of changed rows.
     */
    public int updateStatus(Long watchId, String status) {
        if (watchId == null || status == null) {
            return 0;
        }
        return jdbcTemplate.update("UPDATE buddy_watches SET status = ? WHERE id = ?", status, watchId);
    }

    /**
     * One row of buddy_watches with the names and film details joined in.
     * The display fields below are filled by the service.
     */
    public static class BuddyWatchRow {
        private Long id;
        private Long senderId;
        private String senderName;
        private Long receiverId;
        private String receiverName;
        private Long mediaId;
        private String title;
        private String posterPath;
        private LocalDate deadline;
        private String status;
        private boolean comparisonUnlocked;

        private String otherName;
        private String statusLabel;
        private String deadlineLabel;
        private String posterUrl;
        private boolean sentByMe;
        private boolean received;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }

        public Long getSenderId() { return senderId; }
        public void setSenderId(Long senderId) { this.senderId = senderId; }

        public String getSenderName() { return senderName; }
        public void setSenderName(String senderName) { this.senderName = senderName; }

        public Long getReceiverId() { return receiverId; }
        public void setReceiverId(Long receiverId) { this.receiverId = receiverId; }

        public String getReceiverName() { return receiverName; }
        public void setReceiverName(String receiverName) { this.receiverName = receiverName; }

        public Long getMediaId() { return mediaId; }
        public void setMediaId(Long mediaId) { this.mediaId = mediaId; }

        public String getTitle() { return title; }
        public void setTitle(String title) { this.title = title; }

        public String getPosterPath() { return posterPath; }
        public void setPosterPath(String posterPath) { this.posterPath = posterPath; }

        public LocalDate getDeadline() { return deadline; }
        public void setDeadline(LocalDate deadline) { this.deadline = deadline; }

        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }

        public boolean isComparisonUnlocked() { return comparisonUnlocked; }
        public void setComparisonUnlocked(boolean comparisonUnlocked) {
            this.comparisonUnlocked = comparisonUnlocked;
        }

        public String getOtherName() { return otherName; }
        public void setOtherName(String otherName) { this.otherName = otherName; }

        public String getStatusLabel() { return statusLabel; }
        public void setStatusLabel(String statusLabel) { this.statusLabel = statusLabel; }

        public String getDeadlineLabel() { return deadlineLabel; }
        public void setDeadlineLabel(String deadlineLabel) { this.deadlineLabel = deadlineLabel; }

        public String getPosterUrl() { return posterUrl; }
        public void setPosterUrl(String posterUrl) { this.posterUrl = posterUrl; }

        public boolean isSentByMe() { return sentByMe; }
        public void setSentByMe(boolean sentByMe) { this.sentByMe = sentByMe; }

        public boolean isReceived() { return received; }
        public void setReceived(boolean received) { this.received = received; }

        public boolean isPending() { return STATUS_PROPOSED.equals(status); }

        public boolean isAccepted() { return STATUS_ACCEPTED.equals(status); }

        public boolean isDeclined() { return STATUS_DECLINED.equals(status); }
    }
}
