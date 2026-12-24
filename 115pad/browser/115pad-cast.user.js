// ==UserScript==
// @name         115Pad 网页投屏
// @namespace    com.open115.pad
// @version      0.4.0
// @description  抓取网页里的视频地址（m3u8/mp4），显示分辨率/体积，一键投到电视
// @match        *://*/*
// @run-at       document-start
// @grant        GM_xmlhttpRequest
// @grant        GM_getValue
// @grant        GM_setValue
// @grant        GM_cookie
// @grant        unsafeWindow
// @connect      127.0.0.1
// @connect      *
// ==/UserScript==

/*
 * 用法：
 * 1. 平板装 Tampermonkey（Edge Canary 的扩展页里能搜到），新建脚本，把这份内容整段粘贴保存；
 *    第一次投屏时 Tampermonkey 会问「是否允许连接到 127.0.0.1 / 其他域」→ 允许（后者是用来读文件大小的）；
 *    如果脚本里读不到 Cookie，去 Tampermonkey 设置里把 **Cookies** 权限打开（GM_cookie）；
 * 2. 网页开始播放后，右侧会浮出「投屏 · N」按钮 → 点开 → 选一个 m3u8/mp4 → 投屏。
 *    （需要 115pad 开着并至少投过一次屏）
 *
 * 说明：
 * - 抓的是**真实网络请求**（hook fetch/XHR + performance 记录），所以 blob:/MSE 播放器也能抓到背后的 m3u8；
 * - 列表里会异步补上 **分辨率 / 体积 / 时长**（HLS 读播放列表，普通文件用 HEAD 读 Content-Length；
 *   有些服务器不给这些信息，就只显示地址）；
 * - 面板可以**拖动**（按住标题栏），列表可上下滑动；
 * - Cookie：优先用 GM_cookie 按**视频地址**读（含 httpOnly，等于浏览器会发给这个地址的那份）；
 *   拿不到时退回 document.cookie（httpOnly 读不到，强鉴权 CDN 可能 403）；
 * - 默认直拉（电视自己访问该地址，平板不用保活）。电视打不开/需要代理时，勾「经平板中转」
 *   （HLS 也可以中转），此时平板要保持在后台。
 */

