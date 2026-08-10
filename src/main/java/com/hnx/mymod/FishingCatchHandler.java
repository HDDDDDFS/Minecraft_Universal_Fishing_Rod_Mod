package com.hnx.mymod;

import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.ItemFishedEvent;

/**
 * Changes only the result of a successful vanilla fishing catch.
 *
 * The vanilla fishing rod and FishingHook still handle casting, waiting,
 * biting, retrieving, sounds, durability, enchantments, and ground cleanup.
 */
public class FishingCatchHandler {
    private static final int THIRTY_MINUTES = 30 * 60 * 20;
    private static final int FISH_ITEM_CHANCE = 1;
    private static final int ENCHANTED_BOOK_ITEM_CHANCE = 15;
    private static final int TOOL_ITEM_CHANCE = 20;
    private static final int RESOURCE_ITEM_CHANCE = 15;
    private static final int FISH_ENTITY_CHANCE = 2;
    private static final Set<FishingHook> SPECIAL_HOOKS = Collections.synchronizedSet(
            Collections.newSetFromMap(new WeakHashMap<>()));

    public static void markSpecialHook(FishingHook hook) {
        SPECIAL_HOOKS.add(hook);
    }

    @SubscribeEvent
    public void onItemFished(ItemFishedEvent event) {
        FishingHook hook = event.getHookEntity();
        boolean markedSpecial = SPECIAL_HOOKS.remove(hook);
        Player eventOwner = hook.getPlayerOwner();
        MyMod.LOGGER.info("[mymod] ItemFishedEvent: hookId={}, markedSpecial={}, owner={}",
                hook.getId(), markedSpecial, eventOwner == null ? "<none>" : eventOwner.getName().getString());

        if (!markedSpecial) {
            MyMod.LOGGER.warn("[mymod] Hook was not marked as special; vanilla fishing drops will be kept: hookId={}",
                    hook.getId());
            return;
        }

        if (!(hook.level() instanceof ServerLevel serverLevel)) {
            return;
        }

        Player player = hook.getPlayerOwner();
        if (player == null) {
            MyMod.LOGGER.warn("[mymod] Special hook has no player owner: hookId={}", hook.getId());
            return;
        }

        int result = serverLevel.getRandom().nextInt(100);

        // This event is fired only by vanilla FishingHook.retrieve after the
        // fish has actually bitten. Nothing here runs for an ordinary reel-in.
        if (result < 2) {
            if (createLightning(serverLevel, player)) {
                MyMod.LOGGER.info("[mymod] Special catch result=LIGHTNING: roll={}, player={}",
                        result, player.getName().getString());
                event.setCanceled(true);
            }
        } else if (result < 75) {
            MyMod.LOGGER.info("[mymod] Special catch result=ITEM: roll={}, player={}",
                    result, player.getName().getString());
            replaceDropsWithRandomItem(event, serverLevel);
        } else if (!createRandomLivingEntity(serverLevel, hook, player)) {
            // Keep every successful bite from becoming empty if an entity type
            // refuses to create. Fall back to a normal random item.
            MyMod.LOGGER.warn("[mymod] Entity result failed; falling back to item result: roll={}, player={}",
                    result, player.getName().getString());
            replaceDropsWithRandomItem(event, serverLevel);
        } else {
            // The entity has already been spawned and pulled once below, so the
            // vanilla fish item list must not also be created.
            event.setCanceled(true);
        }
    }

