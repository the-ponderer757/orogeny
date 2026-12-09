package com.github.xandergos.terraindiffusionmc.world;

import com.github.xandergos.terraindiffusionmc.config.TerrainDiffusionConfig;
import com.github.xandergos.terraindiffusionmc.pipeline.FastNoiseLite;
import com.github.xandergos.terraindiffusionmc.pipeline.LocalTerrainProvider;
import com.github.xandergos.terraindiffusionmc.pipeline.LocalTerrainProvider.HeightmapData;
import com.github.xandergos.terraindiffusionmc.pipeline.RegionalBiomes;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Heightmap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Block work for the colourful biomes (Dec 9, claude/colorful-biomes-plan.md), in the terrain pass right after
 * Yellowstone:
 * <ul>
 *   <li><b>Rainbow mountains</b> (Vinicunca, Zhangye Danxia): the plain terracotta the surface rule lays 50 blocks deep
 *   is banded in pink, lime, green, cyan, yellow, white, red, orange and brown. The bands follow height, gently warped
 *   and tilted by noise so they wave across the slopes; neighbouring bands sometimes share a colour, so their thickness
 *   varies from 2 to about 8 blocks. Every block's colour depends only on its own position, so chunks agree.</li>
 *   <li><b>Travertine terraces</b> (Pamukkale): in the travertine biome, the top block of every column with no lower
 *   neighbour (the inside of a bench) becomes water over calcite; the columns at the bench's downhill edge stay calcite
 *   and hold the water in, so each bench is a shallow pool spilling to the next.</li>
 * </ul>
 */
public final class ColorfulSurfaces {
    private static final Logger LOG = LoggerFactory.getLogger(ColorfulSurfaces.class);

    /** How deep the bands reach (the surface rule's terracotta is 50 deep). */
    private static final int BAND_DEPTH = 52;
    /** Thickness (blocks) of one band before merging. */
    private static final int BAND = 2;

    private static final FastNoiseLite WARP = noise(78101, 1f / 90f, 2);
    private static final FastNoiseLite TILT = noise(78102, 1f / 700f, 1);

    private static volatile BlockState[] palette;

