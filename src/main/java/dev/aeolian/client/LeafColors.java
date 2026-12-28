package dev.aeolian.client;

import dev.aeolian.Aeolian;
import dev.aeolian.core.Climate;
import dev.aeolian.seasons.LeafYear;
import dev.aeolian.seasons.Seasons;
import dev.aeolian.seasons.Tree;
import it.unimi.dsi.fastutil.HashCommon;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import java.util.List;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.color.block.BlockTintSource;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.util.ARGB;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent;
import org.jspecify.annotations.Nullable;

/** Autumn colours, and grass that turns yellow when it is dry. The client works them out from the calendar, so no block has to change for them. */
@EventBusSubscriber(modid = Aeolian.MOD_ID, value = Dist.CLIENT)
final class LeafColors {
    /** @param grassDay the calendar day for grass, in larger steps so that it isn't drawn again all the time */
    private record Now(LeafYear year, int seaLevel, double drought, double grassDay) {
        double dryness(double place, double rainy) {
            return Climate.dryness(drought, grassDay, place, rainy);
        }
    }

    /** The biome's temperature as blue and its rain as green, because the game only blends colours between biomes. */
    private static final ColorResolver CLIMATE = (biome, x, z) -> ARGB.opaque((int) Math.clamp((biome.getBaseTemperature() + 1) / 3.5 * 255, 0, 255) | (biome.hasPrecipitation() ? 0xFF00 : 0));
    private static final Set<Block> GRASS = Set.of(Blocks.GRASS_BLOCK, Blocks.SHORT_GRASS, Blocks.TALL_GRASS, Blocks.FERN, Blocks.LARGE_FERN, Blocks.BUSH);
    private static final int STRAW = 0xCDB260;
    private static final double MOST_STRAW = 0.85;
    private static final double GRASS_STEPS_PER_DAY = 4;
    private static final int YOUNG = 0xA4D84A;
    private static final int[] FALLEN = {0xC08038, 0x94602E, 0xD29A44};
    private static final int CHUNKS_PER_TICK = 4;

    /** Read by the threads that build chunk meshes. Null where there are no seasons. */
    private static volatile @Nullable Now now;
    /** What the chunks still waiting in the queue were drawn with. */
    private static @Nullable Now drawn;
    private static @Nullable Double day;
    private static final LongArrayFIFOQueue REDRAW = new LongArrayFIFOQueue();

    private LeafColors() {}

    @SubscribeEvent
    static void onResolvers(RegisterColorHandlersEvent.ColorResolvers event) {
        event.register(CLIMATE);
    }

    @SubscribeEvent
    static void onTints(RegisterColorHandlersEvent.BlockTintSources event) {
        for (Tree tree : Tree.values()) {
            List<BlockTintSource> usual = event.getBlockColors().getTintSources(tree.leaves.defaultBlockState());
            if (!usual.isEmpty()) event.register(List.of(new Seasonal(tree, usual.getFirst())), tree.leaves);
        }
        event.register(List.of(new Fallen()), Seasons.LEAF_PILE.get());
        for (Block grass : GRASS) event.register(event.getBlockColors().getTintSources(grass.defaultBlockState()).stream().<BlockTintSource>map(Dry::new).toList(), grass);
    }

    private static double temperature(BlockAndTintGetter level, BlockPos pos) {
        return (level.getBlockTint(pos, CLIMATE) & 255) / 255.0 * 3.5 - 1;
    }

    /** Grass that turns yellow. */
    private record Dry(BlockTintSource usual) implements BlockTintSource {
        @Override
        public int color(BlockState state) {
            return usual.color(state);
        }

        @Override
        public int colorInWorld(BlockState state, BlockAndTintGetter level, BlockPos pos) {
            int green = usual.colorInWorld(state, level, pos);
            Now current = now;
            if (current == null) return green;
            double rainy = (level.getBlockTint(pos, CLIMATE) >> 8 & 255) / 255.0;
            double dry = current.dryness(Climate.place(temperature(level, pos), pos.getY(), current.seaLevel), rainy);
            // Some patches are ahead of others.
            return dry <= 0 ? green : mix(green, STRAW, MOST_STRAW * Math.clamp(dry * 1.4 - 0.4 * noise(pos.getX(), pos.getZ(), 9), 0, 1));
        }

        @Override
        public Set<Property<?>> relevantProperties() {
            return usual.relevantProperties();
        }
    }

    private record Seasonal(Tree tree, BlockTintSource usual) implements BlockTintSource {
        @Override
        public int color(BlockState state) {
            return usual.color(state);
        }

        @Override
        public int colorInWorld(BlockState state, BlockAndTintGetter level, BlockPos pos) {
            int green = usual.colorInWorld(state, level, pos);
            Now current = now;
            if (current == null || state.getValue(LeavesBlock.PERSISTENT)) return green;
            double place = Climate.place(temperature(level, pos), pos.getY(), current.seaLevel);
            double patch = noise(pos.getX(), pos.getZ(), 6);
            // Some trees are a few days ahead of others.
            double turned = Math.clamp(current.year.turned(place) * 1.4 - 0.4 * patch, 0, 1);
            if (turned > 0) return mix(green, mix(tree.autumn, tree.lateAutumn, noise(pos.getX() + 500, pos.getZ(), 7)), turned);
            return mix(green, YOUNG, 0.6 * current.year.young(place));
        }

