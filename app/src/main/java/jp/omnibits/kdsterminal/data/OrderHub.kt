package jp.omnibits.kdsterminal.data

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.TimeUnit

enum class Connection { NOT_CONFIGURED, CONNECTING, ONLINE, OFFLINE, REJECTED }

data class BoardState(
    val orders: Map<String, Order> = emptyMap(),
    val connection: Connection = Connection.NOT_CONFIGURED,
    /** サーバ時刻 − 端末時刻（ms）。待ち時間の計算をサーバ基準にそろえる */
    val clockOffsetMs: Long = 0,
    val lastMessageAt: Long? = null,
    val message: String? = null,
)

/** 画面の外（音・印刷）に知らせる出来事 */
sealed interface BoardEvent {
    data class NewOrder(val order: Order) : BoardEvent
    data class BecameReady(val order: Order) : BoardEvent
    data class ActionFailed(val message: String) : BoardEvent
}

/**
 * kds の StoreHub（店舗ごとの Durable Object）との WebSocket 接続。
 *
 * - 接続直後に `snapshot`（進行中の全注文＋直近の完了分）が届き、以後は `order.upsert` の差分。
 * - 状態変更は `order.advance` を送る。サーバが D1 を更新して全端末に `order.upsert` を配り直すので、
 *   この端末も同じ経路で確定値を受け取る（送信時は楽観的に先に表示を変える）。
 * - 切断されたら段階的に間隔を延ばして再接続する。会場の Wi-Fi が揺れても放置で復帰させるため。
 *
 * Activity と背面ディスプレイの両方から同じ状態を見るので、プロセスで 1 つだけ持つ。
 */
object OrderHub {
    private const val TAG = "OrderHub"
    private const val PING_INTERVAL_MS = 20_000L
    private const val STALE_AFTER_MS = 50_000L
    private val BACKOFF_MS = longArrayOf(1_000, 2_000, 5_000, 10_000, 15_000)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    private val _state = MutableStateFlow(BoardState())
    val state: StateFlow<BoardState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<BoardEvent>(extraBufferCapacity = 32)
    val events: SharedFlow<BoardEvent> = _events.asSharedFlow()

    private var settings: TerminalSettings? = null
    private var socket: WebSocket? = null
    private var loop: Job? = null
    private var generation = 0

    /** 一度でも表示した注文の ID。再接続の snapshot で「新着」を鳴らし直さないため */
    private val seen = HashSet<String>()
    private var hadFirstSnapshot = false

    @Synchronized
    fun connect(s: TerminalSettings) {
        settings = s
        generation++
        socket?.cancel()
        socket = null
        loop?.cancel()
        if (!s.isConfigured) {
            _state.update { it.copy(connection = Connection.NOT_CONFIGURED, message = "接続設定が未入力です") }
            return
        }
        val gen = generation
        loop = scope.launch { runLoop(gen, s) }
    }

    @Synchronized
    fun disconnect() {
        generation++
        loop?.cancel()
        socket?.close(1000, "bye")
        socket = null
    }

    fun advance(order: Order, to: OrderState) {
        val ws = socket
        if (ws == null || _state.value.connection != Connection.ONLINE) {
            _events.tryEmit(BoardEvent.ActionFailed("サーバーにつながっていないため変更できません"))
            return
        }
        if (!ws.send(ClientEvents.advance(order.id, to))) {
            _events.tryEmit(BoardEvent.ActionFailed("送信できませんでした。もう一度押してください"))
            return
        }
        // 楽観的に先に動かす。確定値は order.upsert で上書きされる（version は据え置き）
        _state.update { st ->
            val now = System.currentTimeMillis() + st.clockOffsetMs
            val moved = when (to) {
                OrderState.IN_PROGRESS -> order.copy(state = to, startedAt = order.startedAt ?: now)
                OrderState.READY -> order.copy(state = to, readyAt = now)
                OrderState.COMPLETED -> order.copy(state = to, completedAt = now)
                OrderState.CANCELED -> order.copy(state = to, canceledAt = now)
                OrderState.NEW -> order.copy(state = to)
            }
            st.copy(orders = st.orders + (order.id to moved))
        }
        // 自分で「できた」にした場合も呼び出しの合図を出す（サーバからの確定は楽観表示と同じ状態で届くため）
        if (to == OrderState.READY || (to == OrderState.COMPLETED && !order.state.isTerminal)) {
            _state.value.orders[order.id]?.let { _events.tryEmit(BoardEvent.BecameReady(it)) }
        }
    }

    fun toggleItem(order: Order, item: OrderItem) {
        val ws = socket ?: return
        if (ws.send(ClientEvents.toggleItem(order.id, item.uid, !item.done))) {
            _state.update { st ->
                val updated = order.copy(items = order.items.map { if (it.uid == item.uid) it.copy(done = !it.done) else it })
                st.copy(orders = st.orders + (order.id to updated))
            }
        }
    }

