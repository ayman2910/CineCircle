(function () {
    "use strict";

    document.addEventListener("DOMContentLoaded", function () {
        const sliders = document.querySelectorAll(".f6-slider");
        const liveScoreEl = document.getElementById("f6LiveScoreValue");

        function updateSliderVisual(slider) {
            const min = parseFloat(slider.min || "1");
            const max = parseFloat(slider.max || "10");
            const val = parseFloat(slider.value || "7");
            const pct = max > min ? ((val - min) / (max - min)) * 100 : 0;
            slider.style.setProperty("--f6-slider-pct", pct.toFixed(1) + "%");

            const outputId = slider.getAttribute("data-output");
            if (outputId) {
                const outputEl = document.getElementById(outputId);
                if (outputEl) {
                    outputEl.textContent = Math.round(val) + " / 10";
                }
            }
        }

        function recalculateWeightedScore() {
            if (!sliders.length || !liveScoreEl) {
                return;
            }
            let total = 0;
            sliders.forEach(function (slider) {
                const val = parseFloat(slider.value || "0");
                const weight = parseFloat(slider.getAttribute("data-weight") || "0");
                total += val * weight;
            });
            const rounded = Math.round(total * 100) / 100;
            liveScoreEl.textContent = rounded.toFixed(2);
        }

        if (sliders.length > 0) {
            sliders.forEach(function (slider) {
                updateSliderVisual(slider);
                slider.addEventListener("input", function () {
                    updateSliderVisual(slider);
                    recalculateWeightedScore();
                });
            });
            recalculateWeightedScore();
        }

        const rewatchCheckbox = document.getElementById("f6LogAsRewatch");
        const submitBtn = document.getElementById("f6SubmitBtn");
        const modeHint = document.getElementById("f6ModeHint");

        function syncRewatchMode() {
            if (!rewatchCheckbox || !submitBtn) {
                return;
            }
            if (rewatchCheckbox.checked) {
                submitBtn.textContent = "Log Rewatch Review";
                if (modeHint) {
                    modeHint.textContent = "A new rewatch entry will be added while keeping your earlier review intact.";
                }
            } else {
                submitBtn.textContent = "Update Review";
                if (modeHint) {
                    modeHint.textContent = "Updating overwrites your selected review; check above to preserve it and log a fresh rewatch.";
                }
            }
        }

        if (rewatchCheckbox) {
            syncRewatchMode();
            rewatchCheckbox.addEventListener("change", syncRewatchMode);
        }

        const reviewTextarea = document.getElementById("f6ReviewText");
        const charCountEl = document.getElementById("f6CharCount");
        const maxChars = 2000;

        function updateCharCounter() {
            if (!reviewTextarea || !charCountEl) {
                return;
            }
            const len = reviewTextarea.value.length;
            charCountEl.textContent = len + " / " + maxChars;
            charCountEl.classList.toggle("is-near-limit", len >= 1800);
        }

        if (reviewTextarea && charCountEl) {
            updateCharCounter();
            reviewTextarea.addEventListener("input", updateCharCounter);
        }

        document.addEventListener("submit", function (event) {
            const form = event.target;
            if (!(form instanceof HTMLFormElement)) {
                return;
            }
            const submitterConfirm = event.submitter
                ? event.submitter.getAttribute("data-confirm")
                : null;
            const formConfirm = form.getAttribute("data-confirm");
            const confirmMessage = submitterConfirm || formConfirm;

            if (confirmMessage && !window.confirm(confirmMessage)) {
                event.preventDefault();
            }
        });
    });
})();
