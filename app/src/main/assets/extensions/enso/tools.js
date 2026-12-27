// 앱의 도구가 페이지에 시키는 일: 이미지와 동영상 찾기, 읽을 글 고르기, 글과 주소 넣기, 가리는 창 치우기.
(() => {
  const top = window === window.top;
  const box = el => el.getBoundingClientRect();
  const shown = el => { const r = box(el); return r.width > 1 && r.height > 1 && getComputedStyle(el).visibility !== "hidden"; };
  const web = u => { try { const x = new URL(u, document.baseURI).href; return /^https?:/.test(x) ? x : null; } catch { return null; } };
  const films = () => [...document.querySelectorAll("video,audio")];
  const film = () => {
    const all = films(), full = document.fullscreenElement;
    return (full && (full.matches("video") ? full : full.querySelector("video"))) || all.find(v => !v.paused && !v.ended && !v.muted) || all.find(v => !v.paused && !v.ended) || all.filter(shown).sort((a, b) => box(b).width * box(b).height - box(a).width * box(a).height)[0];
  };
  // 유튜브는 전체 화면이 될 때 영상의 자리를 먼저 재고 그다음에 화면을 채워요. 크기가 바뀌었다는 소식이 그 뒤에 와야 자리를 다시 재는데,
  // 엔진은 화면을 먼저 키워서 소식이 앞서 갈 때가 있어요. 그러면 영상이 위쪽에 남아요. 그래서 다 바뀐 뒤에 한 번 더 알려요.
  let lift = null, wait = 0;
  // 그래도 위쪽에 남아 있으면 가운데로 옮겨요. 화면이 돌아가거나 전체 화면이 끝나면 유튜브가 정한 자리로 되돌리고 다시 봐요.
  const center = () => {
    if (lift && lift.v.style.top === lift.to) lift.v.style.top = lift.from; lift = null; clearTimeout(wait);
    if (!document.fullscreenElement || !/(^|\.)youtube(-nocookie)?\.com$/.test(location.hostname)) return;
    wait = setTimeout(() => {
      const v = document.fullscreenElement?.querySelector("video"); if (!v) return;
      const r = box(v), rest = innerHeight - r.bottom; if (r.width < innerWidth * .9 || Math.abs(r.top) > 2 || rest < innerHeight * .12) return;
      const from = v.style.top; v.style.top = (parseFloat(from) || 0) + rest / 2 + "px"; lift = { v, from, to: v.style.top };
    }, 900);
  };
  addEventListener("resize", center, true);
  document.addEventListener("fullscreenchange", () => {
    center(); const el = document.fullscreenElement; if (!el || el.matches("video,iframe,frame")) return;
    const tell = () => { if (document.fullscreenElement === el) window.dispatchEvent(new Event("resize")); };
    requestAnimationFrame(() => requestAnimationFrame(tell)); setTimeout(tell, 350);
  }, true);
  const texts = v => [...v.textTracks].filter(t => /^(subtitles|captions)$/.test(t.kind));
  const state = v => ({ on: true, playing: !v.paused, rate: v.playbackRate, loop: v.loop, at: v.currentTime, length: Number.isFinite(v.duration) ? v.duration : 0, live: v.duration === Infinity, src: (v.currentSrc || v.src) && web(v.currentSrc || v.src) || "", wait: v.readyState < 3 && !v.paused, texts: texts(v).map(t => ({ name: t.label || t.language, on: t.mode === "showing" })) });
  // 유튜브에서 연 창(댓글, 설명, 메뉴)마다 뒤에 깔리는 막. 막 안에 유튜브가 만든 닫기 버튼이 있어요.
  const seen = el => el.getClientRects().length > 0 && el.checkVisibility({ visibilityProperty: true, opacityProperty: true });
  const open = () => [...document.querySelectorAll(".ytWebScrimHiddenButton")].filter(b => seen(b.parentElement)).pop() || [...document.querySelectorAll("ytm-engagement-panel")].filter(seen).pop()?.querySelector(".engagement-panel-section-list-header button");
  let stuck = null;
  // 작은 창으로 보여 주는 영상과, 화면에 보이게 하려고 옮긴 스크롤 자리.
  let small = null, moved = [];
  const into = el => {
    const r = box(el), w = Math.min(r.right, innerWidth) - Math.max(r.left, 0), h = Math.min(r.bottom, innerHeight) - Math.max(r.top, 0);
    if (w > r.width * .9 && h > Math.min(r.height, innerHeight) * .9) return;
    const at = [document.scrollingElement]; for (let p = el.parentElement; p; p = p.parentElement) if (p.scrollHeight > p.clientHeight + 1) at.push(p);
    const old = at.filter(Boolean).map(p => [p, p.scrollLeft, p.scrollTop]); el.scrollIntoView({ block: "center", inline: "center", behavior: "instant" });
    if (!moved.length) moved = old.filter(([p, x, y]) => p.scrollLeft !== x || p.scrollTop !== y);
  };
  // 화면 맨 위 왼쪽에서 잰 자리. 확대해서 보고 있으면 그만큼 곱해요.
  const place = (x, y, w, h) => { const v = visualViewport, k = top ? v.scale : 1; return { x: (x - (top ? v.offsetLeft : 0)) * k, y: (y - (top ? v.offsetTop : 0)) * k, w: w * k, h: h * k, wide: top ? v.width * v.scale : innerWidth }; };
  let parts = [], mark = null;
  const light = i => {
    mark?.style.removeProperty("background-color"); mark?.style.removeProperty("box-shadow"); mark = parts[i] || null; if (!mark) return;
    mark.style.setProperty("background-color", "rgba(255, 200, 60, .32)", "important"); mark.style.setProperty("box-shadow", "0 0 0 4px rgba(255, 200, 60, .32)", "important");
    const r = box(mark); if (r.top < 60 || r.bottom > innerHeight - 90) mark.scrollIntoView({ block: "center", behavior: "smooth" });
  };
  const jobs = {
    // 유튜브는 댓글창을 열어도 방문 기록에 남기지 않아서, 그냥 뒤로 가면 앞 페이지로 가 버려요. 열린 창이 있으면 그것만 닫아요.
    // 주소에 표시를 남기는 창(#searching 같은 것)은 원래 뒤로 가기로 닫혀요.
    shut(m) {
      if (Date.now() > m.until || /^#(searching|bottom-sheet|dialog|menu)/.test(location.hash)) return false;
      const b = open(); if (!b || b === stuck) { stuck = null; return false; }
      b.click(); setTimeout(() => { stuck = open() === b ? b : null; }, 700); return true;
    },
    mini(m) {
      if (m.off) { for (const [p, x, y] of moved) p.scrollTo({ left: x, top: y, behavior: "instant" }); moved = []; small = null; globalThis.pip?.wake(m.at, m.done); return undefined; }
      // 앱을 나갔다 오면 영상이 멈춰 있어요. 재생 버튼은 여기서 눌러요.
      if (m.flip) { if (small) small.paused ? small.play().catch(() => {}) : small.pause(); return undefined; }
      // 탭 번호로 다시 물을 때는 이미 띄운 창이에요. 새로 찾은 게 없으면 멈춰 있는 그 영상을 계속 봐요.
      if (m.first) { const v = film(); small = v?.videoWidth && !v.paused && !v.muted && shown(v) ? v : m.tab && small?.isConnected ? small : null; }
      else if (small && !small.isConnected) { const v = film(); small = v?.videoWidth ? v : null; }
      const v = small; if (!v) return undefined;
      // 페이지 위에 작은 창으로 띄워 뒀으면 제자리에 내려놓고, 앱의 작은 창이 같은 구석에서 이어받게 해요.
      const at = m.first ? globalThis.pip?.rest() : null;
      into(v);
      // 영상 칸이 그림보다 넓으면 까만 띠를 빼요.
      const r = box(v); let x = r.x, y = r.y, w = r.width, h = r.height;
      const s = Math.min(w / v.videoWidth, h / v.videoHeight), fit = getComputedStyle(v).objectFit;
      if (s > 0 && (fit === "contain" || fit === "scale-down")) { const a = v.videoWidth * s, b = v.videoHeight * s; x += (w - a) / 2; y += (h - b) / 2; w = a; h = b; }
      if (m.first && (w < 120 || h < 68)) { globalThis.pip?.wake(); return undefined; }
      return { ...place(x, y, w, h), playing: !v.paused, spot: true, ...(at && { at }) };
    },
    images() {
      const out = new Map(), add = (u, w, h) => { const x = u && web(u); if (x && !out.has(x) && !(w && h && (w < 90 || h < 90))) out.set(x, { url: x, w: w | 0, h: h | 0 }); };
      for (const i of document.images) {
        const link = i.closest("a[href]")?.href;
        if (link && /\.(jpe?g|png|webp|gif|avif)(\?|$)/i.test(link) && Math.max(i.naturalWidth, i.width) >= 90) add(link, 0, 0);
        else add(i.currentSrc || i.src || i.dataset.src, i.naturalWidth || i.width, i.naturalHeight || i.height);
      }
      for (const el of document.querySelectorAll("[style*=background]")) { const u = /url\(["']?(.+?)["']?\)/.exec(el.style.backgroundImage)?.[1]; const r = box(el); if (u) add(u, r.width, r.height); }
      return [...out.values()].slice(0, 400);
    },
    videos() {
      if (/(^|\.)youtube\.com$/.test(location.hostname)) return undefined;
      const list = films().flatMap(v => [v.currentSrc, v.src, ...[...v.querySelectorAll("source")].map(s => s.src)].map(web).filter(Boolean).slice(0, 1).map(url => ({ url, poster: v.poster ? web(v.poster) : null, length: Number.isFinite(v.duration) ? v.duration : 0, audio: v.localName === "audio" })));
      // 앱이 막 켜졌을 때는 이 도구가 깨어나기 전에 지나간 스트리밍 목록이 있을 수 있어요. 페이지가 받은 것에서 찾아 보태요.
      const early = performance.getEntriesByType("resource").map(e => web(e.name)).filter(u => u && /\.(m3u8|mpd)$/i.test(new URL(u).pathname));
      return { page: [...list, ...[...new Set(early)].slice(0, 12).map(url => ({ url, poster: null, length: 0, audio: false }))] };
    },
    media(m) {
      const v = m.player ? globalThis.pip?.film() : film(); if (!v) return undefined;
      if (m.op === "text") texts(v).forEach((t, i) => { t.mode = i === m.value ? "showing" : "disabled"; });
      if (m.op === "rate") { v.defaultPlaybackRate = v.playbackRate = m.value; v.preservesPitch = true; }
      if (m.op === "loop") v.loop = m.value;
      if (m.op === "by") v.currentTime = Math.max(0, Math.min((v.duration || 1e9) - .2, v.currentTime + m.value));
      if (m.op === "to") v.currentTime = m.value;
      if (m.op === "toggle") v.paused ? v.play() : v.pause();
      return state(v);
    },
    player(m) { globalThis.pip?.player(m, film); return undefined; },
    read() {
      const kinds = "p,h1,h2,h3,h4,h5,li,blockquote,dd,dt,figcaption,pre";
      const score = el => [...el.querySelectorAll(":scope p")].reduce((n, p) => n + p.innerText.length, 0);
      const rooms = [...document.querySelectorAll("article,[role=main],main,#content,.content,.article")].filter(shown);
      const root = rooms.map(r => [score(r), r]).filter(x => x[0] > 200).sort((a, b) => b[0] - a[0])[0]?.[1] || document.body;
      parts = [...root.querySelectorAll(kinds)].filter(el => shown(el) && el.innerText.trim().length > 1 && ![...el.querySelectorAll(kinds)].some(shown) && !el.closest("nav,footer,aside,[aria-hidden=true]"));
      if (!parts.length) parts = [...root.querySelectorAll("div,span,td")].filter(el => shown(el) && !el.children.length && el.innerText.trim().length > 12);
      parts = parts.slice(0, 1500);
      const from = parts.findIndex(p => box(p).bottom > 70);
      return { lang: document.documentElement.lang || "", from: Math.max(0, from), text: parts.map(p => p.innerText.replace(/\s+/g, " ").trim()) };
    },
    light(m) { light(m.at); return undefined; },
    scroll(m) { const el = document.scrollingElement; el.scrollTo({ top: m.to === "top" ? 0 : m.to === "bottom" ? el.scrollHeight : el.scrollTop + innerHeight * .85 * (m.to === "down" ? 1 : -1), behavior: "smooth" }); return undefined; },
    insert(m) {
      const el = document.activeElement; if (!el || !(el.isContentEditable || el.matches("textarea") || (el.matches("input") && !/^(button|checkbox|radio|submit|file|range|color)$/.test(el.type)))) return undefined;
      document.execCommand("insertText", false, m.text); return { ok: true };
    },
    // 커서가 있는 주문서에 주소를 채워요. 앱에서 주소를 직접 고른 다음에만 와요.
    address(m) {
      const on = document.activeElement, typing = on?.matches?.("input,select,textarea"), v = m.value;
      if (!typing && !(top && m.all)) return undefined;
      const kind = el => {
        if (el.readOnly || el.disabled || !shown(el) || /^(hidden|password|checkbox|radio|submit|button|file|search|date|image|reset|range|color)$/.test(el.type)) return null;
        const row = el.closest("tr,dl,li"), dd = el.closest("dd"); let dt = dd; while (dt && dt.localName !== "dt") dt = dt.previousElementSibling;
        const own = [el.placeholder, el.title, el.getAttribute("aria-label"), ...[...(el.labels || [])].map(l => l.innerText), ...(el.getAttribute("aria-labelledby") || "").split(/\s+/).map(i => i && document.getElementById(i)?.innerText)];
        const near = [dt?.innerText, el.closest("td")?.closest("tr")?.querySelector("th")?.innerText, row?.localName === "li" ? row.querySelector("label,strong,span")?.innerText : null, el.previousElementSibling?.matches?.("label,span,strong,p,h3,h4") ? el.previousElementSibling.innerText : null];
        const auto = (el.autocomplete || "").split(" ").pop();
        const known = { name: "name", "given-name": null, "family-name": null, tel: "tel", "tel-national": "tel", "postal-code": "zip", "street-address": "street", "address-line1": "one", "address-line2": "two", email: "email" };
        if (auto && auto in known) return known[auto]; if (/^(address-|tel-|cc-|country|username|one-time|organization|bday|sex|url)/.test(auto)) return null;
        const read = list => {
          for (const x of list) {
            const t = (x || "").trim().replace(/\s+/g, " "); if (!t || t.length > 40) continue;
            if (/카드|계좌|예금주|은행|인증|아이디|닉네임|비밀번호|검색|쿠폰|회사|상호|사업자|생년/.test(t)) return null;
            if (/이메일|전자 ?우편|e-?mail/i.test(t)) return "email";
            if (/우편 ?번호|zip|postal/i.test(t)) return "zip";
            if (/(상세|나머지|세부) ?주소|동[ ,/·]*호수|주소 ?2/.test(t)) return "two";
            if (/주소/.test(t) && !/url|웹|사이트|홈페이지/i.test(t)) return "one";
            if (/전화|휴대폰|핸드폰|휴대 ?번호|연락처|mobile|phone/i.test(t)) return "tel";
            if (/받(는|으시는|으실) ?(분|사람)|수령인|수취인|성명|성함|이름|주문하시는|주문자|보내는/.test(t)) return "name";
          }
        };
        const first = read(own); if (first !== undefined) return first;
        const id = (el.name + " " + el.id).toLowerCase();
        const code = /e?mail/.test(id) ? "email" : /zip|post_?(code|no|cd)|postal/.test(id) ? "zip" : /addr(ess)?[_-]?(2|3|dtl|detail|sub|etc)|detail_?addr/.test(id) ? "two" : /addr/.test(id) ? "one" : /phone|tel|mobile|cell|(^|_)hp/.test(id) ? "tel" : /(rcv|recv|receiv\w*|recipient|order\w*|deliver\w*|user|buyer|r|o)_?(name|nm)\b/.test(id) ? "name" : undefined;
        const by = read(near); return by === undefined ? code || null : by === "one" && code ? code : by;
      };
      const all = [...(typing && on.form || document).querySelectorAll("input,select,textarea")].map(el => [el, kind(el)]).filter(x => x[1]);
      // 받는 분과 보내는 분이 한 장에 있으면 커서가 있는 쪽만 채워요. 같은 종류가 떨어져서 다시 나오면 다른 묶음이에요.
      const groups = []; let now = null, last = null;
      for (const x of all) { if (!now || (x[1] !== last && now.some(y => y[1] === x[1]))) groups.push(now = []); now.push(x); last = x[1]; }
      const at = typing ? all.findIndex(x => x[0] === on) : -1;
      const pick = groups.find(g => at >= 0 ? g.includes(all[at]) : g.some(x => x[1] === "one" || x[1] === "two" || x[1] === "zip")) || (at < 0 && !typing ? groups.sort((a, b) => b.length - a.length)[0] : groups.find(g => g.some(x => on.compareDocumentPosition(x[0]) & 4))) || groups[0];
      if (!pick) return m.all ? { count: 0 } : undefined;
      // 엔진이 방금 넣은 값은 고쳐 써도 되지만, 직접 쓴 글은 건드리지 않아요.
      const whole = [v.one, v.two].filter(Boolean).join(" "), made = new Set([v.name, v.zip, v.one, v.two, v.email, v.tel, v.raw, whole, whole.replace(" ", "\n"), [v.one, v.two].join("\n"), ...v.parts].filter(Boolean).map(String));
      const ours = el => { const x = el.value.trim(); return !x || el.localName === "select" || made.has(x) || (v.name.includes(x) && x.length < v.name.length) || [v.tel, v.raw, v.raw.replace("+", "")].some(t => t && t.startsWith(x)); };
      let count = 0;
      const put = (el, text) => {
        if (!text || !ours(el)) return;
        if (el.localName === "select") { const o = [...el.options].find(o => o.value === text || o.text.trim() === text); if (!o) return; if (el.value === o.value) return; el.value = o.value; }
        else { const cut = el.maxLength > 0 ? text.slice(0, el.maxLength) : text; if (el.value === cut) { count++; return; } el.value = cut; }
        count++; el.dispatchEvent(new Event("input", { bubbles: true })); el.dispatchEvent(new Event("change", { bubbles: true }));
      };
      const of = k => pick.filter(x => x[1] === k).map(x => x[0]);
      of("name").slice(0, 1).forEach(el => put(el, v.name)); of("zip").slice(0, 1).forEach(el => put(el, v.zip));
      const two = of("two"), one = of("one"); if (one.length > 1 && !two.length) two.push(...one.splice(1));
      one.slice(0, 1).forEach(el => put(el, two.length ? v.one : whole)); two.slice(0, 1).forEach(el => put(el, v.two));
      pick.filter(x => x[1] === "street").forEach(x => put(x[0], whole));
      const mail = of("email"); if (mail.length > 1 && mail.every(el => !/@/.test(el.placeholder)) && v.email.includes("@")) { const [a, b] = v.email.split("@"); made.add(a); made.add(b); put(mail[0], a); put(mail[1], b); } else mail.slice(0, 1).forEach(el => put(el, v.email));
      const tel = of("tel"), split = tel.filter(el => el.localName === "select" || (el.maxLength > 0 && el.maxLength <= 5));
      if (split.length > 1 && v.parts.length === 3) (split.length > 2 ? split.slice(0, 3).map((el, i) => [el, v.parts[i]]) : [[split[0], v.parts[1]], [split[1], v.parts[2]]]).forEach(([el, t]) => put(el, t));
      else tel.slice(0, 1).forEach(el => put(el, /-/.test(el.placeholder) && v.parts.length ? v.parts.join("-") : v.tel));
      return { count };
    },
    sweep() {
      const area = innerWidth * innerHeight; let n = 0;
      for (const el of document.body.querySelectorAll("*")) {
        const s = getComputedStyle(el); if (s.position !== "fixed" && !(s.position === "absolute" && Number(s.zIndex) > 99)) continue;
        const r = box(el), w = Math.min(r.right, innerWidth) - Math.max(r.left, 0), h = Math.min(r.bottom, innerHeight) - Math.max(r.top, 0);
        if (w <= 0 || h <= 0 || s.display === "none" || s.visibility === "hidden" || el.querySelector("video") || el.matches("video")) continue;
        if (w * h > area * .07 || (s.position === "fixed" && r.top > innerHeight * .5 && w > innerWidth * .6)) { el.style.setProperty("display", "none", "important"); n++; }
      }
      for (const el of [document.documentElement, document.body]) { el.style.setProperty("overflow", "auto", "important"); if (getComputedStyle(el).position === "fixed") el.style.setProperty("position", "static", "important"); }
      return { count: n };
    },
    // 그림, 모양, 글꼴을 모두 안에 넣은 한 장짜리 웹페이지를 만들어요. 스크립트는 빼요.
    async page() {
      let left = 40e6; const had = new Map();
      const pack = u => {
        if (!u || /^(data|blob|about|javascript):/i.test(u)) return Promise.resolve(u); if (!web(u)) return Promise.resolve("");
        if (!had.has(u)) had.set(u, (async () => {
          try {
            const stop = AbortSignal.timeout(12000), r = await fetch(u, { signal: stop, credentials: "include", cache: "force-cache" }); if (!r.ok) return u;
            const b = await r.blob(); if (b.size > 6e6 || b.size > left) return u; left -= b.size;
            return await new Promise((ok, no) => { const f = new FileReader(); f.onload = () => ok(f.result); f.onerror = no; f.readAsDataURL(b); });
          } catch { return u; }
        })());
        return had.get(u);
      };
      const css = async (text, base, deep = 0) => {
        const jobs = [];
        text.replace(/@import\s+(?:url\()?\s*["']?([^"')\s;]+)["']?\s*\)?[^;]*;/gi, (all, u) => { jobs.push((async () => { if (deep > 3) return [all, ""]; const at = new URL(u, base).href; try { return [all, await css(await (await fetch(at)).text(), at, deep + 1)]; } catch { return [all, ""]; } })()); return all; });
        for (const [all, put] of await Promise.all(jobs)) text = text.split(all).join(put);
        const urls = new Set(); text.replace(/url\(\s*(["']?)(.*?)\1\s*\)/gi, (all, q, u) => { if (u && !/^(data:|#)/i.test(u)) urls.add(u); return all; });
        const got = new Map(await Promise.all([...urls].map(async u => { let at; try { at = new URL(u, base).href; } catch { return [u, ""]; } return [u, await pack(at)]; })));
        return text.replace(/url\(\s*(["']?)(.*?)\1\s*\)/gi, (all, q, u) => got.has(u) ? `url("${got.get(u)}")` : all);
      };
      const copy = document.documentElement.cloneNode(true), live = [...document.documentElement.querySelectorAll("*")], twin = [...copy.querySelectorAll("*")], wait = [];
      live.forEach((el, i) => {
        const to = twin[i], tag = el.localName;
        if (tag === "img") wait.push(pack(el.currentSrc || el.src || el.dataset.src).then(d => { to.removeAttribute("srcset"); to.removeAttribute("loading"); if (d) to.setAttribute("src", d); }));
        if (tag === "source" || tag === "picture") to.removeAttribute("srcset");
        if (tag === "canvas") try { const im = document.createElement("img"); im.src = el.toDataURL(); im.style.cssText = getComputedStyle(el).cssText; to.replaceWith(im); } catch {}
        if (tag === "link" && /stylesheet/i.test(el.rel) && el.href) wait.push((async () => {
          let text = ""; try { text = [...el.sheet.cssRules].map(r => r.cssText).join("\n"); } catch { try { text = await (await fetch(el.href)).text(); } catch {} }
          const st = document.createElement("style"); if (el.media) st.media = el.media; st.textContent = await css(text, el.href); to.replaceWith(st);
        })());
        if (tag === "style") wait.push((async () => { let text = el.textContent; try { if (el.sheet?.cssRules.length) text = [...el.sheet.cssRules].map(r => r.cssText).join("\n"); } catch {} to.textContent = await css(text, document.baseURI); })());
        if (el.getAttribute("style")?.includes("url(")) wait.push(css(el.getAttribute("style"), document.baseURI).then(t => to.setAttribute("style", t)));
        if (el.hasAttribute("href") && /^(a|area)$/.test(tag)) to.setAttribute("href", el.href);
        if (/^(input|textarea)$/.test(tag) && el.type !== "password") tag === "input" ? to.setAttribute("value", el.value) : to.textContent = el.value;
        if (tag === "iframe" && el.src) to.setAttribute("src", el.src);
        if (tag === "video" && el.poster) wait.push(pack(el.poster).then(d => to.setAttribute("poster", d)));
      });
      await Promise.all(wait);
      for (const el of copy.querySelectorAll("script,noscript,base,link[rel~=preload],link[rel~=modulepreload],link[rel~=prefetch],link[rel~=icon],meta[http-equiv],meta[charset]")) el.remove();
      for (const el of copy.querySelectorAll("*")) for (const a of [...el.attributes]) if (/^on/i.test(a.name)) el.removeAttribute(a.name);
      const head = copy.querySelector("head"), meta = document.createElement("meta"); meta.setAttribute("charset", "utf-8"); head?.prepend(meta);
      return `<!DOCTYPE html>\n<!-- ${location.href.replace(/--/g, "%2D%2D")} ${new Date().toISOString()} -->\n` + copy.outerHTML;
    },
    // 고정한 탭의 새 소식처럼, 이 사이트의 로그인이 있어야 보이는 것을 같은 사이트에서만 받아 와요.
    async fetch(m) {
      if (new URL(m.href).origin !== location.origin) return null;
      const r = await fetch(m.href, { credentials: "include", ...(m.body != null && { method: "POST", body: m.body, headers: { "Content-Type": "application/json" } }) });
      return JSON.stringify({ status: r.status, url: r.url, text: await r.text() });
    },
    size() { const el = document.documentElement; return { width: el.clientWidth, height: Math.max(el.scrollHeight, document.body?.scrollHeight || 0), scale: devicePixelRatio }; },
  };
  // 링크를 글랜스로 여는 키와, 글자를 치기 시작하면 바로 찾을지. 키보드를 쓰기 전에는 물어보지 않아요.
  let ways = null;
  const learn = () => ways = browser.runtime.sendMessage({ type: "ways" }).then(w => ways = w, () => ways = null);
  addEventListener("click", e => {
    if (!e.isTrusted || e.button || !ways?.glance || !e[ways.glance + "Key"] || ["ctrl", "alt", "shift", "meta"].some(k => k !== ways.glance && e[k + "Key"])) return;
    const a = e.composedPath().find(n => n.localName === "a" && n.href), url = a && web(a.href); if (!url) return;
    e.preventDefault(); e.stopImmediatePropagation(); browser.runtime.sendMessage({ type: "glance", url });
  }, true);
  const begin = e => {
    const at = e.composedPath()[0]; if (at?.isContentEditable || at?.matches?.("input,textarea,select,[role=textbox],[role=application]")) return;
    setTimeout(async () => { if (!e.defaultPrevented && (await ways)?.seek) browser.runtime.sendMessage({ type: "seek", text: e.key }); });
  };
  // 단축키를 사이트가 먼저 쓰게 해요. 사이트가 쓰지 않은 키만 앱이 받아요.
  addEventListener("keydown", e => {
    if (!e.isTrusted) return;
    if (!ways) learn();
    if (/^(Control|Shift|Alt|Meta)$/.test(e.key)) return;
    if (!e.ctrlKey && !e.altKey && !/^F\d+$/.test(e.key)) { if (e.key.length === 1 && e.key !== " " && !e.metaKey) begin(e); return; }
    const write = e.composedPath()[0]?.isContentEditable && !e.shiftKey && (/^[biu]$/i.test(e.key) || [66, 73, 85].includes(e.keyCode));
    setTimeout(() => browser.runtime.sendMessage({ type: "key", used: e.defaultPrevented || !!write }).catch(() => {}));
  }, true);
  const wide = new Set(["videos", "media", "insert", "images", "address", "mini", "player"]);
  browser.runtime.onMessage.addListener(m => {
    if (m.type === "ways") { ways = m; return; }
    // 프레임 안에 있는 영상의 자리를 이 페이지의 자리로 바꿔요.
    if (m.type === "where") {
      const f = [...document.querySelectorAll("iframe,frame,object,embed")].find(f => browser.runtime.getFrameId(f) === m.frame); if (!f) return;
      into(f); const z = f.currentCSSZoom || 1, r = box(f), k = f.clientWidth * z / m.spot.wide;
      return Promise.resolve({ frame: browser.runtime.getFrameId(window), spot: { ...m.spot, ...place(r.x + f.clientLeft * z + m.spot.x * k, r.y + f.clientTop * z + m.spot.y * k, m.spot.w * k, m.spot.h * k) } });
    }
    if (m.type !== "do" || !jobs[m.cmd] || (!top && !wide.has(m.cmd))) return;
    let data; try { data = jobs[m.cmd](m); } catch (e) { data = undefined; }
    // 큰 답은 잘라서 보내요.
    const say = x => {
      if (typeof x !== "string") return browser.runtime.sendMessage({ type: "done", id: m.id, data: x });
      const step = 400000, all = Math.max(1, Math.ceil(x.length / step)); for (let i = 0; i < all; i++) browser.runtime.sendMessage({ type: "part", id: m.id, at: i, all, data: x.slice(i * step, (i + 1) * step) });
    };
    if (data instanceof Promise) data.then(say, () => say(null)); else if (data !== undefined) say(data);
  });
})();
