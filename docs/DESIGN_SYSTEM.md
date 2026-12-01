# CineCircle Design System — Obsidian Cinema & Projector Gold

This document is the canonical UI/UX specification for **CineCircle** (`F1`–`F20`). Every teammate and AI coding agent MUST follow these tokens, layout rules, component primitives, and craft standards so every feature page looks natively built by the same design system.

---

## 1. Visual Direction & Craft Rules

- **Aesthetic:** Editorial cinema meets sleek dark streaming hub (MUBI / Letterboxd / A24 discipline).
- **Surface Language:** Deep obsidian grounds (`#09090b`), elevated charcoal-black panels (`#111216`), crisp `1px` translucent hairline borders (`rgba(255, 255, 255, 0.08)`), warm projector gold primary actions (`#e5a00d`), and warm ivory typography (`#f5f3ef`).
- **Strictly Forbidden Patterns:**
  - **NO generic Tailwind slate/indigo (`#0f172a`, `#1e293b`, `#6366f1`)** on any new or redesigned feature.
  - **NO eyebrow/kicker labels above `<h1>` or `<h2>` headings** (let the heading carry its own weight).
  - **NO gradient text** (`background-clip: text`) — use weight, scale, and spacing for emphasis.
  - **NO Unicode/emoji icons** (`🎬`, `⭐`, `🔥`) standing in for UI icons — use inline `<svg>` icons (`stroke="currentColor"`, `stroke-width="1.75"`, `aria-hidden="true"`).
  - **NO side-bar stripes on rounded boxes** (never place a thick colored left/right border bar on a rounded card or alert; use a full subtle border, background tint, or leading inline icon/dot).
  - **NO hard zero-blur offset shadows** (`4px 4px 0`).

---

## 2. Exact CSS Custom Property Tokens

All tokens are defined in `src/main/resources/static/css/style.css` under `:root`:

```css
:root {
    /* Surfaces & Grounds */
    --cc-bg: #09090b;
    --cc-bg-elevated: #111216;
    --cc-bg-subtle: #181920;
    --cc-bg-hover: #21232c;
    --cc-glass: rgba(9, 9, 11, 0.84);

    /* Translucent Hairline Borders */
    --cc-border: rgba(255, 255, 255, 0.08);
    --cc-border-strong: rgba(255, 255, 255, 0.16);

    /* Text Hierarchy (>= 4.5:1 contrast on #09090b / #111216) */
    --cc-text: #f5f3ef;
    --cc-text-secondary: #b5b2aa;
    --cc-text-muted: #8a8780;

    /* Brand Accents */
    --cc-accent: #e5a00d;        /* Primary fill — ALWAYS pair with --cc-accent-ink (#09090b) */
    --cc-accent-hover: #f2b42c;
    --cc-accent-ink: #09090b;
    --cc-accent-text: #f5be41;   /* Gold text on dark surfaces */
    --cc-accent-soft: rgba(229, 160, 13, 0.13);
    --cc-accent-border: rgba(229, 160, 13, 0.36);

    --cc-vermilion: #d94e34;
    --cc-vermilion-soft: rgba(217, 78, 52, 0.14);

    /* Semantic Status */
    --cc-safe: #34d399;
    --cc-safe-soft: rgba(52, 211, 153, 0.13);
    --cc-safe-border: rgba(52, 211, 153, 0.36);

    --cc-warning: #fbbf24;
    --cc-warning-soft: rgba(251, 191, 36, 0.14);
    --cc-warning-border: rgba(251, 191, 36, 0.38);

    --cc-danger: #f87171;
    --cc-danger-soft: rgba(248, 113, 113, 0.14);
    --cc-danger-border: rgba(248, 113, 113, 0.38);

    --cc-info: #93c5fd;
    --cc-info-soft: rgba(147, 197, 253, 0.12);
    --cc-info-border: rgba(147, 197, 253, 0.34);

    /* Typography */
    --cc-font-display: 'Bricolage Grotesque', system-ui, -apple-system, sans-serif;
    --cc-font-sans: 'Manrope', system-ui, -apple-system, BlinkMacSystemFont, 'Segoe UI', sans-serif;
    --cc-font-mono: 'JetBrains Mono', ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;

    /* Layout, Radii, Elevation & Motion */
    --cc-container-max: 1400px;
    --cc-nav-height: 60px;
    --cc-radius-sm: 6px;
    --cc-radius-md: 10px;
    --cc-radius-lg: 14px;
    --cc-radius-pill: 999px;
    --cc-shadow-sm: 0 4px 14px rgba(0, 0, 0, 0.32);
    --cc-shadow-lg: 0 18px 48px rgba(0, 0, 0, 0.56);
    --cc-ease: cubic-bezier(0.16, 1, 0.3, 1);

    /* Z-Index Layers */
    --cc-z-nav: 900;
    --cc-z-backdrop: 1050;
    --cc-z-sidebar: 1100;
}
```

