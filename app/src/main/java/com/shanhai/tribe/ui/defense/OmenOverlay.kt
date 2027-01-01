package com.shanhai.tribe.ui.defense

import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import com.shanhai.tribe.core.config.DefenseConfig
import com.shanhai.tribe.ui.GameStore
import kotlin.math.cos
import kotlin.math.sin

/**
 * 兽潮征兆（发动前 15 秒）：
 * - S18 中元（ChatGPT 方案 A）：全屏原视频主导 + 基地参与转场。地震→黑雾
 *   鬼火纸钱渐入→建筑剪影短暂保留+镜头轻推+黑雾吞满→全屏原视频（原始
 *   构图比例速度，6 秒起预加载）→尾帧黑雾溶解回基地开打。状态机见
 *   [FestivalEnvironment.transition]，与倒计时同一时间基准；基地不销毁。
 * - 其余节日保持原定稿：地震 2 秒→正常画面→最后 4 秒过场视频→开打；
 * - 普通兽潮（第 26 日）无视频、仅地震，等待至 15 秒结束直接开打。
 * 正式版到点与测试版手动触发走同一时序（GameStore.beginFinalOmen）。
 */
@Composable
fun OmenOverlay(store: GameStore) {
    val inst = store.finalOmenInst ?: return
    store.frame // 逐帧重组驱动时序判定
    val elapsedMs = DefenseConfig.FINAL_OMEN_MS - (store.finalOmenLeftSec * 1000f).toLong()
    if (FestivalEnvironment.resolveMode(inst.festival.id, DefenseConfig.OMEN_VIDEO_ASSETS) ==
        FestivalEnvironment.OmenMode.VIDEO_TRANSITION
    ) {
        ZhongyuanTransitionOverlay(
            FestivalEnvironment.configFor(inst.festival.id)!!,
            DefenseConfig.OMEN_VIDEO_ASSETS.getValue(inst.festival.id),
            elapsedMs / 1000f
        )
        return
    }
    val videoPath = DefenseConfig.OMEN_VIDEO_ASSETS[inst.festival.id] ?: return
    val videoStartMs = DefenseConfig.FINAL_OMEN_MS - DefenseConfig.OMEN_VIDEO_MS
    if (elapsedMs < videoStartMs) return
    var videoFailed by remember(inst.festival.id) { mutableStateOf(false) }
    if (videoFailed) return // 视频缺失/播放失败：保持正常画面，时序结束照常开打
    Box(Modifier.fillMaxSize()) {
        OmenVideo(videoPath, onError = { videoFailed = true })
    }
}

/**
 * 动态环境层屏幕部分（S16）：色调/水墨雾层素材 + 鬼火粒子（分层：远层小而暗、
 * 近层大而亮，火焰泪滴形）+ 纸钱飘落粒子（素材单张旋转摇曳）。
 * 鬼火复用 S5 粒子池，密度按时序爬升、上限 cfg.particleCap 控制过度绘制；
 * 纸钱独立轻量列表，上限 60，随 decor 阶段增密。
 */
/**
 * S18 中元转场合成：辅助层（色调/雾/鬼火/纸钱，视频段被视频盖住）→
 * 全屏视频层（TextureView，预加载暂停在首帧，11 秒原速播放，alpha 溶解）
 * → 黑雾/剪影遮罩层（吞没与溶解）。视频失败时遮罩保持暗雾过渡，不卡流程。
 */
@Composable
private fun ZhongyuanTransitionOverlay(cfg: FestivalEnvConfig, videoPath: String, elapsedSec: Float) {
    val tr = FestivalEnvironment.transition(elapsedSec)
    var videoFailed by remember(videoPath) { mutableStateOf(false) }
    Box(Modifier.fillMaxSize()) {
        FestivalEnvOverlay(cfg, elapsedSec)
        if (tr.preloadVideo && !videoFailed) {
            OmenVideo(videoPath, alpha = tr.videoAlpha, play = tr.playVideo,
                onError = { videoFailed = true })
        }
        // 黑雾吞没/溶解遮罩 + 建筑剪影压暗（视频之上，边缘更浓保主体还原）
        Canvas(Modifier.fillMaxSize()) {
            if (tr.silhouette > 0.01f) {
                drawRect(Color(0xFF04060F).copy(alpha = 0.55f * tr.silhouette))
            }
            if (tr.blackFog > 0.01f) {
                val a = if (tr.stage == FestivalEnvironment.OmenStage.VIDEO_PLAY)
                    tr.blackFog * 0.5f else tr.blackFog
                drawRect(
                    brush = androidx.compose.ui.graphics.Brush.radialGradient(
                        listOf(Color(0xFF05070F).copy(alpha = (a * 0.55f).coerceIn(0f, 1f)),
                            Color(0xFF05070F).copy(alpha = a.coerceIn(0f, 1f))),
                        center = Offset(size.width / 2f, size.height / 2f),
                        radius = size.width * 0.62f
                    )
                )
                if (videoFailed && tr.playVideo) {
                    // 兜底：视频失败保持暗雾全屏，时序结束照常开打
                    drawRect(Color(0xFF05070F).copy(alpha = 0.92f))
                }
            }
        }
    }
}

