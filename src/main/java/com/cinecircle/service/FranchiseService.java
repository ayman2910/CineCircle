package com.cinecircle.service;

import com.cinecircle.model.FranchiseGuide;
import com.cinecircle.model.FranchiseGuideItem;
import com.cinecircle.model.MediaItem;
import com.cinecircle.repository.FranchiseRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Business logic for Feature F05 (Franchise &amp; Watch-Order Guide).
 *
 * <p>This class holds every rule: name checks, duplicate titles, order numbers and the
 * renumbering after a removal. The repository only runs SQL, this class decides what is allowed.
 *
 * <p>Ownership: the {@code franchise_guides} table has no creator column and SecurityConfig is
 * locked, so this version cannot check who made a guide. Edit and delete are open to any logged-in
 * user for now. This is a known gap for the team to close.
 */
@Service
public class FranchiseService {

    // franchise_guides.franchise_name is VARCHAR(150).
    private static final int MAX_NAME_LENGTH = 150;
    // The task sets a smaller limit for the description on purpose.
    private static final int MAX_DESCRIPTION_LENGTH = 1000;
    // How many catalog rows to ask for before the titles already in the guide are removed.
    private static final int SEARCH_FETCH_LIMIT = 40;
    // How many search results the guide page shows.
    private static final int SEARCH_RESULT_LIMIT = 24;
    // One add request may carry this many titles. The rest are counted and skipped.
    private static final int MAX_TITLES_PER_ADD = 50;

    private final FranchiseRepository franchiseRepository;

    public FranchiseService(FranchiseRepository franchiseRepository) {
        this.franchiseRepository = franchiseRepository;
    }

    /**
     * One guide with its titles, already in the order the caller asked for.
     */
    public record GuideView(FranchiseGuide guide,
                            List<FranchiseGuideItem> items,
                            boolean chronological) {
    }

    // ---------------------------------------------------------------- reads

    /**
     * All guides for the list page. The repository also sorts by name, but sorting here keeps the
     * rule in one place and does not depend on the SQL.
     */
    public List<FranchiseGuide> listGuides(Long userId) {
        // Work on a copy so the repository's list keeps its own order.
        List<FranchiseGuide> guides = new ArrayList<>(franchiseRepository.findAllGuides(userId));
        guides.sort(Comparator.comparing((FranchiseGuide guide) -> lowerName(guide)));
        for (FranchiseGuide guide : guides) {
            guide.setCompletionPercent(completionPercent(guide));
        }
        return guides;
    }

    /**
     * One guide with its titles, sorted by release order or by chronological order.
     *
     * @throws IllegalArgumentException when the guide does not exist
     */
    public GuideView getGuide(Long guideId, Long userId, boolean chronological) {
        FranchiseGuide guide = requireGuide(guideId, userId);
        List<FranchiseGuideItem> items =
                franchiseRepository.findItemsByFranchiseId(guideId, userId, chronological);
        return new GuideView(guide, items, chronological);
    }

    /**
     * One guide with its counts, without loading its titles. Used by the edit form.
     */
    public FranchiseGuide getGuideDetails(Long guideId, Long userId) {
        FranchiseGuide guide = requireGuide(guideId, userId);
        guide.setCompletionPercent(completionPercent(guide));
        return guide;
    }

    /**
     * Catalog titles that match the search text and are not in the guide yet. A blank query
     * returns nothing, so the page stays short until the user searches.
     */
    public List<MediaItem> searchCatalog(Long guideId, String query) {
        requireGuide(guideId, null);
        String search = clean(query);
        if (search.isEmpty()) {
            return new ArrayList<>();
        }

        List<FranchiseGuideItem> existing = findItems(guideId);
        Set<Long> alreadyInGuide = new LinkedHashSet<>();
        for (FranchiseGuideItem item : existing) {
            alreadyInGuide.add(item.getMediaId());
        }

        List<MediaItem> results = franchiseRepository.searchCatalog(search, SEARCH_FETCH_LIMIT);
        List<MediaItem> visible = new ArrayList<>();
        for (MediaItem media : results) {
            if (media.getId() != null && !alreadyInGuide.contains(media.getId())) {
                visible.add(media);
                if (visible.size() == SEARCH_RESULT_LIMIT) {
                    break;
                }
            }
        }
        return visible;
    }

    /**
     * Titles watched divided by titles in the guide, as a whole number. An empty guide is 0.
     */
    public int completionPercent(FranchiseGuide guide) {
        if (guide == null || guide.getItemCount() <= 0) {
            return 0;
        }
        int percent = (int) Math.round(guide.getWatchedCount() * 100.0 / guide.getItemCount() + 1e-9);
        // Keep the value inside 0..100 even if the counts are odd.
        return Math.max(0, Math.min(100, percent));
    }

