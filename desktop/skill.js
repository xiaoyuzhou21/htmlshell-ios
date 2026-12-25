// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
// PolyForm Noncommercial License 1.0.0 — personal use free, commercial use requires the author's written permission.
'use strict';
/*
 * skill.js — Skill 中心纯逻辑（UMD：渲染层全局 StarDockSkill +
 * Node 主进程/自测 require）。规范见 docs/skill-center.md。
 * 只做数据与解析：内置列表、安装/分享文案、深链解析、
 * .stardock-skill 包解析（manifest + SKILL.md）。不执行包内代码。
 */
(function (global) {
  var REPO = 'https://github.com/xiaoyuzhou21/htmlshell-ios';
  var LIMITS = {
    maxEntries: 200,
    maxTotalBytes: 10 * 1024 * 1024,
    maxManifestBytes: 64 * 1024,
    maxMarkdownBytes: 512 * 1024
  };

  var BUILTIN = [
    {
      id: 'stardock-mobile', platform: 'mobile',
      nameZh: '星坞手机端 Skill', nameEn: 'StarDock Mobile Skill',
      descZh: '在手机上跟 AI 说一句话，写好 HTML 并导入星坞验收（iOS / Android）。',
      descEn: 'Write HTML with your AI on the phone and import it into StarDock (iOS / Android).',
      triggerZh: '星坞 / 在手机上写 HTML', triggerEn: 'StarDock / writing HTML on my phone'
    },
    {
      id: 'stardock-desktop', platform: 'desktop',
      nameZh: '星坞电脑端 Skill', nameEn: 'StarDock Desktop Skill',
      descZh: '电脑版安装、开发预览、发送到手机与局域网联机（Mac / Windows）。',
      descEn: 'Desktop install, dev preview, send-to-phone and LAN multiplayer (Mac / Windows).',
      triggerZh: '星坞电脑版 / 把页面推到手机', triggerEn: 'StarDock desktop / pushing a page to my phone'
    }
  ];

  function builtinById(id) {
    for (var i = 0; i < BUILTIN.length; i++) {
      if (BUILTIN[i].id === id) return BUILTIN[i];
    }
    return null;
  }
  function repoSkillUrl(id) {
    return REPO + '/blob/main/skills/' + id + '/SKILL.md';
  }
  function deepLink(id) { return 'stardock://skill/' + id; }

  /* 一键复制的安装指令：粘贴给 AI 助手即可。lang: 'zh' | 'en'。 */
  function installText(skill, lang) {
    var url = repoSkillUrl(skill.id);
    if (lang === 'en') {
      return 'Please install the ' + skill.nameEn + ' (' + skill.id + ') for me: open ' +
        url + ' , save its contents as a skill named ' + skill.id +
        ' (SKILL.md), and follow it whenever I mention ' + skill.triggerEn +
        '. Deep link: ' + deepLink(skill.id);
    }
    return '请帮我安装' + skill.nameZh + '（' + skill.id + '）：打开 ' + url +
      ' ，把内容保存为名为 ' + skill.id + ' 的 Skill（SKILL.md），之后我提到' +
      skill.triggerZh + '时按它执行。深链：' + deepLink(skill.id);
  }

  /* 一键分享文案（手机系统分享 / 桌面复制）。 */
  function shareText(skill, lang) {
    var url = repoSkillUrl(skill.id);
    if (lang === 'en') {
      return skill.nameEn + ' (' + skill.id + '): ' + skill.descEn +
        '\nSkill page: ' + url + '\nOpen in StarDock: ' + deepLink(skill.id) +
        '\nInstall: ' + installText(skill, lang);
    }
    return skill.nameZh + '（' + skill.id + '）：' + skill.descZh +
      '\nSkill 页：' + url + '\n在星坞中打开：' + deepLink(skill.id) +
      '\n安装指令：' + installText(skill, lang);
  }

  /*
   * stardock://skill/<id> 或 stardock://skill?id=<id>。
   * 返回 {id}（id 可为未知值，调用方打开列表并提示）；
   * 不是 skill 深链返回 null。
   */
  function parseSkillDeepLink(raw) {
    if (typeof raw !== 'string') return null;
    var s = raw.trim();
    var ws = s.search(/\s/);
    if (ws >= 0) s = s.slice(0, ws);
    var m = /^stardock\d*:\/\/skill(?:\/([^/?#]+))?(?:\?([^#]*))?$/i.exec(s);
    if (!m) return null;
    var id = m[1] ? safeDecode(m[1]) : '';
    if (!id && m[2]) {
      var pairs = m[2].split('&');
      for (var i = 0; i < pairs.length; i++) {
        var eq = pairs[i].indexOf('=');
        var k = eq >= 0 ? pairs[i].slice(0, eq) : pairs[i];
        if (k.toLowerCase() === 'id' && eq >= 0) {
          id = safeDecode(pairs[i].slice(eq + 1));
          break;
        }
      }
    }
    return { id: id.toLowerCase() };
  }
  function safeDecode(s) {
    try { return decodeURIComponent(s.replace(/\+/g, ' ')); }
    catch (e) { return s; }
  }

  function isSkillFileName(name) {
    return typeof name === 'string' &&
      /\.stardock-skill$/i.test(name.trim());
  }

  function platformLabel(platform, lang) {
    var p = String(platform || 'all').toLowerCase();
    if (lang === 'en') {
      return p === 'mobile' ? 'Mobile (iOS / Android)'
        : p === 'desktop' ? 'Desktop (Mac / Windows)' : 'All platforms';
    }
    return p === 'mobile' ? '手机（iOS / Android）'
      : p === 'desktop' ? '电脑（Mac / Windows）' : '全平台';
  }

  /* manifest 对象校验/归一化；失败抛 Error（中文原因，UI 直接展示）。 */
  function normalizeManifest(obj) {
    if (!obj || typeof obj !== 'object' || Array.isArray(obj)) {
      throw new Error('manifest.json 不是 JSON 对象');
    }
    if (obj.format !== 'stardock-skill') {
      throw new Error('不是 .stardock-skill 包（manifest.format 应为 stardock-skill）');
    }
    if (obj.formatVersion !== 1) {
      throw new Error('不支持的 Skill 包格式版本（formatVersion=' +
        String(obj.formatVersion) + '），请升级星坞后重试');
    }
    var name = typeof obj.name === 'string' ? obj.name.trim() : '';
    if (!name) throw new Error('manifest.json 缺少 name');
    var platform = 'all';
    if (typeof obj.platform === 'string' && obj.platform.trim()) {
      platform = obj.platform.trim().toLowerCase();
    } else if (Array.isArray(obj.platforms) && obj.platforms.length) {
      var ps = obj.platforms.map(function (p) {
        return String(p).toLowerCase();
      });
      platform = ps.indexOf('mobile') >= 0 && ps.indexOf('desktop') >= 0
        ? 'all' : ps[0];
    }
    if (['mobile', 'desktop', 'all'].indexOf(platform) < 0) {
      throw new Error('manifest.json 的 platform 不认识：' + platform);
    }
    function str(v, max) {
      return typeof v === 'string' ? v.trim().slice(0, max) : '';
    }
    return {
      id: str(obj.id, 80),
      name: name.slice(0, 80),
      version: str(obj.version, 40),
      platform: platform,
      author: str(obj.author, 80),
      description: str(obj.description, 300)
    };
  }

  /*
   * 解析 .stardock-skill ZIP Buffer -> {manifest, markdown}。
   * manifest.json 与 SKILL.md 在根目录或同一单个顶层文件夹内。
   * Node-only（依赖 zip.js）；渲染层不调用。
   */
  function parseSkillPackageBuffer(buf) {
    var zip = require('./zip.js');
    var entries = zip.listEntries(buf);
    if (entries.length > LIMITS.maxEntries) {
      throw new Error('Skill 包条目过多（>' + LIMITS.maxEntries + '）');
    }
    var total = 0;
    var manifestEntry = null;
    var markdownEntry = null;
    entries.forEach(function (e) {
      if (e.isDir) return;
      var mode = (e.externalAttrs >>> 16) & 0xffff;
      if ((mode & 0o170000) === 0o120000) {
        throw new Error('Skill 包含符号链接条目，已拒绝：' + e.name);
      }
      if (e.flags & 0x1) throw new Error('Skill 包含加密条目：' + e.name);
      total += e.size;
      var parts = e.name.split('/').filter(Boolean);
      var base = parts[parts.length - 1];
      if (parts.length <= 2 && base === 'manifest.json' && !manifestEntry) {
        manifestEntry = { entry: e, dir: parts.slice(0, -1).join('/') };
      }
      if (parts.length <= 2 && base === 'SKILL.md' && !markdownEntry) {
        markdownEntry = { entry: e, dir: parts.slice(0, -1).join('/') };
      }
    });
    if (total > LIMITS.maxTotalBytes) {
      throw new Error('Skill 包解压总量过大（>10MB）');
    }
    if (!manifestEntry) throw new Error('Skill 包里没有 manifest.json');
    if (!markdownEntry) throw new Error('Skill 包里没有 SKILL.md');
    if (manifestEntry.dir !== markdownEntry.dir) {
      throw new Error('manifest.json 与 SKILL.md 不在同一目录');
    }
    if (manifestEntry.entry.size > LIMITS.maxManifestBytes) {
      throw new Error('manifest.json 太大（>64KB）');
    }
    if (markdownEntry.entry.size > LIMITS.maxMarkdownBytes) {
      throw new Error('SKILL.md 太大（>512KB）');
    }
    var manifestJson = zip.extractEntry(buf, manifestEntry.entry)
      .toString('utf8');
    var parsed;
    try { parsed = JSON.parse(manifestJson); }
    catch (e) { throw new Error('manifest.json 不是有效的 JSON'); }
    var manifest = normalizeManifest(parsed);
    var markdown = zip.extractEntry(buf, markdownEntry.entry)
      .toString('utf8');
    if (!markdown.trim()) throw new Error('SKILL.md 是空的');
    return { manifest: manifest, markdown: markdown };
  }

  var api = {
    REPO: REPO, LIMITS: LIMITS, BUILTIN: BUILTIN,
    builtinById: builtinById, repoSkillUrl: repoSkillUrl,
    deepLink: deepLink, installText: installText, shareText: shareText,
    parseSkillDeepLink: parseSkillDeepLink,
    isSkillFileName: isSkillFileName, platformLabel: platformLabel,
    normalizeManifest: normalizeManifest,
    parseSkillPackageBuffer: parseSkillPackageBuffer
  };
  if (typeof module !== 'undefined' && module.exports) module.exports = api;
  global.StarDockSkill = api;
})(typeof window !== 'undefined' ? window : globalThis);