    private void replaceDropsWithRandomItem(ItemFishedEvent event, ServerLevel serverLevel) {
        List<Item> items = BuiltInRegistries.ITEM.stream()
                .filter(item -> item != Items.AIR)
                .filter(item -> !item.getDefaultInstance().is(ModTags.Items.ORDINARY_BUILDING_BLOCKS))
                .toList();

        if (items.isEmpty()) {
            MyMod.LOGGER.warn("[mymod] Item registry is empty; canceling catch without vanilla fallback");
            event.setCanceled(true);
            return;
        }

        List<Item> fishItems = items.stream().filter(this::isFishItem).toList();
        List<Item> enchantedBooks = items.stream().filter(item -> item == Items.ENCHANTED_BOOK).toList();
        List<Item> tools = items.stream().filter(this::isToolItem).toList();
        List<Item> resources = items.stream().filter(this::isResourceItem).toList();
        List<Item> otherItems = items.stream()
                .filter(item -> !isFishItem(item)
                        && item != Items.ENCHANTED_BOOK
                        && !isToolItem(item)
                        && !isResourceItem(item))
                .toList();

        int roll = serverLevel.getRandom().nextInt(100);
        List<Item> candidates;
        String category;
        if (roll < FISH_ITEM_CHANCE) {
            candidates = fishItems;
            category = "fish";
        } else if (roll < FISH_ITEM_CHANCE + ENCHANTED_BOOK_ITEM_CHANCE) {
            candidates = enchantedBooks;
            category = "enchanted_book";
        } else if (roll < FISH_ITEM_CHANCE + ENCHANTED_BOOK_ITEM_CHANCE + TOOL_ITEM_CHANCE) {
            candidates = tools;
            category = "tool";
        } else if (roll < FISH_ITEM_CHANCE + ENCHANTED_BOOK_ITEM_CHANCE + TOOL_ITEM_CHANCE
                + RESOURCE_ITEM_CHANCE) {
            candidates = resources;
            category = "resource";
        } else {
            candidates = otherItems;
            category = "other";
        }

        // A category can be empty in a heavily modified modpack. Prefer the
        // non-special pool so a missing tag does not make fish more common.
        if (candidates.isEmpty()) {
            MyMod.LOGGER.warn("[mymod] Requested item category is empty: category={}, poolSizes=fish:{}, books:{}, tools:{}, resources:{}, other:{}",
                    category, fishItems.size(), enchantedBooks.size(), tools.size(), resources.size(), otherItems.size());
            candidates = otherItems.isEmpty() ? items : otherItems;
            category = category + "->fallback";
        }

        Item item = candidates.get(serverLevel.getRandom().nextInt(candidates.size()));
        ItemStack stack = item.getDefaultInstance();
        if (stack.isEmpty()) {
            MyMod.LOGGER.warn("[mymod] Selected item created an empty stack; canceling catch without vanilla fallback: item={}",
                    BuiltInRegistries.ITEM.getKey(item));
            event.setCanceled(true);
            return;
        }

        int maxStackSize = stack.getMaxStackSize();
        stack.setCount(1 + serverLevel.getRandom().nextInt(maxStackSize));

        MyMod.LOGGER.info("[mymod] Item pool: category={}, roll={}, poolSizes=fish:{}, books:{}, tools:{}, resources:{}, other:{}, selected={}, count={}/{}",
                category, roll, fishItems.size(), enchantedBooks.size(), tools.size(), resources.size(), otherItems.size(),
                BuiltInRegistries.ITEM.getKey(item), stack.getCount(), maxStackSize);

        spawnItemDrop(serverLevel, event.getHookEntity(), event.getHookEntity().getPlayerOwner(), stack);
        event.setCanceled(true);
    }

    private void spawnItemDrop(ServerLevel serverLevel, FishingHook hook, Player player, ItemStack stack) {
        if (player == null) {
            return;
        }

        ItemEntity itemEntity = new ItemEntity(serverLevel, hook.getX(), hook.getY(), hook.getZ(), stack);
        double xa = player.getX() - hook.getX();
        double ya = player.getY() - hook.getY();
        double za = player.getZ() - hook.getZ();
        double distance = Math.sqrt(Math.sqrt(xa * xa + ya * ya + za * za));
        itemEntity.setDeltaMovement(xa * 0.1D, ya * 0.1D + distance * 0.08D, za * 0.1D);
        serverLevel.addFreshEntity(itemEntity);

        // Vanilla grants fishing XP after creating each successful catch.
        serverLevel.addFreshEntity(new ExperienceOrb(
                serverLevel,
                player.getX(),
                player.getY() + 0.5D,
                player.getZ(),
                serverLevel.getRandom().nextInt(6) + 1));
    }

    private boolean isFishItem(Item item) {
        ItemStack stack = item.getDefaultInstance();
        return stack.is(ItemTags.FISHES)
                || item == Items.COD_BUCKET
                || item == Items.SALMON_BUCKET
                || item == Items.TROPICAL_FISH_BUCKET
                || item == Items.PUFFERFISH_BUCKET;
    }

