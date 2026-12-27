package com.shanhai.tribe.core

import com.shanhai.tribe.core.model.BuildingSelection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BuildingSelectionTest {

    @Test
    fun tapBlankAfterDetail_clearsSelectionAndDetail_nextTapOnlySelects() {
        val s = BuildingSelection()
        // 选中 → 点详情按钮开二级页
        s.tapBuilding(7)
        assertEquals(7, s.selectedUid)
        assertFalse(s.detailOpen)
        s.openDetail()
        assertTrue(s.detailOpen)
        // 点空白关闭详情：选中与详情标记一并清除
        s.tapBuilding(null)
        assertNull(s.selectedUid)
        assertNull(s.detailUid)
        assertFalse(s.detailOpen)
        // 再点同一建筑：仅选中，不直接进入详情
        s.tapBuilding(7)
        assertEquals(7, s.selectedUid)
        assertFalse(s.detailOpen)
    }

    @Test
    fun closeDetailPanel_clearsSelectionAndDetail() {
        val s = BuildingSelection()
        s.tapBuilding(3)
        s.openDetail()
        assertTrue(s.detailOpen)
        s.closeDetail()
        assertNull(s.selectedUid)
        assertNull(s.detailUid)
        s.tapBuilding(3)
        assertEquals(3, s.selectedUid)
        assertFalse(s.detailOpen)
    }
}
