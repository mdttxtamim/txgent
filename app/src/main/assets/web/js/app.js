/* txgent UI — vanilla JS, talks to Kotlin via window.TxAgent */

var status = {};
var messages = [];
var msgSeq = 0;
var editingId = null;
var busy = false;
var profiles = [];
var profilesLoaded = false;
var keyRowsBuilt = false;
var attachment = null;
var notesCache = [];
var alarmsCache = [];
var overlayMode = false;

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
    if (!window.TxAgent || typeof window.TxAgent[name] !== 'function') return null;
    try {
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
    dashboard: 'Dashboard',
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
    if (overlayMode) name = 'chat';
    if (!PAGE_TITLES[name]) name = 'dashboard';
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
    if (name === 'perms' || name === 'dashboard') refresh();
    try { window.scrollTo(0, 0); } catch (e) {}
}

/* ---------- Permissions / status ---------- */

function setBadge(id, ok) {
    var el = $(id);
    if (!el) return;
    el.textContent = ok ? 'Granted' : 'Not granted';
    el.className = 'badge ' + (ok ? 'ok' : 'no');
}

function renderStatus(incoming) {
    status = Object.assign({}, status, incoming || {});

    setBadge('permPageAccess', !!status.accessibility);
    setBadge('permPageOverlay', !!status.overlay);
    setBadge('permPageNotif', !!status.notifications);

    var mode = status.mode === 'custom' ? 'custom' : 'gemini';
    applyMode(mode);

    var active = status.activeKey || 1;
    var label = $('modelLabel');
    if (label) {
        label.textContent = mode === 'custom'
            ? 'custom endpoint · active #' + active
            : 'model: ' + (status.model || '—') + ' · key #' + active;
    }

    if (status.model && $('model') && !$('model').value && document.activeElement !== $('model')) {
        $('model').value = status.model;
    }

    updateApiCount();

    if (status.keyMasks) renderKeyMasks(status.keyMasks);

    var dh = $('dHour'), dm = $('dMinute'), dp = $('dPrompt');
    if (dh && status.dailyHour != null && document.activeElement !== dh) dh.value = status.dailyHour;
    if (dm && status.dailyMinute != null && document.activeElement !== dm) dm.value = status.dailyMinute;
    if (dp && status.dailyPrompt && !dp.value && document.activeElement !== dp) dp.value = status.dailyPrompt;

    if (!profilesLoaded && status.profiles) {
        profiles = parseJson(status.profiles, []);
        if (!Array.isArray(profiles) || !profiles.length) profiles = [blankProfile()];
        profilesLoaded = true;
        renderProfiles();
    }

    renderDashboard();
}

function refresh() {
    if (!window.TxAgent) return;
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
    var gp = $('geminiPane'), cp = $('customPane');
    if (gp) gp.classList.toggle('hidden', mode !== 'gemini');
    if (cp) cp.classList.toggle('hidden', mode !== 'custom');
}

function setMode(mode) {
    call('setMode', mode);
    applyMode(mode);
    refresh();
    updateApiCount();
}

/* ---------- Dashboard ---------- */

function renderDashboard() {
    var perms = (status.accessibility ? 1 : 0) + (status.overlay ? 1 : 0) + (status.notifications ? 1 : 0);
    if ($('statPerms')) $('statPerms').textContent = perms + '/3';
    if ($('statApi')) $('statApi').textContent = String(apiProviderCount());
    if ($('statAlarms')) $('statAlarms').textContent = String(alarmsCache.length);
    if ($('statNotes')) $('statNotes').textContent = String(notesCache.length);

    var bits = [];
    bits.push('Accessibility ' + (status.accessibility ? 'on' : 'off'));
    bits.push('Overlay ' + (status.overlay ? 'on' : 'off'));
    bits.push(apiProviderCount() ? apiProviderCount() + ' API provider' : 'API সেট করুন');
    if (status.overlayRunning) bits.push('Floating panel on');
    if ($('dashStatus')) $('dashStatus').textContent = bits.join('  ·  ');
}

