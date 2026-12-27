// 앱과 웹페이지 사이를 이어 줘요. 어떤 주소를 보는지 앱 밖으로 보내지 않아요.
let boosts = {}, zooms = {}, zapSite = null, blocks = {}, keep = null, pass = null, wrap = null, pip = null, aside = null, words = {}, scale = 1, still = null, ways = { glance: "", seek: false };
const match = (all, host) => { host = (host || "").replace(/^www\./, ""); while (host) { if (all[host] !== undefined) return all[host]; const i = host.indexOf("."); if (i < 0) return; host = host.slice(i + 1); if (!host.includes(".")) return; } };
const zoom = host => { const n = zooms[(host || "").replace(/^www\./, "")]; return n && n !== 100 ? `html{zoom:${n / 100}!important}` : ""; };
const everyone = async message => { for (const tab of await browser.tabs.query({})) browser.tabs.sendMessage(tab.id, message).catch(() => {}); };
const current = async () => (await browser.tabs.query({ active: true }))[0];
/** 보고 있지 않은 탭에 시킬 때는 주소로 찾아요. */
const which = async m => {
  if (m.tab) return [{ id: m.tab }];
  const now = [await current()].filter(Boolean); if (!m.url) return now;
  const all = await browser.tabs.query({}), host = u => { try { return new URL(u).host; } catch { return null; } };
  let same = all.filter(t => t.url === m.url);
  // 유튜브는 보는 중에도 주소를 바꿔요. 주소가 어긋나면 같은 사이트의 탭 모두에게 물어요. 소리 내며 재생하는 페이지만 답해요.
  if (!same.length && m.cmd === "mini" && m.first) same = all.filter(t => host(t.url) && host(t.url) === host(m.url));
  // 같은 주소를 두 탭에서 열어 뒀으면 창은 보고 있는 탭에서만 닫아요.
  return m.cmd === "shut" && (!same.length || same.some(t => t.active)) ? now : same;
};
/** 프레임 안에서 잰 자리를 페이지 전체에서 잰 자리로 바꿔요. */
const climb = async (tab, frame, spot) => {
  for (let i = 0; frame && spot && i < 6; i++) { const up = await browser.tabs.sendMessage(tab, { type: "where", frame, spot }).catch(() => null); if (!up) return null; ({ frame, spot } = up); }
  return spot;
};

/** 이미 열려 있는 페이지에도 넣어요. 앱을 막 켜면 페이지가 이 확장보다 먼저 열릴 때가 있어요. */
const put = async (file, more = {}) => { for (const tab of await browser.tabs.query({})) browser.tabs.executeScript(tab.id, { file, ...more }).catch(() => {}); };

