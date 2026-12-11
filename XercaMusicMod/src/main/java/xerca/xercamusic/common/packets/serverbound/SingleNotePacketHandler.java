package xerca.xercamusic.common.packets.serverbound;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import xerca.xercamusic.common.block.BlockInstrument;
import xerca.xercamusic.common.item.IItemInstrument;
import xerca.xercamusic.common.packets.clientbound.SingleNoteClientPacket;

public class SingleNotePacketHandler {
    // The attenuation distance of the instrument sounds, which sheet performances are heard from too
    private static final double RELAY_RADIUS = 48.0D;
    // Wider than the relay, so a listener who walked out of it while a note sounded still hears it end
    private static final double STOP_RELAY_RADIUS = 64.0D;
    // A placed instrument's GUI stays open while its player walks around it
    private static final double MAX_BLOCK_DISTANCE = 8.0D;

    private static void processMessage(SingleNotePacket msg, ServerPlayer pl) {
        if (msg.note() < IItemInstrument.MIN_NOTE || msg.note() > IItemInstrument.MAX_NOTE) {
            return;
        }
        // A release must still go out after the instrument is put away, so only a new note needs one in use
        if (!msg.isStop() && (!Float.isFinite(msg.volume()) || !isPlaying(pl, msg))) {
            return;
        }
        float volume = Float.isFinite(msg.volume()) ? Math.clamp(msg.volume(), 0.0f, 1.0f) : 1.0f;
        SingleNoteClientPacket packet = new SingleNoteClientPacket(msg.note(), msg.instrumentItem(), pl, msg.isStop(), volume);
        double radius = msg.isStop() ? STOP_RELAY_RADIUS : RELAY_RADIUS;
        PacketDistributor.sendToPlayersNear((ServerLevel) pl.level(), null, pl.getX(), pl.getY(), pl.getZ(), radius, packet);
    }

    private static boolean isPlaying(ServerPlayer pl, SingleNotePacket msg) {
        BlockPos pos = msg.blockPos();
        if (pos == null) {
            return pl.getMainHandItem().getItem() == msg.instrumentItem() || pl.getOffhandItem().getItem() == msg.instrumentItem();
        }
        return pos.distToCenterSqr(pl.position()) <= MAX_BLOCK_DISTANCE * MAX_BLOCK_DISTANCE
                && pl.level().isLoaded(pos)
                && pl.level().getBlockState(pos).getBlock() instanceof BlockInstrument block
                && block.getItemInstrument() == msg.instrumentItem();
    }

    public static void handle(SingleNotePacket packet, IPayloadContext context) {
        context.enqueueWork(() -> processMessage(packet, (ServerPlayer) context.player()));
    }
}
