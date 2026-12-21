package dev.nottambok.gtnhaibot.client.crafting;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraft.block.Block;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.crafting.CraftingManager;
import net.minecraft.item.crafting.FurnaceRecipes;
import net.minecraft.item.crafting.IRecipe;
import net.minecraft.item.crafting.ShapedRecipes;
import net.minecraft.item.crafting.ShapelessRecipes;
import net.minecraftforge.fluids.FluidContainerRegistry;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.oredict.ShapedOreRecipe;
import net.minecraftforge.oredict.ShapelessOreRecipe;

public final class LiveRecipeIndex {

    public enum State {
        NOT_STARTED,
        CRAFTING,
        FURNACE,
        GREGTECH,
        READY,
        FAILED
    }

    private static final long TICK_BUDGET_NANOS = 2_000_000L;
    private static final int MAX_RECIPES_PER_TICK = 250;

    private final RecipeCatalog catalog = new RecipeCatalog();
    private State state = State.NOT_STARTED;
    private List craftingRecipes = Collections.emptyList();
    private int craftingCursor;
    private Iterator<Map.Entry> furnaceRecipes = Collections.<Map.Entry>emptyList()
        .iterator();
    private Iterator<Map.Entry> gregTechMaps = Collections.<Map.Entry>emptyList()
        .iterator();
    private Iterator<?> gregTechRecipes = Collections.emptyList()
        .iterator();
    private String currentGregTechMap = "";
    private int gregTechRecipeCount;
    private static final String INTEGRATED_CIRCUIT = "gregtech:gt.integrated_circuit";
    /**
     * The special value GTNH gives a recipe with CLEANROOM metadata; a basic machine checks it, not the metadata, and
     * then starts only inside a cleanroom whose cleanness is above zero.
     */
    private static final int CLEANROOM_SPECIAL_VALUE = -200;
    private MessageDigest fingerprintDigest;
    private String fingerprint = "";
    private String error = "";
    /** For each fluid, the recipe maps with a runnable recipe that takes it. */
    private final Map<String, Set<String>> fluidMaps = new HashMap<String, Set<String>>();
    /** For each fluid, the registered containers it fills, by fluid name. */
    private final Map<String, List<FluidContainer>> containers = new HashMap<String, List<FluidContainer>>();
    /** GTNH recipe metadata keys for conditions a lone basic machine cannot meet, or null without that API. */
    private List<Object> recipeConditions;
    private java.lang.reflect.Method getMetadataOrDefault;
    /** How many containers a fluid output is offered in; each one is a definition per recipe. */
    private static final int MAX_OUTPUT_CONTAINERS = 3;
    private Map<String, Long> registrySignature = Collections.emptyMap();

    public void tick() {
        if (state == State.READY || state == State.FAILED) return;
        if (state == State.NOT_STARTED) begin();
        long deadline = System.nanoTime() + TICK_BUDGET_NANOS;
        int processed = 0;
        try {
            while (processed < MAX_RECIPES_PER_TICK && System.nanoTime() - deadline < 0L) {
                if (state == State.CRAFTING) {
                    if (craftingCursor < craftingRecipes.size()) {
                        addCraftingRecipe((IRecipe) craftingRecipes.get(craftingCursor), craftingCursor);
                        craftingCursor++;
                        processed++;
                        continue;
                    }
                    state = State.FURNACE;
                }
                if (state == State.FURNACE) {
                    if (furnaceRecipes.hasNext()) {
                        addFurnaceRecipe(furnaceRecipes.next());
                        processed++;
                        continue;
                    }
                    state = State.GREGTECH;
                }
                if (state == State.GREGTECH) {
                    if (gregTechRecipes.hasNext()) {
                        addGregTechRecipe(gregTechRecipes.next());
                        processed++;
                        continue;
                    }
                    if (beginNextGregTechMap()) continue;
                    finish();
                    return;
                }
            }
        } catch (Exception ex) {
            state = State.FAILED;
            error = ex.getClass()
                .getSimpleName() + ": "
                + safeMessage(ex);
        }
    }

    public RecipeCatalog getCatalog() {
        return catalog;
    }

    public State getState() {
        return state;
    }

    public boolean isReady() {
        return state == State.READY;
    }

    public boolean isReadyForCrafting() {
        return state == State.GREGTECH || state == State.READY;
    }

