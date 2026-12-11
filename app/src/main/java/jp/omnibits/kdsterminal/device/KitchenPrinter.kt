package jp.omnibits.kdsterminal.device

import android.content.Context
import android.util.Log
import com.sunmi.peripheral.printer.InnerPrinterCallback
import com.sunmi.peripheral.printer.InnerPrinterManager
import com.sunmi.peripheral.printer.SunmiPrinterService
import jp.omnibits.kdsterminal.data.Order
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class PrinterStatus(val label: String) {
    NONE("プリンタ なし"),
    CHECKING("プリンタ 確認中"),
    OK("プリンタ 正常"),
    ATTENTION("プリンタ 要確認"),
}

/**
 * Sunmi T2s 内蔵の 80mm サーマルプリンタ（woyou.aidlservice.jiuiv5 の AIDL サービス）。
 * Sunmi 以外の端末ではサービスが無いので NONE のまま何もしない。
 */
class KitchenPrinter(private val context: Context) {
    private val _status = MutableStateFlow(PrinterStatus.CHECKING)
    val status: StateFlow<PrinterStatus> = _status.asStateFlow()

    @Volatile
    private var service: SunmiPrinterService? = null

    private val callback = object : InnerPrinterCallback() {
        override fun onConnected(s: SunmiPrinterService) {
            service = s
            refresh()
        }

        override fun onDisconnected() {
            service = null
            _status.value = PrinterStatus.NONE
        }
    }

    fun bind() {
        try {
            val ok = InnerPrinterManager.getInstance().bindService(context, callback)
            if (!ok) _status.value = PrinterStatus.NONE
        } catch (e: Exception) {
            Log.w(TAG, "printer bind failed", e)
            _status.value = PrinterStatus.NONE
        }
    }

    fun unbind() {
        try {
            InnerPrinterManager.getInstance().unBindService(context, callback)
        } catch (_: Exception) {
        }
    }

    /** 1=正常。紙切れ・カバー開き・過熱などはそれ以外の値 */
    fun refresh() {
        val s = service ?: run { _status.value = PrinterStatus.NONE; return }
        _status.value = try {
            if (s.updatePrinterState() == 1) PrinterStatus.OK else PrinterStatus.ATTENTION
        } catch (e: Exception) {
            PrinterStatus.ATTENTION
        }
    }

    fun feed() = job { s ->
        s.lineWrap(3, null)
    }

    fun printTest(terminalName: String) = job { s ->
        s.printerInit(null)
        s.setAlignment(1, null)
        s.setFontSize(32f, null)
        s.printText("印刷テスト\n", null)
        s.setFontSize(24f, null)
        s.printText("$terminalName  ${time(System.currentTimeMillis())}\n", null)
        finish(s)
    }

    /** 厨房伝票。番号を大きく、明細は数量を先頭に */
    fun printKitchenTicket(order: Order, reprint: Boolean = false) = job { s ->
        s.printerInit(null)
        s.setAlignment(1, null)
        if (reprint) {
            s.setFontSize(24f, null)
            s.printText("（再印刷）\n", null)
        }
        s.setFontSize(72f, null)
        s.printText("${order.ticketNo}\n", null)
        s.setFontSize(24f, null)
        s.printText("受付 ${time(order.placedAt)}\n", null)
        s.printText("--------------------------------\n", null)
        s.setAlignment(0, null)
        for (item in order.items) {
            s.setFontSize(36f, null)
            s.printText("${item.qty} × ${item.name}\n", null)
            s.setFontSize(28f, null)
            for (mod in item.mods) {
                val head = when (mod.kind) {
                    "add" -> "  ＋"
                    "no" -> "  抜き "
                    else -> "  ※"
                }
                s.printText("$head${mod.text}\n", null)
            }
        }
        order.note?.takeIf { it.isNotBlank() }?.let {
            s.setFontSize(28f, null)
            s.printText("※ $it\n", null)
        }
        s.setFontSize(24f, null)
        s.printText("--------------------------------\n", null)
        s.printText("計 ${order.itemCount} 点\n", null)
        finish(s)
    }

    /**
     * 記録用の注文ログ。紙を節約するため小さい文字で 1〜数行だけ出し、紙送りもカットもしない。
     * 続けて出せばロール紙が 1 本の時系列の記録になる（あとでまとめて切り取る）。
     *
     *   12:34:56 #1  ホットドッグ×1
     *              ケチャップ多め / マスタードなし
     */
    fun printOrderLog(order: Order) = job { s ->
        s.printerInit(null)
        s.setAlignment(0, null)
        s.setFontSize(22f, null)
        val head = "${SimpleDateFormat("HH:mm:ss", Locale.JAPAN).format(Date(order.placedAt))} #${order.ticketNo}"
        val items = order.items.joinToString("、") { "${it.name}×${it.qty}" }
        s.printText("$head  $items\n", null)
        val mods = order.items.flatMap { it.mods }.map { it.text }.filter { it.isNotBlank() } +
            listOfNotNull(order.note?.takeIf { it.isNotBlank() })
        if (mods.isNotEmpty()) s.printText("    ${mods.joinToString(" / ")}\n", null)
    }

    private fun finish(s: SunmiPrinterService) {
        s.lineWrap(4, null)
        try {
            s.cutPaper(null)
        } catch (_: Exception) {
            // カッターの無い機種では例外になる。紙送りだけで終える
        }
    }

    /** 印刷を実行し、成功したかを返す */
    private inline fun job(block: (SunmiPrinterService) -> Unit): Boolean {
        val s = service ?: return false
        return try {
            block(s)
            refresh()
            true
        } catch (e: Exception) {
            Log.w(TAG, "print failed", e)
            _status.value = PrinterStatus.ATTENTION
            false
        }
    }

    private fun time(ms: Long): String = SimpleDateFormat("HH:mm", Locale.JAPAN).format(Date(ms))

    companion object {
        private const val TAG = "KitchenPrinter"
    }
}
