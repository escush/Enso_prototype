(() => {
  let style = null, zapping = false, box = null, last = null;
  const refresh = async first => {
    const css = await browser.runtime.sendMessage({ type: "css", host: location.hostname, first }).catch(() => "");
    if (!css) { style?.remove(); style = null; return; }
    if (!style) { style = document.createElement("style"); (document.head || document.documentElement)?.append(style); }
    if (style.textContent !== css) style.textContent = css;
  };
  refresh(true);
  document.addEventListener("DOMContentLoaded", () => { if (style && !style.isConnected) document.head.append(style); }, { once: true });

  // 다시 들어와도 같은 곳을 찾을 수 있는 짧은 선택자를 만들어요.
  const good = s => s && !/\d{3,}|[A-Z0-9]{6,}|^[0-9]/.test(s) && s.length < 40;
  const step = el => {
    if (good(el.id)) return "#" + CSS.escape(el.id);
    const cls = [...el.classList].filter(good).slice(0, 3).map(c => "." + CSS.escape(c)).join("");
    return el.localName + cls;
  };
  const selector = el => {
    let out = "";
    for (let at = el, n = 0; at && at !== document.body && n < 5; at = at.parentElement, n++) {
      let s = step(at);
      if (!s.includes("#") && !s.includes(".")) { const same = [...(at.parentElement?.children || [])].filter(c => c.localName === at.localName); if (same.length > 1) s += `:nth-of-type(${same.indexOf(at) + 1})`; }
      out = out ? s + ">" + out : s;
      if (s.startsWith("#") || document.querySelectorAll(out).length === 1) return out;
    }
    return "body>" + out;
  };
  const show = el => { const r = el.getBoundingClientRect(); Object.assign(box.style, { left: r.left + "px", top: r.top + "px", width: r.width + "px", height: r.height + "px" }); };
  const at = e => { const t = e.touches?.[0] || e.changedTouches?.[0] || e; return document.elementFromPoint(t.clientX, t.clientY); };
  const block = e => {
    if (!zapping || !e.isTrusted) return;
    e.preventDefault(); e.stopImmediatePropagation();
    if (e.type === "touchstart" || e.type === "touchmove" || e.type === "mousemove") { last = at(e); if (last) show(last); }
    if (e.type === "click" || e.type === "touchend") {
      const el = last || at(e); last = null;
      if (!el || el === document.body || el === document.documentElement) return;
      browser.runtime.sendMessage({ type: "zapped", selector: selector(el) });
      el.animate([{ opacity: 1, transform: "none" }, { opacity: 0, transform: "scale(.9)" }], 180);
    }
  };
  const kinds = ["touchstart", "touchmove", "touchend", "mousedown", "mouseup", "mousemove", "click"];
  const start = () => {
    if (zapping) return; zapping = true;
    box = document.createElement("div");
    box.style.cssText = "position:fixed;z-index:2147483647;pointer-events:none;border-radius:6px;background:#ff5a5a33;outline:2px solid #ff5a5a;transition:all .08s";
    document.documentElement.append(box);
    kinds.forEach(k => window.addEventListener(k, block, { capture: true, passive: false }));
  };
  const stop = () => { if (!zapping) return; zapping = false; box.remove(); kinds.forEach(k => window.removeEventListener(k, block, { capture: true })); };
  browser.runtime.onMessage.addListener(m => { if (m.type === "refresh") refresh(); if (m.type === "zapStart") start(); if (m.type === "zapStop") stop(); });
})();