const port = browser.runtime.connectNative("enso");
port.onMessage.addListener(async m => {
  if (m.type === "boosts") { boosts = m.all; zooms = m.zooms || {}; everyone({ type: "refresh" }); }
  if (m.type === "zapStart") { zapSite = m.site; browser.tabs.query({ active: true }).then(tabs => tabs.forEach(t => browser.tabs.sendMessage(t.id, { type: "zapStart" }, { frameId: 0 }).catch(() => {}))); }
  if (m.type === "zapStop") { zapSite = null; everyone({ type: "zapStop" }); }
  if (m.type === "blocks") { blocks = m.all; guard(); }
  if (m.type === "keep") keeping(m.on);
  if (m.type === "wait") waiting(m.on);
  if (m.type === "veil") veiling(m);
  if (m.type === "free") { free = m.free; cover(); }
  if (m.type === "passkeys") passing(m.on);
  if (m.type === "wrap") wrapping(m.on);
  if (m.type === "aside") siding(m.on);
  if (m.type === "night") nighting(m);
  if (m.type === "pip") { words = m.words || {}; pipping(m.on); }
  if (m.type === "pipScale") { scale = m.scale; everyone(m); }
  if (m.type === "still") calming(m);
  if (m.type === "ways") { ways = m; everyone(m); }
  if (m.type === "do") {
    const [tab, ...rest] = await which(m); if (!tab) return;
    if (m.cmd === "capture") return capture(tab, m);
    if (m.cmd === "videos") port.postMessage({ type: "done", id: m.id, data: { net: found.get(tab.id) || [] } });
    for (const t of [tab, ...rest]) browser.tabs.sendMessage(t.id, m).catch(() => {});
  }
});
browser.runtime.onMessage.addListener((m, from) => {
  if (m.type === "css" && m.first) { if (sheet) hide(from.tab.id, m.host); else early.set(from.tab.id, m.host); }
  if (m.type === "css") return Promise.resolve((boosts["*"] || "") + (match(boosts, m.host) || "") + zoom(m.host));
  if (m.type === "key" || m.type === "glance" || m.type === "seek") port.postMessage(m);
  if (m.type === "ways") return Promise.resolve(ways);
  if (m.type === "night" && from.tab) return dusk(m.url, from);
  if (m.type === "nightGet" && from.tab) return borrow(m, from.tab);
  if (m.type === "deep" && from.tab) return deepen(from);
  if (m.type === "pipWords") return Promise.resolve({ ...words, scale });
  if (!from.tab && /^(pip|css)/.test(m.type)) return;
  if (m.type === "pipRule") return browser.tabs.insertCSS(from.tab.id, { frameId: from.frameId, cssOrigin: "user", runAt: "document_start", code: m.css }).catch(() => {});
  if (m.type === "pip") { browser.tabs.sendMessage(from.tab.id, { ...m, frame: from.frameId }).catch(() => {}); return; }
  if (m.type === "pipScale") { scale = m.scale; port.postMessage(m); return; }
  if (m.type === "player") { port.postMessage({ ...m, url: from.tab?.url }); return; }
  if (/^login/.test(m.type) && from.tab) port.postMessage({ ...m, tab: from.tab.id });
  if (m.type === "done" && m.data?.spot) { climb(from.tab.id, from.frameId, m.data).then(spot => { if (spot) port.postMessage({ ...m, data: { ...spot, tab: from.tab.id } }); }); return; }
  if (m.type === "done" || m.type === "part" || m.type === "words") port.postMessage(m);
  if (m.type === "zapped" && zapSite) port.postMessage({ type: "zapped", site: zapSite, selector: m.selector });
  if (m.type === "zapEnd") { zapSite = null; port.postMessage({ type: "zapEnd" }); }
});

// ---- 광고가 빠진 빈자리 지우기 ----
// 엔진의 광고 차단은 첫 요청이 지나가야 깨어나요. 이 폰 안으로 헛걸음을 한 번 해서 바로 깨워요.
fetch("https://127.0.0.1:9/", { mode: "no-cors" }).catch(() => {}).then(() => port.postMessage({ type: "awake" }));
let veil = null, free = [], sheet = null;
/** 규칙이 오기 전에 열린 페이지. 앱을 막 켰을 때의 첫 페이지가 그래요. */
const early = new Map(); browser.tabs.onRemoved.addListener(id => early.delete(id));
const lines = s => s ? s.split("\n") : [], gone = "{display:none!important}";
/** 하나라도 틀린 선택자가 섞이면 묶음 전체가 버려져서, 먼저 골라내요. */
const rules = all => { const good = all.filter(s => CSS.supports(`selector(${s})`)); let out = ""; for (let i = 0; i < good.length; i += 400) out += good.slice(i, i + 400).join(",") + gone + "\n"; return out; };
const veiling = m => { free = m.free; const v = m.on ? JSON.parse(m.data) : null; veil = v && { ...v, wide: rules(lines(v.wide)), some: lines(v.some) }; cover(); };
let turn = Promise.resolve();
const cover = () => turn = turn.then(async () => {
  sheet?.unregister(); sheet = null; if (!veil) return;
  const off = [...veil.quiet, ...veil.none, ...free].filter(h => /^[\w-]+(\.[\w-]+)+$/.test(h)).map(h => `*://*.${h}/*`);
  sheet = await browser.contentScripts.register({ matches: ["http://*/*", "https://*/*"], ...(off.length && { excludeMatches: off }), css: [{ code: veil.wide }], cssOrigin: "user", runAt: "document_start", allFrames: true });
  for (const [tab, host] of early) { const all = names(host || ""); if (!all.some(n => veil.quiet.includes(n) || veil.none.includes(n) || free.includes(n))) browser.tabs.insertCSS(tab, { allFrames: true, cssOrigin: "user", runAt: "document_start", code: veil.wide }).catch(() => {}); hide(tab, host); }
  early.clear();
}).catch(e => console.warn("veil", e));
/** a.b.co.kr이면 a.b.co.kr, b.co.kr, co.kr, kr과 a.*, b.*, co.*을 봐요. */
const names = host => { const p = host.split("."); return p.flatMap((_, i) => [p.slice(i).join("."), p[i] + ".*"]); };
const hide = (tab, host) => {
  const all = veil && names(host || ""); if (!all || all.some(n => veil.none.includes(n) || free.includes(n))) return;
  const keep = new Set(all.flatMap(n => lines(veil.but[n]))), mine = [...(all.some(n => veil.quiet.includes(n)) ? [] : veil.some), ...all.flatMap(n => lines(veil.hosts[n]))].filter(s => !keep.has(s));
  if (mine.length) browser.tabs.insertCSS(tab, { frameId: 0, cssOrigin: "user", runAt: "document_start", code: rules(mine) }).catch(() => {});
};

