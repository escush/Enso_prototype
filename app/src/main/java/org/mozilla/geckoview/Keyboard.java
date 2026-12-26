package org.mozilla.geckoview;

import android.view.View;
import org.mozilla.gecko.util.GeckoBundle;

/**
 * 자판의 높이를 페이지에 직접 알려 줘요.
 * 엔진은 원래 주소창에 글을 쓸 때도 자판이 올라왔다고 여기고 뒤의 페이지를 다시 짜서, 자판을 닫을 때 페이지가 출렁여요.
 */
public final class Keyboard {
  private Keyboard() {}

  /** 엔진이 스스로 자판을 살피지 않게 해요. 화면에 붙을 때마다 다시 살피기 시작하니 그때마다 꺼요. */
  public static void quiet(final GeckoView view) {
    final View.OnAttachStateChangeListener off = new View.OnAttachStateChangeListener() {
      @Override public void onViewAttachedToWindow(final View v) { view.removeWindowInsetsListener("KEYBOARD_WINDOW_INSETS_LISTENER"); }
      @Override public void onViewDetachedFromWindow(final View v) {}
    };
    view.addOnAttachStateChangeListener(off);
    if (view.isAttachedToWindow()) off.onViewAttachedToWindow(view);
  }

  /** 자판 때문에 페이지가 몇 픽셀 줄었는지. 페이지의 글은 그대로 두고 보이는 자리만 줄어들게 해요. */
  public static void lost(final GeckoSession session, final int pixels) {
    session.onKeyboardHeight(pixels);
    final View page = session.getTextInput().getView();
    if (pixels == 0 || page == null || !page.hasFocus()) return;
    // 엔진은 자판이 0.5초 안에 다 올라올 거라고 보고 입력칸을 끌어올려요. 늦게 올라와도 가려지지 않게 한 번 더 부탁해요.
    final GeckoBundle ask = new GeckoBundle(1);
    ask.putBoolean("force", true);
    session.getEventDispatcher().dispatch("GeckoView:ZoomToInput", ask);
  }
}
