package com.cinecircle;

import com.cinecircle.model.FranchiseGuide;
import com.cinecircle.model.FranchiseGuideItem;
import com.cinecircle.repository.FranchiseRepository;
import com.cinecircle.service.FranchiseService;
import com.cinecircle.service.FranchiseService.AddResult;
import com.cinecircle.service.FranchiseService.GuideView;
import com.cinecircle.service.FranchiseService.MoveOutcome;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for Feature F05 (Franchise &amp; Watch-Order Guide).
 *
 * <p>No database is used: the repository is a Mockito mock, so every test only checks a rule that
 * lives in {@link FranchiseService}.
 */
class FranchiseServiceTest {

    private static final long GUIDE_ID = 5L;

    // ---------------------------------------------------------------- order

    @Test
    void releaseOrderAndStoryOrderAskTheRepositoryForThatColumn() {
        FranchiseRepository repository = mock(FranchiseRepository.class);
        FranchiseGuideItem first = item(1L, 100L, 1, 3);
        FranchiseGuideItem second = item(2L, 200L, 2, 1);
        FranchiseGuideItem third = item(3L, 300L, 3, 2);

        when(repository.findGuideById(GUIDE_ID, 1L)).thenReturn(Optional.of(guide(3, 0)));
        when(repository.findItemsByFranchiseId(GUIDE_ID, 1L, false))
                .thenReturn(List.of(first, second, third));
        when(repository.findItemsByFranchiseId(GUIDE_ID, 1L, true))
                .thenReturn(List.of(second, third, first));

        FranchiseService service = new FranchiseService(repository);

        GuideView release = service.getGuide(GUIDE_ID, 1L, false);
        GuideView story = service.getGuide(GUIDE_ID, 1L, true);

        assertEquals(List.of(1L, 2L, 3L), ids(release.items()));
        assertEquals(List.of(2L, 3L, 1L), ids(story.items()));
        assertEquals(false, release.chronological());
        assertEquals(true, story.chronological());
    }

    @Test
    void oneMoveDoesOneReadAndOneBatchUpdate() {
        FranchiseRepository repository = mock(FranchiseRepository.class);
        FranchiseGuideItem first = item(1L, 100L, 1, 1);
        FranchiseGuideItem second = item(2L, 200L, 2, 2);
        FranchiseGuideItem third = item(3L, 300L, 3, 3);

        when(repository.findGuideById(GUIDE_ID, null)).thenReturn(Optional.of(guide(3, 0)));
        when(repository.findItemsByFranchiseId(GUIDE_ID, null, false))
                .thenReturn(List.of(first, second, third));

        FranchiseService service = new FranchiseService(repository);
        MoveOutcome outcome = service.moveItem(GUIDE_ID, 3L, "up", false);

        assertEquals(MoveOutcome.MOVED, outcome);

        ArgumentCaptor<List<FranchiseGuideItem>> captor = batchCaptor();
        verify(repository).batchUpdateItemOrders(eq(GUIDE_ID), captor.capture());
        List<FranchiseGuideItem> saved = captor.getValue();
        assertEquals(3, saved.size());
        assertEquals(1L, saved.get(0).getId());
        assertEquals(1, saved.get(0).getReleaseOrder());
        assertEquals(3L, saved.get(1).getId());
        assertEquals(2, saved.get(1).getReleaseOrder());
        assertEquals(2L, saved.get(2).getId());
        assertEquals(3, saved.get(2).getReleaseOrder());
        // The story order is not touched by a release-order move.
        assertEquals(3, saved.get(1).getChronologicalOrder());
    }

    @Test
    void moveStopsAtTheEndsWithoutWriting() {
        FranchiseRepository repository = mock(FranchiseRepository.class);
        FranchiseGuideItem first = item(1L, 100L, 1, 1);
        FranchiseGuideItem second = item(2L, 200L, 2, 2);

        when(repository.findGuideById(GUIDE_ID, null)).thenReturn(Optional.of(guide(2, 0)));
        when(repository.findItemsByFranchiseId(GUIDE_ID, null, false))
                .thenReturn(List.of(first, second));

        FranchiseService service = new FranchiseService(repository);

        assertEquals(MoveOutcome.ALREADY_FIRST, service.moveItem(GUIDE_ID, 1L, "up", false));
        assertEquals(MoveOutcome.ALREADY_LAST, service.moveItem(GUIDE_ID, 2L, "down", false));
        assertEquals(MoveOutcome.NOT_FOUND, service.moveItem(GUIDE_ID, 99L, "up", false));
        verify(repository, never()).batchUpdateItemOrders(anyLong(), anyList());
    }

