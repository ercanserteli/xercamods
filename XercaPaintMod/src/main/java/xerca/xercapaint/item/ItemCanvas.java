package xerca.xercapaint.item;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.util.StringUtil;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.HangingEntityItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.system.NonnullDefault;
import xerca.xercapaint.CanvasType;
import xerca.xercapaint.client.ModClient;
import xerca.xercapaint.entity.Entities;
import xerca.xercapaint.entity.EntityCanvas;

import java.util.List;

@NonnullDefault
public class ItemCanvas extends HangingEntityItem {
    private static final int ORIGINAL_GENERATION = 1;
    private static final int COPY_GENERATION = 3;
    private final CanvasType canvasType;
    private final boolean glass;

    ItemCanvas(CanvasType canvasType) {
        this(canvasType, false);
    }

    ItemCanvas(CanvasType canvasType, boolean glass) {
        super(Entities.CANVAS, new Item.Properties().stacksTo(1));
        this.canvasType = canvasType;
        this.glass = glass;
    }

    public boolean isGlass() {
        return glass;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level worldIn, Player playerIn, InteractionHand hand) {
        if (worldIn.isClientSide) {
            ModClient.showCanvasGui(playerIn);
        }
        return new InteractionResultHolder<>(InteractionResult.SUCCESS, playerIn.getItemInHand(hand));
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        BlockPos blockpos = context.getClickedPos();
        Direction direction = context.getClickedFace();
        BlockPos pos = blockpos.relative(direction);
        Player player = context.getPlayer();
        ItemStack itemstack = context.getItemInHand();
        if (player != null) {
            if (!this.mayPlace(player, direction, itemstack, pos)) {
                if (context.getLevel().isClientSide) {
                    ModClient.showCanvasGui(player);
                }
            } else {
                String canvasId = itemstack.get(Items.CANVAS_ID);
                List<Integer> canvasPixels = itemstack.get(Items.CANVAS_PIXELS);
                if (canvasId == null || canvasPixels == null) {
                    if (context.getLevel().isClientSide) {
                        ModClient.showCanvasGui(player);
                    }
                    return InteractionResult.SUCCESS;
                }

                int rotation = getRotation(direction, blockpos, player);

                if (!context.getLevel().isClientSide) {
                    EntityCanvas entityCanvas = new EntityCanvas(context.getLevel(), itemstack, pos, direction, canvasType, rotation);

                    if (entityCanvas.survives()) {
                        entityCanvas.playPlacementSound();
                        context.getLevel().addFreshEntity(entityCanvas);
                        itemstack.shrink(1);
                    }
                }
            }
        }
        return InteractionResult.SUCCESS;
    }

    private static int getRotation(Direction direction, BlockPos blockpos, Player player) {
        int rotation = 0;
        if (direction.getAxis() == Direction.Axis.Y) {
            double xDiff = blockpos.getX() - player.getX();
            double zDiff = blockpos.getZ() - player.getZ();
            if (Math.abs(xDiff) > Math.abs(zDiff)) {
                if (xDiff > 0) {
                    rotation = 1;
                } else {
                    rotation = 3;
                }
            } else {
                if (zDiff > 0) {
                    rotation = 2;
                }
            }
            if (direction == Direction.DOWN && Math.abs(xDiff) < Math.abs(zDiff)) {
                rotation += 2;
            }
        }
        return rotation;
    }

    public static boolean hasTitle(ItemStack stack) {
        return !StringUtil.isNullOrEmpty(stack.get(Items.CANVAS_TITLE));
    }

    public static Component getFullLabel(ItemStack stack) {
        String labelString = "";
        Component title = getCustomTitle(stack);
        if (title != null) {
            labelString += title.getString() + " ";
        }
        String author = stack.get(Items.CANVAS_AUTHOR);

        if (!StringUtil.isNullOrEmpty(author)) {
            labelString += Component.translatable("canvas.byAuthor", author).getString() + " ";
        }

        int generation = stack.getOrDefault(Items.CANVAS_GENERATION, 0);
        MutableComponent label = Component.literal(labelString);
        if (generation == ORIGINAL_GENERATION) {
            label.withStyle(ChatFormatting.YELLOW);
        } else if (generation >= COPY_GENERATION) {
            label.withStyle(ChatFormatting.GRAY);
        }
        return label;
    }

    @Nullable
    public static Component getCustomTitle(ItemStack stack) {
        String s = stack.get(Items.CANVAS_TITLE);
        if (!StringUtil.isNullOrEmpty(s)) {
            return Component.literal(s);
        }
        return null;
    }

    @Override
    public Component getName(ItemStack stack) {
        Component comp = getCustomTitle(stack);
        if (comp != null) {
            return comp;
        }
        return super.getName(stack);
    }

