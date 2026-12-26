// 앱과 웹페이지 사이를 이어 줘요. 어떤 주소를 보는지 앱 밖으로 보내지 않아요.
let boosts = {}, zooms = {}, zapSite = null, blocks = {}, keep = null, pass = null, wrap = null, pip = null, words = {}, scale = 1, still = null;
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
  if (m.type === "veil") veiling(m);
  if (m.type === "free") { free = m.free; cover(); }
  if (m.type === "passkeys") passing(m.on);
  if (m.type === "wrap") wrapping(m.on);
  if (m.type === "pip") { words = m.words || {}; pipping(m.on); }
  if (m.type === "pipScale") { scale = m.scale; everyone(m); }
  if (m.type === "still") calming(m);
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
  if (m.type === "key") port.postMessage(m);
  if (m.type === "pipWords") return Promise.resolve({ ...words, scale });
  if (!from.tab && /^(pip|css)/.test(m.type)) return;
  if (m.type === "pipRule") return browser.tabs.insertCSS(from.tab.id, { frameId: from.frameId, cssOrigin: "user", runAt: "document_start", code: m.css }).catch(() => {});
  if (m.type === "pip") { browser.tabs.sendMessage(from.tab.id, { ...m, frame: from.frameId }).catch(() => {}); return; }
  if (m.type === "pipScale") { scale = m.scale; port.postMessage(m); return; }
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
