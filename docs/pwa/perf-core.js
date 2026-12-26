// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
// PolyForm Noncommercial License 1.0.0 — personal use free, commercial use requires the author's written permission.
'use strict';
/*
 * perf-core.js — 性能/均衡/节能三档 + 智能温控降频纯逻辑（UMD）
 * 桌面（main/renderer）与 PWA（docs/pwa/perf-core.js）同文件两份，
 * 改一处须同步另一处，perf-test 断言两份逐字一致。
 *
 * 原则：
 * - 用户档位是上限：温控只能往下压（performance→balanced→energy），
 *   永不越过用户选择往上提；关掉智能温控立即回到用户档。
 * - 降频带迟滞：升压（更热）快、恢复慢（冷却持续 + 最小驻留），
 *   避免在阈值附近反复横跳造成忽快忽慢。
 * - 冻结后台窗格（自动挂起、丢页面内状态）只在用户自选节能，
 *   或温控压到最深一级时发生；均衡被轻压一档不冻结。
 * - 本模块不碰 Electron/DOM/存储：开关表、策略表、调速器状态机
 *   都是纯函数，宿主负责采样与执行。
 */
(function (global, factory) {
  const api = factory();
  if (typeof module !== 'undefined' && module.exports) module.exports = api;
  else global.StarDockPerfCore = api;
})(typeof self !== 'undefined' ? self : this, function () {
  const MODES = ['performance', 'balanced', 'energy'];
  const DEFAULT_MODE = 'balanced';

  function normalizeMode(v) {
    return MODES.indexOf(v) >= 0 ? v : DEFAULT_MODE;
  }

  /*
   * 策略表：宿主各子系统只读这里，不各自写死数字。
   * backgroundThrottling=false（性能档）= 后台窗格定时器/rAF 不节流，
   *   多开页面切走也全速跑，代价是发热耗电，用户显式选择才开。
   * blurPx/animations 只作用于宿主外壳 UI，不注入内容页（安全边界）。
   * freezeAfterMs=0 表示不自动冻结。
   * jsHeapMB=0 表示不设上限（Chromium 默认）；节能档封顶防单页吃爆内存，
   *   代价是超大页面更早 GC/可能 OOM 崩页——节能档的明示取舍。
   */
  const POLICIES = {
    performance: {
      backgroundThrottling: false,
      blurPx: 16, animations: true,
      bgSyncIntervalMs: 15000, watchDebounceMs: 120,
      freezeAfterMs: 0, freezeCheckMs: 30000,
      maxRunning: 8, maxPanes: 12, consoleMax: 500,
      virtualOverscanPx: 600, listPageSize: 100,
      preload: 'idle', catalogKeepAlive: true,
      sampleMs: 10000,
      diskCacheBytes: 512 * 1024 * 1024,
      rasterThreads: 4, zeroCopy: true, jsHeapMB: 0,
      renderBudgetMs: 12, paneThrottleMs: 0,
      serviceConcurrency: 32, serviceCacheBytes: 32 * 1024 * 1024,
      decisionCacheEntries: 1024, partitionCacheBytes: 16 * 1024 * 1024
    },
    balanced: {
      backgroundThrottling: true,
      blurPx: 10, animations: true,
      bgSyncIntervalMs: 30000, watchDebounceMs: 250,
      freezeAfterMs: 0, freezeCheckMs: 30000,
      maxRunning: 8, maxPanes: 12, consoleMax: 300,
      virtualOverscanPx: 400, listPageSize: 50,
      preload: 'none', catalogKeepAlive: true,
      sampleMs: 15000,
      diskCacheBytes: 256 * 1024 * 1024,
      rasterThreads: 2, zeroCopy: false, jsHeapMB: 0,
      renderBudgetMs: 8, paneThrottleMs: 1000,
      serviceConcurrency: 16, serviceCacheBytes: 16 * 1024 * 1024,
      decisionCacheEntries: 512, partitionCacheBytes: 8 * 1024 * 1024
    },
    energy: {
      backgroundThrottling: true,
      blurPx: 0, animations: false,
      bgSyncIntervalMs: 120000, watchDebounceMs: 1000,
      freezeAfterMs: 5 * 60 * 1000, freezeCheckMs: 30000,
      maxRunning: 4, maxPanes: 6, consoleMax: 200,
      virtualOverscanPx: 200, listPageSize: 25,
      preload: 'none', catalogKeepAlive: false,
      sampleMs: 30000,
      diskCacheBytes: 64 * 1024 * 1024,
      rasterThreads: 1, zeroCopy: false, jsHeapMB: 1024,
      renderBudgetMs: 4, paneThrottleMs: 5000,
      serviceConcurrency: 6, serviceCacheBytes: 4 * 1024 * 1024,
      decisionCacheEntries: 256, partitionCacheBytes: 2 * 1024 * 1024
    }
  };

  function policyFor(mode) {
    // 返回拷贝，调用方改字段不污染策略表
    return Object.assign({}, POLICIES[normalizeMode(mode)]);
  }

  /*
   * Electron/Chromium 启动开关（须在 app ready 前 appendSwitch；
   * 运行时改档不改变这组，重启后按新档生效，UI 明示）。
   * GPU 光栅化三档都开：把图块光栅化卸载到 GPU 通常比 CPU 光栅
   * 更省电，节能档靠减少光栅线程/缓存/堆上限降压，而不是关 GPU
   * 把活推回 CPU（那样更热）。不使用 ignore-gpu-blocklist：
   * 绕过驱动黑名单有崩溃风险，性能释放不拿稳定性换。
   * 返回 [[name, value|null], ...]
   */
  function electronSwitches(mode) {
    const p = policyFor(mode);
    const out = [
      ['enable-gpu-rasterization', null],
      ['num-raster-threads', String(p.rasterThreads)],
      ['disk-cache-size', String(p.diskCacheBytes)]
    ];
    if (p.zeroCopy) out.push(['enable-zero-copy', null]);
    if (p.jsHeapMB > 0) {
      out.push(['js-flags', '--max-old-space-size=' + p.jsHeapMB]);
    }
    return out;
  }

  /* 温控等级 0/1/2 把用户档往下压，不越界、不上提。 */
  function effectiveMode(userMode, level) {
    const idx = MODES.indexOf(normalizeMode(userMode));
    const lv = Math.max(0, Math.min(2, Math.floor(level) || 0));
    return MODES[Math.min(MODES.length - 1, idx + lv)];
  }

  function resolve(userMode, level) {
    const user = normalizeMode(userMode);
    const lv = Math.max(0, Math.min(2, Math.floor(level) || 0));
    const eff = effectiveMode(user, lv);
    return {
      userMode: user,
      effectiveMode: eff,
      level: lv,
      policy: policyFor(eff),
      // 冻结是破坏性动作（页面内状态丢失、恢复要重载）：
      // 只有用户自选节能，或温控压满两级，才允许自动冻结。
      freezeBackground: eff === 'energy' && (user === 'energy' || lv >= 2)
    };
  }

  /*
   * 温控调速器（纯状态机，宿主按 policy.sampleMs 喂样本）。
   * sample: { autoThermal, thermal, cpuPercent, onBattery }
   *   thermal: 'nominal'|'fair'|'serious'|'critical'|'unknown'
   *     （macOS powerMonitor.getCurrentThermalState；其它平台 unknown，
   *       PWA 用电量/长任务代理映射到同一组值，见 docs/pwa）
   *   cpuPercent: 全应用进程 CPU 合计，100 = 占满一核。
   * 升压规则：critical→2、serious→至少 1（立即）；
   *   CPU 持续高（≥180%，电池供电 ≥140%）3 个样本→1；
   *   CPU ≥280% 2 个样本→2。
   * 恢复规则：CPU <90% 且 thermal 不热，持续 4 个样本且距上次
   *   变化 ≥60s，才回退一级。样本缺失（cpuPercent 非数）不升不降。
   */
  const GOV = {
    hotCpu: 180, hotCpuOnBattery: 140, veryHotCpu: 280, coolCpu: 90,
    hotStreakNeeded: 3, veryHotStreakNeeded: 2, coolStreakNeeded: 4,
    minDwellMs: 60000
  };

  function governorInit() {
    return {
      level: 0, hotStreak: 0, veryHotStreak: 0, coolStreak: 0,
      lastChangeAt: 0, reason: 'off', cpuEwma: null
    };
  }

  function governorStep(state, sample, now) {
    const s = Object.assign(governorInit(), state || {});
    const t = typeof now === 'number' ? now : Date.now();
    const smp = sample || {};
    if (!smp.autoThermal) {
      if (s.level !== 0) { s.level = 0; s.lastChangeAt = t; }
      s.hotStreak = 0; s.veryHotStreak = 0; s.coolStreak = 0;
      s.reason = 'off';
      return s;
    }
    const thermal = smp.thermal || 'unknown';
    const cpu = typeof smp.cpuPercent === 'number' && isFinite(smp.cpuPercent)
      ? smp.cpuPercent : null;
    const hotAt = smp.onBattery ? GOV.hotCpuOnBattery : GOV.hotCpu;
    if (cpu !== null) {
      // EWMA 平滑（α=0.4）：单样本尖峰不拉高均值，持续负载均值
      // 先于 streak 计数触阈时可提前一档预判；无历史时以首样本播种。
      s.cpuEwma = s.cpuEwma === null || s.cpuEwma === undefined
        ? cpu : s.cpuEwma + 0.4 * (cpu - s.cpuEwma);
      s.hotStreak = cpu >= hotAt ? s.hotStreak + 1 : 0;
      s.veryHotStreak = cpu >= GOV.veryHotCpu ? s.veryHotStreak + 1 : 0;
      s.coolStreak = cpu < GOV.coolCpu ? s.coolStreak + 1 : 0;
    }
    let desired = 0;
    let reason = 'ok';
    if (thermal === 'critical') { desired = 2; reason = 'thermal-critical'; }
    else if (thermal === 'serious') { desired = 1; reason = 'thermal-serious'; }
    // 可选代理信号（PWA 无温度/CPU 接口时）：长任务持续占用或
    // 内存压力 critical 与 serious 同级；缺失时行为与旧版一致。
    if (desired < 1 && ((typeof smp.longTaskMs === 'number' &&
        smp.longTaskMs >= 2000) || smp.memoryPressure === 'critical')) {
      desired = 1; reason = 'longtask-pressure';
    }
    if (s.veryHotStreak >= GOV.veryHotStreakNeeded && desired < 2) {
      desired = 2; reason = 'cpu-very-hot';
    } else if (s.hotStreak >= GOV.hotStreakNeeded && desired < 1) {
      desired = 1; reason = smp.onBattery ? 'cpu-hot-battery' : 'cpu-hot';
    }
    if (desired > s.level) {
      s.level = desired;
      s.lastChangeAt = t;
      s.coolStreak = 0;
      s.reason = reason;
      return s;
    }
    if (s.level > 0) {
      const thermalCool = thermal !== 'serious' && thermal !== 'critical';
      if (thermalCool && cpu !== null && s.coolStreak >= GOV.coolStreakNeeded &&
          t - s.lastChangeAt >= GOV.minDwellMs) {
        s.level -= 1;
        s.lastChangeAt = t;
        s.coolStreak = 0;
        s.reason = s.level === 0 ? 'recovered' : 'cooling';
      } else if (desired > 0) {
        s.reason = reason;
      }
      // 否则保持原 reason（仍在降频中，等待冷却）
    } else {
      s.reason = 'ok';
    }
    return s;
  }

  /* 后台窗格是否该冻结（自动挂起）。LAN 绑定窗格永不自动冻结：
   * 它承载联机房间，冻结等于断房。 */
  function shouldFreeze(opts) {
    const o = opts || {};
    if (!o.freezeBackground || o.isActive || o.lanBound) return false;
    const after = o.freezeAfterMs || 0;
    if (!(after > 0)) return false;
    return (o.now - (o.lastActiveAt || 0)) >= after;
  }

  /*
   * 定时器/渲染合并器：同一 key 在一帧内多次 schedule 只执行最后
   * 一次，多个 key 合并到同一次帧回调。requestFrame 由宿主注入
   * （渲染层 rAF；无 rAF 环境可注入 setTimeout 包装）。
   * 高频事件（LAN peers、console 日志、resize）靠它把 N 次 DOM
   * 重排压成 1 次。
   */
  function createCoalescer(requestFrame) {
    const pending = new Map();
    let scheduled = false;
    const st = { scheduled: 0, coalesced: 0, flushed: 0, cancelled: 0 };
    function flush() {
      scheduled = false;
      const jobs = Array.from(pending.values());
      pending.clear();
      st.flushed += jobs.length;
      for (const fn of jobs) fn();
    }
    return {
      schedule(key, fn) {
        if (pending.has(key)) st.coalesced++;
        st.scheduled++;
        pending.set(key, fn);
        if (!scheduled) {
          scheduled = true;
          requestFrame(flush);
        }
      },
      cancel(key) {
        if (pending.delete(key)) st.cancelled++;
      },
      clear() { st.cancelled += pending.size; pending.clear(); },
      flush: flush,
      pendingCount: function () { return pending.size; },
      stats: function () { return Object.assign({}, st); }
    };
  }

  /*
   * 渲染管线：合并（同 key 只跑最后一次）+ 优先级车道
   * （critical>normal>low）+ 帧预算时间切片（超预算的低优先
   * 任务顺延下一帧，不阻塞输入）+ 窗格冻结（freezePane 后该
   * 窗格的 normal/low 任务只排队不执行，thaw 后合并跑一次；
   * critical 永不冻结，保证关闭/激活等控制动作即时）。
   * schedule(key, fn, priority, paneId)；key 建议 'paneId:kind'。
   * now/requestFrame 由宿主注入（rAF + performance.now）。
   */
  function createRenderPipeline(opts) {
    const o = opts || {};
    const requestFrame = o.requestFrame || function (cb) { return setTimeout(cb, 16); };
    const now = o.now || function () { return Date.now(); };
    let budgetMs = o.budgetMs > 0 ? o.budgetMs : 8;
    const pending = new Map(); // key -> {fn, lane, paneId}，单表保调度 O(1)
    const frozenPanes = new Set();
    let frameQueued = false;
    const st = { scheduled: 0, coalesced: 0, ran: 0, deferred: 0,
                 frozenHeld: 0, cancelled: 0, frames: 0 };
    function queueFrame() {
      if (!frameQueued) { frameQueued = true; requestFrame(flush); }
    }
    function schedule(key, fn, priority, paneId) {
      if (pending.has(key)) st.coalesced++;
      st.scheduled++;
      pending.set(key, { fn: fn,
        lane: (priority === 'critical' || priority === 'low') ? priority : 'normal',
        paneId: paneId || null });
      queueFrame();
    }
    function flush() {
      frameQueued = false;
      st.frames++;
      const deadline = now() + budgetMs;
      for (const laneName of ['critical', 'normal', 'low']) {
        for (const entry of Array.from(pending.entries())) {
          const key = entry[0], job = entry[1];
          if (job.lane !== laneName || pending.get(key) !== job) continue;
          if (laneName !== 'critical' && job.paneId &&
              frozenPanes.has(job.paneId)) { st.frozenHeld++; continue; }
          if (laneName !== 'critical' && now() >= deadline) {
            st.deferred++; queueFrame(); return;
          }
          pending.delete(key);
          st.ran++;
          job.fn();
        }
      }
      // 仍有被冻结任务时不空转排帧，thaw 时再排
      if (pending.size > 0) {
        let runnable = false;
        for (const job of pending.values()) {
          if (job.lane === 'critical' || !job.paneId ||
              !frozenPanes.has(job.paneId)) { runnable = true; break; }
        }
        if (runnable) queueFrame();
      }
    }
    return {
      schedule: schedule,
      flush: flush,
      cancel(key) { if (pending.delete(key)) st.cancelled++; },
      freezePane(paneId) { if (paneId) frozenPanes.add(paneId); },
      thawPane(paneId) {
        if (paneId && frozenPanes.delete(paneId)) queueFrame();
      },
      isFrozen(paneId) { return frozenPanes.has(paneId); },
      setBudgetMs(ms) { if (ms > 0) budgetMs = ms; },
      pendingCount() { return pending.size; },
      stats() {
        return Object.assign({}, st, { frozenPanes: frozenPanes.size,
          pending: pending.size, budgetMs: budgetMs });
      }
    };
  }

  /*
   * 窗格节流判定（纯函数）：活跃窗格永不节流；LAN 绑定不节流
   * （联机房间心跳）；其余后台窗格按策略 paneThrottleMs 给出
   * 宿主应施加的最小唤醒间隔（0=不节流，性能档）。
   */
  function paneThrottle(opts) {
    const o = opts || {};
    if (o.isActive || o.lanBound) return { throttled: false, intervalMs: 0 };
    const ms = Math.max(0, o.paneThrottleMs || 0);
    return { throttled: ms > 0, intervalMs: ms };
  }

  /*
   * 温控采样自适应间隔：凉爽稳定时拉长（省采样开销本身），
   * 已降频时缩短（更快感知冷却/恶化）。下限 5s、上限 60s，
   * 恒为策略 sampleMs 的 0.5x~2x，不改变调速器判定语义。
   */
  function nextSampleMs(state, policy) {
    const base = (policy && policy.sampleMs) || 15000;
    const s = state || {};
    let ms = base;
    if (s.level > 0) ms = Math.floor(base / 2);
    else if ((s.coolStreak || 0) >= 4) ms = base * 2;
    return Math.max(5000, Math.min(60000, ms));
  }

  /* 增量列表窗口（PWA 已保存列表）：返回本轮应渲染条数与是否还有更多。 */
  function listWindow(total, shown, pageSize) {
    const t = Math.max(0, Math.floor(total) || 0);
    const size = Math.max(1, Math.floor(pageSize) || 50);
    const s = Math.min(t, Math.max(size, Math.floor(shown) || size));
    return { renderCount: s, hasMore: s < t, nextShown: Math.min(t, s + size) };
  }

  return {
    MODES: MODES, DEFAULT_MODE: DEFAULT_MODE,
    normalizeMode: normalizeMode, policyFor: policyFor,
    electronSwitches: electronSwitches,
    effectiveMode: effectiveMode, resolve: resolve,
    GOV: GOV, governorInit: governorInit, governorStep: governorStep,
    shouldFreeze: shouldFreeze,
    createCoalescer: createCoalescer, listWindow: listWindow,
    createRenderPipeline: createRenderPipeline,
    paneThrottle: paneThrottle, nextSampleMs: nextSampleMs
  };
});