function apiProviderCount() {
    if (status.mode === 'custom') {
        return profiles.filter(function (p) { return p.baseUrl && p.apiKey && p.model; }).length;
    }
    return Number(status.keys || 0);
}

/* ---------- Gemini keys ---------- */

function buildKeyFields() {
    var box = $('geminiKeys');
    if (!box || keyRowsBuilt) return;
    for (var i = 0; i < 6; i++) {
        var row = document.createElement('div');
        row.className = 'key-row';

        var input = document.createElement('input');
        input.type = 'password';
        input.id = 'key' + i;
        input.placeholder = 'Gemini API key ' + (i + 1);
        input.autocomplete = 'off';

        var badge = document.createElement('span');
        badge.className = 'key-badge';
        badge.id = 'keySaved' + i;

        var clear = document.createElement('button');
        clear.className = 'msg-btn key-clear';
        clear.title = 'Clear saved key';
        clear.innerHTML = '<svg class="ico"><use href="#i-x"></use></svg>';
        clear.onclick = (function (idx) {
            return function () { clearKey(idx); };
        })(i);

        row.appendChild(input);
        row.appendChild(badge);
        row.appendChild(clear);
        box.appendChild(row);
    }
    keyRowsBuilt = true;
}

function renderKeyMasks(masks) {
    for (var i = 0; i < 6; i++) {
        var badge = $('keySaved' + i);
        var input = $('key' + i);
        if (!badge || !input) continue;
        var mask = masks && masks[i] ? String(masks[i]) : '';
        badge.textContent = mask;
        badge.classList.toggle('on', !!mask);
        input.placeholder = mask ? 'New key to replace saved' : 'Gemini API key ' + (i + 1);
    }
}

function saveKeys() {
    var vals = [];
    for (var i = 0; i < 6; i++) {
        var el = $('key' + i);
        vals.push(el ? (el.value || '').trim() : '');
    }
    var saved = (status.keyMasks || []).filter(function (x) { return !!x; }).length;
    var entered = vals.filter(function (x) { return !!x; }).length;
    if (!saved && !entered) { toast('কমপক্ষে ১টি API key দিন'); return; }

    var model = ($('model').value || '').trim();
    if (model) call('setModel', model);
    call('setKeys', JSON.stringify(vals));

    for (var j = 0; j < 6; j++) { if ($('key' + j)) $('key' + j).value = ''; }
    toast('Gemini keys saved');
    refresh();
}

function clearKey(index) {
    call('clearKey', index);
    toast('Saved key cleared');
    refresh();
}

/* ---------- Custom profiles ---------- */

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

        wrap.appendChild(profileField('Name (e.g. OpenRouter)', p.name, 'text', function (v) { p.name = v; }));
        wrap.appendChild(profileField('Base URL (https://api.example.com/v1)', p.baseUrl, 'text', function (v) { p.baseUrl = v; }));
        wrap.appendChild(profileField('API key', p.apiKey, 'password', function (v) { p.apiKey = v; }));
        wrap.appendChild(profileField('Model name', p.model, 'text', function (v) { p.model = v; }));

        box.appendChild(wrap);
    });
    updateApiCount();
    renderDashboard();
}

function addProfile() {
    if (profiles.length >= 6) { toast('সর্বোচ্চ ৬টি profile'); return; }
    profiles.push(blankProfile());
    renderProfiles();
}

function saveProfiles() {
    var clean = [];
    profiles.forEach(function (p) {
        var item = {
            name: (p.name || '').trim(),
            baseUrl: (p.baseUrl || '').trim(),
            apiKey: (p.apiKey || '').trim(),
            model: (p.model || '').trim()
        };
        if (item.name || item.baseUrl || item.apiKey || item.model) clean.push(item);
    });
    if (!clean.length) { toast('কমপক্ষে ১টি profile দিন'); return; }
    for (var i = 0; i < clean.length; i++) {
        var p = clean[i];
        if (!p.baseUrl || !p.apiKey || !p.model) {
            toast('Profile ' + (i + 1) + ': Base URL, API key ও model দিন');
            return;
        }
        if (!/^https?:\/\//i.test(p.baseUrl)) {
            toast('Profile ' + (i + 1) + ': Base URL http(s):// দিয়ে শুরু করুন');
            return;
        }
    }
    profiles = clean;
    call('setProfiles', JSON.stringify(clean));
    renderProfiles();
    toast('Custom profiles saved');
    refresh();
}