    // --------------------------------------------------------------- writes

    /**
     * Creates a guide and returns it with the new id filled in.
     */
    @Transactional
    public FranchiseGuide createGuide(String franchiseName, String description) {
        FranchiseGuide guide = new FranchiseGuide();
        guide.setFranchiseName(requireName(franchiseName));
        guide.setDescription(optionalDescription(description));

        Long newId = franchiseRepository.insertGuide(guide);
        if (newId == null) {
            throw new IllegalStateException("The franchise guide could not be created.");
        }
        return guide;
    }

    /**
     * Changes the name and description of an existing guide.
     */
    @Transactional
    public FranchiseGuide updateGuide(Long guideId, String franchiseName, String description) {
        FranchiseGuide guide = requireGuide(guideId, null);
        guide.setFranchiseName(requireName(franchiseName));
        guide.setDescription(optionalDescription(description));

        int changed = franchiseRepository.updateGuide(guide);
        if (changed == 0) {
            throw new IllegalArgumentException("Franchise guide not found.");
        }
        return guide;
    }

    /**
     * Deletes a guide. Its items are removed by ON DELETE CASCADE. No media item and no review is
     * deleted.
     */
    @Transactional
    public void deleteGuide(Long guideId) {
        requireGuide(guideId, null);
        int deleted = franchiseRepository.deleteGuide(guideId);
        if (deleted == 0) {
            throw new IllegalArgumentException("Franchise guide not found.");
        }
    }

    /**
     * What one add request did. The counts make the flash message exact, so a request that added
     * nothing can never show a green success.
     */
    public record AddResult(int added,
                            int repeated,
                            int alreadyInGuide,
                            int notInCatalog,
                            int overLimit) {

        public int skipped() {
            return repeated + alreadyInGuide + notInCatalog + overLimit;
        }

        public String message() {
            StringBuilder text = new StringBuilder(
                    added == 1 ? "Added 1 title." : "Added " + added + " titles.");
            if (skipped() > 0) {
                List<String> reasons = new ArrayList<>();
                if (repeated > 0) {
                    reasons.add(repeated + " sent twice");
                }
                if (alreadyInGuide > 0) {
                    reasons.add(alreadyInGuide + " already in the guide");
                }
                if (notInCatalog > 0) {
                    reasons.add(notInCatalog + " not in the catalog");
                }
                if (overLimit > 0) {
                    reasons.add(overLimit + " over the " + MAX_TITLES_PER_ADD + " title limit");
                }
                text.append(" Skipped ").append(skipped()).append(": ")
                        .append(String.join(", ", reasons)).append('.');
            }
            return text.toString();
        }
    }

    /**
     * Adds catalog titles to the end of a guide.
     *
     * <p>Rules: the request is capped at {@value #MAX_TITLES_PER_ADD} ids, a repeated id counts
     * once, a title already in the guide is skipped, and every id is checked against
     * {@code media_items} with one query. All accepted titles go in with one batch call.
     */
    @Transactional
    public AddResult addTitles(Long guideId, List<String> tokens) {
        requireGuide(guideId, null);
        if (tokens == null || tokens.isEmpty()) {
            throw new IllegalArgumentException("Choose a title from the search results first.");
        }

        int notInCatalog = 0;
        int overLimit = 0;
        int repeated = 0;
        int alreadyInGuide = 0;

        // Parse and cap the request, keeping the order the user sent.
        List<Long> requested = new ArrayList<>();
        Set<Long> seen = new LinkedHashSet<>();
        for (String token : tokens) {
            String text = clean(token);
            if (text.isEmpty()) {
                continue;
            }
            Long mediaId;
            try {
                mediaId = Long.valueOf(text);
            } catch (NumberFormatException ex) {
                notInCatalog++;
                continue;
            }
            if (!seen.add(mediaId)) {
                repeated++;
            } else if (requested.size() >= MAX_TITLES_PER_ADD) {
                overLimit++;
            } else {
                requested.add(mediaId);
            }
        }

        List<FranchiseGuideItem> existing = findItems(guideId);
        Set<Long> already = new LinkedHashSet<>();
        int lastRelease = 0;
        int lastChronological = 0;
        for (FranchiseGuideItem item : existing) {
            already.add(item.getMediaId());
            lastRelease = Math.max(lastRelease, item.getReleaseOrder());
            lastChronological = Math.max(lastChronological, item.getChronologicalOrder());
        }

        List<Long> toCheck = new ArrayList<>();
        for (Long mediaId : requested) {
            if (already.contains(mediaId)) {
                alreadyInGuide++;
            } else {
                toCheck.add(mediaId);
            }
        }

        // One query validates every id, so no findById loop.
        Set<Long> existingIds = new LinkedHashSet<>(franchiseRepository.findExistingMediaIds(toCheck));

        List<FranchiseGuideItem> batch = new ArrayList<>();
        for (Long mediaId : toCheck) {
            if (!existingIds.contains(mediaId)) {
                notInCatalog++;
                continue;
            }
            FranchiseGuideItem item = new FranchiseGuideItem();
            item.setMediaId(mediaId);
            item.setReleaseOrder(++lastRelease);
            item.setChronologicalOrder(++lastChronological);
            batch.add(item);
        }

        int added = batch.isEmpty() ? 0 : franchiseRepository.batchInsertItems(guideId, batch);
        if (added < batch.size()) {
            // A concurrent request added the same title between the read and the insert.
            alreadyInGuide += batch.size() - added;
        }
        return new AddResult(added, repeated, alreadyInGuide, notInCatalog, overLimit);
    }

