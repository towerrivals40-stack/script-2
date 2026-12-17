package com.example.chaosmod;

import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.ServerScoreboard;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.PlayerTeam;

import java.util.*;

/** Everything about the rainbow chicken. A "rainbow chicken" = vanilla chicken with 40 max health (20 hearts). */
public final class RainbowChicken {
    private static final float SPAWN_CHANCE = 0.25f;
    private static final int SHOW_TICKS = 20 * 20;
    private static final float RAINBOW_HEALTH = 40.0f; // 20 hearts

    private static final Identifier NO_MOVE = ModContent.id("show_no_move");
    private static final Identifier NO_JUMP = ModContent.id("show_no_jump");
    private static final ChatFormatting[] COLORS = {
            ChatFormatting.RED, ChatFormatting.GOLD, ChatFormatting.YELLOW, ChatFormatting.GREEN,
            ChatFormatting.AQUA, ChatFormatting.BLUE, ChatFormatting.LIGHT_PURPLE
    };

    private static final class Show {
        ServerLevel level;
        UUID player;
        UUID chicken;
        double x, y, z;
        int ticks;
    }

    private static final Map<UUID, Show> SHOWS = new HashMap<>();
    private static final Set<UUID> SLEPT = new HashSet<>();
    private static final Map<UUID, Animal> TRACKED = new HashMap<>();
    private static final List<Animal> PENDING_BABIES = new ArrayList<>();
    private static final PlayerTeam[] TEAMS = new PlayerTeam[COLORS.length];

    private RainbowChicken() {}

    public static void reset() {
        SHOWS.clear();
        SLEPT.clear();
        TRACKED.clear();
        PENDING_BABIES.clear();
        Arrays.fill(TEAMS, null);
    }

    public static boolean isRainbow(Entity e) {
        return e.getType() == EntityType.CHICKEN && e instanceof LivingEntity le && le.getMaxHealth() > 30.0f;
    }

    private static void makeRainbow(Animal c) {
        AttributeInstance hp = c.getAttribute(Attributes.MAX_HEALTH);
        if (hp != null) hp.setBaseValue(RAINBOW_HEALTH);
        c.setHealth(RAINBOW_HEALTH);
        c.setGlowingTag(true);
        c.setCustomName(rainbowName(0));
        c.setCustomNameVisible(true);
        c.setPersistenceRequired();
        TRACKED.put(c.getUUID(), c);
    }

    private static Component rainbowName(int phase) {
        String text = "Радужная курица";
        MutableComponent out = Component.empty();
        for (int i = 0; i < text.length(); i++) {
            float hue = ((phase * 3 + i * 6) % 100) / 100.0f;
            int rgb = Mth.hsvToRgb(hue, 1.0f, 1.0f) & 0xFFFFFF;
            out.append(Component.literal(String.valueOf(text.charAt(i))).withStyle(Style.EMPTY.withColor(rgb)));
        }
        return out;
    }

    private static PlayerTeam team(ServerScoreboard sb, int i) {
        if (TEAMS[i] == null) {
            String name = "chaos_rainbow_" + i;
            PlayerTeam t = sb.getPlayerTeam(name);
            if (t == null) t = sb.addPlayerTeam(name);
            t.setColor(COLORS[i]);
            TEAMS[i] = t;
        }
        return TEAMS[i];
    }

    // ------------------------------------------------------------------ events

    public static void onLoad(Entity e, ServerLevel level) {
        if (e.getType() != EntityType.CHICKEN || !(e instanceof Animal a)) return;
        if (a.isBaby() && a.getAge() <= -23900) {
            PENDING_BABIES.add(a); // maybe a rainbow baby: decide next tick
        } else if (isRainbow(a)) {
            TRACKED.put(a.getUUID(), a);
        }
    }

    public static void onDeath(ServerLevel level, Entity chicken) {
        TRACKED.remove(chicken.getUUID());
        ItemEntity drop = new ItemEntity(level, chicken.getX(), chicken.getY() + 0.3, chicken.getZ(),
                new ItemStack(ModContent.CHICKEN_GOLDEN_APPLE));
        level.addFreshEntity(drop);
    }

