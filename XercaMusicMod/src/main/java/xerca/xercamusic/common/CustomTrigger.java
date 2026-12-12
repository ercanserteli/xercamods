package xerca.xercamusic.common;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.advancements.triggers.SimpleCriterionTrigger;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.loot.predicates.LootItemCondition;

import java.util.Optional;

public class CustomTrigger extends SimpleCriterionTrigger<CustomTrigger.TriggerInstance> {
    CustomTrigger() {
        super();
    }

    public void trigger(ServerPlayer player) {
        super.trigger(player, p -> true);
    }

    @Override
    public Codec<TriggerInstance> codec() {
        return TriggerInstance.CODEC;
    }

    public record TriggerInstance(
            Optional<Holder<LootItemCondition>> player) implements SimpleCriterionTrigger.SimpleInstance {
        public static final Codec<TriggerInstance> CODEC = RecordCodecBuilder.create(
                instance -> instance.group(Codec.optionalField("player", LootItemCondition.CODEC, false)
                        .forGetter(TriggerInstance::player)
                ).apply(instance, TriggerInstance::new)
        );
    }
}