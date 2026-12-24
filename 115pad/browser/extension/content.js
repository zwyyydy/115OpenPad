/**
 * 115Pad 网页投屏扩展 —— 页面侧（隔离世界）。
 *
 * 职责：
 * - 收 inject.js 从主世界 postMessage 过来的媒体地址，另外扫 performance 记录与 <video>；
 * - 右侧浮「投屏 · N」按钮 + 可拖动面板：列出候选、异步补分辨率/体积/时长、选中即投；
 * - 真正的跨域请求（读 Cookie / HEAD 体积 / POST 给 115pad）都交给 background.js。
 */
(function () {
    'use strict';

    var PORT = 47891;
    var MEDIA_RE = /\.(m3u8|mp4|m4v|mkv|webm|flv)(?=$|[?#])/i;

    // ---------------- 抓地址 ----------------

    /** url -> {url, hls, at} */
    var found = new Map();
    var listeners = [];

    function add(raw) {
        if (!raw) return;
        var url;
        try {
            url = new URL(String(raw), location.href).href;
        } catch (e) {
            return;
        }
        if (!/^https?:/i.test(url)) return;
        var clean = url.split('#')[0];
        if (!MEDIA_RE.test(clean)) return;
        if (found.has(clean)) return;
        found.set(clean, {
            url: clean,
            hls: /\.m3u8(?=$|[?#])/i.test(clean),
            at: Date.now(),
        });
        if (found.size > 60) {
            var oldest = null;
            found.forEach(function (v, k) {
                if (!oldest || v.at < oldest.v.at) oldest = { k: k, v: v };
            });
            if (oldest) found.delete(oldest.k);
        }
        listeners.forEach(function (fn) {
            try { fn(); } catch (e) { /* 忽略 */ }
        });
    }

    // inject.js（主世界）抓到的页面请求
    window.addEventListener('message', function (ev) {
        var d = ev && ev.data;
        if (!d || d.__pc115 !== 1 || typeof d.url !== 'string') return;
        add(d.url);
    }, false);

    function scanPerformance() {
        try {
            performance.getEntriesByType('resource').forEach(function (e) {
                add(e.name);
            });
        } catch (e) { /* 忽略 */ }
    }

    function scanVideos() {
        try {
            document.querySelectorAll('video, video source').forEach(function (el) {
                add(el.currentSrc || el.src);
            });
        } catch (e) { /* 忽略 */ }
    }

    setInterval(function () {
        scanPerformance();
        scanVideos();
    }, 4000);

    // ---------------- 小工具 ----------------

    function css(el, obj) {
        Object.keys(obj).forEach(function (k) {
            el.style[k] = obj[k];
        });
        return el;
    }

    function el(tag, style, text) {
        var e = document.createElement(tag);
        if (style) css(e, style);
        if (text != null) e.textContent = text;
        return e;
    }

    function fmtSize(n) {
        if (!n || n <= 0) return '';
        var units = ['B', 'KB', 'MB', 'GB', 'TB'];
        var i = 0;
        var v = n;
        while (v >= 1024 && i < units.length - 1) {
            v /= 1024;
            i++;
        }
        var text = v >= 100 ? String(Math.round(v)) : v.toFixed(v >= 10 ? 0 : 1);
        return text + ' ' + units[i];
    }

    function fmtDur(sec) {
        if (!sec || sec <= 0 || !isFinite(sec)) return '';
        sec = Math.round(sec);
        var h = Math.floor(sec / 3600);
        var m = Math.floor((sec % 3600) / 60);
        var s = sec % 60;
        var ss = (s < 10 ? '0' : '') + s;
        return h > 0 ? (h + ':' + (m < 10 ? '0' : '') + m + ':' + ss) : (m + ':' + ss);
    }

    function fmtRes(w, h) {
        if (!w || !h) return '';
        return w + '×' + h;
    }

    function fmtBw(bw) {
        if (!bw || bw <= 0) return '';
        return bw >= 1000000
            ? (bw / 1000000).toFixed(1) + ' Mbps'
            : Math.round(bw / 1000) + ' kbps';
    }

    // ---------------- 设置（沿用油猴版的键名语义） ----------------

    var relayOn = false;
    /** 'x,y'；空 = 默认靠右居中 */
    var savedPanelPos = '';
    var settingsReady = false;

    try {
        chrome.storage.local.get({ relay: false, panelPos: '' }, function (v) {
            if (chrome.runtime.lastError) return;
            relayOn = !!v.relay;
            savedPanelPos = v.panelPos || '';
            settingsReady = true;
            if (relayBox) relayBox.checked = relayOn;
            if (savedPanelPos) {
                var p = parsePos(savedPanelPos);
                if (p && panel && panel.style.display === 'flex') applyPanelPos(p.x, p.y);
            }
        });
    } catch (e) { /* 忽略 */ }

    function parsePos(raw) {
        var parts = String(raw || '').split(',');
        var x = parseInt(parts[0], 10);
        var y = parseInt(parts[1], 10);
        return isFinite(x) && isFinite(y) ? { x: x, y: y } : null;
    }

    function savePanelPos(x, y) {
        savedPanelPos = x + ',' + y;
        try { chrome.storage.local.set({ panelPos: savedPanelPos }); } catch (e) { /* 忽略 */ }
    }

    // ---------------- 列表信息（分辨率 / 体积 / 时长） ----------------

    var meta = new Map();
    var metaRowEls = new Map();
    var metaQueue = [];
    var metaActive = 0;
    var META_CONCURRENCY = 2;

    function rowMetaText(url) {
        var m = meta.get(url);
        if (!m) return ' ';
        return m.text || ' ';
    }

    function ensureMeta(item) {
        if (meta.has(item.url)) return;
        meta.set(item.url, { text: '…' });
        metaQueue.push(item);
        pumpMeta();
    }

    function pumpMeta() {
        while (metaActive < META_CONCURRENCY && metaQueue.length > 0) {
            var item = metaQueue.shift();
            metaActive++;
            fetchMeta(item, function () {
                metaActive--;
                var row = metaRowEls.get(item.url);
                if (row) row.textContent = rowMetaText(item.url);
                pumpMeta();
            });
        }
    }

    function videoMetaFor(url) {
        var out = null;
        try {
            document.querySelectorAll('video').forEach(function (v) {
                var src = v.currentSrc || v.src || '';
                if (!src) return;
                if (src.split('#')[0] !== url.split('#')[0]) return;
                out = {
                    w: v.videoWidth || 0,
                    h: v.videoHeight || 0,
                    dur: isFinite(v.duration) ? v.duration : 0,
                };
            });
        } catch (e) { /* 忽略 */ }
        return out;
    }

    function fetchMeta(item, done) {
        var vm = videoMetaFor(item.url);
        var videoParts = [];
        if (vm) {
            if (vm.w && vm.h) videoParts.push(fmtRes(vm.w, vm.h));
            if (vm.dur > 0) videoParts.push('时长 ' + fmtDur(vm.dur));
        }
        var finish = function (extraParts) {
            var parts = videoParts.concat(extraParts).filter(function (x) { return !!x; });
            meta.set(item.url, { text: parts.join(' · ') });
            done();
        };
        try {
            chrome.runtime.sendMessage({ type: 'meta', url: item.url, hls: item.hls }, function (resp) {
                if (chrome.runtime.lastError || !resp) return finish([]);
                var parts = [];
                if (resp.res) parts.push(resp.res);
                if (resp.note) parts.push(resp.note);
                if (resp.bw) parts.push(fmtBw(resp.bw));
                if (resp.dur > 0) parts.push('时长 ' + fmtDur(resp.dur));
                if (resp.size > 0) parts.push(fmtSize(resp.size));
                finish(parts);
            });
        } catch (e) {
            finish([]);
        }
    }

    // ---------------- UI ----------------

    var host = null;
    var shadow = null;
    var launcher = null;
    var panel = null;
    var listBox = null;
    var toastBox = null;
    var relayBox = null;

    function ensureHost() {
        if (host && host.isConnected) return true;
        var root = document.documentElement || document.body;
        if (!root) return false;
        host = document.createElement('div');
        host.id = 'pc115-cast-host';
        css(host, {
            position: 'fixed', left: '0', top: '0', width: '100%', height: '100%',
            zIndex: '2147483647', pointerEvents: 'none',
        });
        shadow = host.attachShadow ? host.attachShadow({ mode: 'open' }) : host;
        root.appendChild(host);
        buildUi();
        return true;
    }

    function buildUi() {
        launcher = el('button', {
            position: 'absolute', right: '10px', top: '50%', transform: 'translateY(-50%)',
            pointerEvents: 'auto', display: 'none', border: 'none', cursor: 'pointer',
            background: 'rgba(20,20,24,.85)', color: '#fff', borderRadius: '18px',
            padding: '8px 10px', fontSize: '13px', lineHeight: '1',
            boxShadow: '0 4px 14px rgba(0,0,0,.35)', backdropFilter: 'blur(6px)',
            fontFamily: 'system-ui,-apple-system,sans-serif',
        }, '投屏');
        launcher.title = '115Pad 网页投屏';
        launcher.addEventListener('click', function (ev) {
            ev.preventDefault();
            ev.stopPropagation();
            togglePanel();
        }, true);
        shadow.appendChild(launcher);

        panel = el('div', {
            position: 'absolute', right: '62px', top: '50%', transform: 'translateY(-50%)',
            width: '340px', maxWidth: '86vw', maxHeight: '70vh',
            display: 'none', flexDirection: 'column',
            background: 'rgba(18,18,22,.97)', color: '#eee', borderRadius: '14px',
            boxShadow: '0 12px 40px rgba(0,0,0,.5)',
            fontFamily: 'system-ui,-apple-system,sans-serif', fontSize: '12px',
            pointerEvents: 'auto',
        });

        var head = el('div', {
            display: 'flex', alignItems: 'center', gap: '8px', flex: '0 0 auto',
            padding: '10px 12px', borderBottom: '1px solid rgba(255,255,255,.08)',
            cursor: 'grab', touchAction: 'none', userSelect: 'none',
        });
        head.appendChild(el('div', { fontWeight: '600', fontSize: '13px', flex: '1' }, '投到电视'));
        head.appendChild(el('div', { color: 'rgba(255,255,255,.35)', fontSize: '11px' }, '可拖动'));
        var close = el('button', {
            border: 'none', background: 'transparent', color: 'rgba(255,255,255,.7)',
            cursor: 'pointer', fontSize: '16px', lineHeight: '1', padding: '0 2px',
        }, '×');
        close.addEventListener('click', function (ev) {
            ev.stopPropagation();
            panel.style.display = 'none';
        }, true);
        head.appendChild(close);
        head.addEventListener('pointerdown', onHeaderPointerDown, true);
        head.addEventListener('pointermove', onHeaderPointerMove, true);
        head.addEventListener('pointerup', onHeaderPointerUp, true);
        head.addEventListener('pointercancel', onHeaderPointerUp, true);
        panel.appendChild(head);

        listBox = el('div', {
            flex: '1 1 auto', minHeight: '0', overflowY: 'auto', overflowX: 'hidden',
            padding: '4px 0', touchAction: 'pan-y', overscrollBehavior: 'contain',
            webkitOverflowScrolling: 'touch',
        });
        panel.appendChild(listBox);

        var foot = el('div', {
            flex: '0 0 auto', padding: '8px 12px',
            borderTop: '1px solid rgba(255,255,255,.08)',
            display: 'flex', flexDirection: 'column', gap: '7px',
        });
        var relayRow = el('label', {
            display: 'flex', alignItems: 'center', gap: '7px', cursor: 'pointer',
            color: 'rgba(255,255,255,.75)',
        });
        relayBox = el('input', { margin: '0' });
        relayBox.type = 'checkbox';
        relayBox.checked = relayOn;
        relayBox.addEventListener('change', function () {
            relayOn = !!relayBox.checked;
            try { chrome.storage.local.set({ relay: relayOn }); } catch (e) { /* 忽略 */ }
        });
        relayRow.appendChild(relayBox);
        relayRow.appendChild(el('span', null, '经平板中转（电视打不开 / 需要代理时）'));
        foot.appendChild(relayRow);
        foot.appendChild(el('div', { color: 'rgba(255,255,255,.35)', fontSize: '11px', lineHeight: '1.5' },
            '投屏默认电视直拉，平板不用保活。需要 httpOnly Cookie 的站可能 403。'));
        panel.appendChild(foot);
        shadow.appendChild(panel);

        shadow.appendChild(toastBox = el('div', {
            position: 'absolute', left: '50%', bottom: '34px', transform: 'translateX(-50%)',
            maxWidth: '80vw', background: 'rgba(18,18,22,.97)', color: '#fff',
            borderRadius: '10px', padding: '9px 14px', fontSize: '12px',
            lineHeight: '1.5', display: 'none', boxShadow: '0 8px 30px rgba(0,0,0,.45)',
            pointerEvents: 'none', fontFamily: 'system-ui,-apple-system,sans-serif',
        }));

        var p = parsePos(savedPanelPos);
        if (p) applyPanelPos(p.x, p.y);
    }

    // ---- 面板拖动 ----

    var drag = null;

    function onHeaderPointerDown(ev) {
        if (ev.button != null && ev.button !== 0) return;
        var t = ev.target;
        if (t && t.closest && t.closest('button')) return;
        var rect = panel.getBoundingClientRect();
        drag = { id: ev.pointerId, dx: ev.clientX - rect.left, dy: ev.clientY - rect.top };
        try { ev.currentTarget.setPointerCapture(ev.pointerId); } catch (e) { /* 忽略 */ }
        applyPanelPos(rect.left, rect.top);
        ev.preventDefault();
    }

    function onHeaderPointerMove(ev) {
        if (!drag || ev.pointerId !== drag.id) return;
        applyPanelPos(ev.clientX - drag.dx, ev.clientY - drag.dy);
        ev.preventDefault();
    }

    function onHeaderPointerUp(ev) {
        if (!drag || ev.pointerId !== drag.id) return;
        drag = null;
        try { ev.currentTarget.releasePointerCapture(ev.pointerId); } catch (e) { /* 忽略 */ }
        var rect = panel.getBoundingClientRect();
        savePanelPos(Math.round(rect.left), Math.round(rect.top));
    }

    function applyPanelPos(x, y) {
        if (!panel) return;
        var w = panel.offsetWidth || 340;
        var h = panel.offsetHeight || 200;
        var maxX = Math.max(0, window.innerWidth - w - 4);
        var maxY = Math.max(0, window.innerHeight - h - 4);
        x = Math.min(Math.max(4, x), maxX);
        y = Math.min(Math.max(4, y), maxY);
        panel.style.left = x + 'px';
        panel.style.top = y + 'px';
        panel.style.right = 'auto';
        panel.style.transform = 'none';
    }

    // ---- 列表 ----

    function candidates() {
        var arr = [];
        found.forEach(function (v) { arr.push(v); });
        arr.sort(function (a, b) {
            if (a.hls !== b.hls) return a.hls ? -1 : 1;
            return b.at - a.at;
        });
        return arr;
    }

    function refreshLauncher() {
        if (!ensureHost()) return;
        var n = found.size;
        launcher.style.display = n > 0 ? 'block' : 'none';
        launcher.textContent = n > 0 ? ('投屏 · ' + n) : '投屏';
        if (panel && panel.style.display === 'flex') renderList();
    }

    function togglePanel() {
        if (!panel) return;
        var open = panel.style.display === 'flex';
        panel.style.display = open ? 'none' : 'flex';
        if (!open) {
            var p = parsePos(savedPanelPos);
            if (p) applyPanelPos(p.x, p.y);
            scanPerformance();
            scanVideos();
            renderList();
        }
    }

    function shortUrl(u) {
        try {
            var x = new URL(u);
            var file = x.pathname.split('/').pop() || '/';
            return x.host + ' · ' + file;
        } catch (e) {
            return u.slice(0, 60);
        }
    }

    function renderList() {
        if (!listBox) return;
        listBox.textContent = '';
        metaRowEls.clear();
        var items = candidates();
        if (items.length === 0) {
            listBox.appendChild(el('div', { padding: '14px 12px', color: 'rgba(255,255,255,.5)' },
                '还没抓到视频地址：先让网页开始播放，再点这里。'));
            return;
        }
        items.slice(0, 30).forEach(function (item, idx) {
            var row = el('div', {
                display: 'flex', alignItems: 'flex-start', gap: '8px',
                padding: '7px 12px',
            });
            var badge = el('span', {
                flex: '0 0 auto', marginTop: '2px', fontSize: '10px', padding: '2px 5px',
                borderRadius: '4px',
                background: item.hls ? 'rgba(90,160,255,.25)' : 'rgba(120,200,140,.22)',
                color: item.hls ? '#9cc4ff' : '#a5e3b8',
            }, item.hls ? 'HLS' : '文件');
            row.appendChild(badge);

            var mid = el('div', { flex: '1', minWidth: '0' });
            mid.appendChild(el('div', {
                whiteSpace: 'nowrap', overflow: 'hidden', textOverflow: 'ellipsis',
                color: 'rgba(255,255,255,.85)',
            }, shortUrl(item.url)));
            var metaEl = el('div', {
                marginTop: '2px', fontSize: '11px', color: 'rgba(255,255,255,.5)',
                whiteSpace: 'nowrap', overflow: 'hidden', textOverflow: 'ellipsis',
                minHeight: '14px', lineHeight: '14px',
            }, rowMetaText(item.url));
            metaRowEls.set(item.url, metaEl);
            mid.appendChild(metaEl);
            row.appendChild(mid);

            var cast = el('button', {
                flex: '0 0 auto', marginTop: '1px',
                border: '1px solid rgba(120,180,255,.5)', background: 'rgba(70,130,220,.25)',
                color: '#cfe1ff', borderRadius: '8px', padding: '4px 9px',
                cursor: 'pointer', fontSize: '12px',
            }, '投屏');
            cast.addEventListener('click', function (ev) {
                ev.stopPropagation();
                castItem(item);
            }, true);
            row.appendChild(cast);

            var copy = el('button', {
                flex: '0 0 auto', marginTop: '1px', border: 'none', background: 'transparent',
                color: 'rgba(255,255,255,.45)', cursor: 'pointer', fontSize: '11px', padding: '2px',
            }, '复制');
            copy.title = '复制地址';
            copy.addEventListener('click', function (ev) {
                ev.stopPropagation();
                copyText(item.url);
            }, true);
            row.appendChild(copy);

            listBox.appendChild(row);
            if (idx < 20) ensureMeta(item);
        });
    }

    function copyText(text) {
        try {
            if (navigator.clipboard && navigator.clipboard.writeText) {
                navigator.clipboard.writeText(text);
                toast('地址已复制');
                return;
            }
        } catch (e) { /* 忽略 */ }
        var ta = document.createElement('textarea');
        ta.value = text;
        css(ta, { position: 'fixed', left: '-9999px' });
        document.body.appendChild(ta);
        ta.select();
        try { document.execCommand('copy'); toast('地址已复制'); } catch (e) { toast('复制失败'); }
        document.body.removeChild(ta);
    }

    var toastTimer = null;
    function toast(text) {
        if (!toastBox) return;
        toastBox.textContent = text;
        toastBox.style.display = 'block';
        if (toastTimer) clearTimeout(toastTimer);
        toastTimer = setTimeout(function () {
            if (toastBox) toastBox.style.display = 'none';
        }, 3200);
    }

    // ---------------- 投屏 ----------------

    function castItem(item) {
        var relay = relayOn;
        toast('正在投…');
        var payload = {
            url: item.url,
            title: document.title || location.hostname,
            referer: location.href,
            cookie: document.cookie || '',
            ua: navigator.userAgent,
            mime: item.hls ? 'application/x-mpegURL' : '',
            relay: relay,
        };
        // 后台按视频地址读 Cookie（含 httpOnly），比 document.cookie 全；失败就用现有的
        try {
            chrome.runtime.sendMessage({ type: 'cookies', url: item.url }, function (resp) {
                if (!chrome.runtime.lastError && resp && resp.cookie) {
                    payload.cookie = resp.cookie;
                }
                sendCast(payload, relay);
            });
        } catch (e) {
            sendCast(payload, relay);
        }
    }

    function sendCast(payload, relay) {
        try {
            chrome.runtime.sendMessage({ type: 'cast', payload: payload }, function (resp) {
                if (chrome.runtime.lastError) {
                    toast('扩展后台没响应：重新加载页面再试');
                    return;
                }
                if (resp && resp.ok) {
                    toast('已投屏到 ' + (resp.device || '电视') + (relay ? '（经平板中转）' : ''));
                } else if (resp && resp.error) {
                    toast('投屏失败：' + resp.error);
                } else {
                    toast('投屏失败：115pad 没有响应');
                }
            });
        } catch (e) {
            toast('投屏失败：' + (e && e.message ? e.message : e));
        }
    }

    // ---------------- 生命周期 ----------------

    listeners.push(function () { refreshLauncher(); });

    function boot() {
        if (!ensureHost()) {
            setTimeout(boot, 300);
            return;
        }
        scanPerformance();
        scanVideos();
        refreshLauncher();
        try {
            new MutationObserver(function () {
                scanVideos();
            }).observe(document.documentElement, { childList: true, subtree: true });
        } catch (e) { /* 忽略 */ }
        window.addEventListener('resize', function () {
            if (!panel) return;
            var rect = panel.getBoundingClientRect();
            applyPanelPos(rect.left, rect.top);
        });
    }

    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', boot, { once: true });
        setTimeout(boot, 1000);
    } else {
        boot();
    }
})();
