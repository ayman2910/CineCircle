package com.cinecircle.controller;

import com.cinecircle.model.MediaItem;
import com.cinecircle.repository.MediaItemRepository;
import com.cinecircle.service.TmdbService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.ArrayList;
import java.util.List;

@Controller
public class HomeController {

    public static final int HOME_PAGE_SIZE = 24;

    private static final Logger log = LoggerFactory.getLogger(HomeController.class);

    private final MediaItemRepository mediaItemRepository;
    private final TmdbService tmdbService;

    public HomeController(MediaItemRepository mediaItemRepository, TmdbService tmdbService) {
        this.mediaItemRepository = mediaItemRepository;
        this.tmdbService = tmdbService;
    }

    @GetMapping("/")
    public String home(@RequestParam(defaultValue = "1") int page, Model model) {
        List<MediaItem> allMedia = mediaItemRepository.findAll();
        int totalCount = allMedia != null ? allMedia.size() : 0;
        int totalPages = Math.max(1, (int) Math.ceil(totalCount / (double) HOME_PAGE_SIZE));
        int currentPage = Math.max(1, Math.min(page, totalPages));

        List<MediaItem> pageSlice;
        int showingFrom;
        int showingTo;
        if (totalCount == 0) {
            pageSlice = List.of();
            showingFrom = 0;
            showingTo = 0;
        } else {
            int startIdx = (currentPage - 1) * HOME_PAGE_SIZE;
            int endIdx = Math.min(startIdx + HOME_PAGE_SIZE, totalCount);
            pageSlice = new ArrayList<>(allMedia.subList(startIdx, endIdx));
            showingFrom = startIdx + 1;
            showingTo = endIdx;
        }

        model.addAttribute("mediaList", pageSlice);
        model.addAttribute("totalCatalogCount", totalCount);
        model.addAttribute("currentPage", currentPage);
        model.addAttribute("totalPages", totalPages);
        model.addAttribute("showingFrom", showingFrom);
        model.addAttribute("showingTo", showingTo);
        model.addAttribute("hasPreviousPage", currentPage > 1);
        model.addAttribute("hasNextPage", currentPage < totalPages);
        return "index";
    }

    @GetMapping("/sync-posters")
    public String syncPosters() {
        List<MediaItem> items = mediaItemRepository.findAll();
        int updatedCount = 0;
        for (MediaItem item : items) {
            String posterPath = tmdbService.fetchPosterPath(item);
            if (posterPath != null && !posterPath.isBlank()) {
                mediaItemRepository.updatePosterPath(item.getId(), posterPath);
                updatedCount++;
            }
        }
        log.info("Synced TMDB posters for {}/{} media items", updatedCount, items.size());
        return "redirect:/";
    }
}
