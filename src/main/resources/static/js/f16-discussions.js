(() => {
    const select = document.getElementById('f16-checkpoint-select');
    const textarea = document.getElementById('f16-comment-textarea');
    const replyBanner = document.getElementById('f16-reply-indicator');
    const replyLabel = document.getElementById('f16-reply-label');
    const replyClearBtn = document.getElementById('f16-reply-clear');
    const endingConfirmWrap = document.getElementById('f16-ending-confirm-wrap');
    const endingConfirmInput = document.getElementById('f16-ending-confirm-input');

    const syncMovieEndingConfirmVisibility = () => {
        if (!select || !endingConfirmWrap) {
            return;
        }
        const isEnding = select.value === 'ENDING';
        endingConfirmWrap.hidden = !isEnding;
        if (endingConfirmInput) {
            endingConfirmInput.required = isEnding;
        }
    };

    if (select) {
        syncMovieEndingConfirmVisibility();
        select.addEventListener('change', syncMovieEndingConfirmVisibility);
    }

    // 1-Click @Reply in the exact same checkpoint room
    document.querySelectorAll('.f16-reply-btn').forEach((btn) => {
        btn.addEventListener('click', () => {
            const author = btn.getAttribute('data-f16-reply-author') || '';
            const roomKey = btn.getAttribute('data-f16-reply-room') || '';
            const roomText = btn.getAttribute('data-f16-reply-label') || roomKey;

            if (select && roomKey) {
                const matchingOption = Array.from(select.options).find((opt) => opt.value === roomKey);
                if (matchingOption) {
                    select.value = roomKey;
                    syncMovieEndingConfirmVisibility();
                }
            }

            if (textarea && author) {
                const mention = `@${author} `;
                if (!textarea.value.startsWith(mention)) {
                    textarea.value = mention + textarea.value;
                }
                textarea.focus();
                textarea.setSelectionRange(textarea.value.length, textarea.value.length);
            }

            if (replyBanner && replyLabel) {
                replyLabel.textContent = `Replying to @${author} in ${roomText}`;
                replyBanner.hidden = false;
            }
        });
    });

    if (replyClearBtn && replyBanner) {
        replyClearBtn.addEventListener('click', () => {
            replyBanner.hidden = true;
        });
    }

    // Inline Edit / Fix Tag toggle without requiring full page reload
    document.querySelectorAll('[data-f16-toggle-edit]').forEach((link) => {
        link.addEventListener('click', (e) => {
            const card = link.closest('.f16-post-card');
            if (!card) {
                return;
            }
            const form = card.querySelector('.f16-edit-form');
            const bodyText = card.querySelector('.f16-post-content');
            if (!form) {
                return;
            }
            e.preventDefault();
            const opening = form.hasAttribute('hidden');
            if (opening) {
                form.removeAttribute('hidden');
                if (bodyText) {
                    bodyText.hidden = true;
                }
            } else {
                form.setAttribute('hidden', 'hidden');
                if (bodyText) {
                    bodyText.hidden = false;
                }
            }
        });
    });

    document.querySelectorAll('[data-f16-cancel-edit]').forEach((link) => {
        link.addEventListener('click', (e) => {
            const card = link.closest('.f16-post-card');
            const form = card ? card.querySelector('.f16-edit-form') : null;
            const bodyText = card ? card.querySelector('.f16-post-content') : null;
            if (form && bodyText) {
                e.preventDefault();
                form.setAttribute('hidden', 'hidden');
                bodyText.hidden = false;
            }
        });
    });

    // Two-step deliberate "Peek Anyway" warning click
    document.querySelectorAll('[data-f16-peek-trigger]').forEach((btn) => {
        btn.addEventListener('click', (e) => {
            if (btn.getAttribute('data-armed') === 'true') {
                return;
            }
            e.preventDefault();
            btn.setAttribute('data-armed', 'true');
            btn.classList.add('is-armed');
            btn.textContent = 'Confirm: Reveal Spoiler?';
            window.setTimeout(() => {
                if (document.body.contains(btn)) {
                    btn.removeAttribute('data-armed');
                    btn.classList.remove('is-armed');
                    btn.textContent = 'Peek Anyway';
                }
            }, 4500);
        });
    });

    // Delete confirmation guard
    document.querySelectorAll('form[data-f16-confirm]').forEach((form) => {
        form.addEventListener('submit', (e) => {
            const msg = form.getAttribute('data-f16-confirm') || 'Are you sure?';
            if (!window.confirm(msg)) {
                e.preventDefault();
            }
        });
    });
})();