    /** Feed colored blocks to a rainbow chicken to breed it. */
    public static InteractionResult onUse(Player player, Level world, InteractionHand hand, Entity entity,
                                          EntityHitResult hit) {
        if (world.isClientSide() || !isRainbow(entity) || !(entity instanceof Animal c)) return InteractionResult.PASS;
        ItemStack stack = player.getItemInHand(hand);
        if (!isColorBlock(stack) || c.isBaby() || c.isInLove() || c.getAge() != 0) return InteractionResult.PASS;
        if (!player.getAbilities().instabuild) stack.shrink(1);
        c.setInLove(player);
        return InteractionResult.SUCCESS;
    }

    private static boolean isColorBlock(ItemStack stack) {
        if (stack.isEmpty()) return false;
        String path = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
        return path.endsWith("_wool") || path.endsWith("_concrete") || path.endsWith("_concrete_powder")
                || path.endsWith("_terracotta") || path.endsWith("_stained_glass");
    }

    // ------------------------------------------------------------------ main tick

    public static void tick(MinecraftServer server) {
        int tick = server.getTickCount();

        // 1) detect "slept through the night and woke up"
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            UUID id = p.getUUID();
            if (p.isSleepingLongEnough()) {
                SLEPT.add(id);
            } else if (!p.isSleeping() && SLEPT.remove(id)) {
                if (!SHOWS.containsKey(id) && p.getRandom().nextFloat() < SPAWN_CHANCE) {
                    startShow(p);
                }
            }
        }

        // 2) running shows
        Iterator<Show> it = SHOWS.values().iterator();
        while (it.hasNext()) {
            if (!tickShow(server, it.next())) it.remove();
        }

        // 3) rainbow babies born from rainbow parents
        if (!PENDING_BABIES.isEmpty()) {
            for (Animal baby : PENDING_BABIES) {
                if (baby.isRemoved() || !(baby.level() instanceof ServerLevel lvl)) continue;
                boolean nearRainbow = !lvl.getEntitiesOfClass(Animal.class, baby.getBoundingBox().inflate(4.0),
                        o -> o != baby && isRainbow(o)).isEmpty();
                if (nearRainbow) makeRainbow(baby);
            }
            PENDING_BABIES.clear();
        }

