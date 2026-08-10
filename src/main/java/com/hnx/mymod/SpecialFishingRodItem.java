package com.hnx.mymod;

import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.core.Holder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.item.FishingRodItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.Level;

/**
 * Uses the vanilla fishing rod implementation and only marks hooks created by
 * this item so the catch event can apply the special result table.
 */
public class SpecialFishingRodItem extends FishingRodItem {
    public SpecialFishingRodItem(Item.Properties properties) {
        super(properties.durability(10));
    }

    @Override
    public boolean supportsEnchantment(ItemStack stack, Holder<Enchantment> enchantment) {
        return !enchantment.is(Enchantments.MENDING) && super.supportsEnchantment(stack, enchantment);
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        boolean alreadyFishing = player.fishing != null;

        if (!level.isClientSide() && alreadyFishing) {
            MyMod.LOGGER.info("[mymod] Special rod retrieve started: player={}, hookId={}",
                    player.getName().getString(), player.fishing.getId());
        }

        InteractionResult result = super.use(level, player, hand);

        if (!level.isClientSide() && !alreadyFishing) {
            if (player.fishing != null) {
                FishingCatchHandler.markSpecialHook(player.fishing);
                MyMod.LOGGER.info("[mymod] Special rod cast marked: player={}, hookId={}",
                        player.getName().getString(), player.fishing.getId());
            } else {
                MyMod.LOGGER.warn("[mymod] Special rod cast did not create a fishing hook: player={}",
                        player.getName().getString());
            }
        }

        return result;
    }
}
