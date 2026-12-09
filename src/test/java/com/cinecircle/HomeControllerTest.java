package com.cinecircle;

import com.cinecircle.controller.HomeController;
import com.cinecircle.model.MediaItem;
import com.cinecircle.repository.MediaItemRepository;
import org.junit.jupiter.api.Test;
import org.springframework.ui.ConcurrentModel;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class HomeControllerTest {

    @Test
    void homePaginatesCatalogAndClampsOutOfRangePages() {
        List<MediaItem> catalog = new ArrayList<>();
        for (int i = 1; i <= 30; i++) {
            MediaItem item = new MediaItem();
            item.setId((long) i);
            item.setTitle("Title " + i);
            item.setMediaType("MOVIE");
            catalog.add(item);
        }

        MediaItemRepository stubRepo = new MediaItemRepository(null) {
            @Override
            public List<MediaItem> findAll() {
                return catalog;
            }
        };

        HomeController controller = new HomeController(stubRepo, null);

        ConcurrentModel page1Model = new ConcurrentModel();
        assertEquals("index", controller.home(1, page1Model));
        assertEquals(24, ((List<?>) page1Model.getAttribute("mediaList")).size());
        assertEquals(30, page1Model.getAttribute("totalCatalogCount"));
        assertEquals(1, page1Model.getAttribute("currentPage"));
        assertEquals(2, page1Model.getAttribute("totalPages"));
        assertEquals(1, page1Model.getAttribute("showingFrom"));
        assertEquals(24, page1Model.getAttribute("showingTo"));
        assertEquals(Boolean.FALSE, page1Model.getAttribute("hasPreviousPage"));
        assertEquals(Boolean.TRUE, page1Model.getAttribute("hasNextPage"));

        ConcurrentModel clampedHigh = new ConcurrentModel();
        controller.home(99, clampedHigh);
        assertEquals(2, clampedHigh.getAttribute("currentPage"));
        assertEquals(6, ((List<?>) clampedHigh.getAttribute("mediaList")).size());
        assertEquals(25, clampedHigh.getAttribute("showingFrom"));
        assertEquals(30, clampedHigh.getAttribute("showingTo"));
        assertEquals(Boolean.TRUE, clampedHigh.getAttribute("hasPreviousPage"));
        assertEquals(Boolean.FALSE, clampedHigh.getAttribute("hasNextPage"));

        ConcurrentModel clampedLow = new ConcurrentModel();
        controller.home(0, clampedLow);
        assertEquals(1, clampedLow.getAttribute("currentPage"));
    }

    @Test
    void homeHandlesEmptyCatalogCleanly() {
        MediaItemRepository emptyRepo = new MediaItemRepository(null) {
            @Override
            public List<MediaItem> findAll() {
                return List.of();
            }
        };

        HomeController controller = new HomeController(emptyRepo, null);
        ConcurrentModel model = new ConcurrentModel();
        assertEquals("index", controller.home(1, model));
        assertEquals(0, ((List<?>) model.getAttribute("mediaList")).size());
        assertEquals(0, model.getAttribute("totalCatalogCount"));
        assertEquals(1, model.getAttribute("totalPages"));
        assertEquals(0, model.getAttribute("showingFrom"));
        assertEquals(0, model.getAttribute("showingTo"));
    }

    @Test
    void staticFaviconExistsWithValidIcoHeader() throws Exception {
        Path favicon = Path.of("src/main/resources/static/favicon.ico");
        assertTrue(Files.exists(favicon), "Expected static favicon.ico to exist");
        byte[] bytes = Files.readAllBytes(favicon);
        assertTrue(bytes.length > 22, "Expected non-empty ICO file");
        assertEquals(0, bytes[0]);
        assertEquals(0, bytes[1]);
        assertEquals(1, bytes[2]);
        assertEquals(0, bytes[3]);
    }
}
