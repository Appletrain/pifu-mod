package com.pifu.compat;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 服务端配置 {@code config/pifu-server.json}（2026-11-20 新增，服主定稿）。
 *
 * <p>为什么单独一个文件、而不是塞进客户端 {@code pifu.json}：服主要求「做成服务器后台的
 * 配置文件形式」—— 正式服的这份文件在<b>服务端</b>的 config 目录里，服主改完重启服务端即可，
 * 客户端不用管、也不用重发整合包。</p>
 *
 * <p>目前的键：</p>
 * <ul>
 *   <li>{@code placementUncapped}（默认 false）：自定义摆放的「缩放不能超过该皮肤默认大小」
 *       限制是否解除。给服主临时摆大件找位置用；打开后<b>只对本机（客户端自己）生效</b>，
 *       别人看到的你仍然受各自默认值约束（渲染侧不会因为别人开了就跟着变大）。</li>
 * </ul>
 *
 * <p>客户端也读同一个文件名：单人游戏没有服务端配置文件时，用本机 config 里这份兜底；
 * 连到开了同步的服务器时，以服务端下发的值为准（见 {@code PlacementNetClient}）。</p>
 */
public final class ServerConfig {

    public static final String FILE_NAME = "pifu-server.json";

    private static final int VERSION = 1;

    private static boolean loaded;
    private static boolean placementUncapped;

    private ServerConfig() {
    }

    /** 幂等：第一次访问时读盘；文件不存在就写一份带默认值的。 */
    public static synchronized void load() {
        if (loaded) {
            return;
        }
        loaded = true;
        Path path = file();
        try {
            if (!Files.exists(path)) {
                writeDefaults(path);
                return;
            }
            String text = Files.readString(path, StandardCharsets.UTF_8);
            JsonObject root = JsonParser.parseString(text).getAsJsonObject();
            if (root.has("placementUncapped") && root.get("placementUncapped").isJsonPrimitive()) {
                placementUncapped = root.get("placementUncapped").getAsBoolean();
            }
        } catch (IOException | RuntimeException ex) {
            warn("读取失败，按默认值处理：" + ex);
        }
    }

    public static boolean placementUncapped() {
        load();
        return placementUncapped;
    }

    /** 只给测试/调试用；正式流程是服主改文件后重启。 */
    public static synchronized void setPlacementUncapped(boolean value) {
        load();
        if (placementUncapped == value) {
            return;
        }
        placementUncapped = value;
        writeCurrent();
    }

    public static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve(FILE_NAME);
    }

    private static void writeDefaults(Path path) {
        try {
            Files.createDirectories(path.getParent());
            Files.writeString(path, defaultJson(placementUncapped), StandardCharsets.UTF_8);
        } catch (IOException | RuntimeException ex) {
            warn("写入默认配置失败：" + ex);
        }
    }

    private static synchronized void writeCurrent() {
        Path path = file();
        try {
            Files.createDirectories(path.getParent());
            Files.writeString(path, defaultJson(placementUncapped), StandardCharsets.UTF_8);
        } catch (IOException | RuntimeException ex) {
            warn("写入失败：" + ex);
        }
    }

    private static String defaultJson(boolean uncapped) {
        JsonObject root = new JsonObject();
        root.addProperty("version", VERSION);
        root.addProperty("_comment", "服务端配置：改完重启服务器生效。placementUncapped=true 时解除"
                + "「自定义摆放的缩放不超过该皮肤默认大小」限制（只影响自己看到的摆件）。");
        root.addProperty("placementUncapped", uncapped);
        return root.toString();
    }

    private static void warn(String message) {
        try {
            com.pifu.Hats.LOGGER.warn("[pifu] 服务端配置 {}：{}", FILE_NAME, message);
        } catch (RuntimeException ignored) {
            // 极端情况下 LOGGER 还没初始化，忽略即可
        }
    }
}
