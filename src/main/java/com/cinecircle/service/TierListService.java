package com.cinecircle.service;

import com.cinecircle.model.TierListViewModels.ActionResult;
import com.cinecircle.model.TierListViewModels.ListDetail;
import com.cinecircle.model.TierListViewModels.ListItemView;
import com.cinecircle.model.TierListViewModels.ListSummary;
import com.cinecircle.model.TierListViewModels.MediaOption;
import com.cinecircle.repository.TierListRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Business logic service for Feature F9 (Custom Ranked Lists &amp; Tier-List Builder).
 */
@Service
public class TierListService {

    public static final int MAX_LISTS_PER_USER = 30;
    public static final int MAX_ITEMS_PER_LIST = 50;
    public static final int MAX_TITLE_LENGTH = 150;
    public static final int COMMUNITY_LIMIT = 30;
    public static final int SEARCH_LIMIT = 12;
    public static final List<String> TIERS = List.of("S", "A", "B", "C", "D");

    private static final int MAX_SEARCH_LENGTH = 100;
    private static final String TYPE_RANKED = "RANKED";
    private static final String TYPE_TIER = "TIER";
    private static final String UNRANKED_KEY = "UNRANKED";

    private final TierListRepository tierListRepository;

    public TierListService(TierListRepository tierListRepository) {
        this.tierListRepository = tierListRepository;
    }

    public List<ListSummary> getMyLists(long userId) {
        return tierListRepository.findSummariesByCreator(userId, userId);
    }

    public List<ListSummary> getCommunityLists(long userId) {
        return tierListRepository.findCommunitySummaries(userId, COMMUNITY_LIMIT);
    }

    public Optional<ListDetail> getDetail(long listId, long viewerId) {
        Optional<ListSummary> summaryOpt = tierListRepository.findSummaryById(listId, viewerId);
        if (summaryOpt.isEmpty()) {
            return Optional.empty();
        }

        ListSummary summary = summaryOpt.get();
        List<ListItemView> items = tierListRepository.findItems(listId, viewerId);
        Map<String, List<ListItemView>> itemsByTier = new LinkedHashMap<>();

        if (TYPE_TIER.equalsIgnoreCase(summary.getListType())) {
            for (String tier : TIERS) {
                itemsByTier.put(tier, new ArrayList<>());
            }
            itemsByTier.put(UNRANKED_KEY, new ArrayList<>());

            for (ListItemView item : items) {
                String bucket = resolveTierBucket(item.getTierLabel());
                itemsByTier.get(bucket).add(item);
            }
        }

        return Optional.of(new ListDetail(summary, items, itemsByTier));
    }

    public List<MediaOption> searchMedia(String q, ListDetail detail, long userId) {
        if (q == null || detail == null || detail.getSummary() == null) {
            return List.of();
        }

        String trimmed = q.trim();
        if (trimmed.isEmpty()) {
            return List.of();
        }
        if (trimmed.length() > MAX_SEARCH_LENGTH) {
            trimmed = trimmed.substring(0, MAX_SEARCH_LENGTH).trim();
            if (trimmed.isEmpty()) {
                return List.of();
            }
        }

        Long creatorId = detail.getSummary().getCreatorId();
        if (!Objects.equals(creatorId, userId)) {
            return List.of();
        }

        return tierListRepository.searchMediaNotInList(trimmed, detail.getSummary().getId(), SEARCH_LIMIT);
    }

    @Transactional
    public ActionResult createList(long userId, String title, String listType) {
        String cleanTitle = title == null ? "" : title.trim();
        if (cleanTitle.isEmpty()) {
            return ActionResult.fail("Please enter a list title.");
        }
        if (cleanTitle.length() > MAX_TITLE_LENGTH) {
            return ActionResult.fail("List title must be " + MAX_TITLE_LENGTH + " characters or fewer.");
        }

        String normalizedType = listType == null ? "" : listType.trim().toUpperCase(Locale.ROOT);
        if (!TYPE_RANKED.equals(normalizedType) && !TYPE_TIER.equals(normalizedType)) {
            return ActionResult.fail("List type must be RANKED or TIER.");
        }

        if (tierListRepository.countListsByCreator(userId) >= MAX_LISTS_PER_USER) {
            return ActionResult.fail("You have reached the maximum of " + MAX_LISTS_PER_USER + " lists.");
        }

        Long newId = tierListRepository.createList(userId, cleanTitle, normalizedType);
        if (newId == null) {
            return ActionResult.fail("Could not create list. Please try again.");
        }
        return ActionResult.ok("List created.", newId);
    }

    @Transactional
    public ActionResult addItem(long listId, long mediaId, long userId) {
        if (mediaId <= 0) {
            return ActionResult.fail("Please select a valid title to add.");
        }

        int inserted = tierListRepository.addItem(listId, mediaId, userId, MAX_ITEMS_PER_LIST);
        if (inserted == 0) {
            return ActionResult.fail("Could not add: already in the list, list is full, or you do not own this list.");
        }
        return ActionResult.ok("Added to your list.", listId);
    }