(function () {
    'use strict';

    var PORT = 47891;
    var KEY_RELAY = 'pc115_relay';
    var KEY_PANEL_POS = 'pc115_panel_pos';

    // ---------------- 抓地址 ----------------

    /** 只认这些扩展名；.ts/.m4s 是 HLS 分片，抓 m3u8 就够了，别把列表刷满 */
    var MEDIA_RE = /\.(m3u8|mp4|m4v|mkv|webm|flv)(?=$|[?#])/i;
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

    // document-start 就挂上：hls.js 用 fetch 拉播放列表，早于脚本加载的请求由 performance 补。
    // 注意：带了 @grant 的油猴脚本默认跑在隔离环境，hook 必须挂在 unsafeWindow（页面真正的 window）
    // 上才拦得到页面自己的请求；拿不到 unsafeWindow 时退回 window（至少 performance 那条路还能用）。
    var pageWin = window;
    try {
        if (typeof unsafeWindow !== 'undefined' && unsafeWindow) pageWin = unsafeWindow;
    } catch (e) { /* 忽略 */ }

    try {
        var origFetch = pageWin.fetch;
        if (typeof origFetch === 'function') {
            pageWin.fetch = function (input) {
                try {
                    var u = typeof input === 'string' ? input : (input && input.url);
                    if (u) add(u);
                } catch (e) { /* 忽略 */ }
                return origFetch.apply(this, arguments);
            };
        }
    } catch (e) { /* 忽略 */ }

    try {
        var origOpen = pageWin.XMLHttpRequest.prototype.open;
        pageWin.XMLHttpRequest.prototype.open = function (method, url) {
            try { add(url); } catch (e) { /* 忽略 */ }
            return origOpen.apply(this, arguments);
        };
    } catch (e) { /* 忽略 */ }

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

    // ---------------- 列表信息（分辨率 / 体积 / 时长） ----------------

    /**
     * url -> {text}：列表第二行的显示文本。
     * 不放到 found 里：那是"有没有这个地址"的事实，这里的只是补充信息，可能永远拿不到。
     */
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

    /** 正在播的 <video> 如果就是这个地址：分辨率/时长是现成的，最准 */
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

    /** 取一段文本里的响应头（Tampermonkey 给的是 CRLF 字符串） */
    function headerOf(headers, key) {
        if (!headers) return '';
        var lines = String(headers).split(/\r?\n/);
        var want = key.toLowerCase() + ':';
        for (var i = 0; i < lines.length; i++) {
            var line = lines[i];
            if (line.toLowerCase().indexOf(want) === 0) {
                return line.substring(want.length).trim();
            }
        }
        return '';
    }

    function parseHlsPlaylist(text) {
        var out = { res: '', dur: 0, note: '', extra: '' };
        var maxW = 0;
        var maxH = 0;
        var maxBw = 0;
        var variants = 0;
        var total = 0;
        var lines = String(text).split(/\r?\n/);
        for (var i = 0; i < lines.length; i++) {
            var line = lines[i].trim();
            if (line.indexOf('#EXT-X-STREAM-INF:') === 0) {
                variants++;
                var m = /RESOLUTION=(\d+)x(\d+)/i.exec(line);
                if (m) {
                    var w = parseInt(m[1], 10);
                    var h = parseInt(m[2], 10);
                    if (h > maxH || (h === maxH && w > maxW)) {
                        maxH = h;
                        maxW = w;
                    }
                }
                var b = /BANDWIDTH=(\d+)/i.exec(line);
                if (b) maxBw = Math.max(maxBw, parseInt(b[1], 10));
            } else if (line.indexOf('#EXTINF:') === 0) {
                var d = parseFloat(line.substring(8));
                if (isFinite(d)) total += d;
            }
        }
        if (maxH > 0) out.res = fmtRes(maxW, maxH);
        if (variants > 1) out.note = '多码率';
        if (variants === 0 && total > 0) out.dur = total;
        if (maxBw > 0) {
            out.extra = maxBw >= 1000000
                ? (maxBw / 1000000).toFixed(1) + ' Mbps'
                : Math.round(maxBw / 1000) + ' kbps';
        }
        return out;
    }

    /**
     * 读一条候选的补充信息。
     * - HLS：GET 播放列表（几 KB），主列表拿最高分辨率/码率，媒体列表累加 #EXTINF 得到时长；
     * - 普通文件：HEAD 读 Content-Length（有些 CDN 不给，就只显示分辨率/地址）。
     * 全部 GM 请求：跨域不受 CORS 限制；失败就当没有信息，不影响投屏。
     */
    function fetchMeta(item, done) {
        var vm = videoMetaFor(item.url);
        var videoParts = [];
        if (vm) {
            if (vm.w && vm.h) videoParts.push(fmtRes(vm.w, vm.h));
            if (vm.dur > 0) videoParts.push('时长 ' + fmtDur(vm.dur));
        }
        var finish = function (extraParts) {
            var parts = videoParts.concat(extraParts).filter(function (x) { return !!x; });
            var text = parts.join(' · ');
            meta.set(item.url, { text: text });
            done();
        };
        try {
            if (item.hls) {
                GM_xmlhttpRequest({
                    method: 'GET',
                    url: item.url,
                    timeout: 8000,
                    onload: function (resp) {
                        var text = resp.responseText || '';
                        if (text.indexOf('#EXTM3U') < 0) return finish([]);
                        var h = parseHlsPlaylist(text);
                        var parts = [];
                        if (h.res) parts.push(h.res);
                        if (h.note) parts.push(h.note);
                        if (h.extra) parts.push(h.extra);
                        if (h.dur > 0) parts.push('时长 ' + fmtDur(h.dur));
                        finish(parts);
                    },
                    onerror: function () { finish([]); },
                    ontimeout: function () { finish([]); },
                });
                return;
            }
            GM_xmlhttpRequest({
                method: 'HEAD',
                url: item.url,
                timeout: 8000,
                onload: function (resp) {
                    var length = parseInt(headerOf(resp.responseHeaders, 'content-length'), 10);
                    var range = headerOf(resp.responseHeaders, 'content-range'); // 有的 CDN HEAD 也回这个
                    var total = 0;
                    if (range && range.indexOf('/') >= 0) {
                        total = parseInt(range.substring(range.indexOf('/') + 1), 10);
                    }
                    if (!total && isFinite(length) && length > 0) total = length;
                    var parts = [];
                    if (total > 0) parts.push(fmtSize(total));
                    finish(parts);
                },
                onerror: function () { finish([]); },
                ontimeout: function () { finish([]); },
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
    var relayOn = false;
    try { relayOn = !!GM_getValue(KEY_RELAY, false); } catch (e) { /* 忽略 */ }

    /** 面板位置（拖动后保存，下次打开还在原处）；null = 默认靠右居中 */
    function loadPanelPos() {
        try {
            var raw = GM_getValue(KEY_PANEL_POS, '');
            if (!raw) return null;
            var parts = String(raw).split(',');
            var x = parseInt(parts[0], 10);
            var y = parseInt(parts[1], 10);
            if (isFinite(x) && isFinite(y)) return { x: x, y: y };
        } catch (e) { /* 忽略 */ }
        return null;
    }

    function savePanelPos(x, y) {
        try { GM_setValue(KEY_PANEL_POS, x + ',' + y); } catch (e) { /* 忽略 */ }
    }

    function ensureHost() {
        if (host && host.isConnected) return true;
        var root = document.documentElement || document.body;
        if (!root) return false;
        // 宿主铺满整个视口、自身不接收事件：里面的按钮/面板各自 pointer-events:auto。
        // 这样面板可以用 left/top 直接拖，不会被 host 的 transform 影响定位。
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

        // 标题栏 = 拖动把手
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
            try { GM_setValue(KEY_RELAY, relayOn); } catch (e) { /* 忽略 */ }
        });
        relayRow.appendChild(relayBox);
        relayRow.appendChild(el('span', null, '经平板中转（电视打不开 / 需要代理时）'));
        foot.appendChild(relayRow);
        foot.appendChild(el('div', { color: 'rgba(255,255,255,.35)', fontSize: '11px', lineHeight: '1.5' },
            '默认电视直拉，平板不用保活。HLS 也可以中转；需要 httpOnly Cookie 的站可能 403。'));
        panel.appendChild(foot);
        shadow.appendChild(panel);

        shadow.appendChild(toastBox = el('div', {
            position: 'absolute', left: '50%', bottom: '34px', transform: 'translateX(-50%)',
            maxWidth: '80vw', background: 'rgba(18,18,22,.97)', color: '#fff',
            borderRadius: '10px', padding: '9px 14px', fontSize: '12px',
            lineHeight: '1.5', display: 'none', boxShadow: '0 8px 30px rgba(0,0,0,.45)',
            pointerEvents: 'none', fontFamily: 'system-ui,-apple-system,sans-serif',
        }));

        var saved = loadPanelPos();
        if (saved) applyPanelPos(saved.x, saved.y);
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
        var x = ev.clientX - drag.dx;
        var y = ev.clientY - drag.dy;
        applyPanelPos(x, y);
        ev.preventDefault();
    }

    function onHeaderPointerUp(ev) {
        if (!drag || ev.pointerId !== drag.id) return;
        drag = null;
        try { ev.currentTarget.releasePointerCapture(ev.pointerId); } catch (e) { /* 忽略 */ }
        var rect = panel.getBoundingClientRect();
        savePanelPos(Math.round(rect.left), Math.round(rect.top));
    }

    /** 绝对定位摆面板（clamp 在视口内），并清掉默认的 right/transform */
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
            var saved = loadPanelPos();
            if (saved) applyPanelPos(saved.x, saved.y);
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
            // 只给前 20 条读信息：再多也没人一条条比，别把站点/CDN 打一遍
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

    /**
     * 按**视频地址**取 Cookie（含 httpOnly）：GM_cookie 返回的就是浏览器会发给这个地址的那一份。
     * 拿不到（Tampermonkey 没给 Cookie 权限 / 该地址本来没 Cookie）时退回 document.cookie。
     */
    function collectCookies(mediaUrl, done) {
        var fallback = document.cookie || '';
        try {
            if (typeof GM_cookie !== 'undefined' && GM_cookie && typeof GM_cookie.list === 'function') {
                GM_cookie.list({ url: mediaUrl }, function (cookies, err) {
                    if (err || !cookies || !cookies.length) {
                        done(fallback);
                        return;
                    }
                    var text = cookies.map(function (c) {
                        return c.name + '=' + c.value;
                    }).join('; ');
                    done(text || fallback);
                });
                return;
            }
        } catch (e) { /* 忽略，走 document.cookie */ }
        done(fallback);
    }

    function castItem(item) {
        var relay = relayOn;
        toast('正在投…');
        collectCookies(item.url, function (cookie) {
            sendCast({
                url: item.url,
                title: document.title || location.hostname,
                referer: location.href,
                cookie: cookie,
                ua: navigator.userAgent,
                mime: item.hls ? 'application/x-mpegURL' : '',
                relay: relay,
            }, relay);
        });
    }

    function sendCast(payload, relay) {
        try {
            GM_xmlhttpRequest({
                method: 'POST',
                url: 'http://127.0.0.1:' + PORT + '/cast',
                headers: { 'Content-Type': 'application/json' },
                data: JSON.stringify(payload),
                timeout: 25000,
                onload: function (resp) {
                    var body = null;
                    try { body = JSON.parse(resp.responseText); } catch (e) { /* 忽略 */ }
                    if (body && body.ok) {
                        toast('已投屏到 ' + (body.device || '电视') + (relay ? '（经平板中转）' : ''));
                    } else if (body && body.error) {
                        toast('投屏失败：' + body.error);
                    } else {
                        toast('投屏失败：115pad 返回异常（HTTP ' + resp.status + '）');
                    }
                },
                onerror: function () {
                    // GM 请求被挡（某些内置用户脚本引擎不放行回环地址）→ 用标签页 GET 兜底
                    if (!sendViaTab(payload)) {
                        toast('连不上 115pad：先打开一次 115pad（保持后台）');
                    }
                },
                ontimeout: function () {
                    if (!sendViaTab(payload)) {
                        toast('投屏超时：检查 115pad 是否还在运行');
                    }
                },
            });
        } catch (e) {
            if (!sendViaTab(payload)) {
                toast('投屏失败：' + (e && e.message ? e.message : e));
            }
        }
    }

    /**
     * 兜底投递：把请求拼成 GET 参数、在新标签页打开本机接口（顶层导航不受 CORS/混合内容限制）。
     * 只在不支持 GM 请求、或 GM 被拦时用；正常环境（Tampermonkey）走上面的 POST，不会开新标签。
     * [path] 默认 /cast（投屏），本机播放传 /play。
     */
    function sendViaTab(payload) {
        try {
            var parts = [
                'url=' + encodeURIComponent(payload.url),
                'title=' + encodeURIComponent(payload.title || ''),
                'referer=' + encodeURIComponent(payload.referer || ''),
                'ua=' + encodeURIComponent(payload.ua || ''),
                'mime=' + encodeURIComponent(payload.mime || ''),
            ];
            if (payload.relay) parts.push('relay=1');
            var withCookie = parts.concat(['cookie=' + encodeURIComponent(payload.cookie || '')]);
            var qs = (withCookie.join('&').length <= 1800 ? withCookie : parts).join('&');
            var target = 'http://127.0.0.1:' + PORT + '/cast?' + qs;
            var w = null;
            try {
                w = window.open(target, '_blank');
            } catch (e) { /* 忽略 */ }
            if (!w) {
                try { location.href = target; } catch (e) { /* 忽略 */ }
            }
            toast('已用新标签页发送投屏（这个浏览器不放行后台请求）');
            return true;
        } catch (e) {
            return false;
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
        setTimeout(boot, 1000); // DOMContentLoaded 被站点拦下时的兜底（ensureHost 自己会重试）
    } else {
        boot();
    }
})();
