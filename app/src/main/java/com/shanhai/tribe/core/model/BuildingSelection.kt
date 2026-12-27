package com.shanhai.tribe.core.model

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * 建筑选中/详情状态机（fix3 交互）：点建筑只选中并弹出「详情」按钮，
 * 点详情按钮才打开二级页；点空白关闭详情时同时清除选中与详情标记，
 * 之后再点建筑只选中，不会直接进入详情。
 */
class BuildingSelection {
    var selectedUid by mutableStateOf<Int?>(null)
        private set
    var detailUid by mutableStateOf<Int?>(null)
        private set

    /** 画布点选：命中建筑 uid，点空白传 null；任何点选都先关详情 */
    fun tapBuilding(uid: Int?) {
        detailUid = null
        selectedUid = uid
    }

    /** 点「详情」按钮：仅对当前选中建筑打开二级页 */
    fun openDetail() {
        detailUid = selectedUid
    }

    /** 关闭详情面板：详情标记与选中状态一并清除 */
    fun closeDetail() {
        detailUid = null
        selectedUid = null
    }

    val detailOpen: Boolean get() = detailUid != null && detailUid == selectedUid
}
