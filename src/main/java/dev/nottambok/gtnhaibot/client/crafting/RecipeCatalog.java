package dev.nottambok.gtnhaibot.client.crafting;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public final class RecipeCatalog {

    private final Map<String, List<RecipeDefinition>> recipesByItem = new HashMap<String, List<RecipeDefinition>>();
    /**
     * Recipes by item and damage. Meta-items (every GregTech material part shares one item id) have tens of thousands
     * of
     * recipes per item id, so a lookup for one variant must not scan all of them.
     */
    private final Map<String, List<RecipeDefinition>> recipesByVariant = new HashMap<String, List<RecipeDefinition>>();
    /**
     * GregTech recipes by a fluid they make, each with the fluid's bulk key as its output, counted in millibuckets.
     * Kept apart from {@link #find}: crafting moves fluid only in containers, while a line pipes it out of the tank.
     */
    private final Map<String, List<RecipeDefinition>> fluidMakers = new HashMap<String, List<RecipeDefinition>>();
    /** Written on the client thread while a planner may be reading on its own thread. */
    private final Set<String> disabledRecipeIds = Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());

    public void add(RecipeDefinition recipe) {
        String itemId = recipe.getOutput()
            .getItemId();
        List<RecipeDefinition> recipes = recipesByItem.get(itemId);
        if (recipes == null) {
            recipes = new ArrayList<RecipeDefinition>();
            recipesByItem.put(itemId, recipes);
        }
        recipes.add(recipe);
        String variant = variantKey(
            itemId,
            recipe.getOutput()
                .getDamage());
        List<RecipeDefinition> variants = recipesByVariant.get(variant);
        if (variants == null) {
            variants = new ArrayList<RecipeDefinition>();
            recipesByVariant.put(variant, variants);
        }
        variants.add(recipe);
    }

    /** @param recipe a GregTech recipe whose output is a fluid's bulk key and the millibuckets one craft makes */
    public void addFluidMaker(RecipeDefinition recipe) {
        String fluid = Fluids.fluidOf(recipe.getOutput());
        List<RecipeDefinition> makers = fluidMakers.get(fluid);
        if (makers == null) fluidMakers.put(fluid, makers = new ArrayList<RecipeDefinition>());
        makers.add(recipe);
    }

    /** The GregTech recipes whose output tank fills with the fluid, whatever amount a craft makes. */
    public List<RecipeDefinition> fluidMakers(String fluid) {
        List<RecipeDefinition> makers = fluidMakers.get(fluid);
        return makers == null ? Collections.<RecipeDefinition>emptyList() : makers;
    }

    private static String variantKey(String itemId, int damage) {
        return itemId + "@" + damage;
    }

    public List<RecipeDefinition> find(StackKey output) {
        List<RecipeDefinition> matches = new ArrayList<RecipeDefinition>();
        if (output.getDamage() == StackKey.WILDCARD_DAMAGE) {
            collect(recipesByItem.get(output.getItemId()), output, matches);
        } else {
            collect(recipesByVariant.get(variantKey(output.getItemId(), output.getDamage())), output, matches);
            collect(recipesByVariant.get(variantKey(output.getItemId(), StackKey.WILDCARD_DAMAGE)), output, matches);
        }
        return matches;
    }

    private void collect(List<RecipeDefinition> candidates, StackKey output, List<RecipeDefinition> matches) {
        if (candidates == null) return;
        for (int i = 0; i < candidates.size(); i++) {
            RecipeDefinition recipe = candidates.get(i);
            if (disabledRecipeIds.contains(recipe.getId())) continue;
            if (output.matches(recipe.getOutput())) matches.add(recipe);
        }
    }

    public void disable(String recipeId) {
        if (recipeId != null) disabledRecipeIds.add(recipeId);
    }

    public int size() {
        int total = 0;
        for (List<RecipeDefinition> recipes : recipesByItem.values()) total += recipes.size();
        return total;
    }
}
