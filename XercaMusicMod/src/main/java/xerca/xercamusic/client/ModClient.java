package xerca.xercamusic.client;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.minecraft.client.Minecraft;
import net.minecraft.client.core.registries.BuiltInClientRegistries;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderers;
import net.minecraft.client.renderer.entity.EntityRenderers;
import net.minecraft.core.BlockPos;
import net.minecraft.core.WritableRegistry;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;
import xerca.xercamusic.common.Mod;
import xerca.xercamusic.common.SoundEvents;
import xerca.xercamusic.common.entity.Entities;
import xerca.xercamusic.common.item.IItemInstrument;
import xerca.xercamusic.common.item.ItemMusicSheet;
import xerca.xercamusic.common.item.Items;
import xerca.xercamusic.common.packets.clientbound.*;
import xerca.xercamusic.common.packets.serverbound.MusicEndedPacket;
import xerca.xercamusic.common.tile_entity.BlockEntities;

import java.util.UUID;

@Environment(EnvType.CLIENT)
public class ModClient implements ClientModInitializer {

    public static void showMusicGui() {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player != null) {
            ItemStack heldItem = player.getMainHandItem();
            if (!heldItem.isEmpty() && heldItem.getItem() instanceof ItemMusicSheet) {
                player.playSound(SoundEvents.OPEN_SCROLL, 1.0f, 0.8f + player.level().getRandom().nextFloat() * 0.4f);
                UUID id = heldItem.get(Items.SHEET_ID);
                int version = heldItem.getOrDefault(Items.SHEET_VERSION, -1);
                if (id != null && version >= 0) {
                    MusicManagerClient.checkMusicDataAndRun(id, version, () -> {
                        // The player may have selected another sheet or opened another screen while the notes were loading, and saves go to the held one
                        ItemStack currentItem = player.getMainHandItem();
                        if (id.equals(currentItem.get(Items.SHEET_ID)) && Minecraft.getInstance().gui.screen() == null) {
                            Minecraft.getInstance().gui.setScreen(new GuiMusicSheet(player, currentItem, Component.translatable("item.xercamusic.music_sheet")));
                        }
                    });
                } else {
                    Minecraft.getInstance().gui.setScreen(new GuiMusicSheet(player, heldItem, Component.translatable("item.xercamusic.music_sheet")));
                }
            }
        }
    }

    public static void showInstrumentGui(InteractionHand hand) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player != null) {
            ItemStack heldItem = player.getItemInHand(hand);
            if (!heldItem.isEmpty() && heldItem.getItem() instanceof IItemInstrument iItemInstrument) {
                Minecraft.getInstance().gui.setScreen(new GuiInstrument(player, iItemInstrument, Component.translatable("item.xercamusic.instrument_gui"), null));
            }
        }
    }

    public static void showInstrumentGui(IItemInstrument instrument, BlockPos blockInsPos) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player != null) {
            Minecraft.getInstance().gui.setScreen(new GuiInstrument(player, instrument, Component.translatable("item.xercamusic.instrument_gui"), blockInsPos));
        }
    }

    public static NoteSound playNote(SoundEvent event, double x, double y, double z, float volume, float pitch, int lengthTicks) {
        return playNote(event, x, y, z, SoundSource.PLAYERS, volume, pitch, lengthTicks);
    }

    public static NoteSound playNote(SoundEvent event, double x, double y, double z, float volume, float pitch) {
        return playNote(event, x, y, z, SoundSource.PLAYERS, volume, pitch, -1);
    }

    public static NoteSound playNote(SoundEvent event, double x, double y, double z, SoundSource category, float volume, float pitch, int lengthTicks) {
        NoteSound sound = new NoteSound(event, category, (float) x, (float) y, (float) z, volume, pitch, lengthTicks);
        Minecraft.getInstance().getSoundManager().play(sound);
        return sound;
    }

    // The engine gives every sound a channel, even one too far away to hear, so a note out of range is not played
    public static @Nullable NoteSound playNoteInRange(SoundEvent event, double x, double y, double z, SoundSource category, float volume, float pitch, int lengthTicks) {
        Minecraft minecraft = Minecraft.getInstance();
        NoteSound sound = new NoteSound(event, category, (float) x, (float) y, (float) z, volume, pitch, lengthTicks);
        if (!sound.resolveAndSelectSound(minecraft.getSoundManager())) {
            return null;
        }
        float range = Math.max(volume, 1.0f) * sound.getSound().getAttenuationDistance();
        if (minecraft.gameRenderer.mainCamera().position().distanceToSqr(x, y, z) > range * range) {
            return null;
        }
        minecraft.getSoundManager().play(sound);
        return sound;
    }

    public static void endMusic(int spiritID, int playerID) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player != null && playerID == player.getId()) {
            MusicEndedPacket pack = new MusicEndedPacket(spiritID);
            sendToServer(pack);
        }
    }

    public static void sendToServer(CustomPacketPayload packet) {
        ClientPlayNetworking.send(packet);
    }

    // Local feedback goes in as a client message, since server system messages are dropped while chat is hidden
    public static void showClientMessage(Component message) {
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.gui.hud.getChat().addClientSystemMessage(message);
        minecraft.getNarrator().saySystemQueued(message);
    }

    @Override
    public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(MidiHandler::warmUp);
        EntityRenderers.register(BuiltInClientRegistries.ENTITY_RENDERER, Entities.MUSIC_SPIRIT, new RenderNothingFactory());
        BlockEntityRenderers.register((WritableRegistry<BlockEntityRendererProvider<?, ?>>) BuiltInClientRegistries.BLOCK_ENTITY_RENDERER,
                BlockEntities.MUSIC_BOX, MusicBoxRenderer::new);

        ClientPlayNetworking.registerGlobalReceiver(ExportMusicPacket.PACKET_ID, new ExportMusicPacketHandler());
        ClientPlayNetworking.registerGlobalReceiver(ImportMusicPacket.PACKET_ID, new ImportMusicPacketHandler());
        ClientPlayNetworking.registerGlobalReceiver(MusicBoxUpdatePacket.PACKET_ID, new MusicBoxUpdatePacketHandler());
        ClientPlayNetworking.registerGlobalReceiver(MusicDataResponsePacket.PACKET_ID, new MusicDataResponsePacketHandler());
        ClientPlayNetworking.registerGlobalReceiver(SingleNoteClientPacket.PACKET_ID, new SingleNoteClientPacketHandler());
        ClientPlayNetworking.registerGlobalReceiver(TripleNoteClientPacket.PACKET_ID, new TripleNoteClientPacketHandler());

        ClientPlayConnectionEvents.JOIN.register((ClientPacketListener handler, PacketSender sender, Minecraft client) -> {
            Mod.LOGGER.debug("ClientPacketListener Join Event");
            MusicManagerClient.load();
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> SingleNoteClientPacketHandler.clear());
    }
}
