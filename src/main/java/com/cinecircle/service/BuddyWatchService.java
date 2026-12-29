package com.cinecircle.service;

import com.cinecircle.model.MediaItem;
import com.cinecircle.model.User;
import com.cinecircle.repository.BuddyWatchRepository;
import com.cinecircle.repository.BuddyWatchRepository.BuddyWatchRow;
import com.cinecircle.repository.MediaItemRepository;
import com.cinecircle.repository.UserRepository;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Rules for Feature F14 (buddy watch requests).
 *
 * The buddy_watches table has its own status column, so the status lives in the
 * database: PROPOSED, ACCEPTED or DECLINED. Nothing is stored in the app layer.
 */
@Service
public class BuddyWatchService {

    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("dd MMM yyyy");
    private static final String POSTER_PREFIX = "https://image.tmdb.org/t/p/w500";

    private final BuddyWatchRepository buddyWatchRepository;
    private final MediaItemRepository mediaItemRepository;
    private final UserRepository userRepository;

    public BuddyWatchService(BuddyWatchRepository buddyWatchRepository,
                             MediaItemRepository mediaItemRepository,
                             UserRepository userRepository) {
        this.buddyWatchRepository = buddyWatchRepository;
        this.mediaItemRepository = mediaItemRepository;
        this.userRepository = userRepository;
    }

    /**
     * Data for the /buddy-watch page: the requests this user sent and received.
     */
    public BuddyWatchPage getPage(Long currentUserId) {
        List<BuddyWatchRow> sent = new ArrayList<>();
        List<BuddyWatchRow> received = new ArrayList<>();
        for (BuddyWatchRow row : buddyWatchRepository.findForUser(currentUserId)) {
            decorate(row, currentUserId);
            if (row.isSentByMe()) {
                sent.add(row);
            } else {
                received.add(row);
            }
        }
        return new BuddyWatchPage(sent, received);
    }

    public BuddyWatchRow getRequest(Long watchId) {
        if (watchId == null) {
            throw new IllegalArgumentException("That request does not exist.");
        }
        return buddyWatchRepository.findById(watchId)
                .orElseThrow(() -> new IllegalArgumentException("That request does not exist."));
    }

    /**
     * Every other member, sorted by name, for the "Ask a buddy" dropdown.
     */
    public List<User> getOtherMembers(Long currentUserId) {
        List<User> members = new ArrayList<>();
        for (User user : userRepository.findAll()) {
            if (user.getId() != null && !user.getId().equals(currentUserId)) {
                members.add(user);
            }
        }
        members.sort(Comparator.comparing(
                user -> user.getName() == null ? "" : user.getName(),
                String.CASE_INSENSITIVE_ORDER));
        return members;
    }

    /**
     * Every title in the catalog, sorted by title, for the film dropdown.
     */
    public List<MediaItem> getCatalog() {
        List<MediaItem> items = new ArrayList<>(mediaItemRepository.findAll());
        items.sort(Comparator.comparing(
                item -> item.getTitle() == null ? "" : item.getTitle(),
                String.CASE_INSENSITIVE_ORDER));
        return items;
    }

    /**
     * Sends one request and returns its id. Nothing is saved when a value is not valid.
     */
    public Long sendRequest(Long senderId, Long receiverId, Long mediaId, String deadline) {
        if (receiverId == null) {
            throw new IllegalArgumentException("Please pick a member to watch with.");
        }
        if (receiverId.equals(senderId)) {
            throw new IllegalArgumentException("You cannot send a request to yourself.");
        }
        if (userRepository.findById(receiverId).isEmpty()) {
            throw new IllegalArgumentException("That member does not exist.");
        }
        if (mediaId == null || mediaItemRepository.findById(mediaId).isEmpty()) {
            throw new IllegalArgumentException("Please pick a title from the list.");
        }
        LocalDate watchBy = parseDeadline(deadline);
        if (buddyWatchRepository.existsForPair(senderId, receiverId, mediaId)) {
            throw new IllegalArgumentException("You already asked this member for this title.");
        }
        return buddyWatchRepository.insert(senderId, receiverId, mediaId, watchBy);
    }

    /**
     * The receiver accepts a request. Only a request that is still waiting can be answered.
     */
    public void accept(Long watchId, Long currentUserId) {
        answer(watchId, currentUserId, BuddyWatchRepository.STATUS_ACCEPTED);
    }

    public void decline(Long watchId, Long currentUserId) {
        answer(watchId, currentUserId, BuddyWatchRepository.STATUS_DECLINED);
    }

    private void answer(Long watchId, Long currentUserId, String newStatus) {
        BuddyWatchRow row = getRequest(watchId);
        if (!row.getReceiverId().equals(currentUserId)) {
            throw new IllegalArgumentException("Only the invited member can answer this request.");
        }
        if (!row.isPending()) {
            throw new IllegalArgumentException("This request is already answered.");
        }
        buddyWatchRepository.updateStatus(watchId, newStatus);
    }

    /**
     * Turns the typed date into a date, or null when the field is empty.
     */
    public LocalDate parseDeadline(String deadline) {
        if (deadline == null || deadline.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(deadline.trim());
        } catch (DateTimeParseException ex) {
            throw new IllegalArgumentException("Please pick a valid date, or leave it empty.");
        }
    }

    /**
     * Fills the display values of one row for one viewer.
     */
    public void decorate(BuddyWatchRow row, Long currentUserId) {
        boolean sentByMe = row.getSenderId() != null && row.getSenderId().equals(currentUserId);
        row.setSentByMe(sentByMe);
        row.setReceived(!sentByMe);
        row.setOtherName(sentByMe ? row.getReceiverName() : row.getSenderName());
        row.setStatusLabel(statusLabel(row.getStatus()));
        row.setDeadlineLabel(deadlineLabel(row.getDeadline()));
        row.setPosterUrl(posterUrl(row.getPosterPath()));
    }

    public static String statusLabel(String status) {
        if (BuddyWatchRepository.STATUS_ACCEPTED.equals(status)) {
            return "Watching together";
        }
        if (BuddyWatchRepository.STATUS_DECLINED.equals(status)) {
            return "Declined";
        }
        return "Waiting for reply";
    }

    public static String deadlineLabel(LocalDate deadline) {
        if (deadline == null) {
            return "No watch-by date";
        }
        return "Watch by " + deadline.format(DATE_FORMAT);
    }

    public static String posterUrl(String posterPath) {
        if (posterPath == null || posterPath.isBlank()) {
            return null;
        }
        String path = posterPath.trim();
        return POSTER_PREFIX + (path.startsWith("/") ? path : "/" + path);
    }

    /**
     * The two lists on the /buddy-watch page.
     */
    public static class BuddyWatchPage {
        private final List<BuddyWatchRow> sent;
        private final List<BuddyWatchRow> received;

        public BuddyWatchPage(List<BuddyWatchRow> sent, List<BuddyWatchRow> received) {
            this.sent = sent;
            this.received = received;
        }

        public List<BuddyWatchRow> getSent() { return sent; }
        public List<BuddyWatchRow> getReceived() { return received; }
        public int getSentCount() { return sent == null ? 0 : sent.size(); }
        public int getReceivedCount() { return received == null ? 0 : received.size(); }
    }
}
