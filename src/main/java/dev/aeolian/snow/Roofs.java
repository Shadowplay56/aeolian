package dev.aeolian.snow;

import dev.aeolian.Aeolian;
import dev.aeolian.core.AeolianConfig;
import dev.aeolian.core.AeolianServer;
import dev.aeolian.core.PlacedBlocks;
import dev.aeolian.core.Structures;
import dev.aeolian.drift.DriftField;
import dev.aeolian.drift.DriftSolver;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.StructureTags;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jspecify.annotations.Nullable;

/** What snow does to the roofs of one chunk: flat ones creak and break, steep ones shed it, and villagers clear theirs. */
@EventBusSubscriber(modid = Aeolian.MOD_ID)
final class Roofs {
    private static final int VILLAGE_REACH = 48;
    private static final int LONGEST_SLOPE = 24;
    /** Looking for walls around each block takes time, so a hall comes down in several pieces. */
    private static final int LARGEST_HOLE = 100;

    /** Roof blocks that are about to give way, and the game time when they do. A reload forgets them, and the next visit warns again. */
    private static final Map<GlobalPos, Long> BREAKING = new HashMap<>();

    private final ServerLevel level;
    private final LevelChunk chunk;
    private final boolean away;
    private @Nullable Boolean villagersHere;

    Roofs(ServerLevel level, LevelChunk chunk, boolean away) {
        this.level = level;
        this.chunk = chunk;
        this.away = away;
    }

    /** Snow can't lie on these in the game, so it slides down them. */
    static boolean isSlope(BlockState roof) {
        return roof.getBlock() instanceof StairBlock && roof.getValue(StairBlock.HALF) == Half.BOTTOM
                || roof.getBlock() instanceof SlabBlock && roof.getValue(SlabBlock.TYPE) == SlabType.BOTTOM;
    }

    /** How many of these layers stay on this column. Warns of roofs that can't hold them. */
    int carry(SnowField field, SnowField.Column column, int layers) {
        AeolianConfig.Preset preset = AeolianConfig.preset();
        if (layers < Math.min(preset.villagerSnowLayers.get(), preset.roofCreak.get())) return layers;
        BlockPos roof = column.groundPos();
        boolean village = isInVillage(level, roof);
        if (village && layers >= preset.villagerSnowLayers.get() && villagersHere()) return away ? preset.villagerSnowLayers.get() - 1 : 1;
        if (layers < preset.roofCreak.get() || !village && !PlacedBlocks.isPlaced(level, roof) || !isWeak(level, roof)) return layers;
        // Nobody was here to hear a warning, so the roof waits for them.
        if (away) return Math.min(layers, preset.roofBreak.get() - 1);
        boolean breaks = layers >= preset.roofBreak.get();
        warn(roof, breaks);
        if (breaks) BREAKING.putIfAbsent(GlobalPos.of(level.dimension(), roof), level.getGameTime() + (long) (preset.roofSeconds.get() * 20));
        return layers;
    }

    /** A roof block with nothing below it and no wall or post near. */
    static boolean isWeak(ServerLevel level, BlockPos roof) {
        if (isSolid(level, roof.below())) return false;
        int reach = AeolianConfig.preset().roofReach.get();
        for (int x = -reach; x <= reach; x++) {
            for (int z = -reach; z <= reach; z++) {
                BlockPos wall = roof.offset(x, -1, z);
                // Two blocks high, or a lamp below the ceiling would count.
                if (isSolid(level, wall) && isSolid(level, wall.below())) return false;
            }
        }
        return true;
    }

    private static boolean isInVillage(ServerLevel level, BlockPos pos) {
        return Structures.isInside(level, pos, structure -> structure.is(StructureTags.VILLAGE));
    }

    private static boolean isSolid(ServerLevel level, BlockPos pos) {
        return !level.getBlockState(pos).getCollisionShape(level, pos).isEmpty();
    }

    private void warn(BlockPos roof, boolean loud) {
        level.playSound(null, roof, SoundEvents.CREAKING_SWAY, SoundSource.BLOCKS, loud ? 2 : 0.8F, loud ? 0.6F : 0.9F);
        level.sendParticles(new BlockParticleOption(ParticleTypes.FALLING_DUST, level.getBlockState(roof)), roof.getX() + 0.5, roof.getY() - 0.1, roof.getZ() + 0.5, loud ? 12 : 4, 0.4, 0, 0.4, 0);
    }

    /** A village where nobody lives any more is not looked after. While that isn't known yet, it is. */
    private boolean villagersHere() {
        if (villagersHere != null) return villagersHere;
        ChunkPos pos = chunk.getPos();
        AABB around = new AABB(pos.getMinBlockX(), level.getMinY(), pos.getMinBlockZ(), pos.getMaxBlockX() + 1, level.getMaxY(), pos.getMaxBlockZ() + 1).inflate(VILLAGE_REACH, 0, VILLAGE_REACH);
        villagersHere = !level.getEntitiesOfClass(Villager.class, around).isEmpty();
        for (int x = -VILLAGE_REACH / 16; x <= VILLAGE_REACH / 16 && !villagersHere; x++) {
            for (int z = -VILLAGE_REACH / 16; z <= VILLAGE_REACH / 16; z++) if (!level.areEntitiesLoaded(ChunkPos.pack(pos.x() + x, pos.z() + z))) villagersHere = true;
        }
        return villagersHere;
    }

