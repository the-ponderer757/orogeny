package com.github.xandergos.terraindiffusionmc.pipeline;

/**
 * Landslips under escarpments (Dec 9, colourful biomes plan section 5; the Quiraing and the Trotternish ridge on
 * Skye): where an escarpment already stands, a steep edge between high ground and a lower slope, the ground just below
 * it is a jumble of slipped blocks: grassy knolls and flat-topped blocks (the Table) with hollows between them, and a
 * few dark rock spires standing off the cliff (the Needle, the Old Man of Storr). Nothing is raised on flat ground or
 * away from an escarpment, so the landslip reads as part of the slope that is already there.
 *
 * <p>On Isle of Skye columns everywhere, on Highlands columns only in rare landslip zones. Each column is judged on its
 * own from the model's smooth ground within {@link #LOOK_M} uphill (inside every tile's margin), so tiles agree. Only
 * raises; channels keep their valleys (the river carver keeps the hydrology's levels). Heightmap only: no overhangs.
 */
public final class Landslips {

    /** How far uphill (m) a column looks for the escarpment above it. */
    static final float LOOK_M = 105f;
    /** Escarpment: a stretch of slope steeper than this (rise over run), at least {@link #MIN_SCARP_M} high. */
    static final float SCARP_SLOPE = 0.75f, MIN_SCARP_M = 25f;
    /** Highest the slipped blocks stand (m), as a share of the escarpment's height, capped. */
    static final float SLIP_SHARE = 0.35f, SLIP_MAX_M = 28f;
    /** Rare landslip zones in the Highlands: noise level (2-octave simplex at 6 km; higher = rarer). */
    static final float HIGHLAND_ZONE_LEVEL = 0.55f;
    /** Spires: one candidate per cell (m), its chance, radius (m) and height (m). */
    static final float SPIRE_CELL_M = 45f, SPIRE_CHANCE = 0.3f;

    private static final FastNoiseLite ZONE = noise(7901, 1f / 6000f, 2);
    private static final FastNoiseLite KNOLL = noise(7902, 1f / 55f, 2);
    private static final FastNoiseLite KNOLL_WARP = noise(7903, 1f / 140f, 1);

    private Landslips() {
    }

    private static FastNoiseLite noise(int seed, float freq, int octaves) {
        FastNoiseLite n = new FastNoiseLite(seed);
        n.SetNoiseType(FastNoiseLite.NoiseType.OpenSimplex2);
        n.SetFrequency(freq);
        if (octaves > 1) {
            n.SetFractalType(FastNoiseLite.FractalType.FBm);
            n.SetFractalOctaves(octaves);
        }
        return n;
    }

    private static boolean host(short b, float wx, float wz) {
        if (b == RegionalBiomes.ISLE_OF_SKYE) return true;
        return b == RegionalBiomes.HIGHLANDS && ZONE.GetNoise(wx, wz) > HIGHLAND_ZONE_LEVEL;
    }

    /**
     * How much of a landslip (0..1) lies at world block (bi, bj), and the escarpment's height (m) in {@code out[0]}: 1
     * just below the foot of an escarpment, fading out {@link #LOOK_M} downhill; 0 on the escarpment itself, on its
     * top and where there is none.
     */
    static float weight(AridLandforms.Field f, float bi, float bj, float mpb, float[] out) {
        out[0] = 0f;
        float g = Math.max(1f, 30f / mpb);
        float gx = (f.ground(bi, bj + g) - f.ground(bi, bj - g)) / (2f * g * mpb);
        float gz = (f.ground(bi + g, bj) - f.ground(bi - g, bj)) / (2f * g * mpb);
        float s = (float) Math.sqrt(gx * gx + gz * gz);
        // The slipped ground lies below the cliff, on gentler slope; the cliff itself keeps its face.
        if (s < 0.03f || s > 0.6f) return 0f;
        float ux = gx / s, uz = gz / s;   // uphill, per block
        float e0 = f.ground(bi, bj);
        float step = 15f / mpb;
        int n = Math.max(2, (int) (LOOK_M / 15f));
        float prev = e0, foot = -1f, top = e0;
        for (int k = 1; k <= n; k++) {
            float e = f.ground(bi + uz * step * k, bj + ux * step * k);
            float rise = (e - prev) / 15f;
            if (foot < 0f && rise > SCARP_SLOPE) foot = (k - 1) * 15f;
            if (foot >= 0f) {
                if (rise < 0.25f) break;   // the top of the escarpment
                top = e;
            }
            prev = e;
        }
        if (foot < 0f) return 0f;
        float h = top - f.ground(bi + uz * foot / mpb, bj + ux * foot / mpb);
        out[0] = h;
        return smoothstep(MIN_SCARP_M, 2f * MIN_SCARP_M, h) * (1f - smoothstep(0.55f * LOOK_M, LOOK_M, foot));
    }

