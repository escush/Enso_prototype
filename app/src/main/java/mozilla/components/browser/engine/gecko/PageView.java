package mozilla.components.browser.engine.gecko;

import android.content.Context;
import android.text.InputType;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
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
