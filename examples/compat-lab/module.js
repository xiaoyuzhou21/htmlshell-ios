// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock — PolyForm Noncommercial 1.0.0
// Compat Lab ESM fixture: static import + dynamic import + module worker share this.
export const LAB_MODULE_VALUE = 'esm-ok';
export function labAdd(a, b) { return a + b; }
export default { value: LAB_MODULE_VALUE, add: labAdd };
