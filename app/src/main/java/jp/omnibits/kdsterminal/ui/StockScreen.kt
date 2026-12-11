package jp.omnibits.kdsterminal.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import jp.omnibits.kdsterminal.data.StockApi
import jp.omnibits.kdsterminal.data.StockItem
import jp.omnibits.kdsterminal.data.TerminalSettings
import kotlinx.coroutines.launch

/**
 * 売り切れ。Square の商品ごとに「売り切れにする／販売を再開」を切り替える。
 * Terminal の純正 POS は同じ Square の在庫を見るので、ここで売り切れにすると Terminal 側にも出る。
 */
@Composable
fun StockScreen(settings: TerminalSettings, onMessage: (String) -> Unit) {
    var items by remember { mutableStateOf<List<StockItem>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busyId by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun reload() {
        if (!settings.isConfigured) {
            error = "接続設定が未入力です"
            return
        }
        loading = true
        scope.launch {
            try {
                items = StockApi.list(settings).sortedWith(compareBy({ it.category }, { it.name }))
                error = null
            } catch (e: Exception) {
                error = e.message ?: "一覧を取得できませんでした"
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(settings) { reload() }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionLabel("売り切れ")
            Spacer(Modifier.width(16.dp))
            Text(
                "ここで売り切れにすると、Square Terminal でも「売り切れ」になります",
                fontSize = 18.sp,
                color = Palette.Muted,
                modifier = Modifier.weight(1f),
            )
            TermButton("一覧を更新", enabled = !loading && busyId == null, onClick = ::reload)
        }
        Spacer(Modifier.padding(top = 10.dp))
        Box(
            Modifier
                .fillMaxSize()
                .background(Palette.Panel)
                .border(BorderStroke(1.dp, Palette.PanelBorder)),
        ) {
            val list = items
            when {
                error != null && list == null ->
                    Text(error!!, Modifier.align(Alignment.Center), color = Palette.Red, fontSize = 22.sp)
                list == null ->
                    Text("読み込み中…", Modifier.align(Alignment.Center), color = Palette.Muted, fontSize = 22.sp)
                list.isEmpty() ->
                    Text("商品がありません", Modifier.align(Alignment.Center), color = Palette.Muted, fontSize = 22.sp)
                else -> LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    modifier = Modifier.fillMaxSize().padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(list, key = { it.id }) { item ->
                        StockCard(item, busy = busyId == item.id, enabled = busyId == null) {
                            busyId = item.id
                            scope.launch {
                                try {
                                    val updated = StockApi.setSoldOut(settings, item.id, !item.soldOut)
                                    items = items?.map { if (it.id == updated.id) it.copy(soldOut = updated.soldOut) else it }
                                    onMessage(
                                        if (updated.soldOut) "${item.name} を売り切れにしました"
                                        else "${item.name} の販売を再開しました",
                                    )
                                } catch (e: Exception) {
                                    onMessage(e.message ?: "変更できませんでした")
                                } finally {
                                    busyId = null
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StockCard(item: StockItem, busy: Boolean, enabled: Boolean, onToggle: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(if (item.soldOut) Color(0xFFFDE2E0) else Color.White)
            .border(BorderStroke(1.dp, Palette.PanelBorder), RoundedCornerShape(6.dp))
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(item.name, fontSize = 26.sp, fontWeight = FontWeight.Black, color = Palette.Ink, modifier = Modifier.weight(1f))
            Text("¥${item.price}", fontSize = 20.sp, color = Palette.Muted)
        }
        Spacer(Modifier.padding(top = 6.dp))
        Text(
            if (item.soldOut) "売り切れ中" else "販売中",
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            color = if (item.soldOut) Palette.Red else Palette.Green,
        )
        TermButton(
            text = when {
                busy -> "変更中…"
                item.soldOut -> "販売を再開する"
                else -> "売り切れにする"
            },
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            enabled = enabled,
            tone = if (item.soldOut) ButtonTone.Go else ButtonTone.Danger,
            fontSize = 22.sp,
            minHeight = 60.dp,
            onClick = onToggle,
        )
    }
}
