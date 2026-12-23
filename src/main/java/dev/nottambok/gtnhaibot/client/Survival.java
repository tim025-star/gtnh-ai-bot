package dev.nottambok.gtnhaibot.client;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;

import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityList;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.IRangedAttackMob;
import net.minecraft.entity.monster.EntityBlaze;
import net.minecraft.entity.monster.EntityGhast;
import net.minecraft.entity.monster.IMob;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.EnumAction;
import net.minecraft.item.Item;
import net.minecraft.item.ItemFood;
import net.minecraft.item.ItemStack;
import net.minecraft.world.World;
import net.minecraftforge.event.ForgeEventFactory;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

/** Hunger and danger checks for a bot playing in survival. */
final class Survival {

    /** Eat when the hunger bar drops to this many half-drumsticks (7 of 10 drumsticks). */
    static final int AUTO_EAT_FOOD_LEVEL = 14;
    /** Leave the server when a hostile mob is this close... */
    static final double DANGER_RADIUS = 5.0D;
    /**
     * ...or is this close, can see the player, and either shoots or the player is being hurt. Skeletons, including the
     * Special Mobs gatling skeleton that shot a bot dead, shoot from up to 15 blocks.
     */
    static final double SIGHT_DANGER_RADIUS = 16.0D;
    /** ...or when health falls to this many half-hearts, or to {@link #DANGER_HEALTH_SHARE} of a larger maximum. */
    static final float DANGER_HEALTH = 6.0F;
    static final float DANGER_HEALTH_SHARE = 0.3F;
    /** Fetch food from storage when the inventory holds fewer safe food items, or fewer hunger points, than this. */
    static final int FOOD_RESERVE_ITEMS = 3;
    static final int FOOD_RESERVE_HUNGER = 20;
    /**
     * Longest eat the bot starts. GTNH's Spice of Life slows a food the more often it was eaten lately, up to half an
     * hour for one eaten far too often.
     */
    static final int MAX_EATING_TICKS = 200;

    private static final double HOSTILE_SNAPSHOT_RADIUS = 24.0D;
    private static final int MAX_SNAPSHOT_HOSTILES = 5;
    /** Edible but harmful; only eaten when asked for by name. */
    private static final String[] HARMFUL_FOOD = { "minecraft:rotten_flesh", "minecraft:spider_eye",
        "minecraft:poisonous_potato" };

    private Survival() {}

    static boolean isFood(ItemStack stack) {
        return stack != null && stack.getItem() != null
            && stack.getItem()
                .getItemUseAction(stack) == EnumAction.eat;
    }

    /** Food the bot may eat without being asked for it by name. */
    static boolean isSafeFood(ItemStack stack) {
        return isFood(stack) && !isHarmful(String.valueOf(Item.itemRegistry.getNameForObject(stack.getItem())));
    }

    /** Whether the safe food in the inventory, at what it is worth to the player now, has fallen below the reserve. */
    static boolean lowOnFood(EntityPlayer player) {
        int items = 0;
        int hunger = 0;
        for (ItemStack stack : player.inventory.mainInventory) {
            if (!isSafeFood(stack)) continue;
            int each = worthEating(player, stack);
            if (each <= 0) continue;
            items += stack.stackSize;
            hunger += each * stack.stackSize;
        }
        return items < FOOD_RESERVE_ITEMS || hunger < FOOD_RESERVE_HUNGER;
    }

    /**
     * The inventory slot of the food to eat: the named one, or else the safe food that restores the most hunger now
     * and is quick enough to eat; -1 when there is none.
     */
    static int findFood(EntityPlayer player, String query) {
        ItemStack[] inventory = player.inventory.mainInventory;
        String wanted = query == null ? ""
            : query.trim()
                .toLowerCase(Locale.ROOT);
        int[] hunger = new int[inventory.length];
        for (int i = 0; i < inventory.length; i++) {
            ItemStack stack = inventory[i];
            if (!isFood(stack)) continue;
            if (wanted.isEmpty()) {
                hunger[i] = isSafeFood(stack) ? hungerRestored(player, stack) : 0;
                continue;
            }
            String id = String.valueOf(Item.itemRegistry.getNameForObject(stack.getItem()));
            if (id.toLowerCase(Locale.ROOT)
                .equals(wanted)
                || stack.getDisplayName()
                    .toLowerCase(Locale.ROOT)
                    .contains(wanted))
                return i;
        }
        // Best first; the eating time is asked only of the food about to be chosen.
        while (true) {
            int best = -1;
            for (int i = 0; i < hunger.length; i++)
                if (hunger[i] > 0 && (best < 0 || hunger[i] > hunger[best])) best = i;
            if (best < 0 || eatingTicks(player, inventory[best]) <= MAX_EATING_TICKS) return best;
            hunger[best] = 0;
        }
    }

    /** Hunger a safe food restores now if it is quick enough to eat, otherwise 0. */
    static int worthEating(EntityPlayer player, ItemStack stack) {
        int hunger = isSafeFood(stack) ? hungerRestored(player, stack) : 0;
        return hunger > 0 && eatingTicks(player, stack) <= MAX_EATING_TICKS ? hunger : 0;
    }

    /**
     * Hunger the food restores for this player now. AppleCore reports it after mods such as Spice of Life, which lower
     * a food's worth the more often it was eaten lately; without AppleCore it is the food's own value.
     */
    static int hungerRestored(EntityPlayer player, ItemStack stack) {
        Object values = null;
        try {
            if (playerFoodValues() != null)
                values = foodValuesForPlayer.invoke(appleCoreAccessor.get(null), stack, player);
            if (values != null) return foodValuesHunger.getInt(values);
        } catch (Exception ignored) {}
        return stack.getItem() instanceof ItemFood ? ((ItemFood) stack.getItem()).func_150905_g(stack) : 1;
    }