    public int size() {
        return catalog.size();
    }

    public String getFingerprint() {
        return fingerprint;
    }

    public String getError() {
        return error;
    }

    /** The recipe maps whose runnable recipes take the fluid; their machines' tanks may hold some. */
    public Set<String> mapsUsingFluid(String fluid) {
        Set<String> maps = fluidMaps.get(fluid);
        return maps == null ? Collections.<String>emptySet() : maps;
    }

    /**
     * The first recipe registry (crafting, furnace, or a GregTech recipe map) that no longer holds what this index was
     * built from, or null. MineTweaker reloads the server's scripts after joining, which replaces recipes that were
     * indexed at the main menu.
     */
    public String changedRegistry() {
        if (state == State.NOT_STARTED) return null;
        Map<String, Long> current = registrySignature();
        for (Map.Entry<String, Long> part : current.entrySet()) if (!part.getValue()
            .equals(registrySignature.get(part.getKey()))) return part.getKey();
        for (String name : registrySignature.keySet()) if (!current.containsKey(name)) return name;
        return null;
    }

    public String describe(String itemId, int maxLength) {
        if (itemId == null || itemId.trim()
            .length() == 0) return "RECIPE item ID required";
        StackKey target = StackKey.parse(itemId);
        List<RecipeDefinition> matches = catalog.find(target);
        StringBuilder out = new StringBuilder("RECIPE ").append(itemId.trim())
            .append(" candidates=")
            .append(matches.size());
        for (int i = 0; i < matches.size(); i++) {
            RecipeDefinition recipe = matches.get(i);
            StringBuilder candidate = new StringBuilder(" | ").append(recipe.getStationId())
                .append(" makes ")
                .append(recipe.getOutputCount())
                .append('x')
                .append(recipe.getOutput());
            MachineRecipe machine = recipe.getMachine();
            if (machine != null) {
                candidate.append(' ')
                    .append(machine.getEuPerTick())
                    .append("EU/t ")
                    .append(machine.getDurationTicks() / 20.0)
                    .append('s');
                if (machine.getCircuit() != MachineRecipe.NO_CIRCUIT) candidate.append(" circuit=")
                    .append(machine.getCircuit());
                if (machine.needsCleanroom()) candidate.append(" cleanroom");
                if (recipe.getOutputChance() < RecipeDefinition.CERTAIN) candidate.append(" chance=")
                    .append(recipe.getOutputChance() / 100.0)
                    .append('%');
                if (machine.getFluidInput() != null) candidate.append(" fluid=")
                    .append(machine.getFluidAmount())
                    .append("mB ")
                    .append(machine.getFluidInput());
                if (machine.getFluidOutput() != null) candidate.append(" fluidOut=")
                    .append(machine.getFluidOutputAmount())
                    .append("mB ")
                    .append(machine.getFluidOutput());
                if (recipe.getOutputContainer() != null) candidate.append(" into=")
                    .append(
                        recipe.getOutputContainer()
                            .getEmpty());
            }
            if (!recipe.isExecutable()) candidate.append(" (bot cannot run)");
            candidate.append(" inputs=");
            Map<String, Integer> totals = new LinkedHashMap<String, Integer>();
            for (IngredientRequirement ingredient : recipe.getSlots()) {
                if (ingredient == null) continue;
                String name = ingredient.getAlternatives()
                    .get(0)
                    .canonical() + (ingredient.isConsumed() ? "" : "(kept)");
                Integer seen = totals.get(name);
                totals.put(name, Integer.valueOf((seen == null ? 0 : seen.intValue()) + ingredient.getCount()));
            }
            for (Map.Entry<String, Integer> total : totals.entrySet()) {
                if (candidate.charAt(candidate.length() - 1) != '=') candidate.append(',');
                candidate.append(total.getValue())
                    .append('x')
                    .append(total.getKey());
            }
            if (out.length() + candidate.length() > maxLength) {
                out.append(" | truncated");
                break;
            }
            out.append(candidate);
        }
        return out.toString();
    }

    private void begin() {
        try {
            fingerprintDigest = MessageDigest.getInstance("SHA-256");
            registrySignature = registrySignature();
            craftingRecipes = CraftingManager.getInstance()
                .getRecipeList();
            Map furnace = FurnaceRecipes.smelting()
                .getSmeltingList();
            furnaceRecipes = furnace.entrySet()
                .iterator();
            gregTechMaps = loadGregTechMaps();
            loadRecipeConditions();
            loadContainers();
            state = State.CRAFTING;
        } catch (Exception ex) {
            state = State.FAILED;
            error = ex.getClass()
                .getSimpleName() + ": "
                + safeMessage(ex);
        }
    }