function updateApiCount() {
    var mode = status.mode === 'custom' ? 'custom' : 'gemini';
    var count = mode === 'custom'
        ? profiles.filter(function (p) { return p.baseUrl && p.apiKey && p.model; }).length
        : Number(status.keys || 0);
    if ($('apiCount')) {
        $('apiCount').textContent = mode === 'custom' ? count + ' / 6 profiles' : count + ' / 6 keys';
    }
}

/* ---------- API test results ---------- */

function testConnection() {
    if (!window.TxAgent) { toast('Native bridge নেই'); return; }
    var box = $('keyResults');
    if (box) box.innerHTML = '<span class="mini">Testing… একে একে সব provider যাচাই হচ্ছে।</span>';
    call('testKeys');
}

function renderKeyResults(raw) {
    var arr = parseJson(raw, []);
    var box = $('keyResults');
    if (!box) return;
    box.innerHTML = '';
    if (!Array.isArray(arr) || !arr.length) { box.textContent = 'কোনো API সেট করা নেই'; return; }
    arr.forEach(function (r) {
        var row = document.createElement('div');
        row.className = 'kr-row';

        var line = document.createElement('div');
        line.innerHTML = esc(r.label || '#') +
            ' <span class="' + (r.ok ? 'ok' : 'bad') + '">' + (r.ok ? 'OK' : 'FAIL') + '</span>' +
            ' <span class="mini">' + esc(r.model || '') + '</span>';
        row.appendChild(line);

        if (r.error) {
            var err = document.createElement('span');
            err.className = 'kr-err';
            err.textContent = String(r.error);
            row.appendChild(err);
        }
        box.appendChild(row);
    });
}

/* ---------- Messages ---------- */

function renderMessages() {
    var box = $('messages');
    if (!box) return;
    box.innerHTML = '';

    messages.forEach(function (m, index) {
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
        } else if (hasUserBefore(index)) {
            actions.appendChild(actionButton('Retry', 'i-retry', function () { retry(m.id); }));
        }
        if (actions.childNodes.length) bubble.appendChild(actions);

        row.appendChild(bubble);
        box.appendChild(row);
    });

    if (busy) {
        var row = document.createElement('div');
        row.className = 'msg-row left';
        var bubble = document.createElement('div');
        bubble.className = 'bubble bot';
        bubble.innerHTML = '<span class="typing"><i></i><i></i><i></i></span>';
        row.appendChild(bubble);
        box.appendChild(row);
    }

    box.scrollTop = box.scrollHeight;
}

function hasUserBefore(index) {
    for (var i = index - 1; i >= 0; i--) {
        if (messages[i].role === 'user') return true;
    }
    return false;
}

function actionButton(title, icon, handler) {
    var b = document.createElement('button');
    b.className = 'msg-btn';
    b.title = title;
    b.innerHTML = '<svg class="ico"><use href="#' + icon + '"></use></svg>';
    b.onclick = handler;
    return b;
}

function addMessage(role, text, logs, extra) {
    var m = { id: ++msgSeq, role: role, text: text, logs: logs || [] };
    if (extra) Object.assign(m, extra);
    messages.push(m);
    renderMessages();
    return m;
}

function setBusy(value) {
    busy = !!value;
    var btn = $('sendBtn');
    if (btn) btn.disabled = busy;
    renderMessages();
}

function autosize() {
    var t = $('prompt');
    if (!t) return;
    t.style.height = 'auto';
    t.style.height = Math.min(t.scrollHeight, 150) + 'px';
}

