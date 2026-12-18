package xerca.xercapaint.tests;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeType;
import org.jetbrains.annotations.Nullable;
import xerca.xercapaint.common.CanvasType;
import xerca.xercapaint.common.item.ItemCanvas;
import xerca.xercapaint.common.item.Items;

import java.util.*;

import static xerca.xercapaint.common.XercaPaint.MODID;

@GameTestHolder(MODID)
public class CanvasRecipeGameTests {
    private static final String BASIC_TEMPLATE = "basic_test";
    private static final String CANVAS_RECIPES_BATCH = "canvas_recipes";

    private record CanvasRecipeSpec(ResourceLocation recipeId, int width, int height, Item expectedResult) {
    }

    private static final CanvasRecipeSpec[] SMALL_CANVAS_RECIPES = {
            new CanvasRecipeSpec(new ResourceLocation(MODID, "item_canvas_long"), 2, 1, Items.ITEM_CANVAS_2X1.get()),
            new CanvasRecipeSpec(new ResourceLocation(MODID, "item_canvas_tall"), 1, 2, Items.ITEM_CANVAS_1X2.get()),
            new CanvasRecipeSpec(new ResourceLocation(MODID, "item_canvas_large"), 2, 2, Items.ITEM_CANVAS_2X2.get()),
            new CanvasRecipeSpec(new ResourceLocation(MODID, "item_canvas_3x2_from_w111_h11"), 3, 2, Items.ITEM_CANVAS_3X2.get()),
            new CanvasRecipeSpec(new ResourceLocation(MODID, "item_canvas_2x3_from_w11_h111"), 2, 3, Items.ITEM_CANVAS_2X3.get()),
            new CanvasRecipeSpec(new ResourceLocation(MODID, "item_canvas_3x3_from_w111_h111"), 3, 3, Items.ITEM_CANVAS_3X3.get())
    };

    private static final CanvasRecipeSpec[] SMALL_GLASS_CANVAS_RECIPES = {
            new CanvasRecipeSpec(new ResourceLocation(MODID, "item_canvas_glass_long"), 2, 1, Items.ITEM_CANVAS_GLASS_2X1.get()),
            new CanvasRecipeSpec(new ResourceLocation(MODID, "item_canvas_glass_tall"), 1, 2, Items.ITEM_CANVAS_GLASS_1X2.get()),
            new CanvasRecipeSpec(new ResourceLocation(MODID, "item_canvas_glass_large"), 2, 2, Items.ITEM_CANVAS_GLASS_2X2.get()),
            new CanvasRecipeSpec(new ResourceLocation(MODID, "item_canvas_glass_3x2_from_w111_h11"), 3, 2, Items.ITEM_CANVAS_GLASS_3X2.get()),
            new CanvasRecipeSpec(new ResourceLocation(MODID, "item_canvas_glass_2x3_from_w11_h111"), 2, 3, Items.ITEM_CANVAS_GLASS_2X3.get()),
            new CanvasRecipeSpec(new ResourceLocation(MODID, "item_canvas_glass_3x3_from_w111_h111"), 3, 3, Items.ITEM_CANVAS_GLASS_3X3.get())
    };

    private static TestCraftingInput createFilledGrid(int width, int height, ItemStack fillStack) {
        List<ItemStack> stacks = new ArrayList<>(width * height);
        for (int i = 0; i < width * height; i++) {
            stacks.add(fillStack.copy());
        }
        return TestCraftingInput.of(width, height, stacks);
    }

    private static CraftingRecipe requireCraftingRecipe(GameTestHelper helper, ResourceLocation recipeId) {
        Optional<? extends Recipe<?>> recipeOptional = helper.getLevel().getRecipeManager().byKey(recipeId);
        helper.assertTrue(recipeOptional.isPresent(), "Missing recipe: " + recipeId);
        Recipe<?> recipe = recipeOptional.orElseThrow(() -> new IllegalStateException("Missing recipe: " + recipeId));
        helper.assertTrue(recipe instanceof CraftingRecipe, "Expected crafting recipe for " + recipeId);
        if (!(recipe instanceof CraftingRecipe craftingRecipe)) {
            throw new IllegalStateException("Expected crafting recipe for " + recipeId);
        }
        return craftingRecipe;
    }