    private void addCraftingRecipe(IRecipe recipe, int index) {
        if (recipe == null) return;
        ItemStack recipeOutput = recipe.getRecipeOutput();
        if (!isUsableOutput(recipeOutput)) return;
        List<IngredientRequirement> slots = new ArrayList<IngredientRequirement>();
        int width;
        int height;
        boolean shaped;
        if (recipe instanceof ShapedRecipes) {
            ShapedRecipes shapedRecipe = (ShapedRecipes) recipe;
            width = shapedRecipe.recipeWidth;
            height = shapedRecipe.recipeHeight;
            shaped = true;
            if (!addSlots(slots, shapedRecipe.recipeItems)) return;
        } else if (recipe instanceof ShapelessRecipes) {
            ShapelessRecipes shapeless = (ShapelessRecipes) recipe;
            width = Math.min(3, shapeless.recipeItems.size());
            height = (shapeless.recipeItems.size() + 2) / 3;
            shaped = false;
            if (!addSlots(slots, shapeless.recipeItems.toArray())) return;
        } else if (recipe instanceof ShapedOreRecipe) {
            ShapedOreRecipe shapedOre = (ShapedOreRecipe) recipe;
            width = privateIntField(shapedOre, "width", 3);
            height = privateIntField(shapedOre, "height", 3);
            shaped = true;
            if (!addSlots(slots, shapedOre.getInput())) return;
        } else if (recipe instanceof ShapelessOreRecipe) {
            List input = ((ShapelessOreRecipe) recipe).getInput();
            width = Math.min(3, input.size());
            height = (input.size() + 2) / 3;
            shaped = false;
            if (!addSlots(slots, input.toArray())) return;
        } else {
            return;
        }
        if (!consumesSomething(slots)) return;
        ItemStack output = recipeOutput.copy();
        RecipeStation station = (!shaped && slots.size() <= 4) || (shaped && width <= 2 && height <= 2)
            ? RecipeStation.PLAYER_2X2
            : RecipeStation.CRAFTING_TABLE;
        RecipeDefinition definition = new RecipeDefinition(
            "crafting:" + index + ":" + stackKey(output).canonical(),
            recipe.getClass()
                .getName(),
            station,
            station == RecipeStation.PLAYER_2X2 ? "player_inventory" : "minecraft:crafting_table",
            stackKey(output),
            output.stackSize,
            slots,
            width,
            height,
            shaped,
            true,
            null,
            null,
            Hazards.harmsCarrier(stackKey(output)));
        add(definition);
    }

    private void addFurnaceRecipe(Map.Entry entry) {
        if (!(entry.getKey() instanceof ItemStack) || !(entry.getValue() instanceof ItemStack)) return;
        ItemStack input = ((ItemStack) entry.getKey()).copy();
        ItemStack output = ((ItemStack) entry.getValue()).copy();
        if (!isUsableOutput(output)) return;
        IngredientRequirement found = ingredient(input);
        if (found == null) return;
        // A furnace burns exactly one input per smelt, whatever the registered stack says.
        IngredientRequirement ingredient = new IngredientRequirement(found.getAlternatives(), 1, true);
        RecipeDefinition definition = new RecipeDefinition(
            "furnace:" + stackKey(input).canonical() + ":" + stackKey(output).canonical(),
            "minecraft_furnace",
            RecipeStation.FURNACE,
            "minecraft:furnace",
            stackKey(output),
            output.stackSize,
            Arrays.asList(ingredient),
            1,
            1,
            false,
            true,
            null,
            null,
            Hazards.harmsCarrier(stackKey(output)));
        add(definition);
    }

    private Iterator<Map.Entry> loadGregTechMaps() {
        try {
            Class<?> recipeMap = Class.forName("gregtech.api.recipe.RecipeMap");
            Object value = recipeMap.getField("ALL_RECIPE_MAPS")
                .get(null);
            if (value instanceof Map) return ((Map) value).entrySet()
                .iterator();
        } catch (Exception ignored) {}
        return Collections.<Map.Entry>emptyList()
            .iterator();
    }

