package xerca.xercamusic.common.tile_entity;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Vec3i;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import xerca.xercamusic.client.ModClient;
import xerca.xercamusic.common.Mod;
import xerca.xercamusic.common.SoundEvents;
import xerca.xercamusic.common.block.BlockInstrument;
import xerca.xercamusic.common.block.BlockMetronome;
import xerca.xercamusic.common.item.IItemInstrument;
import xerca.xercamusic.common.item.ItemMusicSheet;
import xerca.xercamusic.common.item.Items;

import java.util.List;

import static xerca.xercamusic.common.Mod.onlyCallOnClient;

public class TileEntityMetronome extends BlockEntity {
    private static final Vec3i HALF_RANGE = new Vec3i(8, 2, 8);
    private static final int BLOCK_INSTRUMENT_RANGE = 2;
    // Only in the update tag, so a client that starts tracking a powered metronome clicks in step with the others
    private static final String KEY_POWER_START = "power_start";

    private int age;
    private boolean oldPoweredState;
    private int countDown;
    // The game time power came on, or -1; a client uses it once, when it first sees the metronome powered
    private long powerStartTime = -1;

    public TileEntityMetronome(BlockPos blockPos, BlockState blockState) {
        super(BlockEntities.METRONOME, blockPos, blockState);
    }

    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    public static void tick(Level level, TileEntityMetronome metronome) {
        BlockState state = metronome.getBlockState();
        boolean powered = state.getValue(BlockMetronome.POWERED);
        if (powered) {
            if (!metronome.oldPoweredState) {
                metronome.age = 0;
                metronome.countDown = 0;
                if (!level.isClientSide()) {
                    metronome.powerStartTime = level.getGameTime();
                } else if (metronome.powerStartTime >= 0) {
                    metronome.age = Math.clamp(level.getGameTime() - metronome.powerStartTime, 0, Integer.MAX_VALUE);
                    metronome.powerStartTime = -1;
                }
            }

            final int bps = Math.max(state.getValue(BlockMetronome.BPS), 1);
            // Clicks on the first tick of every other beat, so tempos that do not divide 40 ticks do not drift; faster ones pass several in a tick
            int clicks = metronome.age == 0 ? 1 : (int) ((long) metronome.age * bps / 40 - (long) (metronome.age - 1) * bps / 40);
            if (clicks > 0) {
                if (level.isClientSide()) {// note: doesn't work if this function is only called in server
                    try {
                        onlyCallOnClient(() -> () ->
                                ModClient.playNote(SoundEvents.TICK, metronome.worldPosition.getX(), metronome.worldPosition.getY(), metronome.worldPosition.getZ(), SoundSource.BLOCKS, 1.0f, 0.9f + level.getRandom().nextFloat() * 0.1f, (byte) -1));
                    } catch (Exception e) {
                        Mod.LOGGER.error("Error playing metronome note", e);
                    }

                    level.addParticle(ParticleTypes.NOTE, metronome.worldPosition.getX() + 0.5D, metronome.worldPosition.getY() + 1.2D, metronome.worldPosition.getZ() + 0.5D, 0.0D, 0.0D, 0.0D);
                } else {
                    // Server side
                    if (metronome.countDown <= 3 && metronome.countDown + clicks > 3) {
                        List<Player> players = level.getEntitiesOfClass(Player.class, new AABB(Vec3.atCenterOf(metronome.worldPosition.subtract(HALF_RANGE)), Vec3.atCenterOf(metronome.worldPosition.offset(HALF_RANGE))));
                        for (Player player : players) {
                            ItemStack mainStack = player.getMainHandItem();
                            ItemStack offStack = player.getOffhandItem();
                            if (mainStack.getItem() instanceof IItemInstrument && isSheetWithBps(offStack, bps)) {
                                IItemInstrument.playMusic(level, player, false);
                            } else if (isSheetWithBps(mainStack, bps) && !(offStack.getItem() instanceof IItemInstrument)) {
                                playClosestBlockInstrument(level, player);
                            }
                        }
                    }
                }

                metronome.countDown += clicks;
            }

            metronome.oldPoweredState = true;
            metronome.age++;
        } else {
            metronome.oldPoweredState = false;
            metronome.powerStartTime = -1;
        }
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = super.getUpdateTag(registries);
        if (oldPoweredState) {
            tag.putLong(KEY_POWER_START, powerStartTime);
        }
        return tag;
    }

    @Override
    protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        powerStartTime = input.getLongOr(KEY_POWER_START, -1L);
    }

    private static boolean isSheetWithBps(ItemStack stack, int bps) {
        return stack.getItem() instanceof ItemMusicSheet && stack.getOrDefault(Items.SHEET_BPS, (byte) 0) == bps;
    }

    private static void playClosestBlockInstrument(Level level, Player player) {
        BlockPos origin = player.blockPosition();
        double closestDistSqr = BLOCK_INSTRUMENT_RANGE * BLOCK_INSTRUMENT_RANGE;
        BlockPos closestPos = null;
        BlockInstrument closest = null;
        for (BlockPos pos : BlockPos.betweenClosed(origin.offset(-BLOCK_INSTRUMENT_RANGE, -BLOCK_INSTRUMENT_RANGE, -BLOCK_INSTRUMENT_RANGE),
                origin.offset(BLOCK_INSTRUMENT_RANGE, BLOCK_INSTRUMENT_RANGE, BLOCK_INSTRUMENT_RANGE))) {
            double distSqr = Vec3.atBottomCenterOf(pos).distanceToSqr(player.position());
            if (distSqr <= closestDistSqr && level.getBlockState(pos).getBlock() instanceof BlockInstrument instrument) {
                closestDistSqr = distSqr;
                closestPos = pos.immutable();
                closest = instrument;
            }
        }
        if (closest != null && closestPos != null) {
            closest.playMusic(level, player, closestPos, false);
        }
    }
}
