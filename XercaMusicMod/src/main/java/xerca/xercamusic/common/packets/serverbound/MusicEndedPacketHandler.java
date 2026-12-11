package xerca.xercamusic.common.packets.serverbound;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import xerca.xercamusic.common.entity.EntityMusicSpirit;

public class MusicEndedPacketHandler {
    private static void processMessage(MusicEndedPacket msg, ServerPlayer pl) {
        Entity ent = pl.level().getEntity(msg.playerId());
        // Only the performer's own playback decides when the song is over, since listeners may have started it earlier
        if (ent instanceof EntityMusicSpirit spirit && pl.equals(spirit.getBody())) {
            spirit.setPlaying(false);
        }
    }

    public static void handle(MusicEndedPacket packet, IPayloadContext context) {
        context.enqueueWork(() -> processMessage(packet, (ServerPlayer) context.player()));
    }
}
