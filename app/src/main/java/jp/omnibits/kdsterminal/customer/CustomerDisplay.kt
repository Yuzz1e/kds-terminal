package jp.omnibits.kdsterminal.customer

import android.app.Presentation
import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.view.Display
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import jp.omnibits.kdsterminal.data.Order
import jp.omnibits.kdsterminal.data.OrderHub
import jp.omnibits.kdsterminal.data.OrderState
import jp.omnibits.kdsterminal.ui.Palette

/**
 * T2s 背面の 2 画面目（HDMI 1024×600）に出す、お客様向けの呼び出し画面。
 * 「お受け取りできます」の番号を大きく、「準備中」の番号を小さく並べる。
 * 注文内容や金額は出さない（番号だけで十分で、他人に見せる必要がないため）。
 */
class CustomerDisplay(private val activity: ComponentActivity) {
    private var presentation: Presentation? = null

    fun show() {
        if (presentation?.isShowing == true) return
        val display = findSecondaryDisplay(activity) ?: return
        presentation = CustomerPresentation(activity, display).also {
            try {
                it.show()
            } catch (e: WindowManager.InvalidDisplayException) {
                presentation = null
            }
        }
    }

    fun hide() {
        presentation?.dismiss()
        presentation = null
    }

    private fun findSecondaryDisplay(context: Context): Display? {
        val dm = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        return dm.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION).firstOrNull()
    }
}

private class CustomerPresentation(
    private val owner: ComponentActivity,
    display: Display,
) : Presentation(owner, display) {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Presentation は Dialog なので、Compose が必要とする owner を Activity から借りる
        window?.decorView?.let { decor ->
            decor.setViewTreeLifecycleOwner(owner)
            decor.setViewTreeViewModelStoreOwner(owner)
            decor.setViewTreeSavedStateRegistryOwner(owner)
        }
        setContentView(
            ComposeView(context).apply {
                setViewTreeLifecycleOwner(owner)
                setViewTreeViewModelStoreOwner(owner)
                setViewTreeSavedStateRegistryOwner(owner)
                setContent {
                    val state by OrderHub.state.collectAsState()
                    // 「済み」になってからしばらくは呼び出し番号として出し続ける
                    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
                    LaunchedEffect(Unit) {
                        while (true) {
                            now = System.currentTimeMillis()
                            delay(1_000)
                        }
                    }
                    CustomerScreen(state.orders.values, now + state.clockOffsetMs)
                }
            },
        )
    }
}

/** 「お受け取りできます」に番号を出しておく時間 */
private const val CALL_SHOW_MS = 3 * 60_000L

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CustomerScreen(orders: Collection<Order>, nowMs: Long) {
    // できたらその場で渡す運用なので、「できた」（＝済み）から CALL_SHOW_MS のあいだを呼び出し中とする
    val calledAt = { o: Order ->
        when (o.state) {
            OrderState.READY -> o.readyAt ?: o.placedAt
            OrderState.COMPLETED -> o.completedAt?.takeIf { nowMs - it < CALL_SHOW_MS }
            else -> null
        }
    }
    val ready = orders.mapNotNull { o -> calledAt(o)?.let { o to it } }
        .sortedByDescending { it.second }
        .take(8)
        .map { it.first }
    val preparing = orders.filter { !it.state.isTerminal && it.state != OrderState.READY }
        .sortedBy { it.placedAt }
    val newestReadyId = ready.firstOrNull()?.id

    val blink = rememberInfiniteTransition(label = "blink")
    val alpha by blink.animateFloat(
        initialValue = 1f,
        targetValue = 0.35f,
        animationSpec = infiniteRepeatable(tween(700), RepeatMode.Reverse),
        label = "alpha",
    )

    Column(Modifier.fillMaxSize().background(Color(0xFFF4F6FA))) {
        Box(
            Modifier.fillMaxWidth().background(Palette.Navy).padding(horizontal = 24.dp, vertical = 12.dp),
        ) {
            Text("ご注文の呼び出し", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold)
        }
        Row(Modifier.weight(1f).fillMaxWidth().padding(16.dp)) {
            Column(Modifier.weight(1.6f).fillMaxHeight()) {
                Text("お受け取りできます", fontSize = 28.sp, fontWeight = FontWeight.Black, color = Palette.Green)
                FlowRow(
                    Modifier.padding(top = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    ready.forEach { o ->
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(Palette.Green)
                                .alpha(if (o.id == newestReadyId) alpha else 1f)
                                .padding(horizontal = 22.dp, vertical = 8.dp),
                        ) {
                            Text(o.ticketNo, color = Color.White, fontSize = 64.sp, fontWeight = FontWeight.Black)
                        }
                    }
                    if (ready.isEmpty()) Text("—", fontSize = 40.sp, color = Palette.Muted)
                }
            }
            Box(Modifier.width(2.dp).fillMaxHeight().background(Palette.PanelBorder))
            Column(Modifier.weight(1f).fillMaxHeight().padding(start = 16.dp)) {
                Text("ただいま準備中", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Palette.Ink)
                FlowRow(
                    Modifier.padding(top = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(28.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    preparing.forEach { o ->
                        Text(o.ticketNo, fontSize = 36.sp, fontWeight = FontWeight.Bold, color = Palette.Ink)
                    }
                    if (preparing.isEmpty()) Text("—", fontSize = 30.sp, color = Palette.Muted)
                }
            }
        }
        Box(
            Modifier.fillMaxWidth().background(Palette.Navy).padding(vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "レシートの番号が表示されたら、受け取り口へお越しください",
                color = Color.White,
                fontSize = 22.sp,
            )
        }
    }
}
