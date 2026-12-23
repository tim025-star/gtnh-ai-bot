package dev.nottambok.gtnhaibot.client.crafting;

import java.lang.reflect.Method;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import net.minecraft.entity.EntityLivingBase;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

/**
 * GTNH's carrying hazards, asked of GregTech itself: hot items (molten cells, hot ingots) burn and radioactive ones
 * irradiate whoever has them in their inventory, every few seconds, unless a full hazmat suit protects them.
 */
public final class Hazards {

    private static boolean loaded;
    private static Method heatDamage;
    private static Method radioactivity;
    private static Method heatHazmat;
    private static Method radioHazmat;

    /** Answers per item; an item's hazard never changes. */
    private static final Map<StackKey, Boolean> harmful = new ConcurrentHashMap<StackKey, Boolean>();

    private Hazards() {}

    /** Whether carrying the item hurts, judged by its item and damage as GregTech does; false without GregTech. */
    public static boolean harmsCarrier(StackKey key) {
        if (!load()) return false;
        Boolean known = harmful.get(key);
        if (known == null) {
            Object item = Item.itemRegistry.getObject(key.getItemId());
            known = Boolean
                .valueOf(item instanceof Item && harmsCarrier(new ItemStack((Item) item, 1, key.getDamage())));
            harmful.put(key, known);
        }
        return known.booleanValue();
    }

    private static boolean harmsCarrier(ItemStack stack) {
        try {
            return ((Number) heatDamage.invoke(null, stack)).floatValue() != 0F
                || ((Number) radioactivity.invoke(null, stack)).intValue() > 0;
        } catch (Exception ex) {
            return false;
        }
    }

    /** Whether the entity is protected from both heat and radiation, so it may carry such items. */
    public static boolean protectedFromCarrying(EntityLivingBase entity) {
        if (entity == null || !load()) return entity != null;
        try {
            return (entity.isImmuneToFire() || Boolean.TRUE.equals(heatHazmat.invoke(null, entity)))
                && Boolean.TRUE.equals(radioHazmat.invoke(null, entity));
        } catch (Exception ex) {
            return false;
        }
    }

    private static synchronized boolean load() {
        if (!loaded) {
            loaded = true;
            try {
                Class<?> utility = Class.forName("gregtech.api.util.GTUtility");
                Class<?> protection = Class.forName("gregtech.api.hazards.HazardProtection");
                heatDamage = utility.getMethod("getHeatDamageFromItem", ItemStack.class);
                radioactivity = utility.getMethod("getRadioactivityLevel", ItemStack.class);
                heatHazmat = protection.getMethod("isWearingFullHeatHazmat", EntityLivingBase.class);
                radioHazmat = protection.getMethod("isWearingFullRadioHazmat", EntityLivingBase.class);
            } catch (Exception ex) {
                heatDamage = null;
            }
        }
        return heatDamage != null;
    }
}
