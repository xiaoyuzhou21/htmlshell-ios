// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock — PolyForm Noncommercial 1.0.0
// Compat Lab worker-fetch fixture: a Worker fetching a local file
// relative to its own script URL (offline data loading pattern). WRK-06.
self.onmessage = function () {
  fetch('data.json')
    .then(function (r) { return r.json(); })
    .then(function (j) { self.postMessage({ ok: j.ok === true }); })
    .catch(function (e) {
      self.postMessage({ ok: false, error: String(e && e.message || e) });
    });
};
