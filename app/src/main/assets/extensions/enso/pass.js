// 엔진은 구글이 승인한 브라우저에서만 되는 길로 패스키를 쓸 수 있는지 물어봐서, 엔소에서는 늘 "없음"이 나와요.
// 실제로 패스키를 만들고 쓰는 길은 안드로이드의 비밀번호 앱이라서, 쓸 수 있다고 바로잡아요.
(() => {
  const page = window.wrappedJSObject, key = page.PublicKeyCredential; if (!key) return;
  exportFunction(() => page.Promise.resolve(true), key, { defineAs: "isUserVerifyingPlatformAuthenticatorAvailable" });
})();