    private static int[] emptyPixels(int pixelCount) {
        return new int[pixelCount];
    }

    private static ItemStack createFreshSmallCanvas() {
        return new ItemStack(Items.ITEM_CANVAS.get());
    }

    private static ItemStack createPaintedSmallCanvas() {
        ItemStack stack = createFreshSmallCanvas();
        ItemCanvas itemCanvas = (ItemCanvas) stack.getItem();
        CompoundTag tag = stack.getOrCreateTag();
        tag.putString(ItemCanvas.TAG_CANVAS_ID, "painted_canvas");
        tag.putIntArray(ItemCanvas.TAG_PIXELS, emptyPixels(itemCanvas.getWidth() * itemCanvas.getHeight()));
        tag.putInt(ItemCanvas.TAG_VERSION, 1);
        return stack;
    }

    private static ItemStack createForeignTaggedFreshSmallCanvas() {
        ItemStack stack = createFreshSmallCanvas();
        stack.getOrCreateTag().putString("othermod:othertag", "dev");
        return stack;
    }

    /**
     * Ways to split a length in blocks into one to three crafting columns (or rows), in order.
     */
    private static List<int[]> splits(int total) {
        List<int[]> result = new ArrayList<>();
        for (int first = 1; first <= total; first++) {
            if (first == total) {
                result.add(new int[]{first});
            }
            for (int second = 1; first + second <= total; second++) {
                int third = total - first - second;
                result.add(third == 0 ? new int[]{first, second} : new int[]{first, second, third});
            }
        }
        return result;
    }

    private static @Nullable CanvasType typeOfSize(int width, int height) {
        for (CanvasType type : CanvasType.values()) {
            if (CanvasType.getWidth(type) == width * 16 && CanvasType.getHeight(type) == height * 16) {
                return type;
            }
        }
        return null;
    }

    /**
     * The crafting grid whose cells hold the canvases of each column width and row height, or null if a cell has no canvas.
     */
    private static @Nullable TestCraftingInput canvasGrid(int[] columns, int[] rows, boolean glass) {
        List<ItemStack> cells = new ArrayList<>();
        for (int row : rows) {
            for (int column : columns) {
                CanvasType piece = typeOfSize(column, row);
                if (piece == null) {
                    return null;
                }
                cells.add(new ItemStack(ItemCanvas.canvasItemFor(piece, glass)));
            }
        }
        return TestCraftingInput.of(columns.length, rows.length, cells);
    }

    private static Optional<CraftingRecipe> findRecipe(GameTestHelper helper, TestCraftingInput grid) {
        return helper.getLevel().getRecipeManager().getRecipeFor(RecipeType.CRAFTING, grid, helper.getLevel());
    }

    /**
     * Whether the recipe is in the recipe book group of the canvas it makes, which shows all of them as one entry.
     */
    private static boolean inCanvasGroup(CraftingRecipe recipe, Item canvas) {
        return recipe.getGroup().equals(BuiltInRegistries.ITEM.getKey(canvas).toString());
    }

    @PrefixGameTestTemplate(false)

    @GameTest(template = BASIC_TEMPLATE, batch = CANVAS_RECIPES_BATCH)
    public static void everyGridOfSmallerCanvasesCraftsTheCanvasItTiles(GameTestHelper helper) {
        for (boolean glass : new boolean[]{false, true}) {
            for (CanvasType target : CanvasType.values()) {
                Item expected = ItemCanvas.canvasItemFor(target, glass);
                boolean craftable = false;
                for (int[] columns : splits(CanvasType.getWidth(target) / 16)) {
                    for (int[] rows : splits(CanvasType.getHeight(target) / 16)) {
                        TestCraftingInput grid = columns.length * rows.length > 1 ? canvasGrid(columns, rows, glass) : null;
                        if (grid == null) {
                            continue;
                        }
                        Optional<CraftingRecipe> recipe = findRecipe(helper, grid);
                        helper.assertTrue(recipe.isPresent() && recipe.get().assemble(grid, helper.getLevel().registryAccess()).is(expected),
                                "Expected columns " + Arrays.toString(columns) + " by rows " + Arrays.toString(rows) + " to craft " + expected);
                        helper.assertTrue(inCanvasGroup(recipe.get(), expected),
                                "Expected " + recipe.get().getId() + " to be in the recipe book group of " + expected);
                        craftable = true;
                    }
                }
                helper.assertTrue(target == CanvasType.SMALL || craftable, "Expected " + expected + " to be craftable from smaller canvases");
            }
        }
        helper.succeed();
    }

