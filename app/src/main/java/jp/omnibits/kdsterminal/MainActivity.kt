package jp.omnibits.kdsterminal

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import jp.omnibits.kdsterminal.customer.CustomerDisplay
import jp.omnibits.kdsterminal.data.BoardEvent
import jp.omnibits.kdsterminal.data.Connection
import jp.omnibits.kdsterminal.data.Order
import jp.omnibits.kdsterminal.data.OrderHub
import jp.omnibits.kdsterminal.data.OrderItem
import jp.omnibits.kdsterminal.data.OrderItemMod
import jp.omnibits.kdsterminal.data.OrderState
import jp.omnibits.kdsterminal.data.Prefs
import jp.omnibits.kdsterminal.data.TerminalSettings
import jp.omnibits.kdsterminal.device.Chime
import jp.omnibits.kdsterminal.device.KitchenPrinter
import jp.omnibits.kdsterminal.device.PrinterStatus
import jp.omnibits.kdsterminal.ui.BoardScreen
import jp.omnibits.kdsterminal.ui.ButtonTone
import jp.omnibits.kdsterminal.ui.Palette
import jp.omnibits.kdsterminal.ui.SettingsScreen
import jp.omnibits.kdsterminal.ui.StockScreen
import jp.omnibits.kdsterminal.ui.IngredientScreen
import jp.omnibits.kdsterminal.ui.StatusChip
import jp.omnibits.kdsterminal.ui.TermButton
import jp.omnibits.kdsterminal.ui.WAIT_LATE_MS
import jp.omnibits.kdsterminal.ui.WAIT_WARN_MS
import jp.omnibits.kdsterminal.ui.clock
import jp.omnibits.kdsterminal.ui.connectionLabel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private lateinit var prefs: Prefs
    private lateinit var printer: KitchenPrinter
    private lateinit var chime: Chime
    private lateinit var customerDisplay: CustomerDisplay
    private val settings = MutableStateFlow(TerminalSettings())
    private val notice = MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 営業中は画面を消さない。システムバーも隠して業務端末として使う
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }

        prefs = Prefs(this)
        printer = KitchenPrinter(applicationContext).also { it.bind() }
        chime = Chime()
        customerDisplay = CustomerDisplay(this)
        settings.value = prefs.load()
        applyDebugExtras()
        OrderHub.connect(settings.value)

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                OrderHub.events.collect { onBoardEvent(it) }
            }
        }

        setContent { App() }
    }

    override fun onStart() {
        super.onStart()
        if (settings.value.customerDisplay) customerDisplay.show()
    }

    override fun onStop() {
        customerDisplay.hide()
        super.onStop()
    }

    override fun onDestroy() {
        if (isFinishing) OrderHub.disconnect()
        printer.unbind()
        chime.release()
        super.onDestroy()
    }

    /**
     * デバッグ版だけ: `adb shell am start ... --es server URL --es slug S --es token T` で接続設定を入れる。
     * 動作確認を自動化するための口で、リリース版では何もしない。
     */
    private fun applyDebugExtras() {
        if (!BuildConfig.DEBUG) return
        val x = intent?.extras ?: return
        val server = x.getString("server")
        val slug = x.getString("slug")
        val token = x.getString("token")
        if (server == null && slug == null && token == null) return
        val next = settings.value.copy(
            serverUrl = server ?: settings.value.serverUrl,
            storeSlug = slug ?: settings.value.storeSlug,
            token = token ?: settings.value.token,
        )
        prefs.save(next)
        settings.value = next
    }

    private fun onBoardEvent(e: BoardEvent) {
        val s = settings.value
        when (e) {
            is BoardEvent.NewOrder -> {
                if (s.sound) chime.newOrder()
                if (s.printOnNewOrder && !printer.printKitchenTicket(e.order)) {
                    notice.value = "${e.order.ticketNo} の伝票を印刷できませんでした（再印刷で出せます）"
                }
                if (s.printLogOnNewOrder && !printer.printOrderLog(e.order)) {
                    notice.value = "${e.order.ticketNo} の注文ログを印刷できませんでした"
                }
            }
            is BoardEvent.BecameReady -> if (s.sound) chime.ready()
            is BoardEvent.ActionFailed -> notice.value = e.message
        }
    }

    /**
     * 取消・戻すで材料が動いたあと、サーバに売り切れの反映を合わせ直させる。
     * （材料一覧の取得がその合図。状態変更がサーバに届くのを少し待ってから呼ぶ）
     */
    private fun recheckSoldOut() {
        val s = settings.value
        if (!s.isConfigured) return
        lifecycleScope.launch {
            kotlinx.coroutines.delay(1_500)
            runCatching { jp.omnibits.kdsterminal.data.StockApi.ingredients(s) }
        }
    }

    private fun save(next: TerminalSettings) {
        val prev = settings.value
        prefs.save(next)
        settings.value = next
        val connectionChanged = prev.serverUrl != next.serverUrl || prev.storeSlug != next.storeSlug ||
            prev.token != next.token || OrderHub.state.value.connection != Connection.ONLINE
        if (connectionChanged) OrderHub.connect(next)
        if (next.customerDisplay) customerDisplay.show() else customerDisplay.hide()
        notice.value = "設定を保存しました"
    }

    // ---------------------------------------------------------------------

    private enum class Tab(val label: String) { BOARD("注文状況"), INGREDIENTS("在庫"), STOCK("売り切れ"), SETTINGS("メンテナンス") }

    @Composable
    private fun App() {
        val board by OrderHub.state.collectAsState()
        val s by settings.collectAsState()
        val printerStatus by printer.status.collectAsState()
        val message by notice.collectAsState()

        var tab by remember { mutableStateOf(if (s.isConfigured) Tab.BOARD else Tab.SETTINGS) }
        var selectedId by remember { mutableStateOf<String?>(null) }
        var confirmCancel by remember { mutableStateOf<Order?>(null) }
        var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
        LaunchedEffect(Unit) {
            while (true) {
                now = System.currentTimeMillis()
                delay(1000)
            }
        }
        LaunchedEffect(message) {
            if (message != null) {
                delay(6000)
                notice.value = null
            }
        }

        val serverNow = now + board.clockOffsetMs
        val online = board.connection == Connection.ONLINE
        val selected = selectedId?.let { board.orders[it] }

        Column(Modifier.fillMaxSize().background(Palette.Page)) {
            // --- ヘッダ ---------------------------------------------------
            Row(
                Modifier.fillMaxWidth().background(Palette.Navy).padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("模擬店 注文管理端末", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                Text("端末 ${s.terminalName}", color = Color.White, fontSize = 15.sp)
                Spacer(Modifier.width(12.dp))
                StatusChip(connectionLabel(board.connection), if (online) Palette.Green else Palette.Red)
                Spacer(Modifier.width(10.dp))
                StatusChip(
                    printerStatus.label,
                    when (printerStatus) {
                        PrinterStatus.OK -> Palette.Green
                        PrinterStatus.CHECKING -> Palette.Muted
                        else -> Palette.Red
                    },
                )
                Spacer(Modifier.width(16.dp))
                Text(clock(now, "yyyy/MM/dd HH:mm"), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            }

            // --- ツールバー（選んだ注文への操作） --------------------------
            Row(
                Modifier.fillMaxWidth().background(Color(0xFFD5DDE8)).padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val canBack = online && selected?.state?.previous != null
                val canCancel = online && selected != null && !selected.state.isTerminal
                TermButton("戻す", enabled = canBack) {
                    selected?.let { o -> o.state.previous?.let { OrderHub.advance(o, it); recheckSoldOut() } }
                }
                TermButton("取消", enabled = canCancel, tone = ButtonTone.Danger) { confirmCancel = selected }
                TermButton("再印刷", enabled = selected != null && printerStatus != PrinterStatus.NONE) {
                    selected?.let {
                        if (!printer.printKitchenTicket(it, reprint = true)) notice.value = "印刷できませんでした"
                    }
                }
                Spacer(Modifier.weight(1f))
                Text(
                    selected?.let { "選択中: ${it.ticketNo}" } ?: "注文を選ぶと、戻す・取消・再印刷ができます",
                    fontSize = 18.sp,
                    color = Palette.Muted,
                )
            }

            // --- タブ -----------------------------------------------------
            Row(
                Modifier.fillMaxWidth().padding(start = 12.dp, top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Tab.entries.forEach { t ->
                    val active = t == tab
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp))
                            .background(if (active) Palette.Navy else Color.White)
                            .border(1.dp, Palette.PanelBorder, RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp))
                            .clickable { tab = t }
                            .padding(horizontal = 26.dp, vertical = 10.dp),
                    ) {
                        Text(
                            t.label,
                            color = if (active) Color.White else Palette.Ink,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
            Box(Modifier.fillMaxWidth().height(3.dp).background(Palette.Navy))

            // --- 本体 -----------------------------------------------------
            Box(Modifier.weight(1f)) {
                when (tab) {
                    Tab.BOARD -> BoardScreen(
                        orders = board.orders.values,
                        nowMs = serverNow,
                        selectedId = selectedId,
                        enabled = online,
                        onSelect = { selectedId = if (selectedId == it.id) null else it.id },
                        onAdvance = { o -> o.state.next?.let { OrderHub.advance(o, it) } },
                        onToggleItem = { o, item -> OrderHub.toggleItem(o, item) },
                    )
                    Tab.INGREDIENTS -> IngredientScreen(settings = s, onMessage = { notice.value = it })
                    Tab.STOCK -> StockScreen(settings = s, onMessage = { notice.value = it })
                    Tab.SETTINGS -> SettingsScreen(
                        settings = s,
                        board = board,
                        printer = printerStatus,
                        onSave = ::save,
                        onPrinterRefresh = { printer.refresh() },
                        onFeed = { printer.feed() },
                        onTestPrint = { if (!printer.printTest(s.terminalName)) notice.value = "印刷できませんでした" },
                        onTestLogPrint = {
                            // 直近の注文があればそれで、無ければ見本で、ログの見た目を確かめる
                            val sample = board.orders.values.maxByOrNull { it.placedAt } ?: Order(
                                id = "sample", ticketNo = "1", state = OrderState.NEW, placedAt = System.currentTimeMillis(),
                                items = listOf(OrderItem(uid = "s", name = "ホットドッグ", qty = 1,
                                    mods = listOf(OrderItemMod("note", "ケチャップ多め"), OrderItemMod("note", "マスタードなし")))),
                            )
                            if (!printer.printOrderLog(sample)) notice.value = "印刷できませんでした"
                        },
                    )
                }
            }

            // --- フッタ ---------------------------------------------------
            Row(
                Modifier.fillMaxWidth().background(Color(0xFFD5DDE8)).padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("待ち時間", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Palette.Ink)
                Legend(Color.White, "${WAIT_WARN_MS / 60_000}分未満")
                Legend(Palette.WaitWarn, "${WAIT_WARN_MS / 60_000}分以上")
                Legend(Palette.WaitLate, "${WAIT_LATE_MS / 60_000}分以上")
                Spacer(Modifier.weight(1f))
                val footer = message ?: board.message
                if (footer != null) {
                    Text(
                        footer,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (message != null && online) Palette.Navy else Palette.Red,
                    )
                }
            }
        }

        confirmCancel?.let { o ->
            AlertDialog(
                onDismissRequest = { confirmCancel = null },
                title = { Text("${o.ticketNo} を取り消しますか？", fontSize = 24.sp, fontWeight = FontWeight.Bold) },
                text = {
                    Text(
                        "調理の画面から外れます。お金の返金は Square Terminal 側で行ってください。",
                        fontSize = 18.sp,
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        OrderHub.advance(o, OrderState.CANCELED)
                        recheckSoldOut()
                        confirmCancel = null
                        selectedId = null
                    }) { Text("取り消す", fontSize = 20.sp, color = Palette.Red) }
                },
                dismissButton = {
                    TextButton(onClick = { confirmCancel = null }) { Text("やめる", fontSize = 20.sp) }
                },
            )
        }
    }

    @Composable
    private fun Legend(color: Color, label: String) {
        Spacer(Modifier.width(14.dp))
        Box(Modifier.size(22.dp).background(color).border(1.dp, Palette.PanelBorder))
        Spacer(Modifier.width(6.dp))
        Text(label, fontSize = 16.sp, color = Palette.Ink)
    }
}