function runAgent(text, att) {
    if (!window.TxAgent) {
        addMessage('bot', 'Native bridge নেই। এই UI টি txgent APK-তে চালান।');
        setBusy(false);
        return;
    }
    if (busy) { toast('একটা কাজ এখনো চলছে — শেষ হলে আবার দিন'); return; }
    setBusy(true);
    call('runTask', text, att ? JSON.stringify(att) : '');
}

function send() {
    var input = $('prompt');
    if (!input || busy) return;

    var text = input.value.replace(/\s+$/, '');
    if (!text && !attachment) return;

    var display = text;
    var full = text;
    var attForSend = null;

    if (attachment) {
        if (attachment.text) {
            display = (text ? text + '\n\n' : '') + '[File: ' + attachment.name + ']';
            full = (text ? text + '\n\n' : '') + '--- File: ' + attachment.name + ' ---\n' + attachment.text;
        } else {
            display = (text ? text + '\n\n' : '') + '[' + (attachment.mime.indexOf('image/') === 0 ? 'Image' : 'File') + ': ' + attachment.name + ']';
            attForSend = { name: attachment.name, mime: attachment.mime, data: attachment.data };
        }
    }
    if (!full && attForSend) full = 'এই ফাইলটি দেখো';

    if (editingId != null) {
        var current = null;
        for (var i = 0; i < messages.length; i++) {
            if (messages[i].id === editingId) { current = messages[i]; break; }
        }
        if (current) {
            current.text = display;
            current.fullText = full;
            var idx = messages.indexOf(current);
            while (idx + 1 < messages.length && messages[idx + 1].role === 'bot') {
                messages.splice(idx + 1, 1);
            }
        }
        editingId = null;
        var sendBtn = $('sendBtn');
        if (sendBtn) sendBtn.title = 'Send';
    } else {
        addMessage('user', display, [], { fullText: full, attachment: attForSend });
    }

    input.value = '';
    attachment = null;
    renderAttachPreview();
    autosize();
    renderMessages();
    runAgent(full, attForSend);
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
    if (busy) { toast('একটা কাজ এখনো চলছে — শেষ হলে আবার চেষ্টা করুন'); return; }
    var index = -1;
    for (var i = 0; i < messages.length; i++) {
        if (messages[i].id === id) { index = i; break; }
    }
    if (index < 0) return;
    var userText = null;
    var att = null;
    for (var j = index - 1; j >= 0; j--) {
        if (messages[j].role === 'user') {
            userText = messages[j].fullText || messages[j].text;
            att = messages[j].attachment || null;
            break;
        }
    }
    if (!userText) { toast('আগের prompt পাওয়া যায়নি'); return; }
    messages.splice(index, 1);
    renderMessages();
    runAgent(userText, att);
}

function copyText(text) {
    if (window.TxAgent) { call('copyText', text); return; }
    if (navigator.clipboard) {
        navigator.clipboard.writeText(text).then(function () { toast('Copied'); });
    }
}

function quick(text) {
    var input = $('prompt');
    if (!input) return;
    input.value = text;
    input.focus();
    autosize();
}

/* ---------- Attachments ---------- */

function pickFile() {
    if (overlayMode) { toast('Floating panel-এ file upload নেই'); return; }
    var input = $('fileInput');
    if (input) input.click();
}

