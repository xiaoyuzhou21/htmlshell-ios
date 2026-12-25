// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock — PolyForm Noncommercial 1.0.0
// Compat Lab classic Worker fixture: echo + compute round-trip.
self.onmessage = function (e) {
  var d = e.data || {};
  if (d.type === 'add') self.postMessage({ type: 'add', result: d.a + d.b });
  else self.postMessage({ type: 'echo', result: String(d.value || '') });
};