// ---- 유튜브의 첫 화면에서 uBlock Origin 기다리기 ----
// uBlock Origin은 켜진 뒤 처음 보는 사이트에는 코드를 뒤늦게 밀어 넣어요. 유튜브가 먼저 읽으면 광고 정보는 남고 광고만 막혀서 영상이 멈춰 있어요.
// 그래서 두 번 기다려요. 먼저 uBlock Origin이 맡겨 둔 코드가 페이지 쪽에 닿은 다음에 문서를 열고, 그다음 첫 스크립트 앞에서 코드가 들어간 것을 보고 이어 보내요.
const tube = { urls: ["m.youtube.com", "www.youtube.com", "music.youtube.com", "www.youtube-nocookie.com"].map(h => `*://${h}/*`), types: ["main_frame", "sub_frame"] }, waits = new Map(), LONGEST = 1500;
/** 유튜브에서 광고 차단을 꺼 둔 사람은 기다려도 오지 않아요. 두 번 헛기다린 곳은 엔소를 다시 켤 때까지 붙잡지 않아요. */
const misses = {};
/** 엔진은 맡긴 코드를 차례대로 페이지 쪽에 보내요. 빈 코드를 하나 맡겨서 닿으면, 먼저 맡긴 것도 모두 닿은 거예요. */
const settle = async () => { (await browser.contentScripts.register({ matches: ["*://enso.invalid/*"], js: [{ code: "0" }] })).unregister(); };
const wait = r => {
  if (r.tabId < 0 || r.method !== "GET" || misses[host(r.url)] > 1) return;
  const f = browser.webRequest.filterResponseData(r.requestId), key = r.tabId + ":" + r.frameId, kept = [];
  // 0 모으는 중, 1 첫 스크립트를 찾으며 보내는 중, 2 첫 스크립트 앞에서 붙잡은 중, 3 끝
  let step = 0, ended = false, timer = 0;
  const done = () => { step = 3; clearTimeout(timer); if (waits.get(key) === go) waits.delete(key); };
  const go = () => { if (step === 3) return; done(); try { kept.forEach(b => f.write(b)); ended ? f.close() : f.disconnect(); } catch {} };
  const pass = data => {
    if (step !== 1) return void kept.push(data);
    const b = new Uint8Array(data); let i = 0; while (i < b.length && !(b[i] === 60 && /^<script/i.test(String.fromCharCode(...b.subarray(i, i + 7))))) i++;
    if (i) f.write(data.slice(0, i));
    if (i < b.length) { step = 2; kept.push(data.slice(i)); }
  };
  const begin = () => { if (step) return; step = 1; kept.splice(0).forEach(pass); if (ended && step === 1) go(); };
  waits.get(key)?.(); waits.set(key, go);
  f.ondata = e => { if (!timer) { timer = setTimeout(go, LONGEST * 2); settle().then(begin, begin); } pass(e.data); };
  f.onstop = () => { ended = true; if (step === 1 || !kept.length) go(); };
  f.onerror = done;
};
/** 페이지 안에서 uBlock Origin의 흔적을 기다려요. 유튜브의 광고 정보 자리를 미리 막아 두거나, 머리에 빈 상자를 넣었다 빼요. */
const seen = `new Promise(done => {
  const got = () => { try { return !!Object.getOwnPropertyDescriptor(window.wrappedJSObject, "ytInitialPlayerResponse")?.get; } catch { return false; } };
  if (got()) return done(1);
  const end = n => { o.disconnect(); clearInterval(beat); clearTimeout(stop); done(n); };
  const o = new MutationObserver(all => { if (got() || all.some(m => [...m.addedNodes].some(n => n.localName === "div"))) end(2); });
  const beat = setInterval(() => { if (got()) end(3); }, 10), stop = setTimeout(() => end(0), ${LONGEST});
  o.observe(document, { childList: true, subtree: true });
})`;
browser.webNavigation.onCommitted.addListener(async d => {
  const go = waits.get(d.tabId + ":" + d.frameId); if (!go) return;
  const [how] = await browser.tabs.executeScript(d.tabId, { frameId: d.frameId, runAt: "document_start", code: seen }).catch(() => []) || [];
  go(); if (how !== undefined) misses[host(d.url)] = how ? 0 : (misses[host(d.url)] || 0) + 1;
}, { url: [{ hostSuffix: "youtube.com" }, { hostSuffix: "youtube-nocookie.com" }] });
const waiting = on => { const now = browser.webRequest.onBeforeRequest.hasListener(wait); if (on && !now) browser.webRequest.onBeforeRequest.addListener(wait, tube, ["blocking"]); if (!on && now) { browser.webRequest.onBeforeRequest.removeListener(wait); [...waits.values()].forEach(go => go()); } };
waiting(true);