    /**
     * Removes one title from a guide and closes the gap it left in both order columns.
     */
    @Transactional
    public void removeItem(Long guideId, Long itemId) {
        requireGuide(guideId, null);
        int deleted = franchiseRepository.deleteItem(itemId, guideId);
        if (deleted == 0) {
            throw new IllegalArgumentException("Title not found in this guide.");
        }
        closeGapsInBothOrders(guideId);
    }

    /**
     * Which way a move request ended. The controller only turns this value into a flash message.
     */
    public enum MoveOutcome {
        MOVED,
        ALREADY_FIRST,
        ALREADY_LAST,
        NOT_FOUND
    }

    /**
     * Moves one title one step up or down inside the order the page is showing. The move is one
     * read of the guide's titles and one batch update, so it never fires a query per title.
     *
     * @param direction "down" moves towards the end, anything else moves towards the start
     * @param chronological true for story order, false for release order
     */
    @Transactional
    public MoveOutcome moveItem(Long guideId, Long itemId, String direction, boolean chronological) {
        requireGuide(guideId, null);
        if (itemId == null) {
            return MoveOutcome.NOT_FOUND;
        }

        List<FranchiseGuideItem> items =
                franchiseRepository.findItemsByFranchiseId(guideId, null, chronological);
        List<Long> idsInOrder = new ArrayList<>();
        Map<Long, FranchiseGuideItem> byId = new LinkedHashMap<>();
        for (FranchiseGuideItem item : items) {
            idsInOrder.add(item.getId());
            byId.put(item.getId(), item);
        }

        int from = idsInOrder.indexOf(itemId);
        if (from < 0) {
            return MoveOutcome.NOT_FOUND;
        }

        boolean upwards = !"down".equalsIgnoreCase(direction == null ? "" : direction.trim());
        int to = upwards ? from - 1 : from + 1;
        if (to < 0) {
            return MoveOutcome.ALREADY_FIRST;
        }
        if (to >= idsInOrder.size()) {
            return MoveOutcome.ALREADY_LAST;
        }

        Collections.swap(idsInOrder, from, to);
        writeOrder(guideId, items, idsInOrder, byId, chronological);
        return MoveOutcome.MOVED;
    }

    /**
     * Writes the new positions of one column and keeps the other column's relative order.
     */
    private void writeOrder(Long guideId,
                            List<FranchiseGuideItem> items,
                            List<Long> itemIdsInOrder,
                            Map<Long, FranchiseGuideItem> byId,
                            boolean chronological) {
        Map<Long, Integer> otherRank = rankOfOtherColumn(items, chronological);
        List<FranchiseGuideItem> batch = new ArrayList<>();
        for (int i = 0; i < itemIdsInOrder.size(); i++) {
            FranchiseGuideItem item = byId.get(itemIdsInOrder.get(i));
            int newPosition = i + 1;
            int otherPosition = otherRank.get(item.getId());
            if (chronological) {
                item.setChronologicalOrder(newPosition);
                item.setReleaseOrder(otherPosition);
            } else {
                item.setReleaseOrder(newPosition);
                item.setChronologicalOrder(otherPosition);
            }
            batch.add(item);
        }
        franchiseRepository.batchUpdateItemOrders(guideId, batch);
    }

