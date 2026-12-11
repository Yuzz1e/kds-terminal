package jp.omnibits.kdsterminal.data

import android.content.Context
import jp.omnibits.kdsterminal.BuildConfig

/** 接続設定と端末ごとの動作設定。端末の中だけに保存する。 */
data class TerminalSettings(
    val serverUrl: String = BuildConfig.DEFAULT_SERVER_URL,
    val storeSlug: String = "",
    val token: String = "",
    val terminalName: String = "T2S-01",
    /** 新しい注文が届いたら内蔵プリンタで厨房伝票を出す */
    val printOnNewOrder: Boolean = false,
    /** 新しい注文が届いたら、記録用に数行だけ印刷する（紙送り・カットなし） */
    val printLogOnNewOrder: Boolean = false,
    /** 新しい注文・できあがりで音を鳴らす */
    val sound: Boolean = true,
    /** 背面ディスプレイにお客様向けの呼び出し画面を出す */
    val customerDisplay: Boolean = true,
) {
    val isConfigured: Boolean get() = serverUrl.isNotBlank() && storeSlug.isNotBlank() && token.isNotBlank()

    /** wss://host/api/s/{slug}/ws?role=kds&token=... */
    fun webSocketUrl(): String {
        val base = serverUrl.trim().trimEnd('/')
            .replaceFirst(Regex("^https://", RegexOption.IGNORE_CASE), "wss://")
            .replaceFirst(Regex("^http://", RegexOption.IGNORE_CASE), "ws://")
        val slug = java.net.URLEncoder.encode(storeSlug.trim(), "UTF-8")
        val tok = java.net.URLEncoder.encode(token.trim(), "UTF-8")
        return "$base/api/s/$slug/ws?role=kds&token=$tok"
    }
}

class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("terminal", Context.MODE_PRIVATE)

    fun load(): TerminalSettings {
        val d = TerminalSettings()
        return TerminalSettings(
            serverUrl = sp.getString("serverUrl", d.serverUrl) ?: d.serverUrl,
            storeSlug = sp.getString("storeSlug", d.storeSlug) ?: d.storeSlug,
            token = sp.getString("token", d.token) ?: d.token,
            terminalName = sp.getString("terminalName", d.terminalName) ?: d.terminalName,
            printOnNewOrder = sp.getBoolean("printOnNewOrder", d.printOnNewOrder),
            printLogOnNewOrder = sp.getBoolean("printLogOnNewOrder", d.printLogOnNewOrder),
            sound = sp.getBoolean("sound", d.sound),
            customerDisplay = sp.getBoolean("customerDisplay", d.customerDisplay),
        )
    }

    fun save(s: TerminalSettings) {
        sp.edit()
            .putString("serverUrl", s.serverUrl.trim())
            .putString("storeSlug", s.storeSlug.trim())
            .putString("token", s.token.trim())
            .putString("terminalName", s.terminalName.trim())
            .putBoolean("printOnNewOrder", s.printOnNewOrder)
            .putBoolean("printLogOnNewOrder", s.printLogOnNewOrder)
            .putBoolean("sound", s.sound)
            .putBoolean("customerDisplay", s.customerDisplay)
            .apply()
    }
}
