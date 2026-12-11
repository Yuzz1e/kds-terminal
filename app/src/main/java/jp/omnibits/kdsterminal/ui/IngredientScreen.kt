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
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.ui.unit.sp
import jp.omnibits.kdsterminal.data.Ingredient
import jp.omnibits.kdsterminal.data.StockApi
import jp.omnibits.kdsterminal.data.TerminalSettings
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 材料在庫。注文が入るとサーバ側で自動的に減る（ホットドッグ 1 本 = パン 1・ウインナー 1）。
 * ここでは残りを見て、補充（＋）・廃棄や数え直し（−／数を入力）をする。
 * どれかが足りなくなると Square でホットドッグが自動で売り切れになる。
 */
@Composable
fun IngredientScreen(settings: TerminalSettings, onMessage: (String) -> Unit) {
    var items by remember { mutableStateOf<List<Ingredient>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Ingredient?>(null) }
    val scope = rememberCoroutineScope()

    suspend fun load() {
        try {
            items = StockApi.ingredients(settings)
            error = null
        } catch (e: Exception) {
            error = e.message ?: "在庫を取得できませんでした"
        }
    }

    // 開いているあいだは注文で減っていく様子を追う
    LaunchedEffect(settings) {
        if (!settings.isConfigured) {
            error = "接続設定が未入力です"
            return@LaunchedEffect
        }
        while (true) {
            load()
            delay(10_000)
        }
    }

    fun change(item: Ingredient, delta: Int? = null, set: Int? = null) {
        busy = true
        scope.launch {
            try {
                val updated = StockApi.adjust(settings, item.id, delta = delta, set = set)
                items = items?.map { if (it.id == updated.id) updated else it }
                onMessage("${updated.name} の在庫を ${updated.stock} にしました")
            } catch (e: Exception) {
                onMessage(e.message ?: "変更できませんでした")
            } finally {
                busy = false
            }
        }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionLabel("材料の在庫")
            Spacer(Modifier.width(16.dp))
            Text(
                "注文が入ると自動で減ります。足りなくなるとホットドッグは自動で売り切れになります",
                fontSize = 18.sp,
                color = Palette.Muted,
                modifier = Modifier.weight(1f),
            )
            TermButton("更新", enabled = !busy, onClick = { scope.launch { load() } })
        }
        Spacer(Modifier.padding(top = 10.dp))
        Box(
            Modifier.fillMaxSize().background(Palette.Panel).border(BorderStroke(1.dp, Palette.PanelBorder)),
        ) {
            val list = items
            when {
                list == null && error != null ->
                    Text(error!!, Modifier.align(Alignment.Center), color = Palette.Red, fontSize = 22.sp)
                list == null ->
                    Text("読み込み中…", Modifier.align(Alignment.Center), color = Palette.Muted, fontSize = 22.sp)
                list.isEmpty() ->
                    Text("材料が登録されていません", Modifier.align(Alignment.Center), color = Palette.Muted, fontSize = 22.sp)
                else -> LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    modifier = Modifier.fillMaxSize().padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(list, key = { it.id }) { item ->
                        IngredientCard(item, enabled = !busy, onChange = { d -> change(item, delta = d) }, onEdit = { editing = item })
                    }
                }
            }
        }
    }

    editing?.let { item ->
        NumberPadDialog(
            title = "${item.name} の在庫数",
            initial = item.stock,
            onDismiss = { editing = null },
            onConfirm = { value ->
                editing = null
                change(item, set = value)
            },
        )
    }
}

