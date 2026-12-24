/**
 * 115Pad 网页投屏扩展的后台（MV3 service worker）。
 *
 * content.js 跑在隔离世界，拿不到 httpOnly Cookie、也不方便跨域 HEAD，所以这三件事都放到这里：
 * 1. meta：读 HLS 播放列表（分辨率/码率/时长）或 HEAD 文件拿 Content-Length；
 * 2. cookies：chrome.cookies 读取**会和浏览器一样发给这个视频地址**的 Cookie（含 httpOnly）；
 * 3. cast：把地址 POST 给 115pad 本机接口（127.0.0.1:47891），投给电视。
 *
 * host_permissions 是 <all_urls>：跨域请求（含 http 回环地址）不受 CORS / 混合内容限制。
 */

'use strict';

var PORT = 47891;
var CAST_URL = 'http://127.0.0.1:' + PORT + '/cast';
chrome.runtime.onMessage.addListener(function (msg, sender, sendResponse) {
    if (!msg || !msg.type) return false;
    if (msg.type === 'meta') {
        readMeta(msg.url, !!msg.hls).then(sendResponse).catch(function () {
            sendResponse({});
        });
        return true;
    }
    if (msg.type === 'cookies') {
        readCookies(msg.url).then(sendResponse).catch(function () {
            sendResponse({ cookie: '' });
        });
        return true;
    }
    if (msg.type === 'cast') {
        postJson(CAST_URL, msg.payload).then(sendResponse).catch(function (e) {
            sendResponse({ ok: false, error: String((e && e.message) || e) });
        });
        return true;
    }
    if (msg.type === 'ping') {
        fetch('http://127.0.0.1:' + PORT + '/ping', { cache: 'no-store' })
            .then(function (r) { sendResponse({ ok: r.ok }); })
            .catch(function () { sendResponse({ ok: false }); });
        return true;
    }
    return false;
});

/** 读一条候选的补充信息；拿不到就返回空对象（不影响投屏） */
async function readMeta(url, hls) {
    if (!url || !/^https?:/i.test(url)) return {};
    if (hls) return readHls(url);
    try {
        var resp = await fetch(url, { method: 'HEAD', credentials: 'include', cache: 'no-store' });
        if (!resp.ok) return {};
        var len = parseInt(resp.headers.get('content-length') || '0', 10);
        var range = resp.headers.get('content-range') || '';
        var total = 0;
        var slash = range.indexOf('/');
        if (slash >= 0) total = parseInt(range.substring(slash + 1), 10);
        if (!total && isFinite(len) && len > 0) total = len;
        return total > 0 ? { size: total } : {};
    } catch (e) {
        return {};
    }
}

/** 主播放列表取最高分辨率/码率，媒体列表累加 #EXTINF 得到时长 */
async function readHls(url) {
    try {
        var resp = await fetch(url, { credentials: 'include', cache: 'no-store' });
        if (!resp.ok) return {};
        var text = await resp.text();
        if (text.indexOf('#EXTM3U') < 0) return {};
        var maxW = 0;
        var maxH = 0;
        var maxBw = 0;
        var variants = 0;
        var total = 0;
        var lines = text.split(/\r?\n/);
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
        var out = {};
        if (maxH > 0) out.res = maxW + '×' + maxH;
        if (variants > 1) out.note = '多码率';
        if (variants === 0 && total > 0) out.dur = total;
        if (maxBw > 0) out.bw = maxBw;
        return out;
    } catch (e) {
        return {};
    }
}

/** 按视频地址取 Cookie（httpOnly 也能拿到）；空数组/失败返回空串 */
async function readCookies(url) {
    try {
        var cookies = await chrome.cookies.getAll({ url: url });
        if (!cookies || !cookies.length) return { cookie: '' };
        return {
            cookie: cookies.map(function (c) {
                return c.name + '=' + c.value;
            }).join('; '),
        };
    } catch (e) {
        return { cookie: '' };
    }
}

/**
 * 投给 115pad 本机接口（/cast）；返回 {ok, device} 或 {ok:false, error}。
 */
async function postJson(url, payload) {
    var resp = await fetch(url, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(payload || {}),
        cache: 'no-store',
    });
    var text = await resp.text();
    var body = null;
    try {
        body = JSON.parse(text);
    } catch (e) { /* 忽略 */ }
    if (body && typeof body.ok === 'boolean') return body;
    return { ok: false, error: '115pad 返回异常（HTTP ' + resp.status + '）' };
}
