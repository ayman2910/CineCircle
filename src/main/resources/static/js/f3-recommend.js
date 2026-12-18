(function () {
    "use strict";

    var quizForm = document.getElementById("f3QuizForm");
    if (quizForm) {
        var panes = quizForm.querySelectorAll("[data-step-pane]");
        var tabs = document.querySelectorAll("[data-step-target]");
        var currentStep = 1;

        var showStep = function (stepNum) {
            currentStep = stepNum;
            for (var i = 0; i < panes.length; i++) {
                var num = parseInt(panes[i].getAttribute("data-step-pane"), 10);
                if (num === stepNum) {
                    panes[i].removeAttribute("hidden");
                } else {
                    panes[i].setAttribute("hidden", "");
                }
            }
            for (var j = 0; j < tabs.length; j++) {
                var tabNum = parseInt(tabs[j].getAttribute("data-step-target"), 10);
                tabs[j].classList.toggle("is-active", tabNum === stepNum);
                tabs[j].classList.toggle("is-done", tabNum < stepNum);
                if (tabNum === stepNum) {
                    tabs[j].setAttribute("aria-current", "step");
                } else {
                    tabs[j].removeAttribute("aria-current");
                }
            }
        };

        for (var t = 0; t < tabs.length; t++) {
            tabs[t].addEventListener("click", function () {
                showStep(parseInt(this.getAttribute("data-step-target"), 10));
            });
        }

        var nextBtns = quizForm.querySelectorAll("[data-step-next]");
        for (var n = 0; n < nextBtns.length; n++) {
            nextBtns[n].addEventListener("click", function () {
                showStep(parseInt(this.getAttribute("data-step-next"), 10));
            });
        }

        var prevBtns = quizForm.querySelectorAll("[data-step-prev]");
        for (var p = 0; p < prevBtns.length; p++) {
            prevBtns[p].addEventListener("click", function () {
                showStep(parseInt(this.getAttribute("data-step-prev"), 10));
            });
        }

        // Combinable moods (max 3) + genres (max 3) live readout
        var moodBoxes = quizForm.querySelectorAll('input[name="moods"]');
        var genreBoxes = quizForm.querySelectorAll('input[name="genres"]');
        var readout = document.getElementById("f3SelectionReadout");
        var capHint = document.getElementById("f3CapHint");

        var updateSelectionReadout = function () {
            if (!readout) return;
            var picked = [];
            for (var i = 0; i < moodBoxes.length; i++) {
                if (moodBoxes[i].checked) {
                    picked.push(moodBoxes[i].getAttribute("data-label") || moodBoxes[i].value);
                }
            }
            for (var j = 0; j < genreBoxes.length; j++) {
                if (genreBoxes[j].checked) {
                    picked.push(genreBoxes[j].getAttribute("data-label") || genreBoxes[j].value);
                }
            }
            readout.textContent = picked.length > 0 ? picked.join(" + ") : "Open Vibe (anything goes)";
        };

        var enforceCap = function (boxes, maxCount, label) {
            for (var i = 0; i < boxes.length; i++) {
                boxes[i].addEventListener("change", function () {
                    var count = 0;
                    for (var k = 0; k < boxes.length; k++) {
                        if (boxes[k].checked) count++;
                    }
                    if (count > maxCount) {
                        this.checked = false;
                        if (capHint) capHint.textContent = "Up to " + maxCount + " " + label + " at a time.";
                    } else if (capHint) {
                        capHint.textContent = "";
                    }
                    updateSelectionReadout();
                });
            }
        };

        enforceCap(moodBoxes, 3, "vibes");
        enforceCap(genreBoxes, 3, "genres");
        updateSelectionReadout();

        // Adaptive custom runtime unit label for Movie vs Series commitments
        var commitmentRadios = quizForm.querySelectorAll('input[name="commitment"]');
        var unitLabel = document.getElementById("f3RuntimeUnitLabel");
        var syncRuntimeUnit = function () {
            if (!unitLabel) return;
            var selected = "";
            for (var i = 0; i < commitmentRadios.length; i++) {
                if (commitmentRadios[i].checked) {
                    selected = commitmentRadios[i].value;
                    break;
                }
            }
            unitLabel.textContent = (selected === "FINISHED_SERIES" || selected === "ANY_SERIES")
                    ? "min / ep"
                    : "min";
        };
        for (var c = 0; c < commitmentRadios.length; c++) {
            commitmentRadios[c].addEventListener("change", syncRuntimeUnit);
        }
        syncRuntimeUnit();
    }

    // Auto-submit quick tweaks on results page
    var tweaksForm = document.getElementById("f3TweaksForm");
    if (tweaksForm) {
        var autoInputs = tweaksForm.querySelectorAll("[data-auto-submit]");
        for (var a = 0; a < autoInputs.length; a++) {
            autoInputs[a].addEventListener("change", function () {
                tweaksForm.submit();
            });
        }
    }
})();
