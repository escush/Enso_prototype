// 페이지가 가려져도 보이는 것처럼 알려서, 소리와 동영상이 멈추지 않게 해요.
(() => {
  const page = document.wrappedJSObject, make = f => exportFunction(f, window);
  Object.defineProperty(page, "hidden", { get: make(() => false), configurable: true });
  Object.defineProperty(page, "visibilityState", { get: make(() => "visible"), configurable: true });
  for (const kind of ["visibilitychange", "webkitvisibilitychange", "pagehide", "blur"]) {
    const stop = e => { if (e.isTrusted && (e.target === document || e.target === window)) e.stopImmediatePropagation(); };
    window.addEventListener(kind, stop, true); if (kind.includes("visibility")) document.addEventListener(kind, stop, true);
  }
})();