    // ---------------------------------------------------------------------

    private suspend fun runLoop(gen: Int, s: TerminalSettings) {
        var attempt = 0
        while (scope.isActive && gen == generation) {
            _state.update { it.copy(connection = Connection.CONNECTING, message = "サーバーに接続しています") }
            val closed = kotlinx.coroutines.CompletableDeferred<Pair<Boolean, String?>>()
            val ws = client.newWebSocket(
                Request.Builder().url(s.webSocketUrl()).build(),
                Listener(gen, closed),
            )
            socket = ws
            val pinger = scope.launch {
                while (isActive) {
                    delay(PING_INTERVAL_MS)
                    ws.send(ClientEvents.ping(System.currentTimeMillis()))
                    val last = _state.value.lastMessageAt ?: 0
                    if (_state.value.connection == Connection.ONLINE &&
                        System.currentTimeMillis() - last > STALE_AFTER_MS
                    ) {
                        // 応答が途絶えた（Wi-Fi の切り替わり等）。張り直す
                        ws.cancel()
                    }
                }
            }
            val (rejected, why) = closed.await()
            pinger.cancel()
            if (gen != generation) return
            if (_state.value.connection == Connection.ONLINE) attempt = 0
            val wait = if (rejected) 30_000L else BACKOFF_MS[minOf(attempt, BACKOFF_MS.size - 1)]
            attempt++
            _state.update {
                it.copy(
                    connection = if (rejected) Connection.REJECTED else Connection.OFFLINE,
                    message = why ?: "サーバーにつながりません（${wait / 1000} 秒後に再接続）",
                )
            }
            delay(wait)
        }
    }

    private class Listener(
        private val gen: Int,
        private val closed: kotlinx.coroutines.CompletableDeferred<Pair<Boolean, String?>>,
    ) : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            if (gen != generation) return
            _state.update {
                it.copy(connection = Connection.ONLINE, message = null, lastMessageAt = System.currentTimeMillis())
            }
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            if (gen != generation) return
            val event = try {
                parseServerEvent(text)
            } catch (e: Exception) {
                Log.w(TAG, "unparseable message", e)
                return
            }
            handle(event)
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            closed.complete(false to null)
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            val code = response?.code
            val rejected = code == 401 || code == 403 || code == 404
            val why = when (code) {
                401, 403 -> "端末トークンが正しくないか、失効しています（設定を確認してください）"
                404 -> "店舗が見つかりません（店舗 slug を確認してください）"
                else -> null
            }
            Log.w(TAG, "ws failure code=$code", t)
            closed.complete(rejected to why)
        }
    }

    private fun handle(event: ServerEvent) {
        val now = System.currentTimeMillis()
        when (event) {
            is ServerEvent.Snapshot -> {
                val fresh = event.orders.filter { it.id !in seen && !it.state.isTerminal }
                _state.update {
                    it.copy(
                        orders = event.orders.associateBy { o -> o.id },
                        clockOffsetMs = if (event.serverTime > 0) event.serverTime - now else it.clockOffsetMs,
                        lastMessageAt = now,
                    )
                }
                // 起動直後の snapshot は「今ある注文」なので鳴らさない。
                // 再接続時に増えていた分（切断中に入った注文）だけを新着として扱う
                if (hadFirstSnapshot) fresh.forEach { _events.tryEmit(BoardEvent.NewOrder(it)) }
                event.orders.forEach { seen += it.id }
                hadFirstSnapshot = true
            }

            is ServerEvent.Upsert -> {
                val incoming = event.order
                var previous: Order? = null
                _state.update { st ->
                    previous = st.orders[incoming.id]
                    val prev = previous
                    // 古い版が後から届いた場合は捨てる
                    if (prev != null && prev.version > incoming.version) {
                        st.copy(lastMessageAt = now)
                    } else {
                        st.copy(orders = st.orders + (incoming.id to incoming), lastMessageAt = now)
                    }
                }
                if (incoming.id !in seen) {
                    seen += incoming.id
                    if (!incoming.state.isTerminal) _events.tryEmit(BoardEvent.NewOrder(incoming))
                } else if (incoming.isCalled() && previous?.isCalled() != true &&
                    (previous?.version ?: 0) < incoming.version
                ) {
                    _events.tryEmit(BoardEvent.BecameReady(incoming))
                }
            }

            is ServerEvent.Remove -> _state.update {
                it.copy(orders = it.orders - event.orderId, lastMessageAt = now)
            }

            is ServerEvent.Pong, ServerEvent.Ignored -> _state.update { it.copy(lastMessageAt = now) }
        }
    }
}

/** 呼び出しの合図を出す状態か（お渡し待ち、または未完了から済みになった直後） */
private fun Order.isCalled(): Boolean =
    state == OrderState.READY || state == OrderState.COMPLETED
