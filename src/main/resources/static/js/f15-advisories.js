(function () {
    "use strict";

    var form = document.getElementById("f15BallotForm");
    if (!form) {
        return;
    }

    var preview = document.getElementById("f15PreviewBanner");
    var hint = document.getElementById("f15ConsistencyHint");

    var baseSafe = parseInt(form.getAttribute("data-safe-votes") || "0", 10);
    var baseTotal = parseInt(form.getAttribute("data-total-votes") || "0", 10);
    var prevChoice = (form.getAttribute("data-user-prev-fs") || "CLEAR").toUpperCase();
    var baselineSafe = (form.getAttribute("data-baseline-safe") || "false").toLowerCase() === "true";
    var officialCert = (form.getAttribute("data-cert") || "").trim();

    function selectedValue(name) {
        var checked = form.querySelector('input[name="' + name + '"]:checked');
        return checked ? checked.value.toUpperCase() : "CLEAR";
    }

    function updateLivePreview() {
        var fsChoice = selectedValue("familySafeChoice");
        var awkwardChoice = selectedValue("awkwardChoice");
        var violenceChoice = selectedValue("violenceChoice");

        if (hint) {
            hint.hidden = !(fsChoice === "SAFE" && (awkwardChoice === "WARN" || violenceChoice === "WARN"));
        }

        if (!preview) {
            return;
        }

        if (fsChoice === prevChoice) {
            preview.hidden = true;
            return;
        }

        var nextSafe = baseSafe;
        var nextTotal = baseTotal;

        if (prevChoice === "SAFE") {
            nextSafe -= 1;
            nextTotal -= 1;
        } else if (prevChoice === "WARN") {
            nextTotal -= 1;
        }

        if (fsChoice === "SAFE") {
            nextSafe += 1;
            nextTotal += 1;
        } else if (fsChoice === "WARN") {
            nextTotal += 1;
        }

        nextSafe = Math.max(0, nextSafe);
        nextTotal = Math.max(0, nextTotal);

        preview.hidden = false;
        if (nextTotal === 0) {
            preview.classList.remove("is-unlocked");
            if (baselineSafe) {
                preview.textContent = "Preview: clearing your vote leaves 0 community votes — title will fall back to its "
                        + (officialCert ? officialCert + " certification" : "Family-genre") + " baseline.";
            } else {
                preview.textContent = "Preview: clearing your vote leaves 0 Family-Safe votes — Family-Safe badge will reset to unverified.";
            }
            return;
        }

        var pct = Math.round((nextSafe * 100) / nextTotal);
        var unlocked = nextSafe * 4 > nextTotal * 3;
        preview.classList.toggle("is-unlocked", unlocked);
        if (unlocked) {
            preview.textContent = "Preview: saving will bring Family-Safe consensus to " + pct + "% (" + nextSafe + "/" + nextTotal + ") — Family-Safe badge active across CineCircle.";
        } else {
            preview.textContent = "Preview: saving will bring Family-Safe consensus to " + pct + "% (" + nextSafe + "/" + nextTotal + ") — needs strictly >75% for Family-Safe.";
        }
    }

    form.addEventListener("change", updateLivePreview);
})();
