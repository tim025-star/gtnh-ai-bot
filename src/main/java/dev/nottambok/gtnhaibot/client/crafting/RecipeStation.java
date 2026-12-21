package dev.nottambok.gtnhaibot.client.crafting;

public enum RecipeStation {
    PLAYER_2X2,
    CRAFTING_TABLE,
    FURNACE,
    GREGTECH,
    /** Pouring a filled cell or bucket: done by the machine step that needs the fluid, so the step itself is empty. */
    FLUID_CONTAINER,
    /** Filling an empty container by right-clicking a tank or sink holding the fluid; the station id is the fluid. */
    FLUID_SOURCE
}
