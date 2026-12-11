package com.cinecircle;

import com.cinecircle.model.MediaItem;
import com.cinecircle.repository.FeedRepository;
import com.cinecircle.repository.FeedRepository.FeedItem;
import com.cinecircle.repository.FeedRepository.PromptRow;
import com.cinecircle.repository.FeedRepository.ReplyItem;
import com.cinecircle.repository.MediaItemRepository;
import com.cinecircle.service.FeedService;
import com.cinecircle.service.FeedService.PromptCard;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FeedServiceTest {

    @Mock
    private FeedRepository feedRepository;

    @Mock
    private MediaItemRepository mediaItemRepository;

    private FeedService service;

    @BeforeEach
    void setUp() {
        service = new FeedService(feedRepository, mediaItemRepository);
    }

    @Test
    void feedAsksOnlyForOtherUsersReviews() {
        when(feedRepository.findRecentFeedItems(7L, FeedService.FEED_LIMIT)).thenReturn(List.of());

        List<FeedItem> feed = service.getFeed(7L);

        assertTrue(feed.isEmpty());
        verify(feedRepository).findRecentFeedItems(7L, FeedService.FEED_LIMIT);
    }

    @Test
    void feedKeepsNewestFirstAndCapsAtTwenty() {
        List<FeedItem> rows = new ArrayList<>();
        for (int i = 0; i < 25; i++) {
            rows.add(feedItem("Title " + i, LocalDateTime.of(2026, 1, 1, 12, 0).minusMinutes(i)));
        }
        when(feedRepository.findRecentFeedItems(1L, FeedService.FEED_LIMIT)).thenReturn(rows);

        List<FeedItem> feed = service.getFeed(1L);

        assertEquals(20, feed.size());
        assertEquals("Title 0", feed.get(0).getTitle());
        assertEquals("Title 19", feed.get(19).getTitle());
    }

    @Test
    void noteIsCutToAboutOneHundredAndFortyCharacters() {
        String note = "a".repeat(200);

        String shortNote = FeedService.shortNote(note);

        assertEquals(143, shortNote.length());
        assertTrue(shortNote.endsWith("..."));
        assertEquals("a".repeat(140) + "...", shortNote);
        assertNull(FeedService.shortNote("   "));
        assertEquals("Short one.", FeedService.shortNote("  Short one.  "));
    }

    @Test
    void repliesAreSortedByUpvotesThenNewest() {
        ReplyItem twoVotesOld = reply(1L, 2);
        ReplyItem twoVotesNew = reply(3L, 2);
        ReplyItem fiveVotes = reply(2L, 5);

        List<ReplyItem> sorted = service.sortedReplies(List.of(twoVotesOld, twoVotesNew, fiveVotes));

        assertEquals(2L, sorted.get(0).getId());
        assertEquals(3L, sorted.get(1).getId());
        assertEquals(1L, sorted.get(2).getId());
    }

    @Test
    void promptCardCountsRepliesAndPicksBestSuggestion() {
        PromptRow row = promptRow(5L);
        List<ReplyItem> replies = List.of(reply(10L, 1), reply(11L, 4), reply(12L, 4));
        when(feedRepository.findPrompts()).thenReturn(List.of(row));
        when(feedRepository.findRepliesByPromptId(5L)).thenReturn(replies);

        List<PromptCard> cards = service.getPromptCards();

        assertEquals(1, cards.size());
        assertEquals(3, cards.get(0).getReplyCount());
        assertEquals(12L, cards.get(0).getBestReply().getId());
        assertEquals("4 upvotes", cards.get(0).getBestReply().getUpvoteLabel());
    }

    @Test
    void promptWithoutRepliesHasNoBestSuggestion() {
        when(feedRepository.findPrompts()).thenReturn(List.of(promptRow(6L)));
        when(feedRepository.findRepliesByPromptId(6L)).thenReturn(List.of());

        List<PromptCard> cards = service.getPromptCards();

        assertEquals(0, cards.get(0).getReplyCount());
        assertNull(cards.get(0).getBestReply());
    }

    @Test
    void upvoteAddsOneToTheReply() {
        when(feedRepository.findPromptIdByReplyId(9L)).thenReturn(Optional.of(3L));
        when(feedRepository.incrementUpvote(9L)).thenReturn(1);

        Long promptId = service.promptIdForReply(9L);
        service.upvote(9L);

        assertEquals(3L, promptId);
        verify(feedRepository, times(1)).incrementUpvote(9L);
    }

    @Test
    void blankPromptIsRejectedAndNotSaved() {
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> service.createPrompt(1L, "   ", "Any"));

        assertEquals("Please write your question.", error.getMessage());
        verify(feedRepository, never()).insertPrompt(anyLong(), org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.any());
    }

    @Test
    void unknownVibeIsRejected() {
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> service.createPrompt(1L, "Something calm please", "Sleepy"));

        assertEquals("Please pick a vibe from the list.", error.getMessage());
    }

    @Test
    void missingTitleIsRejectedAndNotSaved() {
        when(feedRepository.findPromptById(1L)).thenReturn(Optional.of(promptRow(1L)));

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> service.addReply(1L, 2L, null, "Try this one"));

        assertEquals("Please pick a title from the list.", error.getMessage());
        verify(feedRepository, never()).insertReply(anyLong(), anyLong(), anyLong(),
                org.mockito.ArgumentMatchers.any());
    }

    @Test
    void unknownPromptIsRejected() {
        when(feedRepository.findPromptById(99L)).thenReturn(Optional.empty());

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> service.addReply(99L, 2L, 4L, "Try this one"));

        assertEquals("That request does not exist.", error.getMessage());
        verify(feedRepository, never()).insertReply(anyLong(), anyLong(), anyLong(),
                org.mockito.ArgumentMatchers.any());
    }

    @Test
    void replyIsSavedWithChosenCatalogTitle() {
        when(feedRepository.findPromptById(1L)).thenReturn(Optional.of(promptRow(1L)));
        MediaItem media = new MediaItem();
        media.setId(4L);
        media.setTitle("Arrival");
        when(mediaItemRepository.findById(4L)).thenReturn(Optional.of(media));
        when(feedRepository.insertReply(1L, 2L, 4L, "Fits the mood")).thenReturn(50L);

        service.addReply(1L, 2L, 4L, " Fits the mood ");

        verify(feedRepository).insertReply(1L, 2L, 4L, "Fits the mood");
    }

    @Test
    void upvoteLabelReadsWellAtZero() {
        assertEquals("No upvotes yet", FeedService.upvoteLabel(0));
        assertEquals("1 upvote", FeedService.upvoteLabel(1));
        assertEquals("3 upvotes", FeedService.upvoteLabel(3));
        assertFalse(FeedService.upvoteLabel(0).contains("0"));
    }

    private static FeedItem feedItem(String title, LocalDateTime createdAt) {
        FeedItem item = new FeedItem();
        item.setMediaId(1L);
        item.setTitle(title);
        item.setAuthorName("Noshin");
        item.setOverallScore(8.4);
        item.setWatchedDate(LocalDate.of(2026, 1, 1));
        item.setCreatedAt(createdAt);
        item.setReviewText("A note about " + title);
        return item;
    }

    private static ReplyItem reply(Long id, int upvotes) {
        ReplyItem reply = new ReplyItem();
        reply.setId(id);
        reply.setResponderName("Ayman");
        reply.setMediaId(4L);
        reply.setTitle("Arrival");
        reply.setUpvotes(upvotes);
        return reply;
    }

    private static PromptRow promptRow(Long id) {
        PromptRow row = new PromptRow();
        row.setId(id);
        row.setAuthorName("Akib");
        row.setPromptText("What should I watch tonight?");
        row.setCreatedAt(LocalDateTime.of(2026, 1, 1, 20, 0));
        return row;
    }
}
