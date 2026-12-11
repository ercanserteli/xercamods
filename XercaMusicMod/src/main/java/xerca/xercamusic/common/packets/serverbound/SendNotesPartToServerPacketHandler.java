package xerca.xercamusic.common.packets.serverbound;

import net.neoforged.neoforge.network.handling.IPayloadContext;
import xerca.xercamusic.common.MusicManager;

public class SendNotesPartToServerPacketHandler {
    public static void handle(SendNotesPartToServerPacket packet, IPayloadContext context) {
        context.enqueueWork(() -> MusicManager.addNotesPart(packet, context.player().getUUID()));
    }
}
