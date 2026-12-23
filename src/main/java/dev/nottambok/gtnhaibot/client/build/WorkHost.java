package dev.nottambok.gtnhaibot.client.build;

import java.util.Map;

import net.minecraft.item.ItemStack;

import dev.nottambok.gtnhaibot.client.crafting.StackKey;
import dev.nottambok.gtnhaibot.client.navigation.GridPathfinder.Goal;
import dev.nottambok.gtnhaibot.client.navigation.PlayerNavigator;

/** What the bot around a build or a tended line does for it. */
public interface WorkHost {

    PlayerNavigator.Step walk(Goal goal, String key);

    String walkFailure();

    StackKey keyOf(ItemStack stack);

    /** How many of the item the remembered chests the bot can use hold. */
    int stored(StackKey key);

    /** Starts taking the items out of the remembered chests; the work is next ticked once that is over. */
    void fetch(Map<StackKey, Integer> items);

    void progress(String phase, String message);
}