    /**
     * Saves a new order for the titles of a guide. The given list must hold exactly the titles of
     * this guide, once each.
     *
     * <p>The new positions go into the chosen column. The other column keeps its existing relative
     * order and is only renumbered 1..N. Everything is written with one batch update.
     *
     * @param chronological true to renumber chronological_order, false for release_order
     * @throws IllegalArgumentException when the list does not match the titles of the guide
     */
    @Transactional
    public void saveOrder(Long guideId, List<Long> itemIdsInOrder, boolean chronological) {
        requireGuide(guideId, null);
        List<FranchiseGuideItem> existing = findItems(guideId);

        Map<Long, FranchiseGuideItem> byId = new LinkedHashMap<>();
        for (FranchiseGuideItem item : existing) {
            byId.put(item.getId(), item);
        }
        if (itemIdsInOrder == null
                || itemIdsInOrder.size() != existing.size()
                || new LinkedHashSet<>(itemIdsInOrder).size() != itemIdsInOrder.size()
                || !byId.keySet().containsAll(itemIdsInOrder)) {
            throw new IllegalArgumentException(
                    "The new order does not match the titles of this guide.");
        }

        writeOrder(guideId, existing, itemIdsInOrder, byId, chronological);
    }

    // -------------------------------------------------------------- helpers

    /**
     * After a deletion both columns can have holes. This loads the titles in release order and
     * renumbers each column 1..N, keeping the relative order inside each column. One batch call.
     *
     * <p>The chronological column is not overwritten with release numbers, because that would
     * destroy the story order the user typed in.
     */
    private void closeGapsInBothOrders(Long guideId) {
        List<FranchiseGuideItem> items = findItems(guideId);
        if (items.isEmpty()) {
            return;
        }

        Map<Long, Integer> chronologicalRank = rankOfOtherColumn(items, false);
        List<FranchiseGuideItem> batch = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) {
            FranchiseGuideItem item = items.get(i); // already in release order
            item.setReleaseOrder(i + 1);
            item.setChronologicalOrder(chronologicalRank.get(item.getId()));
            batch.add(item);
        }
        franchiseRepository.batchUpdateItemOrders(guideId, batch);
    }

    /**
     * Gives every title a rank 1..N for the column that keeps its order. When the changed column is
     * the release order, the other column is the chronological one, and the other way round.
     */
    private Map<Long, Integer> rankOfOtherColumn(List<FranchiseGuideItem> items,
                                                 boolean changedColumnIsChronological) {
        // Sort by the column that is NOT changing, so its relative order stays the same.
        Comparator<FranchiseGuideItem> byOtherColumn;
        if (changedColumnIsChronological) {
            byOtherColumn = Comparator.comparingInt(FranchiseGuideItem::getReleaseOrder);
        } else {
            byOtherColumn = Comparator.comparingInt(FranchiseGuideItem::getChronologicalOrder);
        }
        List<FranchiseGuideItem> sorted = new ArrayList<>(items);
        sorted.sort(byOtherColumn);

        Map<Long, Integer> ranks = new LinkedHashMap<>();
        for (int i = 0; i < sorted.size(); i++) {
            ranks.put(sorted.get(i).getId(), i + 1);
        }
        return ranks;
    }

    /**
     * Loads the titles of a guide. The user id is only used for the watched flag, so null is fine
     * here.
     */
    private List<FranchiseGuideItem> findItems(Long guideId) {
        return franchiseRepository.findItemsByFranchiseId(guideId, null, false);
    }

    /**
     * Loads one guide or throws a clear error.
     */
    private FranchiseGuide requireGuide(Long guideId, Long userId) {
        if (guideId == null) {
            throw new IllegalArgumentException("Franchise guide not found.");
        }
        return franchiseRepository.findGuideById(guideId, userId)
                .orElseThrow(() -> new IllegalArgumentException("Franchise guide not found."));
    }

    private String requireName(String franchiseName) {
        String name = clean(franchiseName);
        if (name.isEmpty()) {
            throw new IllegalArgumentException("Franchise name is required.");
        }
        if (name.length() > MAX_NAME_LENGTH) {
            throw new IllegalArgumentException(
                    "Franchise name must be " + MAX_NAME_LENGTH + " characters or fewer.");
        }
        return name;
    }

    private String optionalDescription(String description) {
        String text = clean(description);
        if (text.isEmpty()) {
            return null; // one clear state for "no description"
        }
        if (text.length() > MAX_DESCRIPTION_LENGTH) {
            throw new IllegalArgumentException(
                    "Description must be " + MAX_DESCRIPTION_LENGTH + " characters or fewer.");
        }
        return text;
    }

    private String clean(String value) {
        return value == null ? "" : value.trim();
    }

    private String lowerName(FranchiseGuide guide) {
        String name = guide.getFranchiseName();
        return name == null ? "" : name.toLowerCase();
    }
}
