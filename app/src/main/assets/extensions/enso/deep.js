// 페이지 안에 든 다른 페이지(프레임)도 바깥이 어두워졌을 때만 함께 어둡게 해요. 아주 작은 것은 그냥 둬요.
if (self !== self.top && innerWidth >= 120 && innerHeight >= 50) browser.runtime.sendMessage({ type: "deep" }).catch(() => {});
