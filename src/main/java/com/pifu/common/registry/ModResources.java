package com.pifu.common.registry;

import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.FileSystem;
import java.nio.file.FileSystemNotFoundException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collections;

/**
 * 从<b>本模组自己的 jar</b> 里解析资源目录。全模组只有这一处碰 zip 文件系统。
 *
 * <h2>为什么必须集中在这里（这是一个已经炸过的坑）</h2>
 * {@code jdk.zipfs} 规定：<b>同一个 jar URI 只能存在一个 {@code FileSystem} 实例</b>。
 * 在 1.21.1 / Fabric 0.19.2 上实测的崩溃（2026-09-28 客户端的 {@code Initializing game}）：
 *
 * <pre>
 * java.lang.RuntimeException: Could not execute entrypoint stage 'main' ... provided by 'pifu'
 * Caused by: java.nio.file.FileSystemAlreadyExistsException
 *   at com.pifu.common.registry.HatItemRegistry.getResourcePath(HatItemRegistry.java:73)
 * </pre>
 *
 * 触发顺序是：宿主 {@code habitrain_lottery} 的 {@code onInitialize} 先执行（mod id 排序在前），
 * 它调用本模组的皮肤注册器；注册器用 {@code ModContainer.findPath(...)} 打开了 pifu.jar 的
 * zipfs —— Fabric 会<b>缓存并且永不关闭</b>这个实例；随后本模组的 {@code Hats.onInitialize}
 * 走到 {@code HatItemRegistry}，那里再对同一个 URI 调 {@code FileSystems.newFileSystem(...)}，
 * 于是抛 {@code FileSystemAlreadyExistsException}，main 入口点整体失败，游戏直接起不来。
 *
 * <h2>因此这里的纪律是</h2>
 * <ol>
 *   <li><b>优先用 Fabric 的容器视图</b>（{@code ModContainer.findPath}）：它按模组 jar 缓存唯一实例，
 *       而且只在本模组自己的 jar 里找——不会被 classpath 上别的模组同名目录抢走。</li>
 *   <li>兜底（开发环境 / 非常规打包）走 classloader 时，<b>先 {@code getFileSystem} 复用已存在的实例</b>，
 *       只有确实不存在时才 {@code newFileSystem}，并且<b>故意不关闭</b>——与 Fabric 的做法一致。
 *       关掉别人（或 Fabric）正在用的实例，会把同一个异常留给后面任何打开同一 URI 的代码。</li>
 * </ol>
 */
public final class ModResources {

    private ModResources() {
    }

    /**
     * 解析某个资源目录（相对资源根，如 {@code assets/hats/models/item}）。
     *
     * @param modId  本模组的 mod id（用于走 Fabric 的容器视图）
     * @param dir    目录（斜杠分隔，不要前导斜杠）
     * @param anchor 本模组的一个类（兜底走它的 classloader）
     * @return 目录路径；找不到时返回 {@code null}
     */
    public static Path resolveDir(String modId, String dir, Class<?> anchor) throws IOException {
        Path viaContainer = viaContainer(modId, dir);
        if (viaContainer != null) {
            return viaContainer;
        }
        return viaClassLoader(dir, anchor);
    }

    /** Fabric 的模组容器视图；不可用（非 Fabric 环境或路径不存在）时返回 null。 */
    static Path viaContainer(String modId, String dir) {
        try {
            return FabricLoader.getInstance()
                    .getModContainer(modId)
                    .flatMap(container -> container.findPath(dir))
                    .filter(Files::exists)
                    .orElse(null);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** classloader 兜底：可能是目录（开发环境），也可能是 jar 内的一个路径。 */
    static Path viaClassLoader(String dir, Class<?> anchor) throws IOException {
        URL url = anchor.getClassLoader().getResource(dir);
        if (url == null) {
            return null;
        }
        try {
            if (!"jar".equals(url.getProtocol())) {
                return Paths.get(url.toURI());
            }
            return zipfsPath(url.toURI(), dir);
        } catch (URISyntaxException e) {
            throw new IOException("resource url is not a valid URI: " + url, e);
        }
    }

    /**
     * 复用已存在的 zipfs，必要时创建一个并<b>保持打开</b>。
     *
     * @see ModResources 类注释里的第 2 条纪律
     */
    private static Path zipfsPath(java.net.URI uri, String dir) throws IOException {
        FileSystem fs;
        try {
            fs = FileSystems.getFileSystem(uri);
        } catch (FileSystemNotFoundException absent) {
            // 故意不关闭：Fabric 自己也是这样按模组 jar 缓存文件系统的。
            fs = FileSystems.newFileSystem(uri, Collections.emptyMap());
        }
        return fs.getPath(dir);
    }
}
