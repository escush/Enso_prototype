package com.timmnery.enso.ui

import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imeAnimationSource
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/**
 * 화면 자판이 차지하는 높이.
 *
 * 자판이 움직이는 동안에는 그대로 있다가, 다 올라왔을 때와 내려가기 시작할 때 한 번씩만 바뀌어요.
 * 웹페이지는 크기가 바뀔 때마다 다시 짜야 해서, 움직이는 값을 그대로 따라가면 뚝뚝 끊겨요.
 */
@Stable
class Board : WindowInsets {
    var height by mutableIntStateOf(0); internal set
    /** 카드나 설정 화면이 부른 자판이면 true. 그 뒤에 있는 페이지는 움직이지 않아요. */
    internal var lent by mutableStateOf(false)

    override fun getLeft(density: Density, layoutDirection: LayoutDirection) = 0
    override fun getTop(density: Density) = 0
    override fun getRight(density: Density, layoutDirection: LayoutDirection) = 0
    override fun getBottom(density: Density) = height

    /** 자판이 없을 때 페이지 아래에 비워 두는 높이. */
    var base by mutableIntStateOf(0)
    /** 페이지가 부른 자판의 높이. */
    val page get() = if (lent) 0 else height
}

/** 페이지의 아래를 자판만큼 비워요. [bar]만큼은 자판 뒤로 더 내려가서, 하단 바가 있던 자리를 그대로 써요. */
class Lift(private val board: Board, private val bar: Dp) : WindowInsets {
    override fun getLeft(density: Density, layoutDirection: LayoutDirection) = 0
    override fun getTop(density: Density) = 0
    override fun getRight(density: Density, layoutDirection: LayoutDirection) = 0
    override fun getBottom(density: Density) = (board.page - with(density) { bar.roundToPx() }).coerceAtLeast(0)
    override fun equals(other: Any?) = other is Lift && other.board === board && other.bar == bar
    override fun hashCode() = bar.hashCode()
}

/** 자판을 지켜보고 [Board]에 적어요. 화면에 하나만 있으면 돼요. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Follow(ui: Ui) {
    val board = ui.board; val px = LocalDensity.current
    val ime = WindowInsets.ime; val goal = WindowInsets.imeAnimationTarget
    LaunchedEffect(px) {
        snapshotFlow { ime.getBottom(px) to goal.getBottom(px) }.collectLatest { (now, to) ->
            if (to < board.height) board.height = to
            // 움직임을 알려 주지 않는 자판도 있어서, 잠깐 멈춰 있으면 보이는 그대로 맞춰요.
            // 시간만 재면 폰이 바쁠 때 아직 움직이는 중인데 멈춘 줄 알아서, 화면이 실제로 그려진 횟수도 같이 세요.
            if (now != to) { delay(if (to < now) 300 else 160); repeat(if (to < now) 24 else 12) { withFrameNanos { } } }
            board.height = ime.getBottom(px)
            if (com.timmnery.enso.BuildConfig.TEST) android.util.Log.i("ensoB", "board now $now to $to page ${board.page}")
            // 페이지에 글을 쓸 때 하단 바는 자판 뒤에 있어요. 숨어 있었다면 자판이 내려갈 때 같이 보이게 꺼내 둬요.
            if (board.page > 0) ui.hidden = false
        }
    }
    val covered = ui.apart
    LaunchedEffect(covered) {
        if (covered) board.lent = true
        else if (board.lent) {
            // 카드를 닫으면 자판이 내려가기 시작할 때까지 기다려요. 그래도 남아 있으면 이제 페이지가 쓰는 자판이에요.
            val at = System.currentTimeMillis(); var n = 0
            while (goal.getBottom(px) != 0 && (n < 40 || System.currentTimeMillis() - at < 900)) { withFrameNanos { }; n++ }
            if (goal.getBottom(px) == 0) board.height = 0
            board.lent = false
        }
    }
}

/** 시계와 버튼 자리, 자판까지 모두 비켜요. 자판이 움직이는 동안에는 크기가 바뀌지 않아요. */
@Composable
fun clear(): WindowInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout).union(LocalUi.current.board)

/**
 * 자판 위에 얹어요. 크기는 자판이 다 올라왔을 때를 기준으로 한 번만 재고, 움직이는 동안에는 자리만 옮겨서 자판과 한 몸처럼 움직여요.
 *
 * @param share 화면 아래에 붙은 것은 1, 가운데에 뜬 것은 0.5, 위에 붙은 것은 0. 그만큼만 자판을 따라가요.
 * @param low 자판이 없을 때 아래에서 띄울 높이.
 * @param gap 자판이 있을 때 자판에서 띄울 높이.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Modifier.over(share: Float = 1f, low: Dp = 0.dp, gap: Dp = low): Modifier {
    val ime = WindowInsets.ime; val from = WindowInsets.imeAnimationSource; val goal = WindowInsets.imeAnimationTarget
    val bars = WindowInsets.systemBars.union(WindowInsets.displayCutout)
    return layout { m, c ->
        val left = bars.getLeft(this, layoutDirection); val right = bars.getRight(this, layoutDirection); val top = bars.getTop(this)
        val rest = bars.getBottom(this) + low.roundToPx(); val space = gap.roundToPx()
        val most = maxOf(rest, maxOf(from.getBottom(this), goal.getBottom(this)).let { if (it > 0) it + space else 0 })
        fun Int.less(by: Int) = if (this == Constraints.Infinity) this else (this - by).coerceAtLeast(0)
        val w = c.maxWidth.less(left + right); val h = c.maxHeight.less(top + most)
        // 화면을 다 쓰라고 했으면 그 크기 그대로 돌려줘야 해요. 작게 돌려주면 화면 가운데에 놓여요.
        val p = m.measure(Constraints(if (c.hasFixedWidth) w else 0, w, if (c.hasFixedHeight) h else 0, h))
        val tall = if (c.hasFixedHeight) c.maxHeight else p.height + top + rest
        layout(p.width + left + right, tall) {
            p.placeWithLayer(left, tall - rest - p.height) { val now = ime.getBottom(this); translationY = if (now > 0) -(now + space - rest).coerceAtLeast(0) * share else 0f }
        }
    }
}