        // 4) rainbow colors + eggs
        if (!TRACKED.isEmpty()) {
            int phase = tick / 4;
            ServerScoreboard sb = server.getScoreboard();
            PlayerTeam team = team(sb, phase % COLORS.length);
            Iterator<Animal> ci = TRACKED.values().iterator();
            while (ci.hasNext()) {
                Animal c = ci.next();
                if (c.isRemoved()) { ci.remove(); continue; }
                if (tick % 4 == 0) {
                    sb.addPlayerToTeam(c.getScoreboardName(), team);
                    c.setCustomName(rainbowName(phase));
                }
                if (!c.isBaby() && c.level() instanceof ServerLevel lvl && c.getRandom().nextInt(3000) == 0) {
                    ItemStack egg = new ItemStack(ModContent.EGGS[c.getRandom().nextInt(ModContent.EGGS.length)]);
                    c.spawnAtLocation(lvl, egg);
                }
            }
        }
    }

    // ------------------------------------------------------------------ the show

    private static void startShow(ServerPlayer p) {
        if (!(p.level() instanceof ServerLevel level)) return;
        Animal c = EntityType.CHICKEN.create(level, EntitySpawnReason.EVENT);
        if (c == null) return;

        Vec3 look = p.getLookAngle();
        double dx = look.x, dz = look.z;
        double len = Math.sqrt(dx * dx + dz * dz);
        if (len < 0.01) { dx = 0; dz = 1; len = 1; }
        Show s = new Show();
        s.level = level;
        s.player = p.getUUID();
        s.x = p.getX() + dx / len * 2.5;
        s.y = p.getY();
        s.z = p.getZ() + dz / len * 2.5;

        c.snapTo(s.x, s.y, s.z, 0f, 0f);
        c.setNoAi(true);
        c.setInvulnerable(true);
        makeRainbow(c);
        level.addFreshEntity(c);
        s.chicken = c.getUUID();

        // freeze the player
        AttributeInstance speed = p.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed != null) {
            speed.addOrUpdateTransientModifier(new AttributeModifier(NO_MOVE, -1.0, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        }
        AttributeInstance jump = p.getAttribute(Attributes.JUMP_STRENGTH);
        if (jump != null) {
            jump.addOrUpdateTransientModifier(new AttributeModifier(NO_JUMP, -1.0, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        }

        // random song, loud (layered because one sound is capped at gain 1.0)
        SoundEvent song = ModContent.CHICKEN_SONGS[level.getRandom().nextInt(ModContent.CHICKEN_SONGS.length)];
        for (int i = 0; i < 3; i++) {
            level.playSound(null, s.x, s.y, s.z, song, SoundSource.RECORDS, 4.0f, 1.0f);
        }
        p.sendSystemMessage(Component.literal("Радужная курица смотрит тебе в душу и поёт! Слушай 20 секунд...")
                .withStyle(ChatFormatting.LIGHT_PURPLE));

        SHOWS.put(s.player, s);
    }

    /** @return false when the show is over */
    private static boolean tickShow(MinecraftServer server, Show s) {
        ServerPlayer p = server.getPlayerList().getPlayer(s.player);
        Entity e = s.level.getEntity(s.chicken);
        boolean broken = p == null || !p.isAlive() || p.level() != s.level || e == null || !e.isAlive();
        if (broken) {
            endShow(p, e, false);
            return false;
        }
        Animal c = (Animal) e;
        s.ticks++;
        int left = SHOW_TICKS - s.ticks;

        // stare into the player's soul: stand still, look straight at the player
        double ddx = p.getX() - c.getX();
        double ddz = p.getZ() - c.getZ();
        double ddy = p.getEyeY() - c.getEyeY();
        float yaw = (float) (Math.toDegrees(Math.atan2(ddz, ddx)) - 90.0);
        float pitch = (float) -Math.toDegrees(Math.atan2(ddy, Math.sqrt(ddx * ddx + ddz * ddz)));
        c.setYRot(yaw);
        c.setXRot(pitch);
        c.setYHeadRot(yaw);
        c.setYBodyRot(yaw);

        if (s.ticks % 6 == 0) {
            s.level.sendParticles(ParticleTypes.NOTE, c.getX(), c.getY() + 1.1, c.getZ(), 1, 0.3, 0.2, 0.3, 1.0);
        }
        if (s.ticks % 4 == 0) {
            int secs = (int) Math.ceil(left / 20.0);
            p.displayClientMessage(Component.literal("Слушай курицу! Осталось: " + secs + " сек")
                    .withStyle(ChatFormatting.LIGHT_PURPLE, ChatFormatting.BOLD), true);
        }

        if (left <= 0) {
            endShow(p, c, true);
            return false;
        }
        return true;
    }

    private static void endShow(ServerPlayer p, Entity e, boolean announce) {
        if (p != null) {
            AttributeInstance speed = p.getAttribute(Attributes.MOVEMENT_SPEED);
            if (speed != null) speed.removeModifier(NO_MOVE);
            AttributeInstance jump = p.getAttribute(Attributes.JUMP_STRENGTH);
            if (jump != null) jump.removeModifier(NO_JUMP);
            if (announce) {
                p.sendSystemMessage(Component.literal("Концерт окончен. Теперь курицу можно убить!")
                        .withStyle(ChatFormatting.GREEN));
            }
        }
        if (e instanceof Animal c && c.isAlive()) {
            c.setNoAi(false);
            c.setNoGravity(false);
            c.setInvulnerable(false);
        }
    }
}
