package com.shanhai.tribe.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shanhai.tribe.ui.GameStore
import com.shanhai.tribe.ui.Screen
import com.shanhai.tribe.ui.theme.C

/** 共享底部导航栏（基地页使用规范底部栏，其余页面用此导航） */
@Composable
fun NavBar(store: GameStore, modifier: Modifier = Modifier) {
    Row(
        modifier.background(C.BG_DEEP).padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        NavButton("基地", store.screen == Screen.BASE, Modifier.weight(1f)) { store.goto(Screen.BASE) }
        NavButton("战役", store.screen == Screen.CAMPAIGN, Modifier.weight(1f)) { store.goto(Screen.CAMPAIGN) }
        NavButton("异兽", store.screen == Screen.BEAST, Modifier.weight(1f)) { store.goto(Screen.BEAST) }
        NavButton("阵型", store.screen == Screen.FORMATION, Modifier.weight(1f)) { store.goto(Screen.FORMATION) }
        NavButton("任务", store.screen == Screen.TASKS, Modifier.weight(1f)) { store.goto(Screen.TASKS) }
    }
}

@Composable
fun NavButton(label: String, selected: Boolean, mod: Modifier, onClick: () -> Unit) {
    if (selected) {
        UiButton(label, UiBtnStyle.SECONDARY, onClick = onClick, modifier = mod, height = 44.dp, fontSize = 14.sp)
    } else {
        Box(mod.height(44.dp).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
            Text(label, color = C.TEXT, fontSize = 14.sp)
        }
    }
}