    @Override
    @net.fabricmc.api.Environment(net.fabricmc.api.EnvType.CLIENT)
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> tooltipComponents, TooltipFlag tooltipFlag) {
        List<Integer> pixels = stack.get(Items.CANVAS_PIXELS);
        if (pixels != null) {
            String author = stack.get(Items.CANVAS_AUTHOR);

            if (!StringUtil.isNullOrEmpty(author)) {
                tooltipComponents.add(Component.translatable("canvas.byAuthor", author));
            }

            int generation = stack.getOrDefault(Items.CANVAS_GENERATION, 0);
            // generation = 0=empty, 1=original, 2=copy of org, 3=copy of copy
            if (generation > 0) {
                tooltipComponents.add(Component.translatable("canvas.generation." + (generation - 1))
                        .withStyle(generation == 1 ? ChatFormatting.GOLD : ChatFormatting.GRAY));
            }
        } else {
            tooltipComponents.add(Component.translatable("canvas.empty").withStyle(ChatFormatting.GRAY));
        }
    }

    @Override
    @net.fabricmc.api.Environment(net.fabricmc.api.EnvType.CLIENT)
    public boolean isFoil(ItemStack stack) {
        return stack.getOrDefault(Items.CANVAS_GENERATION, 0) > 0;
    }

    public static final int SIGNED_STACK_SIZE = 16;

    /**
     * Signed canvases that are the same can be stacked
     */
    public static void updateStackSize(ItemStack stack) {
        if (stack.getOrDefault(Items.CANVAS_GENERATION, 0) > 0) {
            stack.set(DataComponents.MAX_STACK_SIZE, SIGNED_STACK_SIZE);
        } else if (stack.getOrDefault(DataComponents.MAX_STACK_SIZE, 1) > 1) {
            stack.remove(DataComponents.MAX_STACK_SIZE);
        }
    }

    @Override
    public void verifyComponentsAfterLoad(ItemStack stack) {
        updateStackSize(stack);
    }

    public int getWidth() {
        return CanvasType.getWidth(canvasType);
    }

    public int getHeight() {
        return CanvasType.getHeight(canvasType);
    }

    public CanvasType getCanvasType() {
        return canvasType;
    }

    @Override
    protected boolean mayPlace(Player playerIn, Direction directionIn, ItemStack itemStackIn, BlockPos posIn) {
        if (canvasType == CanvasType.SMALL) {
            return Level.isInSpawnableBounds(posIn) && playerIn.mayUseItemAt(posIn, directionIn, itemStackIn);
        } else {
            return !directionIn.getAxis().isVertical() && playerIn.mayUseItemAt(posIn, directionIn, itemStackIn);
        }
    }

    public static String generateName(Player player) {
        return player.getUUID() + "_" + System.currentTimeMillis() / 100;
    }

    public static Item canvasItemFor(CanvasType type, boolean glass) {
        return switch (type) {
            case SMALL -> glass ? Items.ITEM_CANVAS_GLASS : Items.ITEM_CANVAS;
            case SIZE_2X1 -> glass ? Items.ITEM_CANVAS_GLASS_2X1 : Items.ITEM_CANVAS_2X1;
            case SIZE_1X2 -> glass ? Items.ITEM_CANVAS_GLASS_1X2 : Items.ITEM_CANVAS_1X2;
            case SIZE_2X2 -> glass ? Items.ITEM_CANVAS_GLASS_2X2 : Items.ITEM_CANVAS_2X2;
            case SIZE_3X2 -> glass ? Items.ITEM_CANVAS_GLASS_3X2 : Items.ITEM_CANVAS_3X2;
            case SIZE_2X3 -> glass ? Items.ITEM_CANVAS_GLASS_2X3 : Items.ITEM_CANVAS_2X3;
            case SIZE_3X3 -> glass ? Items.ITEM_CANVAS_GLASS_3X3 : Items.ITEM_CANVAS_3X3;
            case SIZE_4X2 -> glass ? Items.ITEM_CANVAS_GLASS_4X2 : Items.ITEM_CANVAS_4X2;
            case SIZE_2X4 -> glass ? Items.ITEM_CANVAS_GLASS_2X4 : Items.ITEM_CANVAS_2X4;
            case SIZE_4X3 -> glass ? Items.ITEM_CANVAS_GLASS_4X3 : Items.ITEM_CANVAS_4X3;
            case SIZE_3X4 -> glass ? Items.ITEM_CANVAS_GLASS_3X4 : Items.ITEM_CANVAS_3X4;
            case SIZE_4X4 -> glass ? Items.ITEM_CANVAS_GLASS_4X4 : Items.ITEM_CANVAS_4X4;
        };
    }
}
