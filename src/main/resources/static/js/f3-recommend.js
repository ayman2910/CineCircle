(function () {
    "use strict";

    var runtimeInput = document.getElementById("f3MaxRuntimeInput");
    var presetButtons = document.querySelectorAll("[data-runtime-preset]");

    if (!runtimeInput || presetButtons.length === 0) {
        return;
    }

    function syncPresetStates(currentValue) {
        var normalized = currentValue ? String(currentValue).trim() : "";
        for (var i = 0; i < presetButtons.length; i++) {
            var btn = presetButtons[i];
            var target = btn.getAttribute("data-runtime-preset") || "";
            var isMatch = normalized === target;
            btn.classList.toggle("is-active", isMatch);
            btn.setAttribute("aria-pressed", isMatch ? "true" : "false");
        }
    }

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
})();
