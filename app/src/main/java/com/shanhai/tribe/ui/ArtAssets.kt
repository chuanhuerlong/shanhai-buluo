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
        val bmp = listOf("png", "jpg").firstNotNullOfOrNull { ext ->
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
    fun building(context: Context, id: String) = load(context, "buildings", "building_$id")
    fun background(context: Context, id: String) = load(context, "backgrounds", "bg_$id")
    fun icon(context: Context, id: String) = load(context, "icons", "icon_$id")
    fun ui(context: Context, id: String) = load(context, "ui", "ui_$id")
    /** 等距俯视建筑（assets/art/buildings_iso/iso_<id>.png） */
    fun buildingIso(context: Context, id: String) = load(context, "buildings_iso", "iso_$id")
    /** 地面砖与装饰（assets/art/tiles/） */
    fun tile(context: Context, id: String) = load(context, "tiles", id)
    /** 战役地图素材（assets/art/map/） */
    fun mapArt(context: Context, id: String) = load(context, "map", id)
    /** 兽潮征兆素材（assets/art/omen/omen_<festival>_<name>.png），缺失返回 null 走程序化回退 */
    fun omen(context: Context, fileName: String) = load(context, "omen", fileName)
}
