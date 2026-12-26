// 로그인 칸에 커서가 오면 앱에 알리고, 비밀번호 앱에서 고른 로그인 정보를 넣은 뒤 로그인 버튼까지 눌러 줘요.
// 엔진은 비밀번호 칸이 있는 양식만 로그인으로 봐서, 아이디부터 묻는 사이트에서는 비밀번호 앱을 부르지 않아요. 그래서 여기서 직접 찾아요.
// 페이지에 적혀 있는 비밀번호는 읽어서 보내지 않아요.
(() => {
  const doc = Math.random().toString(36).slice(2) + Date.now().toString(36), top = window === window.top;
  const send = m => browser.runtime.sendMessage({ ...m, doc }).catch(() => {});
  const box = el => el.getBoundingClientRect();
  const shown = el => { if (el.closest("[aria-hidden=true]")) return false; const r = box(el); return r.width > 1 && r.height > 1 && (el.checkVisibility ? el.checkVisibility({ opacityProperty: true, visibilityProperty: true }) : getComputedStyle(el).visibility !== "hidden"); };

  // ---- 칸 알아보기 ----
  const TYPES = new Set(["text", "email", "tel", "password", "number"]);
  const NOT = /search|query|keyword|captcha|otp|one.?time|verif|auth.?(num|code|no)|coupon|promo|address|addr|zip|postal|birth|jumin|nick|card|cvc|cvv|amount|price|comment|reply|subject|message|검색|자동.?입력|인증|쿠폰|주소|우편|생년|주민|닉네임|카드|금액|댓글|제목|내용/i;
  const NAME = /(^|[^a-z])(id|uid|usr|uname)([^a-z]|$)|user|login|logon|sign.?in|account|identifier|member|mb_?id|e-?mail|phone|mobile|아이디|이메일|메일|계정|휴대폰|휴대전화|핸드폰|전화번호|회원번호/i;
  const PLACE = /log.?in|log.?on|sign.?in|signin|auth|account|passport|\bsso\b|member|session|로그인/i;
  const autos = el => (el.getAttribute("autocomplete") || "").toLowerCase().split(/\s+/);
  const words = el => [el.name, el.id, el.placeholder, el.getAttribute("aria-label"), el.title, el.labels && [...el.labels].map(l => l.textContent).join(" ")].filter(Boolean).join(" ").replace(/\s+/g, " ").slice(0, 200);
  const input = el => el instanceof HTMLInputElement && TYPES.has(el.type) && !el.disabled && !el.readOnly;
  const secret = el => {
    if (!input(el)) return false; const a = autos(el);
    if (a.includes("one-time-code") || a.some(x => x.startsWith("cc-")) || (el.maxLength > 0 && el.maxLength < 4)) return false;
    return el.type === "password" ? !/cvc|cvv|card|otp|주민|카드/i.test(words(el)) : a.includes("current-password") || (el.type === "text" && /passw|passwd|비밀번호/i.test(el.name + " " + el.id));
  };
  const fresh = el => autos(el).includes("new-password");
  const named = el => {
    if (!input(el) || secret(el) || el.type === "number" || /search|combobox/.test(el.getAttribute("role") || "")) return false;
    const a = autos(el); if (a.includes("username") || a.includes("webauthn")) return true; if (a.includes("one-time-code") || a.some(x => x.startsWith("cc-"))) return false;
    const w = words(el); return !NOT.test(w) && (a.includes("email") || el.type === "email" || NAME.test(w));
  };
  /** 그늘(섀도 DOM) 안까지 모든 칸. */
  const inputs = root => [...root.querySelectorAll("*")].flatMap(el => { const deep = el.openOrClosedShadowRoot; return [...(el instanceof HTMLInputElement ? [el] : []), ...(deep ? inputs(deep) : [])]; });
  /** 한 묶음으로 볼 곳: 양식이 있으면 양식, 없으면 비밀번호 칸이 함께 든 가장 가까운 상자. */
  const area = el => {
    if (el.form && (secret(el) || [...el.form.elements].some(x => secret(x) && shown(x)))) return el.form;
    let at = el; for (let i = 0; i < 9 && at; i++) { at = at.parentElement || at.getRootNode()?.host; if (at && at !== document.body && inputs(at).some(x => x !== el && (secret(x) || secret(el)) && shown(x))) return at; }
    return el.form || null;
  };
  /** 커서가 있는 칸이 로그인 칸이면 그 묶음의 칸들과, 얼마나 확실한지. */
  const group = el => {
    const where = area(el), all = (where ? (where instanceof HTMLFormElement ? [...where.elements].filter(x => x instanceof HTMLInputElement) : inputs(where)) : [el]).filter(x => x === el || (input(x) && shown(x)));
    const locks = all.filter(secret), sign = locks.length > 1 || locks.some(fresh), kinds = new Map(locks.map(x => [x, "pw"]));
    if (locks.length) {
      // 비밀번호 바로 위의 칸이 아이디예요. 이름으로 알아볼 수 있는 칸이 있으면 그 칸이 먼저예요.
      const before = all.slice(0, all.indexOf(locks[0])).filter(x => !secret(x) && x.type !== "number");
      const id = before.filter(named).pop() || before.filter(x => !NOT.test(words(x))).pop() || all.find(x => named(x)); if (id) kinds.set(id, "id");
    } else if (named(el)) kinds.set(el, "id");
    if (!kinds.has(el)) return null;
    const a = autos(el), f = where instanceof HTMLFormElement ? where : null;
    const sure = locks.length > 0 || a.includes("username") || a.includes("webauthn") || PLACE.test(location.hostname + location.pathname + " " + document.title + " " + (f ? [f.id, f.name, f.className, f.getAttribute("action")].join(" ") : "")) || !!button(el, where, true);
    // 소식을 받아 보는 이메일 칸은 로그인이 아니에요.
    if (!sure && /구독|뉴스레터|newsletter|subscri/i.test((where || el.parentElement)?.outerHTML.slice(0, 3000) || "")) return null;
    return { all, kinds, sign, sure };
  };

  // ---- 앱에 알리기 ----
  const nums = new WeakMap(), byNum = new Map(); let next = 1, at = null, left = null, sent = "", timer = 0, drag = false;
  const num = el => { if (!nums.has(el)) { nums.set(el, next); byNum.set(next++, new WeakRef(el)); } return nums.get(el); };
  const active = () => { let a = document.activeElement; while (a?.openOrClosedShadowRoot?.activeElement) a = a.openOrClosedShadowRoot.activeElement; return a; };
  const spot = el => { const r = box(el), v = window.visualViewport; return { x: r.left, y: r.top, w: r.width, h: r.height, vx: v?.offsetLeft || 0, vy: v?.offsetTop || 0, scale: v?.scale || 1, sx: window.mozInnerScreenX || 0, sy: window.mozInnerScreenY || 0, ratio: devicePixelRatio, top }; };
  const tell = (el, tap) => {
    const g = group(el); if (!g) { off(); return; }
    at = el; drag = false; const r = spot(el); sent = Math.round(r.x) + "," + Math.round(r.y);
    send({ type: "login", origin: location.origin, on: num(el), tap, sure: g.sure, sign: g.sign, spot: r, fields: g.all.map(x => ({ n: num(x), id: x.id, name: x.name, type: x.type, auto: x.getAttribute("autocomplete") || "", hint: (x.placeholder || x.getAttribute("aria-label") || "").slice(0, 80), kind: g.kinds.get(x) || "", w: box(x).width, h: box(x).height, full: !!x.value })) });
  };
  const off = () => { if (at) { at = null; send({ type: "loginOff" }); } };
  const target = e => { const el = e.composedPath()[0]; return input(el) ? el : null; };
  addEventListener("focusin", e => {
    const el = target(e); if (!el) return;
    // 비밀번호 앱의 확인 화면에서 돌아온 거면 다시 띄우지 않아요.
    if (el === left) { left = null; at = el; return; }
    left = null; if (document.hasFocus()) tell(el, false);
  }, true);
  addEventListener("click", e => { const el = target(e); if (el && e.isTrusted && el === active()) tell(el, true); }, true);
  addEventListener("focusout", () => setTimeout(() => { if (at && document.hasFocus() && active() !== at) off(); }, 60), true);
  addEventListener("blur", e => { if (e.target === window) left = at; }, true);
  addEventListener("input", e => { const el = target(e); if (el && el === at && e.isTrusted) send({ type: "loginTyped" }); }, true);
  addEventListener("pagehide", () => { off(); left = null; });
  // 키보드가 올라오거나 페이지가 움직이면 칸의 자리도 바뀌어요. 손으로 페이지를 밀면 목록을 치워요.
  addEventListener("touchmove", () => { if (at && !drag) { drag = true; send({ type: "loginAway" }); } }, { capture: true, passive: true });
  const moved = () => { if (!at || drag) return; clearTimeout(timer); timer = setTimeout(() => { if (!at?.isConnected) return; const r = spot(at), now = Math.round(r.x) + "," + Math.round(r.y); if (now !== sent) { sent = now; send({ type: "loginMoved", spot: r }); } }, 110); };
  addEventListener("scroll", moved, { capture: true, passive: true }); addEventListener("resize", moved); window.visualViewport?.addEventListener("resize", moved); window.visualViewport?.addEventListener("scroll", moved);

  // ---- 채우기 ----
  const put = (el, text) => {
    if (el.value === text) return true;
    const key = kind => el.dispatchEvent(new KeyboardEvent(kind, { bubbles: true, composed: true, cancelable: true }));
    key("keydown"); el.value = text; el.dispatchEvent(new InputEvent("input", { bubbles: true, composed: true, inputType: "insertReplacementText", data: text })); key("keyup"); el.dispatchEvent(new Event("change", { bubbles: true, composed: true }));
    return el.value === text || (el.maxLength > 0 && text.startsWith(el.value) && !!el.value);
  };

  // ---- 로그인 버튼 ----
  const GO = /^(로그인|로그인하기|다음|다음으로|계속|계속하기|확인|시작하기|log ?in|log ?on|sign ?in|next|continue|submit)( ?[>→›»]?)$/i, NEAR = /로그인|다음|계속|log.?in|sign.?in|next|continue|submit/i;
  const STOP = /보기|표시|숨기|찾기|잊|재설정|가입|만들기|취소|닫기|이전|지우기|삭제|qr|패스키|passkey|지문|생체|다른|간편|일회용|유지|저장|비회원|구글|네이버|카카오|애플|페이스북|google|naver|kakao|apple|facebook|github|microsoft|twitter|show|hide|forgot|reset|regist|sign.?up|create|cancel|close|back|clear|remember|another|other|sso|phone|(^|[^a-z])with([^a-z]|$)/i;
  const label = b => (b.localName === "input" ? b.value || b.alt : b.innerText || b.getAttribute("aria-label") || b.title || b.querySelector?.("img[alt]")?.alt || "").replace(/\s+/g, " ").trim().slice(0, 60);
  /** 이 칸 다음에 누를 버튼. [strict]면 이름까지 로그인다운 것만. */
  function button(el, where, strict) {
    const pick = root => {
      const all = [...root.querySelectorAll("button,input[type=submit],input[type=image],input[type=button],a,[role=button]")].filter(shown).map(b => {
        const t = label(b), id = [b.id, b.className, b.name].filter(x => typeof x === "string").join(" "); let n = 0;
        if (GO.test(t)) n += 6; else if (t.length < 16 && NEAR.test(t)) n += 3; else if (!t && NEAR.test(id)) n += 3;
        if (STOP.test(t) && !GO.test(t)) n -= 9;
        if ((b.localName === "button" && b.type === "submit" && b.form) || (b.localName === "input" && b.type !== "button")) n += strict ? 0 : 3;
        if (el.compareDocumentPosition(b) & 4) n += 1; else n -= 2;
        return [n, b];
      }).filter(x => x[0] >= 4);
      return all.sort((a, b) => b[0] - a[0])[0]?.[1];
    };
    if (where) { const b = pick(where); if (b) return b; if (where instanceof HTMLFormElement && where.id) { const far = [...where.elements].find(x => x.type === "submit" && shown(x)); if (far) return far; } }
    let up = where || el; for (let i = 0; i < 7; i++) { up = up.parentElement || up.getRootNode()?.host; if (!up || up === document.documentElement) return; const b = pick(up); if (b) return b; }
  }
  /** 사람이 직접 해야 하는 확인이 있으면 누르지 않아요. */
  const human = where => [...document.querySelectorAll("iframe")].some(f => /recaptcha\/(api2|enterprise)\/(anchor|bframe)|hcaptcha\.com|challenges\.cloudflare\.com|arkoselabs|funcaptcha/i.test(f.src) && !/size=invisible/.test(f.src) && shown(f))
    || (where ? inputs(where) : []).some(x => shown(x) && !x.value && x.type !== "hidden" && /captcha|자동.?입력|otp|인증/i.test(words(x)));
  const wait = ms => new Promise(ok => setTimeout(ok, ms));
  const press = async el => {
    const where = area(el) || el.form; await wait(180);
    if (!el.isConnected) return "gone"; if (human(where)) return "human";
    let b = button(el, where); for (let i = 0; i < 14 && b && (b.disabled || b.getAttribute("aria-disabled") === "true"); i++) { await wait(100); if (!el.isConnected) return "gone"; b = button(el, where); }
    if (b && !b.disabled) { b.click(); return "click"; }
    if (b) return "off";
    if (el.form) { el.form.requestSubmit(); return "submit"; }
    for (const kind of ["keydown", "keypress", "keyup"]) el.dispatchEvent(new KeyboardEvent(kind, { key: "Enter", code: "Enter", keyCode: 13, which: 13, bubbles: true, composed: true, cancelable: true })); return "enter";
  };
  const jobs = {
    // 고른 로그인 정보를 넣어요. 비밀번호 칸이 아직 없으면 앱이 들고 있다가 다음 화면에서 이어서 넣어요.
    async fill(m) {
      if (m.doc !== doc) return; let left = 0, last = null, open = !!m.secret;
      for (const f of m.values) { const el = byNum.get(f.n)?.deref(); if (!el?.isConnected || !input(el) || !shown(el)) { left++; continue; } if (put(el, f.value)) last = el; else left++; }
      if (m.secret && last) { const near = inputs(area(last) || document).filter(x => secret(x) && !fresh(x) && shown(x) && !x.value); if (near.length === 1 && put(near[0], m.secret)) { last = near[0]; open = false; } }
      // 누르면 페이지가 바뀔 수 있어서 답을 먼저 보내요.
      if (m.go && last && !left) setTimeout(press, 0, last); return { left, open };
    },
    // 아이디를 넣고 넘어간 다음 화면. 비밀번호 칸이 하나만 있고 비어 있을 때만 넣어요.
    async next(m) {
      if (location.origin !== m.origin) return; const all = inputs(document).filter(x => secret(x) && shown(x)); if (all.length !== 1 || fresh(all[0]) || all[0].value) return;
      const ok = put(all[0], m.secret); if (ok && m.go) setTimeout(press, 0, all[0]); return { ok };
    },
  };
  browser.runtime.onMessage.addListener(m => { if (m.type === "do" && jobs[m.cmd]) jobs[m.cmd](m).then(x => { if (x) browser.runtime.sendMessage({ type: "done", id: m.id, data: x }); }, () => {}); });
  // 페이지가 열리면서 커서가 이미 들어가 있을 때.
  const now = active(); if (now && input(now) && document.hasFocus()) tell(now, false);
})();
