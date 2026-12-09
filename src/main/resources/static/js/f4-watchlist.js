(function () {
    "use strict";

    document.addEventListener("DOMContentLoaded", function () {
        var filterForm = document.getElementById("f4FilterForm");
        var sortSelect = document.getElementById("f4SortSelect");

        if (filterForm && sortSelect) {
            sortSelect.addEventListener("change", function () {
                filterForm.submit();
            });
        }

        var addPanel = document.getElementById("f4AddCatalogPanel");
        var addSearchInput = document.getElementById("f4AddSearchInput");
        var jumpTriggers = document.querySelectorAll("#f4JumpToAddBtn, [data-jump-add]");
        var prefersReducedMotion = window.matchMedia && window.matchMedia("(prefers-reduced-motion: reduce)").matches;

        if (addPanel && jumpTriggers.length > 0) {
            jumpTriggers.forEach(function (trigger) {
                trigger.addEventListener("click", function (event) {
                    event.preventDefault();
                    addPanel.scrollIntoView({
                        behavior: prefersReducedMotion ? "auto" : "smooth",
                        block: "start"
                    });
                    if (addSearchInput) {
                        addSearchInput.focus({ preventScroll: true });
                    }
                });
            });
        }

        var dismissButtons = document.querySelectorAll("[data-dismiss-banner]");
        dismissButtons.forEach(function (btn) {
            btn.addEventListener("click", function () {
                var banner = btn.closest(".f4-flash, .f4-archive-banner");
                if (banner) {
                    banner.hidden = true;
                }
            });
        });

        var catalogGrid = document.getElementById("f4CatalogGrid");
        var catalogCountEl = document.getElementById("f4CatalogVisibleCount");
        var clientEmptyEl = document.getElementById("f4ClientSearchEmpty");

        if (addSearchInput && catalogGrid) {
            var cards = Array.prototype.slice.call(catalogGrid.querySelectorAll(".f4-catalog-card"));

            addSearchInput.addEventListener("input", function () {
                var needle = addSearchInput.value ? addSearchInput.value.trim().toLowerCase() : "";
                var visible = 0;

                cards.forEach(function (card) {
                    var haystack = card.getAttribute("data-search-haystack") || "";
                    var matches = !needle || haystack.indexOf(needle) !== -1;
                    card.hidden = !matches;
                    if (matches) {
                        visible++;
                    }
                });

                if (catalogCountEl) {
                    var singularSuffix = catalogCountEl.getAttribute("data-singular-suffix") || "pick shown";
                    var pluralSuffix = catalogCountEl.getAttribute("data-plural-suffix") || "picks shown";
                    catalogCountEl.textContent = visible + " " + (visible === 1 ? singularSuffix : pluralSuffix);
                }
                if (clientEmptyEl) {
                    clientEmptyEl.hidden = visible > 0;
                }
            });
        }
    });
})();