    @Test
    void removalClosesTheGapInBothOrders() {
        FranchiseRepository repository = mock(FranchiseRepository.class);
        // Row 2 was removed earlier, so release order has holes: 1, 3, 4.
        FranchiseGuideItem one = item(1L, 100L, 1, 3);
        FranchiseGuideItem three = item(3L, 300L, 3, 1);
        FranchiseGuideItem four = item(4L, 400L, 4, 2);

        when(repository.findGuideById(GUIDE_ID, null)).thenReturn(Optional.of(guide(3, 0)));
        when(repository.deleteItem(3L, GUIDE_ID)).thenReturn(1);
        when(repository.findItemsByFranchiseId(GUIDE_ID, null, false))
                .thenReturn(List.of(one, three, four));

        FranchiseService service = new FranchiseService(repository);
        service.removeItem(GUIDE_ID, 3L);

        ArgumentCaptor<List<FranchiseGuideItem>> captor = batchCaptor();
        verify(repository).batchUpdateItemOrders(eq(GUIDE_ID), captor.capture());
        List<FranchiseGuideItem> saved = captor.getValue();

        assertEquals(1, saved.get(0).getReleaseOrder());
        assertEquals(2, saved.get(1).getReleaseOrder());
        assertEquals(3, saved.get(2).getReleaseOrder());
        // Story order keeps its own sequence: item 3 was 1st, item 4 was 2nd, item 1 was 3rd.
        assertEquals(3, saved.get(0).getChronologicalOrder());
        assertEquals(1, saved.get(1).getChronologicalOrder());
        assertEquals(2, saved.get(2).getChronologicalOrder());
    }

    // ----------------------------------------------------------- completion

    @Test
    void twoOfThreeIsSixtySevenPercent() {
        FranchiseService service = new FranchiseService(mock(FranchiseRepository.class));

        assertEquals(67, service.completionPercent(guide(3, 2)));
        assertEquals(0, service.completionPercent(guide(0, 0)));
        assertEquals(100, service.completionPercent(guide(1, 1)));
        assertEquals(100, service.completionPercent(guide(2, 3)));
    }

    @Test
    void twoReviewsOfOneTitleCountAsOneWatchedTitle() {
        FranchiseRepository repository = mock(FranchiseRepository.class);
        // The repository counts DISTINCT franchise_guide_items, so a rewatch of one title
        // (two reviews for one media id) reaches the service as watchedCount = 1.
        FranchiseGuide guide = guide(3, 1);
        when(repository.findGuideById(GUIDE_ID, 1L)).thenReturn(Optional.of(guide));

        FranchiseService service = new FranchiseService(repository);

        assertEquals(33, service.completionPercent(service.getGuideDetails(GUIDE_ID, 1L)));
    }

    // ------------------------------------------------------------ add titles

    @Test
    void repeatedExistingAndMissingIdsAreCountedExactly() {
        FranchiseRepository repository = mock(FranchiseRepository.class);
        when(repository.findGuideById(GUIDE_ID, null)).thenReturn(Optional.of(guide(1, 0)));
        when(repository.findItemsByFranchiseId(GUIDE_ID, null, false))
                .thenReturn(List.of(item(1L, 10L, 1, 1)));
        when(repository.findExistingMediaIds(anyList())).thenReturn(List.of(11L));
        when(repository.batchInsertItems(eq(GUIDE_ID), anyList())).thenReturn(1);

        FranchiseService service = new FranchiseService(repository);
        AddResult result = service.addTitles(GUIDE_ID, List.of("10", "11", "11", "abc", "12"));

        assertEquals(1, result.added());
        assertEquals(1, result.alreadyInGuide());
        assertEquals(1, result.repeated());
        assertEquals(2, result.notInCatalog());
        assertEquals(0, result.overLimit());
        assertEquals(4, result.skipped());
        assertEquals("Added 1 title. Skipped 4: 1 sent twice, 1 already in the guide, "
                + "2 not in the catalog.", result.message());
    }

