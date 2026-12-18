package com.cinecircle.service;

import com.cinecircle.model.Episode;
import com.cinecircle.model.EpisodeProgress;
import com.cinecircle.model.EpisodeViewModels.BingePaceStats;
import com.cinecircle.model.EpisodeViewModels.EpisodeItemView;
import com.cinecircle.model.EpisodeViewModels.SeasonGroup;
import com.cinecircle.model.EpisodeViewModels.SeriesTrackerDetail;
import com.cinecircle.model.EpisodeViewModels.SeriesTrackerSummary;
import com.cinecircle.model.MediaItem;
import com.cinecircle.repository.EpisodeRepository;
import com.cinecircle.repository.EpisodeRepository.SeriesWithEpisodeCount;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Business logic for F7 TV Series Episode Tracker &amp; Binge-Pace Calculator.
 */
@Service
public class EpisodeService {

    public static final int UNTRACKED_PAGE_SIZE = 24;
    public static final double MINUTES_PER_DAY_LIMIT = 1440.0;

    public static class DashboardViewData {
        private final List<SeriesTrackerSummary> trackedSeries;
        private final List<SeriesTrackerSummary> untrackedSeries;
        private final String activeStatus;
        private final Map<String, Integer> statusCounts;
        private final String browseQuery;
        private final int totalUntrackedCount;
        private final int filteredUntrackedCount;
        private final int currentPage;
        private final int totalPages;
        private final int showingFrom;
        private final int showingTo;

        public DashboardViewData(List<SeriesTrackerSummary> trackedSeries,
                                 List<SeriesTrackerSummary> untrackedSeries,
                                 String activeStatus,
                                 Map<String, Integer> statusCounts) {
            this(trackedSeries, untrackedSeries, activeStatus, statusCounts,
                    "", untrackedSeries != null ? untrackedSeries.size() : 0,
                    untrackedSeries != null ? untrackedSeries.size() : 0,
                    1, 1,
                    (untrackedSeries == null || untrackedSeries.isEmpty()) ? 0 : 1,
                    untrackedSeries != null ? untrackedSeries.size() : 0);
        }

        public DashboardViewData(List<SeriesTrackerSummary> trackedSeries,
                                 List<SeriesTrackerSummary> untrackedSeries,
                                 String activeStatus,
                                 Map<String, Integer> statusCounts,
                                 String browseQuery,
                                 int totalUntrackedCount,
                                 int filteredUntrackedCount,
                                 int currentPage,
                                 int totalPages,
                                 int showingFrom,
                                 int showingTo) {
            this.trackedSeries = trackedSeries;
            this.untrackedSeries = untrackedSeries;
            this.activeStatus = activeStatus;
            this.statusCounts = statusCounts;
            this.browseQuery = browseQuery != null ? browseQuery : "";
            this.totalUntrackedCount = totalUntrackedCount;
            this.filteredUntrackedCount = filteredUntrackedCount;
            this.currentPage = currentPage;
            this.totalPages = totalPages;
            this.showingFrom = showingFrom;
            this.showingTo = showingTo;
        }

        public List<SeriesTrackerSummary> getTrackedSeries() {
            return trackedSeries;
        }

        public List<SeriesTrackerSummary> getUntrackedSeries() {
            return untrackedSeries;
        }

        public String getActiveStatus() {
            return activeStatus;
        }

        public Map<String, Integer> getStatusCounts() {
            return statusCounts;
        }

        public String getBrowseQuery() {
            return browseQuery;
        }

        public int getTotalUntrackedCount() {
            return totalUntrackedCount;
        }

        public int getFilteredUntrackedCount() {
            return filteredUntrackedCount;
        }

        public int getCurrentPage() {
            return currentPage;
        }

        public int getTotalPages() {
            return totalPages;
        }

        public int getShowingFrom() {
            return showingFrom;
        }

        public int getShowingTo() {
            return showingTo;
        }

        public boolean isHasPreviousPage() {
            return currentPage > 1;
        }

        public boolean isHasNextPage() {
            return currentPage < totalPages;
        }
    }

    public static final long STALE_WATCHING_DAYS = 30L;

