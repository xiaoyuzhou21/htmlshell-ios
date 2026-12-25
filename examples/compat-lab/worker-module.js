// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock — PolyForm Noncommercial 1.0.0
// Compat Lab module Worker fixture: imports the shared ESM fixture.
import { labAdd } from './module.js';
self.onmessage = function (e) {
  var d = e.data || {};
  self.postMessage({ type: 'add', result: labAdd(d.a, d.b) });
};