    private Map<String, Long> registrySignature() {
        Map<String, Long> signature = new LinkedHashMap<String, Long>();
        try {
            // Sums ignore order: recipe caches move the last used recipe to the front of the crafting list.
            long crafting = 0L;
            for (Object recipe : CraftingManager.getInstance()
                .getRecipeList()) crafting += System.identityHashCode(recipe);
            signature.put("crafting", Long.valueOf(crafting));
            // GTNH hands out new furnace key stacks over time, so smelting recipes are compared by content.
            long furnace = 0L;
            for (Object entry : FurnaceRecipes.smelting()
                .getSmeltingList()
                .entrySet()) {
                Map.Entry smelting = (Map.Entry) entry;
                furnace += stackHash(smelting.getKey()) * 31L + stackHash(smelting.getValue());
            }
            signature.put("furnace", Long.valueOf(furnace));
            Iterator<Map.Entry> maps = loadGregTechMaps();
            while (maps.hasNext()) {
                Map.Entry map = maps.next();
                Object recipes = map.getValue()
                    .getClass()
                    .getMethod("getAllRecipes")
                    .invoke(map.getValue());
                if (!(recipes instanceof Collection)) continue;
                long gregTech = 0L;
                for (Object recipe : (Collection) recipes) gregTech += System.identityHashCode(recipe);
                signature.put(String.valueOf(map.getKey()), Long.valueOf(gregTech));
            }
        } catch (Exception ignored) {}
        return signature;
    }

    private static long stackHash(Object value) {
        if (!(value instanceof ItemStack)) return 0L;
        ItemStack stack = (ItemStack) value;
        return System.identityHashCode(stack.getItem()) * 31L + stack.getItemDamage() * 7L + stack.stackSize;
    }

    private boolean beginNextGregTechMap() {
        while (gregTechMaps.hasNext()) {
            Map.Entry entry = gregTechMaps.next();
            currentGregTechMap = String.valueOf(entry.getKey());
            try {
                Method getAllRecipes = entry.getValue()
                    .getClass()
                    .getMethod("getAllRecipes");
                Object value = getAllRecipes.invoke(entry.getValue());
                if (value instanceof Collection) {
                    gregTechRecipes = ((Collection) value).iterator();
                    if (gregTechRecipes.hasNext()) return true;
                }
            } catch (Exception ignored) {}
        }
        return false;
    }

