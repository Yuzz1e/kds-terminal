package jp.omnibits.kdsterminal.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/** 売り切れ管理の 1 行（kds の StockItem と同じ形。Square の商品バリエーション単位） */
@Serializable
data class StockItem(
    val id: String,
    val name: String,
    val category: String = "",
    val price: Long = 0,
    val soldOut: Boolean = false,
)

@Serializable
private data class StockList(val items: List<StockItem> = emptyList())

@Serializable
private data class StockOne(val item: StockItem)

@Serializable
private data class SoldOutRequest(val id: String, val soldOut: Boolean)

/** 材料在庫の 1 行（kds の Ingredient） */
@Serializable
data class Ingredient(
    val id: String,
    val name: String,
    val stock: Int = 0,
    val lowThreshold: Int = 10,
)

@Serializable
private data class IngredientList(val items: List<Ingredient> = emptyList())

@Serializable
private data class IngredientOne(val item: Ingredient)

@Serializable
private data class IngredientDelta(val id: String, val delta: Int)

@Serializable
private data class IngredientSet(val id: String, val set: Int)

/**
 * kds の `/api/s/{slug}/device/stock`。
 *
 * 売り切れの状態は Square 側（在庫管理）が正で、Terminal の純正 POS も同じ値を見ます。
 * この端末は一覧を取って切り替えるだけで、状態を手元に保存しません。
 */
object StockApi {
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    class StockException(message: String) : Exception(message)

    private fun url(s: TerminalSettings): String {
        val base = s.serverUrl.trim().trimEnd('/')
        val slug = java.net.URLEncoder.encode(s.storeSlug.trim(), "UTF-8")
        return "$base/api/s/$slug/device/stock"
    }

    private fun Request.Builder.auth(s: TerminalSettings) =
        header("Authorization", "Bearer ${s.token.trim()}")

    suspend fun list(s: TerminalSettings): List<StockItem> = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url(s)).auth(s).get().build()
        client.newCall(req).execute().use { res ->
            val body = res.body?.string().orEmpty()
            if (!res.isSuccessful) throw StockException(describe(res.code))
            wireJson.decodeFromString(StockList.serializer(), body).items
        }
    }

    suspend fun setSoldOut(s: TerminalSettings, id: String, soldOut: Boolean): StockItem =
        withContext(Dispatchers.IO) {
            val json = wireJson.encodeToString(SoldOutRequest.serializer(), SoldOutRequest(id, soldOut))
            val req = Request.Builder().url(url(s)).auth(s)
                .post(json.toRequestBody("application/json".toMediaType()))
                .build()
            client.newCall(req).execute().use { res ->
                val body = res.body?.string().orEmpty()
                if (!res.isSuccessful) throw StockException(describe(res.code))
                wireJson.decodeFromString(StockOne.serializer(), body).item
            }
        }

    private fun ingredientsUrl(s: TerminalSettings) = url(s).removeSuffix("/stock") + "/ingredients"

    /** 材料の一覧。サーバ側はこの呼び出しで売り切れの反映も合わせ直す */
    suspend fun ingredients(s: TerminalSettings): List<Ingredient> = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(ingredientsUrl(s)).auth(s).get().build()
        client.newCall(req).execute().use { res ->
            val body = res.body?.string().orEmpty()
            if (!res.isSuccessful) throw StockException(describe(res.code))
            wireJson.decodeFromString(IngredientList.serializer(), body).items
        }
    }

    suspend fun adjust(s: TerminalSettings, id: String, delta: Int? = null, set: Int? = null): Ingredient =
        withContext(Dispatchers.IO) {
            val json = if (set != null) {
                wireJson.encodeToString(IngredientSet.serializer(), IngredientSet(id, set))
            } else {
                wireJson.encodeToString(IngredientDelta.serializer(), IngredientDelta(id, delta ?: 0))
            }
            val req = Request.Builder().url(ingredientsUrl(s)).auth(s)
                .post(json.toRequestBody("application/json".toMediaType()))
                .build()
            client.newCall(req).execute().use { res ->
                val body = res.body?.string().orEmpty()
                if (!res.isSuccessful) throw StockException(describe(res.code))
                wireJson.decodeFromString(IngredientOne.serializer(), body).item
            }
        }

    private fun describe(code: Int): String = when (code) {
        401, 403 -> "端末トークンが無効です（メンテナンスで設定を確認してください）"
        404 -> "店舗または商品が見つかりません"
        502 -> "Square との通信に失敗しました。少し待ってもう一度押してください"
        else -> "サーバーエラー（$code）"
    }
}
