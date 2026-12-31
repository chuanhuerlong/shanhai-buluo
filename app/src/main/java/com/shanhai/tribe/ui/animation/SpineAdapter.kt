package com.shanhai.tribe.ui.animation

import android.content.Context
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import com.esotericsoftware.spine.android.AndroidSkeletonDrawable
import com.esotericsoftware.spine.android.AndroidTextureAtlas
import com.esotericsoftware.spine.android.SkeletonRenderer
import com.esotericsoftware.spine.android.utils.SkeletonDataUtils
import com.shanhai.tribe.core.model.BeastType

/**
 * 美术升级 S1：Spine 官方 spine-android runtime（4.2.12，Canvas 直绘）适配层。
 *
 * 路线（S0 核实）：不用 SpineView（一个 View 一个骨骼，与单 Canvas 多单位+Y 排序不匹配），
 * 不用离屏 Bitmap；在现有 DrawScope 世界变换块内经 nativeCanvas 调
 * SkeletonRenderer.renderToCanvas，变换/裁剪由 Compose drawContext 维护。
 *
 * 许可证：runtime 集成要求持有 Spine Editor 许可证才可分发（见
 * docs/art_upgrade/S0_SPINE_COMPATIBILITY.md §3）。当前无许可证、无骨骼导出资源：
 * 本层代码就绪但默认无资源可加载，全部异兽回退 PNG 精灵；含 runtime 的包
 * 在购证前只本地验证、不外发。
 *
 * 导出规范（S3 写死）：编辑器 4.2.x、非预乘 alpha atlas、二进制 .skel、
 * 动画名 idle/walk/attack/skill/hit/death、原点脚底、Y 轴向上。
 */

/** 种类级共享资源：Atlas + SkeletonData 只加载一份，Skeleton 每单位独立 */
class SpineAssetCache(private val context: Context) {
    private class Shared(val atlas: AndroidTextureAtlas, val data: com.esotericsoftware.spine.SkeletonData)

    private val cache = mutableMapOf<String, Shared?>()

    /** 资源不存在/加载失败返回 null，调用方回退精灵，绝不崩 */
    fun drawableFor(dir: String): AndroidSkeletonDrawable? {
        val shared = cache.getOrPut(dir) { load(dir) } ?: return null
        return AndroidSkeletonDrawable(shared.atlas, shared.data)
    }

    private fun load(dir: String): Shared? = runCatching {
        val atlasPath = "creatures/$dir/skeleton.atlas"
        val skelPath = "creatures/$dir/skeleton.skel"
        val assets = context.assets.list("creatures/$dir") ?: return null
        if ("skeleton.atlas" !in assets || "skeleton.skel" !in assets) return null
        val atlas = AndroidTextureAtlas.fromAsset(atlasPath, context)
        val data = SkeletonDataUtils.fromAsset(atlas, skelPath, context)
        Shared(atlas, data)
    }.getOrNull()

    fun clear() = cache.clear()
}

/**
 * 单只异兽的 Spine 实例：独立 Skeleton + AnimationState（AndroidSkeletonDrawable 内含），
 * 状态切换带混合，事件只驱动表现、不作伤害依据。
 */
class SpineCreatureInstance(
    private val drawable: AndroidSkeletonDrawable,
    private val config: CreatureArtConfig
) : CreatureRenderer {
    private var current: CreatureAnimationState? = null

    init {
        drawable.animationStateData.defaultMix = 0.12f
    }

    override fun update(deltaTime: Float) {
        if (deltaTime > 0f) drawable.update(deltaTime)
    }

    override fun play(state: CreatureAnimationState) {
        if (state == current) return
        val name = config.animations[state] ?: return
        if (drawable.skeletonData.findAnimation(name) == null) return
        current = state
        drawable.animationState.setAnimation(0, name, AnimationStateMapper.isLooping(state))
    }

    /** 攻击事件挂点（表现用）：动画事件名 "hit" 触发回调，不参与伤害判定 */
    fun onAnimationEvent(callback: (String) -> Unit) {
        drawable.animationState.addListener(object :
            com.esotericsoftware.spine.AnimationState.AnimationStateAdapter() {
            override fun event(
                entry: com.esotericsoftware.spine.AnimationState.TrackEntry,
                event: com.esotericsoftware.spine.Event
            ) {
                callback(event.data.name)
            }
        })
    }

    override fun dispose() {
        drawable.animationState.clearTracks()
        current = null
    }

    internal fun raw(): AndroidSkeletonDrawable = drawable
}

object SpineRenderAdapter {
    private val renderer = SkeletonRenderer()

    /**
     * 在世界坐标 (x, y=脚底) 绘制骨骼。Spine 坐标 Y 向上、原点脚底，
     * 世界坐标 Y 向下：scaleY 取负翻转；facing 决定 scaleX 符号（镜像）。
     * 必须在 DrawScope 世界变换块内调用，nativeCanvas 继承当前变换。
     */
    fun DrawScope.drawSpine(
        instance: SpineCreatureInstance,
        x: Float,
        y: Float,
        scale: Float,
        facing: Int,
        alpha: Float = 1f
    ) {
        val drawable = instance.raw()
        val skeleton = drawable.skeleton
        skeleton.setPosition(x, y)
        skeleton.setScale(scale * if (facing < 0) -1f else 1f, -scale)
        skeleton.color.a = alpha.coerceIn(0f, 1f)
        skeleton.updateWorldTransform(com.esotericsoftware.spine.Skeleton.Physics.update)
        val commands = renderer.render(skeleton)
        renderer.renderToCanvas(drawContext.canvas.nativeCanvas, commands)
    }
}

/** 按配置取渲染器：SPINE 且资源可加载才用骨骼，否则 null（调用方走精灵） */
fun spineRendererFor(
    beast: BeastType,
    cache: SpineAssetCache
): SpineCreatureInstance? {
    val config = CreatureArtConfigs.of(beast)
    if (config.renderer != CreatureRendererKind.SPINE) return null
    val dir = config.spineDir ?: return null
    val drawable = cache.drawableFor(dir) ?: return null
    return SpineCreatureInstance(drawable, config)
}
