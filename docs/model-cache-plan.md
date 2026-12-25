# pifu-mod 客户端模型缓存修复方案

**建议优先修复模型查询缓存。** 同一次客户端运行中，原始网格一直是 26 份，`PifuMeshModel` 却在约 13 分钟内从 15,075 个增至 114,164 个。建议让同一资源周期内的相同几何共享面片，并限制每个模型变体持有的基础模型数量。这样即使动态加载器反复返回新实例，旧包装也能被回收。

文档状态为待实施。改动范围建议限定在 `pifu-mod` 客户端，沿用现有 Habitrain Lottery 皮肤接口。优先保留 ModernFix、Continuity 和 Iris 的现有配置，以便在同一环境中复测。

## 1. 现场证据

记录来自 2026-12-22 同一个客户端 JVM 的两份 spark 堆摘要。客户端使用 Minecraft 1.21.1、Fabric Loader 0.19.2、Java 25.0.1、G1 和 30 GiB 最大堆。共加载 217 个模组，包括 `pifu 1.21.1-1.0.0`、`habitrain_lottery 1.3.0`、ModernFix 5.25.1 和 Continuity 3.0.0。

| 指标 | 17:18:07 | 17:30:54 | 增量 |
|---|---:|---:|---:|
| 堆摘要中所有对象的总大小 | 2.74 GiB | 15.51 GiB | 12.77 GiB |
| `int[]` | 1.50 GiB | 10.99 GiB | 9.49 GiB |
| `BakedQuad` | 0.44 GiB | 3.28 GiB | 2.84 GiB |
| `BakedQuad` 实例 | 11,921,788 | 88,072,352 | 76,150,564 |
| `PifuMeshModel` 实例 | 15,075 | 114,164 | 99,089 |
| `SimpleBakedModel` 实例 | 17,289 | 118,828 | 101,539 |
| `EmissiveBakedModel` 实例 | 33,718 | 236,128 | 202,410 |
| `PifuGeometry.Mesh` 实例 | 26 | 26 | 0 |
| `PifuGeometry.Element` 实例 | 2,050 | 2,050 | 0 |

两次统计相隔约 12 分 46 秒。`int[]` 和 `BakedQuad` 合计增长约 **12.33 GiB，占堆增量的 96.55%**。新增整型数组的平均大小约为 144 字节，与当前 JVM 中 `int[32]` 的大小吻合。第二次采样时整机已用物理内存约 30.95 / 31.79 GiB。

**证据边界**　两份 `.sparkheap` 描述了两个时点的对象数量和大小，无法展示谁持有这些对象，也不能当成同一时刻一次 GC 前后的对照。运行时采样来自同一玩家较早的另一次启动。下文的缓存路径有源码和采样支持，实际可释放内存需要复测确认。

## 2. 为什么相同的皮肤会重复构建