> **Contrast Rule:** Whenever you use `--cc-accent` (`#e5a00d`) as a button or badge background, set text color to `var(--cc-accent-ink)` (`#09090b`), NEVER white `#ffffff`. Use `--cc-accent-text` (`#f5be41`) when rendering gold text on dark backgrounds.

---

## 3. Google Fonts `<head>` Snippet & Typography Scale

Include this exact Google Fonts snippet in every page `<head>` before `/css/style.css` and any feature stylesheet:

```html
<link rel="preconnect" href="https://fonts.googleapis.com">
<link rel="preconnect" href="https://fonts.gstatic.com" crossorigin>
<link href="https://fonts.googleapis.com/css2?family=Bricolage+Grotesque:opsz,wght@12..96,600;12..96,700;12..96,800&family=JetBrains+Mono:wght@400;500;600&family=Manrope:wght@400;500;600;700&display=swap" rel="stylesheet">
<link rel="stylesheet" th:href="@{/css/style.css}">
```

### Type Scale & Roles

| Role | Font Family | Size / Weight | Usage |
| :--- | :--- | :--- | :--- |
| **Hero / Page H1** | `--cc-font-display` | `clamp(1.6rem, 2.6vw, 2.25rem)` (Home up to `3rem`), `700`–`800`, tracking `-0.025em` to `-0.035em` | Page titles (`Bricolage Grotesque`) |
| **Section H2** | `--cc-font-display` | `1.2rem`–`1.35rem`, `700` | Section headers (`Bricolage Grotesque`) |
| **Card Title H3** | `--cc-font-display` | `1.0rem`–`1.08rem`, `700`, max 2 lines (`-webkit-line-clamp: 2`) | Media titles, panel titles |
| **Body & Controls** | `--cc-font-sans` | `0.88rem`–`0.96rem`, `400`–`600`, max measure `65`–`75ch` | Prose, labels, buttons (`Manrope`) |
| **Data & Codes** | `--cc-font-mono` | `0.72rem`–`0.85rem`, `font-variant-numeric: tabular-nums` | Episode codes (`S01E05`), runtimes, years, prices, stats (`JetBrains Mono`) |

---

## 4. Layout & Information Density Rules

- **Wide Fluid Shell:** Use `<main class="cc-page">` (or `.container`). Both resolve to `max-width: 1400px` with `padding: 0 clamp(1rem, 2.5vw, 2rem)`. Never wrap main catalog pages in cramped `800px` centered boxes.
- **No Dead Vertical Voids:** Keep `.cc-page-header` compact (`margin-bottom: 1.5rem`, aligned title + subtitle on the left, `.cc-stat-strip` or primary actions on the right). Start interactive toolbars and content grids above the fold.
- **Adaptive Grid Density:**
  - **Catalog / Poster Grids:** Use `.cc-poster-grid` (`repeat(auto-fill, minmax(210px, 1fr))` on desktop, 2 columns on mobile `<= 640px`).
  - **1–3 Items vs. 20+ Items:** When a page has 1–3 featured cards (e.g., `Tonight's Pick` top 3 recommendations), use an intentional 3-column or split feature layout with rich horizontal space rather than tiny cards floating in empty space. When a dashboard has 20+ items, use `.cc-poster-grid` or dense bordered tables with compact `.cc-toolbar` filter bars.
- **Spacing Rhythm:** Tight grouping inside components (`0.35rem`–`0.75rem`), clean separation between sections (`1.35rem`–`1.75rem`), always more space above a section heading than below it.

---

## 5. Shared `.cc-*` Classes vs. Feature-Scoped CSS Rules

**CRITICAL ISOLATION RULE:** Feature branches and teammates MUST **NEVER** modify `src/main/resources/static/css/style.css`.
Instead:
1. Reuse `.cc-*` primitives from `/css/style.css` directly in Thymeleaf templates.
2. Put any layout/component rules unique to your feature in `src/main/resources/static/css/f<N>-<slug>.css` (e.g., `f6-reviews.css`, `f16-discussions.css`) and prefix every feature-specific class with `.f<N>-*`.
3. Reference `var(--cc-*)` tokens inside your `.f<N>-*.css` file rather than hardcoding hex colors.

