package com.guzhengsvt.livewatcher.eink.core

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

internal class BilibiliClient {
    companion object {
        private const val DEFAULT_HOST = "api.live.bilibili.com"
        private const val WEB_HOST = "api.bilibili.com"
        private const val DEFAULT_TIMEOUT_MS = 15_000
        private const val SHORT_TIMEOUT_MS = 4_000

        private fun flexibleLong(el: JsonElement?): Long? {
            val p = el as? JsonPrimitive ?: return null
            if (p.isString) return p.content.trim().toLongOrNull()
            p.longOrNull?.let { return it }
            return p.content.toDoubleOrNull()?.toLong()
        }

        private fun flexibleInt(el: JsonElement?, defaultValue: Int? = null): Int {
            val v = flexibleLong(el)
                ?: return defaultValue ?: throw WatchException("B 站返回的数据格式异常。")
            if (v < Int.MIN_VALUE || v > Int.MAX_VALUE) {
                throw WatchException("B 站返回的数据格式异常。")
            }
            return v.toInt()
        }

        private fun optionalFlexibleInt(el: JsonElement?): Int? {
            if (el == null || el is JsonNull) return null
            val p = el as? JsonPrimitive ?: return null
            return if (p.isString) p.content.trim().toIntOrNull() else p.intOrNull
        }

        private fun strOrNull(el: JsonElement?): String? {
            val p = el as? JsonPrimitive ?: return null
            if (p is JsonNull) return null
            return if (p.isString) p.content else p.content
        }

        internal fun parseRoomsData(data: JsonElement): Map<Long, Room> {
            return when (data) {
                is JsonArray -> {
                    if (data.isEmpty()) emptyMap()
                    else throw WatchException("B 站返回的直播间数据格式异常。")
                }
                is JsonObject -> {
                    val rooms = LinkedHashMap<Long, Room>()
                    for ((key, item) in data) {
                        val obj = item as? JsonObject
                            ?: throw WatchException("B 站返回的直播间数据格式异常。")
                        val uid = flexibleLong(obj["uid"])
                            ?: throw WatchException("B 站返回的直播间数据格式异常：缺少 uid")
                        val roomId = flexibleLong(obj["room_id"])
                            ?: throw WatchException("B 站返回的直播间数据格式异常：缺少 room_id")
                        if (key.toLongOrNull() == uid && roomId > 0) {
                            val liveStatus = flexibleInt(obj["live_status"], 0)
                            val live = liveStatus == 1
                            rooms[uid] = Room(
                                uid = uid,
                                id = roomId,
                                name = nonBlankOrNull(strOrNull(obj["uname"])).orEmpty(),
                                title = strOrNull(obj["title"]).orEmpty(),
                                status = liveStatus,
                                started = flexibleLong(obj["live_time"]) ?: 0L,
                                categoryId = flexibleInt(obj["area_v2_parent_id"], 0),
                                category = strOrNull(obj["area_v2_parent_name"]).orEmpty(),
                                subcategory = strOrNull(obj["area_v2_name"]).orEmpty(),
                                face = nonBlankOrNull(strOrNull(obj["face"])),
                                signature = null,
                                keyframe = if (live) nonBlankOrNull(strOrNull(obj["keyframe"])) else null,
                                cover = nonBlankOrNull(strOrNull(obj["cover_from_user"])),
                                subcategoryId = optionalFlexibleInt(obj["area_v2_id"])?.takeIf { it > 0 },
                                onlineRankCount = null,
                            )
                        }
                    }
                    rooms
                }
                else -> throw WatchException("B 站返回的直播间数据格式异常。")
            }
        }

        internal fun parseAreasData(data: JsonElement): List<LiveArea> {
            val array = data as? JsonArray
                ?: throw WatchException("B 站返回的分区数据格式异常。")
            return array.map { item ->
                val obj = item as? JsonObject
                    ?: throw WatchException("B 站返回的分区数据格式异常。")
                val id = flexibleInt(obj["id"])
                val name = strOrNull(obj["name"]).orEmpty()
                val children = (obj["list"] as? JsonArray)?.map { childItem ->
                    val childObj = childItem as? JsonObject
                        ?: throw WatchException("B 站返回的分区数据格式异常。")
                    LiveSubarea(
                        id = flexibleInt(childObj["id"]),
                        name = strOrNull(childObj["name"]).orEmpty(),
                    )
                }.orEmpty()
                LiveArea(id = id, name = name, children = children)
            }
        }

        private fun needsProfile(room: Room): Boolean =
            room.name.trim().isEmpty() || room.face == null || room.signature == null
    }

