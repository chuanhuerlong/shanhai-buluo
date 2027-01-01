package com.shanhai.tribe.ui

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap

/** 美术素材加载：assets/art/<dir>/<name>.png|jpg，带内存缓存。 */
object ArtAssets {
    private val cache = mutableMapOf<String, ImageBitmap?>()

    fun load(context: Context, dir: String, name: String): ImageBitmap? {
        val key = "$dir/$name"
        if (cache.containsKey(key)) return cache[key]
        val bmp = listOf("png", "jpg", "webp").firstNotNullOfOrNull { ext ->
            runCatching {
                context.assets.open("art/$dir/$name.$ext").use {
                    BitmapFactory.decodeStream(it)?.asImageBitmap()
                }
            }.getOrNull()
        }
        cache[key] = bmp
        return bmp
    }

    fun beast(context: Context, id: String) = load(context, "beasts", "beast_$id")

    private val partsCache = mutableMapOf<String, Map<String, ImageBitmap>?>()

    /**
     * 异兽关节部件图（assets/art/beasts/parts/<id>_<bone>.png，离线拆分）。
     * 任一部件缺失返回 null，调用方回退整图绘制。
     */
    fun beastParts(
        context: Context, id: String, bones: List<String>
    ): Map<String, ImageBitmap>? {
        if (partsCache.containsKey(id)) return partsCache[id]
        val map = mutableMapOf<String, ImageBitmap>()
        for (bone in bones) {
            val img = load(context, "beasts/parts", "${id}_$bone") ?: run {
                partsCache[id] = null
                return null
            }
            map[bone] = img
        }
        partsCache[id] = map
        return map
    }
    /** 召唤单位图（assets/art/beasts/unit_<id>.png，如甲士 jiashi / 巨灵 juling） */
    fun unit(context: Context, id: String) = load(context, "beasts", "unit_$id")
    /** 异兽图缺失时回退到兜底异兽图（新兽无素材时不崩、不留空白）；仍缺失返回 null 走色块+首字 */
    fun beastOr(context: Context, id: String, fallbackId: String) =
        beast(context, id) ?: beast(context, fallbackId)
    fun building(context: Context, id: String) = load(context, "buildings", "building_$id")
    fun background(context: Context, id: String) = load(context, "backgrounds", "bg_$id")
    fun icon(context: Context, id: String) = load(context, "icons", "icon_$id")
    fun ui(context: Context, id: String) = load(context, "ui", "ui_$id")
    /** 等距俯视建筑（assets/art/buildings_iso/iso_<id>.png） */
    fun buildingIso(context: Context, id: String) = load(context, "buildings_iso", "iso_$id")
    /** 等距建筑图缺失时回退到兜底建筑图（新建筑无素材时不崩）；仍缺失返回 null 走色块+首字 */
    fun buildingIsoOr(context: Context, id: String, fallbackId: String) =
        buildingIso(context, id) ?: buildingIso(context, fallbackId)
    /** 地面砖与装饰（assets/art/tiles/） */
    fun tile(context: Context, id: String) = load(context, "tiles", id)
    /** 战役地图素材（assets/art/map/） */
    fun mapArt(context: Context, id: String) = load(context, "map", id)
    /** 地形边缘大块素材（assets/art/terrain/，效果图裁切羽化） */
    fun terrain(context: Context, id: String) = load(context, "terrain", id)
    /** 节日动态环境层分层素材（assets/art/festival/，S16 中元） */
    fun festival(context: Context, id: String) = load(context, "festival", id)
}
