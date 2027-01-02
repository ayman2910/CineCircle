(function () {
    "use strict";

    var SEARCH_DEBOUNCE_MS = 400;
    var form = document.getElementById("f1FilterForm");
    var searchInput = document.getElementById("f1SearchInput");
    var runtimeSelect = document.getElementById("f1RuntimeSelect");
    var typeRadios = form ? form.querySelectorAll('input[name="type"]') : [];
    var clearLinks = document.querySelectorAll("[data-f1-clear]");
    var debounceTimer = null;

    function resetPageParameter() {
        if (!form) {
            return;
        }
        var pageInput = form.querySelector('input[name="page"]');
        if (pageInput) {
            pageInput.value = "0";
        }
    }

    function submitFilterForm() {
        if (!form) {
            return;
        }
        resetPageParameter();
        if (typeof form.requestSubmit === "function") {
            form.requestSubmit();
        } else {
            form.submit();
        }
    }

    function syncSegmentedActiveState() {
        if (!form) {
            return;
        }
        var labels = form.querySelectorAll(".f1-seg-option");
        labels.forEach(function (label) {
            var input = label.querySelector('input[name="type"]');
            if (input && input.checked) {
                label.classList.add("is-active");
            } else {
                label.classList.remove("is-active");
            }
        });
    }

    if (runtimeSelect) {
        runtimeSelect.addEventListener("change", function () {
            if (debounceTimer) {
                clearTimeout(debounceTimer);
            }
            submitFilterForm();
        });
    }

    typeRadios.forEach(function (radio) {
        radio.addEventListener("change", function () {
            if (debounceTimer) {
                clearTimeout(debounceTimer);
            }
            syncSegmentedActiveState();
            submitFilterForm();
        });
    });

    if (searchInput && form) {
        var lastSubmittedQuery = searchInput.value;

        searchInput.addEventListener("input", function () {
            if (debounceTimer) {
                clearTimeout(debounceTimer);
            }
            var currentValue = searchInput.value;
            if (currentValue === lastSubmittedQuery) {
                return;
            }
            debounceTimer = setTimeout(function () {
                lastSubmittedQuery = searchInput.value;
                submitFilterForm();
            }, SEARCH_DEBOUNCE_MS);
        });

        form.addEventListener("submit", function () {
            if (debounceTimer) {
                clearTimeout(debounceTimer);
                debounceTimer = null;
            }
            lastSubmittedQuery = searchInput.value;
            resetPageParameter();
        });
    }

    clearLinks.forEach(function (link) {
        link.addEventListener("click", function (event) {
            if (debounceTimer) {
                clearTimeout(debounceTimer);
                debounceTimer = null;
            }
            if (form) {
                if (searchInput) {
                    searchInput.value = "";
                }
                if (runtimeSelect) {
                    runtimeSelect.value = "";
                }
                var vibeInput = form.querySelector('input[name="vibe"]');
                if (vibeInput) {
                    vibeInput.value = "";
                }
                var allRadio = form.querySelector('input[name="type"][value="ALL"]');
                if (allRadio) {
                    allRadio.checked = true;
                }
                syncSegmentedActiveState();
                resetPageParameter();
            }
            var targetHref = link.getAttribute("href");
            if (targetHref) {
                event.preventDefault();
                window.location.href = targetHref;
            }
        });
    });

    function showPosterFallback(img) {
        img.classList.add("is-hidden");
        var frame = img.closest(".f1-poster-frame");
        if (!frame) {
            return;
        }
        var fallback = frame.querySelector(".f1-poster-fallback");
        if (fallback) {
            fallback.classList.remove("is-hidden");
        }
    }

    var posterImages = document.querySelectorAll(".f1-poster-img");
    posterImages.forEach(function (img) {
        img.addEventListener("error", function () {
            showPosterFallback(img);
        });
        if (img.complete && img.naturalWidth === 0) {
            showPosterFallback(img);
        }
    });
})();
