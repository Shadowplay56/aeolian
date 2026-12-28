package dev.aeolian.fire;

import dev.aeolian.Aeolian;
import dev.aeolian.core.AeolianConfig;
import dev.aeolian.core.AeolianServer;
import dev.aeolian.core.ChunkData;
import dev.aeolian.core.SandAge;
import dev.aeolian.core.WorkScheduler;
import dev.aeolian.core.WorldState;
import dev.aeolian.snow.SnowField;
import it.unimi.dsi.fastutil.HashCommon;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Ground where the grass has burned. It is black, turns green again within a season, and lets crops and saplings grow faster until then. */
public final class BurntLand implements WorkScheduler.Work {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(Aeolian.MOD_ID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(Aeolian.MOD_ID);

    public static final DeferredBlock<ScorchedGroundBlock> SCORCHED_GROUND = BLOCKS.registerBlock("scorched_ground", ScorchedGroundBlock::new,
            () -> BlockBehaviour.Properties.ofFullCopy(Blocks.DIRT).mapColor(MapColor.COLOR_BLACK));

    static {
        ITEMS.registerSimpleBlockItem(SCORCHED_GROUND);
    }

    private static final int COLUMNS_PER_STEP = 64;
    private static final int TICKS_PER_DAY = 24000;
    private static final int SECTION = 16 * 16 * 16;
    /** The first grass comes back after this part of the season. */
    private static final double FIRST_GREEN = 0.25;
    private static final double TUFTS = 0.25;

    private final ServerLevel level;
    private final LevelChunk chunk;
    private final double to;
    /** How often the game would look at each plant meanwhile, times what burnt ground adds. */
    private final double extraTicks;
    private int column;

    /** @param from the day up to which the chunk is already up to date */
    public BurntLand(ServerLevel level, LevelChunk chunk, double from, double to) {
        this.level = level;
        this.chunk = chunk;
        this.to = to;
        // Nothing grows in land that is not loaded, so there is nothing to speed up either.
        double days = Math.min(to - from, 2 * AeolianServer.DAYS_PER_VISIT);
        extraTicks = (AeolianConfig.preset().burntGrowth.get() - 1) * days * TICKS_PER_DAY * level.getGameRules().get(GameRules.RANDOM_TICK_SPEED) / SECTION;
    }

    public static void register(IEventBus modBus) {
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
    }

    /** The grass on this block has burned down. */
    static void scorch(ServerLevel level, BlockPos ground) {
        LevelChunk chunk = level.getChunkAt(ground);
        chunk.getData(ChunkData.BURNT).moved(ground.getX(), ground.getZ(), WorldState.get(level.getServer()).calendarDay());
        chunk.markUnsaved();
        level.setBlockAndUpdate(ground, SCORCHED_GROUND.get().defaultBlockState());
    }

    @Override
    public boolean step() {
        SandAge burnt = chunk.getExistingDataOrNull(ChunkData.BURNT);
        if (burnt == null) return true;
        SnowField field = new SnowField(level);
        int season = AeolianConfig.DAYS_PER_SEASON.get();
        for (int i = 0; i < COLUMNS_PER_STEP; i++, column++) {
            int x = chunk.getPos().getBlockX(column & 15);
            int z = chunk.getPos().getBlockZ(column >> 4);
            double days = burnt.stillDays(x, z, to);
            if (days == Double.POSITIVE_INFINITY) continue;
            BlockPos ground = field.column(x, z).groundPos();
            double luck = (HashCommon.mix(ground.asLong()) >>> 11) * 0x1.0p-53;
            if (chunk.getBlockState(ground).is(SCORCHED_GROUND)) {
                if (days >= season * (FIRST_GREEN + (1 - FIRST_GREEN) * luck)) turnGreen(ground);
            } else if (days < season) {
                grow(ground.above());
            }
        }
        return column == 256;
    }

    private void turnGreen(BlockPos ground) {
        level.setBlock(ground, Blocks.GRASS_BLOCK.defaultBlockState(), Block.UPDATE_ALL);
        if (level.getRandom().nextDouble() < TUFTS && level.isEmptyBlock(ground.above())) level.setBlock(ground.above(), Blocks.SHORT_GRASS.defaultBlockState(), AeolianServer.SILENT);
        AeolianServer.scheduler().countChanges(1);
    }

    private void grow(BlockPos pos) {
        for (int left = (int) (extraTicks + level.getRandom().nextDouble()); left > 0; left--) {
            BlockState plant = chunk.getBlockState(pos);
            if (!plant.is(BlockTags.CROPS) && !plant.is(BlockTags.SAPLINGS) || !plant.isRandomlyTicking()) return;
            plant.randomTick(level, pos, level.getRandom());
        }
    }
}