### Available `.cc-*` Primitives in `/css/style.css`

- **Layout:** `.cc-page`, `.cc-page-header`, `.cc-page-subtitle`, `.cc-toolbar`, `.cc-toolbar-group`, `.cc-section-title`, `.cc-panel`, `.cc-stat-strip`, `.cc-stat-tile`, `.cc-stat-value`, `.cc-stat-label`
- **Poster Grid:** `.cc-poster-grid`, `.cc-poster-card`, `.cc-poster-frame`, `.cc-poster-scrim`, `.cc-poster-badges`, `.cc-poster-fallback`, `.cc-poster-initials`, `.cc-poster-fallback-type`, `.cc-poster-fallback-title`, `.cc-poster-body`, `.cc-poster-title`, `.cc-poster-meta`, `.cc-poster-vibes`
- **Buttons:** `.cc-btn`, `.cc-btn-primary`, `.cc-btn-ghost`, `.cc-btn-danger`, `.cc-btn-sm`, `.cc-btn-full`
- **Badges & Pills:** `.cc-pill`, `.cc-badge`, `.cc-badge-safe`, `.cc-badge-accent`, `.cc-mono`
- **Forms & Alerts:** `.cc-field`, `.cc-input`, `.cc-select`, `.cc-flash`, `.cc-flash-success`, `.cc-flash-warning`, `.cc-flash-error`, `.cc-flash-info`, `.cc-empty-state`

---

## 6. Poster Image Contract

Every media card displaying TMDB artwork MUST:
1. Wrap the poster inside `.cc-poster-frame` (`aspect-ratio: 2 / 3; overflow: hidden;`). Never set fixed mismatched heights that crop movie titles or faces awkwardly.
2. Prefix relative TMDB `posterPath` values with `https://image.tmdb.org/t/p/w500` (avoiding double slashes, and honoring full `http`/`https` URLs if present).
3. Include `loading="lazy" decoding="async"` and an `onerror` handler that hides the broken `<img>` and displays `.cc-poster-fallback` (never rely on external `via.placeholder.com` URLs).

```html
<div class="cc-poster-frame">
    <img th:if="${item.posterPath != null and !#strings.isEmpty(item.posterPath)}"
         th:src="${#strings.startsWith(item.posterPath, 'http') ? item.posterPath : (#strings.startsWith(item.posterPath, '/') ? 'https://image.tmdb.org/t/p/w500' + item.posterPath : 'https://image.tmdb.org/t/p/w500/' + item.posterPath)}"
         th:alt="${item.title}"
         loading="lazy"
         decoding="async"
         onerror="this.onerror=null; this.style.display='none'; if (this.nextElementSibling) { this.nextElementSibling.style.display='flex'; }"/>
    <div class="cc-poster-fallback"
         th:style="${item.posterPath != null and !#strings.isEmpty(item.posterPath)} ? 'display:none;' : 'display:flex;'">
        <span class="cc-poster-initials"
              th:text="${#strings.isEmpty(item.title) ? 'CC' : #strings.toUpperCase(#strings.substring(item.title, 0, #strings.length(item.title) >= 2 ? 2 : 1))}">CC</span>
        <span class="cc-poster-fallback-type" th:text="${item.mediaType}">MOVIE</span>
        <span class="cc-poster-fallback-title" th:text="${item.title}">Title</span>
    </div>
</div>
```

---

## 7. Security, Accessibility & Motion Standards

- **Thymeleaf Safety:** Always use `th:text` (NEVER `th:utext`). Every `<form method="post">` MUST use `th:action="@{...}"` so Spring Security injects the CSRF token automatically.
- **Navigation Fragment:** Every template MUST include `<div th:replace="~{fragments/navbar :: navbar}"></div>`. Never edit `navbar.html` for single-feature links.
- **Contrast & Focus:** Maintain `>= 4.5:1` contrast for normal text and `>= 3:1` for large headings. Never remove `:focus-visible` outlines (`2px solid var(--cc-accent)`).
- **Motion:** Keep hover/state transitions between `150ms` and `240ms` using `var(--cc-ease)` (`cubic-bezier(0.16, 1, 0.3, 1)`), and respect `@media (prefers-reduced-motion: reduce)`.
