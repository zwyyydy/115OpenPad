'use strict';

(function () {
    var status = document.getElementById('status');
    fetch('http://127.0.0.1:47891/ping', { cache: 'no-store' })
        .then(function (r) { return r.ok ? r.json() : null; })
        .then(function (body) {
            if (body && body.ok) {
                status.textContent = '115pad：在线';
                status.className = 'ok';
            } else {
                status.textContent = '115pad：接口异常';
                status.className = 'bad';
            }
        })
        .catch(function () {
            status.textContent = '115pad：没在运行（先打开一次，保持后台）';
            status.className = 'bad';
        });
})();