// ---- 사이트마다 자바스크립트나 이미지 끄기 ----
const host = url => { try { return new URL(url).hostname; } catch { return ""; } };
const strict = r => {
  const b = match(blocks, host(r.type === "main_frame" ? r.url : r.documentUrl || r.url)); if (!b) return;
  const rules = [b.js && "script-src 'none'", b.img && "img-src 'none'"].filter(Boolean).join("; "); if (!rules) return;
  return { responseHeaders: [...r.responseHeaders, { name: "Content-Security-Policy", value: rules }] };
};
const guard = () => {
  const need = Object.keys(blocks).length > 0, on = browser.webRequest.onHeadersReceived.hasListener(strict);
  if (need && !on) browser.webRequest.onHeadersReceived.addListener(strict, { urls: ["<all_urls>"], types: ["main_frame", "sub_frame"] }, ["blocking", "responseHeaders"]);
  if (!need && on) browser.webRequest.onHeadersReceived.removeListener(strict);
};

// ---- 페이지가 불러온 동영상과 소리 주소. 탭을 옮기면 비워요 ----
const found = new Map();
const media = /^(video|audio)\/|mpegurl|dash\+xml/i, ending = /\.(m3u8|mpd|mp4|webm|mov|m4v|mkv|mp3|m4a|ogg)$/i, piece = /\.(ts|m4s|aac|vtt|key|init)$|\/(seg|frag|chunk)[^/]*$/i;
browser.webRequest.onBeforeRequest.addListener(r => { found.delete(r.tabId); }, { urls: ["<all_urls>"], types: ["main_frame"] });
browser.webRequest.onHeadersReceived.addListener(r => {
  if (r.tabId < 0 || r.statusCode >= 400) return;
  const at = new URL(r.url); if (/(^|\.)(youtube\.com|googlevideo\.com)$/.test(at.hostname)) return;
  const of = name => r.responseHeaders?.find(x => x.name.toLowerCase() === name)?.value || "", type = of("content-type");
  if (piece.test(at.pathname) || /mp2t|iso\.segment/i.test(type) || !(media.test(type) || ending.test(at.pathname))) return;
  const list = found.get(r.tabId) || []; if (list.some(x => x.url === r.url) || list.length > 40) return;
  const all = /\/(\d+)$/.exec(of("content-range")), size = Number(all ? all[1] : of("content-length")) || 0;
  list.push({ url: r.url, type: type.split(";")[0], size }); found.set(r.tabId, list);
}, { urls: ["<all_urls>"], types: ["media", "xmlhttprequest", "object", "other"] }, ["responseHeaders"]);
browser.tabs.onRemoved.addListener(id => found.delete(id));

// ---- 다른 앱으로 가도 계속 재생 ----
// 등록이 끝나기 전에 또 불리면 두 번 등록돼서, 설정을 꺼도 하나가 남아요. 그래서 약속을 바로 적어 둬요.
const keeping = async on => {
  if (on && !keep) keep = browser.contentScripts.register({ matches: ["http://*/*", "https://*/*"], js: [{ file: "keep.js" }], runAt: "document_start", allFrames: true, matchAboutBlank: true }), put("keep.js", { runAt: "document_start", allFrames: true, matchAboutBlank: true });
  if (!on && keep) { const old = keep; keep = null; (await old).unregister(); }
};

// ---- 패스키를 쓸 수 있다고 알리기 ----
// 등록이 끝나기 전에 또 불려도 한 번만 등록해요.
const passing = async on => {
  if (on && !pass) pass = browser.contentScripts.register({ matches: ["https://*/*", "http://localhost/*"], js: [{ file: "pass.js" }], runAt: "document_start", allFrames: true, matchAboutBlank: true }), put("pass.js", { runAt: "document_start", allFrames: true, matchAboutBlank: true });
  if (!on && pass) { const old = pass; pass = null; (await old).unregister(); }
};

