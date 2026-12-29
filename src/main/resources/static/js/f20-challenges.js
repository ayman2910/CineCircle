/* F20 Progressive Enhancement: SVG ring entry, reduced-motion celebration burst, and Admin Duplicate drawer */
(function () {
    'use strict';

    var prefersReduced = window.matchMedia && window.matchMedia('(prefers-reduced-motion: reduce)').matches;

    // 1. Animate SVG progress rings from empty circumference (263.89) to target offset
    if (!prefersReduced) {
        document.querySelectorAll('.f20-ring-fill[data-target-offset]').forEach(function (circle) {
            var target = circle.getAttribute('data-target-offset');
            circle.style.strokeDashoffset = '263.89';
            requestAnimationFrame(function () {
                requestAnimationFrame(function () {
                    circle.style.strokeDashoffset = target;
                });
            });
        });
    }

    // 2. Subtle Projector-Gold celebration particle burst on one-time unlock banner
    var banner = document.querySelector('[data-f20-celebrate="true"]');
    if (banner && !prefersReduced) {
        for (var i = 0; i < 18; i++) {
            var dot = document.createElement('span');
            dot.className = 'f20-spark-particle';
            dot.setAttribute('aria-hidden', 'true');
            dot.style.left = (8 + Math.random() * 84) + '%';
            dot.style.top = (25 + Math.random() * 55) + '%';
            dot.style.setProperty('--dx', ((Math.random() - 0.5) * 90).toFixed(1) + 'px');
            dot.style.setProperty('--dy', (-24 - Math.random() * 50).toFixed(1) + 'px');
            dot.style.animationDelay = (Math.random() * 0.35).toFixed(2) + 's';
            banner.appendChild(dot);
            setTimeout(function (el) {
                if (el && el.parentNode) el.parentNode.removeChild(el);
            }, 1800, dot);
        }
    }

    // 3. Toggle Admin / Moderator Duplicate Season drawer
    var dupBtn = document.querySelector('[data-f20-toggle-duplicate="true"]');
    var dupDrawer = document.getElementById('f20DuplicateDrawer');
    if (dupBtn && dupDrawer) {
        dupBtn.addEventListener('click', function () {
            var isHidden = dupDrawer.hasAttribute('hidden');
            if (isHidden) {
                dupDrawer.removeAttribute('hidden');
                dupDrawer.scrollIntoView({ behavior: prefersReduced ? 'auto' : 'smooth', block: 'nearest' });
            } else {
                dupDrawer.setAttribute('hidden', '');
            }
        });
    }

    // 4. Smooth scroll to Help-Me-Finish picks when ?cell= is active on Bingo detail
    if (window.location.search.indexOf('cell=') !== -1) {
        var picksSection = document.getElementById('f20HelpFinishSection');
        if (picksSection) {
            picksSection.scrollIntoView({ behavior: prefersReduced ? 'auto' : 'smooth', block: 'start' });
        }
    }
})();
