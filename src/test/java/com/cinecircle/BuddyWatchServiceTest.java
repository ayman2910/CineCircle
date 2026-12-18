package com.cinecircle;

import com.cinecircle.model.MediaItem;
import com.cinecircle.model.User;
import com.cinecircle.repository.BuddyWatchRepository;
import com.cinecircle.repository.BuddyWatchRepository.BuddyWatchRow;
import com.cinecircle.repository.MediaItemRepository;
import com.cinecircle.repository.UserRepository;
import com.cinecircle.service.BuddyWatchService;
import com.cinecircle.service.BuddyWatchService.BuddyWatchPage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BuddyWatchServiceTest {

    @Mock
    private BuddyWatchRepository buddyWatchRepository;

    @Mock
    private MediaItemRepository mediaItemRepository;

    @Mock
    private UserRepository userRepository;

    private BuddyWatchService service;

    @BeforeEach
    void setUp() {
        service = new BuddyWatchService(buddyWatchRepository, mediaItemRepository, userRepository);
    }

    @Test
    void pageSplitsSentAndReceived() {
        when(buddyWatchRepository.findForUser(1L)).thenReturn(List.of(
                request(10L, 1L, 2L, "PROPOSED"),
                request(11L, 3L, 1L, "ACCEPTED")));

        BuddyWatchPage page = service.getPage(1L);

        assertEquals(1, page.getSentCount());
        assertEquals(1, page.getReceivedCount());
        assertEquals(10L, page.getSent().get(0).getId());
        assertEquals(11L, page.getReceived().get(0).getId());
    }

    @Test
    void sentRowShowsTheReceiverName() {
        when(buddyWatchRepository.findForUser(1L)).thenReturn(List.of(request(10L, 1L, 2L, "PROPOSED")));

        BuddyWatchRow row = service.getPage(1L).getSent().get(0);

        assertTrue(row.isSentByMe());
        assertFalse(row.isReceived());
        assertEquals("Receiver Name", row.getOtherName());
        assertEquals("Waiting for reply", row.getStatusLabel());
    }

    @Test
    void receivedRowShowsTheSenderName() {
        when(buddyWatchRepository.findForUser(2L)).thenReturn(List.of(request(10L, 1L, 2L, "PROPOSED")));

        BuddyWatchRow row = service.getPage(2L).getReceived().get(0);

        assertFalse(row.isSentByMe());
        assertTrue(row.isReceived());
        assertEquals("Sender Name", row.getOtherName());
    }

    @Test
    void requestToYourselfIsRejectedAndNotSaved() {
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> service.sendRequest(1L, 1L, 4L, null));

        assertEquals("You cannot send a request to yourself.", error.getMessage());
        verify(buddyWatchRepository, never()).insert(anyLong(), anyLong(), anyLong(), any());
    }

    @Test
    void missingMemberIsRejected() {
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> service.sendRequest(1L, null, 4L, null));

        assertEquals("Please pick a member to watch with.", error.getMessage());
        verify(buddyWatchRepository, never()).insert(anyLong(), anyLong(), anyLong(), any());
    }

    @Test
    void unknownMemberIsRejected() {
        when(userRepository.findById(99L)).thenReturn(Optional.empty());

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> service.sendRequest(1L, 99L, 4L, null));

        assertEquals("That member does not exist.", error.getMessage());
        verify(buddyWatchRepository, never()).insert(anyLong(), anyLong(), anyLong(), any());
    }

    @Test
    void missingTitleIsRejected() {
        when(userRepository.findById(2L)).thenReturn(Optional.of(user(2L, "Noshin")));
        when(mediaItemRepository.findById(4L)).thenReturn(Optional.empty());

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> service.sendRequest(1L, 2L, 4L, null));

        assertEquals("Please pick a title from the list.", error.getMessage());
        verify(buddyWatchRepository, never()).insert(anyLong(), anyLong(), anyLong(), any());
    }

    @Test
    void sameRequestTwiceIsRejected() {
        when(userRepository.findById(2L)).thenReturn(Optional.of(user(2L, "Noshin")));
        when(mediaItemRepository.findById(4L)).thenReturn(Optional.of(media(4L, "Arrival")));
        when(buddyWatchRepository.existsForPair(1L, 2L, 4L)).thenReturn(true);

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> service.sendRequest(1L, 2L, 4L, null));

        assertEquals("You already asked this member for this title.", error.getMessage());
        verify(buddyWatchRepository, never()).insert(anyLong(), anyLong(), anyLong(), any());
    }

    @Test
    void badDateIsRejected() {
        when(userRepository.findById(2L)).thenReturn(Optional.of(user(2L, "Noshin")));
        when(mediaItemRepository.findById(4L)).thenReturn(Optional.of(media(4L, "Arrival")));

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> service.sendRequest(1L, 2L, 4L, "12/01/2027"));

        assertEquals("Please pick a valid date, or leave it empty.", error.getMessage());
        verify(buddyWatchRepository, never()).insert(anyLong(), anyLong(), anyLong(), any());
    }

    @Test
    void validRequestIsSavedWithTheDate() {
        when(userRepository.findById(2L)).thenReturn(Optional.of(user(2L, "Noshin")));
        when(mediaItemRepository.findById(4L)).thenReturn(Optional.of(media(4L, "Arrival")));
        when(buddyWatchRepository.existsForPair(1L, 2L, 4L)).thenReturn(false);
        when(buddyWatchRepository.insert(1L, 2L, 4L, LocalDate.of(2027, 1, 12))).thenReturn(30L);

        Long id = service.sendRequest(1L, 2L, 4L, " 2027-01-12 ");

        assertEquals(30L, id);
        verify(buddyWatchRepository).insert(1L, 2L, 4L, LocalDate.of(2027, 1, 12));
    }

    @Test
    void emptyDateIsSavedAsNull() {
        when(userRepository.findById(2L)).thenReturn(Optional.of(user(2L, "Noshin")));
        when(mediaItemRepository.findById(4L)).thenReturn(Optional.of(media(4L, "Arrival")));
        when(buddyWatchRepository.existsForPair(1L, 2L, 4L)).thenReturn(false);
        when(buddyWatchRepository.insert(1L, 2L, 4L, null)).thenReturn(31L);

        service.sendRequest(1L, 2L, 4L, "   ");

        verify(buddyWatchRepository).insert(1L, 2L, 4L, null);
        assertNull(service.parseDeadline(null));
    }

    @Test
    void receiverAcceptsTheRequest() {
        when(buddyWatchRepository.findById(10L)).thenReturn(Optional.of(request(10L, 1L, 2L, "PROPOSED")));

        service.accept(10L, 2L);

        verify(buddyWatchRepository).updateStatus(10L, "ACCEPTED");
    }

    @Test
    void receiverDeclinesTheRequest() {
        when(buddyWatchRepository.findById(10L)).thenReturn(Optional.of(request(10L, 1L, 2L, "PROPOSED")));

        service.decline(10L, 2L);

        verify(buddyWatchRepository).updateStatus(10L, "DECLINED");
    }

    @Test
    void senderCannotAnswerTheOwnRequest() {
        when(buddyWatchRepository.findById(10L)).thenReturn(Optional.of(request(10L, 1L, 2L, "PROPOSED")));

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> service.accept(10L, 1L));

        assertEquals("Only the invited member can answer this request.", error.getMessage());
        verify(buddyWatchRepository, never()).updateStatus(anyLong(), anyString());
    }

    @Test
    void answeredRequestCannotBeAnsweredAgain() {
        when(buddyWatchRepository.findById(10L)).thenReturn(Optional.of(request(10L, 1L, 2L, "ACCEPTED")));

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> service.decline(10L, 2L));

        assertEquals("This request is already answered.", error.getMessage());
        verify(buddyWatchRepository, never()).updateStatus(anyLong(), anyString());
    }

    @Test
    void unknownRequestIsRejected() {
        when(buddyWatchRepository.findById(99L)).thenReturn(Optional.empty());

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> service.accept(99L, 2L));

        assertEquals("That request does not exist.", error.getMessage());
        verify(buddyWatchRepository, never()).updateStatus(anyLong(), anyString());
    }

    @Test
    void statusLabelsReadWell() {
        assertEquals("Waiting for reply", BuddyWatchService.statusLabel("PROPOSED"));
        assertEquals("Watching together", BuddyWatchService.statusLabel("ACCEPTED"));
        assertEquals("Declined", BuddyWatchService.statusLabel("DECLINED"));
    }

    @Test
    void deadlineAndPosterLabels() {
        assertTrue(BuddyWatchService.deadlineLabel(null).contains("No watch-by date"));
        assertTrue(BuddyWatchService.deadlineLabel(LocalDate.of(2027, 1, 12)).startsWith("Watch by "));
        assertEquals("https://image.tmdb.org/t/p/w500/abc.jpg",
                BuddyWatchService.posterUrl("/abc.jpg"));
        assertEquals("https://image.tmdb.org/t/p/w500/abc.jpg",
                BuddyWatchService.posterUrl("abc.jpg"));
        assertNull(BuddyWatchService.posterUrl(" "));
    }

    @Test
    void otherMembersLeaveOutTheCurrentUserAndAreSorted() {
        when(userRepository.findAll()).thenReturn(List.of(
                user(1L, "Akib"), user(3L, "Noshin"), user(2L, "ayman")));

        List<User> members = service.getOtherMembers(1L);

        assertEquals(2, members.size());
        assertEquals("ayman", members.get(0).getName());
        assertEquals("Noshin", members.get(1).getName());
    }

    private static BuddyWatchRow request(Long id, Long senderId, Long receiverId, String status) {
        BuddyWatchRow row = new BuddyWatchRow();
        row.setId(id);
        row.setSenderId(senderId);
        row.setSenderName("Sender Name");
        row.setReceiverId(receiverId);
        row.setReceiverName("Receiver Name");
        row.setMediaId(4L);
        row.setTitle("Arrival");
        row.setPosterPath("/abc.jpg");
        row.setStatus(status);
        return row;
    }

    private static User user(Long id, String name) {
        User user = new User();
        user.setId(id);
        user.setName(name);
        return user;
    }

    private static MediaItem media(Long id, String title) {
        MediaItem item = new MediaItem();
        item.setId(id);
        item.setTitle(title);
        return item;
    }
}
