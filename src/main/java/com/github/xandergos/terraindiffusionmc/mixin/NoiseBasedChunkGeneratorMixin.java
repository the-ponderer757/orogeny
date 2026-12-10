package com.github.xandergos.terraindiffusionmc.mixin;

import com.github.xandergos.terraindiffusionmc.pipeline.TerraPerf;
import com.github.xandergos.terraindiffusionmc.world.DryCaves;
import com.github.xandergos.terraindiffusionmc.world.InlandWaterCarving;
import com.github.xandergos.terraindiffusionmc.world.OceanSurfaces;
import com.github.xandergos.terraindiffusionmc.world.VolcanicSurfaces;
import com.github.xandergos.terraindiffusionmc.world.Icebergs;
import com.github.xandergos.terraindiffusionmc.world.RiverWaterPlacer;
import com.github.xandergos.terraindiffusionmc.world.TerrainDiffusionBiomeSource;
import net.minecraft.core.Holder;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.CarvingMask;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseSettings;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Set;
import java.util.concurrent.CompletableFuture;

/**
 * Fills river and lake water right after the terrain pass, while the chunk is still a plain
 * generation chunk (no block-update side effects, no waiting on neighbouring chunks), then lays the
 * reef, lagoon, bank and limestone surfaces ({@link OceanSurfaces}).
 */
@Mixin(NoiseBasedChunkGenerator.class)
public abstract class NoiseBasedChunkGeneratorMixin {

    @Inject(method = "buildTerrain(Lnet/minecraft/world/level/chunk/ChunkAccess;Lnet/minecraft/world/level/levelgen/blending/Blender;Lnet/minecraft/world/level/levelgen/RandomState;Lnet/minecraft/world/level/StructureManager;Lnet/minecraft/server/level/WorldGenRegion;Ljava/util/Set;)Ljava/util/concurrent/CompletableFuture;",
            at = @At("RETURN"), cancellable = true)
    private void terra$placeRiverWater(ChunkAccess chunk, Blender blender, RandomState randomState,
                                       StructureManager structureManager, WorldGenRegion region, Set<Holder<Biome>> biomes,
                                       CallbackInfoReturnable<CompletableFuture<ChunkAccess>> cir) {
        if (!(((ChunkGenerator) (Object) this).getBiomeSource() instanceof TerrainDiffusionBiomeSource)) {
            return;
        }
        int seaLevel = ((NoiseBasedChunkGenerator) (Object) this).getSeaLevel();
        cir.setReturnValue(cir.getReturnValue().thenApply(built -> {
            long t0 = TerraPerf.start();
            com.github.xandergos.terraindiffusionmc.world.CaveStone.paint(built);
            TerraPerf.end("chunk.caveStone", t0);
            t0 = TerraPerf.start();
            RiverWaterPlacer.place(built);
            TerraPerf.end("chunk.riverWater", t0);
            t0 = TerraPerf.start();
            com.github.xandergos.terraindiffusionmc.world.CaveWater.place(built);
            TerraPerf.end("chunk.caveWater", t0);
            t0 = TerraPerf.start();
            com.github.xandergos.terraindiffusionmc.world.CaveFormations.place(built);
            TerraPerf.end("chunk.caveFormations", t0);
            t0 = TerraPerf.start();
            com.github.xandergos.terraindiffusionmc.world.SurfaceFormations.place(built);
            TerraPerf.end("chunk.surfaceFormations", t0);
            t0 = TerraPerf.start();
            OceanSurfaces.place(built, seaLevel);
            VolcanicSurfaces.place(built);
            com.github.xandergos.terraindiffusionmc.world.Geothermal.place(built);
            com.github.xandergos.terraindiffusionmc.world.Yellowstone.place(built);
            com.github.xandergos.terraindiffusionmc.world.ColorfulSurfaces.place(built);
            com.github.xandergos.terraindiffusionmc.world.Glaciers.place(built);
            TerraPerf.end("chunk.oceanSurfaces", t0);
            Icebergs.place(built, seaLevel);
            return built;
        }));
    }

    /**
     * 26.4 fills, surfaces and carves a chunk in one pass ({@code ChunkTerrainBuilder.fillChunk}), off the generator.
     * Remember on this thread whether the chunk is Orogeny's, and its sea level, for ChunkTerrainBuilderMixin.
     */
    @Inject(method = "buildTerrain(Lnet/minecraft/world/level/chunk/ChunkAccess;Lnet/minecraft/world/level/levelgen/blending/Blender;Lnet/minecraft/world/level/levelgen/RandomState;Lnet/minecraft/world/level/StructureManager;Lnet/minecraft/server/level/WorldGenRegion;Ljava/util/Set;Lnet/minecraft/world/level/levelgen/NoiseSettings;)Lnet/minecraft/world/level/chunk/ChunkAccess;",
            at = @At("HEAD"))
    private void terra$markChunk(ChunkAccess chunk, Blender blender, RandomState randomState, StructureManager structureManager,
                                 WorldGenRegion region, Set<Holder<Biome>> biomes, NoiseSettings noiseSettings,
                                 CallbackInfoReturnable<ChunkAccess> cir) {
        boolean ours = ((ChunkGenerator) (Object) this).getBiomeSource() instanceof TerrainDiffusionBiomeSource;
        DryCaves.BUILDING_SEA_LEVEL.set(ours ? ((NoiseBasedChunkGenerator) (Object) this).getSeaLevel() : null);
    }

    /**
     * Caves and ravines are carved into the chunk's mask before the fill; keep them out of the ground under and right
     * around inland water (a ravine sliced a lake's shore into a deep slot). See {@link InlandWaterCarving}.
     */
    @Inject(method = "generateCarvingMask", at = @At("RETURN"), cancellable = true)
    private void terra$noCarvingAtInlandWater(ChunkAccess chunk, Blender blender, RandomState randomState,
                                              WorldGenRegion carverBiomeRegion,
                                              net.minecraft.world.level.biome.NoiseBiomeResolver noiseBiomeResolver,
                                              net.minecraft.world.level.LevelHeightAccessor heightAccessor,
                                              net.minecraft.world.level.levelgen.VerticalAnchor.Context verticalAnchorContext,
                                              CallbackInfoReturnable<CarvingMask> cir) {
        CarvingMask mask = cir.getReturnValue();
        if (mask == null || !(((ChunkGenerator) (Object) this).getBiomeSource() instanceof TerrainDiffusionBiomeSource)) return;
        try {
            CarvingMask.Filter filter = InlandWaterCarving.wrap(chunk, null);
            if (filter == null) return;
            mask.applyFilter(filter);
            if (mask.isEmpty()) cir.setReturnValue(null);
        } catch (RuntimeException e) {
            // never let this break chunk generation
        }
    }
}