    private static final String TMDB_IMAGE_BASE = "https://image.tmdb.org/t/p/w500";
    private static final String TMDB_BACKDROP_BASE = "https://image.tmdb.org/t/p/w1280";
    private static final DateTimeFormatter MONTH_DAY_FMT = DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH);
    private static final DateTimeFormatter FULL_DATE_FMT = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH);
    private static final Set<String> VALID_WATCH_STATUSES = Set.of("WATCHING", "ON_HOLD", "DROPPED", "COMPLETED");
    private static final Map<String, String> LANGUAGE_LABELS = Map.ofEntries(
            Map.entry("bn", "Bangla"),
            Map.entry("en", "English"),
            Map.entry("hi", "Hindi"),
            Map.entry("ja", "Japanese"),
            Map.entry("ko", "Korean"),
            Map.entry("fr", "French"),
            Map.entry("es", "Spanish"),
            Map.entry("de", "German"),
            Map.entry("it", "Italian"),
            Map.entry("zh", "Chinese"),
            Map.entry("fa", "Persian"),
            Map.entry("ar", "Arabic"),
            Map.entry("tr", "Turkish"),
            Map.entry("pt", "Portuguese")
    );

    private final EpisodeRepository episodeRepository;
    private final EpisodeTmdbSyncService episodeTmdbSyncService;

    public EpisodeService(EpisodeRepository episodeRepository, EpisodeTmdbSyncService episodeTmdbSyncService) {
        this.episodeRepository = episodeRepository;
        this.episodeTmdbSyncService = episodeTmdbSyncService;
    }

    public String resolvePosterUrl(String posterPath) {
        return resolveTmdbImageUrl(posterPath, TMDB_IMAGE_BASE);
    }

    public String resolveBackdropUrl(String backdropPath) {
        return resolveTmdbImageUrl(backdropPath, TMDB_BACKDROP_BASE);
    }

    private static String resolveTmdbImageUrl(String path, String baseUrl) {
        if (path == null || path.isBlank()) {
            return null;
        }
        String trimmed = path.trim();
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            return trimmed;
        }
        if (trimmed.startsWith("/")) {
            return baseUrl + trimmed;
        }
        return baseUrl + "/" + trimmed;
    }

    public String formatActivityLabel(EpisodeProgress progress, LocalDateTime now) {
        if (progress == null) {
            return null;
        }
        LocalDate today = (now != null ? now : LocalDateTime.now()).toLocalDate();
        if ("COMPLETED".equalsIgnoreCase(normalizeWatchStatus(progress.getWatchStatus()))
                && progress.getCompletedAt() != null) {
            return "Finished " + progress.getCompletedAt().toLocalDate().format(MONTH_DAY_FMT);
        }
        if (progress.getUpdatedAt() != null) {
            long days = Math.max(0L, ChronoUnit.DAYS.between(progress.getUpdatedAt().toLocalDate(), today));
            if (days == 0L) {
                return "Last logged today";
            }
            return "Last logged " + days + "d ago";
        }
        return null;
    }

    public boolean isStaleWatching(EpisodeProgress progress, LocalDateTime now) {
        if (progress == null || progress.getUpdatedAt() == null) {
            return false;
        }
        if (!"WATCHING".equalsIgnoreCase(normalizeWatchStatus(progress.getWatchStatus()))) {
            return false;
        }
        LocalDate today = (now != null ? now : LocalDateTime.now()).toLocalDate();
        return ChronoUnit.DAYS.between(progress.getUpdatedAt().toLocalDate(), today) >= STALE_WATCHING_DAYS;
    }

    public String buildCatalogSpanLabel(MediaItem series, int syncedCount) {
        int effectiveEpisodes = syncedCount > 0
                ? syncedCount
                : (series != null && series.getEpisodeCount() != null && series.getEpisodeCount() > 0
                        ? series.getEpisodeCount()
                        : 0);
        int seasons = (series != null && series.getSeasonCount() != null && series.getSeasonCount() > 0)
                ? series.getSeasonCount()
                : 0;

        if (seasons > 0 && effectiveEpisodes > 0) {
            return seasons + (seasons == 1 ? " Season" : " Seasons") + " · " + effectiveEpisodes + " eps";
        }
        if (effectiveEpisodes > 0) {
            return effectiveEpisodes + " eps";
        }
        if (seasons > 0) {
            return seasons + (seasons == 1 ? " Season" : " Seasons");
        }
        return "Not synced";
    }

    public int computeNewEpisodesDelta(MediaItem series, int syncedCount) {
        if (series == null || syncedCount <= 0 || series.getEpisodeCount() == null) {
            return 0;
        }
        String status = normalizeOptionalText(series.getSeriesStatus());
        if (!"Returning Series".equalsIgnoreCase(status)) {
            return 0;
        }
        return Math.max(0, series.getEpisodeCount() - syncedCount);
    }

    public String formatLanguageLabel(String isoCode) {
        if (isoCode == null || isoCode.isBlank()) {
            return null;
        }
        String norm = isoCode.trim().toLowerCase(Locale.ROOT);
        return LANGUAGE_LABELS.getOrDefault(norm, norm.toUpperCase(Locale.ROOT));
    }

    public String formatLastAirDate(LocalDate date) {
        return date != null ? "Last aired " + date.format(FULL_DATE_FMT) : null;
    }

    private static String normalizeOptionalText(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return raw.trim();
    }

    public boolean isEpisodeWatched(Episode ep, EpisodeProgress progress) {
        if (ep == null || progress == null) {
            return false;
        }
        return (ep.getSeasonNumber() < progress.getHighestSeason())
                || (ep.getSeasonNumber() == progress.getHighestSeason()
                && ep.getEpisodeNumber() <= progress.getHighestEpisode());
    }

    public BingePaceStats calculateStats(List<Episode> episodes, EpisodeProgress progress) {
        BingePaceStats stats = new BingePaceStats();
        if (episodes == null || episodes.isEmpty()) {
            stats.setCompletionPercent(0);
            stats.setFormattedRemainingTime("0m");
            stats.setFormattedDailyTime("0m/day");
            stats.setPaceSummaryLabel("Sync episodes to calculate pace");
            return stats;
        }

        int totalEpisodes = episodes.size();
        int watchedEpisodes = 0;
        int totalMinutes = 0;
        int watchedMinutes = 0;

        for (Episode ep : episodes) {
            int runtime = Math.max(0, ep.getRuntimeMinutes());
            totalMinutes += runtime;
            if (isEpisodeWatched(ep, progress)) {
                watchedEpisodes++;
                watchedMinutes += runtime;
            }
        }

        int remainingEpisodes = totalEpisodes - watchedEpisodes;
        int remainingMinutes = Math.max(0, totalMinutes - watchedMinutes);
        int completionPercent = (int) Math.round(watchedEpisodes * 100.0 / totalEpisodes);
        String formattedRemaining = formatDuration(remainingMinutes);

        stats.setTotalEpisodes(totalEpisodes);
        stats.setWatchedEpisodes(watchedEpisodes);
        stats.setRemainingEpisodes(remainingEpisodes);
        stats.setTotalMinutes(totalMinutes);
        stats.setWatchedMinutes(watchedMinutes);
        stats.setRemainingMinutes(remainingMinutes);
        stats.setCompletionPercent(completionPercent);
        stats.setFormattedRemainingTime(formattedRemaining);

        if (remainingEpisodes == 0) {
            stats.setCompleted(true);
            stats.setOverdue(false);
            stats.setEpisodesPerDay(0.0);
            stats.setMinutesPerDay(0.0);
            stats.setFormattedDailyTime("0m/day");
            if (progress != null && progress.getTargetFinishDate() != null) {
                stats.setDaysRemaining(ChronoUnit.DAYS.between(LocalDate.now(), progress.getTargetFinishDate()));
            }
            stats.setPaceSummaryLabel("Series completed!");
            return stats;
        }

        if (progress == null || progress.getTargetFinishDate() == null) {
            stats.setDaysRemaining(null);
            stats.setEpisodesPerDay(0.0);
            stats.setMinutesPerDay(0.0);
            stats.setFormattedDailyTime("0m/day");
            stats.setPaceSummaryLabel("Set a target date to calculate daily pace");
            return stats;
        }

        long days = ChronoUnit.DAYS.between(LocalDate.now(), progress.getTargetFinishDate());
        stats.setDaysRemaining(days);

        if (days < 0) {
            stats.setOverdue(true);
            stats.setUnrealisticPace(false);
            stats.setPaceWarningMessage(null);
            stats.setEpisodesPerDay(0.0);
            stats.setMinutesPerDay(0.0);
            stats.setFormattedDailyTime("0m/day");
            stats.setPaceSummaryLabel("Target date passed (" + Math.abs(days) + " days overdue)");
        } else if (days == 0) {
            stats.setOverdue(false);
            stats.setEpisodesPerDay(remainingEpisodes);
            stats.setMinutesPerDay(remainingMinutes);
            stats.setFormattedDailyTime(formattedRemaining + "/day");
            stats.setPaceSummaryLabel("Finish today: " + remainingEpisodes + " eps (" + formattedRemaining + ")");
            applyPaceFeasibilityWarning(stats, remainingMinutes, remainingMinutes);
        } else {
            stats.setOverdue(false);
            double episodesPerDay = Math.round((remainingEpisodes * 10.0) / days) / 10.0;
            double minutesPerDay = (double) remainingMinutes / days;
            int roundedDailyMinutes = remainingMinutes > 0
                    ? Math.max(1, (int) Math.round(minutesPerDay))
                    : 0;
            String formattedDailyTime = formatDuration(roundedDailyMinutes) + "/day";

            stats.setEpisodesPerDay(episodesPerDay);
            stats.setMinutesPerDay(minutesPerDay);
            stats.setFormattedDailyTime(formattedDailyTime);
            stats.setPaceSummaryLabel(String.format(Locale.ROOT, "%.1f eps/day (%s)",
                    episodesPerDay, formattedDailyTime));
            applyPaceFeasibilityWarning(stats, remainingMinutes, minutesPerDay);
        }

        return stats;
    }

    public String normalizeStatusFilter(String statusFilter) {
        if (statusFilter == null || statusFilter.isBlank()) {
            return "ALL";
        }
        String normalized = statusFilter.trim().toUpperCase(Locale.ROOT);
        if ("ALL".equals(normalized) || VALID_WATCH_STATUSES.contains(normalized)) {
            return normalized;
        }
        return "ALL";
    }

    public DashboardViewData getDashboardData(Long userId, String statusFilter) {
        return getDashboardData(userId, statusFilter, null, 1);
    }

    public DashboardViewData getDashboardData(Long userId, String statusFilter, String browseQuery, int requestedPage) {
        String activeStatus = normalizeStatusFilter(statusFilter);
        String trimmedQuery = browseQuery != null ? browseQuery.trim() : "";
        List<SeriesWithEpisodeCount> allSeriesWithCounts = episodeRepository.findAllSeriesWithEpisodeCounts();

        Map<Long, MediaItem> seriesById = new HashMap<>(allSeriesWithCounts.size() * 2);
        for (SeriesWithEpisodeCount entry : allSeriesWithCounts) {
            seriesById.put(entry.series().getId(), entry.series());
        }

        List<EpisodeProgress> progressList = episodeRepository.findAllProgressByUserId(userId);
        Map<String, Integer> statusCounts = createEmptyStatusCounts();
        Set<Long> trackedSeriesIds = new LinkedHashSet<>();

        for (EpisodeProgress progress : progressList) {
            if (!seriesById.containsKey(progress.getSeriesMediaId())) {
                continue;
            }
            trackedSeriesIds.add(progress.getSeriesMediaId());
            statusCounts.put("ALL", statusCounts.get("ALL") + 1);
            String normalizedStatus = normalizeWatchStatus(progress.getWatchStatus());
            statusCounts.put(normalizedStatus, statusCounts.getOrDefault(normalizedStatus, 0) + 1);
        }

        Map<Long, List<Episode>> episodesBySeriesId = trackedSeriesIds.isEmpty()
                ? Map.of()
                : episodeRepository.findEpisodesBySeriesIds(trackedSeriesIds);

        LocalDateTime now = LocalDateTime.now();
        List<SeriesTrackerSummary> trackedSeries = new ArrayList<>();
        for (EpisodeProgress progress : progressList) {
            MediaItem series = seriesById.get(progress.getSeriesMediaId());
            if (series == null) {
                continue;
            }
            String normalizedStatus = normalizeWatchStatus(progress.getWatchStatus());
            if (!"ALL".equals(activeStatus) && !normalizedStatus.equals(activeStatus)) {
                continue;
            }
            List<Episode> episodes = episodesBySeriesId.getOrDefault(series.getId(), List.of());
            trackedSeries.add(buildSeriesSummary(series, episodes, progress, now));
        }

        int totalUntrackedCount = 0;
        List<SeriesTrackerSummary> matchingUntracked = new ArrayList<>();
        String lowerNeedle = trimmedQuery.toLowerCase(Locale.ROOT);
        for (SeriesWithEpisodeCount entry : allSeriesWithCounts) {
            MediaItem series = entry.series();
            if (trackedSeriesIds.contains(series.getId())) {
                continue;
            }
            totalUntrackedCount++;
            if (lowerNeedle.isEmpty() || matchesBrowseQuery(series, lowerNeedle)) {
                matchingUntracked.add(buildUntrackedSummary(series, entry.episodeCount()));
            }
        }

        int filteredUntrackedCount = matchingUntracked.size();
        int totalPages = Math.max(1, (int) Math.ceil(filteredUntrackedCount / (double) UNTRACKED_PAGE_SIZE));
        int currentPage = Math.max(1, Math.min(requestedPage, totalPages));

        List<SeriesTrackerSummary> pageSlice;
        int showingFrom;
        int showingTo;
        if (filteredUntrackedCount == 0) {
            pageSlice = List.of();
            showingFrom = 0;
            showingTo = 0;
        } else {
            int startIdx = (currentPage - 1) * UNTRACKED_PAGE_SIZE;
            int endIdx = Math.min(startIdx + UNTRACKED_PAGE_SIZE, filteredUntrackedCount);
            pageSlice = new ArrayList<>(matchingUntracked.subList(startIdx, endIdx));
            showingFrom = startIdx + 1;
            showingTo = endIdx;
        }

        return new DashboardViewData(
                trackedSeries,
                pageSlice,
                activeStatus,
                statusCounts,
                trimmedQuery,
                totalUntrackedCount,
                filteredUntrackedCount,
                currentPage,
                totalPages,
                showingFrom,
                showingTo
        );
    }

    public Optional<SeriesTrackerDetail> getSeriesDetail(Long userId, Long seriesId) {
        Optional<MediaItem> seriesOpt = episodeRepository.findSeriesById(seriesId);
        if (seriesOpt.isEmpty()) {
            return Optional.empty();
        }

        MediaItem series = seriesOpt.get();
        List<Episode> episodes = episodeRepository.findEpisodesBySeriesId(seriesId);
        EpisodeProgress progress = episodeRepository.findProgressByUserAndSeries(userId, seriesId)
                .orElseGet(() -> createDefaultProgress(userId, seriesId));

        LocalDateTime now = LocalDateTime.now();
        int syncedCount = episodes.size();
        int newEpisodesDelta = computeNewEpisodesDelta(series, syncedCount);

        SeriesTrackerDetail detail = new SeriesTrackerDetail();
        detail.setSeries(series);
        detail.setResolvedPosterUrl(resolvePosterUrl(series.getPosterPath()));
        detail.setResolvedBackdropUrl(resolveBackdropUrl(series.getBackdropPath()));
        detail.setProgress(progress);
        detail.setStats(calculateStats(episodes, progress));
        detail.setNextEpisode(findNextEpisode(episodes, progress));
        detail.setSeasons(buildSeasonGroups(episodes, progress));
        detail.setHasEpisodes(!episodes.isEmpty());
        detail.setCanSyncFromTmdb(episodeTmdbSyncService.hasValidTmdbId(series));
        detail.setActivityLabel(formatActivityLabel(progress, now));
        detail.setStaleWatching(isStaleWatching(progress, now));
        detail.setCatalogSpanLabel(buildCatalogSpanLabel(series, syncedCount));
        detail.setNewEpisodesDelta(newEpisodesDelta);
        detail.setHasNewEpisodesHint(newEpisodesDelta > 0);
        detail.setLanguageLabel(formatLanguageLabel(series.getOriginalLanguage()));
        detail.setSeriesStatusLabel(normalizeOptionalText(series.getSeriesStatus()));
        detail.setLastAirDateLabel(formatLastAirDate(series.getLastAirDate()));
        return Optional.of(detail);
    }

    public void startTracking(Long userId, Long seriesId) {
        episodeRepository.insertProgressIfAbsent(userId, seriesId);
    }

    public Optional<EpisodeProgress> toggleEpisodeCheckpointAndGet(Long userId,
                                                                   Long seriesId,
                                                                   int seasonNumber,
                                                                   int episodeNumber) {
        List<Episode> episodes = episodeRepository.findEpisodesBySeriesId(seriesId);
        if (episodes.isEmpty()) {
            return Optional.empty();
        }

        int clickedIndex = -1;
        for (int i = 0; i < episodes.size(); i++) {
            Episode ep = episodes.get(i);
            if (ep.getSeasonNumber() == seasonNumber && ep.getEpisodeNumber() == episodeNumber) {
                clickedIndex = i;
                break;
            }
        }
        if (clickedIndex < 0) {
            return Optional.empty();
        }

        EpisodeProgress progress = episodeRepository.findProgressByUserAndSeries(userId, seriesId)
                .orElseGet(() -> createDefaultProgress(userId, seriesId));

        int newSeason;
        int newEpisode;
        if (progress.getHighestSeason() == seasonNumber && progress.getHighestEpisode() == episodeNumber) {
            if (clickedIndex > 0) {
                Episode previous = episodes.get(clickedIndex - 1);
                newSeason = previous.getSeasonNumber();
                newEpisode = previous.getEpisodeNumber();
            } else {
                newSeason = 1;
                newEpisode = 0;
            }
        } else {
            newSeason = seasonNumber;
            newEpisode = episodeNumber;
        }

        applyCheckpointAndSave(progress, episodes, newSeason, newEpisode);
        return Optional.of(progress);
    }

    public Optional<EpisodeProgress> advanceNextEpisodeAndGet(Long userId, Long seriesId) {
        List<Episode> episodes = episodeRepository.findEpisodesBySeriesId(seriesId);
        if (episodes.isEmpty()) {
            return Optional.empty();
        }

        EpisodeProgress progress = episodeRepository.findProgressByUserAndSeries(userId, seriesId)
                .orElseGet(() -> createDefaultProgress(userId, seriesId));

        Episode nextEpisode = findNextEpisode(episodes, progress);
        if (nextEpisode == null) {
            return Optional.of(progress);
        }

        applyCheckpointAndSave(progress, episodes, nextEpisode.getSeasonNumber(), nextEpisode.getEpisodeNumber());
        return Optional.of(progress);
    }

    public boolean updateSettingsIfSeriesExists(Long userId,
                                                Long seriesId,
                                                String watchStatus,
                                                LocalDate targetFinishDate) {
        return episodeRepository.upsertSettings(
                userId,
                seriesId,
                normalizeWatchStatus(watchStatus),
                targetFinishDate
        ) > 0;
    }

    public boolean resetProgressIfSeriesExists(Long userId, Long seriesId) {
        return episodeRepository.resetProgressIfSeriesExists(userId, seriesId) > 0;
    }

    public void removeTracking(Long userId, Long seriesId) {
        episodeRepository.deleteProgress(userId, seriesId);
    }

    private void applyCheckpointAndSave(EpisodeProgress progress,
                                        List<Episode> episodes,
                                        int newSeason,
                                        int newEpisode) {
        Episode lastEpisode = episodes.get(episodes.size() - 1);
        boolean atFinalEpisode = newSeason == lastEpisode.getSeasonNumber()
                && newEpisode == lastEpisode.getEpisodeNumber();

        String currentStatus = normalizeWatchStatus(progress.getWatchStatus());
        String updatedStatus;
        if (atFinalEpisode) {
            updatedStatus = "COMPLETED";
        } else if ("COMPLETED".equals(currentStatus)) {
            updatedStatus = "WATCHING";
        } else {
            updatedStatus = currentStatus;
        }

        progress.setHighestSeason(newSeason);
        progress.setHighestEpisode(newEpisode);
        progress.setWatchStatus(updatedStatus);
        episodeRepository.upsertProgress(progress);
    }

    private SeriesTrackerSummary buildSeriesSummary(MediaItem series,
                                                    List<Episode> episodes,
                                                    EpisodeProgress progress,
                                                    LocalDateTime now) {
        int syncedCount = episodes != null ? episodes.size() : 0;
        int newEpisodesDelta = computeNewEpisodesDelta(series, syncedCount);
        SeriesTrackerSummary summary = new SeriesTrackerSummary();
        summary.setSeries(series);
        summary.setResolvedPosterUrl(resolvePosterUrl(series.getPosterPath()));
        summary.setProgress(progress);
        summary.setStats(calculateStats(episodes, progress));
        summary.setNextEpisode(findNextEpisode(episodes, progress));
        summary.setActivityLabel(formatActivityLabel(progress, now));
        summary.setStaleWatching(isStaleWatching(progress, now));
        summary.setCatalogSpanLabel(buildCatalogSpanLabel(series, syncedCount));
        summary.setNewEpisodesDelta(newEpisodesDelta);
        summary.setHasNewEpisodesHint(newEpisodesDelta > 0);
        summary.setLanguageLabel(formatLanguageLabel(series.getOriginalLanguage()));
        summary.setSeriesStatusLabel(normalizeOptionalText(series.getSeriesStatus()));
        return summary;
    }

    private SeriesTrackerSummary buildUntrackedSummary(MediaItem series, int episodeCount) {
        BingePaceStats stats = new BingePaceStats();
        stats.setTotalEpisodes(episodeCount);
        stats.setRemainingEpisodes(episodeCount);
        stats.setCompletionPercent(0);
        stats.setFormattedRemainingTime("0m");
        stats.setFormattedDailyTime("0m/day");
        stats.setPaceSummaryLabel(episodeCount > 0
                ? "Start tracking to calculate pace"
                : "Sync episodes to calculate pace");

        SeriesTrackerSummary summary = new SeriesTrackerSummary();
        summary.setSeries(series);
        summary.setResolvedPosterUrl(resolvePosterUrl(series.getPosterPath()));
        summary.setProgress(null);
        summary.setStats(stats);
        summary.setNextEpisode(null);
        summary.setCatalogSpanLabel(buildCatalogSpanLabel(series, episodeCount));
        summary.setLanguageLabel(formatLanguageLabel(series.getOriginalLanguage()));
        summary.setSeriesStatusLabel(normalizeOptionalText(series.getSeriesStatus()));
        return summary;
    }

    private Map<String, Integer> createEmptyStatusCounts() {
        Map<String, Integer> counts = new LinkedHashMap<>();
        counts.put("ALL", 0);
        counts.put("WATCHING", 0);
        counts.put("ON_HOLD", 0);
        counts.put("COMPLETED", 0);
        counts.put("DROPPED", 0);
        return counts;
    }

    private List<SeasonGroup> buildSeasonGroups(List<Episode> episodes, EpisodeProgress progress) {
        Map<Integer, List<Episode>> bySeason = new LinkedHashMap<>();
        for (Episode ep : episodes) {
            bySeason.computeIfAbsent(ep.getSeasonNumber(), ignored -> new ArrayList<>()).add(ep);
        }

        List<SeasonGroup> groups = new ArrayList<>();
        for (Map.Entry<Integer, List<Episode>> entry : bySeason.entrySet()) {
            SeasonGroup group = new SeasonGroup();
            group.setSeasonNumber(entry.getKey());
            List<Episode> seasonEps = entry.getValue();
            int watchedCount = 0;
            int totalMinutes = 0;
            List<EpisodeItemView> itemViews = new ArrayList<>(seasonEps.size());

            for (Episode ep : seasonEps) {
                boolean watched = isEpisodeWatched(ep, progress);
                boolean currentCheckpoint = progress != null
                        && ep.getSeasonNumber() == progress.getHighestSeason()
                        && ep.getEpisodeNumber() == progress.getHighestEpisode();
                if (watched) {
                    watchedCount++;
                }
                totalMinutes += Math.max(0, ep.getRuntimeMinutes());
                itemViews.add(new EpisodeItemView(ep, watched, currentCheckpoint));
            }

            group.setTotalInSeason(seasonEps.size());
            group.setWatchedInSeason(watchedCount);
            group.setTotalMinutesInSeason(totalMinutes);
            group.setFullyWatched(!seasonEps.isEmpty() && watchedCount == seasonEps.size());
            group.setEpisodes(itemViews);
            groups.add(group);
        }
        return groups;
    }

    private Episode findNextEpisode(List<Episode> episodes, EpisodeProgress progress) {
        if (episodes == null || episodes.isEmpty()) {
            return null;
        }
        for (Episode ep : episodes) {
            if (!isEpisodeWatched(ep, progress)) {
                return ep;
            }
        }
        return null;
    }

    private EpisodeProgress createDefaultProgress(Long userId, Long seriesId) {
        EpisodeProgress progress = new EpisodeProgress();
        progress.setUserId(userId);
        progress.setSeriesMediaId(seriesId);
        progress.setHighestSeason(1);
        progress.setHighestEpisode(0);
        progress.setWatchStatus("WATCHING");
        progress.setTargetFinishDate(null);
        return progress;
    }

    private String normalizeWatchStatus(String watchStatus) {
        if (watchStatus == null || watchStatus.isBlank()) {
            return "WATCHING";
        }
        String normalized = watchStatus.trim().toUpperCase(Locale.ROOT);
        return VALID_WATCH_STATUSES.contains(normalized) ? normalized : "WATCHING";
    }

    private void applyPaceFeasibilityWarning(BingePaceStats stats, int remainingMinutes, double minutesPerDay) {
        if (minutesPerDay > MINUTES_PER_DAY_LIMIT) {
            long minDays = Math.max(1L, (long) Math.ceil(remainingMinutes / MINUTES_PER_DAY_LIMIT));
            stats.setUnrealisticPace(true);
            stats.setPaceWarningMessage("Exceeds 24h/day — needs at least " + minDays + (minDays == 1L ? " day" : " days"));
        } else {
            stats.setUnrealisticPace(false);
            stats.setPaceWarningMessage(null);
        }
    }

    private boolean matchesBrowseQuery(MediaItem series, String lowerNeedle) {
        if (series == null || lowerNeedle == null || lowerNeedle.isEmpty()) {
            return true;
        }
        if (containsIgnoreCase(series.getTitle(), lowerNeedle)
                || containsIgnoreCase(series.getGenre(), lowerNeedle)
                || containsIgnoreCase(series.getVibeTags(), lowerNeedle)
                || containsIgnoreCase(series.getDirector(), lowerNeedle)
                || containsIgnoreCase(series.getOriginalLanguage(), lowerNeedle)) {
            return true;
        }
        String languageLabel = formatLanguageLabel(series.getOriginalLanguage());
        if (containsIgnoreCase(languageLabel, lowerNeedle)
                || ("bn".equalsIgnoreCase(normalizeOptionalText(series.getOriginalLanguage()))
                        && "bengali".contains(lowerNeedle))) {
            return true;
        }
        return series.getReleaseYear() != null
                && String.valueOf(series.getReleaseYear()).contains(lowerNeedle);
    }

    private boolean containsIgnoreCase(String value, String lowerNeedle) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(lowerNeedle);
    }

    private String formatDuration(int minutes) {
        if (minutes <= 0) {
            return "0m";
        }
        if (minutes < 60) {
            return minutes + "m";
        }
        int hours = minutes / 60;
        int mins = minutes % 60;
        return hours + "h " + mins + "m";
    }
}
