/**
 * 页面主世界（MAIN world）注入：
 * 把页面自己发起的媒体请求地址 postMessage 交给隔离世界的 content.js（那边才有 chrome.* API）。
 *
 * 为什么必须单独一个 MAIN 世界的脚本：扩展的普通 content script 跑在隔离环境里，
 * 改 window.fetch / XMLHttpRequest 影响不到页面本身，抓不到 hls.js 拉播放列表的请求。
 * 这个脚本由浏览器直接注入（不受页面 CSP 限制）。
 */
(function () {
    'use strict';

    var MEDIA_RE = /\.(m3u8|mp4|m4v|mkv|webm|flv)(?=$|[?#])/i;

    function post(raw) {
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
        try {
            window.postMessage({ __pc115: 1, url: clean }, '*');
        } catch (e) { /* 忽略 */ }
    }

    try {
        var origFetch = window.fetch;
        if (typeof origFetch === 'function') {
            window.fetch = function (input) {
                try {
                    var u = typeof input === 'string' ? input : (input && input.url);
                    if (u) post(u);
                } catch (e) { /* 忽略 */ }
                return origFetch.apply(this, arguments);
            };
        }
    } catch (e) { /* 忽略 */ }

    try {
        var origOpen = XMLHttpRequest.prototype.open;
        XMLHttpRequest.prototype.open = function (method, url) {
            try { post(url); } catch (e) { /* 忽略 */ }
            return origOpen.apply(this, arguments);
        };
    } catch (e) { /* 忽略 */ }

})();