        @Override
        public Set<Property<?>> relevantProperties() {
            return Set.of(LeavesBlock.PERSISTENT);
        }
    }

    private record Fallen() implements BlockTintSource {
        @Override
        public int color(BlockState state) {
            return ARGB.opaque(FALLEN[0]);
        }

        @Override
        public int colorInWorld(BlockState state, BlockAndTintGetter level, BlockPos pos) {
            return mix(mix(FALLEN[0], FALLEN[1], noise(pos.getX(), pos.getZ(), 3)), FALLEN[2], noise(pos.getX() + 500, pos.getZ(), 5));
        }
    }

    private static int mix(int from, int to, double share) {
        return ARGB.srgbLerp((float) share, ARGB.opaque(from), ARGB.opaque(to));
    }

    /** Smooth random values from 0 to 1 with patches of about this many blocks. */
    private static double noise(int x, int z, int size) {
        int cellX = Math.floorDiv(x, size);
        int cellZ = Math.floorDiv(z, size);
        double fx = smooth(Math.floorMod(x, size) / (double) size);
        double fz = smooth(Math.floorMod(z, size) / (double) size);
        double near = corner(cellX, cellZ) * (1 - fx) + corner(cellX + 1, cellZ) * fx;
        double far = corner(cellX, cellZ + 1) * (1 - fx) + corner(cellX + 1, cellZ + 1) * fx;
        return near * (1 - fz) + far * fz;
    }

    private static double smooth(double t) {
        return t * t * (3 - 2 * t);
    }

    private static double corner(int x, int z) {
        return (HashCommon.mix(ChunkPos.pack(x, z)) >>> 11) * 0x1.0p-53;
    }

    /** Meshes keep their colour, so when the calendar moves on, chunks whose leaves or grass look different are drawn again, a few per tick. */
    @SubscribeEvent
    static void onTick(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        ClientLevel level = minecraft.level;
        Double today = level == null ? null : Seasons.calendarDay(level);
        if (!java.util.Objects.equals(today, day)) {
            day = today;
            now = today == null ? null : new Now(Seasons.leafYear(today), level.getSeaLevel(), Seasons.drought(level), Math.floor(today * GRASS_STEPS_PER_DAY) / GRASS_STEPS_PER_DAY);
            REDRAW.clear();
            if (now != null && drawn != null && minecraft.player != null) queueAround(minecraft.player.chunkPosition(), minecraft.options.getEffectiveRenderDistance() + 1);
            else drawn = now;
        }
        for (int i = 0; i < CHUNKS_PER_TICK && !REDRAW.isEmpty(); i++) {
            long pos = REDRAW.dequeueLong();
            LevelChunk chunk = level.getChunkSource().getChunk(ChunkPos.getX(pos), ChunkPos.getZ(pos), ChunkStatus.FULL, false);
            if (chunk != null) redraw(minecraft, chunk);
            if (REDRAW.isEmpty()) drawn = now;
        }
    }

    private static void queueAround(ChunkPos center, int radius) {
        for (int ring = 0; ring <= radius; ring++) {
            for (int x = -ring; x <= ring; x++) {
                for (int z = -ring; z <= ring; z += Math.abs(x) == ring ? 1 : 2 * ring) REDRAW.enqueue(ChunkPos.pack(center.x() + x, center.z() + z));
            }
        }
    }

    private static void redraw(Minecraft minecraft, LevelChunk chunk) {
        for (int i = 0; i < chunk.getSectionsCount(); i++) {
            LevelChunkSection section = chunk.getSection(i);
            if (section.hasOnlyAir()) continue;
            int sectionY = chunk.getSectionYFromSectionIndex(i);
            Biome biome = section.getNoiseBiome(2, 2, 2).value();
            double low = Climate.place(biome.getBaseTemperature(), SectionPos.sectionToBlockCoord(sectionY), now.seaLevel);
            double high = Climate.place(biome.getBaseTemperature(), SectionPos.sectionToBlockCoord(sectionY, 15), now.seaLevel);
            double rainy = biome.hasPrecipitation() ? 1 : 0;
            if ((looksDifferent(low) || looksDifferent(high)) && section.maybeHas(state -> state.getBlock() instanceof LeavesBlock)
                    || (isDrier(low, rainy) || isDrier(high, rainy)) && section.maybeHas(state -> GRASS.contains(state.getBlock()))) {
                minecraft.levelRenderer.setSectionDirty(chunk.getPos().x(), sectionY, chunk.getPos().z());
            }
        }
    }

    /** Or wetter. */
    private static boolean isDrier(double place, double rainy) {
        return Math.abs(now.dryness(place, rainy) - drawn.dryness(place, rainy)) > 0.005;
    }

    private static boolean looksDifferent(double place) {
        return Math.abs(now.year.turned(place) - drawn.year.turned(place)) + Math.abs(now.year.young(place) - drawn.year.young(place)) > 0.005;
    }
}
