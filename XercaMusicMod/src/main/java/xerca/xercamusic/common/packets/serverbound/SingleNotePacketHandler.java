package xerca.xercamusic.common.packets.serverbound;

import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import xerca.xercamusic.common.block.BlockInstrument;
import xerca.xercamusic.common.item.IItemInstrument;
import xerca.xercamusic.common.packets.clientbound.SingleNoteClientPacket;

import java.util.Collection;

import static xerca.xercamusic.common.Mod.sendToClient;

public class SingleNotePacketHandler implements ServerPlayNetworking.PlayPayloadHandler<SingleNotePacket> {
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
        Collection<ServerPlayer> players = PlayerLookup.around((ServerLevel) pl.level(), pl.position(), msg.isStop() ? STOP_RELAY_RADIUS : RELAY_RADIUS);
        SingleNoteClientPacket packet = new SingleNoteClientPacket(msg.note(), msg.instrumentItem(), pl, msg.isStop(), volume);
        for (ServerPlayer player : players) {
            sendToClient(player, packet);
        }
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

    @Override
    public void receive(SingleNotePacket packet, ServerPlayNetworking.Context context) {
        context.server().execute(() -> processMessage(packet, context.player()));
    }
}