    /**
     * Raises the slipped blocks and spires on a tile's ground (block resolution; world block (i1 + r, j1 + c) at r * W + c).
     *
     * @param riverDist native pixels to the nearest channel per column, or null
     */
    public static void apply(float[] elev, short[] biomes, float[] riverDist, AridLandforms.Field field, int i1, int j1,
                             int H, int W, int scale) {
        float mpb = WorldPipelineModelConfig.nativeResolution() / scale;
        boolean any = false;
        for (short b : biomes) if (b == RegionalBiomes.ISLE_OF_SKYE || b == RegionalBiomes.HIGHLANDS) { any = true; break; }
        if (!any) return;
        float[] h = new float[1];
        for (int r = 0; r < H; r++) {
            for (int c = 0; c < W; c++) {
                int k = r * W + c;
                float wx = (j1 + c) * mpb, wz = (i1 + r) * mpb;
                if (!host(biomes[k], wx, wz) || elev[k] < 2f) continue;
                float w = weight(field, i1 + r + 0.5f, j1 + c + 0.5f, mpb, h);
                if (riverDist != null) w *= AridLandforms.awayFromChannel(riverDist[k], 1f, 3f);
                if (w <= 0f) continue;
                // Knolls and flat-topped blocks: a warped noise clipped flat at the top, hollows left as they are.
                float wq = 40f * KNOLL_WARP.GetNoise(wx, wz);
                float n = KNOLL.GetNoise(wx + wq, wz - wq);
                float bump = smoothstep(-0.05f, 0.25f, n);
                float amp = Math.min(SLIP_MAX_M, SLIP_SHARE * h[0]);
                elev[k] += w * amp * bump;
            }
        }
        spires(elev, biomes, riverDist, field, i1, j1, H, W, mpb);
    }

    /** Dark pinnacles standing in the slipped ground (the Old Man of Storr, the Needle). */
    private static void spires(float[] elev, short[] biomes, float[] riverDist, AridLandforms.Field field, int i1, int j1,
                               int H, int W, float mpb) {
        int cell = Math.max(1, Math.round(SPIRE_CELL_M / mpb));
        float maxR = 9f / mpb + 1f;
        int m = (int) Math.ceil(maxR);
        float[] hh = new float[1];
        for (int gi = Math.floorDiv(i1 - m, cell); gi <= Math.floorDiv(i1 + H + m, cell); gi++) {
            for (int gj = Math.floorDiv(j1 - m, cell); gj <= Math.floorDiv(j1 + W + m, cell); gj++) {
                long hs = AridLandforms.hash(gi, gj, 0x5713EL);
                if (AridLandforms.unit(hs, 1) > SPIRE_CHANCE) continue;
                float cz = (gi + 0.2f + 0.6f * AridLandforms.unit(hs, 2)) * cell, cx = (gj + 0.2f + 0.6f * AridLandforms.unit(hs, 3)) * cell;
                if (weight(field, cz, cx, mpb, hh) < 0.6f) continue;
                float radius = (4f + 4f * AridLandforms.unit(hs, 4)) / mpb + 0.35f;
                float height = 20f + 30f * AridLandforms.unit(hs, 5);
                for (int r = Math.max(0, (int) Math.floor(cz - radius) - i1); r <= Math.min(H - 1, (int) Math.ceil(cz + radius) - i1); r++) {
                    for (int c = Math.max(0, (int) Math.floor(cx - radius) - j1); c <= Math.min(W - 1, (int) Math.ceil(cx + radius) - j1); c++) {
                        float dx = j1 + c + 0.5f - cx, dz = i1 + r + 0.5f - cz;
                        float d = (float) Math.sqrt(dx * dx + dz * dz);
                        if (d >= radius) continue;
                        int k = r * W + c;
                        if (!host(biomes[k], (j1 + c) * mpb, (i1 + r) * mpb)) continue;
                        if (riverDist != null && riverDist[k] < 1.5f) continue;
                        // Pointed: full height at the core, narrowing steadily to the foot.
                        float f = d / radius;
                        elev[k] += height * (1f - (float) Math.pow(f, 1.4));
                    }
                }
            }
        }
    }

    private static float smoothstep(float e0, float e1, float v) {
        float t = Math.max(0f, Math.min(1f, (v - e0) / (e1 - e0)));
        return t * t * (3f - 2f * t);
    }
}
