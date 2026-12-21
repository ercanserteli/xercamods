package xerca.xercatools.client;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientEntityEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.particle.v1.ParticleProviderRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.core.registries.BuiltInClientRegistries;
import net.minecraft.client.renderer.entity.EntityRenderers;
import net.minecraft.core.Registry;
import xerca.xercatools.Mod;
import xerca.xercatools.entity.EntityGrabHook;
import xerca.xercatools.packet.ConfettiParticlePacket;
import xerca.xercatools.packet.ConfettiParticlePacketHandler;

@Environment(EnvType.CLIENT)
public final class ModClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        EntityRenderers.register(BuiltInClientRegistries.ENTITY_RENDERER, Mod.HOOK, RenderGrabHook::new);
        EntityRenderers.register(BuiltInClientRegistries.ENTITY_RENDERER, Mod.HEALTH_ORB, RenderHealthOrb::new);
        EntityRenderers.register(BuiltInClientRegistries.ENTITY_RENDERER, Mod.ENTITY_CONFETTI_BALL, new RenderConfettiBallFactory());
        ClientPlayNetworking.registerGlobalReceiver(ConfettiParticlePacket.PACKET_ID, new ConfettiParticlePacketHandler());
        ParticleProviderRegistry.getInstance().register(Mod.CONFETTI_PARTICLE, ConfettiParticle.Provider::new);
        ClientEntityEvents.ENTITY_LOAD.register((entity, world) -> {
            if (entity instanceof EntityGrabHook hook) {
                Minecraft.getInstance().getSoundManager().queueTickingSound(new HookSound(hook));
            }
        });

        // Custom item model properties (Client Items system replaces ItemProperties / model overrides).
        Registry.register(BuiltInClientRegistries.RANGE_SELECT_ITEM_MODEL_PROPERTY_TYPE, PullProperty.ID, PullProperty.MAP_CODEC);
        Registry.register(BuiltInClientRegistries.CONDITIONAL_ITEM_MODEL_PROPERTY_TYPE, CastProperty.ID, CastProperty.MAP_CODEC);
    }
}
