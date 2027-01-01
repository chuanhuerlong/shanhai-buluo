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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.shanhai.tribe.core.config.DefenseConfig
import com.shanhai.tribe.ui.ArtAssets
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
 * 动态环境层屏幕部分（S16）：色调/水墨雾层素材 + 鬼火粒子（分层：远层小而暗、
 * 近层大而亮，火焰泪滴形）+ 纸钱飘落粒子（素材单张旋转摇曳）。
 * 鬼火复用 S5 粒子池，密度按时序爬升、上限 cfg.particleCap 控制过度绘制；
 * 纸钱独立轻量列表，上限 60，随 decor 阶段增密。
 */
private class PaperP(var x: Float, var y: Float, val vy: Float, val phase: Float,
                     val size: Float, val spin: Float)

@Composable
private fun FestivalEnvOverlay(cfg: FestivalEnvConfig, elapsedSec: Float) {
    val context = LocalContext.current
    val particles = remember(cfg.festivalId) { ParticleSystem(cfg.particleCap) }
    val papers = remember(cfg.festivalId) { mutableListOf<PaperP>() }
    var lastElapsed by remember(cfg.festivalId) { mutableStateOf(elapsedSec) }
    var spawnAcc by remember(cfg.festivalId) { mutableStateOf(0f) }
    var paperAcc by remember(cfg.festivalId) { mutableStateOf(0f) }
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
                // 分层：60% 远层（小、慢、偏上）、40% 近层（大、快、偏下）
                val far = rnd.nextFloat() < 0.6f
                particles.burst(
                    x = rnd.nextFloat() * size.width,
                    y = size.height * (if (far) 0.35f + rnd.nextFloat() * 0.5f
                                       else 0.6f + rnd.nextFloat() * 0.4f),
                    count = 1, color = cfg.particleColor,
                    speed = if (far) 16f else 34f, lifeSec = 3.2f,
                    size = if (far) 3.0f else 5.5f,
                    gravity = if (far) -20f else -42f, random = rnd
                )
            }
        }
        particles.update(dt)
        // 纸钱飘落：decor 阶段后增密（目标同屏 8→52），自上而下摇曳旋转
        val paperTarget = 6f + 46f * phase.decor
        paperAcc += dt * paperTarget / 6f
        while (paperAcc >= 1f) {
            paperAcc -= 1f
            if (papers.size < 60) {
                papers.add(PaperP(
                    x = rnd.nextFloat() * size.width, y = -30f,
                    vy = 34f + rnd.nextFloat() * 38f,
                    phase = rnd.nextFloat() * 6.28f,
                    size = 20f + rnd.nextFloat() * 22f,
                    spin = (rnd.nextFloat() - 0.5f) * 90f
                ))
            }
        }
        val pit = papers.iterator()
        while (pit.hasNext()) {
            val pp = pit.next()
            pp.y += pp.vy * dt
            pp.x += 26f * sin(elapsedSec * 1.6f + pp.phase) * dt
            if (pp.y > size.height + 40f) pit.remove()
        }
        with(FestivalEnvironment) { drawScreenOverlay(cfg, phase, elapsedSec, context) }
        // 鬼火：外晕 + 火焰泪滴 + 白芯（数量受池上限约束）
        for (p in particles.active) {
            val wob = 14f * sin(elapsedSec * 2.1f + p.y * 0.02f)
            val cx = p.x + wob
            val flick = 0.85f + 0.15f * sin(elapsedSec * 9f + p.x * 0.05f)
            drawCircle(p.color.copy(alpha = p.alpha * 0.14f), radius = p.size * 3.4f * flick,
                center = Offset(cx, p.y))
            val fh = p.size * 3.0f * flick
            val flame = Path().apply {
                moveTo(cx, p.y - fh)
                quadraticBezierTo(cx + p.size * 1.1f, p.y - fh * 0.25f, cx + p.size * 0.55f, p.y + p.size * 0.5f)
                quadraticBezierTo(cx, p.y + p.size * 0.9f, cx - p.size * 0.55f, p.y + p.size * 0.5f)
                quadraticBezierTo(cx - p.size * 1.1f, p.y - fh * 0.25f, cx, p.y - fh)
                close()
            }
            drawPath(flame, p.color.copy(alpha = p.alpha * 0.75f))
            drawCircle(Color.White.copy(alpha = p.alpha * 0.9f), radius = p.size * 0.42f,
                center = Offset(cx, p.y))
        }
        // 纸钱：素材单张（缺失回退淡黄小片），旋转+摇曳，近底渐隐
        val sheet = ArtAssets.festival(context, FestivalEnvironment.ASSET_PAPER_SHEET)
        for (pp in papers) {
            val fade = (1f - (pp.y / size.height).coerceIn(0f, 1f) * 0.35f) *
                (0.35f + 0.65f * phase.decor)
            val sway = 18f * sin(elapsedSec * 1.9f + pp.phase)
            rotate(degrees = pp.spin * sin(elapsedSec * 0.9f + pp.phase) + sway * 0.4f,
                pivot = Offset(pp.x, pp.y)) {
                if (sheet != null) {
                    drawImage(sheet,
                        dstOffset = IntOffset((pp.x - pp.size / 2f).toInt(), (pp.y - pp.size / 2f).toInt()),
                        dstSize = IntSize(pp.size.toInt(), pp.size.toInt()),
                        alpha = 0.92f * fade, filterQuality = FilterQuality.Medium)
                } else {
                    drawRect(Color(0xFFE8D9A8).copy(alpha = 0.9f * fade),
                        topLeft = Offset(pp.x - pp.size / 2f, pp.y - pp.size * 0.32f),
                        size = Size(pp.size, pp.size * 0.64f))
                }
            }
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
