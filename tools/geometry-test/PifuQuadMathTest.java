import com.pifu.client.model.PifuQuadMath;

/**
 * Offline unit test for the self-built geometry math. Plain JDK, no Minecraft on the classpath, so it can
 * run inside the build gate (tools/Test-PifuQuadMath.ps1) -- this path has no other runtime coverage.
 *
 * Prints "PASS | ..." / "FAIL | ..." lines and exits non-zero when anything fails.
 */
public final class PifuQuadMathTest {

    private static int passed;
    private static int failed;

    private static void check(String name, boolean condition, String detail) {
        if (condition) {
            passed++;
            System.out.println("PASS | " + name);
        } else {
            failed++;
            System.out.println("FAIL | " + name + "  -- " + detail);
        }
    }

    private static boolean near(float[] a, float[] b, float tolerance) {
        return Math.abs(a[0] - b[0]) <= tolerance && Math.abs(a[1] - b[1]) <= tolerance
                && Math.abs(a[2] - b[2]) <= tolerance;
    }

    public static void main(String[] args) {
        float[] low = {-2.0F, 0.0F, 3.0F};
        float[] high = {5.0F, 7.0F, 11.0F};
        float[] none = {0.0F, 0.0F, 0.0F};
        String[] faceNames = {"north", "south", "west", "east", "up", "down"};

        // 1. with no rotation every face's winding normal points along that face's own direction
        boolean normalsOk = true;
        StringBuilder bad = new StringBuilder();
        for (int face = 0; face < 6; face++) {
            float[][] quad = PifuQuadMath.quad(face, low, high, none, none);
            float[] normal = PifuQuadMath.normal(quad);
            if (PifuQuadMath.dot(normal, PifuQuadMath.faceDirection(face)) < 0.999F) {
                normalsOk = false;
                bad.append(faceNames[face]).append(' ');
            }
        }
        check("unrotated: every face normal is outward", normalsOk, "inward faces: " + bad);

        // 2. the corners are exactly the box corners (no rotation, no scaling, no offset)
        float[][] north = PifuQuadMath.quad(PifuQuadMath.NORTH, low, high, none, none);
        check("unrotated: north face corners are the box corners",
                near(north[0], new float[]{-2.0F, 0.0F, 3.0F}, 1.0E-4F)
                        && near(north[2], new float[]{5.0F, 7.0F, 3.0F}, 1.0E-4F),
                "got " + java.util.Arrays.deepToString(north));

        // 3. single-axis convention matches vanilla/JOML (right-hand rule about +Y): (x,z) -> (z,-x)
        float[] spun = PifuQuadMath.rotate(new float[]{1.0F, 2.0F, 0.0F}, new float[]{0.0F, 90.0F, 0.0F}, none);
        check("single axis y=90 follows the right-hand rule about +Y", near(spun, new float[]{0.0F, 2.0F, -1.0F}, 1.0E-4F),
                "got " + java.util.Arrays.toString(spun));
        float[] tipped = PifuQuadMath.rotate(new float[]{0.0F, 1.0F, 0.0F}, new float[]{90.0F, 0.0F, 0.0F}, none);
        check("single axis x=90 follows the right-hand rule about +X", near(tipped, new float[]{0.0F, 0.0F, 1.0F}, 1.0E-4F),
                "got " + java.util.Arrays.toString(tipped));

        // 4. the winding fix: the quad normal must follow the ROTATED face direction, for every face and
        //    every rotation (this is the bug the test exists for -- comparing against the unrotated
        //    direction made rotated faces point inwards, e.g. 90/180 degrees or the blade's 3-axis shard)
        float[][] rotations = {
                {0.0F, 0.0F, 0.0F},
                {0.0F, 90.0F, 0.0F},
                {0.0F, 180.0F, 0.0F},
                {0.0F, -90.0F, 0.0F},
                {90.0F, 0.0F, 0.0F},
                {-22.5F, 0.0F, 0.0F},
                {45.0F, 45.0F, 0.0F},
                {-6.55442F, -66.86861F, 11.40425F},   // 魔刀千刃 那个多轴碎块的真实值
        };
        float[] origin = {-8.3F, 0.0F, 8.9F};
        boolean rotatedOk = true;
        StringBuilder rotatedBad = new StringBuilder();
        for (float[] rotation : rotations) {
            for (int face = 0; face < 6; face++) {
                float[][] quad = PifuQuadMath.quad(face, low, high, rotation, origin);
                float[] expected = PifuQuadMath.rotate(PifuQuadMath.faceDirection(face), rotation, none);
                float alignment = PifuQuadMath.dot(PifuQuadMath.normal(quad), PifuQuadMath.normalize(expected));
                if (alignment < 0.999F) {
                    rotatedOk = false;
                    rotatedBad.append(java.util.Arrays.toString(rotation)).append('/').append(faceNames[face])
                            .append("(dot=").append(String.format("%.3f", alignment)).append(") ");
                }
            }
        }
        check("rotated: winding normal follows the rotated face direction (all 6 faces x 8 rotations)",
                rotatedOk, rotatedBad.toString());

        // 5. rotation is an isometry: the multiset of distances from the origin is preserved
        //    (compare per corner index, sorted, because the winding fix may swap corners 1 and 3)
        float[] multiAxis = {-6.55442F, -66.86861F, 11.40425F};
        boolean isometryOk = true;
        for (int face = 0; face < 6; face++) {
            float[][] before = PifuQuadMath.corners(face, low, high);
            float[][] quad = PifuQuadMath.quad(face, low, high, multiAxis, origin);
            float[] beforeDistances = new float[4];
            float[] afterDistances = new float[4];
            for (int index = 0; index < 4; index++) {
                beforeDistances[index] = length(PifuQuadMath.sub(before[index], origin));
                afterDistances[index] = length(PifuQuadMath.sub(quad[index], origin));
            }
            java.util.Arrays.sort(beforeDistances);
            java.util.Arrays.sort(afterDistances);
            for (int index = 0; index < 4; index++) {
                if (Math.abs(beforeDistances[index] - afterDistances[index]) > 1.0E-3F) {
                    isometryOk = false;
                }
            }
        }
        check("multi-axis rotation preserves distances from the origin", isometryOk, "not isometric");

        // 6. UV corner tables: every face maps to all four rectangle corners exactly once
        boolean uvOk = true;
        for (int face = 0; face < 6; face++) {
            boolean[] seen = new boolean[4];
            for (int[] corner : PifuQuadMath.uvCorners(face)) {
                seen[corner[0] * 2 + corner[1]] = true;
            }
            for (boolean value : seen) {
                if (!value) {
                    uvOk = false;
                }
            }
        }
        check("every face's UV corners cover the rectangle exactly once", uvOk, "duplicate/missing UV corner");

        // 7. UV rotation semantics: 90/180/270 are permutations, 360 returns to the start
        boolean uvRotationOk = true;
        for (int face = 0; face < 6; face++) {
            for (int[] corner : PifuQuadMath.uvCorners(face)) {
                int[] back = PifuQuadMath.rotateUvCorner(PifuQuadMath.rotateUvCorner(corner, 180), 180);
                if (back[0] != corner[0] || back[1] != corner[1]) {
                    uvRotationOk = false;
                }
                int[] full = PifuQuadMath.rotateUvCorner(corner, 360);
                if (full[0] != corner[0] || full[1] != corner[1]) {
                    uvRotationOk = false;
                }
            }
        }
        check("UV rotation is reversible and 360 is the identity", uvRotationOk, "UV rotation mismatch");

        // 8. normal packing matches the layout the skin pack uses: x | y<<8 | z<<16, 7-bit signed each
        int packed = PifuQuadMath.packNormal(new float[]{0.0F, 0.0F, -1.0F});
        check("normal packing is x | y<<8 | z<<16", packed == (129 << 16), "got " + packed);
        int packedUp = PifuQuadMath.packNormal(new float[]{0.0F, 1.0F, 0.0F});
        check("normal packing of +Y", packedUp == (127 << 8), "got " + packedUp);

        System.out.println("=== result: " + passed + " passed, " + failed + " failed ===");
        if (failed > 0) {
            System.exit(1);
        }
    }

    private static float length(float[] vector) {
        return (float) Math.sqrt(PifuQuadMath.dot(vector, vector));
    }
}