function onFilePicked(e) {
    var file = e.target.files && e.target.files[0];
    e.target.value = '';
    if (!file) return;
    if (file.size > 4 * 1024 * 1024) { toast('ফাইল ৪ MB-এর মধ্যে হতে হবে'); return; }

    var mime = file.type || '';
    var isImage = /^image\//.test(mime) || /\.(png|jpe?g|gif|webp|heic|heif)$/i.test(file.name);
    var isPdf = mime === 'application/pdf' || /\.pdf$/i.test(file.name);
    var isText = /^text\//.test(mime) || /\.(md|json|csv|txt|log|xml|ya?ml|js|ts|py|kt|java|html|css)$/i.test(file.name);
    if (!mime) mime = isImage ? 'image/*' : (isPdf ? 'application/pdf' : 'text/plain');

    if (isPdf && status.mode === 'custom') { toast('PDF শুধু Gemini mode-এ পাঠানো যায়'); return; }
    if (!isImage && !isPdf && !isText) { toast('এই ফাইল টাইপ সাপোর্ট করে না'); return; }
    if (isText && file.size > 300 * 1024) { toast('টেক্সট ফাইল ৩০০ KB-এর মধ্যে দিন'); return; }

    if (isImage || isPdf) {
        var reader = new FileReader();
        reader.onload = function () {
            var dataUrl = String(reader.result || '');
            attachment = {
                name: file.name,
                mime: isImage ? (file.type || 'image/jpeg') : 'application/pdf',
                data: dataUrl.substring(dataUrl.indexOf(',') + 1),
                size: file.size,
                preview: isImage ? dataUrl : ''
            };
            renderAttachPreview();
        };
        reader.readAsDataURL(file);
    } else {
        var tr = new FileReader();
        tr.onload = function () {
            attachment = {
                name: file.name,
                mime: mime,
                text: String(tr.result || ''),
                size: file.size,
                preview: ''
            };
            renderAttachPreview();
        };
        tr.readAsText(file);
    }
}

function formatSize(bytes) {
    if (!bytes && bytes !== 0) return '';
    if (bytes < 1024) return bytes + ' B';
    if (bytes < 1024 * 1024) return (bytes / 1024).toFixed(0) + ' KB';
    return (bytes / (1024 * 1024)).toFixed(1) + ' MB';
}

function renderAttachPreview() {
    var box = $('attachPreview');
    if (!box) return;
    box.innerHTML = '';
    if (!attachment) { box.classList.add('hidden'); return; }
    box.classList.remove('hidden');

    var chip = document.createElement('div');
    chip.className = 'attach-chip';

    var thumb = document.createElement('span');
    thumb.className = 'attach-thumb';
    if (attachment.preview) {
        var img = document.createElement('img');
        img.src = attachment.preview;
        thumb.appendChild(img);
    } else {
        thumb.innerHTML = '<svg class="ico"><use href="#i-file"></use></svg>';
    }

    var meta = document.createElement('span');
    meta.className = 'attach-meta';
    var name = document.createElement('strong');
    name.textContent = attachment.name;
    var sub = document.createElement('small');
    sub.textContent = formatSize(attachment.size) + ' · ' + (attachment.text ? 'text' : attachment.mime);
    meta.appendChild(name);
    meta.appendChild(sub);

    var remove = document.createElement('button');
    remove.className = 'msg-btn attach-remove';
    remove.title = 'Remove';
    remove.innerHTML = '<svg class="ico"><use href="#i-x"></use></svg>';
    remove.onclick = function () { attachment = null; renderAttachPreview(); };

    chip.appendChild(thumb);
    chip.appendChild(meta);
    chip.appendChild(remove);
    box.appendChild(chip);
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
    if (isNaN(h) || isNaN(m) || h < 0 || h > 23 || m < 0 || m > 59) {
        toast('HH (0–23) ও MM (0–59) দিন'); return;
    }
    call('setAlarm', label, h, m);
    $('aHour').value = '';
    $('aMinute').value = '';
    toast('Alarm set');
}