    /**
     * Ticks eating the food takes, as the Forge event a client fires when it starts eating sets it: Spice of Life
     * slows foods eaten often. 0 or less means eating it is refused.
     */
    static int eatingTicks(EntityPlayer player, ItemStack stack) {
        return ForgeEventFactory.onItemUseStart(player, stack, stack.getMaxItemUseDuration());
    }

    private static boolean foodValuesLoaded;
    private static Field appleCoreAccessor;
    private static Method foodValuesForPlayer;
    private static Field foodValuesHunger;

    /** AppleCore's per-player food values, or null when AppleCore is absent. */
    private static synchronized Method playerFoodValues() {
        if (!foodValuesLoaded) {
            foodValuesLoaded = true;
            try {
                appleCoreAccessor = Class.forName("squeek.applecore.api.AppleCoreAPI")
                    .getField("accessor");
                foodValuesForPlayer = Class.forName("squeek.applecore.api.IAppleCoreAccessor")
                    .getMethod("getFoodValuesForPlayer", ItemStack.class, EntityPlayer.class);
                foodValuesHunger = Class.forName("squeek.applecore.api.food.FoodValues")
                    .getField("hunger");
            } catch (Exception ex) {
                foodValuesForPlayer = null;
            }
        }
        return foodValuesForPlayer;
    }

    private static boolean isHarmful(String id) {
        for (String harmful : HARMFUL_FOOD) if (harmful.equals(id)) return true;
        return false;
    }

    /** Why staying connected is unsafe for an unattended bot, or null if it is safe. */
    static String danger(final EntityPlayer player, World world) {
        // Health mods raise the maximum, and a fixed threshold would then react far too late.
        if (player.getHealth() <= Math.max(DANGER_HEALTH, player.getMaxHealth() * DANGER_HEALTH_SHARE))
            return "health fell to " + Math.round(player.getHealth()) + "/" + Math.round(player.getMaxHealth());
        // The client marks its player hurt for half a second whenever its health drops.
        boolean hurt = player.hurtTime > 0;
        String reason = null;
        double closestSq = SIGHT_DANGER_RADIUS * SIGHT_DANGER_RADIUS;
        for (Object o : world.loadedEntityList) {
            if (!(o instanceof IMob) || !(o instanceof EntityLivingBase)) continue;
            final EntityLivingBase mob = (EntityLivingBase) o;
            if (mob.isDead || mob.getHealth() <= 0F) continue;
            double distanceSq = mob.getDistanceSqToEntity(player);
            if (distanceSq > closestSq) continue;
            String threat = threat(name(mob), Math.sqrt(distanceSq), shoots(mob), hurt, new BooleanSupplier() {

                @Override
                public boolean getAsBoolean() {
                    return mob.canEntityBeSeen(player);
                }
            });
            if (threat == null) continue;
            reason = threat;
            closestSq = distanceSq;
        }
        return reason;
    }

    /**
     * Why a hostile mob this far away makes staying unsafe, or null. Beyond {@link #DANGER_RADIUS} it must see the
     * player, so a skeleton behind a wall is no reason to leave; the sight line is traced only when it decides.
     */
    static String threat(String mob, double distance, boolean shoots, boolean playerHurt, BooleanSupplier seesPlayer) {
        long blocks = Math.round(distance);
        if (distance <= DANGER_RADIUS) return mob + " came within " + blocks + " blocks";
        if (distance > SIGHT_DANGER_RADIUS || !shoots && !playerHurt || !seesPlayer.getAsBoolean()) return null;
        return shoots ? mob + " could shoot from " + blocks + " blocks away"
            : "hurt while " + mob + " watched from " + blocks + " blocks away";
    }

    /** Skeletons, witches, withers, and modded mobs that share their ranged attack, plus blazes and ghasts. */
    private static boolean shoots(Entity mob) {
        return mob instanceof IRangedAttackMob || mob instanceof EntityBlaze || mob instanceof EntityGhast;
    }

    static JsonArray hostilesJson(final EntityPlayer player, World world) {
        List<Entity> hostiles = new ArrayList<Entity>();
        double radiusSq = HOSTILE_SNAPSHOT_RADIUS * HOSTILE_SNAPSHOT_RADIUS;
        for (Object o : world.loadedEntityList) {
            if (o instanceof IMob && o instanceof EntityLivingBase
                && !((Entity) o).isDead
                && ((Entity) o).getDistanceSqToEntity(player) <= radiusSq) hostiles.add((Entity) o);
        }
        Collections.sort(hostiles, new Comparator<Entity>() {

            @Override
            public int compare(Entity a, Entity b) {
                return Double.compare(a.getDistanceSqToEntity(player), b.getDistanceSqToEntity(player));
            }
        });
        JsonArray out = new JsonArray();
        for (int i = 0; i < Math.min(MAX_SNAPSHOT_HOSTILES, hostiles.size()); i++) {
            Entity mob = hostiles.get(i);
            JsonObject json = new JsonObject();
            json.addProperty("type", name(mob));
            json.addProperty("x", (int) Math.floor(mob.posX));
            json.addProperty("y", (int) Math.floor(mob.boundingBox.minY));
            json.addProperty("z", (int) Math.floor(mob.posZ));
            json.addProperty("distance", Math.round(mob.getDistanceToEntity(player) * 10.0D) / 10.0D);
            out.add(json);
        }
        return out;
    }

    private static String name(Entity entity) {
        String name = EntityList.getEntityString(entity);
        return name == null ? entity.getClass()
            .getSimpleName() : name;
    }
}
