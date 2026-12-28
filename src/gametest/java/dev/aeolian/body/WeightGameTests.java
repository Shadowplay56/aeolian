package dev.aeolian.body;

import dev.aeolian.gametest.TestPlayer;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

public final class WeightGameTests {
    public static final Map<String, Consumer<GameTestHelper>> TESTS = Map.of("iron_sinks_and_leather_floats", WeightGameTests::sinking);
    private static final EquipmentSlot[] SLOTS = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};

    private WeightGameTests() {}

    private static void wear(TestPlayer player, Item... armour) {
        for (int i = 0; i < SLOTS.length; i++) player.setItemSlot(SLOTS[i], new ItemStack(armour[i]));
    }

    private static void sinking(GameTestHelper helper) {
        for (int y = 1; y < 5; y++) for (int x = 1; x < 6; x++) for (int z = 1; z < 6; z++) helper.setBlock(new BlockPos(x, y, z), x == 1 || x == 5 || z == 1 || z == 5 || y == 1 ? Blocks.GLASS : Blocks.WATER);
        TestPlayer player = new TestPlayer(helper);
        player.snapTo(helper.absolutePos(new BlockPos(3, 2, 3)).getBottomCenter().add(0, 0.5, 0));
        player.baseTick();
        player.setOnGround(false);
        wear(player, Items.LEATHER_HELMET, Items.LEATHER_CHESTPLATE, Items.LEATHER_LEGGINGS, Items.LEATHER_BOOTS);
        helper.assertValueEqual(Weight.worn(player), 0.0, "weight of leather");
        helper.assertFalse(Weight.sinks(player), "leather should float");
        for (List<Item> metal : List.of(List.of(Items.IRON_HELMET, Items.IRON_CHESTPLATE, Items.IRON_LEGGINGS, Items.IRON_BOOTS), List.of(Items.DIAMOND_HELMET, Items.DIAMOND_CHESTPLATE, Items.DIAMOND_LEGGINGS, Items.DIAMOND_BOOTS))) {
            wear(player, metal.toArray(Item[]::new));
            helper.assertTrue(Weight.sinks(player), metal + " should sink");
        }
        // Swimming up gives 0.04 per tick, so this has to take away more.
        player.setDeltaMovement(new Vec3(0.1, 0.04, 0));
        Weight.onTick(new PlayerTickEvent.Post(player));
        helper.assertTrue(player.getDeltaMovement().y < 0 && player.getDeltaMovement().x == 0.1, "iron should pull down: " + player.getDeltaMovement());
        player.setItemSlot(EquipmentSlot.CHEST, ItemStack.EMPTY);
        helper.assertFalse(Weight.sinks(player), "without the chestplate the player should float");
        player.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE));
        player.snapTo(helper.absolutePos(new BlockPos(3, 4, 3)).getBottomCenter().add(0, 0.1, 0));
        player.baseTick();
        helper.assertTrue(Weight.sinks(player), "swimming at the surface doesn't help either");
        for (int y = 3; y < 5; y++) helper.setBlock(new BlockPos(3, y, 3), y == 3 ? Blocks.GLASS : Blocks.WATER);
        player.baseTick();
        helper.assertFalse(Weight.sinks(player), "in shallow water nobody sinks");
        helper.succeed();
    }
}