    private void addGregTechRecipe(Object recipe) {
        if (recipe == null || booleanField(recipe, "mFakeRecipe") || !booleanField(recipe, "mEnabled")) return;
        ItemStack[] inputs = stackArrayField(recipe, "mInputs");
        ItemStack[] outputs = stackArrayField(recipe, "mOutputs");
        FluidStack[] fluidOutputs = fluidArrayField(recipe, "mFluidOutputs");
        if (outputs.length == 0 && fluidOutputs.length == 0) return;
        List<IngredientRequirement> ingredients = new ArrayList<IngredientRequirement>();
        int circuit = MachineRecipe.NO_CIRCUIT;
        for (int i = 0; i < inputs.length; i++) {
            ItemStack input = inputs[i];
            if (input == null) continue;
            // GregTech marks inputs that stay in the machine (circuits, molds, lenses) with a stack size of zero.
            boolean kept = input.stackSize == 0;
            if (kept && INTEGRATED_CIRCUIT.equals(stackKey(input).getItemId())) {
                // The machine's configuration slot is set directly, so no circuit item is needed.
                circuit = input.getItemDamage();
                continue;
            }
            IngredientRequirement found = ingredient(input);
            if (found == null) return;
            ingredients.add(kept ? new IngredientRequirement(found.getAlternatives(), 1, false) : found);
        }
        // A basic machine has one input and one output tank, and other special values mean low gravity or conditions
        // out of reach.
        FluidStack[] fluidInputs = fluidArrayField(recipe, "mFluidInputs");
        FluidStack fluid = fluidInputs.length == 1 ? fluidInputs[0] : null;
        FluidStack fluidOut = fluidOutputs.length == 1 ? fluidOutputs[0] : null;
        int special = intField(recipe, "mSpecialValue");
        boolean cleanroom = special == CLEANROOM_SPECIAL_VALUE;
        boolean runnable = fluidInputs.length <= 1 && fluidOutputs.length <= 1
            && validFluid(fluid) == (fluid != null)
            && validFluid(fluidOut) == (fluidOut != null)
            && (special == 0 || cleanroom)
            && !needsMoreThanAMachine(recipe);
        String fluidName = runnable && fluid != null ? fluid.getFluid()
            .getName() : null;
        String fluidOutName = runnable && fluidOut != null ? fluidOut.getFluid()
            .getName() : null;
        int[] chances = intArrayField(recipe, "mChances");
        MachineRecipe machine = new MachineRecipe(
            currentGregTechMap,
            intField(recipe, "mEUt"),
            intField(recipe, "mDuration"),
            circuit,
            fluidName,
            fluidName == null ? 0 : fluid.amount,
            fluidOutName,
            fluidOutName == null ? 0 : fluidOut.amount,
            cleanroom);
        if (fluidName != null) {
            Set<String> maps = fluidMaps.get(fluidName);
            if (maps == null) fluidMaps.put(fluidName, maps = new HashSet<String>());
            maps.add(currentGregTechMap);
        }
        int sequence = gregTechRecipeCount++;
        for (int i = 0; i < outputs.length; i++) {
            ItemStack output = outputs[i];
            // Each output is rolled alone against its chance, which overclocking leaves as it is.
            int chance = chances.length <= i ? RecipeDefinition.CERTAIN
                : Math.min(chances[i], RecipeDefinition.CERTAIN);
            if (!isUsableOutput(output) || chance <= 0) continue;
            StackKey made = stackKey(output);
            RecipeDefinition definition = new RecipeDefinition(
                "gregtech:" + currentGregTechMap + ":" + sequence + ":" + i + ":" + made.canonical(),
                "gregtech_recipe_map",
                RecipeStation.GREGTECH,
                currentGregTechMap + (runnable ? "" : ":fluids_or_conditions"),
                made,
                output.stackSize,
                ingredients,
                ingredients.size(),
                1,
                false,
                runnable,
                machine,
                null,
                Hazards.harmsCarrier(made),
                chance);
            add(definition);
        }
        if (fluidOutName == null) return;
        // The fluid output is drawn into empty containers; a container fits when a whole number of them takes one
        // craft's output, since the GUI fills only whole containers.
        List<FluidContainer> fitting = containers.get(fluidOutName);
        if (fitting == null) return;
        int offered = 0;
        for (FluidContainer container : fitting) {
            if (offered >= MAX_OUTPUT_CONTAINERS) break;
            if (fluidOut.amount % container.getCapacity() != 0) continue;
            offered++;
            add(
                new RecipeDefinition(
                    "gregtech:" + currentGregTechMap
                        + ":"
                        + sequence
                        + ":fluid:"
                        + container.getFilled()
                            .canonical(),
                    "gregtech_recipe_map",
                    RecipeStation.GREGTECH,
                    currentGregTechMap,
                    container.getFilled(),
                    fluidOut.amount / container.getCapacity(),
                    ingredients,
                    ingredients.size(),
                    1,
                    false,
                    true,
                    machine,
                    container));
        }
    }

    /**
     * GTNH marks recipes with conditions a basic machine cannot meet, or that harm it: low gravity, a compressor tier a
     * basic machine never has, or a recipe that makes the machine explode or catch fire when it starts. A cleanroom is
     * not among them: it is read from the special value, as the machine does.
     */
    private boolean needsMoreThanAMachine(Object recipe) {
        if (recipeConditions == null) return false;
        try {
            for (Object key : recipeConditions) {
                Object value = getMetadataOrDefault.invoke(recipe, key, null);
                if (Boolean.TRUE.equals(value) || value instanceof Integer && ((Integer) value).intValue() > 0)
                    return true;
            }
            return false;
        } catch (Exception ex) {
            // Without the metadata the recipe's conditions are unknown; do not plan on it.
            return true;
        }
    }

