package xerca.xercamusic.common.packets.serverbound;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import xerca.xercamusic.common.MusicManager;

public class SendNotesPartToServerPacketHandler implements ServerPlayNetworking.PlayPayloadHandler<SendNotesPartToServerPacket> {
    @Override
    public void receive(SendNotesPartToServerPacket packet, ServerPlayNetworking.Context context) {
        context.server().execute(() -> MusicManager.addNotesPart(packet, context.player().getUUID()));
    }
}
