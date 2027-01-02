package com.cinecircle.service;

import com.cinecircle.model.CatalogFilter;
import com.cinecircle.model.CatalogPage;
import com.cinecircle.repository.CatalogRepository;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.List;

@Service
public class CatalogService {

    private static final int MAX_KEYWORD_LENGTH = 100;
    private static final int MIN_RUNTIME_MINUTES = 30;
    private static final int MAX_RUNTIME_MINUTES = 400;
    private static final List<Integer> RUNTIME_OPTIONS = List.of(90, 110, 130, 150, 180);

    private final CatalogRepository catalogRepository;

    public CatalogService(CatalogRepository catalogRepository) {
        this.catalogRepository = catalogRepository;
    }

    public CatalogPage getCatalog(CatalogFilter raw, List<String> knownVibeTags) {
        CatalogFilter normalized = normalizeFilter(raw, knownVibeTags);
        CatalogPage result = catalogRepository.search(normalized);

        if (result != null
                && result.getItems().isEmpty()
                && result.getTotalCount() > 0
                && result.getPage() >= result.getTotalPages()) {
            int lastPage = Math.max(0, result.getTotalPages() - 1);
            CatalogFilter clamped = new CatalogFilter(
                    normalized.getKeyword(),
                    normalized.getVibeTag(),
                    normalized.getMaxRuntime(),
                    normalized.getMediaType(),
                    lastPage
            );
            result = catalogRepository.search(clamped);
        }

        return result;
    }

    public CatalogFilter normalizeFilter(CatalogFilter raw, List<String> knownVibeTags) {
        CatalogFilter base = (raw != null) ? raw.normalized() : new CatalogFilter().normalized();

        String keyword = base.getKeyword();
        if (keyword != null && keyword.length() > MAX_KEYWORD_LENGTH) {
            keyword = keyword.substring(0, MAX_KEYWORD_LENGTH).trim();
            if (keyword.isEmpty()) {
                keyword = null;
            }
        }

        String vibeTag = matchKnownVibeTag(base.getVibeTag(), knownVibeTags);

        Integer maxRuntime = base.getMaxRuntime();
        if (maxRuntime != null && (maxRuntime < MIN_RUNTIME_MINUTES || maxRuntime > MAX_RUNTIME_MINUTES)) {
            maxRuntime = null;
        }

        return new CatalogFilter(keyword, vibeTag, maxRuntime, base.getMediaType(), base.getPage());
    }

    public List<String> getVibeTags() {
        List<String> tags = catalogRepository.findAllVibeTags();
        return tags != null ? tags : Collections.emptyList();
    }

    public List<Integer> getRuntimeOptions() {
        return RUNTIME_OPTIONS;
    }

    private String matchKnownVibeTag(String candidate, List<String> knownVibeTags) {
        if (candidate == null || knownVibeTags == null || knownVibeTags.isEmpty()) {
            return null;
        }
        for (String knownTag : knownVibeTags) {
            if (knownTag != null && knownTag.equalsIgnoreCase(candidate)) {
                return knownTag;
            }
        }
        return null;
    }
}