    @Test
    void nothingAddedIsNeverASuccessMessage() {
        FranchiseRepository repository = mock(FranchiseRepository.class);
        when(repository.findGuideById(GUIDE_ID, null)).thenReturn(Optional.of(guide(1, 0)));
        when(repository.findItemsByFranchiseId(GUIDE_ID, null, false))
                .thenReturn(List.of(item(1L, 10L, 1, 1)));
        when(repository.findExistingMediaIds(anyList())).thenReturn(List.of());

        FranchiseService service = new FranchiseService(repository);
        AddResult result = service.addTitles(GUIDE_ID, List.of("10", "77"));

        assertEquals(0, result.added());
        assertEquals(2, result.skipped());
        assertTrue(result.message().startsWith("Added 0 titles."));
        verify(repository, never()).batchInsertItems(anyLong(), anyList());
    }

    @Test
    void aRequestIsCappedAtFiftyTitles() {
        FranchiseRepository repository = mock(FranchiseRepository.class);
        when(repository.findGuideById(GUIDE_ID, null)).thenReturn(Optional.of(guide(0, 0)));
        when(repository.findItemsByFranchiseId(GUIDE_ID, null, false)).thenReturn(List.of());
        when(repository.findExistingMediaIds(anyList())).thenReturn(rangeOfIds(1, 50));
        when(repository.batchInsertItems(eq(GUIDE_ID), anyList())).thenReturn(50);

        FranchiseService service = new FranchiseService(repository);
        List<String> tokens = new ArrayList<>();
        for (long id = 1; id <= 55; id++) {
            tokens.add(String.valueOf(id));
        }

        AddResult result = service.addTitles(GUIDE_ID, tokens);

        assertEquals(50, result.added());
        assertEquals(5, result.overLimit());
        assertTrue(result.message().contains("5 over the 50 title limit"));
    }

    @Test
    void anEmptyPickIsRejected() {
        FranchiseService service = new FranchiseService(mock(FranchiseRepository.class));

        assertThrows(IllegalArgumentException.class, () -> service.addTitles(GUIDE_ID, List.of()));
        assertThrows(IllegalArgumentException.class, () -> service.addTitles(GUIDE_ID, null));
    }

    // ------------------------------------------------------------ list copy

    @Test
    void listGuidesSortsACopyAndFillsThePercentage() {
        FranchiseRepository repository = mock(FranchiseRepository.class);
        FranchiseGuide b = guide(2, 2);
        b.setFranchiseName("b saga");
        FranchiseGuide a = guide(3, 1);
        a.setFranchiseName("a saga");
        List<FranchiseGuide> fromRepository = new ArrayList<>(Arrays.asList(b, a));
        when(repository.findAllGuides(1L)).thenReturn(fromRepository);

        FranchiseService service = new FranchiseService(repository);
        List<FranchiseGuide> sorted = service.listGuides(1L);

        assertEquals("a saga", sorted.get(0).getFranchiseName());
        assertEquals("b saga", fromRepository.get(0).getFranchiseName());
        assertNotEquals(fromRepository, sorted);
        // 1 of 3 and 2 of 2, both filled in by the service.
        assertEquals(33, sorted.get(0).getCompletionPercent());
        assertEquals(100, sorted.get(1).getCompletionPercent());
    }

    // --------------------------------------------------------------- helpers

    private static FranchiseGuide guide(int itemCount, int watchedCount) {
        FranchiseGuide guide = new FranchiseGuide();
        guide.setId(GUIDE_ID);
        guide.setFranchiseName("Test saga");
        guide.setItemCount(itemCount);
        guide.setWatchedCount(watchedCount);
        return guide;
    }

    private static FranchiseGuideItem item(long id, long mediaId, int releaseOrder, int chronologicalOrder) {
        FranchiseGuideItem item = new FranchiseGuideItem();
        item.setId(id);
        item.setFranchiseId(GUIDE_ID);
        item.setMediaId(mediaId);
        item.setReleaseOrder(releaseOrder);
        item.setChronologicalOrder(chronologicalOrder);
        return item;
    }

    private static List<Long> ids(List<FranchiseGuideItem> items) {
        List<Long> ids = new ArrayList<>();
        for (FranchiseGuideItem item : items) {
            ids.add(item.getId());
        }
        return ids;
    }

    private static List<Long> rangeOfIds(long first, long last) {
        List<Long> ids = new ArrayList<>();
        for (long id = first; id <= last; id++) {
            ids.add(id);
        }
        return ids;
    }

    @SuppressWarnings("unchecked")
    private static ArgumentCaptor<List<FranchiseGuideItem>> batchCaptor() {
        return ArgumentCaptor.forClass((Class) List.class);
    }
}
