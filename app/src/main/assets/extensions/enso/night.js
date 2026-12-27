// 어두운 페이지: 다크 리더로 배경과 글자색만 어둡게 바꿔요. 사진과 영상은 그대로예요. 이미 어두운 사이트는 건드리지 않아요.
(() => {
  if (self.ensoNight) return void self.ensoNight();
  const root = document.documentElement; if (!(root instanceof HTMLElement) || /^(image|video|audio)\//.test(document.contentType)) return;
  const top = self === self.top; let set = null, on = false, veil = null, timer = 0, left = 12, eye = null;
  // 답이 오고 색을 다 바꾸기 전까지 하얗게 번쩍이지 않게, 먼저 어두운 바탕을 깔아 둬요.
  const cover = () => {
    if (!top || veil) return; veil = document.createElement("style"); veil.className = "darkreader enso-night"; veil.media = "screen";
    veil.textContent = "html,body,body :not(iframe){background-color:#181a1b!important;border-color:#776e62!important;color:#e8e6e3!important}"; root.append(veil);
  };
  const bare = () => { veil?.remove(); veil = null; };
  const dim = () => {
    if (on) return; on = true; DarkReader.enable({}, set.fixes); if (!veil) return;
    // 다크 리더가 자기 바탕을 깔면 우리 것은 치워요.
    const wait = new MutationObserver(() => { if (root.hasAttribute("data-darkreader-mode")) { wait.disconnect(); bare(); } });
    if (root.hasAttribute("data-darkreader-mode")) bare(); else wait.observe(root, { attributes: true, attributeFilter: ["data-darkreader-mode"] });
  };
  const lift = () => { bare(); if (on) { on = false; DarkReader.disable(); } };

  /** 색의 밝기(0~1). 거의 비쳐 보이면 null이에요. */
  const light = c => {
    const n = (c.match(/-?[\d.]+(?:e-?\d+)?/g) || []).map(Number), a = n.length > 3 ? n[3] : 1; if (n.length < 3 || a < .5) return null;
    if (/^ok/.test(c)) return n[0] ** 3; if (/^l(ab|ch)/.test(c)) return ((n[0] + 16) / 116) ** 3;
    const k = /^rgb/.test(c) ? 255 : 1, [r, g, b] = n.map(v => (v / k) ** 2.2); return .2126 * r + .7152 * g + .0722 * b;
  };
  const plain = () => { const s = getComputedStyle(root).colorScheme; return /dark/.test(s) && (!/light/.test(s) || matchMedia("(prefers-color-scheme:dark)").matches) ? 0 : 1; };
  /** 페이지 전체의 바탕. 맨 바깥에 색이 없으면 본문의 색이 화면 끝까지 칠해져요. */
  const canvas = () => { const s = document.body && getComputedStyle(document.body), n = s && light(s.backgroundColor); return n ?? (s && s.backgroundImage !== "none" ? null : plain()); };
  /** 그 자리의 바탕 밝기. 그림이나 영상 위라서 알 수 없으면 null이에요. */
  const under = at => {
    for (let e = at; e; e = e.parentElement) {
      if (/^(img|video|canvas|iframe|picture|svg|object|embed)$/.test(e.localName)) return null;
      const s = getComputedStyle(e), n = light(s.backgroundColor); if (n !== null) return n; if (e !== root && s.backgroundImage !== "none") return null;
    }
    return canvas();
  };
  /** 사이트가 스스로 어두운지. 화면의 여러 곳을 짚어 봐요. */
  const dark = () => {
    if (!document.body) return false; const seen = [];
    for (const y of [.08, .25, .42, .58, .75, .92]) for (const x of [.08, .5, .92]) { const e = document.elementFromPoint(innerWidth * x, innerHeight * y), n = e && under(e); if (typeof n === "number") seen.push(n); }
    if (seen.length < 4) { const n = under(document.body); return n !== null && n < .14; }
    return seen.filter(n => n < .14).length >= seen.length * .6;
  };
  const judge = () => {
    if (!set?.on || set.hint?.none) return; let yes;
    if (set.hint) yes = [...document.querySelectorAll(set.hint.target)].some(e => (set.hint.match || []).some(s => e.matches(s))) || !!set.hint.system && plain() === 0;
    else { const mine = [...document.querySelectorAll("style.darkreader")].filter(s => !s.disabled); mine.forEach(s => s.disabled = true); yes = dark(); mine.forEach(s => s.disabled = false); }
    if (yes) lift(); else dim();
  };
  const later = (ms = 400) => { if (left-- > 0) { clearTimeout(timer); timer = setTimeout(judge, ms); } };
  const watch = () => {
    if (eye || !top || !set?.on || set.hint?.none) return;
    judge(); if (document.readyState !== "complete") addEventListener("load", () => later(300), { once: true }); else later(1200);
    // 나중에 스스로 밝기를 바꾸는 사이트도 있어요.
    eye = new MutationObserver(all => { if (all.some(m => !m.attributeName.startsWith("data-darkreader"))) later(); });
    for (const e of [root, document.body]) if (e) eye.observe(e, { attributes: true });
  };
  const ask = async first => {
    if (first) cover();
    const got = await browser.runtime.sendMessage({ type: "night", url: location.href }).catch(() => null); left = 12;
    // 앱을 막 켜서 배경 페이지가 아직 준비되지 않았으면, 어두운 바탕을 깐 채로 부를 때까지 기다려요.
    if (!got) { if (first && top) setTimeout(() => { if (!set) lift(); }, 15000); return; } set = got;
    if (!set?.on || set.own) { eye?.disconnect(); eye = null; return lift(); }
    if (first || !eye) dim(); if (document.readyState === "loading") document.addEventListener("DOMContentLoaded", watch, { once: true }); else eye ? judge() : watch();
  };
  self.ensoNight = () => ask(false);
  browser.runtime.onMessage.addListener(m => { if (m.type === "night") { ask(false); return Promise.resolve(true); } if (m.type === "nightIs" && top) return Promise.resolve(on); });
  ask(true);
})();