    private ColorfulSurfaces() {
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

    /** Vinicunca's and Zhangye's colours, weighted: reds and pinks most, then whites, yellows, greens and teal. */
    private static BlockState[] palette() {
        BlockState[] p = palette;
        if (p == null) {
            var d = Blocks.DYED_TERRACOTTA;
            p = new BlockState[]{
                    d.red().defaultBlockState(), d.red().defaultBlockState(), d.pink().defaultBlockState(),
                    d.pink().defaultBlockState(), Blocks.TERRACOTTA.defaultBlockState(), d.brown().defaultBlockState(),
                    d.white().defaultBlockState(), d.yellow().defaultBlockState(), d.yellow().defaultBlockState(),
                    d.orange().defaultBlockState(), d.lime().defaultBlockState(), d.green().defaultBlockState(),
                    d.cyan().defaultBlockState(), d.lightGray().defaultBlockState(), d.magenta().defaultBlockState(),
                    d.red().defaultBlockState()};
            palette = p;
        }
        return p;
    }

    public static void place(ChunkAccess chunk) {
        try {
            placeUnchecked(chunk);
        } catch (Throwable t) {
            LOG.error("Orogeny: colourful surfaces failed for chunk {}", chunk.getPos(), t);
        }
    }

    private static void placeUnchecked(ChunkAccess chunk) {
        ChunkPos cp = chunk.getPos();
        int x0 = cp.getMinBlockX(), z0 = cp.getMinBlockZ();
        int tileSize = TerrainDiffusionConfig.tileSize(), shift = Integer.numberOfTrailingZeros(tileSize);
        int startX = (x0 >> shift) << shift, startZ = (z0 >> shift) << shift;
        HeightmapData data = LocalTerrainProvider.peekHeightmap(startZ, startX, startZ + tileSize, startX + tileSize);
        if (data == null || data.biomeIds == null) return;
        boolean rainbow = false, travertine = false;
        for (int dz = 0; dz < 16; dz++) {
            for (int dx = 0; dx < 16; dx++) {
                short b = data.biomeIds[z0 - startZ + dz][x0 - startX + dx];
                if (b == RegionalBiomes.RAINBOW_MOUNTAINS) rainbow = true;
                else if (b == RegionalBiomes.TRAVERTINE_TERRACES) travertine = true;
            }
        }
        if (!rainbow && !travertine) return;
        int scale = WorldScaleManager.clampScale(WorldScaleManager.getCurrentScale());
        long seed = LocalTerrainProvider.getSeed();
        int minY = chunk.getMinY();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        BlockState[] pal = palette();
        BlockState water = Blocks.WATER.defaultBlockState(), calcite = Blocks.CALCITE.defaultBlockState();
        for (int dz = 0; dz < 16; dz++) {
            for (int dx = 0; dx < 16; dx++) {
                int x = x0 + dx, z = z0 + dz, lx = x - startX, lz = z - startZ;
                short b = data.biomeIds[lz][lx];
                if (b == RegionalBiomes.RAINBOW_MOUNTAINS) {
                    int top = chunk.getHeight(Heightmap.Types.WORLD_SURFACE_WG, dx, dz);
                    // Bands wave over the slopes: height plus a few blocks of warp and a gentle regional tilt (a broad
                    // noise of large amplitude: never world coordinates times a noise, which shears far from the origin).
                    float off = 3.5f * WARP.GetNoise(x, z) + 25f * TILT.GetNoise(x, z);
                    for (int y = top; y >= Math.max(minY + 1, top - BAND_DEPTH); y--) {
                        BlockState st = chunk.getBlockState(pos.set(x, y, z));
                        if (!st.is(Blocks.TERRACOTTA)) continue;
                        int band = Math.floorDiv(y + Math.round(off), BAND);
                        long h = mix(seed ^ (band * 0x9E3779B97F4A7C15L) ^ 0x7A1B0L);
                        // Half the bands repeat the one below: thicker bands among thin ones.
                        if ((h & 1) == 0) h = mix(seed ^ ((band - 1L) * 0x9E3779B97F4A7C15L) ^ 0x7A1B0L);
                        chunk.setBlockState(pos, pal[(int) Long.remainderUnsigned(h >>> 8, pal.length)], 0);
                    }
                } else if (b == RegionalBiomes.TRAVERTINE_TERRACES) {
                    int own = VolcanicSurfaces.tileTop(data, startX, startZ, x, z, scale);
                    if (own == Integer.MIN_VALUE) continue;
                    if (!chunk.getBlockState(pos.set(x, own + 1, z)).isAir()) continue;
                    if (!chunk.getBlockState(pos.set(x, own, z)).is(Blocks.CALCITE)) continue;
                    boolean rim = false;
                    int[] ox = {1, -1, 0, 0}, oz = {0, 0, 1, -1};
                    for (int k = 0; k < 4 && !rim; k++) {
                        HeightmapData t = VolcanicSurfaces.tileAt(data, startX, startZ, x + ox[k], z + oz[k]);
                        if (t == null) { rim = true; break; }
                        int nx = x + ox[k] - (((x + ox[k]) >> shift) << shift), nz = z + oz[k] - (((z + oz[k]) >> shift) << shift);
                        // Pools only within the terraces: the spot's outer edge is a rim too.
                        if (t.biomeIds[nz][nx] != RegionalBiomes.TRAVERTINE_TERRACES) rim = true;
                        else if (VolcanicSurfaces.tileTop(data, startX, startZ, x + ox[k], z + oz[k], scale) < own) rim = true;
                    }
                    if (rim) continue;
                    chunk.setBlockState(pos.set(x, own, z), water, 0);
                    chunk.setBlockState(pos.set(x, own - 1, z), calcite, 0);
                }
            }
        }
    }

    private static long mix(long z) {
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }
}
