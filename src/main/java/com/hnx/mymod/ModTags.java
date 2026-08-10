package com.hnx.mymod;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;

public final class ModTags {
    private ModTags() {
    }

    public static final class Items {
        public static final TagKey<Item> ORDINARY_BUILDING_BLOCKS = create("ordinary_building_blocks");
        public static final TagKey<Item> RESOURCE_ITEMS = create("resource_items");

        private static TagKey<Item> create(String name) {
            return TagKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath(MyMod.MODID, name));
        }

        private Items() {
        }
    }
}
