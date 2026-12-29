(function () {
    'use strict';

    var prefersReducedMotion = window.matchMedia
        && window.matchMedia('(prefers-reduced-motion: reduce)').matches;

    function initTooltips() {
        var tooltip = document.getElementById('f10Tooltip');
        if (!tooltip) {
            return;
        }
        var targets = document.querySelectorAll('[data-tooltip-title]');
        if (!targets.length) {
            return;
        }

        var titleEl = document.createElement('span');
        titleEl.className = 'f10-tooltip-title';
        var bodyEl = document.createElement('span');
        bodyEl.className = 'f10-tooltip-body';
        tooltip.appendChild(titleEl);
        tooltip.appendChild(bodyEl);

        function positionTooltip(target) {
            var rect = target.getBoundingClientRect();
            var pad = 10;
            tooltip.hidden = false;
            var tipRect = tooltip.getBoundingClientRect();

            var left = rect.left + (rect.width / 2) - (tipRect.width / 2);
            left = Math.max(pad, Math.min(left, window.innerWidth - tipRect.width - pad));

            var top = rect.top - tipRect.height - 10;
            if (top < pad) {
                top = rect.bottom + 10;
            }
            tooltip.style.left = Math.round(left) + 'px';
            tooltip.style.top = Math.round(top) + 'px';
        }

        function showTooltip(target) {
            var title = target.getAttribute('data-tooltip-title') || '';
            var body = target.getAttribute('data-tooltip-body') || '';
            if (!title && !body) {
                return;
            }
            titleEl.textContent = title;
            bodyEl.textContent = body;
            positionTooltip(target);
        }

        function hideTooltip() {
            tooltip.hidden = true;
        }

        for (var i = 0; i < targets.length; i++) {
            (function (el) {
                el.addEventListener('mouseenter', function () { showTooltip(el); });
                el.addEventListener('focus', function () { showTooltip(el); });
                el.addEventListener('mouseleave', hideTooltip);
                el.addEventListener('blur', hideTooltip);
            })(targets[i]);
        }

        document.addEventListener('keydown', function (event) {
            if (event.key === 'Escape') {
                hideTooltip();
            }
        });
    }

    function initTicketModal() {
        var toggleBtn = document.querySelector('[data-ticket-toggle]');
        var ticketPanel = document.getElementById('f10TicketModal');
        if (!toggleBtn || !ticketPanel) {
            return;
        }

        toggleBtn.addEventListener('click', function () {
            var isOpening = ticketPanel.hidden;
            ticketPanel.hidden = !isOpening;
            toggleBtn.setAttribute('aria-expanded', isOpening ? 'true' : 'false');
            if (isOpening && typeof ticketPanel.scrollIntoView === 'function') {
                ticketPanel.scrollIntoView({
                    behavior: prefersReducedMotion ? 'auto' : 'smooth',
                    block: 'nearest'
                });
            }
        });
    }

    function fallbackCopyText(text) {
        var area = document.createElement('textarea');
        area.value = text;
        area.setAttribute('readonly', '');
        area.style.position = 'fixed';
        area.style.opacity = '0';
        area.style.left = '-9999px';
        document.body.appendChild(area);
        area.select();
        var copied = false;
        try {
            copied = document.execCommand('copy');
        } catch (err) {
            copied = false;
        }
        document.body.removeChild(area);
        return copied;
    }

    function initCopyButtons() {
        var copyButtons = document.querySelectorAll('[data-copy-text]');
        if (!copyButtons.length) {
            return;
        }

        for (var i = 0; i < copyButtons.length; i++) {
            (function (btn) {
                var labelEl = btn.querySelector('[data-copy-label]') || btn;
                var defaultLabel = labelEl.textContent;
                var resetTimer = null;

                function showFeedback(text) {
                    labelEl.textContent = text;
                    if (resetTimer) {
                        window.clearTimeout(resetTimer);
                    }
                    resetTimer = window.setTimeout(function () {
                        labelEl.textContent = defaultLabel;
                    }, 2000);
                }

                btn.addEventListener('click', function () {
                    var payload = btn.getAttribute('data-copy-text') || '';
                    if (!payload) {
                        return;
                    }
                    if (navigator.clipboard && typeof navigator.clipboard.writeText === 'function') {
                        navigator.clipboard.writeText(payload)
                            .then(function () { showFeedback('Copied to Clipboard'); })
                            .catch(function () {
                                showFeedback(fallbackCopyText(payload) ? 'Copied to Clipboard' : 'Copy Failed');
                            });
                    } else {
                        showFeedback(fallbackCopyText(payload) ? 'Copied to Clipboard' : 'Copy Failed');
                    }
                });
            })(copyButtons[i]);
        }
    }

    document.addEventListener('DOMContentLoaded', function () {
        initTooltips();
        initTicketModal();
        initCopyButtons();
    });
})();