/**
 * S19：屏幕层只保留色调/水墨雾（全局氛围）；鬼火/纸钱改由地图锚点
 * 发射（ZhongyuanMapEvent 世界坐标，进 Y 排序），不再屏幕随机生成。
 */
@Composable
private fun FestivalEnvOverlay(cfg: FestivalEnvConfig, elapsedSec: Float) {
    val context = LocalContext.current
    val phase = FestivalEnvironment.phase(elapsedSec)
    Canvas(Modifier.fillMaxSize()) {
        with(FestivalEnvironment) { drawScreenOverlay(cfg, phase, elapsedSec, context) }
    }
}

/**
 * 征兆地震抖屏偏移（像素）：开头 2 秒地震（幅度取 Festival.quakeAmplitudeDp，
 * 尾部衰减）；动态环境层节日最后 1.5 秒另有高潮轻震渐强；其余时间为零。
 */
fun quakeOffset(store: GameStore, density: Float): IntOffset {
    val inst = store.finalOmenInst ?: return IntOffset.Zero
    store.frame
    val elapsedMs = DefenseConfig.FINAL_OMEN_MS - (store.finalOmenLeftSec * 1000f).toLong()
    val climax = if (FestivalEnvironment.configFor(inst.festival.id) != null)
        FestivalEnvironment.climaxShake(elapsedMs / 1000f) else 0f
    if ((elapsedMs < 0 || elapsedMs >= DefenseConfig.OMEN_QUAKE_MS) && climax <= 0f)
        return IntOffset.Zero
    val decay = if (elapsedMs < DefenseConfig.OMEN_QUAKE_MS)
        1f - 0.55f * (elapsedMs.toFloat() / DefenseConfig.OMEN_QUAKE_MS) else 0f
    val amp = inst.festival.quakeAmplitudeDp * density * maxOf(decay, climax)
    val t = System.currentTimeMillis() / 1000.0
    val x = (sin(t * 47.0) + 0.6 * sin(t * 83.0)) / 1.6 * amp
    val y = (cos(t * 59.0) + 0.6 * sin(t * 71.0)) / 1.6 * amp * 0.75
    return IntOffset(x.toInt(), y.toInt())
}

/**
 * 节日过场视频：assets 内 mp4（4 秒横版，吞屏收尾）。
 * TextureView + MediaPlayer 全屏铺满；任何异常回调 onError，上层保持正常画面等待开打。
 * 播完保持最后一帧直至切入防守。
 */
@Composable
private fun OmenVideo(
    assetPath: String, onError: () -> Unit,
    alpha: Float = 1f, play: Boolean = true
) {
    var player by remember(assetPath) { mutableStateOf<MediaPlayer?>(null) }
    var prepared by remember(assetPath) { mutableStateOf(false) }
    var started by remember(assetPath) { mutableStateOf(false) }
    DisposableEffect(assetPath) {
        onDispose {
            try { player?.release() } catch (_: Exception) {}
            player = null
        }
    }
    AndroidView(
        factory = { ctx ->
            TextureView(ctx).apply {
                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                        try {
                            val mp = MediaPlayer()
                            val afd = ctx.assets.openFd(assetPath)
                            mp.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                            afd.close()
                            mp.setSurface(Surface(st))
                            mp.setOnErrorListener { _, _, _ -> onError(); true }
                            mp.setOnPreparedListener {
                                prepared = true
                                it.seekTo(0)
                                if (play) { it.start(); started = true }
                            }
                            mp.prepareAsync()
                            player = mp
                        } catch (e: Exception) {
                            onError()
                        }
                    }
                    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {}
                    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean = true
                    override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
                }
            }
        },
        update = { view ->
            view.alpha = alpha
            val mp = player
            if (play && prepared && !started && mp != null) {
                try { mp.start(); started = true } catch (_: Exception) { onError() }
            }
        },
        modifier = Modifier.fillMaxSize()
    )
}
