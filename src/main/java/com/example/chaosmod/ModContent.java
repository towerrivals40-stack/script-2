package com.example.chaosmod;

import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;

public final class ModContent {
    public static final String MODID = "chaosmod";
    public static final String[] EGG_COLORS = {"red", "orange", "yellow", "green", "blue", "purple"};

    public static SoundEvent GOAT_LAUGH;
    public static final SoundEvent[] CHICKEN_SONGS = new SoundEvent[10];
    public static Item CHICKEN_GOLDEN_APPLE;
    public static final Item[] EGGS = new Item[EGG_COLORS.length];

    private ModContent() {}

    public static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(MODID, path);
    }

    private static SoundEvent sound(String name) {
        Identifier id = id(name);
        return Registry.register(BuiltInRegistries.SOUND_EVENT, id, SoundEvent.createVariableRangeEvent(id));
    }

    private static Item item(String name, Item.Properties props) {
        ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, id(name));
        return Registry.register(BuiltInRegistries.ITEM, key, new Item(props.setId(key)));
    }

    public static void init() {
        GOAT_LAUGH = sound("goat_laugh");
        for (int i = 0; i < CHICKEN_SONGS.length; i++) {
            CHICKEN_SONGS[i] = sound("chicken_song_" + (i + 1));
        }

        // Full hunger bar, no direct healing (no regeneration effect).
        FoodProperties food = new FoodProperties.Builder()
                .nutrition(20)
                .saturationModifier(0.6f)
                .alwaysEdible()
                .build();
        CHICKEN_GOLDEN_APPLE = item("chicken_golden_apple", new Item.Properties().food(food));

        for (int i = 0; i < EGGS.length; i++) {
            EGGS[i] = item("egg_" + EGG_COLORS[i], new Item.Properties().stacksTo(16));
        }

        ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.FOOD_AND_DRINKS).register(entries -> {
            entries.accept(CHICKEN_GOLDEN_APPLE);
            for (Item egg : EGGS) entries.accept(egg);
        });
    }
}
