package com.shanhai.tribe.ui.theme

import androidx.compose.ui.graphics.Color
import com.shanhai.tribe.core.model.BeastType
import com.shanhai.tribe.core.model.BuildingType
import com.shanhai.tribe.core.model.ResourceType

/** 全局配色 */
object C {
    // 配色规范：主色金 / 玉绿 / 深木 / 宣纸 / 朱红（见美术包 UI-控件与布局.md）
    val BG = Color(0xFF101820)
    val BG_DEEP = Color(0xFF0B1218)
    val PANEL = Color(0xFF1C2B3A)
    val PANEL_LIGHT = Color(0xFF26384C)
    val GOLD = Color(0xFFC9A227)
    val JADE = Color(0xFF2E7D5B)
    val INK = Color(0xFF3E2723)
    val TEXT = Color(0xFFF5EAD6)
    val TEXT_DIM = Color(0xFF9AA7B5)
    val WOOD = Color(0xFFC08A4E)
    val DEW = Color(0xFF5BB8FF)
    val HP = Color(0xFFE05A5A)
    val HP_BG = Color(0xFF3A2A2A)
    val SKY = Color(0xFF2C4257)
    val GROUND = Color(0xFF4A3B2E)
    val GROUND_DARK = Color(0xFF33291F)
    val GREEN = Color(0xFF6FBF73)
    val RED = Color(0xFFB03A2E)
    val DEPLOY_ZONE = Color(0x3333FF88)
}

fun resourceColor(t: ResourceType) = when (t) {
    ResourceType.JADE -> C.JADE
    ResourceType.WOOD -> C.WOOD
    ResourceType.DEW -> C.DEW
    ResourceType.CRYSTAL -> C.GOLD
}

fun beastColor(t: BeastType) = when (t) {
    BeastType.NINE_TAIL_FOX -> Color(0xFFF2A6C0)
    BeastType.QIONGQI -> Color(0xFFC96A3B)
    BeastType.TAOTIE -> Color(0xFF8C5AA0)
    BeastType.XUANWU -> Color(0xFF4C7A5C)
    BeastType.YINGLONG -> Color(0xFF5C8AA8)
    BeastType.ZHUQUE -> Color(0xFFE85A5A)
    BeastType.ZHULONG -> Color(0xFFD8A83B)
    BeastType.BAIZE -> Color(0xFFB8C8D8)
    BeastType.HUODAO -> Color(0xFFD8542E)
    BeastType.QILIN -> Color(0xFFE8C56B)
}

fun beastChar(t: BeastType) = when (t) {
    BeastType.NINE_TAIL_FOX -> "狐"
    BeastType.QIONGQI -> "穷"
    BeastType.TAOTIE -> "饕"
    BeastType.XUANWU -> "玄"
    BeastType.YINGLONG -> "龙"
    BeastType.ZHUQUE -> "雀"
    BeastType.ZHULONG -> "烛"
    BeastType.BAIZE -> "泽"
    BeastType.HUODAO -> "祸"
    BeastType.QILIN -> "麟"
}

fun buildingColor(t: BuildingType) = when (t) {
    BuildingType.TOWN_HALL -> Color(0xFFE8C56B)
    BuildingType.JADE_MINE -> C.JADE
    BuildingType.WOOD_LODGE -> Color(0xFF6FBF73)
    BuildingType.DEW_SPRING -> C.DEW
    BuildingType.BEAST_NEST -> Color(0xFF9C6B3C)
    BuildingType.ALTAR -> Color(0xFF9C5AC8)
    BuildingType.BEAST_CAMP -> Color(0xFF2E7D5B)
    BuildingType.QINGLUAN_TOWER -> Color(0xFF8FA8B8)
    BuildingType.LEI_DRUM -> Color(0xFFC8C05A)
    BuildingType.XUANWU_CANNON -> Color(0xFF7A6A8C)
    BuildingType.DEW_STORAGE -> Color(0xFF3E7CB8)
    BuildingType.WOOD_STORAGE -> Color(0xFF5A8C4A)
    BuildingType.JADE_STORAGE -> Color(0xFF2E9E7B)
    BuildingType.HANYU_TOWER -> Color(0xFF9FD4E8)
    BuildingType.YONG_CAMP -> Color(0xFFA87C50)
    BuildingType.CHIZHANG_DING -> Color(0xFFB84A3A)
    BuildingType.LINGYUN_DISK -> Color(0xFF7A6AC8)
    BuildingType.WALL -> Color(0xFF8A8F98)
    BuildingType.WORKER_HUT -> Color(0xFFB07840)
}