    private boolean isToolItem(Item item) {
        ItemStack stack = item.getDefaultInstance();
        String path = BuiltInRegistries.ITEM.getKey(item).getPath();
        return stack.is(ItemTags.PICKAXES)
                || stack.is(ItemTags.AXES)
                || stack.is(ItemTags.SHOVELS)
                || stack.is(ItemTags.HOES)
                || stack.is(ItemTags.SWORDS)
                || stack.is(ItemTags.SPEARS)
                || stack.is(ItemTags.BOW_ENCHANTABLE)
                || stack.is(ItemTags.CROSSBOW_ENCHANTABLE)
                || stack.is(ItemTags.TRIDENT_ENCHANTABLE)
                || stack.is(ItemTags.MACE_ENCHANTABLE)
                || stack.is(ItemTags.FISHING_ENCHANTABLE)
                || item == Items.SHEARS
                || item == Items.FLINT_AND_STEEL
                || item == Items.BRUSH
                || item == Items.FISHING_ROD
                || item == MyMod.SPECIAL_FISHING_ROD.get()
                || path.equals("bow")
                || path.equals("crossbow")
                || path.equals("trident")
                || path.equals("mace")
                || path.equals("shears")
                || path.equals("flint_and_steel")
                || path.equals("brush")
                || path.endsWith("_pickaxe")
                || path.endsWith("_axe")
                || path.endsWith("_shovel")
                || path.endsWith("_hoe")
                || path.endsWith("_sword")
                || path.endsWith("_spear");
    }

    private boolean isResourceItem(Item item) {
        return item.getDefaultInstance().is(ModTags.Items.RESOURCE_ITEMS);
    }

    private boolean createRandomLivingEntity(ServerLevel serverLevel, FishingHook hook, Player player) {
        List<EntityType<?>> entityTypes = BuiltInRegistries.ENTITY_TYPE.stream()
                .filter(entityType -> entityType != EntityType.PLAYER)
                .toList();
        List<EntityType<?>> fishTypes = entityTypes.stream()
                .filter(this::isFishEntity)
                .toList();
        List<EntityType<?>> nonFishTypes = entityTypes.stream()
                .filter(entityType -> !isFishEntity(entityType))
                .toList();

        for (int attempt = 0; attempt < 16 && !entityTypes.isEmpty(); attempt++) {
            boolean chooseFish = !fishTypes.isEmpty()
                    && serverLevel.getRandom().nextInt(100) < FISH_ENTITY_CHANCE;
            List<EntityType<?>> candidates = chooseFish ? fishTypes : nonFishTypes;
            if (candidates.isEmpty()) {
                candidates = entityTypes;
            }

            EntityType<?> entityType = candidates.get(serverLevel.getRandom().nextInt(candidates.size()));
            Entity entity = entityType.create(serverLevel, EntitySpawnReason.MOB_SUMMONED);

            if (entity instanceof LivingEntity livingEntity && !(entity instanceof Player)) {
                livingEntity.setPos(hook.getX(), hook.getY(), hook.getZ());
                livingEntity.setYRot(serverLevel.getRandom().nextFloat() * 360.0F);

                if (serverLevel.addFreshEntity(livingEntity)) {
                    // This is the same pull vector used by vanilla FishingHook.
                    Vec3 pull = new Vec3(
                            player.getX() - hook.getX(),
                            player.getY() - hook.getY(),
                            player.getZ() - hook.getZ()
                    ).scale(0.1D);
                    livingEntity.setDeltaMovement(livingEntity.getDeltaMovement().add(pull));
                    MyMod.LOGGER.info("[mymod] Entity pool selected: entity={}, fishEntity={}, fishChance={}%, attempt={}",
                            BuiltInRegistries.ENTITY_TYPE.getKey(entityType), isFishEntity(entityType), FISH_ENTITY_CHANCE,
                            attempt + 1);
                    return true;
                }
            }
        }

        return false;
    }

    private boolean isFishEntity(EntityType<?> entityType) {
        return entityType == EntityType.COD
                || entityType == EntityType.SALMON
                || entityType == EntityType.TROPICAL_FISH
                || entityType == EntityType.PUFFERFISH;
    }

    private boolean createLightning(ServerLevel serverLevel, Player player) {
        LightningBolt lightning = EntityType.LIGHTNING_BOLT.create(serverLevel, EntitySpawnReason.EVENT);
        if (lightning == null) {
            return false;
        }

        lightning.setPos(player.getX(), player.getY(), player.getZ());
        if (!serverLevel.addFreshEntity(lightning)) {
            return false;
        }

        player.addEffect(new MobEffectInstance(MobEffects.SPEED, THIRTY_MINUTES, 1));
        player.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, THIRTY_MINUTES, 0));
        player.addEffect(new MobEffectInstance(MobEffects.WATER_BREATHING, THIRTY_MINUTES, 0));
        player.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, THIRTY_MINUTES, 0));
        player.addEffect(new MobEffectInstance(MobEffects.LEVITATION, 10 * 20, 0));
        player.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, 15 * 20, 0));
        return true;
    }
}
