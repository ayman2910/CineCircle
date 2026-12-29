package com.cinecircle.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * Explicit SQL repository for Feature F13 (friend activity feed and recommendation inbox).
 */
@Repository
public class FeedRepository {

    private final JdbcTemplate jdbcTemplate;

    public FeedRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    private static final RowMapper<FeedItem> FEED_ROW_MAPPER = (rs, rowNum) -> {
        FeedItem item = new FeedItem();
        item.setMediaId(rs.getLong("media_id"));
        item.setTitle(rs.getString("media_title"));
        item.setPosterPath(rs.getString("poster_path"));
        item.setAuthorName(rs.getString("author_name"));
        item.setOverallScore(rs.getDouble("overall_score"));
        Date watched = rs.getDate("watched_date");
        if (watched != null) {
            item.setWatchedDate(watched.toLocalDate());
        }
        Timestamp createdAt = rs.getTimestamp("created_at");
        if (createdAt != null) {
            item.setCreatedAt(createdAt.toLocalDateTime());
        }
        item.setReviewText(rs.getString("review_text"));
        return item;
    };

    private static final RowMapper<PromptRow> PROMPT_ROW_MAPPER = (rs, rowNum) -> {
        PromptRow row = new PromptRow();
        row.setId(rs.getLong("id"));
        row.setAuthorName(rs.getString("author_name"));
        row.setPromptText(rs.getString("prompt_text"));
        row.setDesiredVibe(rs.getString("desired_vibe"));
        Timestamp createdAt = rs.getTimestamp("created_at");
        if (createdAt != null) {
            row.setCreatedAt(createdAt.toLocalDateTime());
        }
        return row;
    };

    private static final RowMapper<ReplyItem> REPLY_ROW_MAPPER = (rs, rowNum) -> {
        ReplyItem reply = new ReplyItem();
        reply.setId(rs.getLong("id"));
        reply.setResponderName(rs.getString("responder_name"));
        reply.setMediaId(rs.getLong("media_id"));
        reply.setTitle(rs.getString("media_title"));
        reply.setPosterPath(rs.getString("poster_path"));
        reply.setCommentText(rs.getString("comment_text"));
        reply.setUpvotes(rs.getInt("upvotes"));
        return reply;
    };

    /**
     * Returns the newest reviews written by other users, joined with author and media details.
     */
    public List<FeedItem> findRecentFeedItems(Long excludeUserId, int limit) {
        String sql = "SELECT r.media_id, r.overall_score, r.review_text, r.watched_date, r.created_at, "
                + "u.name AS author_name, m.title AS media_title, m.poster_path "
                + "FROM reviews r "
                + "JOIN users u ON u.id = r.user_id "
                + "JOIN media_items m ON m.id = r.media_id "
                + "WHERE r.user_id <> ? "
                + "ORDER BY r.created_at DESC, r.id DESC "
                + "LIMIT ?";
        return jdbcTemplate.query(sql, FEED_ROW_MAPPER, excludeUserId, limit);
    }

    /**
     * Returns every recommendation prompt with its author name, newest first.
     */
    public List<PromptRow> findPrompts() {
        String sql = "SELECT p.id, p.prompt_text, p.desired_vibe, p.created_at, u.name AS author_name "
                + "FROM recommendation_prompts p "
                + "JOIN users u ON u.id = p.author_id "
                + "ORDER BY p.created_at DESC, p.id DESC";
        return jdbcTemplate.query(sql, PROMPT_ROW_MAPPER);
    }

    public Optional<PromptRow> findPromptById(Long promptId) {
        if (promptId == null) {
            return Optional.empty();
        }
        String sql = "SELECT p.id, p.prompt_text, p.desired_vibe, p.created_at, u.name AS author_name "
                + "FROM recommendation_prompts p "
                + "JOIN users u ON u.id = p.author_id "
                + "WHERE p.id = ?";
        return jdbcTemplate.query(sql, PROMPT_ROW_MAPPER, promptId).stream().findFirst();
    }

    /**
     * Returns the replies for one prompt, highest upvotes first, then newest first.
     * The replies table has no created_at column, so the id order stands in for time order.
     */
    public List<ReplyItem> findRepliesByPromptId(Long promptId) {
        if (promptId == null) {
            return List.of();
        }
        String sql = "SELECT rr.id, rr.comment_text, rr.upvotes, rr.suggested_media_id AS media_id, "
                + "u.name AS responder_name, m.title AS media_title, m.poster_path "
                + "FROM recommendation_replies rr "
                + "JOIN users u ON u.id = rr.responder_id "
                + "JOIN media_items m ON m.id = rr.suggested_media_id "
                + "WHERE rr.prompt_id = ? "
                + "ORDER BY rr.upvotes DESC, rr.id DESC";
        return jdbcTemplate.query(sql, REPLY_ROW_MAPPER, promptId);
    }

