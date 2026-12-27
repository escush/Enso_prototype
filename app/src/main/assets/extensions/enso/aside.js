// 나란히 열기: 이 칸이 ‘보내는 칸’이면 누른 링크를 옆 칸으로 보내요. 앱이 정해 둔 칸에서만 움직여요.
(() => {
  if (self.ensoAside) return self.ensoAside(); // 이미 들어와 있으면 다시 물어보기만 해요.
  let on = false;
  const say = m => browser.runtime.sendNativeMessage("aside", m);
  const ask = () => say({}).then(yes => on = yes === true, () => on = false);
  self.ensoAside = ask; ask();
  browser.runtime.onMessage.addListener(m => { if (m.type === "aside") if (m.on) ask(); else on = false; });
  // 메뉴를 여는 단추나 같은 페이지 안의 이동은 그대로 둬요.
  const goes = a => {
    if (!a || a.hasAttribute("download") || a.matches("[role=button],[role=tab],[role=menuitem],[aria-haspopup],[aria-expanded],[aria-controls]")) return;
    let u; try { u = new URL(a.href.baseVal ?? a.href, document.baseURI); } catch { return; }
    if (/^https?:$/.test(u.protocol) && u.href.split("#")[0] !== location.href.split("#")[0]) return u.href;
  };
  addEventListener("click", e => {
    if (!on || !e.isTrusted || e.button || e.ctrlKey || e.metaKey || e.shiftKey || e.altKey) return;
    const path = e.composedPath(), at = path.findIndex(n => n.localName === "a" && n.hasAttribute?.("href")); if (at < 0) return;
    // 링크 안에 든 진짜 단추(‘저장’, ‘더 보기’)를 누른 거라면 링크가 아니에요.
    if (path.slice(0, at).some(n => n.matches?.("button,[role=button],input,select,textarea,video,audio"))) return;
    const url = goes(path[at]); if (!url) return;
    e.preventDefault(); e.stopImmediatePropagation(); say({ url }).catch(() => { location.href = url; });
  }, true);
})();
