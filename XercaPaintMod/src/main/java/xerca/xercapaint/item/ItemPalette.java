package xerca.xercapaint.item;

import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.codecs.PrimitiveCodec;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import xerca.xercapaint.PaletteUtil;
import xerca.xercapaint.client.ModClient;

import java.util.Arrays;
import java.util.List;
import java.util.stream.IntStream;

public class ItemPalette extends Item {
    private static final int BASIC_COLOR_COUNT = 16;

    ItemPalette() {
        super(new Properties().stacksTo(1));
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level worldIn, Player playerIn, InteractionHand hand) {
        if (worldIn.isClientSide) {
            ModClient.showCanvasGui(playerIn);
        }
        return new InteractionResultHolder<>(InteractionResult.SUCCESS, playerIn.getItemInHand(hand));
    }

    public static boolean isFull(ItemStack stack) {
        return basicColorCount(stack) == BASIC_COLOR_COUNT;
    }

    public static int basicColorCount(ItemStack stack) {
        if (stack.getItem() != Items.ITEM_PALETTE) {
            return 0;
        }
        Items.BasicColors basicColorsComp = stack.get(Items.PALETTE_BASIC_COLORS);
        byte[] basicColors = basicColorsComp == null ? null : basicColorsComp.value();
        if (basicColors != null && basicColors.length == BASIC_COLOR_COUNT) {
            int basicCount = 0;
            for (byte basicColor : basicColors) {
                basicCount += basicColor;
            }
            return basicCount;
        }
        return 0;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flagIn) {
        Items.BasicColors basicColorsComp = stack.get(Items.PALETTE_BASIC_COLORS);
        byte[] basicColors = basicColorsComp == null ? null : basicColorsComp.value();
        ComponentCustomColor customColorComp = stack.get(Items.PALETTE_CUSTOM_COLORS);
        if (basicColors == null && customColorComp == null) {
            tooltip.add(Component.translatable("palette.empty").withStyle(ChatFormatting.GRAY));
        } else {
            if (basicColors != null && basicColors.length == BASIC_COLOR_COUNT) {
                int basicCount = 0;
                for (byte basicColor : basicColors) {
                    basicCount += basicColor;
                }
                tooltip.add(Component.translatable("palette.basic_count", String.valueOf(basicCount)).withStyle(ChatFormatting.GRAY));
            }

            if (customColorComp != null) {
                int fullCount = 0;
                for (PaletteUtil.CustomColor color : customColorComp.colors()) {
                    if (color.numberOfColors > 0) {
                        fullCount++;
                    }
                }
                tooltip.add(Component.translatable("palette.custom_count", String.valueOf(fullCount)).withStyle(ChatFormatting.GRAY));
            }
        }
    }

    public static final class ComponentCustomColor {
        public static final int CUSTOM_COLOR_COUNT = 12;
        private static final int VALUES_PER_COLOR = 5;
        private final int[] values;

        public ComponentCustomColor(PaletteUtil.CustomColor[] customColors) {
            if (customColors.length != CUSTOM_COLOR_COUNT) {
                throw new IllegalArgumentException("customColors must have exactly " + CUSTOM_COLOR_COUNT + " elements.");
            }

            values = Arrays.stream(customColors)
                    .flatMapToInt(cc -> IntStream.of(cc.totalRed, cc.totalGreen, cc.totalBlue, cc.totalMaximum, cc.numberOfColors))
                    .toArray();
        }

        private ComponentCustomColor(int[] values) {
            this.values = values;
        }

        public PaletteUtil.CustomColor[] colors() {
            PaletteUtil.CustomColor[] colors = new PaletteUtil.CustomColor[CUSTOM_COLOR_COUNT];
            for (int i = 0; i < colors.length; i++) {
                int offset = i * VALUES_PER_COLOR;
                colors[i] = new PaletteUtil.CustomColor(values[offset], values[offset + 1], values[offset + 2],
                        values[offset + 3], values[offset + 4]);
            }
            return colors;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof ComponentCustomColor other && Arrays.equals(values, other.values);
        }

        @Override
        public int hashCode() {
            return Arrays.hashCode(values);
        }

        public static final PrimitiveCodec<ComponentCustomColor> CODEC = new PrimitiveCodec<>() {
            @Override
            public <T> DataResult<ComponentCustomColor> read(final DynamicOps<T> ops, final T input) {
                return ops.getIntStream(input).flatMap(intStream -> {
                    int[] values = intStream.toArray();
                    int expected = CUSTOM_COLOR_COUNT * VALUES_PER_COLOR;
                    if (values.length != expected) {
                        return DataResult.error(() -> "Expected " + expected + " integer values, but got: " + values.length);
                    }
                    return DataResult.success(new ComponentCustomColor(values));
                });
            }


            @Override
            public <T> T write(final DynamicOps<T> ops, final ComponentCustomColor value) {
                return ops.createIntList(Arrays.stream(value.values));
            }

            @Override
            public String toString() {
                return "CustomColorCodec";
            }
        };
    }

}