    @PrefixGameTestTemplate(false)

    @GameTest(template = BASIC_TEMPLATE, batch = CANVAS_RECIPES_BATCH)
    public static void loneCanvasesThatAreNotSquareTurnIntoTheirRotatedSize(GameTestHelper helper) {
        for (boolean glass : new boolean[]{false, true}) {
            for (CanvasType type : CanvasType.values()) {
                ItemCanvas item = (ItemCanvas) ItemCanvas.canvasItemFor(type, glass);
                TestCraftingInput lone = TestCraftingInput.of(1, 1, List.of(new ItemStack(item)));
                Optional<CraftingRecipe> recipe = findRecipe(helper, lone);
                if (type.isSquare()) {
                    helper.assertTrue(recipe.isEmpty(), "Expected a lone " + item + " not to craft anything");
                    continue;
                }
                CanvasType rotated = typeOfSize(item.getHeight() / 16, item.getWidth() / 16);
                helper.assertTrue(rotated != null && recipe.isPresent()
                                && recipe.get().assemble(lone, helper.getLevel().registryAccess()).is(ItemCanvas.canvasItemFor(rotated, glass)),
                        "Expected a lone " + item + " to turn into its rotated size");
                helper.assertTrue(inCanvasGroup(recipe.get(), ItemCanvas.canvasItemFor(rotated, glass)),
                        "Expected the rotation of " + item + " to be in the recipe book group of its result");

                ItemStack painted = new ItemStack(item);
                painted.getOrCreateTag().putString(ItemCanvas.TAG_CANVAS_ID, "rotation_canvas");
                painted.getOrCreateTag().putIntArray(ItemCanvas.TAG_PIXELS, emptyPixels(item.getWidth() * item.getHeight()));
                helper.assertTrue(findRecipe(helper, TestCraftingInput.of(1, 1, List.of(painted))).isEmpty(),
                        "Expected a painted " + item + " not to rotate");
            }
        }
        helper.succeed();
    }

    @PrefixGameTestTemplate(false)

    @GameTest(template = BASIC_TEMPLATE, batch = CANVAS_RECIPES_BATCH)
    public static void smallFreshCanvasesCraftBiggerCanvases(GameTestHelper helper) {
        for (CanvasRecipeSpec spec : SMALL_CANVAS_RECIPES) {
            CraftingRecipe recipe = requireCraftingRecipe(helper, spec.recipeId());
            TestCraftingInput grid = createFilledGrid(spec.width(), spec.height(), createFreshSmallCanvas());

            helper.assertTrue(recipe.matches(grid, helper.getLevel()), "Expected recipe to match for " + spec.recipeId());
            ItemStack result = recipe.assemble(grid, helper.getLevel().registryAccess());
            helper.assertTrue(result.is(spec.expectedResult()), "Expected " + spec.recipeId() + " result item");
        }

        helper.succeed();
    }

    @PrefixGameTestTemplate(false)

    @GameTest(template = BASIC_TEMPLATE, batch = CANVAS_RECIPES_BATCH)
    public static void smallFreshGlassCanvasesCraftBiggerCanvases(GameTestHelper helper) {
        ItemStack freshGlass = new ItemStack(Items.ITEM_CANVAS_GLASS.get());
        for (CanvasRecipeSpec spec : SMALL_GLASS_CANVAS_RECIPES) {
            CraftingRecipe recipe = requireCraftingRecipe(helper, spec.recipeId());
            TestCraftingInput grid = createFilledGrid(spec.width(), spec.height(), freshGlass);

            helper.assertTrue(recipe.matches(grid, helper.getLevel()), "Expected glass recipe to match for " + spec.recipeId());
            ItemStack result = recipe.assemble(grid, helper.getLevel().registryAccess());
            helper.assertTrue(result.is(spec.expectedResult()), "Expected " + spec.recipeId() + " result item");
        }

        helper.succeed();
    }

