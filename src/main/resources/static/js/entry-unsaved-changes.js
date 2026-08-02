(function () {
    var form = document.querySelector('.entry-form');
    if (!form) return;
    var textarea = form.querySelector('textarea[name="body"]');
    if (!textarea) return;

    var initialValue = textarea.value;
    var submitting = false;
    var savedIndicator = form.querySelector('.save-confirmation');

    form.addEventListener('submit', function () {
        submitting = true;
    });

    if (savedIndicator) {
        textarea.addEventListener('input', function () {
            savedIndicator.style.display = 'none';
        });
    }

    window.addEventListener('beforeunload', function (event) {
        if (submitting || textarea.value === initialValue) {
            return;
        }
        event.preventDefault();
        event.returnValue = '';
    });
})();
