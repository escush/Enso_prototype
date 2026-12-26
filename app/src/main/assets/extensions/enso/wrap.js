// 두 손가락으로 확대하면, 보고 있는 글의 줄을 화면 폭에 맞춰 다시 흘려요. 원래 크기로 돌아오면 모두 되돌려요.
(() => {
  const v = window.visualViewport; if (!v || window.ensoWrap) return; window.ensoWrap = true;
  const KINDS = "p,li,dd,dt,blockquote,h1,h2,h3,h4,h5,h6,figcaption,div,section,article,td,span,font";
  let last = 1, timer = 0, done = [];
  const texty = el => { let n = 0; for (const c of el.childNodes) if (c.nodeType === 3) { n += c.data.trim().length; if (n > 12) return true; } else if (c.nodeType === 1 && /^(A|B|I|EM|STRONG|SPAN|FONT|MARK|CODE|U|S|SMALL|SUB|SUP|BR)$/.test(c.nodeName)) { n += Math.min(c.textContent.length, 40); if (n > 40) return true; } return false; };
  const block = el => { while (el && el !== document.body) { if (texty(el) && getComputedStyle(el).display !== "inline") return el; el = el.parentElement; } return null; };
  const undo = () => { for (const [el, old] of done) for (const k in old) el.style.setProperty(k, old[k][0], old[k][1]); done = []; };
  const put = (el, css) => { const old = {}; for (const k in css) { old[k] = [el.style.getPropertyValue(k), el.style.getPropertyPriority(k)]; el.style.setProperty(k, css[k], "important"); } done.push([el, old]); };

  /** 가운데에 보이던 글자가 제자리에 있게, 줄이 바뀐 만큼 페이지를 움직여요. */
  const hold = change => {
    const x = v.offsetLeft + v.width / 2, y = v.offsetTop + v.height / 2, c = document.caretPositionFromPoint?.(x, y), at = c?.offsetNode;
    const top = () => { if (!at?.isConnected) return null; if (at.nodeType !== 3) return at.getBoundingClientRect?.().top ?? null; const r = document.createRange(); r.setStart(at, Math.min(c.offset, at.length)); r.setEnd(at, Math.min(c.offset + 1, at.length)); return r.getBoundingClientRect().top || null; };
    const before = top(); change(); const after = top();
    if (before !== null && after !== null && Math.abs(after - before) > 1) window.scrollBy({ left: 0, top: after - before, behavior: "instant" });
  };

  const fit = () => {
    const scale = v.scale; if (Math.abs(scale / last - 1) < .02) return;
    if (scale < 1.05) { last = 1; if (done.length) hold(undo); return; }
    // 가운데가 문단 사이의 빈틈일 수도 있어서 위아래도 살펴봐요.
    const near = [0, -.1, .1, -.2, .2, -.3, .3].map(k => document.elementFromPoint(v.offsetLeft + v.width / 2, v.offsetTop + v.height * (.5 + k)));
    // 그림이나 글을 쓰는 칸을 키운 거라면 건드리지 않아요.
    if (!near[0] || near[0].isContentEditable || /^(IMG|VIDEO|CANVAS|INPUT|TEXTAREA|SELECT|SVG|IFRAME)$/i.test(near[0].nodeName) || !near.some(el => el && block(el))) return;
    last = scale;
    hold(() => {
      undo();
      const pad = 10 / scale, left = v.offsetLeft + pad, width = v.width - pad * 2, seen = new Set(), plan = [];
      const above = v.offsetTop - innerHeight * 6, below = v.offsetTop + innerHeight * 30;
      for (const el of document.querySelectorAll(KINDS)) {
        if (seen.has(el.parentElement)) { seen.add(el); continue; }
        if (!texty(el)) continue;
        const r = el.getBoundingClientRect(); if (r.width < 1 || r.bottom < above || r.top > below) continue;
        // 보고 있는 단에 있는 글만, 화면보다 넓을 때만 맞춰요.
        if (r.right < left + width * .3 || r.left > left + width * .7 || (r.left >= left - pad && r.right <= left + width + pad)) continue;
        const s = getComputedStyle(el); if (s.display === "inline" || s.display.startsWith("table") || s.position === "absolute" || s.position === "fixed" || s.position === "sticky" || s.whiteSpace === "pre" || s.whiteSpace === "nowrap") continue;
        const room = r.right - left, w = r.width <= width ? r.width : room >= width * .75 ? Math.min(width, room) : width, x = Math.max(r.left, Math.min(left, r.right - w));
        seen.add(el); plan.push([el, w, x - r.left, s.position === "relative" ? parseFloat(s.left) || 0 : 0]); if (plan.length > 1500) break;
      }
      for (const [el, w, dx, was] of plan) put(el, { "max-width": w + "px", "min-width": "0", "box-sizing": "border-box", position: "relative", left: was + dx + "px", "overflow-wrap": "anywhere" });
    });
  };
  const wait = () => { clearTimeout(timer); timer = setTimeout(fit, 240); };
  v.addEventListener("resize", wait);
  const heard = m => { if (m.type !== "wrapOff") return; v.removeEventListener("resize", wait); clearTimeout(timer); browser.runtime.onMessage.removeListener(heard); if (done.length) hold(undo); window.ensoWrap = false; };
  browser.runtime.onMessage.addListener(heard);
})();
