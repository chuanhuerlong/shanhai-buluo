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
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.geometry.Offset
import com.shanhai.tribe.core.config.DefenseConfig
import com.shanhai.tribe.ui.GameStore
import com.shanhai.tribe.ui.animation.ParticleSystem
import kotlin.random.Random
import kotlin.math.cos
import kotlin.math.sin

/**
 * 兽潮征兆（发动前 15 秒）：
 * - 已注册动态环境层的节日（S15 起中元验证）：不播全屏视频，基地地图上
 *   节日异象 15 秒连续生长（见 [FestivalEnvironment]），本层只绘屏幕坐标的
 *   色调/低雾/鬼火粒子，世界坐标层在 BaseScreen 场景内绘制；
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
        FestivalEnvironment.OmenMode.DYNAMIC_ENV
    ) {
        FestivalEnvOverlay(FestivalEnvironment.configFor(inst.festival.id)!!, elapsedMs / 1000f)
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
 * 动态环境层屏幕部分：色调/低雾 + 鬼火粒子（复用 S5 粒子池，
 * 密度按时序爬升、上限 cfg.particleCap 控制过度绘制）。
 * 粒子自屏幕下部升起摇曳，出生率由目标同屏数反推。
 */
@Composable
private fun FestivalEnvOverlay(cfg: FestivalEnvConfig, elapsedSec: Float) {
    val particles = remember(cfg.festivalId) { ParticleSystem(cfg.particleCap) }
    var lastElapsed by remember(cfg.festivalId) { mutableStateOf(elapsedSec) }
    var spawnAcc by remember(cfg.festivalId) { mutableStateOf(0f) }
    val phase = FestivalEnvironment.phase(elapsedSec)
    Canvas(Modifier.fillMaxSize()) {
        val dt = (elapsedSec - lastElapsed).coerceIn(0f, 0.05f)
        lastElapsed = elapsedSec
        // 目标同屏数 → 出生率（平均寿命约 3.2 秒）
        val target = phase.particle * cfg.particleCap
        spawnAcc += dt * target / 3.2f
        val rnd = Random(1234567 + (elapsedSec * 60).toInt())
        while (spawnAcc >= 1f) {
            spawnAcc -= 1f
            if (particles.active.size < cfg.particleCap) {
                particles.burst(
                    x = rnd.nextFloat() * size.width,
                    y = size.height * (0.55f + rnd.nextFloat() * 0.45f),
                    count = 1, color = cfg.particleColor,
                    speed = 26f, lifeSec = 3.2f, size = 5.5f,
                    gravity = -34f, random = rnd
                )
            }
        }
        particles.update(dt)
        with(FestivalEnvironment) { drawScreenOverlay(cfg, phase, elapsedSec) }
        // 鬼火：外晕+芯（两层圆，数量受池上限约束）
        for (p in particles.active) {
            val wob = 14f * sin(elapsedSec * 2.1f + p.y * 0.02f)
            drawCircle(p.color.copy(alpha = p.alpha * 0.20f), radius = p.size * 3.2f,
                center = Offset(p.x + wob, p.y))
            drawCircle(p.color.copy(alpha = p.alpha * 0.9f), radius = p.size,
                center = Offset(p.x + wob, p.y))
        }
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
private fun OmenVideo(assetPath: String, onError: () -> Unit) {
    var player by remember(assetPath) { mutableStateOf<MediaPlayer?>(null) }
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
                            mp.setOnPreparedListener { it.start() }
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
        modifier = Modifier.fillMaxSize()
    )
}