    public Long insertPrompt(Long authorId, String promptText, String desiredVibe) {
        String sql = "INSERT INTO recommendation_prompts (author_id, prompt_text, desired_vibe) "
                + "VALUES (?, ?, ?) RETURNING id";
        return jdbcTemplate.queryForObject(sql, Long.class, authorId, promptText, desiredVibe);
    }

    public Long insertReply(Long promptId, Long responderId, Long mediaId, String commentText) {
        String sql = "INSERT INTO recommendation_replies "
                + "(prompt_id, responder_id, suggested_media_id, comment_text, upvotes) "
                + "VALUES (?, ?, ?, ?, 0) RETURNING id";
        return jdbcTemplate.queryForObject(sql, Long.class, promptId, responderId, mediaId, commentText);
    }

    public Optional<Long> findPromptIdByReplyId(Long replyId) {
        if (replyId == null) {
            return Optional.empty();
        }
        List<Long> ids = jdbcTemplate.query(
                "SELECT prompt_id FROM recommendation_replies WHERE id = ?",
                (rs, rowNum) -> rs.getLong("prompt_id"),
                replyId);
        return ids.stream().findFirst();
    }

    public int incrementUpvote(Long replyId) {
        if (replyId == null) {
            return 0;
        }
        return jdbcTemplate.update(
                "UPDATE recommendation_replies SET upvotes = upvotes + 1 WHERE id = ?",
                replyId);
    }

    public static class FeedItem {
        private Long mediaId;
        private String title;
        private String posterPath;
        private String authorName;
        private double overallScore;
        private LocalDate watchedDate;
        private LocalDateTime createdAt;
        private String reviewText;
        private String shortNote;

        public Long getMediaId() { return mediaId; }
        public void setMediaId(Long mediaId) { this.mediaId = mediaId; }

        public String getTitle() { return title; }
        public void setTitle(String title) { this.title = title; }

        public String getPosterPath() { return posterPath; }
        public void setPosterPath(String posterPath) { this.posterPath = posterPath; }

        public String getAuthorName() { return authorName; }
        public void setAuthorName(String authorName) { this.authorName = authorName; }

        public double getOverallScore() { return overallScore; }
        public void setOverallScore(double overallScore) { this.overallScore = overallScore; }

        public LocalDate getWatchedDate() { return watchedDate; }
        public void setWatchedDate(LocalDate watchedDate) { this.watchedDate = watchedDate; }

        public LocalDateTime getCreatedAt() { return createdAt; }
        public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }

        public String getReviewText() { return reviewText; }
        public void setReviewText(String reviewText) { this.reviewText = reviewText; }

        public String getShortNote() { return shortNote; }
        public void setShortNote(String shortNote) { this.shortNote = shortNote; }
    }

    public static class PromptRow {
        private Long id;
        private String authorName;
        private String promptText;
        private String desiredVibe;
        private LocalDateTime createdAt;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }

        public String getAuthorName() { return authorName; }
        public void setAuthorName(String authorName) { this.authorName = authorName; }

        public String getPromptText() { return promptText; }
        public void setPromptText(String promptText) { this.promptText = promptText; }

        public String getDesiredVibe() { return desiredVibe; }
        public void setDesiredVibe(String desiredVibe) { this.desiredVibe = desiredVibe; }

        public LocalDateTime getCreatedAt() { return createdAt; }
        public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    }

    public static class ReplyItem {
        private Long id;
        private String responderName;
        private Long mediaId;
        private String title;
        private String posterPath;
        private String commentText;
        private int upvotes;
        private String upvoteLabel;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }

        public String getResponderName() { return responderName; }
        public void setResponderName(String responderName) { this.responderName = responderName; }

        public Long getMediaId() { return mediaId; }
        public void setMediaId(Long mediaId) { this.mediaId = mediaId; }

        public String getTitle() { return title; }
        public void setTitle(String title) { this.title = title; }

        public String getPosterPath() { return posterPath; }
        public void setPosterPath(String posterPath) { this.posterPath = posterPath; }

        public String getCommentText() { return commentText; }
        public void setCommentText(String commentText) { this.commentText = commentText; }

        public int getUpvotes() { return upvotes; }
        public void setUpvotes(int upvotes) { this.upvotes = upvotes; }

        public String getUpvoteLabel() { return upvoteLabel; }
        public void setUpvoteLabel(String upvoteLabel) { this.upvoteLabel = upvoteLabel; }
    }
}
