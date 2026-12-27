package mozilla.components.browser.engine.gecko.webextension;

import mozilla.components.concept.engine.webextension.Port;

/**
 * 앱과 확장을 잇는 통로를 비교해요.
 *
 * 엔진은 소식을 전할 때마다 통로를 새로 감싸서 줘요. 겉을 비교하면 늘 달라서, 끊긴 통로를 이어진 줄 알고 계속 쓰게 돼요.
 */
public final class Ports {
  private Ports() {}

  public static boolean same(final Port a, final Port b) {
    if (a == b) return true;
    return a instanceof GeckoPort && b instanceof GeckoPort && ((GeckoPort) a).getNativePort$browser_engine_gecko() == ((GeckoPort) b).getNativePort$browser_engine_gecko();
  }
}