    @PrefixGameTestTemplate(false)

    @GameTest(template = BASIC_TEMPLATE, batch = CANVAS_RECIPES_BATCH)
    public static void glassCanvasCraftsFromGlassPaneAndSticks(GameTestHelper helper) {
        ResourceLocation recipeId = new ResourceLocation(MODID, "item_canvas_glass");
        CraftingRecipe recipe = requireCraftingRecipe(helper, recipeId);

        ItemStack stick = new ItemStack(net.minecraft.world.item.Items.STICK);
        ItemStack pane = new ItemStack(net.minecraft.world.item.Items.GLASS_PANE);
        List<ItemStack> stacks = new ArrayList<>(List.of(
                stick.copy(), stick.copy(), stick.copy(),
                stick.copy(), pane.copy(), stick.copy(),
                stick.copy(), stick.copy(), stick.copy()));
        TestCraftingInput grid = TestCraftingInput.of(3, 3, stacks);

        helper.assertTrue(recipe.matches(grid, helper.getLevel()), "Expected glass canvas recipe to match");
        ItemStack result = recipe.assemble(grid, helper.getLevel().registryAccess());
        helper.assertTrue(result.is(Items.ITEM_CANVAS_GLASS.get()), "Expected glass canvas result item");

        helper.succeed();
    }

    @PrefixGameTestTemplate(false)

    @GameTest(template = BASIC_TEMPLATE, batch = CANVAS_RECIPES_BATCH)
    public static void paintedCanvasesCannotBeUsedInFreshCanvasRecipes(GameTestHelper helper) {
        ItemStack paintedSmallCanvas = createPaintedSmallCanvas();
        helper.assertTrue(paintedSmallCanvas.getOrCreateTag().contains(ItemCanvas.TAG_PIXELS),
                "Expected painted test input to have canvas pixels");

        for (CanvasRecipeSpec spec : SMALL_CANVAS_RECIPES) {
            CraftingRecipe recipe = requireCraftingRecipe(helper, spec.recipeId());
            List<ItemStack> stacks = new ArrayList<>(spec.width() * spec.height());
            for (int i = 0; i < spec.width() * spec.height(); i++) {
                stacks.add(createFreshSmallCanvas());
            }
            stacks.set(0, paintedSmallCanvas.copy());
            TestCraftingInput grid = TestCraftingInput.of(spec.width(), spec.height(), stacks);

            helper.assertTrue(!recipe.matches(grid, helper.getLevel()), "Expected painted input to fail matching for " + spec.recipeId());
            helper.assertTrue(recipe.assemble(grid, helper.getLevel().registryAccess()).isEmpty(),
                    "Expected painted input to assemble empty for " + spec.recipeId());
        }

        helper.succeed();
    }

    @PrefixGameTestTemplate(false)

    @GameTest(template = BASIC_TEMPLATE, batch = CANVAS_RECIPES_BATCH)
    public static void foreignTaggedFreshCanvasesCanBeUsedInFreshCanvasRecipes(GameTestHelper helper) {
        ItemStack foreignTaggedSmallCanvas = createForeignTaggedFreshSmallCanvas();
        helper.assertTrue(!foreignTaggedSmallCanvas.getOrCreateTag().contains(ItemCanvas.TAG_PIXELS),
                "Expected foreign-tagged fresh canvas to remain fresh (no canvas pixels)");

        for (CanvasRecipeSpec spec : SMALL_CANVAS_RECIPES) {
            CraftingRecipe recipe = requireCraftingRecipe(helper, spec.recipeId());
            TestCraftingInput grid = createFilledGrid(spec.width(), spec.height(), foreignTaggedSmallCanvas);

            helper.assertTrue(recipe.matches(grid, helper.getLevel()),
                    "Expected foreign-tagged fresh input to match for " + spec.recipeId());
            ItemStack result = recipe.assemble(grid, helper.getLevel().registryAccess());
            helper.assertTrue(result.is(spec.expectedResult()),
                    "Expected foreign-tagged fresh input to craft expected result for " + spec.recipeId());
        }

        helper.succeed();
    }
}
