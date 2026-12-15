package com.starstitch;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;

public class Starstitch implements ModInitializer {
    public static final Item NEEDLE = new StarNeedleItem(new Item.Properties().stacksTo(1));

    @Override
    public void onInitialize() {
        PayloadTypeRegistry.playS2C().register(StrikePayload.TYPE, StrikePayload.CODEC);
        Registry.register(BuiltInRegistries.ITEM,
                ResourceLocation.fromNamespaceAndPath("starstitch", "star_needle"), NEEDLE);
        ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.COMBAT).register(tab -> tab.accept(NEEDLE));
        ServerTickEvents.END_WORLD_TICK.register(Constellation::tickAll);
    }
}
