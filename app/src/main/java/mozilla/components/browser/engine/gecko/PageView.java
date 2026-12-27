package mozilla.components.browser.engine.gecko;

import android.content.Context;
import android.text.InputType;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import mozilla.components.concept.engine.EngineSession;
import mozilla.components.concept.engine.EngineView;
import mozilla.components.concept.engine.mediaquery.PreferredColorScheme;
import org.mozilla.geckoview.GeckoSession;

/**
 * 페이지에서 글을 쓰고 있는지 안드로이드에 제대로 답하는 화면.
 *
 * 비밀번호 앱의 목록 같은 작은 창이 닫히면 안드로이드가 "글 쓰는 칸이 있나요?" 하고 다시 물어봐요. 엔진의 화면은 늘 없다고 답해서,
 * 로그인 칸에 글자를 하나 칠 때마다 목록과 함께 키보드까지 내려갔어요.
 */
public final class PageView extends NestedGeckoView {
  /** 글을 쓰고 있는 페이지. 키보드와 이어질 때마다 새로 정해지고, 앱을 나가거나 다른 페이지로 바뀌면 지워져요. */
  private volatile GeckoSession typing;

  private PageView(final Context context) { super(context); }

  /** 엔진이 만든 화면 안의 페이지를 이것으로 바꿔요. 페이지를 그리기 전에 불러야 해요. */
  public static EngineView into(final EngineView view, final PreferredColorScheme colors) {
    final GeckoEngineView box = (GeckoEngineView) view;
    final PageView page = new PageView(box.getContext());
    box.removeView(box.getGeckoView$browser_engine_gecko());
    box.setGeckoView$browser_engine_gecko(page);
    box.addView(page);
    box.setColorScheme$browser_engine_gecko(colors);
    return view;
  }

  /**
   * 사용자가 앱의 버튼으로 이 페이지에 일을 시켰다고 엔진에 알려요.
   *
   * 엔진은 페이지를 한 번도 만지지 않았으면 재생을 자동 재생으로 보고 막아요. 페이지에는 이름 없는 키로 보여서 아무 일도 일어나지 않아요.
   */
  public static void touch(final EngineSession page) {
    final GeckoSession session = ((GeckoEngineSession) page).getGeckoSession$browser_engine_gecko();
    if (!session.isOpen()) return;
    final int key = KeyEvent.KEYCODE_BUTTON_16; final View view = session.getTextInput().getView(); final boolean away = view == null || !view.hasFocus();
    // 메뉴나 플레이어가 위에 떠 있으면 페이지가 초점을 잃어서 키가 닿지 않아요. 그때만 잠깐 줬다가 되돌려요.
    if (away) session.setFocused(true);
    session.getTextInput().onKeyDown(key, new KeyEvent(KeyEvent.ACTION_DOWN, key));
    session.getTextInput().onKeyUp(key, new KeyEvent(KeyEvent.ACTION_UP, key));
    if (away && view != null) view.postDelayed(() -> { if (!view.hasFocus()) session.setFocused(false); }, 400);
  }

  @Override public boolean onCheckIsTextEditor() { final GeckoSession now = typing; return now != null && now == getSession(); }

  @Override public InputConnection onCreateInputConnection(final EditorInfo out) {
    final InputConnection line = super.onCreateInputConnection(out);
    typing = line != null && out.inputType != InputType.TYPE_NULL ? getSession() : null;
    return line;
  }

  @Override protected void onWindowVisibilityChanged(final int visibility) {
    super.onWindowVisibilityChanged(visibility);
    // 다른 앱에 다녀왔을 때 키보드가 저절로 올라오지 않게 해요.
    if (visibility != View.VISIBLE) typing = null;
  }

  @Override public void onDetachedFromWindow() {
    // 화면에서 떼어 낼 때 페이지까지 닫히지 않게 먼저 내려놔요.
    typing = null; releaseSession();
    super.onDetachedFromWindow();
  }
}
