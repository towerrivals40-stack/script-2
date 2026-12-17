package com.example.chaosmod;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class ChaosMod implements ModInitializer {
    private static final double BOOM_RADIUS = 6.0;
    private static final float BOOM_DAMAGE = 10.0f; // 5 hearts (armor reduces it normally)

    private static final String[] ARABIC_SCREAMS = {
            "يا ساتر!", "يا لهوي!", "خلاص خلاص!", "حاسب!", "يا حبيبي!",
            "أنا أنفجر!", "وداعاً يا عالم!", "مش معقول!", "يا فرحتي!", "أيش هذا!",
            "لا لا لا لا!", "ما لحقت أقول شي!"
    };

    private final Map<UUID, Long> goatCooldown = new HashMap<>();

    @Override
    public void onInitialize() {
        ModContent.init();

        // Villager death -> harmless-to-blocks explosion; chicken death -> golden apple drop
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (!(entity.level() instanceof ServerLevel level)) return;
            if (entity.getType() == EntityType.VILLAGER) {
                villagerBoom(level, entity);
            } else if (RainbowChicken.isRainbow(entity)) {
                RainbowChicken.onDeath(level, entity);
            }
        });

        // Goat rams player -> LOUD laugh
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> {
            if (entity instanceof ServerPlayer player
                    && source.getDirectEntity() != null
                    && source.getDirectEntity().getType() == EntityType.GOAT
                    && player.level() instanceof ServerLevel level) {
                long now = level.getGameTime();
                Long last = goatCooldown.get(player.getUUID());
                if (last == null || now - last > 60) {
                    goatCooldown.put(player.getUUID(), now);
                    // Minecraft caps one sound at gain 1.0, so layer it 3x to be "very loud"
                    for (int i = 0; i < 3; i++) {
                        level.playSound(null, player.getX(), player.getY(), player.getZ(),
                                ModContent.GOAT_LAUGH, SoundSource.HOSTILE, 4.0f, 1.0f);
                    }
                }
            }
            return true;
        });

        ServerTickEvents.END_SERVER_TICK.register(RainbowChicken::tick);
        ServerEntityEvents.ENTITY_LOAD.register(RainbowChicken::onLoad);
        UseEntityCallback.EVENT.register(RainbowChicken::onUse);
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            RainbowChicken.reset();
            goatCooldown.clear();
        });
    }

    private void villagerBoom(ServerLevel level, Entity villager) {
        double x = villager.getX();
        double y = villager.getY(0.5);
        double z = villager.getZ();

        // Manual "explosion": only visuals + damage to players. No block damage, no mob damage.
        level.playSound(null, x, y, z, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS, 4.0f, 1.0f);
        level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, x, y, z, 1, 0, 0, 0, 0);

        DamageSource src = level.damageSources().explosion(villager, null);
        String phrase = ARABIC_SCREAMS[level.getRandom().nextInt(ARABIC_SCREAMS.length)];
        Component msg = Component.literal("<Житель> ")
                .append(Component.literal(phrase).withStyle(ChatFormatting.RED, ChatFormatting.BOLD));

        for (ServerPlayer p : level.players()) {
            double d2 = p.distanceToSqr(x, y, z);
            if (d2 <= BOOM_RADIUS * BOOM_RADIUS && !p.isSpectator()) {
                p.hurtServer(level, src, BOOM_DAMAGE);
            }
            if (d2 <= 48 * 48) {
                p.sendSystemMessage(msg);
                p.displayClientMessage(msg, true);
            }
        }
    }
}