@Composable
private fun IngredientCard(item: Ingredient, enabled: Boolean, onChange: (Int) -> Unit, onEdit: () -> Unit) {
    val (bg, label, labelColor) = when {
        item.stock <= 0 -> Triple(Color(0xFFFDE2E0), "在庫切れ", Palette.Red)
        item.stock <= item.lowThreshold -> Triple(Palette.WaitWarn, "残りわずか", Color(0xFF9A6700))
        else -> Triple(Color.White, "", Palette.Green)
    }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .border(BorderStroke(1.dp, Palette.PanelBorder), RoundedCornerShape(6.dp))
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(item.name, fontSize = 30.sp, fontWeight = FontWeight.Black, color = Palette.Ink)
            Spacer(Modifier.width(12.dp))
            if (label.isNotEmpty()) Text(label, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = labelColor)
            Spacer(Modifier.weight(1f))
            Text("${item.stock}", fontSize = 64.sp, fontWeight = FontWeight.Black, color = Palette.Ink)
            Text(" 個", fontSize = 24.sp, color = Palette.Muted)
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TermButton("−1", Modifier.weight(1f), enabled = enabled && item.stock > 0, fontSize = 24.sp, minHeight = 64.dp) { onChange(-1) }
            TermButton("＋1", Modifier.weight(1f), enabled = enabled, tone = ButtonTone.Primary, fontSize = 24.sp, minHeight = 64.dp) { onChange(1) }
            TermButton("＋10", Modifier.weight(1f), enabled = enabled, tone = ButtonTone.Primary, fontSize = 24.sp, minHeight = 64.dp) { onChange(10) }
            TermButton("数を入力", Modifier.weight(1.4f), enabled = enabled, fontSize = 22.sp, minHeight = 64.dp, onClick = onEdit)
        }
    }
}

/**
 * 在庫数を入れるテンキー。ソフトキーボードは小さく、入力欄が隠れることもあるので、
 * 厨房で手袋のままでも押せる大きさのボタンを画面に並べる。
 * 最初は今の数を薄く表示し、押した数字で置き換える（「50」に足していくのではなく打ち直す）。
 */
@Composable
private fun NumberPadDialog(
    title: String,
    initial: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit,
) {
    var digits by remember { mutableStateOf("") }
    val shown = digits.ifEmpty { initial.toString() }
    val value = digits.toIntOrNull() ?: if (digits.isEmpty()) initial else null

    fun press(d: Char) {
        if (digits.length >= 5) return
        digits = (digits + d).trimStart('0').ifEmpty { if (d == '0') "0" else "" }
    }

    Dialog(onDismissRequest = onDismiss) {
        // ダイアログは別ウィンドウなので、本体と同じく画面下のナビゲーションバーを隠す
        val view = LocalView.current
        LaunchedEffect(view) {
            (view.parent as? DialogWindowProvider)?.window?.let { w ->
                WindowCompat.getInsetsController(w, w.decorView).apply {
                    hide(WindowInsetsCompat.Type.systemBars())
                    systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                }
            }
        }
        Column(
            Modifier
                .width(520.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Palette.Page)
                .border(BorderStroke(2.dp, Palette.Navy), RoundedCornerShape(10.dp)),
        ) {
            Box(Modifier.fillMaxWidth().background(Palette.Navy).padding(horizontal = 20.dp, vertical = 12.dp)) {
                Text(title, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.White)
                    .border(BorderStroke(1.dp, Palette.PanelBorder), RoundedCornerShape(6.dp))
                    .padding(horizontal = 20.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (digits.isEmpty()) "いまの数" else "新しい数",
                    fontSize = 20.sp,
                    color = Palette.Muted,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    shown,
                    fontSize = 64.sp,
                    fontWeight = FontWeight.Black,
                    color = if (digits.isEmpty()) Palette.Muted else Palette.Ink,
                )
                Text(" 個", fontSize = 26.sp, color = Palette.Muted)
            }
            val rows = listOf(listOf("7", "8", "9"), listOf("4", "5", "6"), listOf("1", "2", "3"), listOf("C", "0", "⌫"))
            Column(
                Modifier.padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                rows.forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        row.forEach { key ->
                            TermButton(
                                text = if (key == "C") "クリア" else key,
                                modifier = Modifier.weight(1f),
                                fontSize = if (key.length == 1 && key[0].isDigit()) 34.sp else 24.sp,
                                minHeight = 76.dp,
                            ) {
                                when (key) {
                                    "C" -> digits = ""
                                    "⌫" -> digits = digits.dropLast(1)
                                    else -> press(key[0])
                                }
                            }
                        }
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                TermButton("やめる", Modifier.weight(1f), fontSize = 24.sp, minHeight = 72.dp, onClick = onDismiss)
                TermButton(
                    "この数にする",
                    Modifier.weight(1.6f),
                    enabled = digits.isNotEmpty() && value != null,
                    tone = ButtonTone.Go,
                    fontSize = 26.sp,
                    minHeight = 72.dp,
                ) { value?.let(onConfirm) }
            }
        }
    }
}