    /** Resolves the GTNH recipe metadata keys {@link #needsMoreThanAMachine} reads; null without that API. */
    private void loadRecipeConditions() {
        recipeConditions = null;
        try {
            Class<?> constants = Class.forName("gregtech.api.util.GTRecipeConstants");
            List<Object> keys = new ArrayList<Object>();
            for (String name : new String[] { "LOW_GRAVITY", "EXPLODE", "ON_FIRE" }) keys.add(
                constants.getField(name)
                    .get(null));
            keys.add(
                Class.forName("gregtech.api.recipe.metadata.CompressionTierKey")
                    .getField("INSTANCE")
                    .get(null));
            getMetadataOrDefault = Class.forName("gregtech.api.util.GTRecipe")
                .getMethod(
                    "getMetadataOrDefault",
                    Class.forName("gregtech.api.recipe.RecipeMetadataKey"),
                    Object.class);
            recipeConditions = keys;
        } catch (Exception ignored) {}
    }

    private static boolean validFluid(FluidStack stack) {
        return stack != null && stack.getFluid() != null && stack.amount > 0;
    }

    /**
     * Adds one requirement per grid slot. Returns false when a filled slot names nothing that exists, such as an
     * ore-dictionary entry no mod registered: the recipe cannot be crafted, and treating the slot as empty would invent
     * a recipe.
     */
    private boolean addSlots(List<IngredientRequirement> slots, Object[] raw) {
        for (int i = 0; i < raw.length; i++) {
            IngredientRequirement requirement = ingredient(raw[i]);
            if (raw[i] != null && requirement == null) return false;
            slots.add(requirement);
        }
        return true;
    }

    /** A recipe that only uses tools would make items from nothing; it is a scripted or display-only recipe. */
    private static boolean consumesSomething(List<IngredientRequirement> slots) {
        for (IngredientRequirement slot : slots) if (slot != null && slot.isConsumed()) return true;
        return false;
    }

    private IngredientRequirement ingredient(Object raw) {
        if (raw == null) return null;
        List<StackKey> alternatives = new ArrayList<StackKey>();
        List<ItemStack> stacks = new ArrayList<ItemStack>();
        if (raw instanceof ItemStack) stacks.add(((ItemStack) raw).copy());
        else if (raw instanceof Item) stacks.add(new ItemStack((Item) raw));
        else if (raw instanceof Block) stacks.add(new ItemStack((Block) raw));
        else if (raw instanceof List) {
            List list = (List) raw;
            for (int i = 0; i < list.size(); i++) {
                if (list.get(i) instanceof ItemStack) stacks.add(((ItemStack) list.get(i)).copy());
            }
        }
        if (stacks.isEmpty()) return null;
        int count = 1;
        boolean allReusable = true;
        for (int i = 0; i < stacks.size(); i++) {
            ItemStack stack = stacks.get(i);
            alternatives.add(stackKey(stack));
            count = Math.max(count, stack.stackSize);
            if (!isReusableIngredient(stack)) allReusable = false;
        }
        return new IngredientRequirement(alternatives, count, !allReusable);
    }

    static boolean isReusableIngredient(ItemStack stack) {
        try {
            if (!stack.getItem()
                .hasContainerItem(stack)) return false;
            ItemStack returned = stack.getItem()
                .getContainerItem(stack);
            if (!isUsableOutput(returned) || returned.getItem() != stack.getItem()) return false;
            // GregTech tools come back as the same tool with their wear recorded in NBT, so the tags may differ.
            return stack.getItemDamage() == StackKey.WILDCARD_DAMAGE
                || returned.getItemDamage() == stack.getItemDamage();
        } catch (Exception ignored) {
            return false;
        }
    }

    static boolean isUsableOutput(ItemStack stack) {
        return stack != null && stack.getItem() != null && stack.stackSize > 0;
    }

    private StackKey stackKey(ItemStack stack) {
        Object key = Item.itemRegistry.getNameForObject(stack.getItem());
        String itemId = key == null ? stack.getDisplayName() : String.valueOf(key);
        String nbt = stack.hasTagCompound() ? stack.getTagCompound()
            .toString() : "";
        return new StackKey(itemId, stack.getItemDamage(), nbt);
    }

