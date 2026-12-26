// 소리 없는 영상이 저절로 재생되지 않게 해요.
// 엔진은 페이지를 한 번 누른 뒤로는 모든 재생을 풀어 줘요. 그래야 광고 뒤의 본편이나 늦게 시작하는 영상이 막히지 않아요.
// 대신 누른 적 없는데 혼자 움직이는 영상(글 사이의 미리보기, 광고)은 여기서 걸러요.
(() => {
  if (globalThis.still) return void globalThis.still(true);
  let on = true, last = -1e9; const mine = new WeakSet(), held = new WeakSet();
  globalThis.still = yes => { on = yes; };
  addEventListener("pointerup", e => { if (e.isTrusted) last = performance.now(); }, { capture: true, passive: true });
  addEventListener("keydown", e => { if (e.isTrusted) last = performance.now(); }, { capture: true, passive: true });
  /** 그대로 두어도 되는 재생. 소리가 나거나, 방금 눌렀거나, 전에 눌러서 재생한 영상이거나, 카메라 같은 실시간 화면이에요. */
  const fine = v => {
    const since = performance.now() - last; if (since < 1000) mine.add(v);
    return !on || v.localName !== "video" || !(v.muted || !v.volume) || !!v.srcObject || mine.has(v) || since < 5000 || !!navigator.userActivation?.isActive;
  };
  const page = window.wrappedJSObject, proto = page.HTMLMediaElement.prototype, real = proto.play;
  exportFunction(function play() {
    let no = false; try { no = !fine(this); if (no) held.add(this); } catch {}
    return no ? page.Promise.reject(new page.DOMException("The play method is not allowed by the user agent or the platform in the current context, possibly because the user denied permission.", "NotAllowedError")) : real.call(this);
  }, proto, { defineAs: "play" });
  // 페이지의 코드가 아니라 autoplay 표시로 시작하는 영상은 시작하자마자 멈춰요.
  addEventListener("play", e => { const v = e.target; if (v.autoplay && !fine(v)) { held.add(v); v.pause(); } }, true);
  // 멈춰 둔 영상에 버튼이 없을 수 있어요. 누르면 재생해요. 사이트가 스스로 재생했으면 그대로 둬요.
  addEventListener("click", e => {
    if (!e.isTrusted) return;
    const v = [...document.querySelectorAll("video")].find(v => { if (!held.has(v) || !v.paused) return false; const r = v.getBoundingClientRect(); return e.clientX >= r.left && e.clientX <= r.right && e.clientY >= r.top && e.clientY <= r.bottom; });
    if (v) { held.delete(v); mine.add(v); setTimeout(() => { if (v.paused && v.isConnected) v.play().catch(() => {}); }, 300); }
  }, true);
  browser.runtime.onMessage.addListener(m => { if (m.type === "stillOff") on = false; });
})();
