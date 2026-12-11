package jp.omnibits.kdsterminal.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import jp.omnibits.kdsterminal.BuildConfig
import jp.omnibits.kdsterminal.data.BoardState
import jp.omnibits.kdsterminal.data.TerminalSettings
import jp.omnibits.kdsterminal.device.PrinterStatus
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** メンテナンス。接続設定・プリンタ・端末の状態 */
@Composable
fun SettingsScreen(
    settings: TerminalSettings,
    board: BoardState,
    printer: PrinterStatus,
    onSave: (TerminalSettings) -> Unit,
    onPrinterRefresh: () -> Unit,
    onFeed: () -> Unit,
    onTestPrint: () -> Unit,
    onTestLogPrint: () -> Unit,
) {
    var server by remember(settings) { mutableStateOf(settings.serverUrl) }
    var slug by remember(settings) { mutableStateOf(settings.storeSlug) }
    var token by remember(settings) { mutableStateOf(settings.token) }
    var name by remember(settings) { mutableStateOf(settings.terminalName) }

    Row(
        // 全画面表示ではキーボードが入力欄に重なるので、その分だけ持ち上げる
        Modifier.fillMaxSize().imePadding().padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SectionLabel("接続設定")
            Panel {
                Field("サーバー URL", server, { server = it }, KeyboardType.Uri)
                Field("店舗 slug（例 ri-one-e15ed9）", slug, { slug = it }, KeyboardType.Uri)
                Field("端末トークン（kds の設定 → 端末 で発行）", token, { token = it }, KeyboardType.Password, secret = true)
                Field("端末名", name, { name = it }, KeyboardType.Text)
                TermButton(
                    "保存して接続",
                    tone = ButtonTone.Go,
                    fontSize = 22.sp,
                    minHeight = 64.dp,
                    modifier = Modifier.width(260.dp),
                ) {
                    onSave(settings.copy(serverUrl = server, storeSlug = slug, token = token, terminalName = name))
                }
            }

            SectionLabel("プリンタ")
            Panel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusChip(
                        printer.label,
                        when (printer) {
                            PrinterStatus.OK -> Palette.Green
                            PrinterStatus.CHECKING -> Palette.Muted
                            else -> Palette.Red
                        },
                    )
                    Spacer(Modifier.weight(1f))
                    TermButton("状態更新", onClick = onPrinterRefresh)
                    Spacer(Modifier.width(10.dp))
                    TermButton("紙送り", enabled = printer != PrinterStatus.NONE, onClick = onFeed)
                    Spacer(Modifier.width(10.dp))
                    TermButton("ログ試し印刷", enabled = printer != PrinterStatus.NONE, onClick = onTestLogPrint)
                    Spacer(Modifier.width(10.dp))
                    TermButton("テスト印刷", enabled = printer != PrinterStatus.NONE, tone = ButtonTone.Primary, onClick = onTestPrint)
                }
            }

            SectionLabel("動作")
            Panel {
                Toggle("新しい注文が届いたら厨房伝票を印刷する", settings.printOnNewOrder) {
                    onSave(settings.copy(printOnNewOrder = it))
                }
                Toggle("新しい注文を記録用に印刷する（数行だけ・カットなし）", settings.printLogOnNewOrder) {
                    onSave(settings.copy(printLogOnNewOrder = it))
                }
                Toggle("新しい注文・できあがりで音を鳴らす", settings.sound) {
                    onSave(settings.copy(sound = it))
                }
                Toggle("背面ディスプレイにお客様向けの呼び出し画面を出す", settings.customerDisplay) {
                    onSave(settings.copy(customerDisplay = it))
                }
            }
        }

        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionLabel("端末")
            Panel {
                InfoRow("アプリ", "模擬店 注文管理 ${BuildConfig.VERSION_NAME}")
                InfoRow("端末名", settings.terminalName.ifBlank { "—" })
                InfoRow("店舗", settings.storeSlug.ifBlank { "—" })
                InfoRow(
                    "サーバー",
                    connectionLabel(board.connection),
                    if (board.connection == jp.omnibits.kdsterminal.data.Connection.ONLINE) Palette.Green else Palette.Red,
                )
                InfoRow("最終受信", board.lastMessageAt?.let { clock(it) } ?: "—")
                InfoRow(
                    "時刻のずれ",
                    if (board.connection == jp.omnibits.kdsterminal.data.Connection.ONLINE)
                        "%+.1f 秒".format(board.clockOffsetMs / 1000.0) else "—",
                )
                InfoRow("表示中の注文", "${board.orders.values.count { !it.state.isTerminal }} 件（進行中）")
                board.message?.let { InfoRow("メッセージ", it, Palette.Red) }
            }
        }
    }
}

@Composable
private fun Panel(content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(Color.White)
            .border(BorderStroke(1.dp, Palette.PanelBorder))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) { content() }
}

@Composable
private fun Field(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    keyboard: KeyboardType,
    secret: Boolean = false,
) {
    Column {
        Text(label, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Palette.Ink)
        Spacer(Modifier.height(4.dp))
        OutlinedTextField(
            value = value,
            onValueChange = onChange,
            singleLine = true,
            textStyle = TextStyle(fontSize = 20.sp),
            visualTransformation = if (secret) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
            keyboardOptions = KeyboardOptions(
                keyboardType = keyboard,
                autoCorrectEnabled = false,
                capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.None,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun Toggle(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = checked, onCheckedChange = onChange)
        Text(label, fontSize = 19.sp, color = Palette.Ink)
    }
}

@Composable
private fun InfoRow(label: String, value: String, color: Color = Palette.Ink) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(label, Modifier.width(160.dp), fontSize = 18.sp, color = Palette.Muted)
        Text(value, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = color)
    }
}

fun connectionLabel(c: jp.omnibits.kdsterminal.data.Connection): String = when (c) {
    jp.omnibits.kdsterminal.data.Connection.ONLINE -> "サーバ 接続中"
    jp.omnibits.kdsterminal.data.Connection.CONNECTING -> "サーバ 接続処理中"
    jp.omnibits.kdsterminal.data.Connection.OFFLINE -> "サーバ 未接続"
    jp.omnibits.kdsterminal.data.Connection.REJECTED -> "サーバ 認証エラー"
    jp.omnibits.kdsterminal.data.Connection.NOT_CONFIGURED -> "未設定"
}

fun clock(ms: Long, pattern: String = "HH:mm:ss"): String =
    SimpleDateFormat(pattern, Locale.JAPAN).format(Date(ms))
