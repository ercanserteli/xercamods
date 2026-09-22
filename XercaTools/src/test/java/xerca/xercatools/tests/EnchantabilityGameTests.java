package xerca.xercatools.tests;

import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.EnchantmentTags;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.minecraft.world.item.enchantment.Enchantments;
import xerca.xercatools.item.Items;

import java.util.List;
import java.util.Optional;

public class EnchantabilityGameTests {
    private static final String BASIC_TEMPLATE = "xercatools:basic_test";
    private static final String WEAPONS_BATCH = "xercatools_tests";
    private static final List<Item> ENCHANTABLE_ITEMS = List.of(
        Items.GRAB_HOOK, Items.IRON_KNIFE, Items.IRON_SCYTHE, Items.IRON_WARHAMMER, Items.FLASK, Items.ENDER_BOW);

    private static List<EnchantmentInstance> tableOffers(GameTestHelper helper, ItemStack stack) {
        ServerLevel level = helper.getLevel();
        Optional<HolderSet.Named<Enchantment>> tableEnchantments =
            level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).get(EnchantmentTags.IN_ENCHANTING_TABLE);
        helper.assertTrue(tableEnchantments.isPresent(), "Enchanting table enchantment tag should exist");
        return EnchantmentHelper.getAvailableEnchantmentResults(30, stack, tableEnchantments.get().stream());
    }

    @GameTest(template = BASIC_TEMPLATE, batch = WEAPONS_BATCH)
    public static void enchantableItemsAreEnchantable(GameTestHelper helper) {
        for (Item item : ENCHANTABLE_ITEMS) {
            ItemStack stack = new ItemStack(item);
            helper.assertTrue(stack.isEnchantable(), stack.getItem() + " should be enchantable");
        }
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = WEAPONS_BATCH)
    public static void enchantableItemsOfferUnbreaking(GameTestHelper helper) {
        Holder<Enchantment> unbreaking =
            helper.getLevel().registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.UNBREAKING);
        for (Item item : ENCHANTABLE_ITEMS) {
            ItemStack stack = new ItemStack(item);
            helper.assertTrue(tableOffers(helper, stack).stream().anyMatch(i -> i.enchantment.equals(unbreaking)),
                "Enchanting table should offer Unbreaking for " + stack.getItem());
        }
        helper.succeed();
    }
}
