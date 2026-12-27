// 영상 옆의 PIP 버튼. 누르면 영상이 페이지 위에 작은 창으로 떠서, 글이나 댓글을 내려 보면서 볼 수 있어요.
// 다른 탭으로 가면 앱이 같은 자리에서 작은 창을 이어 띄우고(tools.js의 mini), 돌아오면 다시 여기서 띄워요.
// 그 아래 버튼은 ‘플레이어로 보기’예요. 같은 방법으로 화면 가득 띄우고, 조작 버튼은 앱이 그 위에 그려요.
// 영상을 옮기거나 복사하지 않고 그 자리에서 맨 위층(popover)으로 올리기만 해서, 재생이 끊기지 않아요.
(() => {
  if (globalThis.pip) { globalThis.pip.turn(true); return; }
  if (!(document.documentElement instanceof HTMLElement) || !HTMLElement.prototype.showPopover) return;
  const top = window === window.top, SVG = "http://www.w3.org/2000/svg", MARK = "enso-pip", EDGE = 12;
  const box = el => el.getBoundingClientRect(), zoom = el => el.currentCSSZoom || 1;
  const say = m => browser.runtime.sendMessage(m).catch(() => {});
  const words = { pip: "PIP", player: "", back: "", close: "", play: "", pause: "", size: "", here: "", tags: ["pip"], ms: 3500 };
  // 유튜브의 플레이어에는 자막과 화질, 광고 건너뛰기가 들어 있어서 그대로 써요.
  const tube = /(^|\.)youtube(-nocookie)?\.com$/.test(location.hostname), tags = () => words.tags.filter(t => t !== "player" || !tube);
  let on = true;

  // ---- 그리기 ----
  const css = (el, s) => { for (const [k, v] of Object.entries(s)) el.style.setProperty(k, v, "important"); return el; };
  const icon = (size, d, fill) => {
    const s = document.createElementNS(SVG, "svg"); for (const [k, v] of Object.entries({ viewBox: "0 0 24 24", width: size, height: size, fill: "none", stroke: "#fff", "stroke-width": 1.8, "stroke-linecap": "round", "stroke-linejoin": "round" })) s.setAttribute(k, v);
    s.style.display = "block"; draw(s, d, fill); return s;
  };
  const draw = (s, d, fill) => { s.replaceChildren(...d.map((x, i) => { const p = document.createElementNS(SVG, "path"); p.setAttribute("d", x); if (fill?.[i]) { p.setAttribute("fill", "#fff"); p.setAttribute("stroke-width", 1); } return p; })); };
  const ART = {
    pip: [["M10.500 18.500H5.500A2.500 2.500 0 0 1 3 16V7.500A2.500 2.500 0 0 1 5.500 5h12A2.500 2.500 0 0 1 20 7.500v3", "M7 9l4 4M11.300 9.800V13.300H7.800", "M14.500 14h5.500a1 1 0 0 1 1 1v3.500a1 1 0 0 1-1 1h-5.500a1 1 0 0 1-1-1V15a1 1 0 0 1 1-1z"], [0, 0, 1]],
    back: [["M14 5h5v5M19 5l-6 6M10 19H5v-5M5 19l6-6"]], close: [["M6.500 6.500l11 11M17.500 6.500l-11 11"]],
    size: [["M19 10.500L10.500 19M19 15.500L15.500 19"]],
    player: [["M5.500 5h13A2.500 2.500 0 0 1 21 7.500v9a2.500 2.500 0 0 1-2.500 2.500h-13A2.500 2.500 0 0 1 3 16.500v-9A2.500 2.500 0 0 1 5.500 5z", "M10.200 9v6l5-3-5-3z"], [0, 1]],
    play: [["M8 5.500v13l10.500-6.500L8 5.500z"], [1]], pause: [["M7.500 5.500h3v13h-3zM13.500 5.500h3v13h-3z"], [1]],
  };
  /** 페이지의 모양에 물들지 않는, 맨 위층의 칸. */
  const layer = s => {
    const el = document.createElement("div"); el.setAttribute("popover", "manual"); el.setAttribute(MARK + "-ui", "");
    css(el, { all: "initial", position: "fixed", inset: "auto", margin: "0", padding: "0", border: "0", background: "none", overflow: "visible", "touch-action": "none", "-webkit-tap-highlight-color": "transparent", "user-select": "none", ...s });
    // 페이지의 다른 버튼이 함께 눌리지 않게 해요.
    for (const k of ["pointerdown", "pointerup", "pointermove", "pointercancel", "mousedown", "mouseup", "mousemove", "click", "dblclick", "touchstart", "touchmove", "touchend", "touchcancel", "contextmenu"]) el.addEventListener(k, e => e.stopPropagation(), { passive: true });
    return el;
  };
  // 전체 화면 중에는 그 칸 바깥의 버튼이 눌리지 않아서 안에 넣어요.
  const open = el => { if (!el.isConnected) (document.fullscreenElement || document.documentElement).append(el); el.style.setProperty("display", "block", "important"); if (!el.matches(":popover-open")) el.showPopover(); };
  const shut = el => { el?.remove(); };
  const button = (name, size, s, go) => {
    const b = document.createElement("div"); b.setAttribute("role", "button"); b.setAttribute("aria-label", words[name]); b.append(icon(size, ...ART[name]));
    css(b, { position: "absolute", display: "flex", "align-items": "center", "justify-content": "center", width: "44px", height: "44px", cursor: "pointer", ...s }); b.addEventListener("click", go); return b;
  };

  // ---- 영상 옆 버튼 ----
  let tag = null, seat = null, gone = 0, frame = 0;
  const fits = v => { const r = box(v); return v.videoWidth > 0 && r.width >= 160 && r.height >= 90 && v.mozHasAudio !== false && !(v.duration < 8) && v.checkVisibility?.({ visibilityProperty: true, opacityProperty: true }) !== false; };
  const seatAt = () => {
    const r = box(seat), l = Math.max(r.left, 0), t = Math.max(r.top, 0), b = Math.min(r.bottom, innerHeight), e = Math.min(r.right, innerWidth);
    if (!seat.isConnected || e - l < 120 || b - t < 70) return false;
    // 세로 영상(쇼츠)은 오른쪽 아래에 사이트 버튼이 몰려 있어서 조금 위에 둬요.
    // 버튼이 둘이면 위아래로 놓고, 영상이 낮으면 옆으로 놓아요.
    const z = zoom(tag), y = r.height > r.width * 1.1 ? t + (b - t) * .3 : (t + b) / 2, n = tag.childElementCount, up = b - t >= n * 44 + 12, w = up ? 44 : n * 44, h = up ? n * 44 : 44;
    css(tag, { left: (e - w - 10) / z + "px", top: (y - h / 2) / z + "px", width: w + "px", height: h + "px", "flex-direction": up ? "column" : "row" }); return true;
  };
  const follow = () => { frame = 0; if (!tag || !seat) return; if (Date.now() > gone || !on || !seatAt()) return hide(); frame = requestAnimationFrame(follow); };
  const hide = () => { cancelAnimationFrame(frame); frame = 0; const t = tag; tag = seat = null; if (!t) return; css(t, { opacity: "0", "pointer-events": "none" }); setTimeout(() => shut(t), 200); };
  const offer = v => {
    if (!on || now || !tags().length || !fits(v) || /^(video|i?frame)$/.test(document.fullscreenElement?.localName)) return;
    gone = Date.now() + (words.ms || 3500); if (seat === v) return; hide(); seat = v;
    tag = layer({ opacity: "0", transition: "opacity .16s", background: "rgba(66,66,70,.78)", "border-radius": "10px" });
    for (const t of tags()) tag.append(button(t, 25, { position: "static", flex: "none" }, () => { const x = seat; hide(); if (x) lift(x, { full: t === "player" }); }));
    if (!seatAt()) { tag = seat = null; return; }
    try { open(tag); css(tag, { display: "flex" }); } catch { tag = seat = null; return; }
    requestAnimationFrame(() => tag && css(tag, { opacity: "1" })); frame = requestAnimationFrame(follow);
  };
  let down = null;
  addEventListener("pointerdown", e => { down = on && e.isPrimary ? [e.clientX, e.clientY] : null; }, { capture: true, passive: true });
  addEventListener("pointerup", e => {
    if (!down || Math.hypot(e.clientX - down[0], e.clientY - down[1]) > 12 || e.target?.hasAttribute?.(MARK + "-ui")) return;
    // 레딧처럼 영상을 부품(섀도 돔) 안에 넣어 둔 사이트도 있어요. 누른 길을 따라가며 찾아요.
    const inner = e.composedPath().map(n => n.openOrClosedShadowRoot).filter(Boolean).flatMap(n => [...n.querySelectorAll("video")]);
    const v = [...document.querySelectorAll("video"), ...inner].filter(v => { const r = box(v); return e.clientX >= r.left && e.clientX <= r.right && e.clientY >= r.top && e.clientY <= r.bottom && fits(v); }).pop(); if (v) offer(v);
  }, { capture: true, passive: true });
  // 엔진의 조작 막대가 달린 영상을 누르면 위의 두 신호가 오지 않고, 손가락이 닿고 떨어진 것만 알 수 있어요.
  const bare = e => { const v = e.composedPath()[0]; return on && v?.localName === "video" && v.controls && e.changedTouches.length === 1 ? v : null; };
  let touch = null;
  addEventListener("touchstart", e => { const t = e.changedTouches[0]; touch = e.touches.length === 1 && bare(e) ? [t.clientX, t.clientY] : null; }, { capture: true, passive: true });
  addEventListener("touchend", e => { const v = touch && bare(e), t = e.changedTouches[0]; if (v && Math.hypot(t.clientX - touch[0], t.clientY - touch[1]) <= 12) offer(v); touch = null; }, { capture: true, passive: true });
  document.addEventListener("playing", e => {
    const v = e.target; if (now?.v === v) return face(); if (!on || v.localName !== "video") return;
    // 유튜브는 재생을 시작한 뒤에야 영상을 제자리에 놓아요. 자리가 잡힐 때까지 조금 기다려요.
    let n = 0; const wait = () => { if (v.paused || v.muted || !v.volume || now || seat === v) return; offer(v); if (seat !== v && n++ < 6) setTimeout(wait, 400); }; wait();
  }, true);
  for (const k of ["pause", "ended"]) document.addEventListener(k, e => { if (now?.v === e.target) face(); }, true);

  // ---- 작은 창 ----
  // now.v는 이 프레임의 영상(없으면 안쪽 프레임의 것), now.el은 맨 위층으로 올린 것(영상이나 프레임), now.win은 그 위의 버튼 막.
  let now = null, rested = null, corner = [1, 1], scale = 1, ready = null;
  const RULE = `[${MARK}]{position:fixed!important;inset:auto!important;left:var(--enso-x,0px)!important;top:var(--enso-y,0px)!important;width:var(--enso-w,100vw)!important;height:var(--enso-h,100vh)!important;min-width:0!important;min-height:0!important;max-width:none!important;max-height:none!important;margin:0!important;padding:0!important;border:0!important;border-radius:var(--enso-r,0px)!important;outline:0!important;box-shadow:none!important;background:#000!important;object-fit:var(--enso-fit,contain)!important;object-position:center!important;transform:none!important;translate:none!important;scale:none!important;rotate:none!important;opacity:1!important;visibility:visible!important;filter:none!important;clip-path:none!important;mask:none!important;transition:none!important;animation:none!important;pointer-events:none!important;display:block!important;overflow:hidden!important}[${MARK}]::backdrop{display:none!important}`;
  const rule = () => ready ||= browser.runtime.sendMessage({ type: "pipRule", css: RULE }).catch(() => { ready = null; });
  const put = (el, k, v) => { if (el.style.getPropertyValue(k) !== v) el.style.setProperty(k, v); };

  /** 창의 크기와 네 구석의 자리. scale은 손으로 바꾼 크기예요. 앱의 작은 창과 같은 셈이에요. */
  const size = () => {
    const W = innerWidth - EDGE * 2, H = innerHeight - EDGE * 2, ratio = Math.min(3, Math.max(.4, now.ratio || 16 / 9)), most = Math.min(W * .56, 320), tall = H * .4;
    const base = most / ratio > tall ? tall * ratio : most, high = Math.max(base, Math.min(W, H * .75 * ratio)), low = Math.min(base, ratio < 1 ? 120 : 160);
    const w = Math.min(high, Math.max(low, base * scale)); return { w, h: w / ratio, X: Math.max(0, W - w), Y: Math.max(0, H - w / ratio), ratio, base, low, high };
  };
  /** 창의 너비를 바꿔요. 붙어 있는 구석은 그대로예요. */
  const fit = w => { const s = size(); scale = Math.min(s.high, Math.max(s.low, w)) / s.base; lay(); };
  const lay = (x, y) => {
    if (now.full) { const z = zoom(now.el); for (const [k, v] of [["w", innerWidth], ["h", innerHeight]]) put(now.el, "--enso-" + k, v / z + "px"); return; }
    const s = size(), at = [x ?? s.X * corner[0], y ?? s.Y * corner[1]]; now.at = at;
    for (const el of [now.el, now.win]) {
      const z = zoom(el), n = { x: at[0] + EDGE, y: at[1] + EDGE, w: s.w, h: s.h };
      if (el === now.win) css(el, { left: n.x / z + "px", top: n.y / z + "px", width: n.w / z + "px", height: n.h / z + "px" });
      else { for (const k in n) put(el, "--enso-" + k, n[k] / z + "px"); put(el, "--enso-r", 16 / z + "px"); }
    }
  };
  const slide = () => {
    const from = now.at, s = size(), to = [s.X * corner[0], s.Y * corner[1]], t0 = performance.now(), my = now; cancelAnimationFrame(my.run);
    const step = t => { if (now !== my) return; const k = Math.min(1, (t - t0) / 260), e = 1 - (1 - k) ** 3; lay(from[0] + (to[0] - from[0]) * e, from[1] + (to[1] - from[1]) * e); if (k < 1) my.run = requestAnimationFrame(step); }; my.run = requestAnimationFrame(step);
  };
  /** 재생 버튼의 모양. 안쪽 프레임의 영상이면 위로 알려요. */
  const face = () => {
    if (!now) return; if (now.v) now.playing = !now.v.paused;
    if (!top) { if (now.v) say({ type: "pip", act: "state", playing: now.playing }); return; }
    if (now.play) { const k = now.playing ? "pause" : "play"; draw(now.play.firstChild, ...ART[k]); now.play.setAttribute("aria-label", words[k]); }
  };
  const flip = () => { const v = now?.v; if (!v) return say({ type: "pip", act: "flip" }); if (v.paused) v.play().catch(() => {}); else v.pause(); };
  const glass = () => {
    const win = layer({ "border-radius": "16px", "box-shadow": "0 6px 28px rgba(0,0,0,.34)", overflow: "hidden", cursor: "pointer" }), veil = document.createElement("div"); let timer = 0;
    css(veil, { position: "absolute", inset: "0", background: "rgba(0,0,0,.46)", opacity: "0", "pointer-events": "none", transition: "opacity .16s" });
    const show = yes => { clearTimeout(timer); css(veil, { opacity: yes ? "1" : "0", "pointer-events": yes ? "auto" : "none" }); win.shown = yes; if (yes) timer = setTimeout(() => show(false), 3000); };
    now.play = button("pause", 28, { left: "calc(50% - 26px)", top: "calc(50% - 26px)", width: "52px", height: "52px" }, () => { flip(); show(true); });
    veil.append(button("back", 19, { left: "0", top: "0" }, () => end({ look: true })), button("close", 19, { right: "0", top: "0" }, () => end({ stop: true })), now.play); win.append(veil);
    // 화면 안쪽 아래 구석의 손잡이. 끌면 크기가 바뀌어요.
    const grip = button("size", 19, { bottom: "0", cursor: "nwse-resize" }, () => {}); veil.append(grip);
    const side = () => css(grip, corner[0] ? { left: "0", right: "auto", transform: "scaleX(-1)" } : { left: "auto", right: "0", transform: "none" }); win.side = side; side();
    // 누르면 버튼이 나오고, 끌면 네 구석으로 옮겨요. 끄는 동안 페이지가 움직이거나 ‘당겨서 새로고침’이 걸리지 않게 해요.
    let hold = null, pinch = null;
    /** 크기를 다 바꿨어요. 다음에도 같은 크기로 띄우게 앱에 알려요. */
    const sized = () => { win.held = false; say({ type: "pipScale", scale }); show(win.shown); };
    // 두 손가락으로 벌리거나 오므리면 크기가 바뀌어요. 한 손가락이 창 밖에 있어도 돼요.
    const two = e => {
      if (e.touches.length !== 2 || !now) return; const [a, b] = e.touches, d = Math.max(1, Math.hypot(a.clientX - b.clientX, a.clientY - b.clientY));
      if (pinch) return fit(pinch.w * d / pinch.d); hold = null; win.held = true; clearTimeout(timer); cancelAnimationFrame(now.run); pinch = { d, w: size().w }; lay();
    };
    win.addEventListener("touchstart", two, { passive: true }); win.addEventListener("touchmove", e => { e.preventDefault(); two(e); }, { passive: false });
    for (const k of ["touchend", "touchcancel"]) win.addEventListener(k, e => { if (pinch && e.touches.length < 2) { pinch = null; sized(); } }, { passive: true });
    const drag = e => { const s = size(); lay(Math.min(s.X, Math.max(0, hold.at[0] + e.clientX - hold.x)), Math.min(s.Y, Math.max(0, hold.at[1] + e.clientY - hold.y))); };
    // 가운데를 눌러 버튼을 꺼내는 순간 그 버튼까지 눌리지 않게, 손을 댈 때 이미 보이던 버튼만 받아요.
    const on = e => e.target.closest?.("[role=button]") || null; let hit = null;
    win.addEventListener("click", e => { if (on(e) !== hit) e.stopPropagation(); }, true);
    win.addEventListener("pointerdown", e => { if (!e.isPrimary || pinch) return; hit = on(e); hold = { x: e.clientX, y: e.clientY, at: now.at, move: false, tap: !hit, grip: hit === grip && size().w }; });
    win.addEventListener("pointermove", e => {
      if (!hold || !now || (!hold.move && Math.hypot(e.clientX - hold.x, e.clientY - hold.y) < 9)) return;
      if (!hold.move) { if (hold.grip) { clearTimeout(timer); hold.x = e.clientX; hold.y = e.clientY; lay(); } hold.move = win.held = true; cancelAnimationFrame(now.run); try { win.setPointerCapture(e.pointerId); } catch {} }
      // 위쪽 구석에 붙어 있으면 손잡이가 아래로도 움직여요. 아래쪽에 붙어 있으면 옆으로 끈 만큼만 봐요.
      if (hold.grip) { const { ratio } = size(), x = (e.clientX - hold.x) * (corner[0] ? -1 : 1), y = e.clientY - hold.y; return fit(hold.grip + (corner[1] ? x : (x + y / ratio) / (1 + 1 / ratio ** 2))); }
      const p = hold.last; if (!p || e.timeStamp - p[2] > 24) { hold.v = p ? [(e.clientX - p[0]) / (e.timeStamp - p[2]), (e.clientY - p[1]) / (e.timeStamp - p[2])] : [0, 0]; hold.last = [e.clientX, e.clientY, e.timeStamp]; }
      drag(e);
    });
    const up = e => {
      const h = hold, tap = e.type === "pointerup"; if (h && tap && Math.hypot(e.clientX - h.x, e.clientY - h.y) >= 9) h.move = true; if (h?.move && now && tap && !h.grip) drag(e); hold = null; if (!h || !now) return; win.held = false; if (h.grip) { if (h.move) sized(); return; }
      // 튕기듯 놓으면 가던 쪽 구석으로 가요.
      if (h.move) { const s = size(), [vx, vy] = h.last && e.timeStamp - h.last[2] < 90 ? h.v : [0, 0]; corner = [now.at[0] + vx * 160 > s.X / 2 ? 1 : 0, now.at[1] + vy * 160 > s.Y / 2 ? 1 : 0]; side(); slide(); } else if (h.tap && tap) show(!win.shown);
    };
    win.addEventListener("pointerup", up); win.addEventListener("pointercancel", up); return win;
  };
  /** 빈자리의 크기. 화면을 돌리거나 접어도 맞게, 가득 차 있던 쪽은 비율로 적어 둬요. */
  const room = (el, c) => {
    const w = el.offsetWidth, h = el.offsetHeight, up = /absolute|fixed/.test(c.position) ? el.offsetParent : el.parentElement, u = up && getComputedStyle(up), n = k => parseFloat(u?.getPropertyValue(k)) || 0;
    if (!up || !w || !h) return { width: w + "px", height: h + "px" };
    if (/absolute|fixed/.test(c.position)) return { width: w >= up.clientWidth - 2 ? "100%" : w + "px", height: h >= up.clientHeight - 2 ? "100%" : h + "px" };
    return w >= up.clientWidth - n("padding-left") - n("padding-right") - 2 ? { width: "100%", height: "auto", "aspect-ratio": w + " / " + h } : { width: w + "px", height: h + "px" };
  };
  /** 영상이 있던 자리를 지키는 칸. 이게 없으면 글이 위로 올라붙어요. */
  const stand = el => {
    const c = getComputedStyle(el), d = document.createElement("div"), t = document.createElement("div"); d.setAttribute(MARK + "-ui", "");
    const s = {}; for (const k of ["position", "left", "top", "right", "bottom", "margin", "float", "flex", "align-self", "justify-self", "grid-area", "transform", "border-radius"]) s[k] = c.getPropertyValue(k);
    css(d, { ...s, "box-sizing": "border-box", display: c.display.startsWith("inline") ? "inline-flex" : "flex", ...room(el, c), "max-width": "100%", "vertical-align": c.verticalAlign, background: "#111214", overflow: "hidden", "pointer-events": "none" });
    css(t, { all: "initial", display: "flex", width: "100%", height: "auto", "align-items": "center", "justify-content": "center", font: "500 13px system-ui, sans-serif", color: "rgba(255,255,255,.62)", "text-align": "center" }); t.textContent = words.here; d.append(t); el.after(d); return d;
  };
  /** 영상(이나 영상이 든 프레임)을 작은 창으로 띄워요. */
  const lift = async (el, { ratio, playing, full = false } = {}) => {
    if (now || !el.isConnected) return;
    const v = el.localName === "video" ? el : null; hide(); rested = null;
    if (document.fullscreenElement) { await document.exitFullscreen().catch(() => {}); await new Promise(r => setTimeout(r, 250)); }
    await rule(); if (now || !el.isConnected || !on) return;
    now = { v, el, full, ratio: ratio || v.videoWidth / v.videoHeight, playing: v ? !v.paused : playing };
    // 플레이어에서는 앱이 버튼을 그려서, 영상에 원래 달린 버튼은 잠깐 꺼 둬요.
    if (full && v?.controls) { v.controls = false; now.controls = true; }
    // 프레임 안이면 영상을 프레임에 꽉 채우고, 바깥 페이지가 그 프레임을 작은 창으로 띄워요.
    try { now.stand = stand(el); el.setAttribute(MARK, ""); el.setAttribute("popover", "manual"); el.showPopover(); } catch { return end(); }
    if (!top) say({ type: "pip", act: "lift", ratio: now.ratio, playing: now.playing, full });
    else if (full) { lay(); say({ type: "player", on: true, ratio: now.ratio }); } else { now.win = glass(); open(now.win); lay(); face(); }
    now.guard = setInterval(watch, 500);
  };
  const lower = () => {
    const n = now; if (!n) return; now = null; clearInterval(n.guard); cancelAnimationFrame(n.run); shut(n.win); shut(n.stand);
    if (n.el.matches(":popover-open")) n.el.hidePopover(); n.el.removeAttribute("popover"); n.el.removeAttribute(MARK); for (const k of ["x", "y", "w", "h", "r", "fit"]) n.el.style.removeProperty("--enso-" + k);
    if (n.controls) n.v.controls = true; if (n.full && top) say({ type: "player", on: false });
    return n;
  };
  /** 작은 창을 끝내요. stop이면 영상도 멈추고, look이면 영상이 있던 곳을 보여 줘요. far는 다른 프레임이 시킨 일이에요. */
  const end = ({ stop, look, far } = {}) => {
    const n = lower(); rested = null; if (!n) return;
    if (stop && n.v) n.v.pause(); if (look) { const r = box(n.el); if (r.top < 0 || r.bottom > innerHeight) n.el.scrollIntoView({ block: "center", behavior: "smooth" }); }
    if (!far && (!top || !n.v)) say({ type: "pip", act: "end", stop, look });
  };
  const watch = () => {
    if (!now) return; const el = now.el;
    if (!el.isConnected || !el.hasAttribute(MARK) || !el.matches(":popover-open")) return end();
    // 유튜브가 다음 영상으로 바꾸면 영상의 비율도 달라져요.
    if (now.v?.videoWidth) { const r = now.v.videoWidth / now.v.videoHeight; if (Math.abs(r - now.ratio) > .02) { now.ratio = r; if (!top) say({ type: "pip", act: "ratio", ratio: r }); else if (!now.full) slide(); } }
    if (top && !now.full) { const here = el.getClientRects().length > 0; css(now.win, { visibility: here ? "visible" : "hidden" }); if (here && !now.win.held) lay(now.at[0], now.at[1]); }
  };
  addEventListener("resize", () => { if (now && top) lay(); });
  addEventListener("pagehide", () => { if (now?.full) end(); });
  // 영상을 전체 화면으로 보면 작은 창은 필요 없어요. 버튼은 전체 화면 위로 다시 올려요.
  document.addEventListener("fullscreenchange", () => { if (document.fullscreenElement) { if (now) end(); } hide(); });

  browser.runtime.onMessage.addListener(m => {
    if (m.type === "pipOff") return void turn(false);
    if (m.type === "pipScale") { if (now?.win?.held) return; scale = m.scale; if (now && top) lay(); return; }
    if (m.type !== "pip") return;
    if (m.act === "lift" && m.frame) { const f = [...document.querySelectorAll("iframe,frame")].find(f => browser.runtime.getFrameId(f) === m.frame); if (f) lift(f, m); return; }
    if (!now || m.frame === browser.runtime.getFrameId(window)) return;
    if (m.act === "end") end({ stop: m.stop, look: m.look, far: true });
    if (m.act === "flip" && now.v) flip();
    if (m.act === "state" && !now.v) { now.playing = m.playing; face(); }
    if (m.act === "ratio" && !now.v) { now.ratio = m.ratio; if (top && !now.full) slide(); }
  });
  const turn = yes => { on = yes; if (!yes) { hide(); end(); } };
  globalThis.pip = {
    turn,
    /** 플레이어로 보는 영상. 안쪽 프레임의 영상이면 그 프레임만 답해요. */
    film: () => now?.full && now.v || null,
    /** 앱이 플레이어를 열거나 끝내요. pip면 이어서 작은 창으로 띄워요. */
    async player(m, film) {
      if (m.off) { const v = now?.full && now.v; if (!now?.full) return; end({ far: true }); if (m.pip && v) lift(v); return; }
      if (m.fit) { if (now?.full && now.v) put(now.el, "--enso-fit", m.fit); return; }
      const v = film(); if (v?.localName !== "video" || !v.videoWidth || v.paused && !m.any) return; if (now) end(); lift(v, { full: true });
    },
    /** 다른 탭으로 가면 앱이 이어 띄워요. 그동안 영상을 제자리에 내려놓아요. */
    rest() { if (now?.full) end(); if (!now) return rested && top ? corner : null; const n = now; if (!n.v) return null; end(); rested = n.v; return top ? corner : null; },
    /** 탭으로 돌아왔어요. 앱의 작은 창에서 닫거나 되돌렸으면 다시 띄우지 않아요. */
    wake(at, done) { const v = rested; rested = null; if (at) corner = at; if (v && !done && v.isConnected) lift(v); },
  };
  browser.runtime.sendMessage({ type: "pipWords" }).then(w => { if (w?.scale) scale = w.scale; Object.assign(words, w || {}); }).catch(() => {});
})();
