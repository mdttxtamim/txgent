/* txgent WebView UI — talks to Kotlin through window.TxAgent */

var status = {};
var busy = false;

function $(id) { return document.getElementById(id); }

function esc(s) {
    return String(s == null ? '' : s)
        .replace(/&/g, '&amp;').replace(/</g, '&lt;')
        .replace(/>/g, '&gt;').replace(/"/g, '&quot;');
}

function toast(msg) {
    var el = $('toast');
    if (!el) return;
    el.textContent = String(msg);
    el.classList.add('show');
    clearTimeout(toast._t);
    toast._t = setTimeout(function () { el.classList.remove('show'); }, 2600);
}

function call(name) {
    var args = Array.prototype.slice.call(arguments, 1);
    try {
        if (!window.TxAgent) { toast('Native bridge not available'); return null; }
        return window.TxAgent[name].apply(window.TxAgent, args);
    } catch (e) {
        toast('Bridge error: ' + e.message);
        return null;
    }
}

function parseJson(raw, fallback) {
    try { return JSON.parse(raw); } catch (e) { return fallback; }
}

function setChip(id, label, state) {
    var el = $(id);
    if (!el) return;
    el.textContent = label;
    el.classList.remove('on', 'off');
    if (state === true) el.classList.add('on');
    if (state === false) el.classList.add('off');
}

function renderStatus(s) {
    status = s || status;
    setChip('chipAccess', 'Accessibility: ' + (status.accessibility ? 'ON' : 'OFF'), status.accessibility);
    setChip('chipOverlay', 'Overlay: ' + (status.overlay ? 'ON' : 'OFF'), status.overlay);
    setChip('chipKeys', 'Keys: ' + (status.keys || 0) + '/' + (status.keySlots || 5), (status.keys || 0) > 0);
    $('modelLabel').textContent = 'model: ' + (status.model || '—') + ' · active key #' + (status.activeKey || 1);
    $('keyCount').textContent = (status.keys || 0) + ' / 5';
    $('alarmCount').textContent = status.alarms || 0;
    if (status.dailyPrompt && !$('dPrompt').value) $('dPrompt').value = status.dailyPrompt;
    if (status.dailyHour != null) $('dHour').value = status.dailyHour;
    if (status.dailyMinute != null) $('dMinute').value = status.dailyMinute;
}

function refresh() {
    var raw = call('getStatus');
    if (raw != null) renderStatus(parseJson(raw, {}));
}
window.txRefresh = refresh;

function addMessage(text, kind) {
    var box = $('messages');
    if (!box) return;
    var div = document.createElement('div');
    div.className = 'msg ' + (kind || 'bot');
    div.textContent = String(text);
    box.appendChild(div);
    box.scrollTop = box.scrollHeight;
}

function addLogs(logs) {
    if (!logs || !logs.length) return;
    var box = $('messages');
    var last = box.querySelector('.msg.bot:last-child');
    if (!last) return;
    var span = document.createElement('span');
    span.className = 'logs';
    span.textContent = logs.join('\n');
    last.appendChild(span);
    box.scrollTop = box.scrollHeight;
}

function setBusy(value) {
    busy = !!value;
    var btn = $('sendBtn');
    btn.disabled = busy;
    btn.textContent = busy ? '…' : 'Send';
    $('statusline').textContent = busy ? 'Gemini ভাবছে ও কাজ করছে…' : 'প্রস্তুত';
}

function send() {
    var input = $('prompt');
    var text = (input.value || '').trim();
    if (!text || busy) return;
    addMessage(text, 'user');
    input.value = '';
    call('runTask', text);
}

function quick(text) {
    $('prompt').value = text;
    $('prompt').focus();
}

function saveKeys() {
    var keys = [];
    for (var i = 0; i < 5; i++) {
        var el = $('key' + i);
        keys.push(el ? (el.value || '').trim() : '');
    }
    var model = ($('model').value || '').trim();
    if (model) call('setModel', model);
    call('setKeys', JSON.stringify(keys));
    toast('Keys local storage-এ save হয়েছে');
    refresh();
}

function renderKeyResults(raw) {
    var arr = parseJson(raw, []);
    var html = '';
    for (var i = 0; i < arr.length; i++) {
        var ok = !!arr[i].ok;
        html += 'key ' + (i + 1) + ': <span class="' + (ok ? 'ok' : 'bad') + '">' +
            (ok ? 'OK' : 'fail / quota') + '</span><br>';
    }
    $('keyResults').innerHTML = html || 'no keys';
}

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
    if (!arr.length) {
        box.innerHTML = '<div class="empty">কোনো alarm নেই</div>';
        return;
    }
    var html = '';
    for (var i = 0; i < arr.length; i++) {
        var a = arr[i];
        var time = String(a.hour).padStart(2, '0') + ':' + String(a.minute).padStart(2, '0');
        html += '<div class="item"><span>⏰ ' + time + ' — ' + esc(a.label) + '</span>' +
            '<button onclick="call(\'cancelAlarm\',' + a.id + ')">×</button></div>';
    }
    box.innerHTML = html;
    $('alarmCount').textContent = arr.length;
}

function renderNotes(raw) {
    var arr = parseJson(raw, []);
    var box = $('noteList');
    if (!arr.length) {
        box.innerHTML = '<div class="empty">এখনো কোনো নোট নেই</div>';
        return;
    }
    var html = '';
    for (var i = arr.length - 1; i >= 0 && i > arr.length - 40; i--) {
        html += '<div class="item"><span>' + esc(arr[i].text) + '</span></div>';
    }
    box.innerHTML = html;
}

/* Native → UI events */
window.txOnEvent = function (event, payload) {
    var data = parseJson(payload, payload);
    if (event === 'status') {
        renderStatus(Object.assign({}, status, data));
    } else if (event === 'busy') {
        setBusy(data === true || data === 'true');
    } else if (event === 'result') {
        setBusy(false);
        addMessage(data.reply || 'done', 'bot');
        if (data.logs && data.logs.length) addLogs(data.logs);
    } else if (event === 'notes') {
        renderNotes(data);
    } else if (event === 'alarms') {
        renderAlarms(data);
    } else if (event === 'keys') {
        renderKeyResults(data);
    }
};

document.addEventListener('DOMContentLoaded', function () {
    refresh();
    renderNotes(call('getNotes') || '[]');
    renderAlarms(call('getAlarms') || '[]');
    $('prompt').addEventListener('keydown', function (e) {
        if (e.key === 'Enter' && !e.shiftKey) { e.preventDefault(); send(); }
    });
});
