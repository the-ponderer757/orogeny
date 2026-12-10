package com.github.xandergos.terraindiffusionmc.world;

import com.github.xandergos.terraindiffusionmc.mixin.TreeDecoratorTypeInvoker;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.levelgen.feature.treedecorators.TreeDecorator;
import net.minecraft.world.level.levelgen.feature.treedecorators.TreeDecoratorType;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * {@code orogeny:prune_stranded_leaves}: removes the leaves of a newly grown tree that no log of that tree reaches within
 * vanilla's leaf range (6 steps through leaves). Random-spread crowns (azalea, rhododendron) always strand a few leaves,
 * which would otherwise decay away soon after the chunk loads. The rest keep normal, non-persistent leaves, so a felled
 * tree still loses its whole crown.
 *
 * <pre>"decorators": [{"type": "orogeny:prune_stranded_leaves"}]</pre>
 */
public final class PruneStrandedLeaves extends TreeDecorator {
    public static final PruneStrandedLeaves INSTANCE = new PruneStrandedLeaves();
    public static final MapCodec<PruneStrandedLeaves> CODEC = MapCodec.unit(() -> INSTANCE);
    /** Vanilla leaves decay at distance 7; distances 1-6 are supported. */
    private static final int MAX_DISTANCE = 6;
    private static TreeDecoratorType<PruneStrandedLeaves> type;

    /** Registers the decorator type; called once from the mod initializer, before data packs load. */
    public static void register() {
        type = Registry.register(BuiltInRegistries.TREE_DECORATOR_TYPE,
                Identifier.fromNamespaceAndPath("orogeny", "prune_stranded_leaves"), TreeDecoratorTypeInvoker.orogeny$create(CODEC));
    }

    private PruneStrandedLeaves() {
    }

    @Override
    protected TreeDecoratorType<?> type() {
        return type;
    }

    @Override
    public void place(Context context) {
        Set<BlockPos> leaves = new HashSet<>(context.leaves());
        if (leaves.isEmpty()) return;
        // Breadth-first from the logs through this tree's leaves, as TreeFeature does when it sets leaf distances.
        Map<BlockPos, Integer> reached = new HashMap<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>(context.logs());
        for (BlockPos log : context.logs()) reached.put(log, 0);
        while (!queue.isEmpty()) {
            BlockPos pos = queue.poll();
            int next = reached.get(pos) + 1;
            if (next > MAX_DISTANCE) continue;
            for (Direction d : Direction.values()) {
                BlockPos n = pos.relative(d);
                if (leaves.contains(n) && !reached.containsKey(n)) {
                    reached.put(n, next);
                    queue.add(n);
                }
            }
        }
        for (BlockPos pos : leaves) {
            if (!reached.containsKey(pos) && context.checkBlock(pos, s -> s.getBlock() instanceof LeavesBlock)) {
                context.setBlock(pos, Blocks.AIR.defaultBlockState());
            }
        }
    }
}
