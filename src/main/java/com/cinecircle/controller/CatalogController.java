package com.cinecircle.controller;

import com.cinecircle.model.CatalogFilter;
import com.cinecircle.model.CatalogPage;
import com.cinecircle.repository.CatalogRepository;
import com.cinecircle.service.CatalogService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.Collections;
import java.util.List;

@Controller
@RequestMapping("/catalog")
public class CatalogController {

    private static final Logger log = LoggerFactory.getLogger(CatalogController.class);
    private static final List<String> MEDIA_TYPES = List.of("ALL", "MOVIE", "SERIES");
    private static final String FRIENDLY_ERROR_MESSAGE =
            "We could not load the catalog right now. Please try again shortly.";

    private final CatalogService catalogService;

    public CatalogController(CatalogService catalogService) {
        this.catalogService = catalogService;
    }

    @GetMapping({"", "/"})
    public String catalog(
            @RequestParam(name = "q", required = false) String q,
            @RequestParam(name = "vibe", required = false) String vibe,
            @RequestParam(name = "maxRuntime", required = false) Integer maxRuntime,
            @RequestParam(name = "type", required = false) String type,
            @RequestParam(name = "page", defaultValue = "0") int page,
            Model model) {

        CatalogFilter rawFilter = new CatalogFilter(q, vibe, maxRuntime, type, page);
        List<String> vibeTags = Collections.emptyList();
        CatalogFilter effectiveFilter = rawFilter.normalized();
        CatalogPage catalogPage = new CatalogPage(Collections.emptyList(), 0L, 0, CatalogRepository.PAGE_SIZE);

        try {
            vibeTags = catalogService.getVibeTags();
            effectiveFilter = catalogService.normalizeFilter(rawFilter, vibeTags);
            catalogPage = catalogService.getCatalog(effectiveFilter, vibeTags);
            if (catalogPage.getPage() != effectiveFilter.getPage()) {
                effectiveFilter.setPage(catalogPage.getPage());
            }
        } catch (DataAccessException ex) {
            log.error("Failed to load catalog for type={}, page={}",
                    effectiveFilter.getMediaType(), effectiveFilter.getPage(), ex);
            vibeTags = Collections.emptyList();
            effectiveFilter = catalogService.normalizeFilter(rawFilter, Collections.emptyList());
            catalogPage = new CatalogPage(Collections.emptyList(), 0L, 0, CatalogRepository.PAGE_SIZE);
            model.addAttribute("errorMessage", FRIENDLY_ERROR_MESSAGE);
        }

        model.addAttribute("catalog", catalogPage);
        model.addAttribute("filter", effectiveFilter);
        model.addAttribute("vibeTags", vibeTags);
        model.addAttribute("runtimeOptions", catalogService.getRuntimeOptions());
        model.addAttribute("mediaTypes", MEDIA_TYPES);
        model.addAttribute("selectedVibe", effectiveFilter.getVibeTag());
        model.addAttribute("selectedRuntime", effectiveFilter.getMaxRuntime());
        model.addAttribute("selectedType", effectiveFilter.getMediaType());
        model.addAttribute("keyword", effectiveFilter.getKeyword());

        return "catalog/index";
    }
}
