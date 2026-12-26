package com.shanhai.tribe.core.config

/**
 * 兽潮征兆素材包映射（纯逻辑，可单测）：
 * 素材放 app/src/main/assets/art/omen/，命名 omen_<festival>_<name>.png，
 * 清单与规格见 docs/兽潮征兆设计.md「后期建模素材包清单」。
 * 绘制层（ui/defense/OmenOverlay）优先用贴图，任一关键素材缺失时
 * 回退到原程序化绘制，保证无素材也能跑。
 */
object OmenArtAssets {

    /** 每节日素材槽位 -> 文件名（不含扩展名，loader 自动补 .png） */
    val SLOTS: Map<String, Map<String, String>> = mapOf(
        "yuanxiao" to mapOf(
            "lantern_lit" to "omen_yuanxiao_lantern_lit",
            "lantern_dark" to "omen_yuanxiao_lantern_dark",
            "spark" to "omen_yuanxiao_spark"
        ),
        "qingming" to mapOf(
            "paper_ash1" to "omen_qingming_paper_ash1",
            "paper_ash2" to "omen_qingming_paper_ash2",
            "paper_ash3" to "omen_qingming_paper_ash3",
            "ghost_fire" to "omen_qingming_ghost_fire",
            "mist_band" to "omen_qingming_mist_band"
        ),
        "duanwu" to mapOf(
            "rain_streak" to "omen_duanwu_rain_streak",
            "ripple_strip" to "omen_duanwu_ripple_strip",
            "snake_head" to "omen_duanwu_snake_head",
            "snake_segment" to "omen_duanwu_snake_segment"
        ),
        "qixi" to mapOf(
            "star_point" to "omen_qixi_star_point",
            "bright_star" to "omen_qixi_bright_star",
            "star_trail" to "omen_qixi_star_trail",
            "stardust" to "omen_qixi_stardust"
        ),
        "zhongyuan" to mapOf(
            "gate_frame" to "omen_zhongyuan_gate_frame",
            "gate_left" to "omen_zhongyuan_gate_left",
            "gate_right" to "omen_zhongyuan_gate_right",
            "blood_moon" to "omen_zhongyuan_blood_moon",
            "ghost_fire_green" to "omen_zhongyuan_ghost_fire_green",
            "ghost_fire_blue" to "omen_zhongyuan_ghost_fire_blue",
            "black_mist" to "omen_zhongyuan_black_mist",
            "wind_streak" to "omen_zhongyuan_wind_streak"
        ),
        "zhongqiu" to mapOf(
            "moon" to "omen_zhongqiu_moon",
            "moon_halo" to "omen_zhongqiu_moon_halo",
            "osmanthus1" to "omen_zhongqiu_osmanthus1",
            "osmanthus2" to "omen_zhongqiu_osmanthus2"
        ),
        "chongyang" to mapOf(
            "mist_band" to "omen_chongyang_mist_band",
            "rock1" to "omen_chongyang_rock1",
            "rock2" to "omen_chongyang_rock2",
            "rock3" to "omen_chongyang_rock3",
            "dust_cloud" to "omen_chongyang_dust_cloud"
        ),
        "dongzhi" to mapOf(
            "snowflake1" to "omen_dongzhi_snowflake1",
            "snowflake2" to "omen_dongzhi_snowflake2",
            "snowflake3" to "omen_dongzhi_snowflake3",
            "frost_edge" to "omen_dongzhi_frost_edge",
            "frost_patch" to "omen_dongzhi_frost_patch"
        ),
        "chuxi" to mapOf(
            "firecracker_strip" to "omen_chuxi_firecracker_strip",
            "spark" to "omen_chuxi_spark",
            "red_mist" to "omen_chuxi_red_mist",
            "footprint" to "omen_chuxi_footprint"
        ),
        "common" to mapOf(
            "lamp_glow" to "omen_common_lamp_glow",
            "ember" to "omen_common_ember"
        )
    )

    /** 序列帧规格：槽位 -> (帧数, 单帧宽, 单帧高)，横向拼条等宽 */
    val STRIPS: Map<String, Triple<Int, Int, Int>> = mapOf(
        "ripple_strip" to Triple(8, 256, 64),
        "firecracker_strip" to Triple(6, 256, 256)
    )

    /** 全部素材文件名（不含扩展名），共 44 件 */
    val ALL_FILES: List<String> = SLOTS.values.flatMap { it.values }.sorted()

    fun fileName(festivalId: String, slot: String): String? = SLOTS[festivalId]?.get(slot)

    /**
     * 是否走贴图绘制：该节日全部槽位素材都可用才用贴图，
     * 缺任一关键素材回退程序化（避免半贴图半程序化的割裂画面）。
     * [available] 为实际加载成功的素材文件名集合。
     */
    fun useArt(festivalId: String, available: Set<String>): Boolean {
        val slots = SLOTS[festivalId] ?: return false
        return slots.values.all { it in available }
    }

    /** 序列帧下标：phase 0..1 映射到帧号（钳制） */
    fun stripFrame(slot: String, phase: Float): Int {
        val frames = STRIPS[slot]?.first ?: return 0
        return (phase.coerceIn(0f, 0.999f) * frames).toInt()
    }
}
