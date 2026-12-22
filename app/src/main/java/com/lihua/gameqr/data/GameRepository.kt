package com.lihua.gameqr.data

import android.content.Context
import com.google.gson.Gson
import com.google.gson.JsonParser
import com.lihua.gameqr.core.Game
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.net.Proxy
import java.util.concurrent.TimeUnit

/** 服务器游戏条目的反序列化模型（只取用到的字段）。 */
data class GameDto(
    val name: String = "",
    val appid: String = "",
    val bundleid: String = "",
)

object ApiConfig {
    const val APP_VERSION = "5.0.0"

    /** 每次启动自动拉取（及手动「更新列表」）的全量静态 JSON 地址。 */
    const val UPDATE_LIST_URL = "https://xfxuezhang.cn/web/gameqr/games.json"

    const val FILE_NAME = "games.json"

    fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
        .proxy(Proxy.NO_PROXY)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()
}

/**
 * 游戏列表仓库：默认从 APK 内置 assets/games.json 加载，无需网络；
 * 更新时从 ApiConfig.UPDATE_LIST_URL 拉取全量静态 JSON，并缓存到本地文件。
 */
class GameRepository(
    private val client: OkHttpClient = ApiConfig.defaultClient(),
    private val gson: Gson = Gson(),
) {
    fun loadBundledGames(context: Context): List<Game> =
        context.assets.open(ApiConfig.FILE_NAME).bufferedReader(Charsets.UTF_8).use {
            parseGamesJson(it.readText())
        }

    fun loadCachedGames(context: Context): List<Game>? {
        val file = File(context.filesDir, ApiConfig.FILE_NAME)
        if (!file.exists()) return null
        return runCatching { parseGamesJson(file.readText(Charsets.UTF_8)) }.getOrNull()
    }

    fun saveGames(context: Context, games: List<Game>) {
        val payload = mapOf("code" to 200, "message" to "cached", "total" to games.size, "data" to games)
        File(context.filesDir, ApiConfig.FILE_NAME).writeText(gson.toJson(payload), Charsets.UTF_8)
    }

    suspend fun fetchGamesFromUrl(url: String): List<Game> = withContext(Dispatchers.IO) {
        parseGamesJson(getJson(url))
    }

    /** 兼容两种 JSON 格式：顶层数组 [...] 或 {"data": [...]}。 */
    fun parseGamesJson(json: String): List<Game> {
        if (json.isBlank()) return emptyList()
        val element = JsonParser.parseString(json)
        val array = when {
            element.isJsonArray -> element.asJsonArray
            element.isJsonObject && element.asJsonObject.has("data") &&
                element.asJsonObject.get("data").isJsonArray -> element.asJsonObject.getAsJsonArray("data")
            else -> return emptyList()
        }
        return array.mapNotNull { item ->
            runCatching {
                val dto = gson.fromJson(item, GameDto::class.java) ?: return@mapNotNull null
                if (dto.appid.isBlank() || dto.bundleid.isBlank()) return@mapNotNull null
                Game(
                    name = dto.name,
                    appid = dto.appid,
                    bundleid = dto.bundleid,
                )
            }.getOrNull()
        }
    }

    private fun getJson(url: String): String {
        val request = Request.Builder()
            .url(url)
            .header("App-Version", ApiConfig.APP_VERSION)
            .get()
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IllegalStateException("HTTP ${response.code}")
            return response.body?.string().orEmpty()
        }
    }
}
