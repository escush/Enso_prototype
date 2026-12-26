// 고른 글을 폰 안에서 번역해요. 글을 이 페이지에 적어 두면 엔진이 페이지를 번역하듯 바꾸고, 바뀐 글을 앱에 알려 줘요.
const q = new URLSearchParams(location.hash.slice(1)), id = Number(q.get("id")), text = q.get("text") || "";
const say = m => browser.runtime.sendMessage({ type: "words", id, ...m });
const lines = text.split("\n").map(t => { const p = document.createElement("p"); p.textContent = t; document.body.append(p); return p; });
let wait = 0;
new MutationObserver(() => { clearTimeout(wait); wait = setTimeout(() => say({ step: "text", text: lines.map(p => p.textContent).join("\n") }), 120); }).observe(document.body, { subtree: true, childList: true, characterData: true });
(async () => {
  if (document.readyState !== "complete") await new Promise(r => addEventListener("load", r, { once: true }));
  const found = await browser.i18n.detectLanguage(text).catch(() => null), best = found?.languages?.[0];
  if (q.get("from")) document.documentElement.lang = q.get("from");
  say({ step: "ready", lang: best?.language || "", sure: !!found?.isReliable });
})();
