/* txgent UI — vanilla JS, talks to Kotlin via window.TxAgent */

var status = {};
var messages = [];
var msgSeq = 0;
var editingId = null;
var busy = false;
var profiles = [];
var profilesLoaded = false;

function $(id) { return document.getElementById(id); }

function parseJson(raw, fallback) {
    try { return JSON.parse(raw); } catch (e) { return fallback; }
}

function esc(value) {
    return String(value == null ? '' : value)
        .replace(/&/g, '&amp;').replace(/</g, '&lt;')
        .replace(/>/g, '&gt;').replace(/"/g, '&quot;');
}

function call(name) {
    var args = Array.prototype.slice.call(arguments, 1);
    try {
        if (!window.TxAgent) { toast('Native bridge নেই'); return null; }
        return window.TxAgent[name].apply(window.TxAgent, args);
    } catch (e) {
        toast('Bridge error: ' + e.message);
        return null;
    }
}

function toast(msg) {
    var el = $('toast');
    if (!el) return;
    el.textContent = String(msg);
    el.classList.add('show');
    clearTimeout(toast._t);
    toast._t = setTimeout(function () { el.classList.remove('show'); }, 2400);
}

/* ---------- Theme ---------- */

function applyTheme(dark) {
    document.body.classList.toggle('dark', dark);
    var icon = $('themeIcon');
    if (icon) icon.setAttribute('href', dark ? '#i-sun' : '#i-moon');
    var drawerIcon = $('themeIconDrawer');
    if (drawerIcon) drawerIcon.setAttribute('href', dark ? '#i-sun' : '#i-moon');
}

function toggleTheme() {
    var dark = !document.body.classList.contains('dark');
    applyTheme(dark);
    try { localStorage.setItem('txgent.theme', dark ? 'dark' : 'light'); } catch (e) {}
}

/* ---------- Drawer + pages ---------- */

var PAGE_TITLES = {
    chat: 'Chat',
    api: 'API',
    daily: 'Daily task',
    alarms: 'Alarms',
    notes: 'Notes',
    perms: 'Permissions'
};

function openDrawer() {
    var d = $('drawer');
    var b = $('backdrop');
    if (d) d.classList.add('open');
    if (b) b.classList.add('open');
}

function closeDrawer() {
    var d = $('drawer');
    var b = $('backdrop');
    if (d) d.classList.remove('open');
    if (b) b.classList.remove('open');
}

function showPage(name) {
    if (!PAGE_TITLES[name]) name = 'chat';
    var pages = document.querySelectorAll('.page');
    for (var i = 0; i < pages.length; i++) {
        pages[i].classList.toggle('active', pages[i].id === 'page-' + name);
    }
    var navs = document.querySelectorAll('.nav-item[data-page]');
    for (var j = 0; j < navs.length; j++) {
        navs[j].classList.toggle('active', navs[j].getAttribute('data-page') === name);
    }
    var title = $('pageTitle');
    if (title) title.textContent = PAGE_TITLES[name];
    closeDrawer();
    if (name === 'notes') renderNotes(call('getNotes') || '[]');
    if (name === 'alarms') renderAlarms(call('getAlarms') || '[]');
    try { window.scrollTo(0, 0); } catch (e) {}
}

/* ---------- Permissions ---------- */

function renderPerm(dotId, textId, ok, yes, no) {
    var dot = $(dotId);
    var text = $(textId);
    if (!dot || !text) return;
    dot.className = 'perm-dot ' + (ok ? 'ok' : 'no');
    dot.innerHTML = '<svg class="ico"><use href="#' + (ok ? 'i-check' : 'i-x') + '"></use></svg>';
    text.textContent = ok ? yes : no;
    text.className = ok ? 'ok' : 'no';
}

function renderPagePerm(id, ok) {
    var el = $(id);
    if (!el) return;
    el.textContent = ok ? 'Granted' : 'Not granted';
    el.className = ok ? 'ok' : 'no';
}

function renderStatus(incoming) {
    status = Object.assign({}, status, incoming || {});

    renderPerm('permAccessDot', 'permAccess', !!status.accessibility, 'Granted', 'Not granted');
    renderPerm('permOverlayDot', 'permOverlay', !!status.overlay, 'Granted', 'Not granted');
    renderPerm('permNotifDot', 'permNotif', !!status.notifications, 'Granted', 'Not granted');

    renderPagePerm('permPageAccess', !!status.accessibility);
    renderPagePerm('permPageOverlay', !!status.overlay);
    renderPagePerm('permPageNotif', !!status.notifications);

    var mode = status.mode === 'custom' ? 'custom' : 'gemini';
    applyMode(mode);

    var active = status.activeKey || 1;
    $('modelLabel').textContent = mode === 'custom'
        ? 'custom endpoint · active #' + active
        : 'model: ' + (status.model || '—') + ' · active key #' + active;

    var count = status.keys || 0;
    $('apiCount').textContent = mode === 'custom'
        ? (profiles.length || 0) + ' profiles'
        : count + ' / 6 keys';

    if (status.dailyHour != null) $('dHour').value = status.dailyHour;
    if (status.dailyMinute != null) $('dMinute').value = status.dailyMinute;
    if (status.dailyPrompt && !$('dPrompt').value) $('dPrompt').value = status.dailyPrompt;

    if (!profilesLoaded && status.profiles) {
        profiles = parseJson(status.profiles, []);
        if (!profiles.length) profiles = [blankProfile()];
        profilesLoaded = true;
        renderProfiles();
    }
}

function refresh() {
    var raw = call('getStatus');
    if (raw != null) renderStatus(parseJson(raw, {}));
}
window.txRefresh = refresh;

function applyMode(mode) {
    var g = $('modeGemini');
    var c = $('modeCustom');
    if (!g || !c) return;
    g.classList.toggle('active', mode === 'gemini');
    c.classList.toggle('active', mode === 'custom');
    $('geminiPane').classList.toggle('hidden', mode !== 'gemini');
    $('customPane').classList.toggle('hidden', mode !== 'custom');
}

function setMode(mode) {
    call('setMode', mode);
    applyMode(mode);
    refresh();
}

/* ---------- Messages ---------- */

function renderMessages() {
    var box = $('messages');
    if (!box) return;
    box.innerHTML = '';
    messages.forEach(function (m) {
        var row = document.createElement('div');
        row.className = 'msg-row ' + (m.role === 'user' ? 'right' : 'left');

        var bubble = document.createElement('div');
        bubble.className = 'bubble ' + (m.role === 'user' ? 'user' : 'bot');

        var text = document.createElement('div');
        text.className = 'bubble-text';
        text.textContent = m.text;
        bubble.appendChild(text);

        if (m.logs && m.logs.length) {
            var logs = document.createElement('div');
            logs.className = 'logs';
            logs.textContent = m.logs.join('\n');
            bubble.appendChild(logs);
        }

        var actions = document.createElement('div');
        actions.className = 'actions';
        if (m.role === 'user') {
            actions.appendChild(actionButton('Copy', 'i-copy', function () { copyText(m.text); }));
            actions.appendChild(actionButton('Edit', 'i-edit', function () { startEdit(m.id); }));
        } else {
            actions.appendChild(actionButton('Retry', 'i-retry', function () { retry(m.id); }));
        }
        bubble.appendChild(actions);

        row.appendChild(bubble);
        box.appendChild(row);
    });
    box.scrollTop = box.scrollHeight;
}

function actionButton(title, icon, handler) {
    var b = document.createElement('button');
    b.className = 'msg-btn';
    b.title = title;
    b.innerHTML = '<svg class="ico"><use href="#' + icon + '"></use></svg>';
    b.onclick = handler;
    return b;
}

function addMessage(role, text, logs) {
    var m = { id: ++msgSeq, role: role, text: text, logs: logs || [] };
    messages.push(m);
    renderMessages();
    return m;
}

function setBusy(value) {
    busy = !!value;
    var btn = $('sendBtn');
    if (btn) btn.disabled = busy;
}

function autosize() {
    var t = $('prompt');
    if (!t) return;
    t.style.height = 'auto';
    t.style.height = Math.min(t.scrollHeight, 150) + 'px';
}

function send() {
    var input = $('prompt');
    if (!input) return;
    var text = input.value.replace(/\s+$/, '');
    if (!text || busy) return;

    if (editingId != null) {
        var current = null;
        for (var i = 0; i < messages.length; i++) {
            if (messages[i].id === editingId) { current = messages[i]; break; }
        }
        if (current) {
            current.text = text;
            var idx = messages.indexOf(current);
            while (idx + 1 < messages.length && messages[idx + 1].role === 'bot') {
                messages.splice(idx + 1, 1);
            }
        }
        editingId = null;
        var sendBtn = $('sendBtn');
        if (sendBtn) sendBtn.title = 'Send';
    } else {
        addMessage('user', text);
    }

    input.value = '';
    autosize();
    renderMessages();
    setBusy(true);
    call('runTask', text);
}

function startEdit(id) {
    for (var i = 0; i < messages.length; i++) {
        if (messages[i].id === id && messages[i].role === 'user') {
            editingId = id;
            var input = $('prompt');
            input.value = messages[i].text;
            input.focus();
            autosize();
            toast('এডিট করুন, তারপর Send চাপুন');
            return;
        }
    }
}

function retry(id) {
    var index = -1;
    for (var i = 0; i < messages.length; i++) {
        if (messages[i].id === id) { index = i; break; }
    }
    if (index < 0) return;
    var userText = null;
    for (var j = index - 1; j >= 0; j--) {
        if (messages[j].role === 'user') { userText = messages[j].text; break; }
    }
    if (!userText) { toast('আগের prompt পাওয়া যায়নি'); return; }
    messages.splice(index, 1);
    renderMessages();
    setBusy(true);
    call('runTask', userText);
}

function copyText(text) {
    call('copyText', text);
}

function quick(text) {
    var input = $('prompt');
    input.value = text;
    input.focus();
    autosize();
}

/* ---------- API settings ---------- */

function saveKeys() {
    var keys = [];
    for (var i = 0; i < 6; i++) {
        var el = $('key' + i);
        keys.push(el ? (el.value || '').trim() : '');
    }
    var model = ($('model').value || '').trim();
    if (model) call('setModel', model);
    call('setKeys', JSON.stringify(keys));
    toast('Gemini keys saved');
    refresh();
}

function blankProfile() {
    return { name: '', baseUrl: '', apiKey: '', model: '' };
}

function profileField(placeholder, value, type, onChange) {
    var input = document.createElement('input');
    input.type = type;
    input.placeholder = placeholder;
    input.value = value || '';
    input.autocomplete = 'off';
    input.oninput = function () { onChange(input.value); };
    return input;
}

function renderProfiles() {
    var box = $('profiles');
    if (!box) return;
    box.innerHTML = '';
    profiles.forEach(function (p, i) {
        var wrap = document.createElement('div');
        wrap.className = 'profile';

        var head = document.createElement('div');
        head.className = 'profile-head';
        var label = document.createElement('span');
        label.textContent = 'Profile ' + (i + 1);
        head.appendChild(label);
        var remove = document.createElement('button');
        remove.className = 'msg-btn';
        remove.title = 'Remove';
        remove.innerHTML = '<svg class="ico"><use href="#i-x"></use></svg>';
        remove.onclick = function () {
            profiles.splice(i, 1);
            if (!profiles.length) profiles.push(blankProfile());
            renderProfiles();
        };
        head.appendChild(remove);
        wrap.appendChild(head);

        wrap.appendChild(profileField('Name', p.name, 'text', function (v) { p.name = v; }));
        wrap.appendChild(profileField('Base URL (https://api.example.com/v1)', p.baseUrl, 'text', function (v) { p.baseUrl = v; }));
        wrap.appendChild(profileField('API key', p.apiKey, 'password', function (v) { p.apiKey = v; }));
        wrap.appendChild(profileField('Model name', p.model, 'text', function (v) { p.model = v; }));

        box.appendChild(wrap);
    });
    var count = $('apiCount');
    if (count && status.mode === 'custom') count.textContent = profiles.length + ' profiles';
}

function addProfile() {
    if (profiles.length >= 6) { toast('সর্বোচ্চ ৬টি profile'); return; }
    profiles.push(blankProfile());
    renderProfiles();
}

function saveProfiles() {
    var clean = profiles.map(function (p) {
        return {
            name: (p.name || '').trim(),
            baseUrl: (p.baseUrl || '').trim(),
            apiKey: (p.apiKey || '').trim(),
            model: (p.model || '').trim()
        };
    });
    call('setProfiles', JSON.stringify(clean));
    toast('Custom profiles saved');
    refresh();
}

function renderKeyResults(raw) {
    var arr = parseJson(raw, []);
    var box = $('keyResults');
    if (!box) return;
    if (!arr.length) { box.textContent = 'কোনো API সেট করা নেই'; return; }
    var lines = [];
    for (var i = 0; i < arr.length; i++) {
        var ok = !!arr[i].ok;
        lines.push(esc(arr[i].label || ('#' + (i + 1))) + ' [' + esc(arr[i].model || '') + ']: ' +
            '<span class="' + (ok ? 'ok' : 'bad') + '">' + (ok ? 'OK' : 'fail') + '</span>');
    }
    box.innerHTML = lines.join('<br>');
}

/* ---------- Daily / alarms / notes ---------- */

function saveDaily() {
    var h = parseInt($('dHour').value, 10);
    var m = parseInt($('dMinute').value, 10);
    if (isNaN(h)) h = 5;
    if (isNaN(m)) m = 0;
    var prompt = ($('dPrompt').value || '').trim();
    if (!prompt) { toast('Daily prompt লিখুন'); return; }
    call('setDaily', h, m, prompt);
    toast('Daily task set');
}

function addAlarm() {
    var label = ($('aLabel').value || '').trim() || 'Alarm';
    var h = parseInt($('aHour').value, 10);
    var m = parseInt($('aMinute').value, 10);
    if (isNaN(h) || isNaN(m)) { toast('HH ও MM দিন'); return; }
    call('setAlarm', label, h, m);
    $('aHour').value = '';
    $('aMinute').value = '';
    toast('Alarm set');
}

function renderAlarms(raw) {
    var arr = parseJson(raw, []);
    var box = $('alarmList');
    if (!box) return;
    box.innerHTML = '';
    if (!arr.length) {
        box.innerHTML = '<div class="empty">কোনো alarm নেই</div>';
        return;
    }
    for (var i = 0; i < arr.length; i++) {
        var a = arr[i];
        var row = document.createElement('div');
        row.className = 'item';
        var icon = document.createElement('span');
        icon.innerHTML = '<svg class="ico"><use href="#i-clock"></use></svg>';
        row.appendChild(icon);
        var span = document.createElement('span');
        span.textContent = String(a.hour).padStart(2, '0') + ':' +
            String(a.minute).padStart(2, '0') + ' — ' + (a.label || 'Alarm');
        row.appendChild(span);
        var del = document.createElement('button');
        del.className = 'msg-btn';
        del.title = 'Remove';
        del.innerHTML = '<svg class="ico"><use href="#i-x"></use></svg>';
        del.onclick = function (id) { return function () { call('cancelAlarm', id); }; }(a.id);
        row.appendChild(del);
        box.appendChild(row);
    }
    $('alarmCount').textContent = arr.length;
}

function renderNotes(raw) {
    var arr = parseJson(raw, []);
    var box = $('noteList');
    if (!box) return;
    box.innerHTML = '';
    if (!arr.length) {
        box.innerHTML = '<div class="empty">এখনো কোনো নোট নেই</div>';
        return;
    }
    for (var i = arr.length - 1; i >= 0 && i > arr.length - 40; i--) {
        var row = document.createElement('div');
        row.className = 'item';
        var span = document.createElement('span');
        span.textContent = arr[i].text;
        row.appendChild(span);
        box.appendChild(row);
    }
}

/* ---------- Native events ---------- */

window.txOnEvent = function (event, payload) {
    var data = parseJson(payload, payload);
    if (event === 'status') {
        renderStatus(data);
    } else if (event === 'busy') {
        setBusy(data === true || data === 'true');
    } else if (event === 'result') {
        setBusy(false);
        addMessage('bot', data.reply || 'done', data.logs || []);
    } else if (event === 'notes') {
        renderNotes(data);
    } else if (event === 'alarms') {
        renderAlarms(data);
    } else if (event === 'keys') {
        renderKeyResults(data);
    }
};

document.addEventListener('DOMContentLoaded', function () {
    var saved = null;
    try { saved = localStorage.getItem('txgent.theme'); } catch (e) {}
    applyTheme(saved === 'dark');

    if (location.hash === '#overlay') {
        document.body.classList.add('overlay-mode');
    }

    showPage('chat');
    refresh();
    renderNotes(call('getNotes') || '[]');
    renderAlarms(call('getAlarms') || '[]');

    addMessage('bot', 'txgent প্রস্তুত। নিচে আপনার কাজ লিখুন — শুধু Send বাটনে পাঠাবে।');

    var prompt = $('prompt');
    prompt.addEventListener('input', autosize);
    prompt.addEventListener('keydown', function (e) {
        if (e.key === 'Enter') {
            // Enter always inserts a new line; sending happens only via the button.
            e.stopPropagation();
        }
    });

    document.addEventListener('keydown', function (e) {
        if (e.key === 'Escape') closeDrawer();
    });
});