    private void add(RecipeDefinition definition) {
        catalog.add(definition);
        fingerprintDigest.update(
            definition.getId()
                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    /** Reads the fluid container registry: every cell, bucket, and capsule with its empty form and capacity. */
    private void loadContainers() {
        containers.clear();
        for (FluidContainerRegistry.FluidContainerData data : FluidContainerRegistry
            .getRegisteredFluidContainerData()) {
            if (data == null || !validFluid(data.fluid)
                || !isUsableOutput(data.filledContainer)
                || !isUsableOutput(data.emptyContainer)) continue;
            String fluid = data.fluid.getFluid()
                .getName();
            List<FluidContainer> list = containers.get(fluid);
            if (list == null) containers.put(fluid, list = new ArrayList<FluidContainer>());
            list.add(
                new FluidContainer(
                    stackKey(data.emptyContainer),
                    stackKey(data.filledContainer),
                    fluid,
                    data.fluid.amount,
                    Hazards.harmsCarrier(stackKey(data.filledContainer))));
        }
    }

    /**
     * Pouring a filled cell or bucket into a machine yields its fluid; the empty container that comes back is not
     * planned on. Filling an empty one from a tank or sink holding the fluid yields the filled container.
     */
    private void addContainerRecipes() {
        for (List<FluidContainer> list : containers.values()) for (FluidContainer container : list) {
            String fluid = container.getFluid();
            StackKey filled = container.getFilled();
            add(
                new RecipeDefinition(
                    "fill:" + filled.canonical(),
                    "fluid_container_registry",
                    RecipeStation.FLUID_SOURCE,
                    fluid,
                    filled,
                    1,
                    Arrays.asList(new IngredientRequirement(Arrays.asList(container.getEmpty()), 1, true)),
                    1,
                    1,
                    false,
                    true,
                    null,
                    null,
                    container.isHazardous()));
            add(
                new RecipeDefinition(
                    "pour:" + filled.canonical(),
                    "fluid_container_registry",
                    RecipeStation.FLUID_CONTAINER,
                    "fluid container",
                    Fluids.bulk(fluid),
                    container.getCapacity(),
                    Arrays.asList(new IngredientRequirement(Arrays.asList(filled), 1, true)),
                    1,
                    1,
                    false,
                    true,
                    null,
                    null,
                    container.isHazardous()));
        }
    }

    private void finish() {
        addContainerRecipes();
        byte[] digest = fingerprintDigest.digest();
        StringBuilder out = new StringBuilder(digest.length * 2);
        for (int i = 0; i < digest.length; i++) out.append(String.format("%02x", digest[i] & 0xff));
        fingerprint = out.toString();
        state = State.READY;
    }

    private ItemStack[] stackArrayField(Object object, String name) {
        try {
            Field field = object.getClass()
                .getField(name);
            Object value = field.get(object);
            return value instanceof ItemStack[] ? (ItemStack[]) value : new ItemStack[0];
        } catch (Exception ignored) {
            return new ItemStack[0];
        }
    }

    private static FluidStack[] fluidArrayField(Object object, String name) {
        try {
            Field field = object.getClass()
                .getField(name);
            Object value = field.get(object);
            if (value instanceof FluidStack[]) {
                List<FluidStack> present = new ArrayList<FluidStack>();
                for (FluidStack stack : (FluidStack[]) value) if (stack != null) present.add(stack);
                return present.toArray(new FluidStack[0]);
            }
        } catch (Exception ignored) {}
        return new FluidStack[0];
    }

    private int arrayLengthField(Object object, String name) {
        try {
            Object value = object.getClass()
                .getField(name)
                .get(object);
            return value == null ? 0 : java.lang.reflect.Array.getLength(value);
        } catch (Exception ignored) {
            return 0;
        }
    }

    private int[] intArrayField(Object object, String name) {
        try {
            Object value = object.getClass()
                .getField(name)
                .get(object);
            return value instanceof int[] ? (int[]) value : new int[0];
        } catch (Exception ignored) {
            return new int[0];
        }
    }

    private int intField(Object object, String name) {
        try {
            return object.getClass()
                .getField(name)
                .getInt(object);
        } catch (Exception ignored) {
            return 0;
        }
    }

    private int privateIntField(Object object, String name, int fallback) {
        Class<?> type = object.getClass();
        while (type != null) {
            try {
                Field field = type.getDeclaredField(name);
                field.setAccessible(true);
                return field.getInt(object);
            } catch (Exception ignored) {
                type = type.getSuperclass();
            }
        }
        return fallback;
    }

    private boolean booleanField(Object object, String name) {
        try {
            return object.getClass()
                .getField(name)
                .getBoolean(object);
        } catch (Exception ignored) {
            return false;
        }
    }

    private static String safeMessage(Exception ex) {
        String message = ex.getMessage();
        return message == null ? "unknown"
            : message.replace('\r', ' ')
                .replace('\n', ' ');
    }
}
