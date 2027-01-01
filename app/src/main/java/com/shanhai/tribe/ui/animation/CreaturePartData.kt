package com.shanhai.tribe.ui.animation

import com.shanhai.tribe.core.model.BeastType

/**
 * 部件切片数据（由 tools/segment_beast_parts.py 离线生成，勿手改）。
 * 每像素只归一个部件（互斥分区），部件图在 assets/art/beasts/parts/<art>_<bone>.png，
 * bbox/枢轴为相对 512 精灵的比例坐标；接缝含窄重叠边防旋转露洞。
 */
object CreaturePartData {
    val parts: Map<BeastType, List<PartSlice>> = mapOf(
        BeastType.NINE_TAIL_FOX to listOf(
            PartSlice("tail1", 0.3242f, 0.4023f, 0.5957f, 0.7578f, 0, 0.5234f, 0.7188f),
            PartSlice("tailTip1", 0.2441f, 0.2617f, 0.5996f, 0.5215f, 0, 0.4590f, 0.5430f),
            PartSlice("tail2", 0.2617f, 0.4473f, 0.5625f, 0.7578f, 0, 0.5234f, 0.7188f),
            PartSlice("tailTip2", 0.1562f, 0.3223f, 0.3906f, 0.5762f, 0, 0.3906f, 0.5762f),
            PartSlice("tail3", 0.2285f, 0.5117f, 0.5605f, 0.7578f, 0, 0.5234f, 0.7188f),
            PartSlice("tailTip3", 0.1289f, 0.4551f, 0.3379f, 0.6543f, 0, 0.3594f, 0.6191f),
            PartSlice("tail4", 0.2207f, 0.5879f, 0.5586f, 0.7578f, 0, 0.5234f, 0.7188f),
            PartSlice("tailTip4", 0.1367f, 0.5645f, 0.3086f, 0.7344f, 0, 0.3457f, 0.6816f),
            PartSlice("tail5", 0.2402f, 0.6660f, 0.5625f, 0.8164f, 0, 0.5234f, 0.7188f),
            PartSlice("tailTip5", 0.1387f, 0.6641f, 0.3164f, 0.8398f, 0, 0.3574f, 0.7285f),
            PartSlice("tail6", 0.2031f, 0.6816f, 0.5605f, 0.9062f, 0, 0.5234f, 0.7188f),
            PartSlice("tailTip6", 0.1562f, 0.7559f, 0.3047f, 0.9316f, 0, 0.3516f, 0.7891f),
            PartSlice("tail7", 0.2148f, 0.6816f, 0.5625f, 0.9395f, 0, 0.5234f, 0.7188f),
            PartSlice("tailTip7", 0.1758f, 0.8496f, 0.3242f, 0.9395f, 0, 0.3711f, 0.8223f),
            PartSlice("tail8", 0.4590f, 0.6836f, 0.5625f, 0.7949f, 0, 0.5234f, 0.7188f),
            PartSlice("tailTip8", 0.4531f, 0.7188f, 0.5391f, 0.7969f, 0, 0.5078f, 0.7402f),
            PartSlice("tail9", 0.3945f, 0.3848f, 0.5723f, 0.8047f, 0, 0.5234f, 0.7188f),
            PartSlice("tailTip9", 0.3672f, 0.2500f, 0.5566f, 0.4688f, 0, 0.4883f, 0.5195f),
            PartSlice("legHL", 0.2812f, 0.7656f, 0.4277f, 0.9648f, 1, 0.3711f, 0.7910f),
            PartSlice("legFL", 0.6758f, 0.7656f, 0.8105f, 1.0000f, 1, 0.7266f, 0.7910f),
            PartSlice("body", 0.5098f, 0.2969f, 0.8203f, 0.9551f, 3, 0.5000f, 0.7266f),
            PartSlice("legHR", 0.3887f, 0.7539f, 0.5449f, 0.9648f, 5, 0.4648f, 0.7773f),
            PartSlice("legFR", 0.5898f, 0.7539f, 0.7168f, 1.0000f, 5, 0.6484f, 0.7773f),
            PartSlice("head", 0.5547f, 0.3301f, 0.8711f, 0.7324f, 6, 0.6445f, 0.6875f)
        ),
        BeastType.QIONGQI to listOf(
            PartSlice("tail", 0.1191f, 0.5625f, 0.3730f, 0.9609f, 0, 0.3086f, 0.6484f),
            PartSlice("wingFar", 0.4531f, 0.2832f, 0.7500f, 0.5723f, 1, 0.6484f, 0.5039f),
            PartSlice("legHL", 0.2383f, 0.7344f, 0.3809f, 0.9609f, 1, 0.3164f, 0.7617f),
            PartSlice("legFL", 0.5586f, 0.7461f, 0.6934f, 1.0000f, 1, 0.6250f, 0.7715f),
            PartSlice("wing", 0.3105f, 0.4023f, 0.6035f, 0.7480f, 2, 0.5430f, 0.6289f),
            PartSlice("wingTip", 0.1152f, 0.2480f, 0.5254f, 0.7363f, 2, 0.4199f, 0.5508f),
            PartSlice("body", 0.1152f, 0.2480f, 0.8301f, 1.0000f, 3, 0.5000f, 0.7266f),
            PartSlice("legHR", 0.3574f, 0.7344f, 0.4922f, 0.9297f, 5, 0.4199f, 0.7617f),
            PartSlice("legFR", 0.6699f, 0.7461f, 0.8145f, 0.9570f, 5, 0.7266f, 0.7715f),
            PartSlice("head", 0.6348f, 0.3691f, 0.8828f, 0.7695f, 6, 0.6797f, 0.6289f)
        ),
        BeastType.TAOTIE to listOf(
            PartSlice("tail", 0.1328f, 0.4277f, 0.3359f, 0.9102f, 0, 0.2852f, 0.7031f),
            PartSlice("legHL", 0.2246f, 0.8184f, 0.3945f, 0.9590f, 1, 0.3086f, 0.8438f),
            PartSlice("legFL", 0.5020f, 0.8438f, 0.5977f, 1.0000f, 1, 0.5430f, 0.8691f),
            PartSlice("body", 0.1387f, 0.2910f, 0.7891f, 0.9492f, 3, 0.5000f, 0.7266f),
            PartSlice("legHR", 0.3711f, 0.8184f, 0.5254f, 1.0000f, 5, 0.4395f, 0.8438f),
            PartSlice("legFR", 0.5742f, 0.8438f, 0.7656f, 0.9902f, 5, 0.6641f, 0.8691f),
            PartSlice("head", 0.4492f, 0.2949f, 0.8652f, 0.7402f, 6, 0.5039f, 0.6445f),
            PartSlice("jaw", 0.4453f, 0.6523f, 0.8535f, 0.9492f, 7, 0.5312f, 0.7266f)
        ),
        BeastType.BAIZE to listOf(
            PartSlice("tail", 0.1426f, 0.4375f, 0.4277f, 0.8320f, 0, 0.3672f, 0.6445f),
            PartSlice("tail2", 0.2988f, 0.3242f, 0.6895f, 0.7012f, 1, 0.4004f, 0.6289f),
            PartSlice("legHL", 0.3047f, 0.7539f, 0.4395f, 0.9375f, 1, 0.3750f, 0.7773f),
            PartSlice("legFL", 0.6758f, 0.7656f, 0.8047f, 0.9668f, 1, 0.7344f, 0.7910f),
            PartSlice("body", 0.1504f, 0.1836f, 0.8301f, 1.0000f, 3, 0.5000f, 0.7266f),
            PartSlice("legHR", 0.4160f, 0.7539f, 0.5449f, 0.9395f, 5, 0.4727f, 0.7773f),
            PartSlice("legFR", 0.5898f, 0.7539f, 0.7168f, 1.0000f, 5, 0.6523f, 0.7773f),
            PartSlice("head", 0.4824f, 0.1816f, 0.8574f, 0.7988f, 6, 0.6543f, 0.6289f)
        ),
        BeastType.XUANWU to listOf(
            PartSlice("legHL", 0.1602f, 0.7734f, 0.3164f, 0.9531f, 1, 0.2441f, 0.8008f),
            PartSlice("legFL", 0.5449f, 0.8320f, 0.6875f, 0.9980f, 1, 0.6152f, 0.8555f),
            PartSlice("body", 0.1172f, 0.3281f, 0.7480f, 1.0000f, 3, 0.5000f, 0.7266f),
            PartSlice("legHR", 0.2930f, 0.7988f, 0.4336f, 0.9219f, 5, 0.3555f, 0.8242f),
            PartSlice("legFR", 0.6484f, 0.8242f, 0.8184f, 0.9297f, 5, 0.7383f, 0.8496f),
            PartSlice("head", 0.6758f, 0.6035f, 0.8809f, 0.8477f, 6, 0.7188f, 0.7578f),
            PartSlice("snake", 0.6016f, 0.3184f, 0.8223f, 0.6270f, 7, 0.7188f, 0.6406f)
        ),
        BeastType.YINGLONG to listOf(
            PartSlice("tail", 0.1250f, 0.5391f, 0.4160f, 0.9688f, 0, 0.3555f, 0.7031f),
            PartSlice("legHL", 0.3535f, 0.7539f, 0.4473f, 0.9629f, 1, 0.3809f, 0.7773f),
            PartSlice("legFL", 0.6680f, 0.7734f, 0.8047f, 1.0000f, 1, 0.7324f, 0.7969f),
            PartSlice("wing", 0.2949f, 0.4238f, 0.5664f, 0.7949f, 2, 0.5117f, 0.6484f),
            PartSlice("wingTip", 0.1699f, 0.2168f, 0.5684f, 0.6191f, 2, 0.4297f, 0.5215f),
            PartSlice("body", 0.1250f, 0.2168f, 0.8730f, 0.9609f, 3, 0.5000f, 0.7266f),
            PartSlice("legHR", 0.4238f, 0.7656f, 0.5645f, 0.9277f, 5, 0.4844f, 0.7910f),
            PartSlice("legFR", 0.5703f, 0.7656f, 0.7070f, 1.0000f, 5, 0.6406f, 0.7910f),
            PartSlice("head", 0.5742f, 0.2324f, 0.8730f, 0.7324f, 6, 0.6445f, 0.5957f)
        ),
        BeastType.ZHUQUE to listOf(
            PartSlice("tail1", 0.1348f, 0.2598f, 0.5352f, 0.6270f, 0, 0.4844f, 0.6445f),
            PartSlice("tail2", 0.1289f, 0.5371f, 0.5332f, 0.8516f, 0, 0.4785f, 0.7031f),
            PartSlice("tail3", 0.1289f, 0.7617f, 0.5254f, 1.0000f, 0, 0.4688f, 0.7520f),
            PartSlice("legFL", 0.5000f, 0.8320f, 0.6426f, 0.9941f, 1, 0.5703f, 0.8555f),
            PartSlice("body", 0.1875f, 0.2461f, 0.8711f, 0.9883f, 3, 0.5000f, 0.7266f),
            PartSlice("legFR", 0.6191f, 0.8320f, 0.7520f, 0.9531f, 5, 0.6738f, 0.8555f),
            PartSlice("wing", 0.4941f, 0.5039f, 0.7285f, 0.7656f, 5, 0.6680f, 0.5898f),
            PartSlice("wingTip", 0.4531f, 0.4961f, 0.7109f, 0.9141f, 5, 0.6191f, 0.6523f),
            PartSlice("head", 0.6152f, 0.2715f, 0.8711f, 0.6875f, 6, 0.6836f, 0.5898f)
        ),
        BeastType.HUODAO to listOf(
            PartSlice("tail1", 0.1270f, 0.2168f, 0.4980f, 0.5977f, 0, 0.4453f, 0.6250f),
            PartSlice("tail2", 0.1289f, 0.5078f, 0.4941f, 0.8809f, 0, 0.4336f, 0.6738f),
            PartSlice("legHL", 0.2969f, 0.8301f, 0.4082f, 0.9512f, 1, 0.3359f, 0.7773f),
            PartSlice("legFL", 0.7070f, 0.7656f, 0.8633f, 0.9609f, 1, 0.7773f, 0.7910f),
            PartSlice("body", 0.1426f, 0.2168f, 0.8633f, 0.9961f, 3, 0.5000f, 0.7266f),
            PartSlice("legHR", 0.3848f, 0.7539f, 0.5254f, 0.9961f, 5, 0.4453f, 0.7773f),
            PartSlice("legFR", 0.5977f, 0.7539f, 0.7402f, 0.9395f, 5, 0.6680f, 0.7773f),
            PartSlice("head", 0.5430f, 0.2910f, 0.8711f, 0.7871f, 6, 0.6348f, 0.6348f)
        ),
        BeastType.ZHULONG to listOf(
            PartSlice("tail1", 0.1191f, 0.3223f, 0.3965f, 0.7441f, 0, 0.3418f, 0.7129f),
            PartSlice("tail2", 0.1191f, 0.6543f, 0.4023f, 0.9609f, 0, 0.3477f, 0.7520f),
            PartSlice("legHL", 0.3438f, 0.8047f, 0.4668f, 0.9141f, 1, 0.4004f, 0.8301f),
            PartSlice("legFL", 0.6680f, 0.8242f, 0.8105f, 0.9922f, 1, 0.7383f, 0.8496f),
            PartSlice("seg", 0.3320f, 0.6484f, 0.5840f, 0.8418f, 2, 0.5508f, 0.7520f),
            PartSlice("body", 0.1309f, 0.2129f, 0.8809f, 0.9668f, 3, 0.5000f, 0.7266f),
            PartSlice("legHR", 0.4434f, 0.8184f, 0.5840f, 0.9648f, 5, 0.5039f, 0.8438f),
            PartSlice("legFR", 0.5645f, 0.8184f, 0.7070f, 1.0000f, 5, 0.6348f, 0.8438f),
            PartSlice("head", 0.5176f, 0.2129f, 0.8809f, 0.7656f, 6, 0.6348f, 0.6348f)
        ),
        BeastType.QILIN to listOf(
            PartSlice("tail1", 0.1309f, 0.4043f, 0.4727f, 0.7539f, 0, 0.4141f, 0.6738f),
            PartSlice("tail2", 0.1309f, 0.6641f, 0.4668f, 0.9727f, 0, 0.4062f, 0.7227f),
            PartSlice("tail3", 0.2949f, 0.2500f, 0.6953f, 0.6367f, 1, 0.4102f, 0.5859f),
            PartSlice("legHL", 0.4082f, 0.7598f, 0.4668f, 0.9316f, 1, 0.4004f, 0.7852f),
            PartSlice("legFL", 0.7070f, 0.7656f, 0.8496f, 0.9668f, 1, 0.7773f, 0.7910f),
            PartSlice("body", 0.1836f, 0.0859f, 0.6953f, 0.9922f, 3, 0.5000f, 0.7266f),
            PartSlice("legHR", 0.4434f, 0.7598f, 0.5840f, 0.9395f, 5, 0.5039f, 0.7852f),
            PartSlice("legFR", 0.6094f, 0.7598f, 0.7461f, 0.9961f, 5, 0.6797f, 0.7852f),
            PartSlice("head", 0.5703f, 0.0859f, 0.8691f, 0.7891f, 6, 0.6875f, 0.5957f)
        )
    )
}
