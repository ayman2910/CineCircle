package com.cinecircle.controller;

import com.cinecircle.model.MediaItem;
import com.cinecircle.model.Review;
import com.cinecircle.model.User;
import com.cinecircle.repository.UserRepository;
import com.cinecircle.service.DiaryService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.security.Principal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.time.format.TextStyle;
import java.util.List;
import java.util.Locale;

/**
 * Spring MVC controller for Feature F08 (Personal Watch Diary, Rewatch Logger and Calendar
 * Timeline).
 *
 * <p>Only routing, request values, the session user and view names live here. Every rule is in
 * {@link DiaryService}. Each route turns an {@code IllegalArgumentException} from the service into
 * a flash message, so the user never sees a stack trace.
 */
@Controller
@RequestMapping("/diary")
public class DiaryController {

    private final DiaryService diaryService;
    private final UserRepository userRepository;

    public DiaryController(DiaryService diaryService, UserRepository userRepository) {
        this.diaryService = diaryService;
        this.userRepository = userRepository;
    }

    /** The diary home: one month of the calendar and the newest entries. */
    @GetMapping({"", "/"})
    public String showDiary(@RequestParam(required = false) String month,
                            Principal principal,
                            Model model) {
        User currentUser = resolveCurrentUser(principal);
        YearMonth selected = parseMonth(month);
        List<Review> monthEntries = diaryService.entriesForMonth(currentUser.getId(), selected);

        model.addAttribute("currentUser", currentUser);
        model.addAttribute("cells", diaryService.buildCalendar(currentUser.getId(), selected));
        model.addAttribute("monthLabel", selected.getMonth().getDisplayName(TextStyle.FULL, Locale.ENGLISH)
                + " " + selected.getYear());
        model.addAttribute("previousMonth", selected.minusMonths(1).toString());
        model.addAttribute("nextMonth", selected.plusMonths(1).toString());
        model.addAttribute("currentMonth", selected.equals(YearMonth.now()));
        model.addAttribute("entryCount", monthEntries.size());
        model.addAttribute("titleCount", diaryService.countTitles(monthEntries));
        model.addAttribute("rewatchCount", diaryService.countRewatches(monthEntries));
        model.addAttribute("recentEntries", diaryService.recentEntries(currentUser.getId()));
        return "diary/index";
    }

    /** Empty form to log a watch or a rewatch. */
    @GetMapping("/new")
    public String showForm(@RequestParam(required = false) Long mediaId,
                           @RequestParam(required = false) Boolean rewatch,
                           Principal principal,
                           Model model) {
        model.addAttribute("currentUser", resolveCurrentUser(principal));
        model.addAttribute("catalog", diaryService.listCatalog());
        model.addAttribute("selectedMediaId", mediaId);
        model.addAttribute("prefillRewatch", Boolean.TRUE.equals(rewatch));
        model.addAttribute("today", LocalDate.now());
        return "diary/form";
    }

    /** Saves the entry as a new row and opens the month of the watch date. */
    @PostMapping({"", "/"})
    public String logWatch(@RequestParam(required = false) Long mediaId,
                           @RequestParam(required = false) String watchedDate,
                           @RequestParam(required = false) Integer storyScore,
                           @RequestParam(required = false) Integer actingScore,
                           @RequestParam(required = false) Integer visualsScore,
                           @RequestParam(required = false) Integer musicScore,
                           @RequestParam(required = false) Integer rewatchScore,
                           @RequestParam(required = false) String reviewText,
                           @RequestParam(defaultValue = "false") boolean isRewatch,
                           Principal principal,
                           RedirectAttributes redirectAttributes) {
        User currentUser = resolveCurrentUser(principal);
        LocalDate date;
        try {
            date = parseDate(watchedDate);
            diaryService.logWatch(currentUser.getId(), mediaId, date, storyScore, actingScore,
                    visualsScore, musicScore, rewatchScore, reviewText, isRewatch);
        } catch (IllegalArgumentException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
            return "redirect:/diary/new";
        }

        redirectAttributes.addFlashAttribute("successMessage",
                isRewatch ? "Rewatch logged." : "Watch logged.");
        return "redirect:/diary?month=" + YearMonth.from(date);
    }

    /** One title with its full watch history and the rating change. */
    @GetMapping("/title/{mediaId}")
    public String showTitle(@PathVariable Long mediaId,
                            Principal principal,
                            Model model,
                            RedirectAttributes redirectAttributes) {
        User currentUser = resolveCurrentUser(principal);
        try {
            MediaItem media = diaryService.requireMedia(mediaId);
            List<Review> entries = diaryService.titleEntries(currentUser.getId(), mediaId);
            Double delta = diaryService.ratingDelta(entries);

            model.addAttribute("currentUser", currentUser);
            model.addAttribute("media", media);
            model.addAttribute("posterUrl", Review.resolvePosterUrl(media.getPosterPath()));
            model.addAttribute("entries", entries);
            model.addAttribute("entryCount", entries.size());
            model.addAttribute("rewatchCount", diaryService.countRewatches(entries));
            model.addAttribute("delta", delta);
            model.addAttribute("deltaText", diaryService.deltaText(delta));
            model.addAttribute("firstEntry", entries.isEmpty() ? null : entries.get(0));
            model.addAttribute("latestEntry", diaryService.comparisonEntry(entries));
            return "diary/title";
        } catch (IllegalArgumentException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
            return "redirect:/diary";
        }
    }

    /** A non-numeric id in the URL goes back to the diary instead of an error page. */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public String handleInvalidParameterType(RedirectAttributes redirectAttributes) {
        redirectAttributes.addFlashAttribute("errorMessage", "Invalid diary request parameter.");
        return "redirect:/diary";
    }

    /** "2026-12" becomes December 2026. A missing or broken value means the current month. */
    private YearMonth parseMonth(String month) {
        if (month == null || month.trim().isEmpty()) {
            return YearMonth.now();
        }
        try {
            return YearMonth.parse(month.trim());
        } catch (DateTimeParseException ex) {
            return YearMonth.now();
        }
    }

    /** A missing date means today. A broken date is a clear error, not a crash. */
    private LocalDate parseDate(String watchedDate) {
        if (watchedDate == null || watchedDate.trim().isEmpty()) {
            return LocalDate.now();
        }
        try {
            return LocalDate.parse(watchedDate.trim());
        } catch (DateTimeParseException ex) {
            throw new IllegalArgumentException("Enter a valid watch date.");
        }
    }

    private User resolveCurrentUser(Principal principal) {
        if (principal == null || principal.getName() == null) {
            throw new IllegalStateException("Authenticated user not found");
        }
        return userRepository.findByEmail(UserRepository.normalizeEmail(principal.getName()))
                .orElseThrow(() -> new IllegalStateException("Authenticated user not found"));
    }
}
