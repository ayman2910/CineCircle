package com.cinecircle.service;

import com.cinecircle.model.MediaItem;
import com.cinecircle.repository.FeedRepository;
import com.cinecircle.repository.FeedRepository.FeedItem;
import com.cinecircle.repository.FeedRepository.PromptRow;
import com.cinecircle.repository.FeedRepository.ReplyItem;
import com.cinecircle.repository.MediaItemRepository;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Business rules for Feature F13 (friend activity feed and recommendation inbox).
 */
@Service
public class FeedService {

    public static final int FEED_LIMIT = 20;
    public static final int NOTE_LIMIT = 140;
    public static final int TEXT_LIMIT = 500;
    public static final String ANY_VIBE = "Any";
    public static final List<String> VIBES = List.of(
            ANY_VIBE, "Funny", "Sad", "Scary", "Thrilling", "Cozy", "Mind-bending", "Epic");

    private static final Comparator<ReplyItem> BEST_REPLY_ORDER =
            Comparator.comparingInt(ReplyItem::getUpvotes).reversed()
                    .thenComparing(ReplyItem::getId, Comparator.reverseOrder());

    private final FeedRepository feedRepository;
    private final MediaItemRepository mediaItemRepository;

    public FeedService(FeedRepository feedRepository, MediaItemRepository mediaItemRepository) {
        this.feedRepository = feedRepository;
        this.mediaItemRepository = mediaItemRepository;
    }

    public FeedPage getFeedPage(Long currentUserId) {
        List<FeedItem> feed = getFeed(currentUserId);
        List<PromptCard> prompts = getPromptCards();
        return new FeedPage(feed, prompts);
    }

    /**
     * Returns the 20 newest reviews from other users, newest first, with the note cut short.
     */
    public List<FeedItem> getFeed(Long currentUserId) {
        if (currentUserId == null) {
            return List.of();
        }
        List<FeedItem> items = new ArrayList<>(
                feedRepository.findRecentFeedItems(currentUserId, FEED_LIMIT));
        items.sort(Comparator.comparing(FeedItem::getCreatedAt,
                Comparator.nullsLast(Comparator.<LocalDateTime>reverseOrder())));
        if (items.size() > FEED_LIMIT) {
            items = new ArrayList<>(items.subList(0, FEED_LIMIT));
        }
        for (FeedItem item : items) {
            item.setShortNote(shortNote(item.getReviewText()));
        }
        return items;
    }

    /**
     * Returns every prompt with its reply count and best suggestion (most upvotes).
     */
    public List<PromptCard> getPromptCards() {
        List<PromptCard> cards = new ArrayList<>();
        for (PromptRow row : feedRepository.findPrompts()) {
            List<ReplyItem> replies = getReplies(row.getId());
            cards.add(new PromptCard(row, replies.size(), bestReply(replies)));
        }
        return cards;
    }

    public PromptRow getPrompt(Long promptId) {
        if (promptId == null) {
            throw new IllegalArgumentException("That request does not exist.");
        }
        return feedRepository.findPromptById(promptId)
                .orElseThrow(() -> new IllegalArgumentException("That request does not exist."));
    }

    /**
     * Returns the replies of one prompt, highest upvotes first, then newest first.
     */
    public List<ReplyItem> getReplies(Long promptId) {
        List<ReplyItem> replies = new ArrayList<>(feedRepository.findRepliesByPromptId(promptId));
        replies.sort(BEST_REPLY_ORDER);
        for (ReplyItem reply : replies) {
            reply.setUpvoteLabel(upvoteLabel(reply.getUpvotes()));
        }
        return replies;
    }

    public List<ReplyItem> sortedReplies(List<ReplyItem> replies) {
        List<ReplyItem> copy = new ArrayList<>(replies == null ? List.of() : replies);
        copy.sort(BEST_REPLY_ORDER);
        return copy;
    }

    public ReplyItem bestReply(List<ReplyItem> replies) {
        List<ReplyItem> sorted = sortedReplies(replies);
        return sorted.isEmpty() ? null : sorted.get(0);
    }

    public int replyCount(List<ReplyItem> replies) {
        return replies == null ? 0 : replies.size();
    }

