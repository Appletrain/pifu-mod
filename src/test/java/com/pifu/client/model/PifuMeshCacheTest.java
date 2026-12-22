package com.pifu.client.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.blaze3d.platform.NativeImage;
import com.pifu.client.model.PifuGeometry.Element;
import com.pifu.client.model.PifuGeometry.Face;
import com.pifu.client.model.PifuGeometry.Mesh;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import me.pepperbell.continuity.client.model.EmissiveBakedModel;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.ItemOverrides;
import net.minecraft.client.renderer.block.model.ItemTransform;
import net.minecraft.client.renderer.block.model.ItemTransforms;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.metadata.animation.FrameSize;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.Material;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceMetadata;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Vector3f;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class PifuMeshCacheTest {

    private static final ResourceLocation SKIN_MODEL_ID =
            ResourceLocation.fromNamespaceAndPath("starrailexpress", "item/skins/bat/pifu_modao_qianren");
    private static final ResourceLocation SKIN_IN_HAND_ID =
            ResourceLocation.fromNamespaceAndPath("starrailexpress", "item/skins/bat/pifu_modao_qianren_in_hand");
    private static final ResourceLocation HAT_MODEL_ID =
            ResourceLocation.fromNamespaceAndPath("hats", "item/pifu_angel_duck");
    private static final ResourceLocation HAT_BARE_LOOKUP_ID =
            ResourceLocation.fromNamespaceAndPath("hats", "pifu_angel_duck");
    private static final ResourceLocation SKIN_TEXTURE_A =
            ResourceLocation.fromNamespaceAndPath("starrailexpress", "item/skins/bat/pifu_modao_qianren");
    private static final ResourceLocation SKIN_TEXTURE_B =
            ResourceLocation.fromNamespaceAndPath("starrailexpress", "item/skins/bat/pifu_modao_qianren_alt");
    private static final ResourceLocation HAT_TEXTURE =
            ResourceLocation.fromNamespaceAndPath("hats", "item/hats/pifu_angel_duck");
    private static final ResourceLocation ALT_ATLAS =
            ResourceLocation.fromNamespaceAndPath("pifu", "textures/atlas/preview.png");

    private final List<TestSprite> allocatedSprites = new ArrayList<>();

    @AfterEach
    void tearDown() {
        PifuMeshModels.shutdown();
        for (TestSprite sprite : allocatedSprites) {
            sprite.closeContents();
        }
        allocatedSprites.clear();
    }

    @Test
    void sameIdAndSameBaseModelQueried100kTimesBuildsGeometryOnceAndReusesWrapper() {
        TestSprite sprite = createSprite(TextureAtlas.LOCATION_BLOCKS, SKIN_TEXTURE_A, 64, 64, 0, 0);
        AtomicInteger spriteLookups = new AtomicInteger();
        Function<Material, TextureAtlasSprite> getter = material -> {
            spriteLookups.incrementAndGet();
            return sprite;
        };

        Mesh mesh = sampleMesh(SKIN_MODEL_ID, SKIN_TEXTURE_A);
        PifuMeshCache cache = new PifuMeshCache(
                1L,
                Map.of(SKIN_MODEL_ID, mesh),
                PifuMeshModels::wrapPreservingContinuity,
                getter);

        StubBakedModel baseModel = new StubBakedModel(sprite, List.of());
        BakedModel first = cache.wrapLookup(SKIN_MODEL_ID, baseModel);
        assertNotNull(first);

        for (int i = 1; i < 100_000; i++) {
            BakedModel current = cache.wrapLookup(SKIN_MODEL_ID, baseModel);
            assertSame(first, current);
        }

        assertEquals(1L, cache.geometryBuildCount());
        assertEquals(1, cache.geometryCacheSize());
        assertEquals(1, cache.lookupCacheSize());
        assertEquals(1L, cache.wrapperCreatedCount());
        assertEquals(0L, cache.wrapperReplacedCount());
        assertEquals(6, spriteLookups.get(), "6 faces should be resolved exactly once across 100,000 queries");
    }

    @Test
    void sameIdAndMaterialWith100kDistinctBaseModelsBuildsOnceAndRetainsOnlyLatestWrapper() {
        TestSprite meshSprite = createSprite(TextureAtlas.LOCATION_BLOCKS, SKIN_TEXTURE_A, 64, 64, 0, 0);
        TestSprite latestParticle = createSprite(TextureAtlas.LOCATION_BLOCKS, HAT_TEXTURE, 64, 64, 16, 16);
        Mesh mesh = sampleMesh(SKIN_MODEL_ID, SKIN_TEXTURE_A);

        PifuMeshCache cache = new PifuMeshCache(
                1L,
                Map.of(SKIN_MODEL_ID, mesh),
                PifuMeshModels::wrapPreservingContinuity,
                material -> meshSprite);

        BakedModel firstWrapped = null;
        BakedModel lastWrapped = null;
        StubBakedModel lastBase = null;
        BakedQuad finalBaseQuad = new BakedQuad(new int[32], -1, Direction.NORTH, latestParticle, true);
        ItemTransforms customTransforms = new ItemTransforms(
                ItemTransform.NO_TRANSFORM,
                ItemTransform.NO_TRANSFORM,
                ItemTransform.NO_TRANSFORM,
                ItemTransform.NO_TRANSFORM,
                new ItemTransform(new Vector3f(10.0F, 20.0F, 30.0F), new Vector3f(), new Vector3f(1.0F, 1.0F, 1.0F)),
                ItemTransform.NO_TRANSFORM,
                ItemTransform.NO_TRANSFORM,
                ItemTransform.NO_TRANSFORM);
        ItemOverrides customOverrides = ItemOverrides.EMPTY;

        for (int i = 0; i < 100_000; i++) {
            boolean isFinal = (i == 99_999);
            StubBakedModel base = isFinal
                    ? new StubBakedModel(
                            latestParticle,
                            List.of(finalBaseQuad),
                            customTransforms,
                            customOverrides,
                            false,
                            true,
                            false,
                            true)
                    : new StubBakedModel(meshSprite, List.of());
            BakedModel wrapped = cache.wrapLookup(SKIN_MODEL_ID, base);
            assertNotNull(wrapped);
            if (i == 0) {
                firstWrapped = wrapped;
            }
            lastBase = base;
            lastWrapped = wrapped;
        }

        assertEquals(1L, cache.geometryBuildCount());
        assertEquals(1, cache.geometryCacheSize());
        assertEquals(1, cache.lookupCacheSize());
        assertEquals(100_000L, cache.wrapperCreatedCount());
        assertEquals(99_999L, cache.wrapperReplacedCount());
        assertNotNull(firstWrapped);
        assertNotNull(lastWrapped);
        assertNotSame(firstWrapped, lastWrapped);

        PifuMeshModel firstMeshModel = assertInstanceOf(PifuMeshModel.class, firstWrapped);
        PifuMeshModel lastMeshModel = assertInstanceOf(PifuMeshModel.class, lastWrapped);
        assertSame(firstMeshModel.bakedGeometry(), lastMeshModel.bakedGeometry(),
                "All 100,000 wrapper replacements must share the single PifuBakedGeometry");
        assertSame(lastBase, lastMeshModel.baseModel(),
                "Final lookup wrapper must point to the latest base BakedModel");

        // Verify full delegation to the latest base model and per-instance mergedCache isolation
        assertSame(latestParticle, lastMeshModel.getParticleIcon());
        assertSame(customTransforms, lastMeshModel.getTransforms());
        assertSame(customOverrides, lastMeshModel.getOverrides());
        assertFalse(lastMeshModel.useAmbientOcclusion());
        assertTrue(lastMeshModel.isGui3d());
        assertFalse(lastMeshModel.usesBlockLight());
        assertTrue(lastMeshModel.isCustomRenderer());

        List<BakedQuad> mergedQuads = lastMeshModel.getQuads(null, null, null);
        assertEquals(1 + 6, mergedQuads.size());
        assertSame(finalBaseQuad, mergedQuads.get(0));

        // Hand variant shares the exact same baked geometry while maintaining its own single lookup entry
        StubBakedModel inHandBase = new StubBakedModel(meshSprite, List.of());
        PifuMeshModel inHandWrapped = assertInstanceOf(
                PifuMeshModel.class, cache.wrapLookup(SKIN_IN_HAND_ID, inHandBase));
        assertSame(lastMeshModel.bakedGeometry(), inHandWrapped.bakedGeometry());
        assertEquals(1L, cache.geometryBuildCount());
        assertEquals(2, cache.lookupCacheSize());
        assertTrue(cache.lookupCacheSize() <= cache.validVariantCount());
    }

    @Test
    void sameMeshWithDifferentMaterialsOrAtlasesBakesSeparatelyWithoutSpritePollution() {
        TestSprite spriteBlockA = createSprite(TextureAtlas.LOCATION_BLOCKS, SKIN_TEXTURE_A, 128, 128, 0, 0);
        TestSprite spriteBlockB = createSprite(TextureAtlas.LOCATION_BLOCKS, SKIN_TEXTURE_B, 128, 128, 32, 32);
        TestSprite spriteAltAtlasA = createSprite(ALT_ATLAS, SKIN_TEXTURE_A, 128, 128, 64, 64);

        Function<Material, TextureAtlasSprite> multiAtlasGetter = material -> {
            if (TextureAtlas.LOCATION_BLOCKS.equals(material.atlasLocation())) {
                if (SKIN_TEXTURE_A.equals(material.texture())) {
                    return spriteBlockA;
                }
                if (SKIN_TEXTURE_B.equals(material.texture())) {
                    return spriteBlockB;
                }
            }
            if (ALT_ATLAS.equals(material.atlasLocation()) && SKIN_TEXTURE_A.equals(material.texture())) {
                return spriteAltAtlasA;
            }
            return null;
        };

        Mesh mesh = sampleMesh(SKIN_MODEL_ID, SKIN_TEXTURE_A);
        PifuMeshCache cache = new PifuMeshCache(
                1L,
                Map.of(SKIN_MODEL_ID, mesh),
                PifuMeshModels::wrapPreservingContinuity,
                multiAtlasGetter);

        StubBakedModel baseA = new StubBakedModel(spriteBlockA, List.of());
        StubBakedModel baseB = new StubBakedModel(spriteBlockB, List.of());
        StubBakedModel baseAlt = new StubBakedModel(spriteAltAtlasA, List.of());

        PifuMeshModel wrappedA = assertInstanceOf(
                PifuMeshModel.class,
                cache.wrapLookup(SKIN_MODEL_ID, baseA, TextureAtlas.LOCATION_BLOCKS, Map.of(), multiAtlasGetter));

        Map<ResourceLocation, Material> materialOverrideB = Map.of(
                SKIN_TEXTURE_A, new Material(TextureAtlas.LOCATION_BLOCKS, SKIN_TEXTURE_B));
        PifuMeshModel wrappedB = assertInstanceOf(
                PifuMeshModel.class,
                cache.wrapLookup(SKIN_MODEL_ID, baseB, TextureAtlas.LOCATION_BLOCKS, materialOverrideB, multiAtlasGetter));

        PifuMeshModel wrappedAltAtlas = assertInstanceOf(
                PifuMeshModel.class,
                cache.wrapLookup(SKIN_MODEL_ID, baseAlt, ALT_ATLAS, Map.of(), multiAtlasGetter));

        assertEquals(3L, cache.geometryBuildCount());
        assertEquals(3, cache.geometryCacheSize());
        assertNotSame(wrappedA.bakedGeometry(), wrappedB.bakedGeometry());
        assertNotSame(wrappedA.bakedGeometry(), wrappedAltAtlas.bakedGeometry());
        assertNotSame(wrappedB.bakedGeometry(), wrappedAltAtlas.bakedGeometry());

        BakedQuad quadA = wrappedA.bakedGeometry().quads().get(0);
        BakedQuad quadB = wrappedB.bakedGeometry().quads().get(0);
        BakedQuad quadAlt = wrappedAltAtlas.bakedGeometry().quads().get(0);

        assertSame(spriteBlockA, quadA.getSprite());
        assertSame(spriteBlockB, quadB.getSprite());
        assertSame(spriteAltAtlasA, quadAlt.getSprite());

        float uA = Float.intBitsToFloat(quadA.getVertices()[4]);
        float uB = Float.intBitsToFloat(quadB.getVertices()[4]);
        float uAlt = Float.intBitsToFloat(quadAlt.getVertices()[4]);
        assertNotEquals(uA, uB, "Different materials must bake distinct sprite U coordinates");
        assertNotEquals(uA, uAlt, "Different atlases must bake distinct sprite U coordinates");
        assertNotEquals(uB, uAlt, "Material B and alternate atlas must remain isolated");
    }

    @Test
    void concurrentBakeAndRuntimeLookupShareSingleCompleteGeometryWithoutDeadlock() throws Exception {
        TestSprite sprite = createSprite(TextureAtlas.LOCATION_BLOCKS, HAT_TEXTURE, 64, 64, 0, 0);
        Mesh mesh = sampleMesh(HAT_MODEL_ID, HAT_TEXTURE);

        int workerCount = 12;
        ExecutorService pool = Executors.newFixedThreadPool(workerCount);
        try {
            for (int round = 0; round < 15; round++) {
                CountDownLatch firstLookupEntered = new CountDownLatch(1);
                CountDownLatch allowBakeFinish = new CountDownLatch(1);
                AtomicBoolean gateTriggered = new AtomicBoolean(false);
                AtomicInteger faceBakeCalls = new AtomicInteger();

                Function<Material, TextureAtlasSprite> coordinatedGetter = material -> {
                    if (gateTriggered.compareAndSet(false, true)) {
                        firstLookupEntered.countDown();
                        try {
                            assertTrue(allowBakeFinish.await(5, TimeUnit.SECONDS));
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            throw new RuntimeException(e);
                        }
                    }
                    faceBakeCalls.incrementAndGet();
                    return sprite;
                };

                PifuMeshCache cache = new PifuMeshCache(
                        round + 1L,
                        Map.of(HAT_MODEL_ID, mesh),
                        PifuMeshModels::wrapPreservingContinuity,
                        coordinatedGetter);

                CyclicBarrier startBarrier = new CyclicBarrier(workerCount + 1);
                List<Future<BakedModel>> futures = new ArrayList<>(workerCount);
                for (int w = 0; w < workerCount; w++) {
                    final int index = w;
                    futures.add(pool.submit(() -> {
                        StubBakedModel base = new StubBakedModel(sprite, List.of());
                        startBarrier.await(5, TimeUnit.SECONDS);
                        if (index % 2 == 0) {
                            // Bake entry passes a brand-new lambda per call, mirroring ModelBakery
                            Function<Material, TextureAtlasSprite> perBakeLambda = coordinatedGetter::apply;
                            ResourceLocation bakeId = (index % 4 == 0)
                                    ? HAT_MODEL_ID
                                    : ResourceLocation.fromNamespaceAndPath("hats", "item/pifu_angel_duck_in_hand");
                            return cache.wrapAfterBake(base, bakeId, perBakeLambda);
                        } else {
                            // Runtime lookup entry uses bare/canonical/in_hand aliases concurrently
                            ResourceLocation lookupId = (index % 3 == 0) ? HAT_BARE_LOOKUP_ID : HAT_MODEL_ID;
                            return cache.wrapLookup(lookupId, base);
                        }
                    }));
                }

                startBarrier.await(5, TimeUnit.SECONDS);
                assertTrue(firstLookupEntered.await(5, TimeUnit.SECONDS));
                allowBakeFinish.countDown();

                PifuBakedGeometry sharedGeometry = null;
                for (Future<BakedModel> future : futures) {
                    BakedModel result = future.get(5, TimeUnit.SECONDS);
                    PifuMeshModel meshModel = assertInstanceOf(PifuMeshModel.class, result);
                    assertEquals(6, meshModel.quadCount());
                    if (sharedGeometry == null) {
                        sharedGeometry = meshModel.bakedGeometry();
                    } else {
                        assertSame(sharedGeometry, meshModel.bakedGeometry(),
                                "Bake entry and runtime entry must share the single published PifuBakedGeometry");
                    }
                }

                assertEquals(1L, cache.geometryBuildCount());
                assertEquals(1, cache.geometryCacheSize());
                assertEquals(6, faceBakeCalls.get(), "Only one single-flight build of 6 faces may run");
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void missingTextureOnFirstAttemptRetriesAndSucceedsWithoutRetainingBakedModelInstances() {
        TestSprite recoveredSprite = createSprite(TextureAtlas.LOCATION_BLOCKS, SKIN_TEXTURE_A, 64, 64, 0, 0);
        AtomicInteger mode = new AtomicInteger(0); // 0 = null sprite, 1 = runtime exception, 2 = ready

        Function<Material, TextureAtlasSprite> dynamicGetter = material -> switch (mode.get()) {
            case 0 -> null;
            case 1 -> throw new IllegalStateException("Atlas not uploaded yet");
            default -> recoveredSprite;
        };

        Mesh mesh = sampleMesh(SKIN_MODEL_ID, SKIN_TEXTURE_A);
        PifuMeshCache cache = new PifuMeshCache(
                1L,
                Map.of(SKIN_MODEL_ID, mesh),
                PifuMeshModels::wrapPreservingContinuity,
                dynamicGetter);

        // Attempt 1 & 2: null sprite and exception on ephemeral base models (held only via WeakReference)
        WeakReference<BakedModel> failedModelRef1 = failLookupWithEphemeralModel(cache, SKIN_MODEL_ID);
        mode.set(1);
        WeakReference<BakedModel> failedModelRef2 = failBakeAndLookupWithEphemeralModel(cache, SKIN_MODEL_ID, dynamicGetter);

        assertEquals(0, cache.geometryCacheSize(), "Unready textures must not freeze empty geometry in cache");
        assertEquals(0, cache.lookupCacheSize(), "Failed lookup must not cache broken wrapper");
        assertEquals(3L, cache.failureCount());
        assertEquals(1, cache.failedVariantCount(), "Same resolved variant ID must record warning key only once");
        Set<ResourceLocation> failedKeys = cache.failedVariantIdsView();
        assertEquals(Set.of(SKIN_MODEL_ID), failedKeys);
        for (Object key : failedKeys) {
            assertInstanceOf(ResourceLocation.class, key);
        }

        // Verify cache retains zero strong references to failed BakedModel instances
        for (int attempt = 0; attempt < 5 && (failedModelRef1.get() != null || failedModelRef2.get() != null); attempt++) {
            System.gc();
            try {
                Thread.sleep(20L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        assertNull(failedModelRef1.get(), "Failed record must not retain ephemeral BakedModel #1");
        assertNull(failedModelRef2.get(), "Failed record must not retain ephemeral BakedModel #2");

        // Attempt 3: texture is restored -> retry succeeds cleanly
        mode.set(2);
        StubBakedModel readyBase = new StubBakedModel(recoveredSprite, List.of());
        BakedModel wrapped = cache.wrapLookup(SKIN_MODEL_ID, readyBase);
        PifuMeshModel meshModel = assertInstanceOf(PifuMeshModel.class, wrapped);
        assertEquals(6, meshModel.quadCount());
        assertEquals(0, meshModel.skippedFaceCount());
        assertEquals(1L, cache.geometryBuildCount());
        assertEquals(1, cache.geometryCacheSize());
        assertEquals(1, cache.lookupCacheSize());
    }

    @Test
    void lateCallbackFromOlderCycleAfterReloadDoesNotPolluteNewActiveCacheAndFailedReloadKeepsOldCycle()
            throws Exception {
        TestSprite oldSprite = createSprite(TextureAtlas.LOCATION_BLOCKS, SKIN_TEXTURE_A, 64, 64, 0, 0);
        TestSprite newSprite = createSprite(TextureAtlas.LOCATION_BLOCKS, SKIN_TEXTURE_A, 64, 64, 16, 16);
        Mesh mesh = sampleMesh(SKIN_MODEL_ID, SKIN_TEXTURE_A);

        // Cycle 1 becomes active
        PifuMeshCache cycle1 = PifuMeshModels.beginReloadCycle(Map.of(SKIN_MODEL_ID, mesh));
        PifuMeshModels.commitPendingReload();
        assertSame(cycle1, PifuMeshModels.activeCache());

        CountDownLatch oldBakeEntered = new CountDownLatch(1);
        CountDownLatch allowOldBakeFinish = new CountDownLatch(1);
        Function<Material, TextureAtlasSprite> delayedOldGetter = material -> {
            oldBakeEntered.countDown();
            try {
                assertTrue(allowOldBakeFinish.await(5, TimeUnit.SECONDS));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new RuntimeException(e);
            }
            return oldSprite;
        };

        // Simulate an in-flight callback captured on cycle1 that pauses mid-bake while reload switches to cycle2
        ExecutorService single = Executors.newSingleThreadExecutor();
        try {
            Future<BakedModel> inFlightOldCallback = single.submit(() ->
                    cycle1.wrapAfterBake(new StubBakedModel(oldSprite, List.of()), SKIN_MODEL_ID, delayedOldGetter));
            assertTrue(oldBakeEntered.await(5, TimeUnit.SECONDS));

            // Reload prepares and commits cycle 2 with newSprite
            PifuMeshCache cycle2 = PifuMeshModels.beginReloadCycle(Map.of(SKIN_MODEL_ID, mesh));
            cycle2.bindSpriteGetter(material -> newSprite);
            PifuMeshModels.commitPendingReload();
            assertSame(cycle2, PifuMeshModels.activeCache());
            assertTrue(cycle1.isRetired());

            // Now let the in-flight old callback finish, and invoke another late callback bound to cycle1
            allowOldBakeFinish.countDown();
            inFlightOldCallback.get(5, TimeUnit.SECONDS);
            cycle1.wrapAfterBake(new StubBakedModel(oldSprite, List.of()), SKIN_MODEL_ID, material -> oldSprite);
            cycle1.wrapLookup(SKIN_MODEL_ID, new StubBakedModel(oldSprite, List.of()),
                    TextureAtlas.LOCATION_BLOCKS, Map.of(), material -> oldSprite);

            // Cycle 1 stays completely empty after retirement, and cycle 2 contains zero stale quads/sprites
            assertEquals(0, cycle1.geometryCacheSize());
            assertEquals(0, cycle1.lookupCacheSize());
            assertEquals(0, cycle2.geometryCacheSize(), "Old callbacks must never populate the new active cycle");
            assertEquals(0, cycle2.lookupCacheSize());

            StubBakedModel cycle2Base = new StubBakedModel(newSprite, List.of());
            PifuMeshModel activeWrapped = assertInstanceOf(
                    PifuMeshModel.class, PifuMeshModels.wrapLookup(SKIN_MODEL_ID, cycle2Base));
            for (BakedQuad quad : activeWrapped.bakedGeometry().quads()) {
                assertSame(newSprite, quad.getSprite(), "Active cycle quads must reference only newSprite");
                assertNotSame(oldSprite, quad.getSprite());
            }

            // Failed reload prepare + abort must preserve cycle2 as the active working cache
            PifuMeshCache abortedCycle3 = PifuMeshModels.beginReloadCycle(Map.of());
            assertSame(cycle2, PifuMeshModels.activeCache(), "Uncommitted reload must not replace active cycle early");
            PifuMeshModels.abortPendingReload();
            assertTrue(abortedCycle3.isRetired());
            assertSame(cycle2, PifuMeshModels.activeCache());
            assertSame(activeWrapped, PifuMeshModels.wrapLookup(SKIN_MODEL_ID, cycle2Base));
        } finally {
            single.shutdownNow();
        }
    }

    @Test
    void preservesContinuityOuterWrapperSkipsDuplicateWrappingAndClearsLifecycleReferences() {
        TestSprite sprite = createSprite(TextureAtlas.LOCATION_BLOCKS, HAT_TEXTURE, 64, 64, 0, 0);
        Mesh mesh = sampleMesh(HAT_MODEL_ID, HAT_TEXTURE);

        PifuMeshCache cycle = PifuMeshModels.beginReloadCycle(Map.of(HAT_MODEL_ID, mesh));
        cycle.bindSpriteGetter(material -> sprite);
        PifuMeshModels.commitPendingReload();

        StubBakedModel rawBase = new StubBakedModel(sprite, List.of());
        EmissiveBakedModel continuityInput = new EmissiveBakedModel(rawBase);

        BakedModel wrapped = PifuMeshModels.wrapLookup(HAT_BARE_LOOKUP_ID, continuityInput);
        EmissiveBakedModel outerEmissive = assertInstanceOf(EmissiveBakedModel.class, wrapped);
        PifuMeshModel innerMesh = assertInstanceOf(PifuMeshModel.class, outerEmissive.getWrappedModel());
        assertSame(rawBase, innerMesh.baseModel());

        // Already-wrapped models (both bare PifuMeshModel and EmissiveBakedModel(PifuMeshModel)) skip re-wrapping
        assertNull(PifuMeshModels.wrapLookup(HAT_BARE_LOOKUP_ID, innerMesh));
        assertNull(PifuMeshModels.wrapLookup(HAT_BARE_LOOKUP_ID, outerEmissive));
        assertSame(outerEmissive, cycle.wrapAfterBake(outerEmissive, HAT_MODEL_ID, material -> sprite));

        // World disconnect clears session wrapper references while keeping shared geometry
        assertEquals(1, cycle.lookupCacheSize());
        assertEquals(1, cycle.geometryCacheSize());
        PifuMeshModels.clearSessionCaches();
        assertEquals(0, cycle.lookupCacheSize());
        assertEquals(1, cycle.geometryCacheSize());

        // Client shutdown retires active cycle and releases all remaining references
        PifuMeshModels.shutdown();
        assertTrue(cycle.isRetired());
        assertEquals(0, cycle.geometryCacheSize());
        assertEquals(0, PifuMeshModels.activeCache().meshCount());
    }

    private static WeakReference<BakedModel> failLookupWithEphemeralModel(
            PifuMeshCache cache, ResourceLocation id) {
        StubBakedModel ephemeral = new StubBakedModel(null, List.of());
        assertNull(cache.wrapLookup(id, ephemeral));
        return new WeakReference<>(ephemeral);
    }

    private static WeakReference<BakedModel> failBakeAndLookupWithEphemeralModel(
            PifuMeshCache cache,
            ResourceLocation id,
            Function<Material, TextureAtlasSprite> failingGetter) {
        StubBakedModel ephemeral = new StubBakedModel(null, List.of());
        assertSame(ephemeral, cache.wrapAfterBake(ephemeral, id, failingGetter));
        assertNull(cache.wrapLookup(id, ephemeral));
        return new WeakReference<>(ephemeral);
    }

    private TestSprite createSprite(
            ResourceLocation atlasLocation,
            ResourceLocation spriteName,
            int atlasWidth,
            int atlasHeight,
            int x,
            int y) {
        SpriteContents contents = new SpriteContents(
                spriteName,
                new FrameSize(16, 16),
                new NativeImage(16, 16, false),
                ResourceMetadata.EMPTY);
        TestSprite sprite = new TestSprite(atlasLocation, contents, atlasWidth, atlasHeight, x, y);
        allocatedSprites.add(sprite);
        return sprite;
    }

    private static Mesh sampleMesh(ResourceLocation modelId, ResourceLocation textureId) {
        Map<Direction, Face> faces = new EnumMap<>(Direction.class);
        for (Direction direction : Direction.values()) {
            faces.put(direction, new Face(0.0F, 0.0F, 8.0F, 8.0F, 0, textureId));
        }
        Element element = new Element(
                new float[]{2.0F, 3.0F, 4.0F},
                new float[]{10.0F, 11.0F, 12.0F},
                new float[]{15.0F, -27.5F, 33.0F},
                new float[]{8.0F, 8.0F, 8.0F},
                new LinkedHashMap<>(faces));
        return new Mesh(modelId, Map.of("0", textureId), List.of(element));
    }

    private static final class TestSprite extends TextureAtlasSprite {
        TestSprite(
                ResourceLocation atlasLocation,
                SpriteContents contents,
                int originX,
                int originY,
                int x,
                int y) {
            super(atlasLocation, contents, originX, originY, x, y);
        }

        void closeContents() {
            contents().close();
        }
    }

    private static final class StubBakedModel implements BakedModel {
        private final TextureAtlasSprite particle;
        private final List<BakedQuad> quads;
        private final ItemTransforms transforms;
        private final ItemOverrides overrides;
        private final boolean ambientOcclusion;
        private final boolean gui3d;
        private final boolean blockLight;
        private final boolean customRenderer;

        StubBakedModel(TextureAtlasSprite particle, List<BakedQuad> quads) {
            this(particle, quads, ItemTransforms.NO_TRANSFORMS, ItemOverrides.EMPTY, true, false, true, false);
        }

        StubBakedModel(
                TextureAtlasSprite particle,
                List<BakedQuad> quads,
                ItemTransforms transforms,
                ItemOverrides overrides,
                boolean ambientOcclusion,
                boolean gui3d,
                boolean blockLight,
                boolean customRenderer) {
            this.particle = particle;
            this.quads = quads;
            this.transforms = transforms;
            this.overrides = overrides;
            this.ambientOcclusion = ambientOcclusion;
            this.gui3d = gui3d;
            this.blockLight = blockLight;
            this.customRenderer = customRenderer;
        }

        @Override
        public List<BakedQuad> getQuads(BlockState state, Direction direction, RandomSource random) {
            return direction == null ? quads : List.of();
        }

        @Override
        public boolean useAmbientOcclusion() {
            return ambientOcclusion;
        }

        @Override
        public boolean isGui3d() {
            return gui3d;
        }

        @Override
        public boolean usesBlockLight() {
            return blockLight;
        }

        @Override
        public boolean isCustomRenderer() {
            return customRenderer;
        }

        @Override
        public TextureAtlasSprite getParticleIcon() {
            return particle;
        }

        @Override
        public ItemTransforms getTransforms() {
            return transforms;
        }

        @Override
        public ItemOverrides getOverrides() {
            return overrides;
        }
    }
}
