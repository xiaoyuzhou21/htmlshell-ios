// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock — PolyForm Noncommercial 1.0.0
// Compat Lab import.meta.url fixture: the Vite/webpack asset pattern
// new URL('./asset', import.meta.url) resolved relative to the module,
// not the page. BLD-11 fetches the resolved URL and checks the content.
export const LAB_DATA_URL = new URL('./data.json', import.meta.url).href;
export const LAB_MODULE_URL = import.meta.url;