    private suspend fun getData(
        path: String,
        query: List<Pair<String, String>> = emptyList(),
        host: String = DEFAULT_HOST,
        timeoutMs: Int = DEFAULT_TIMEOUT_MS,
    ): JsonElement = withContext(Dispatchers.IO) {
        val qs = if (query.isEmpty()) {
            ""
        } else {
            query.joinToString("&", prefix = "?") { (k, v) ->
                "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
            }
        }
        val url = URL("https://$host$path$qs")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            setRequestProperty("User-Agent", "LiveWatcher/1.0")
            setRequestProperty("Referer", "https://live.bilibili.com/")
            setRequestProperty("Accept", "application/json")
        }
        try {
            val code = conn.responseCode
            if (code != HttpURLConnection.HTTP_OK) {
                throw WatchException("B 站请求失败（HTTP $code）。")
            }
            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val root = runCatching { wireJson.parseToJsonElement(body).jsonObject }.getOrNull()
                ?: throw WatchException("B 站返回了无法解析的数据。")
            val apiCode = (root["code"] as? JsonPrimitive)?.longOrNull ?: -1L
            if (apiCode != 0L) {
                val reason = strOrNull(root["message"])?.takeIf { it.isNotEmpty() }
                    ?: strOrNull(root["msg"])?.takeIf { it.isNotEmpty() }
                    ?: "稍后再试"
                throw WatchException("B 站返回 $apiCode · $reason")
            }
            root["data"] ?: JsonNull
        } catch (error: WatchException) {
            throw error
        } catch (error: IOException) {
            throw WatchException("网络请求失败：${error.message.orEmpty()}")
        } finally {
            conn.disconnect()
        }
    }

    suspend fun rooms(uids: List<Long>): Map<Long, Room> {
        if (uids.isEmpty()) return emptyMap()
        val query = uids.map { "uids[]" to it.toString() }
        val data = getData("/room/v1/Room/get_status_info_by_uids", query)
        return parseRoomsData(data)
    }

    suspend fun onlineRankCount(room: Room): Int? {
        if (!room.isLive) return null
        val query = listOf(
            "room_id" to room.id.toString(),
            "ruid" to room.uid.toString(),
            "page" to "1",
            "page_size" to "1",
            "type" to "online_rank",
            "switch" to "contribution_rank",
            "platform" to "web",
            "web_location" to "444.8",
        )
        return runCatching {
            val data = getData(
                "/xlive/general-interface/v1/rank/queryContributionRank",
                query,
                DEFAULT_HOST,
                SHORT_TIMEOUT_MS,
            )
            val obj = data as? JsonObject ?: return@runCatching null
            (obj["count"] as? JsonPrimitive)?.intOrNull?.takeIf { it >= 0 }
        }.getOrNull()
    }

    private suspend fun liveDetail(room: Room): JsonObject? {
        if (!room.isLive) return null
        return runCatching {
            getData(
                "/room/v1/Room/get_info",
                listOf("room_id" to room.id.toString()),
                DEFAULT_HOST,
                SHORT_TIMEOUT_MS,
            ) as? JsonObject
        }.getOrNull()
    }

    suspend fun enrich(
        rooms: Map<Long, Room>,
        previous: Map<Long, Room>,
    ): Map<Long, Room> {
        val result = rooms.mapValues { (uid, raw) ->
            val old = previous[uid]
            var room = raw
            if (nonBlankOrNull(room.name) == null) {
                room = room.copy(name = old?.let { nonBlankOrNull(it.name) }.orEmpty())
            }
            if (nonBlankOrNull(room.face) == null) {
                room = room.copy(face = old?.face)
            }
            if (nonBlankOrNull(room.signature) == null) {
                room = room.copy(signature = old?.signature ?: room.signature)
            }
            room.copy(
                keyframe = if (room.isLive) nonBlankOrNull(room.keyframe) else null,
            )
        }.toMutableMap()

        val pending = result.values.filter { it.isLive || needsProfile(it) }
        if (pending.isNotEmpty()) {
            val semaphore = Semaphore(4)
            val enriched = coroutineScope {
                pending.map { room ->
                    async {
                        semaphore.withPermit { enrichRoom(room) }
                    }
                }.awaitAll()
            }
            for (room in enriched) {
                result[room.uid] = room
            }
        }
        return result
    }

    private suspend fun enrichRoom(base: Room): Room = coroutineScope {
        val detailDeferred = async { liveDetail(base) }
        val audienceDeferred = async { onlineRankCount(base) }

        var room = base
        if (needsProfile(room)) {
            val card = runCatching {
                getData(
                    "/x/web-interface/card",
                    listOf("mid" to room.uid.toString()),
                    WEB_HOST,
                    SHORT_TIMEOUT_MS,
                ) as? JsonObject
            }.getOrNull()?.get("card") as? JsonObject

            if (card != null && strOrNull(card["mid"]) == room.uid.toString()) {
                nonBlankOrNull(strOrNull(card["name"]))?.let { room = room.copy(name = it) }
                nonBlankOrNull(strOrNull(card["face"]))?.let { room = room.copy(face = it) }
                val sign = strOrNull(card["sign"])
                if (sign != null && room.signature == null) {
                    room = room.copy(signature = sign.trim())
                }
            }

            if (room.name.trim().isEmpty() || room.face == null) {
                val anchor = runCatching {
                    getData(
                        "/live_user/v1/UserInfo/get_anchor_in_room",
                        listOf("roomid" to room.id.toString()),
                        DEFAULT_HOST,
                        SHORT_TIMEOUT_MS,
                    ) as? JsonObject
                }.getOrNull()?.get("info") as? JsonObject

                if (anchor != null && flexibleLong(anchor["uid"]) == room.uid) {
                    if (room.name.trim().isEmpty()) {
                        room = room.copy(name = nonBlankOrNull(strOrNull(anchor["uname"])).orEmpty())
                    }
                    if (room.face == null) {
                        room = room.copy(face = nonBlankOrNull(strOrNull(anchor["face"])))
                    }
                }
            }
        }

        val detail = detailDeferred.await()
        if (detail != null) {
            val detailUid = flexibleLong(detail["uid"])
            val detailRoomId = flexibleLong(detail["room_id"])
            val detailStatus = flexibleInt(detail["live_status"], 0)
            if (detailUid == room.uid && detailRoomId == room.id && detailStatus == 1) {
                val kf = nonBlankOrNull(strOrNull(detail["keyframe"])) ?: room.keyframe
                val cv = nonBlankOrNull(strOrNull(detail["user_cover"])) ?: room.cover
                val subId = room.subcategoryId
                    ?: optionalFlexibleInt(detail["area_id"])?.takeIf { it > 0 }
                room = room.copy(keyframe = kf, cover = cv, subcategoryId = subId)
            }
        }

        val audience = audienceDeferred.await()
        room.copy(onlineRankCount = audience)
    }

    suspend fun resolve(target: FollowTarget): Room {
        val uid = when (target) {
            is FollowTarget.Uid -> target.id
            is FollowTarget.RoomId -> {
                val data = getData(
                    "/room/v1/Room/room_init",
                    listOf("id" to target.id.toString()),
                ) as? JsonObject ?: throw WatchException("B 站返回了无法解析的直播间信息。")
                flexibleLong(data["uid"])
                    ?: throw WatchException("找不到此 UP 主的直播间。请检查 UID，或粘贴直播间链接。")
            }
        }
        val fetched = rooms(listOf(uid))
        val room = fetched[uid]
            ?: throw WatchException("找不到此 UP 主的直播间。请检查 UID，或粘贴直播间链接。")
        val enriched = enrich(mapOf(uid to room), mapOf(uid to room))
        return enriched[uid] ?: room
    }

    suspend fun areas(): List<LiveArea> {
        val data = getData("/room/v1/Area/getList")
        return parseAreasData(data)
    }
}