    @Transactional
    public ActionResult removeItem(long listId, long itemId, long userId) {
        int deleted = tierListRepository.removeItem(listId, itemId, userId);
        if (deleted == 0) {
            return ActionResult.fail("Could not remove item: not found or you do not own this list.");
        }

        List<Long> remainingIds = tierListRepository.findItemIdsInOrder(listId);
        tierListRepository.updateRankOrder(listId, userId, remainingIds);
        return ActionResult.ok("Removed from your list.", listId);
    }

    @Transactional
    public ActionResult moveItem(long listId, long itemId, String direction, long userId) {
        String dir = direction == null ? "" : direction.trim().toLowerCase(Locale.ROOT);
        if (!"up".equals(dir) && !"down".equals(dir)) {
            return ActionResult.fail("Invalid move direction. Use up or down.");
        }

        Optional<ListSummary> summaryOpt = tierListRepository.findSummaryById(listId, userId);
        if (summaryOpt.isEmpty()) {
            return ActionResult.fail("List not found.");
        }

        ListSummary summary = summaryOpt.get();
        if (!Objects.equals(summary.getCreatorId(), userId)) {
            return ActionResult.fail("You do not own this list.");
        }
        if (!TYPE_RANKED.equalsIgnoreCase(summary.getListType())) {
            return ActionResult.fail("Only ranked lists can be reordered.");
        }

        List<Long> orderedIds = new ArrayList<>(tierListRepository.findItemIdsInOrder(listId));
        int index = orderedIds.indexOf(itemId);
        if (index < 0) {
            return ActionResult.fail("Item not found in this list.");
        }

        if ("up".equals(dir)) {
            if (index == 0) {
                return ActionResult.fail("Already at the top.");
            }
            Collections.swap(orderedIds, index, index - 1);
        } else {
            if (index == orderedIds.size() - 1) {
                return ActionResult.fail("Already at the bottom.");
            }
            Collections.swap(orderedIds, index, index + 1);
        }

        tierListRepository.updateRankOrder(listId, userId, orderedIds);
        return ActionResult.ok("Order updated.", listId);
    }

    @Transactional
    public ActionResult setTier(long listId, long itemId, String tier, long userId) {
        String normalizedTier = tier == null ? "" : tier.trim().toUpperCase(Locale.ROOT);
        String tierToStore;
        if ("NONE".equals(normalizedTier)) {
            tierToStore = null;
        } else if (TIERS.contains(normalizedTier)) {
            tierToStore = normalizedTier;
        } else {
            return ActionResult.fail("Invalid tier. Choose S, A, B, C, D, or NONE.");
        }

        Optional<ListSummary> summaryOpt = tierListRepository.findSummaryById(listId, userId);
        if (summaryOpt.isEmpty()) {
            return ActionResult.fail("List not found.");
        }

        ListSummary summary = summaryOpt.get();
        if (!Objects.equals(summary.getCreatorId(), userId)) {
            return ActionResult.fail("You do not own this list.");
        }
        if (!TYPE_TIER.equalsIgnoreCase(summary.getListType())) {
            return ActionResult.fail("Tiers can only be set on tier lists.");
        }

        int updated = tierListRepository.setTier(listId, itemId, userId, tierToStore);
        if (updated == 0) {
            return ActionResult.fail("Could not update tier: item not found in this list.");
        }

        String message = tierToStore == null ? "Moved to Unranked." : "Moved to tier " + tierToStore + ".";
        return ActionResult.ok(message, listId);
    }

    @Transactional
    public ActionResult deleteList(long listId, long userId) {
        int deleted = tierListRepository.deleteList(listId, userId);
        if (deleted == 0) {
            return ActionResult.fail("Could not delete list: not found or you do not own this list.");
        }
        return ActionResult.ok("List deleted.", listId);
    }

    @Transactional
    public ActionResult cloneList(long listId, long userId) {
        if (tierListRepository.countListsByCreator(userId) >= MAX_LISTS_PER_USER) {
            return ActionResult.fail("You have reached the maximum of " + MAX_LISTS_PER_USER + " lists.");
        }

        Long newId = tierListRepository.cloneListHeader(listId, userId);
        if (newId == null) {
            return ActionResult.fail("Source list not found.");
        }

        tierListRepository.cloneListItems(listId, newId);
        return ActionResult.ok("List copied to your lists.", newId);
    }

    private static String resolveTierBucket(String tierLabel) {
        if (tierLabel == null) {
            return UNRANKED_KEY;
        }
        String normalized = tierLabel.trim().toUpperCase(Locale.ROOT);
        return TIERS.contains(normalized) ? normalized : UNRANKED_KEY;
    }
}
