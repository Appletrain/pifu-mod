package com.pifu.compat;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * 红皮名单的<b>纯逻辑</b>（没有文件 IO、没有日志、没有宿主依赖），因此可以放进离线门禁直接测。
 *
 * <p>规则由服主 2026-11-16 定稿：</p>
 * <ul>
 *   <li><b>只增不删</b>：{@link #newRedKeys} 只返回「当前是红皮、但名单里还没有」的键；
 *       名单里已有的一律不再改动，降级 / 皮肤被移除的键也<b>保留</b>（{@link #staleKeys} 只用来提示）。</li>
 *   <li><b>手动删 = 放行</b>：放行列表 {@code optedOut} 里的键即使当前是红皮也不追加进名单、也不拦截，
 *       于是它能像普通皮肤一样自动入池。这是服主唯一「允许红皮自动进箱子」的入口。</li>
 *   <li><b>拦的是「当前是红皮 且 在名单里 且 没被放行」</b>（{@link #blocked}）—— 名单里的键如果后来
 *       降成紫色，就不再拦它，避免一条已经变普通的皮肤永远进不了池子。</li>
 * </ul>
 */
public final class RedRosterRules {

    private RedRosterRules() {
    }

    /**
     * 本次要追加进名单的键：当前是红皮、名单里没有、也没有被服主放行。结果按字典序、已去重。
     */
    public static List<String> newRedKeys(Collection<String> redNow, Set<String> roster, Set<String> optedOut) {
        List<String> added = new ArrayList<>();
        if (redNow == null || redNow.isEmpty()) {
            return added;
        }
        Set<String> seen = roster == null ? Set.of() : roster;
        Set<String> out = optedOut == null ? Set.of() : optedOut;
        for (String key : new TreeSet<>(redNow)) {
            if (key == null || key.isBlank()) {
                continue;
            }
            if (seen.contains(key) || out.contains(key)) {
                continue;
            }
            added.add(key);
        }
        return added;
    }

    /**
     * 本次要拦截（不自动入池）的键：当前是红皮、在名单里、且没有被服主放行。结果按字典序。
     */
    public static Set<String> blocked(Collection<String> redNow, Set<String> roster, Set<String> optedOut) {
        Set<String> blocked = new TreeSet<>();
        if (redNow == null || redNow.isEmpty()) {
            return blocked;
        }
        Set<String> seen = roster == null ? Set.of() : roster;
        Set<String> out = optedOut == null ? Set.of() : optedOut;
        for (String key : redNow) {
            if (key == null || key.isBlank()) {
                continue;
            }
            if (seen.contains(key) && !out.contains(key)) {
                blocked.add(key);
            }
        }
        return blocked;
    }

    /**
     * 名单里有、但当前已经不是红皮的键（品质被降级，或者这件皮肤已经从包里移除）。
     * <b>只用于打日志提示</b>：这些键不会从名单里删掉，也不参与拦截。
     */
    public static List<String> staleKeys(Collection<String> redNow, Set<String> roster) {
        List<String> stale = new ArrayList<>();
        if (roster == null || roster.isEmpty()) {
            return stale;
        }
        Set<String> now = redNow == null ? new LinkedHashSet<>() : new LinkedHashSet<>(redNow);
        for (String key : new TreeSet<>(roster)) {
            if (key == null || key.isBlank()) {
                continue;
            }
            if (!now.contains(key)) {
                stale.add(key);
            }
        }
        return stale;
    }
}