    /** Lets one portion of snow slide down a roof of stairs or slabs and heaps it up below the eaves. */
    void shed(SnowField field, DriftSolver solver, SnowField.Column from) {
        int x = from.x;
        int z = from.z;
        Direction down = null;
        for (int i = 0; i < LONGEST_SLOPE; i++) {
            BlockState roof = level.getBlockState(field.column(x, z).groundPos());
            boolean slope = isSlope(roof);
            if (!slope && field.ground(x, z) == DriftField.Ground.OPEN) {
                for (int layer = AeolianConfig.preset().roofShed.get(); layer > 0; layer--) solver.add(x, z);
                double y = field.surface(x, z) / (double) SnowField.FULL;
                level.playSound(null, x, y, z, SoundEvents.POWDER_SNOW_FALL, SoundSource.BLOCKS, 1, 0.7F);
                level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.SNOW_BLOCK.defaultBlockState()), x + 0.5, y + 0.5, z + 0.5, 20, 0.4, 0.4, 0.4, 0);
                return;
            }
            // Beyond the eaves it falls past gutters and fences in the same direction.
            if (slope) down = downhill(field, x, z, roof);
            if (down == null) return;
            x += down.getStepX();
            z += down.getStepZ();
        }
    }

    private static @Nullable Direction downhill(SnowField field, int x, int z, BlockState roof) {
        if (roof.getBlock() instanceof StairBlock) return roof.getValue(StairBlock.FACING).getOpposite();
        Direction lowest = null;
        int height = field.surface(x, z);
        for (Direction side : Direction.Plane.HORIZONTAL) {
            int next = field.surface(x + side.getStepX(), z + side.getStepZ());
            if (next == DriftField.UNKNOWN || next >= height) continue;
            height = next;
            lowest = side;
        }
        return lowest;
    }

    @SubscribeEvent
    static void onTick(ServerTickEvent.Post event) {
        if (BREAKING.isEmpty()) return;
        BREAKING.entrySet().removeIf(entry -> {
            ServerLevel level = event.getServer().getLevel(entry.getKey().dimension());
            if (level == null) return true;
            if (level.getGameTime() < entry.getValue()) return false;
            BlockPos roof = entry.getKey().pos();
            AeolianServer.scheduler().submitUrgent(entry.getKey(), () -> {
                breakRoof(level, roof);
                return true;
            });
            return true;
        });
    }

    /** The block comes down and takes along what creaks around it. Unless somebody cleared the roof or put up a post in the meantime. */
    private static void breakRoof(ServerLevel level, BlockPos start) {
        AeolianConfig.Preset preset = AeolianConfig.preset();
        SnowField field = new SnowField(level);
        if (!isOverloaded(field, level, start, preset.roofBreak.get())) return;
        Set<BlockPos> falling = new LinkedHashSet<>(Set.of(start));
        Deque<BlockPos> open = new ArrayDeque<>(falling);
        while (!open.isEmpty() && falling.size() < LARGEST_HOLE) {
            BlockPos roof = open.poll();
            for (Direction side : Direction.Plane.HORIZONTAL) {
                BlockPos next = roof.relative(side);
                if (!falling.contains(next) && isOverloaded(field, level, next, preset.roofCreak.get())) {
                    falling.add(next);
                    open.add(next);
                }
            }
        }
        falling.forEach(roof -> drop(field, level, roof));
        level.playSound(null, start, SoundEvents.POWDER_SNOW_FALL, SoundSource.BLOCKS, 1.5F, 0.6F);
    }

    private static boolean isOverloaded(SnowField field, ServerLevel level, BlockPos roof, int layers) {
        SnowField.Column column = field.column(roof.getX(), roof.getZ());
        return column.chunk != null && column.groundPos().equals(roof) && column.layers >= layers && isWeak(level, roof)
                && (PlacedBlocks.isPlaced(level, roof) || isInVillage(level, roof));
    }

    private static void drop(SnowField field, ServerLevel level, BlockPos roof) {
        SnowField.Column column = field.column(roof.getX(), roof.getZ());
        int layers = column.layers;
        field.set(column, 0);
        level.destroyBlock(roof, true);
        PlacedBlocks.clear(level, roof);
        SnowField below = new SnowField(level);
        if (below.ground(roof.getX(), roof.getZ()) == DriftField.Ground.OPEN) {
            SnowField.Column floor = below.column(roof.getX(), roof.getZ());
            below.set(floor, floor.layers + layers);
        }
    }

    @SubscribeEvent
    static void onStopped(ServerStoppedEvent event) {
        BREAKING.clear();
    }
}
