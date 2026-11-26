package com.pifu.api.skin;

import com.habitrain.lottery.api.skin.SkinQuality;

import java.util.List;

/**
 * 「皮肤包」扩展点（{@code pifu_skin_pack}）的声明接口。
 *
 * <h2>这是什么</h2>
 * pifu 主模组在启动时会收集所有在自己的 {@code fabric.mod.json} 里这样声明的模组：
 *
 * <pre>{@code
 * "entrypoints": {
 *   "pifu_skin_pack": ["com.example.mypack.MyPack"]
 * }
 * }</pre>
 *
 * 然后逐个扫描该模组 jar 内的
 * {@code assets/starrailexpress/models/item/skins/<type>/<id>.json}，
 * 把每个文件注册成一张皮肤（{@code <type>/<id>}），模型 id 指向
 * {@code starrailexpress:item/skins/<type>/<id>}。
 *
 * <h2>为什么要做成接口而不是「只放资产」</h2>
 * 纯资产扫描无法表达「这张是红皮 / 那张是蓝皮」这类信息，也不方便单个包做取舍。
 * 接口所有方法都有默认实现，所以最小用法就是一个空类：
 *
 * <pre>{@code
 * public final class MyPack implements PifuSkinPack {
 * }
 * }</pre>
 *
 * <h2>约束（和服务端相关的那个坑）</h2>
 * 皮肤定义<b>两端都要注册</b>：客户端负责渲染与衣柜，服务端负责校验装备请求。
 * 所以皮肤包必须同时装进客户端与服务端的 {@code mods/}，并声明 {@code "environment": "*"}。
 *
 * <h2>资源命名空间</h2>
 * 模型放在 {@code assets/starrailexpress/...}（与哈比列车官方皮肤同命名空间、同目录，靠 id 前缀区分），
 * 贴图也跟着模型走。清单、几何、动画这些 tacz 类渲染数据放在 {@code assets/pifu/bedrock/...}
 * （{@code skins*.json} 会被主模组自动发现，不必登记）。
 */
public interface PifuSkinPack {

    /** pifu 认得的皮肤类型；只有这些目录下的模型会被扫描。 */
    List<String> SUPPORTED_TYPES = List.of("knife", "revolver", "bat", "grenade");

    /** 包名（只用于日志）。 */
    default String packName() {
        return "unnamed pack";
    }

    /** 这个包要扫描哪些类型；默认全部武器类型。 */
    default List<String> types() {
        return SUPPORTED_TYPES;
    }

    /** 单个皮肤是否收录；默认全收。 */
    default boolean accept(String type, String skinId) {
        return true;
    }

    /** 品质档（决定衣柜卡片的稀有度样式）；默认紫皮。 */
    default SkinQuality quality(String type, String skinId) {
        return SkinQuality.PURPLE;
    }

    /** 名称渲染色（ARGB）；默认与 pifu 普通武器皮肤一致的淡蓝紫。 */
    default int accentColor(String type, String skinId) {
        return 0xFFAAAAFF;
    }
}
