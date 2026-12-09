(function () {
    "use strict";

    var runtimeInput = document.getElementById("f3MaxRuntimeInput");
    var presetButtons = document.querySelectorAll("[data-runtime-preset]");

    if (runtimeInput && presetButtons.length > 0) {
        var syncPresetStates = function (currentValue) {
            var normalized = currentValue ? String(currentValue).trim() : "";
            for (var i = 0; i < presetButtons.length; i++) {
                var btn = presetButtons[i];
                var target = btn.getAttribute("data-runtime-preset") || "";
                var isMatch = normalized === target;
                btn.classList.toggle("is-active", isMatch);
                btn.setAttribute("aria-pressed", isMatch ? "true" : "false");
            }
        };

        for (var i = 0; i < presetButtons.length; i++) {
            presetButtons[i].addEventListener("click", function () {
                var presetVal = this.getAttribute("data-runtime-preset") || "";
                runtimeInput.value = presetVal;
                syncPresetStates(presetVal);
            });
        }

        runtimeInput.addEventListener("input", function () {
            syncPresetStates(runtimeInput.value);
        });
    }

    var moodToggleBtn = document.getElementById("f3MoodToggleBtn");
    var moodOverflow = document.getElementById("f3MoodOverflow");

    if (moodToggleBtn && moodOverflow) {
        var moodToggleLabel = moodToggleBtn.querySelector(".f3-mood-toggle-label");
        moodToggleBtn.addEventListener("click", function () {
            var willExpand = moodOverflow.hasAttribute("hidden");
            if (willExpand) {
                moodOverflow.removeAttribute("hidden");
            } else {
                moodOverflow.setAttribute("hidden", "");
            }
            moodToggleBtn.classList.toggle("is-open", willExpand);
            moodToggleBtn.setAttribute("aria-expanded", willExpand ? "true" : "false");
            if (moodToggleLabel) {
                var nextText = willExpand
                        ? moodToggleBtn.getAttribute("data-collapse-label")
                        : moodToggleBtn.getAttribute("data-expand-label");
                if (nextText) {
                    moodToggleLabel.textContent = nextText;
                }
            }
        });
    }
})();
