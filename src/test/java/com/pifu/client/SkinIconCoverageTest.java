package com.pifu.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Build-time gate verifying 100% coverage of offline-baked 64x64 2D flat icons for every
 * registrable pifu-mod skin (hats, backs, and weapons), plus key on-demand asset invariants.
 */
class SkinIconCoverageTest {

    private static final Set<String> HAT_BLACKLIST =
            Set.of("hatparent", "hatparent2", "simplehats_icon", "haticon", "skin_stub");
    private static final Set<String> EXCLUDED_WEAPONS = Set.of("grenade/efikt_lei");

    private static Path resolveResourcesRoot() {
        var url = SkinIconCoverageTest.class.getClassLoader().getResource("assets/hats/models/item/skin_stub.json");
        assertTrue(url != null, "Missing assets/hats/models/item/skin_stub.json on test classpath");
        try {
            // <root>/assets/hats/models/item/skin_stub.json -> walk up 5 levels to <root>
            Path stub = Path.of(url.toURI());
            return stub.getParent().getParent().getParent().getParent().getParent();
        } catch (Exception e) {
            throw new AssertionError("Failed resolving staged resources root from " + url, e);
        }
    }

    @Test
    void everyRegistrableSkinShipsValid64x64FlatIcon() throws IOException {
        Path resources = resolveResourcesRoot();
        Path iconRoot = resources.resolve("assets/pifu/textures/gui/skin_icons");
        List<String> problems = new ArrayList<>();
        int checked = 0;

        // 1. Hats (assets/hats/skin_models/*.json)
        Path hatModels = resources.resolve("assets/hats/skin_models");
        assertTrue(Files.isDirectory(hatModels), "Missing assets/hats/skin_models directory");
        try (Stream<Path> stream = Files.list(hatModels)) {
            for (Path file : stream.filter(p -> p.toString().endsWith(".json")).sorted().toList()) {
                String id = stripJson(file);
                if (HAT_BLACKLIST.contains(id)) {
                    continue;
                }
                checked++;
                verifyPng64(iconRoot.resolve("hat").resolve(id + ".png"), "hat/" + id, problems);
            }
        }

        // 2. Backs (assets/hats/models/item/skins/back/*.json)
        Path backModels = resources.resolve("assets/hats/models/item/skins/back");
        assertTrue(Files.isDirectory(backModels), "Missing assets/hats/models/item/skins/back directory");
        try (Stream<Path> stream = Files.list(backModels)) {
            for (Path file : stream.filter(p -> p.toString().endsWith(".json")).sorted().toList()) {
                String id = stripJson(file);
                checked++;
                verifyPng64(iconRoot.resolve("back").resolve(id + ".png"), "back/" + id, problems);
            }
        }

        // 3. Weapons (assets/starrailexpress/models/item/skins/{knife,revolver,bat,grenade}/*.json)
        for (String type : List.of("knife", "revolver", "bat", "grenade")) {
            Path dir = resources.resolve("assets/starrailexpress/models/item/skins/" + type);
            if (!Files.isDirectory(dir)) {
                continue;
            }
            try (Stream<Path> stream = Files.list(dir)) {
                for (Path file : stream.filter(p -> p.toString().endsWith(".json")).sorted().toList()) {
                    String id = stripJson(file);
                    if (id.endsWith("_in_hand")) {
                        continue;
                    }
                    if (!id.startsWith("efikt_") && !id.startsWith("pifu_")) {
                        continue;
                    }
                    String entry = type + "/" + id;
                    if (EXCLUDED_WEAPONS.contains(entry)) {
                        continue;
                    }
                    checked++;
                    verifyPng64(iconRoot.resolve(type).resolve(id + ".png"), entry, problems);
                }
            }
        }

        assertTrue(checked >= 655, "Expected at least 655 skins checked, got " + checked);
        assertTrue(
                problems.isEmpty(),
                "Skin 2D icon coverage failures (" + problems.size() + "): "
                        + String.join("; ", problems.subList(0, Math.min(10, problems.size()))));
    }

    @Test
    void atlasFilterAndRetainedTaczAssetsRemainIntact() throws IOException {
        Path resources = resolveResourcesRoot();
        Path atlas = resources.resolve("assets/minecraft/atlases/blocks.json");
        assertTrue(Files.isRegularFile(atlas), "Missing blocks.json atlas filter");
        String atlasText = Files.readString(atlas);
        assertTrue(atlasText.contains("\"type\": \"filter\""), "blocks.json must filter skin sprites out of main atlas");

        Path taczDir = resources.resolve("assets/pifu/tacz");
        assertTrue(Files.isDirectory(taczDir), "assets/pifu/tacz must be retained");
        long taczFiles;
        try (Stream<Path> walk = Files.walk(taczDir)) {
            taczFiles = walk.filter(Files::isRegularFile).count();
        }
        assertEquals(19L, taczFiles, "All 19 assets/pifu/tacz files must be retained untouched");
    }

    private static String stripJson(Path file) {
        String name = file.getFileName().toString();
        return name.substring(0, name.length() - ".json".length());
    }

    private static void verifyPng64(Path path, String entry, List<String> problems) throws IOException {
        if (!Files.isRegularFile(path)) {
            problems.add("missing " + entry);
            return;
        }
        byte[] bytes = Files.readAllBytes(path);
        if (bytes.length < 24
                || bytes[0] != (byte) 0x89
                || bytes[1] != (byte) 0x50
                || bytes[2] != (byte) 0x4E
                || bytes[3] != (byte) 0x47
                || bytes[12] != 'I'
                || bytes[13] != 'H'
                || bytes[14] != 'D'
                || bytes[15] != 'R') {
            problems.add("invalid PNG header for " + entry);
            return;
        }
        ByteBuffer bb = ByteBuffer.wrap(bytes, 16, 8);
        int width = bb.getInt();
        int height = bb.getInt();
        if (width != 64 || height != 64) {
            problems.add(entry + " has dimensions " + width + "x" + height + " (expected 64x64)");
        }
    }
}
