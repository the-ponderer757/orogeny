package com.github.xandergos.terraindiffusionmc.pipeline;

/**
 * Travertine terraces (Dec 9, colourful biomes plan section 4; Pamukkale): rare spots inside geothermal basins,
 * Yellowstone and karst where the ground is stepped into flat benches one block high. Each bench becomes a shallow pool
 * held in by the bench's downhill rim (world/ColorfulSurfaces fills them with water), all in white calcite
 * ({@link RegionalBiomes#TRAVERTINE_TERRACES}).
 *
 * <p>One candidate spot per {@link #CELL_M}-metre cell (hash of the cell and seed), a ragged disc 40-110 m across; only
 * columns already in a host biome and away from rivers are stepped. The step is a pointwise remap of each column's
 * height (rounded down to a whole block), so neighbouring tiles agree; it only ever lowers, by less than one block.
 */
public final class Travertine {

    /** Cell size (m) and the chance that a cell holds a terrace spot. */
    static final float CELL_M = 500f;
    static final float CHANCE = 0.5f;
    static final float MIN_R_M = 20f, ADD_R_M = 35f;

    private static final FastNoiseLite EDGE = noise(7801, 1f / 25f);

    private Travertine() {
    }

    private static FastNoiseLite noise(int seed, float freq) {
        FastNoiseLite n = new FastNoiseLite(seed);
        n.SetNoiseType(FastNoiseLite.NoiseType.OpenSimplex2);
        n.SetFrequency(freq);
        n.SetFractalType(FastNoiseLite.FractalType.FBm);
        n.SetFractalOctaves(2);
        return n;
    }

    static boolean host(short b) {
        return b == RegionalBiomes.GEOTHERMAL || b == RegionalBiomes.YELLOWSTONE || b == RegionalBiomes.KARST;
    }

    /**
     * Steps the travertine spots' ground and sets their biome, on a tile's final ground (metres, block resolution).
     *
     * @param riverDist native pixels to the nearest channel per column, or null
     */
    public static void apply(float[] elev, short[] biomes, float[] riverDist, long seed, int i1, int j1, int H, int W,
                             int scale) {
        float mpb = WorldPipelineModelConfig.nativeResolution() / scale;
        boolean any = false;
        for (short b : biomes) if (host(b)) { any = true; break; }
        if (!any) return;
        float maxR = (MIN_R_M + ADD_R_M) * 1.3f / mpb + 1f;
        int cellB = Math.max(1, Math.round(CELL_M / mpb));
        for (int gi = Math.floorDiv((int) (i1 - maxR), cellB); gi <= Math.floorDiv((int) (i1 + H + maxR), cellB); gi++) {
            for (int gj = Math.floorDiv((int) (j1 - maxR), cellB); gj <= Math.floorDiv((int) (j1 + W + maxR), cellB); gj++) {
                long h = AridLandforms.hash(gi, gj, 0x7AE57L ^ seed);
                if (AridLandforms.unit(h, 1) >= CHANCE) continue;
                float cz = (gi + 0.15f + 0.7f * AridLandforms.unit(h, 2)) * cellB;
                float cx = (gj + 0.15f + 0.7f * AridLandforms.unit(h, 3)) * cellB;
                float rB = (MIN_R_M + ADD_R_M * AridLandforms.unit(h, 4)) / mpb;
                int r0 = Math.max(0, (int) Math.floor(cz - 1.3f * rB) - i1), r1 = Math.min(H - 1, (int) Math.ceil(cz + 1.3f * rB) - i1);
                int c0 = Math.max(0, (int) Math.floor(cx - 1.3f * rB) - j1), c1 = Math.min(W - 1, (int) Math.ceil(cx + 1.3f * rB) - j1);
                for (int r = r0; r <= r1; r++) {
                    for (int c = c0; c <= c1; c++) {
                        int k = r * W + c;
                        if (!host(biomes[k]) || elev[k] < 2f) continue;
                        if (riverDist != null && riverDist[k] < 2f) continue;
                        float dz = i1 + r + 0.5f - cz, dx = j1 + c + 0.5f - cx;
                        float d = (float) Math.sqrt(dx * dx + dz * dz) / rB;
                        float wx = (j1 + c) * mpb, wz = (i1 + r) * mpb;
                        if (d + 0.25f * EDGE.GetNoise(wx, wz) >= 1f) continue;
                        // Whole blocks: every column of a bench then stands at the same block height.
                        elev[k] = (float) Math.floor(elev[k] / mpb) * mpb;
                        biomes[k] = RegionalBiomes.TRAVERTINE_TERRACES;
                    }
                }
            }
        }
    }
}