function renderAlarms(raw) {
    var arr = parseJson(raw, []);
    if (!Array.isArray(arr)) arr = [];
    alarmsCache = arr;
    var box = $('alarmList');
    if (!box) return;
    box.innerHTML = '';
    if (!arr.length) {
        box.innerHTML = '<div class="empty">কোনো alarm নেই</div>';
    } else {
        for (var i = 0; i < arr.length; i++) {
            var a = arr[i];
            var row = document.createElement('div');
            row.className = 'item';
            var span = document.createElement('span');
            span.textContent = String(a.hour).padStart(2, '0') + ':' +
                String(a.minute).padStart(2, '0') + '  ·  ' + (a.label || 'Alarm') + '  ·  প্রতিদিন';
            row.appendChild(span);
            var del = document.createElement('button');
            del.className = 'msg-btn';
            del.title = 'Remove';
            del.innerHTML = '<svg class="ico"><use href="#i-x"></use></svg>';
            del.onclick = (function (id) {
                return function () { call('cancelAlarm', id); };
            })(a.id);
            row.appendChild(del);
            box.appendChild(row);
        }
    }
    if ($('alarmCount')) $('alarmCount').textContent = arr.length;
    renderDashboard();
}

function renderNotes(raw) {
    var arr = parseJson(raw, []);
    if (!Array.isArray(arr)) arr = [];
    notesCache = arr;
    var box = $('noteList');
    if (box) {
        box.innerHTML = '';
        if (!arr.length) {
            box.innerHTML = '<div class="empty">এখনো কোনো নোট নেই</div>';
        } else {
            for (var i = arr.length - 1; i >= 0 && i > arr.length - 41; i--) {
                var note = arr[i];
                var row = document.createElement('div');
                row.className = 'item';
                var span = document.createElement('span');
                span.textContent = note.text;
                row.appendChild(span);
                var copy = document.createElement('button');
                copy.className = 'msg-btn copy';
                copy.title = 'Copy';
                copy.innerHTML = '<svg class="ico"><use href="#i-copy"></use></svg>';
                copy.onclick = (function (t) {
                    return function () { copyText(t); };
                })(note.text);
                row.appendChild(copy);
                box.appendChild(row);
            }
        }
    }
    renderDashNotes();
    renderDashboard();
}

function renderDashNotes() {
    var box = $('dashNotes');
    if (!box) return;
    box.innerHTML = '';
    if (!notesCache.length) {
        box.innerHTML = '<div class="empty">এখনো কোনো নোট নেই</div>';
        return;
    }
    for (var i = notesCache.length - 1; i >= 0 && i > notesCache.length - 4; i--) {
        var row = document.createElement('div');
        row.className = 'item';
        var span = document.createElement('span');
        span.textContent = notesCache[i].text;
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
        addMessage('bot', (data && data.reply) || 'done', (data && data.logs) || []);
    } else if (event === 'notes') {
        renderNotes(data);
    } else if (event === 'alarms') {
        renderAlarms(data);
    } else if (event === 'keys') {
        renderKeyResults(data);
    }
};

document.addEventListener('DOMContentLoaded', function () {
    overlayMode = location.hash === '#overlay';
    if (overlayMode) document.body.classList.add('overlay-mode');

    var saved = null;
    try { saved = localStorage.getItem('txgent.theme'); } catch (e) {}
    var dark = saved
        ? saved === 'dark'
        : !!(window.matchMedia && window.matchMedia('(prefers-color-scheme: dark)').matches);
    applyTheme(dark);

    buildKeyFields();
    profiles = [blankProfile()];
    renderProfiles();

    showPage(overlayMode ? 'chat' : 'dashboard');
    refresh();
    renderNotes(call('getNotes') || '[]');
    renderAlarms(call('getAlarms') || '[]');

    addMessage('bot', 'txgent প্রস্তুত। নিচে আপনার কাজ লিখুন — শুধু Send বাটনে পাঠাবে।');

    var prompt = $('prompt');
    if (prompt) prompt.addEventListener('input', autosize);

    var fileInput = $('fileInput');
    if (fileInput) fileInput.addEventListener('change', onFilePicked);

    document.addEventListener('keydown', function (e) {
        if (e.key === 'Escape') {
            if (overlayMode) call('collapseOverlay');
            else closeDrawer();
        }
    });

    window.addEventListener('focus', refresh);
    document.addEventListener('visibilitychange', function () {
        if (!document.hidden) refresh();
    });
    if (window.TxAgent) {
        setInterval(function () { if (!document.hidden) refresh(); }, 2500);
    }
});
