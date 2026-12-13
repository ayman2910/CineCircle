(() => {
    // Keep at most one inline Report Spoiler disclosure open at a time
    const disclosures = document.querySelectorAll('details.f17-report-inline');
    disclosures.forEach((el) => {
        el.addEventListener('toggle', () => {
            if (!el.open) return;
            disclosures.forEach((other) => {
                if (other !== el && other.open) other.open = false;
            });
        });
    });

    // Cancel buttons & ESC close open inline report bars cleanly
    document.querySelectorAll('[data-f17-close-report]').forEach((btn) => {
        btn.addEventListener('click', () => {
            const parent = btn.closest('details.f17-report-inline');
            if (parent) parent.open = false;
        });
    });

    document.addEventListener('keydown', (e) => {
        if (e.key === 'Escape') {
            disclosures.forEach((el) => {
                if (el.open) el.open = false;
            });
        }
    });

    // Guard destructive -20 moderator remove/redact actions
    document.querySelectorAll('form[data-f17-confirm]').forEach((form) => {
        form.addEventListener('submit', (e) => {
            const msg = form.getAttribute('data-f17-confirm');
            if (msg && !window.confirm(msg)) {
                e.preventDefault();
            }
        });
    });
})();
