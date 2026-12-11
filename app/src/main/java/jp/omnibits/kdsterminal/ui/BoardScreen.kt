package jp.omnibits.kdsterminal.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import jp.omnibits.kdsterminal.data.Order
import jp.omnibits.kdsterminal.data.OrderItem
import jp.omnibits.kdsterminal.data.OrderState

/** 待ち時間の色分け（既存アプリと同じ 5 分 / 8 分） */
const val WAIT_WARN_MS = 5 * 60_000L
const val WAIT_LATE_MS = 8 * 60_000L

/**
 * 注文状況。左の広い「調理中」と右の「済み・取消」の 2 列。
 *
 * 模擬店では注文が入った時点で作り始め、できたらすぐ渡すので、
 * 未完了の注文はすべて「調理中」に並べ、カードの「できた」1 タップで「済み」にする。
 * 戻す・取消・再印刷はカードを選んでから上のツールバーで行う。
 */
@Composable
fun BoardScreen(
    orders: Collection<Order>,
    nowMs: Long,
    selectedId: String?,
    enabled: Boolean,
    onSelect: (Order) -> Unit,
    onAdvance: (Order) -> Unit,
    onToggleItem: (Order, OrderItem) -> Unit,
) {
    val active = orders.filter { !it.state.isTerminal }.sortedBy { it.placedAt }
    val done = orders.filter { it.state.isTerminal }.sortedByDescending { it.lastChangedAt }.take(30)
    Row(
        Modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BoardColumn("調理中", active.size, Modifier.weight(3f)) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                modifier = Modifier.fillMaxSize().padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                gridItems(active, key = { it.id }) { order ->
                    OrderCard(order, nowMs, order.id == selectedId, enabled, showWait = true,
                        onSelect = { onSelect(order) }, onAdvance = { onAdvance(order) },
                        onToggleItem = { onToggleItem(order, it) })
                }
            }
        }
        BoardColumn("済み・取消", done.size, Modifier.weight(1f)) {
            LazyColumn(
                Modifier.fillMaxSize().padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(done, key = { it.id }) { order ->
                    OrderCard(order, nowMs, order.id == selectedId, enabled, showWait = false,
                        onSelect = { onSelect(order) }, onAdvance = {}, onToggleItem = {})
                }
            }
        }
    }
}

@Composable
private fun BoardColumn(title: String, count: Int, modifier: Modifier, content: @Composable () -> Unit) {
    Column(modifier.fillMaxHeight()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionLabel(title)
            Spacer(Modifier.width(12.dp))
            Text("$count 件", fontSize = 18.sp, color = Palette.Ink)
        }
        Spacer(Modifier.padding(top = 8.dp))
        Box(
            Modifier
                .fillMaxSize()
                .background(Palette.Panel)
                .border(BorderStroke(1.dp, Palette.PanelBorder)),
        ) {
            if (count == 0) {
                Text("—", Modifier.align(Alignment.Center), color = Palette.Muted, fontSize = 20.sp)
            } else {
                content()
            }
        }
    }
}

private fun advanceLabel(state: OrderState): String? = if (state.isTerminal) null else "できた"

fun formatElapsed(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    // 1 時間を超えるのは消し忘れの注文。桁があふれないよう丸める
    if (s >= 3600) return if (s >= 24 * 3600) "1日以上" else "${s / 3600}時間以上"
    return "%d:%02d".format(s / 60, s % 60)
}

@Composable
private fun OrderCard(
    order: Order,
    nowMs: Long,
    selected: Boolean,
    enabled: Boolean,
    showWait: Boolean,
    onSelect: () -> Unit,
    onAdvance: () -> Unit,
    onToggleItem: (OrderItem) -> Unit,
) {
    val waited = nowMs - order.placedAt
    val headBg = when {
        !showWait -> Color(0xFFE9EDF2)
        waited >= WAIT_LATE_MS -> Palette.WaitLate
        waited >= WAIT_WARN_MS -> Palette.WaitWarn
        else -> Color.White
    }
    val canceled = order.state == OrderState.CANCELED
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(Color.White)
            .border(
                BorderStroke(if (selected) 4.dp else 1.dp, if (selected) Palette.Selected else Palette.PanelBorder),
                RoundedCornerShape(6.dp),
            )
            .clickable(onClick = onSelect),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .background(headBg)
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                order.ticketNo,
                fontSize = 40.sp,
                fontWeight = FontWeight.Black,
                color = if (canceled) Palette.Muted else Palette.Ink,
                maxLines = 1,
            )
            Spacer(Modifier.weight(1f))
            Column(horizontalAlignment = Alignment.End) {
                if (showWait) {
                    Text(formatElapsed(waited), fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Palette.Ink)
                } else {
                    Text(
                        if (canceled) "取消" else "済み",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (canceled) Palette.Red else Palette.Green,
                    )
                }
                if (order.paymentState != "paid") {
                    Text("未払い", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Palette.Red)
                }
            }
        }
        Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
            order.items.forEach { item ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable(enabled = enabled && !order.state.isTerminal) { onToggleItem(item) }
                        .padding(vertical = 3.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Text(
                        "${item.qty}",
                        Modifier.width(36.dp),
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Black,
                        color = if (item.done) Palette.Muted else Palette.Ink,
                    )
                    Column(Modifier.weight(1f)) {
                        Text(
                            item.name + if (item.done) "  ✓" else "",
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (item.done) Palette.Muted else Palette.Ink,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        item.mods.forEach { mod ->
                            val head = when (mod.kind) {
                                "add" -> "＋"
                                "no" -> "抜き "
                                else -> "※"
                            }
                            Text("$head${mod.text}", fontSize = 18.sp, color = Color(0xFF9A3412))
                        }
                    }
                }
            }
            order.note?.takeIf { it.isNotBlank() }?.let {
                Text("※ $it", fontSize = 18.sp, color = Color(0xFF9A3412))
            }
        }
        val label = advanceLabel(order.state)
        if (label != null) {
            TermButton(
                text = label,
                modifier = Modifier.fillMaxWidth().padding(8.dp),
                enabled = enabled,
                tone = ButtonTone.Go,
                fontSize = 22.sp,
                minHeight = 60.dp,
                onClick = onAdvance,
            )
        }
    }
}
