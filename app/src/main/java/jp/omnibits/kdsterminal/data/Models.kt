package jp.omnibits.kdsterminal.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonPrimitive

/**
 * kds（Cloudflare Worker）の StoreHub が WebSocket で配る型の Kotlin 版。
 * 元の定義は kds の `src/lib/types.ts`（Order / ServerEvent / ClientEvent）。
 * サーバ側にフィールドが増えても落ちないよう、未知のキーは無視する。
 */

@Serializable
enum class OrderState {
    @SerialName("new") NEW,
    @SerialName("in_progress") IN_PROGRESS,
    @SerialName("ready") READY,
    @SerialName("completed") COMPLETED,
    @SerialName("canceled") CANCELED;

    val wire: String
        get() = when (this) {
            NEW -> "new"
            IN_PROGRESS -> "in_progress"
            READY -> "ready"
            COMPLETED -> "completed"
            CANCELED -> "canceled"
        }

    val isTerminal: Boolean get() = this == COMPLETED || this == CANCELED

    /**
     * 「できた」ボタンの行き先。終端なら null。
     *
     * 模擬店では注文が入ったらすぐ作り始め、できたらその場で渡すので、
     * 調理開始・お渡し待ちの段は踏まずに未完了から一気に「済み」へ進める。
     */
    val next: OrderState?
        get() = if (isTerminal) null else COMPLETED

    /** 「戻す」ボタンの行き先。済み・取消を調理中（未着手扱いの new）へ戻す */
    val previous: OrderState?
        get() = if (isTerminal) NEW else null
}

@Serializable
data class OrderItemMod(
    val kind: String = "note",
    val text: String = "",
)

@Serializable
data class OrderItem(
    val uid: String,
    val name: String,
    val qty: Int = 1,
    val unitAmount: Long = 0,
    val mods: List<OrderItemMod> = emptyList(),
    val station: String? = null,
    val done: Boolean = false,
    val seq: Int = 0,
)

@Serializable
data class Order(
    val id: String,
    val externalId: String? = null,
    val source: String = "square",
    val ticketNo: String,
    val displayName: String = "",
    val channel: String = "eat_in",
    val state: OrderState,
    val paymentState: String = "unpaid",
    val items: List<OrderItem> = emptyList(),
    val note: String? = null,
    val total: Long = 0,
    val placedAt: Long,
    val startedAt: Long? = null,
    val readyAt: Long? = null,
    val completedAt: Long? = null,
    val canceledAt: Long? = null,
    val colorIndex: Int = 0,
    val version: Int = 1,
) {
    /** 状態が変わった時刻（済み列の並び順に使う） */
    val lastChangedAt: Long
        get() = listOfNotNull(placedAt, startedAt, readyAt, completedAt, canceledAt).max()

    val itemCount: Int get() = items.sumOf { it.qty }
}

/** サーバ → 端末のイベント。使うものだけを取り出す。 */
sealed interface ServerEvent {
    data class Snapshot(val orders: List<Order>, val serverTime: Long) : ServerEvent
    data class Upsert(val order: Order) : ServerEvent
    data class Remove(val orderId: String) : ServerEvent
    data class Pong(val t: Long) : ServerEvent
    data object Ignored : ServerEvent
}

val wireJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    coerceInputValues = true
}

@Serializable
private data class SnapshotBody(val orders: List<Order> = emptyList(), val serverTime: Long = 0)

@Serializable
private data class UpsertBody(val order: Order)

fun parseServerEvent(text: String): ServerEvent {
    val obj = wireJson.parseToJsonElement(text) as? JsonObject ?: return ServerEvent.Ignored
    return when (obj["type"]?.jsonPrimitive?.contentOrNull) {
        "snapshot" -> wireJson.decodeFromJsonElement<SnapshotBody>(obj)
            .let { ServerEvent.Snapshot(it.orders, it.serverTime) }
        "order.upsert" -> ServerEvent.Upsert(wireJson.decodeFromJsonElement<UpsertBody>(obj).order)
        "order.remove" -> obj["orderId"]?.jsonPrimitive?.contentOrNull
            ?.let { ServerEvent.Remove(it) } ?: ServerEvent.Ignored
        "pong" -> ServerEvent.Pong(obj["t"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0)
        else -> ServerEvent.Ignored
    }
}

/** 端末 → サーバのイベント（kds ロールが送ってよいのは ping / order.advance / item.toggle だけ） */
object ClientEvents {
    fun ping(t: Long) = """{"type":"ping","t":$t}"""

    fun advance(orderId: String, state: OrderState) =
        """{"type":"order.advance","orderId":${quote(orderId)},"state":"${state.wire}"}"""

    fun toggleItem(orderId: String, uid: String, done: Boolean) =
        """{"type":"item.toggle","orderId":${quote(orderId)},"uid":${quote(uid)},"done":$done}"""

    private fun quote(s: String) = wireJson.encodeToString(kotlinx.serialization.serializer<String>(), s)
}
