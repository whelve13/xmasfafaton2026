initDropdown(document.getElementById('langSelect'));
initBrandHomeLinks();
handleInputs();

function initBrandHomeLinks() {
    const allowedOrigins = [
        'http://localhost:4200',
        'http://localhost:4201',
        'https://cluster.iustinr3.workers.dev'
    ];
    const recovery = document.getElementById('resume-registration');
    if (recovery) {
        const fallback = window.location.hostname === 'localhost' ? allowedOrigins[0] : allowedOrigins[2];
        recovery.href = fallback + '/confirmare-otp';
        recovery.hidden = false;
    }
    try {
        const redirectUri = new URLSearchParams(window.location.search).get('redirect_uri');
        if (!redirectUri) return;
        const origin = new URL(redirectUri).origin;
        if (!allowedOrigins.includes(origin)) return;
        if (recovery) recovery.href = origin + '/confirmare-otp';
        const homeUrl = origin + '/guest';
        document.querySelectorAll('.vol-header-brand, .vol-footer-brand').forEach((el) => {
            el.setAttribute('href', homeUrl);
        });
    } catch {
        // Keep the server-rendered fallback href
    }
}

function initDropdown(dropdown) {
    // Skip bellow if no language dropdown present
    if (!dropdown) return
    const modal = document.createElement('div');
    modal.classList.add('vol-dropdown-modal');
    // close dropdown with click on modal and remove this
    modal.onclick = () => {
        dropdown.classList.remove('vol-dropdown-active');
        dropdown.removeChild(modal);
    };

    // handle toggle dropdown
    dropdown.querySelector('.vol-dropdown-value').onclick = () => {
        dropdown.classList.toggle('vol-dropdown-active');
        dropdown[dropdown.classList.contains('vol-dropdown-active') ? 'append' : 'removeChild'](modal);
    }
}

function handleInputs() {
    const removeServerErrors = (e) => {
        const parent = e.target.parentElement.parentElement.parentElement;

        parent.classList.remove('vol-field-with-error');
        e.target.removeEventListener('input', removeServerErrors);

        // remove server error texts
        parent.querySelectorAll('.vol-field-error').forEach((err) => {
            if (!err.classList.contains('vol-local-error')) parent.querySelector('.vol-field-errors').removeChild(err);
        });
    };

    document.querySelectorAll('input').forEach((inp) => {
        // disable browser tooltips on invalid inputs
        inp.addEventListener('invalid', (event) => event.preventDefault());

        // handle server errors and remove on update
        inp.addEventListener('input', removeServerErrors);
    });
}
function togglePasswordVisibility(button, inputId) {
    const input = document.getElementById(inputId);
    if (!input) return;

    const show = input.type === "password";
    input.type = show ? "text" : "password";
    button.setAttribute("aria-pressed", String(show));
    button.setAttribute("aria-label", show ? button.dataset.labelHide : button.dataset.labelShow);
    input.focus();
}

window.togglePasswordVisibility = togglePasswordVisibility;

