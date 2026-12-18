package xerca.xercapaint.tests;

import net.minecraft.gametest.framework.GameTest;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import xerca.xercapaint.PaletteUtil;
import xerca.xercapaint.item.ItemPalette.ComponentCustomColor;
import xerca.xercapaint.item.Items;

import java.util.Arrays;

@GameTestHolder("xercapaint")
@PrefixGameTestTemplate(false)
public class PaletteDropperGameTests {
    private static final String BASIC_TEMPLATE = "basic_test";
    private static final String PALETTE_DROPPER_BATCH = "palette_dropper";

    @GameTest(template = BASIC_TEMPLATE, batch = PALETTE_DROPPER_BATCH)
    public static void paletteStoresCustomColorsByValue(GameTestHelper helper) {
        PaletteUtil.CustomColor[] colors = new PaletteUtil.CustomColor[ComponentCustomColor.CUSTOM_COLOR_COUNT];
        Arrays.setAll(colors, i -> new PaletteUtil.CustomColor());
        ComponentCustomColor empty = new ComponentCustomColor(colors);
        ItemStack palette = new ItemStack(Items.ITEM_PALETTE);
        palette.set(Items.PALETTE_CUSTOM_COLORS, empty);
        colors[0].mix(new PaletteUtil.Color(0xFFFF0000));
        ComponentCustomColor red = new ComponentCustomColor(colors);
        helper.assertTrue(!red.equals(empty), "Mixing must leave the stored palette unchanged");
        colors[0] = new PaletteUtil.CustomColor();
        ComponentCustomColor copy = new ComponentCustomColor(colors);
        copy.colors()[0].mix(new PaletteUtil.Color(0xFF0000FF));
        helper.assertTrue(copy.equals(empty) && copy.hashCode() == empty.hashCode(), "Equal palettes must match by value");
        helper.succeed();
    }

    private static void assertRgb(GameTestHelper helper, PaletteUtil.Color color, int r, int g, int b, String message) {
        helper.assertTrue(color.r == r && color.g == g && color.b == b,
                message + " (actual=" + color.r + "," + color.g + "," + color.b + ")");
    }

    @GameTest(template = BASIC_TEMPLATE, batch = PALETTE_DROPPER_BATCH)
    public static void droppingPureBlackIntoCustomSlotDoesNotDivideByZero(GameTestHelper helper) {
        PaletteUtil.CustomColor slot = new PaletteUtil.CustomColor();
        PaletteUtil.Color pickedBlack = new PaletteUtil.Color(0xFF000000);

        try {
            slot.mix(pickedBlack);
            slot.mix(pickedBlack);
        } catch (ArithmeticException e) {
            helper.assertTrue(false, "Dropping pure black caused arithmetic error: " + e.getMessage());
            return;
        }

        PaletteUtil.Color mixed = slot.getColor();
        helper.assertTrue(slot.getNumberOfColors() == 2, "Expected black to be added twice");
        helper.assertTrue(mixed.r == 0 && mixed.g == 0 && mixed.b == 0, "Expected resulting slot color to remain pure black");
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = PALETTE_DROPPER_BATCH)
    public static void droppingSingleColorKeepsExactColor(GameTestHelper helper) {
        PaletteUtil.CustomColor slot = new PaletteUtil.CustomColor();
        PaletteUtil.Color picked = new PaletteUtil.Color(0xFF0C2238);
        slot.mix(picked);

        helper.assertTrue(slot.getNumberOfColors() == 1, "Expected single dropped color count");
        assertRgb(helper, slot.getColor(), 12, 34, 56, "Expected custom slot color to equal dropped color");
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = PALETTE_DROPPER_BATCH)
    public static void droppingTwoSaturatedColorsMixesPredictably(GameTestHelper helper) {
        PaletteUtil.CustomColor slot = new PaletteUtil.CustomColor();
        slot.mix(new PaletteUtil.Color(0xFFFF0000)); // red
        slot.mix(new PaletteUtil.Color(0xFF0000FF)); // blue

        helper.assertTrue(slot.getNumberOfColors() == 2, "Expected two dropped colors count");
        // Integer gain scaling in PaletteUtil.CustomColor should produce 254 for red/blue mix.
        assertRgb(helper, slot.getColor(), 254, 0, 254, "Expected red+blue mixed color");
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = PALETTE_DROPPER_BATCH)
    public static void droppingManyColorsAlwaysStaysInRgbRange(GameTestHelper helper) {
        PaletteUtil.CustomColor slot = new PaletteUtil.CustomColor();
        int[] colors = {
                0xFF000000,
                0xFFFFFFFF,
                0xFFFF0000,
                0xFF00FF00,
                0xFF0000FF,
                0xFF123456,
                0xFFCC8844
        };
        for (int rgb : colors) {
            slot.mix(new PaletteUtil.Color(rgb));
            PaletteUtil.Color current = slot.getColor();
            helper.assertTrue(current.r >= 0 && current.r <= 255, "Red out of range after mix");
            helper.assertTrue(current.g >= 0 && current.g <= 255, "Green out of range after mix");
            helper.assertTrue(current.b >= 0 && current.b <= 255, "Blue out of range after mix");
        }

        helper.assertTrue(slot.getNumberOfColors() == colors.length, "Expected all dropped colors to be counted");
        helper.succeed();
    }
}
