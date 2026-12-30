package com.philippgitpush.kawa.ui

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.snapshots.SnapshotStateList
import org.json.JSONArray
import org.json.JSONObject
import com.philippgitpush.kawa.data.MediaKind
import com.philippgitpush.kawa.data.MediaSummary

private fun encodeRouteStack(stack: List<Route>): String {
    val arr = JSONArray()
    for (route in stack) {
        if (route !is Route.Detail) continue
        val item = route.item
        arr.put(JSONObject().apply {
            put("type", "detail")
            put("sourceId", item.sourceId)
            put("kind", item.kind.name)
            put("id", item.id)
            put("title", item.title)
            put("poster", item.poster ?: "")
            put("banner", item.banner ?: "")
            put("stage", route.stage.name)
        })
    }
    return arr.toString()
}

private fun decodeRouteStack(raw: String): List<Route> {
    val out = ArrayList<Route>()
    runCatching {
        val arr = JSONArray(raw)
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optString("type") != "detail") continue
            val item = MediaSummary(
                sourceId = o.optString("sourceId"),
                kind = runCatching { MediaKind.valueOf(o.optString("kind")) }.getOrDefault(MediaKind.SERIES),
                id = o.optString("id"),
                title = o.optString("title"),
                poster = o.optString("poster").takeIf { it.isNotBlank() },
                banner = o.optString("banner").takeIf { it.isNotBlank() },
            )
            val stage = runCatching { DetailStage.valueOf(o.optString("stage")) }
                .getOrDefault(DetailStage.OVERVIEW)
            out.add(Route.Detail(item, stage))
        }
    }
    return out
}

internal val TabSaver = Saver<Tab, String>(
    save = { it.name },
    restore = { runCatching { Tab.valueOf(it) }.getOrDefault(Tab.HOME) },
)

internal val RouteStackSaver = Saver<SnapshotStateList<Route>, String>(
    save = { encodeRouteStack(it) },
    restore = { raw -> mutableStateListOf<Route>().apply { addAll(decodeRouteStack(raw)) } },
)
