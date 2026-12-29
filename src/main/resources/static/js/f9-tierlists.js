(function () {
    'use strict';

    function replaceWithPlaceholder(img) {
        if (!img || !img.parentNode || img.dataset.f9FallbackApplied === 'true') {
            return;
        }
        img.dataset.f9FallbackApplied = 'true';

        var placeholder = document.createElement('div');
        placeholder.className = 'f9-poster-placeholder';
        if (img.dataset.f9Size === 'sm') {
            placeholder.classList.add('f9-poster-placeholder-sm');
        } else if (img.dataset.f9Size === 'tile') {
            placeholder.classList.add('f9-poster-placeholder-tile');
        }
        placeholder.setAttribute('aria-hidden', 'true');

        var titleText = (img.getAttribute('alt') || '').trim();
        var initials = titleText.length >= 2
            ? titleText.substring(0, 2).toUpperCase()
            : (titleText.length === 1 ? titleText.toUpperCase() : 'CC');

        var initialsEl = document.createElement('span');
        initialsEl.className = 'f9-placeholder-initials';
        initialsEl.textContent = initials;
        placeholder.appendChild(initialsEl);

        if (img.dataset.f9Size === 'tile' && titleText) {
            var titleEl = document.createElement('span');
            titleEl.className = 'f9-placeholder-title';
            titleEl.textContent = titleText;
            placeholder.appendChild(titleEl);
        }

        img.parentNode.replaceChild(placeholder, img);
    }

    function init() {
        var confirmForms = document.querySelectorAll('form[data-confirm]');
        confirmForms.forEach(function (form) {
            form.addEventListener('submit', function (event) {
                var message = form.getAttribute('data-confirm');
                if (message && !window.confirm(message)) {
                    event.preventDefault();
                }
            });
        });

        var autoSelects = document.querySelectorAll('select[data-autosubmit]');
        autoSelects.forEach(function (select) {
            select.addEventListener('change', function () {
                var form = select.closest('form');
                if (!form) {
                    return;
                }
                if (typeof form.requestSubmit === 'function') {
                    form.requestSubmit();
                } else {
                    form.submit();
                }
            });
        });

        var posters = document.querySelectorAll('img.f9-poster');
        posters.forEach(function (img) {
            img.addEventListener('error', function () {
                replaceWithPlaceholder(img);
            });
            if (img.complete && img.naturalWidth === 0) {
                replaceWithPlaceholder(img);
            }
        });
    }

    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', init);
    } else {
        init();
    }
})();