    public List<MediaItem> getCatalog() {
        List<MediaItem> items = new ArrayList<>(mediaItemRepository.findAll());
        items.sort(Comparator.comparing(
                item -> item.getTitle() == null ? "" : item.getTitle(),
                String.CASE_INSENSITIVE_ORDER));
        return items;
    }

    public List<String> getVibes() {
        return VIBES;
    }

    /**
     * Saves one prompt and returns its new id.
     */
    public Long createPrompt(Long authorId, String promptText, String vibe) {
        String text = promptText == null ? "" : promptText.trim();
        if (text.isEmpty()) {
            throw new IllegalArgumentException("Please write your question.");
        }
        if (text.length() > TEXT_LIMIT) {
            throw new IllegalArgumentException(
                    "Your question is too long. Keep it under " + TEXT_LIMIT + " characters.");
        }
        return feedRepository.insertPrompt(authorId, text, normalizeVibe(vibe));
    }

    /**
     * Saves one reply on a prompt. Nothing is saved when a value is not valid.
     */
    public void addReply(Long promptId, Long responderId, Long mediaId, String comment) {
        getPrompt(promptId);
        if (mediaId == null || mediaItemRepository.findById(mediaId).isEmpty()) {
            throw new IllegalArgumentException("Please pick a title from the list.");
        }
        String text = comment == null ? "" : comment.trim();
        if (text.length() > TEXT_LIMIT) {
            throw new IllegalArgumentException(
                    "Your comment is too long. Keep it under " + TEXT_LIMIT + " characters.");
        }
        feedRepository.insertReply(promptId, responderId, mediaId, text.isEmpty() ? null : text);
    }

    /**
     * Returns the prompt that holds the reply, so the page can go back to it.
     */
    public Long promptIdForReply(Long replyId) {
        if (replyId == null) {
            throw new IllegalArgumentException("That reply does not exist.");
        }
        return feedRepository.findPromptIdByReplyId(replyId)
                .orElseThrow(() -> new IllegalArgumentException("That reply does not exist."));
    }

    public void upvote(Long replyId) {
        int updated = feedRepository.incrementUpvote(replyId);
        if (updated == 0) {
            throw new IllegalArgumentException("That reply does not exist.");
        }
    }

    public String normalizeVibe(String vibe) {
        if (vibe == null || vibe.isBlank()) {
            return null;
        }
        String trimmed = vibe.trim();
        for (String allowed : VIBES) {
            if (allowed.equalsIgnoreCase(trimmed)) {
                return ANY_VIBE.equals(allowed) ? null : allowed;
            }
        }
        throw new IllegalArgumentException("Please pick a vibe from the list.");
    }

    public static String shortNote(String note) {
        if (note == null) {
            return null;
        }
        String trimmed = note.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() <= NOTE_LIMIT) {
            return trimmed;
        }
        return trimmed.substring(0, NOTE_LIMIT).trim() + "...";
    }

    public static String upvoteLabel(int upvotes) {
        if (upvotes <= 0) {
            return "No upvotes yet";
        }
        return upvotes + (upvotes == 1 ? " upvote" : " upvotes");
    }

    /**
     * Data for the /social page.
     */
    public static class FeedPage {
        private final List<FeedItem> feed;
        private final List<PromptCard> prompts;

        public FeedPage(List<FeedItem> feed, List<PromptCard> prompts) {
            this.feed = feed;
            this.prompts = prompts;
        }

        public List<FeedItem> getFeed() { return feed; }
        public List<PromptCard> getPrompts() { return prompts; }
        public int getFeedCount() { return feed == null ? 0 : feed.size(); }
        public int getPromptCount() { return prompts == null ? 0 : prompts.size(); }
    }

    /**
     * One prompt with its reply count and best suggestion.
     */
    public static class PromptCard {
        private final PromptRow prompt;
        private final int replyCount;
        private final ReplyItem bestReply;

        public PromptCard(PromptRow prompt, int replyCount, ReplyItem bestReply) {
            this.prompt = prompt;
            this.replyCount = replyCount;
            this.bestReply = bestReply;
        }

        public PromptRow getPrompt() { return prompt; }
        public int getReplyCount() { return replyCount; }
        public ReplyItem getBestReply() { return bestReply; }
    }
}