1. 较早的 `.sparkprofile` 在 `SkinClient.bakedModel` 查询模型时记录到了 ModernFix 的 `DynamicMap.get` 和 `loadBakedModelDynamic`。同一路径的返回值经过 Lottery 的 `SkinModelLookupMixin`，进入 [PifuRenderBindings.register](../src/main/java/com/pifu/client/PifuRenderBindings.java#L43) 注册的包装逻辑。
2. [PifuMeshModels.wrapLookup](../src/main/java/com/pifu/client/model/PifuMeshModels.java#L82) 先按资源 ID 查找，再用 `IdentityHashMap` 比较基础模型的对象身份。同一皮肤若返回不同的实例，查询就会失效。
3. [PifuMeshModel 构造函数](../src/main/java/com/pifu/client/model/PifuMeshModel.java#L69) 每次调用 `build`。每个有效面都会分配 `int[32]` 并创建一个 [BakedQuad](../src/main/java/com/pifu/client/model/PifuMeshModel.java#L150)。
4. [perId.put](../src/main/java/com/pifu/client/model/PifuMeshModels.java#L109) 同时保留原始模型和包装对象。当前缓存没有单个 ID 的容量上限，直到[资源重载](../src/main/java/com/pifu/client/model/PifuMeshModels.java#L192)才统一清空。失败集合也以模型实例为键。

只换成 `WeakHashMap` 仍有风险。包装对象通过 `base` 等字段可能引用原始模型，缓存值可以让弱键继续存活。

## 3. 修改设计

| 建议文件 | 职责 |
|---|---|
| 新增 `PifuBakedGeometry.java` | 保存烘焙后的面片、跳过面数等可共享数据 |
| 新增 `PifuMeshCache.java` | 管理当前资源周期的几何、包装和失败日志记录 |
| 修改 [PifuMeshModel.java](../src/main/java/com/pifu/client/model/PifuMeshModel.java) | 接收基础模型与共享几何，保留模型委托和实例特有的合并结果 |
| 修改 [PifuMeshModels.java](../src/main/java/com/pifu/client/model/PifuMeshModels.java) | 让加载期烘焙和运行时查询走同一条几何构建路径，负责重载切换 |
| 新增 `PifuMeshCacheTest.java` | 覆盖基础模型不断变化、资源重载、并发与失败重试 |

### 3.1 共享已烘焙面片

将 `build` 和 `bakeFace` 的调用从包装构造函数移到几何缓存的首次构建过程。保留现有 UV、旋转、法线、绕序、光照和纹理解析算法。建议将结果封装为以下数据结构。

```java
record PifuBakedGeometry(List<BakedQuad> quads, int skippedFaces) {
    PifuBakedGeometry {
        quads = List.copyOf(quads);
    }
}
```

`List.copyOf` 只保护列表结构。共享面片及其顶点数组也必须按只读数据使用，需要改写顶点的渲染路径应先复制。

几何键由当前周期内的规范网格标识、实际材质和图集上下文决定。通过已注册的几何表解析 `item/` 和 `_in_hand` 别名。只有网格和材质都一致时才共享。避免把动态 `BakedModel`、每次创建的纹理查询函数或未经验证的任意 ID 放进几何键。

### 3.2 每个有效模型变体只保留最近一次包装

`lookupCache` 的键取自当前资源表可解析的模型变体。普通视角和手持视角可以共享几何，各自保留需要的基础模型。下面的伪代码描述单次查询，省略了现有的空值、缺失模型、重复包装和异常处理。

```java
record WrappedModelEntry(BakedModel source, BakedModel wrapped) {}

var cached = lookupCache.get(variantKey);
if (cached != null && cached.source() == model) {
    return cached.wrapped();
}

var geometry = getOrBakeGeometry(geometryKey, mesh, getter);
var wrapped = wrapPreservingContinuity(model, geometry);
lookupCache.put(variantKey, new WrappedModelEntry(model, wrapped));
return wrapped;
```

- 同一基础模型重复查询时，直接返回原包装。基础模型变化时，替换该变体的旧条目，返回与本次输入匹配的包装。
- `modifyModelAfterBake` 和 `wrapLookup` 共用 `getOrBakeGeometry`。同一键的并发首次构建只发布一份完整结果，避免在持有全局锁时调用外部模型加载器。
- 纹理未就绪或烘焙异常时沿用原有回退逻辑，允许下次重试。将 `LOOKUP_FAILED` 改为按已解析的资源 ID 记录，每个周期每个 ID 最多警告一次。
- 将 `mergedCache` 保留在包装实例内。它引用了基础模型的面片，跨实例共享可能让旧几何或错误材质再次出现。

### 3.3 资源周期和兼容性

把网格表、纹理解析上下文、共享几何、最近包装和失败记录归到同一个资源周期对象。加载回调捕获所属周期。新资源准备成功后再切换当前引用，重载失败保留仍可用的旧状态。旧回调只写入所属周期，防止旧图集数据进入新缓存。退出世界时释放会话特有引用，客户端关闭时释放剩余引用。

保留 [wrapPreservingContinuity](../src/main/java/com/pifu/client/model/PifuMeshModels.java#L157) 的外层自发光包装。检查基础模型的变换、物品覆盖、粒子贴图和自定义渲染委托。已包含 `PifuMeshModel` 的模型应按原契约跳过重复包装。

## 4. 验证与验收

**自动化测试**

| 操作 | 预期结果 |
|---|---|
| 一个 ID、一个基础实例，连续查询 10 万次 | 只构建一次几何，重复返回同一包装 |
| 一个 ID、相同材质，连续传入 10 万个不同基础实例 | 几何只构建一次，包装缓存最终只有一项，最后一次查询指向最新基础模型 |
| 同一网格使用两套材质或不同图集 | 分别构建，贴图互不污染 |
| 烘焙入口与运行时入口同时查询同一几何 | 共享完整结果，无重复发布或死锁 |
| 首次贴图缺失，随后恢复 | 可以重试成功，失败记录不持有模型实例 |
| 重载完成后再让旧回调结束 | 新缓存中没有旧面片或旧纹理引用 |

在 `mods/pifu-mod` 目录使用仓库的 Gradle Wrapper 构建。Linux 和 macOS 执行 `./gradlew build --no-daemon`，Windows PowerShell 执行 `.\gradlew.bat build --no-daemon`。确认新增测试实际执行，构建后检查本次启动的 Gradle 进程已退出。

**客户端复测**

1. 使用相同的整合包、JVM 参数、光影配置和皮肤组合，对照原版与修复版。重复进入多人大厅、切换手持皮肤、观察佩戴背饰的玩家并跨局测试。
2. 建议新增默认关闭的 `-Dpifu.debugMeshCache=true`。开启后每 60 秒汇总一次资源周期、有效变体数、几何构建次数、几何缓存条目数、包装条目数、替换次数和失败次数。区分累计创建次数与当前持有数量。
3. 在启动后第 3、15、30 分钟分别执行 `/sparkc heapsummary --run-gc-before --save-to-file`，保存 `.sparkheap`。主动 GC 可能暂停游戏，选在测试服局间执行。比较各次摘要中的 `PifuMeshModel`、`BakedQuad`、`int[]` 和老年代占用。
4. 单独做五次 `F3 + T` 重载测试，确认第一及第三人称、背饰、头饰、武器动画、Continuity 自发光和 Iris 阴影正常。将重载测试与长时间运行测试分开，防止重载清空缓存掩盖持续增长。

**通过条件**　固定皮肤和材质集合预热后，几何条目数与有效几何键数量一致，包装条目数不超过有效变体数。持续运行 30～60 分钟时，相同场景下的面片和顶点数组数量趋于稳定，模型显示正常。26 份原始网格只是现场观测值，实际缓存上限由当前资源表和材质组合决定。

如果缓存条目已经稳定、堆占用仍持续上涨，再通过堆转储检查 `PifuMeshModel` 和 `BakedQuad` 到 GC Roots 的引用路径，定位其他持有者。复测前不预估能释放的具体内存量。