// ---- 확대하면 글줄 맞추기 ----
const wrapping = async on => {
  if (on && !wrap) {
    wrap = browser.contentScripts.register({ matches: ["http://*/*", "https://*/*"], js: [{ file: "wrap.js" }], runAt: "document_idle" });
    put("wrap.js");
  }
  if (!on && wrap) { const old = wrap; wrap = null; everyone({ type: "wrapOff" }); (await old).unregister(); }
};

// ---- 누른 링크를 옆 칸에 나란히 열기 ----
const siding = async on => {
  const all = { runAt: "document_start" };
  if (on && !aside) aside = browser.contentScripts.register({ matches: ["http://*/*", "https://*/*"], js: [{ file: "aside.js" }], ...all });
  if (on) put("aside.js", all); else everyone({ type: "aside", on });
  if (!on && aside) { const old = aside; aside = null; (await old).unregister(); }
};

// ---- 어두운 페이지 ----
let night = { on: false, sites: {} }, inner = null, book = null, dyed = Promise.resolve(), heard = false;
const nightly = host => match(night.sites, host) ?? night.on, both = ["darkreader.js", "night.js"];
const nighting = m => { heard = true; return dyed = dyed.then(async () => {
  const every = ["http://*/*", "https://*/*"], keys = Object.keys(m.sites).filter(h => /^[\w-]+(\.[\w-]+)*$/.test(h)), spots = all => all.map(h => `*://*.${h}/*`), yes = spots(keys.filter(h => m.sites[h]));
  // 등록해 둔 것은 엔진이 기억해서, 앱을 막 켰을 때 이 배경 페이지가 뜨기 전에 열리는 페이지도 처음부터 어두워요.
  const now = await browser.scripting.getRegisteredContentScripts(), all = { js: both, runAt: "document_start", persistAcrossSessions: true };
  if (now.length) await browser.scripting.unregisterContentScripts({ ids: now.map(s => s.id) }); night = m;
  if (m.on) await browser.scripting.registerContentScripts([{ id: "night", matches: every, ...(keys.length && { excludeMatches: spots(keys) }), ...all }]);
  if (yes.length) await browser.scripting.registerContentScripts([{ id: "night-own", matches: yes, ...all }]);
  const any = m.on || yes.length > 0; if (any) library();
  if (any && !inner) inner = await browser.contentScripts.register({ matches: every, js: [{ file: "deep.js" }], runAt: "document_end", allFrames: true, matchAboutBlank: true });
  if (!any && inner) { inner.unregister(); inner = null; }
  if (now.length || any) for (const t of await browser.tabs.query({})) browser.tabs.sendMessage(t.id, { type: "night" }).catch(() => {}).then(async there => { if (!there && nightly(host(t.url))) for (const file of both) await browser.tabs.executeScript(t.id, { file, runAt: "document_start" }); }).catch(() => {});
}).catch(e => console.warn("night", e)); };
/** 다크 리더 팀이 모은 사이트별 보정. 어두운 페이지를 처음 켤 때 읽어요. */
const parts = p => { const [h, ...rest] = p.replace(/^\^|\$$/g, "").split("/"); return { host: h.split(".").reverse(), path: rest.filter(Boolean) }; };
const library = () => book ||= fetch(browser.runtime.getURL("dark.json")).then(r => r.json()).then(b => {
  const index = all => { const near = new Map(); for (const [p, v] of all) { const q = parts(p), k = q.host[0] === "*" || q.host[1] === "*" ? "*" : q.host.slice(0, 2).join("."); (near.get(k) || near.set(k, []).get(k)).push({ ...q, size: p.length, v }); } return near; };
  const each = all => all.flatMap(f => f.url.map(u => [u, f]));
  return { usual: b.fixes[0], fixes: index(each(b.fixes.slice(1))), hints: index(each(b.hints)), sites: index(b.sites.map(s => [s, true])) };
});
/** 주소에 가장 잘 맞는 것. ‘*.a.com’은 a.com 아래의 사이트만, ‘a.com’은 a.com과 그 모바일 주소만 뜻해요. */
const find = (index, url) => {
  const path = url.pathname.split("/").filter(Boolean); let best = null;
  for (const name of new Set([url.hostname, url.hostname.replace(/^(www|m|mobile)\./, "")])) {
    const h = name.split(".").reverse();
    for (const q of [...index.get(h.slice(0, 2).join(".")) || [], ...index.get("*") || []]) {
      if (q.size <= (best?.size || 0) || q.host.length > h.length || q.path.length > path.length || q.host.length < h.length && q.host.at(-1) !== "*") continue;
      if (q.host.every((p, i) => p === "*" || p === h[i]) && q.path.every((p, i) => p === "*" || p === path[i])) best = q;
    }
  }
  return best?.v;
};
const dusk = async (at, from) => {
  if (!heard) return null; await dyed; const url = new URL(at); if (!from.frameId && !nightly(url.hostname)) return { on: false };
  const b = await library(), mine = find(b.fixes, url) || {}, fixes = { ...mine };
  for (const k of ["invert", "ignoreInlineStyle", "ignoreImageAnalysis", "ignoreCSSUrl"]) fixes[k] = [...b.usual[k] || [], ...mine[k] || []];
  fixes.css = (b.usual.css || "") + "\n" + (mine.css || "");
  return { on: true, own: !!find(b.sites, url), hint: find(b.hints, url), fixes };
};
const deepen = async from => {
  if (!inner || !from.frameId || !await browser.tabs.sendMessage(from.tab.id, { type: "nightIs" }, { frameId: 0 }).catch(() => false)) return;
  for (const file of both) await browser.tabs.executeScript(from.tab.id, { file, frameId: from.frameId, matchAboutBlank: true, runAt: "document_start" });
};
/** 다른 곳에 있는 스타일과 그림. 로그인 정보는 보내지 않고, 스타일이나 그림이 아니면 돌려주지 않아요. */
const borrow = async (m, tab) => {
  const r = await fetch(m.url, { credentials: "omit", referrerPolicy: "no-referrer", cache: tab.incognito ? "no-store" : "force-cache" }).catch(() => null);
  if (!r?.ok || !(m.text ? /^text\/css/i : /^image\//i).test(r.headers.get("content-type") || "") || Number(r.headers.get("content-length")) > 4e6) return null;
  if (m.text) return r.text();
  const b = await r.blob(); return new Promise(done => { const f = new FileReader(); f.onload = () => done(f.result); f.onerror = () => done(null); f.readAsDataURL(b); });
};

// ---- 소리 없는 영상이 저절로 재생되지 않게 하기 ----
// 자동 재생을 허용한 사이트는 빼요. 허용 목록이 바뀌면 다시 등록해요.
let calm = Promise.resolve();
const calming = ({ on, free }) => calm = calm.then(async () => {
  const all = { runAt: "document_start", allFrames: true, matchAboutBlank: true }; still?.unregister(); still = null;
  if (!on) return void everyone({ type: "stillOff" });
  const off = free.filter(h => /^[\w.-]+$/.test(h)).map(h => `*://${h}/*`);
  still = await browser.contentScripts.register({ matches: ["http://*/*", "https://*/*"], ...(off.length && { excludeMatches: off }), js: [{ file: "still.js" }], ...all });
  for (const tab of await browser.tabs.query({})) if (!free.includes(host(tab.url))) browser.tabs.executeScript(tab.id, { file: "still.js", ...all }).catch(() => {});
}).catch(e => console.warn("still", e));

// ---- 영상 옆 PIP 버튼과 페이지 위 작은 창 ----
const pipping = async on => {
  if (on && !pip) {
    pip = browser.contentScripts.register({ matches: ["http://*/*", "https://*/*"], js: [{ file: "pip.js" }], runAt: "document_idle", allFrames: true, matchAboutBlank: true });
    put("pip.js", { allFrames: true, matchAboutBlank: true });
  }
  if (!on && pip) { const old = pip; pip = null; everyone({ type: "pipOff" }); (await old).unregister(); }
};

// ---- 페이지 전체를 그림으로 ----
const capture = async (tab, m) => {
  try {
    const wide = m.width, tall = Math.min(m.height, 24000), scale = Math.min(m.scale, 16000 / tall, 3);
    const data = await browser.tabs.captureTab(tab.id, { format: "jpeg", quality: 90, rect: { x: 0, y: 0, width: wide, height: tall }, scale });
    const body = data.slice(data.indexOf(",") + 1), step = 400000, all = Math.ceil(body.length / step);
    for (let i = 0; i < all; i++) port.postMessage({ type: "part", id: m.id, at: i, all, data: body.slice(i * step, (i + 1) * step) });
  } catch (e) { port.postMessage({ type: "done", id: m.id, data: { error: String(e) } }); }
};
