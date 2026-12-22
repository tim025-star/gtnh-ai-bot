package dev.nottambok.gtnhaibot.client;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FileWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Queue;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;

import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityClientPlayerMP;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraft.client.gui.inventory.GuiChest;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.ContainerChest;
import net.minecraft.inventory.ContainerFurnace;
import net.minecraft.inventory.ContainerPlayer;
import net.minecraft.inventory.ContainerWorkbench;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.ISidedInventory;
import net.minecraft.inventory.InventoryLargeChest;
import net.minecraft.inventory.Slot;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.network.play.client.C07PacketPlayerDigging;
import net.minecraft.network.play.client.C08PacketPlayerBlockPlacement;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.tileentity.TileEntityChest;
import net.minecraft.tileentity.TileEntityFurnace;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.MathHelper;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.Vec3;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.FluidContainerRegistry;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.FluidTankInfo;
import net.minecraftforge.fluids.IFluidContainerItem;
import net.minecraftforge.fluids.IFluidHandler;
import net.minecraftforge.oredict.OreDictionary;

import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.InputEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import dev.nottambok.gtnhaibot.client.StorageMemory.ChestKey;
import dev.nottambok.gtnhaibot.client.actions.TrackedAction;
import dev.nottambok.gtnhaibot.client.build.BuildExecutor;
import dev.nottambok.gtnhaibot.client.build.BuildPlan;
import dev.nottambok.gtnhaibot.client.build.BuildPlanner;
import dev.nottambok.gtnhaibot.client.build.BuildPlans;
import dev.nottambok.gtnhaibot.client.build.BuiltLine;
import dev.nottambok.gtnhaibot.client.build.BuiltLines;
import dev.nottambok.gtnhaibot.client.build.LineTender;
import dev.nottambok.gtnhaibot.client.build.PartCatalog;
import dev.nottambok.gtnhaibot.client.build.Parts;
import dev.nottambok.gtnhaibot.client.build.SiteFinder;
import dev.nottambok.gtnhaibot.client.build.Station;
import dev.nottambok.gtnhaibot.client.build.WorkHost;
import dev.nottambok.gtnhaibot.client.build.WorldBlockGrid;
import dev.nottambok.gtnhaibot.client.crafting.CraftPlan;
import dev.nottambok.gtnhaibot.client.crafting.CraftPlanner;
import dev.nottambok.gtnhaibot.client.crafting.FluidContainer;
import dev.nottambok.gtnhaibot.client.crafting.Fluids;
import dev.nottambok.gtnhaibot.client.crafting.Hazards;
import dev.nottambok.gtnhaibot.client.crafting.IngredientRequirement;
import dev.nottambok.gtnhaibot.client.crafting.LiveRecipeIndex;
import dev.nottambok.gtnhaibot.client.crafting.MachineRecipe;
import dev.nottambok.gtnhaibot.client.crafting.MultiblockCapability;
import dev.nottambok.gtnhaibot.client.crafting.RecipeDefinition;
import dev.nottambok.gtnhaibot.client.crafting.RecipeStation;
import dev.nottambok.gtnhaibot.client.crafting.ResourceLedger;
import dev.nottambok.gtnhaibot.client.crafting.StackKey;
import dev.nottambok.gtnhaibot.client.line.LineDesign;
import dev.nottambok.gtnhaibot.client.line.LinePlanner;
import dev.nottambok.gtnhaibot.client.line.MachineCatalog;
import dev.nottambok.gtnhaibot.client.machines.GregTechBlocks;
import dev.nottambok.gtnhaibot.client.machines.GregTechMachines;
import dev.nottambok.gtnhaibot.client.machines.GregTechMultiblocks;
import dev.nottambok.gtnhaibot.client.machines.SettingSwitch;
import dev.nottambok.gtnhaibot.client.navigation.GridPathfinder;
import dev.nottambok.gtnhaibot.client.navigation.GridPathfinder.Goal;
import dev.nottambok.gtnhaibot.client.navigation.GridPathfinder.Pos;
import dev.nottambok.gtnhaibot.client.navigation.PlayerNavigator;
import dev.nottambok.gtnhaibot.client.power.PowerPlanner;
import dev.nottambok.gtnhaibot.client.power.PowerSurvey;
import dev.nottambok.gtnhaibot.client.power.PowerTiers;

public class ClientBotController {

    private static final int MAX_BREAK_TICKS = 600;

    private static final int MAX_DIG_CONFIRM_TICKS = 40;

    private static final int DIG_FACE = 1;
    private static final int MAX_OPEN_WAIT_TICKS = 200;
    private static final int MAX_SYNC_WAIT_TICKS = 400;
    /** A smelt takes 200 ticks, so a furnace whose cook progress and input stand still this long has stopped. */
    private static final int FURNACE_STALL_TICKS = 300;
    /** Idle ticks a machine may show beyond twice its recipe time before the step is called stalled. */
    private static final int MACHINE_STALL_TICKS = 300;
    private static final int MACHINE_CIRCUIT_WAIT_TICKS = 40;
    /** A loaded machine that has not started by then is unpowered, switched off, or knows another recipe. */
    private static final int MACHINE_START_TICKS = 100;
    private static final int MACHINE_SYNC_TICKS = 5;
    private static final int SINGLE_CHEST_SLOTS = 27;
    /**
     * Times a craft plans again because a chanced output, or a cleanroom that is not fully clean, made less than its
     * average; each round only runs what the remaining shortfall needs, so this bounds what bad luck may use up.
     */
    private static final int MAX_CHANCE_ROUNDS = 3;
    /** Making nothing at all is taken for the machine refusing the recipe, not bad luck, when it was this unlikely. */
    private static final double UNLUCKY_ENOUGH = 0.01D;
    private static final int MACHINE_SCAN_INTERVAL_TICKS = 40;
    /** Machine scans between two structure checks of a known multiblock, which walk its whole structure. */
    private static final int MULTIBLOCK_RECHECK_SCANS = 15;
    /** The most known multiblocks whose structure one scan checks again, so no tick checks them all. */
    private static final int MULTIBLOCK_RECHECKS_PER_SCAN = 2;
    /** A controller GUI syncs formed state, maintenance, and the last recipe search over its first ticks. */
    private static final int MULTIBLOCK_SYNC_TICKS = 10;
    /** An idle multiblock looks for a recipe only every 100 ticks, unless it was just switched on. */
    private static final int MULTIBLOCK_START_TICKS = 300;
    /** Idle this long after running, a multiblock has nothing left it can run. */
    private static final int MULTIBLOCK_IDLE_TICKS = 120;
    private static final int RECIPE_INDEX_CHECK_TICKS = 200;
    private static final int MAX_SNAPSHOT_MACHINES = 30;
    /** Cells looked at to tell whether the bot can walk to a place for a line. */
    private static final int MAX_SITE_PATH_NODES = 12000;
    private static final int PLAN_MAX_NODES = 400000;
    private static final int PLAN_MAX_DEPTH = 24;
    private static final long PLAN_MAX_MILLIS = 4000L;
    /**
     * Fuels the bot may burn, cheapest first, by registry id or ore-dictionary name. Anything else that burns (chests,
     * tools, wooden machines) stays out of the furnace.
     */
    private static final String[] FURNACE_FUELS = { "minecraft:coal", "fuelCoke", "plankWood", "logWood", "stickWood",
        "minecraft:coal_block", "blockCoal" };
    private static final String GOAL_FILE = "config/gtnh-ai-bot-goals.properties";
    private static final String CONFIG_DIR = "config";
    private static final String LINES_FILE_PREFIX = "gtnh-ai-bot-lines-";
    private static final int MAX_SNAPSHOT_LINES = 10;
    static final int MAX_PASSES = 1000;
    /** No longer than a restocked line runs. */
    static final int MAX_PASS_MINUTES = LineTender.STOCK_MINUTES;
    static final int DEFAULT_PASS_MINUTES = 10;
    private static final int CHEST_SCAN_RADIUS_CHUNKS = 3;
    private static final int CHEST_DISCOVERY_INTERVAL_TICKS = 200;
    private static final int CHEST_OPEN_REFRESH_INTERVAL_TICKS = 8;
    private static final int STORAGE_SAVE_INTERVAL_TICKS = 200;
    /** Unscanned chests farther than this are left for a later craft; known contents are used from any distance. */
    private static final int STORAGE_SCAN_RANGE = 64;
    /**
     * A storage scan round opens at most this many chests, for at most this long, then plans again; a craft scans at
     * most {@link #MAX_SCAN_ROUNDS} rounds.
     */
    private static final int MAX_SCAN_CHESTS = 12;
    private static final long MAX_SCAN_MILLIS = 90000L;
    private static final int MAX_SCAN_ROUNDS = 8;
    /** Times a craft may replan because remembered storage turned out different. */
    private static final int MAX_STORAGE_REPLANS = 3;
    /** Chests a craft tries when storing away items its plan does not use. */
    private static final int MAX_STASH_CHESTS = 6;
    /** Machines a craft opens to read their tanks when its plan lacks a fluid. */
    private static final int MAX_TANK_SURVEY = 8;
    /** Ticks to wait for a pour to sync back to the open GUI, and pours that may fail before the step does. */
    /** The longest a fluid move waits for its result to show before it counts as having done nothing. */
    private static final int FLUID_WAIT_TICKS = 20;
    private static final int MAX_POUR_FAILURES = 3;
    private static final String SINK_CLASS = "net.blay09.mods.cookingforblockheads.tile.TileSink";
    /** Tanks whose right-click fills the held container: BuildCraft (and Iron Tanks) and Railcraft tanks, and sinks. */
    private static final String[] FLUID_SOURCE_CLASSES = { "buildcraft.factory.TileTank",
        "mods.railcraft.common.blocks.machine.TileTank", SINK_CLASS };
    /** Food items fetched to restock the reserve, and the trip length that calls for a reserve. */
    private static final int FOOD_FETCH_ITEMS = 8;
    private static final int LONG_TRIP_BLOCKS = 64;
    private static final int BLOCK_SCAN_RADIUS_CHUNKS = 3;
    private static final int BLOCK_SCAN_INTERVAL_TICKS = 20;
    private static final int MAX_BLOCK_QUERY_RESULTS = 40;
    private static final int MAX_SNAPSHOT_BLOCKS = 40;
    private static final int MAX_SNAPSHOT_CHESTS = 8;
    private static final int COMMAND_REPLY_TICKS = 10;
    /** Beyond the food's eating time, how long the server's answer may take. */
    private static final int EAT_LATENCY_TICKS = 40;
    /** Least hunger a food in storage must restore now to be worth fetching. */
    private static final int MIN_FETCH_HUNGER = 2;
    private static final int DROP_SPAWN_TICKS = 10;
    private static final int MAX_COLLECT_TICKS = 200;
    private static final double DROP_SEARCH_RADIUS = 4.0D;
    private static final int AUTO_EAT_RETRY_TICKS = 200;
    private static final long COMPANION_IDLE_MS = 60000L;
    /** How long without keyboard or mouse input before a bot the companion has used counts as unattended. */
    private static final long HUMAN_IDLE_MS = 60000L;
    /** How long a dead bot shows the death screen, so a person back at the keyboard can claim it, before respawning. */
    private static final long RESPAWN_DELAY_MS = 5000L;
    private static final String COLD_CHUNK_CACHE_FILE = "config/gtnh-ai-bot-chunk-cold-cache.tsv";
    private static final int COLD_CHUNK_CACHE_SAVE_INTERVAL_TICKS = 200;
    private static final int MAX_COLD_CONTEXT_LINES = 40;

    private final Deque<ClientTask> tasks = new ArrayDeque<ClientTask>();
    private LiveRecipeIndex recipeIndex = new LiveRecipeIndex();
    private final ItemSearch itemSearch = new ItemSearch();
    /** Plans take seconds in a large pack, so they run off the client thread, one at a time. */
    private final ExecutorService planningThread = Executors.newSingleThreadExecutor(new ThreadFactory() {

        @Override
        public Thread newThread(Runnable runnable) {
            Thread thread = new Thread(runnable, "GTNH AI Bot planner");
            thread.setDaemon(true);
            return thread;
        }
    });
    /** GregTech machines near the player, refreshed on the client thread and read by the bridge. */
    private volatile List<GregTechMachines.Machine> machines = Collections.emptyList();
    /** The multiblock controllers among {@link #machines}, with what their structure check found. */
    private volatile List<GregTechMultiblocks.Multiblock> multiblocks = Collections.emptyList();
    private int multiblockScans;
    /** The scan that last checked each controller's structure. */
    private final Map<BlockPos, Integer> multiblockChecks = new HashMap<BlockPos, Integer>();
    /**
     * Fluid the bot left in input hatches, by hatch: whole containers pour more than a recipe may use. A hatch holding
     * no more than this of it is the bot's to pour onto; one holding anything else is someone else's.
     */
    private final Map<BlockPos, FluidStack> hatchLeftovers = new HashMap<BlockPos, FluidStack>();
    /**
     * Fluid the bot left in single-block machines' input and output tanks, and the most of it: only that is its own to
     * use or drain, as {@link #hatchLeftovers} is in hatches.
     */
    private final Map<BlockPos, FluidStack[]> machineFluidLeftovers = new HashMap<BlockPos, FluidStack[]>();
    /** Tanks and sinks near the player that fill a held container on right-click. */
    private List<FluidSource> fluidSources = Collections.emptyList();
    /** GregTech storage tanks near the player; what they hold is read from their GUI into {@link #machineTanks}. */
    private List<BlockPos> storageTanks = Collections.emptyList();
    /** The inside of each running cleanroom near the player, by its controller. */
    private Map<BlockPos, GregTechMachines.Cleanroom> cleanrooms = Collections.emptyMap();
    /** Generators, fluid sources, and tanks near the player, found by the machine scan. */
    private volatile PowerSurvey powerSurvey = PowerSurvey.EMPTY;
    /** Whether a tile entity class is one of {@link #FLUID_SOURCE_CLASSES} or extends one. */
    private final Map<Class<?>, Boolean> fluidSourceClasses = new HashMap<Class<?>, Boolean>();
    private int machineScanCooldown;
    private int recipeIndexCheckCooldown;
    /** Input tanks of machines whose GUI the bot opened on this server; the client sees them only through the GUI. */
    private final Map<BlockPos, TankReading> machineTanks = new HashMap<BlockPos, TankReading>();
    /** The dimension {@link #machineTanks} positions are in. */
    private int tankDimension;
    private final Map<String, TrackedAction> trackedActions = new LinkedHashMap<String, TrackedAction>();
    private final PlayerNavigator navigator = new PlayerNavigator();
    private final ContainerSync containerSync = new ContainerSync();
    private final ChatLog chatLog = new ChatLog();
    private final boolean serverCommandsAllowed;
    /** When the companion last sent an action; the bot counts as unattended for a while after it. */
    private volatile long lastCompanionActionMs;
    /** Whether the companion has driven the player since the game started. */
    private volatile boolean companionUsed;
    /** When a person last pressed a key or used the mouse in this client. */
    private long lastHumanInputMs;
    /** The last safety disconnect or death, kept for the companion until it sends an action while connected again. */
    private volatile JsonObject lastInterruption;
    /**
     * Machine settings the bot changed and has not yet seen back at their old value, with that value. Players'
     * automation depends on them, so they are reported until a freshly opened GUI shows them put back. Kept across
     * tasks, stops, deaths, and reconnects; another server or world clears it.
     */
    private final Map<SettingKey, Boolean> settingsLedger = new LinkedHashMap<SettingKey, Boolean>();
    private String settingsServer;
    /** A safety disconnect is under way; cleared once the world is gone. */
    private boolean leaving;
    /** When the player was first seen dead, or 0 while it lives. */
    private long diedAtMs;
    private boolean respawnRequested;
    /** Whether the last client tick ran in a world. */
    private boolean inWorld;
    /** Lines laid out by planBuild, which buildLine names by id; kept as long as {@link #settingsLedger}. */
    private final BuildPlans buildPlans = new BuildPlans();
    /** The lines the bot has built on the current server, which tendLine names by the id of their plan. */
    private BuiltLines builtLines = new BuiltLines(null, null);
    /** Plans laid out since the game started, to give each an id of its own. */
    private int buildPlanCount;
    /** Whether the machine catalog has been read ahead of the first designLine. */
    private boolean machineCatalogRead;
    private int autoEatCooldown;
    /** The chests of the current server; switched when the client joins another server or world. */
    private StorageMemory storage = new StorageMemory(null);
    private String storageServer;
    private final Map<ChunkKey, ChunkBlockCache> nearbyChunkBlockCache = new HashMap<ChunkKey, ChunkBlockCache>();
    private final Map<ChunkKey, ChunkBlockCache> coldChunkBlockCache = new HashMap<ChunkKey, ChunkBlockCache>();
    private final Map<String, List<BlockPos>> nearbyBlockIndex = new HashMap<String, List<BlockPos>>();
    private final Map<String, List<BlockPos>> coldBlockIndex = new HashMap<String, List<BlockPos>>();
    private final Set<ChunkKey> pendingChunkRefresh = new HashSet<ChunkKey>();
    private final Queue<FutureTask<String>> apiCalls = new ConcurrentLinkedQueue<FutureTask<String>>();
    private int chestScanCooldown;
    private int chestOpenRefreshCooldown;
    private int storageSaveCooldown;
    private int blockScanCooldown;
    private int coldChunkCacheSaveCooldown;
    private int lastBlockCacheDim = Integer.MIN_VALUE;
    private boolean coldChunkCacheLoaded;
    private boolean coldChunkCacheDirty;
    private final Properties goals = new Properties();
    private boolean goalsLoaded;
    private String controlSource = "idle";
    private long controlRevision;

    public ClientBotController() {
        this(false);
    }

    public ClientBotController(boolean serverCommandsAllowed) {
        this.serverCommandsAllowed = serverCommandsAllowed;
    }

    private void markCompanionAction() {
        lastCompanionActionMs = System.currentTimeMillis();
        companionUsed = true;
        // An action queued while still disconnected must not hide why the bot left.
        if (inWorld) lastInterruption = null;
    }

    /** The companion is driving the player: it has queued work, or sent an action recently (it may be planning). */
    private synchronized boolean companionInControl() {
        for (ClientTask task : tasks) if (task.actionId != null) return true;
        return System.currentTimeMillis() - lastCompanionActionMs < COMPANION_IDLE_MS;
    }

    /** A line tended for hours leaves the player as alone as the companion does, also when started in the game. */
    private synchronized boolean isTending() {
        for (ClientTask task : tasks) if (task.kind == TaskKind.TEND) return true;
        return false;
    }

    /**
     * No one is watching out for the player: the companion is driving it, or it used the bot and nobody has touched the
     * keyboard or mouse since. A bot left idle after a task still needs protecting.
     */
    static boolean unattended(boolean companionInControl, boolean companionUsed, long sinceHumanInputMs) {
        return companionInControl || companionUsed && sinceHumanInputMs >= HUMAN_IDLE_MS;
    }

    /** Mouse look and clicks outside a GUI arrive only as events, so polling would miss them. */
    @SubscribeEvent
    public void onMouseInput(InputEvent.MouseInputEvent event) {
        lastHumanInputMs = System.currentTimeMillis();
    }

    private void pollHumanInput() {
        boolean pressed = Mouse.isButtonDown(0) || Mouse.isButtonDown(1) || Mouse.isButtonDown(2);
        for (int key = 1; !pressed && key < Keyboard.KEYBOARD_SIZE; key++) pressed = Keyboard.isKeyDown(key);
        if (pressed) lastHumanInputMs = System.currentTimeMillis();
    }

    public ContainerSync getContainerSync() {
        return containerSync;
    }

    public ChatLog getChatLog() {
        return chatLog;
    }

    public boolean areServerCommandsAllowed() {
        return serverCommandsAllowed;
    }

    /** Queues a slash command to be sent as the player; it completes with the server's chat reply. */
    public synchronized String enqueueServerCommand(String actionId, String command) {
        TrackedAction existing = trackedActions.get(actionId);
        if (existing != null) return actionResponse(existing);
        TrackedAction action = new TrackedAction(actionId, "command");
        recordAction(action);
        markCompanionAction();
        ClientTask task = ClientTask.serverCommand(command);
        task.actionId = actionId;
        tasks.add(task);
        controlSource = "web";
        controlRevision++;
        return actionResponse(action);
    }

    public synchronized String enqueue(String commandLine) {
        ParsedCommand parsed = parse(commandLine);
        if (parsed.error != null) {
            return parsed.error;
        }
        if (parsed.task != null) {
            tasks.add(parsed.task);
        }
        return "QUEUED";
    }

    public synchronized String enqueueFromWeb(String commandLine) {
        controlSource = "web";
        controlRevision++;
        return enqueue(commandLine);
    }

    public synchronized String enqueueFromWeb(String actionId, String actionType, String commandLine) {
        TrackedAction existing = trackedActions.get(actionId);
        if (existing != null) return actionResponse(existing);
        ParsedCommand parsed = parse(commandLine);
        if (parsed.error != null) throw new IllegalArgumentException(parsed.error);
        TrackedAction action = new TrackedAction(actionId, actionType);
        recordAction(action);
        markCompanionAction();
        if (parsed.task == null) {
            action.complete("Action completed");
        } else {
            parsed.task.actionId = actionId;
            tasks.add(parsed.task);
            controlSource = "web";
            controlRevision++;
        }
        return actionResponse(action);
    }

    public synchronized String completeImmediateAction(String actionId, String actionType, String result) {
        TrackedAction existing = trackedActions.get(actionId);
        if (existing != null) return actionResponse(existing);
        TrackedAction action = new TrackedAction(actionId, actionType);
        recordAction(action);
        markCompanionAction();
        if ("selectItem".equals(actionType) && !result.startsWith("HELD ")) action.fail(result);
        else action.complete(result);
        return actionResponse(action);
    }

    public synchronized String trackedActionJson(String actionId) {
        TrackedAction action = trackedActions.get(actionId);
        return action == null ? null : actionResponse(action);
    }

    public synchronized boolean hasControlRevision(long revision) {
        return controlRevision == revision;
    }

    private void recordAction(TrackedAction action) {
        Iterator<TrackedAction> cached = trackedActions.values()
            .iterator();
        while (trackedActions.size() >= 500 && cached.hasNext()) {
            if (cached.next()
                .isTerminal()) cached.remove();
        }
        if (trackedActions.size() >= 500) throw new IllegalStateException("Too many pending Minecraft actions");
        trackedActions.put(action.getId(), action);
    }

    public synchronized String enqueueFromGame(String commandLine) {
        ParsedCommand parsed = parse(commandLine);
        // Informational commands (status, diagnose, refresh) and invalid input reply without taking control.
        if (parsed.error != null) return parsed.error;
        stopAll();
        if (parsed.task != null) {
            tasks.add(parsed.task);
            controlSource = "game";
            controlRevision++;
        }
        return "QUEUED";
    }

    public synchronized String prompt(String prompt) {
        loadGoalsIfNeeded();
        String key = prompt.toLowerCase()
            .trim();
        String script = goals.getProperty(key);
        if (script == null || script.trim()
            .length() == 0) {
            return "No local macro available";
        }
        int queued = 0;
        String[] steps = script.split(";");
        for (int i = 0; i < steps.length; i++) {
            ParsedCommand parsed = parse(steps[i].trim());
            if (parsed.task != null && parsed.error == null) {
                tasks.add(parsed.task);
                queued++;
            }
        }
        return "QUEUED " + queued + " local steps";
    }

    public synchronized void stopAll() {
        stopTasks(true);
    }

    /**
     * Clears the queue. A stopped craft's changed machine settings go back first when asked, by a task of their own;
     * stopping that task leaves them, as a death or disconnect does, and they are reported.
     */
    private void stopTasks(boolean restoreSettings) {
        Minecraft minecraft = Minecraft.getMinecraft();
        if (minecraft != null && minecraft.thePlayer != null) {
            clearOpenCraftingGrid(minecraft, minecraft.thePlayer);
            if (minecraft.thePlayer.openContainer != minecraft.thePlayer.inventoryContainer)
                closeMachine(minecraft, minecraft.thePlayer);
        }
        List<ClientTask> restores = new ArrayList<ClientTask>();
        for (ClientTask task : tasks) {
            TrackedAction action = trackedAction(task);
            String left = leftBehind(task);
            if (restoreSettings && task.kind == TaskKind.CRAFT && hasChangedSettings(task)) {
                // Tracked like an action, so the companion sees the bot at work and what became of it.
                ClientTask restore = ClientTask.restore(task.configuredMachine);
                restore.actionId = "restore-" + java.util.UUID.randomUUID();
                recordAction(new TrackedAction(restore.actionId, "restore"));
                restores.add(restore);
                left = "the bot first goes back to put back the settings it changed on the machine at "
                    + task.configuredMachine
                    + (left == null ? "" : "; until then: " + left);
            }
            if (action != null) action.cancel("Stopped by user" + (left == null ? "" : "; " + left));
            if (left != null && minecraft != null && minecraft.thePlayer != null) minecraft.thePlayer
                .addChatComponentMessage(new ChatComponentText("[GTNH AI Bot] Stopped part way: " + left));
        }
        tasks.clear();
        tasks.addAll(restores);
        navigator.reset();
        controlSource = restores.isEmpty() ? "idle" : "restore";
        controlRevision++;
    }

    public String callOnClientThread(Callable<String> call) throws Exception {
        FutureTask<String> task = new FutureTask<String>(call);
        apiCalls.add(task);
        try {
            return task.get(5L, TimeUnit.SECONDS);
        } catch (ExecutionException ex) {
            if (ex.getCause() instanceof Exception) throw (Exception) ex.getCause();
            throw ex;
        } finally {
            if (!task.isDone()) task.cancel(false);
            apiCalls.remove(task);
        }
    }

    public synchronized String snapshotJson() {
        JsonObject root = new JsonObject();
        Minecraft mc = Minecraft.getMinecraft();
        boolean connected = mc != null && mc.thePlayer != null && mc.theWorld != null;
        root.addProperty("ok", connected);
        root.addProperty("controlSource", controlSource);
        root.addProperty("controlRevision", controlRevision);
        root.addProperty("queuedTasks", tasks.size());
        root.addProperty("tasks", listTasks());
        JsonObject index = new JsonObject();
        index.addProperty(
            "state",
            recipeIndex.getState()
                .name()
                .toLowerCase());
        index.addProperty("recipes", recipeIndex.size());
        index.addProperty("fingerprint", recipeIndex.getFingerprint());
        if (recipeIndex.getError()
            .length() > 0) index.addProperty("error", recipeIndex.getError());
        root.add("recipeIndex", index);
        ClientTask activeTask = tasks.peek();
        if (activeTask != null) {
            TrackedAction activeAction = trackedAction(activeTask);
            if (activeAction != null) root.add("activeAction", activeAction.toJson());
        }
        if (lastInterruption != null) root.add("lastInterruption", lastInterruption);
        String left = worldLeftBehind();
        if (left != null) root.addProperty("leftBehind", left);
        JsonArray lines = linesJson();
        if (lines.size() > 0) root.add("lines", lines);
        if (!connected) return root.toString();
        root.addProperty("player", mc.thePlayer.getCommandSenderName());
        root.addProperty("x", MathHelper.floor_double(mc.thePlayer.posX));
        root.addProperty("y", MathHelper.floor_double(PlayerNavigator.feetY(mc.thePlayer) + 0.01D));
        root.addProperty("z", MathHelper.floor_double(mc.thePlayer.posZ));
        root.addProperty("dimension", mc.theWorld.provider.dimensionId);
        root.addProperty("gameMode", mc.playerController.isInCreativeMode() ? "creative" : "survival");
        root.addProperty("serverCommands", serverCommandsAllowed);
        root.addProperty("health", Math.round(mc.thePlayer.getHealth() * 10.0F) / 10.0F);
        root.addProperty(
            "food",
            mc.thePlayer.getFoodStats()
                .getFoodLevel());
        root.add("hostiles", Survival.hostilesJson(mc.thePlayer, mc.theWorld));
        long dayTime = mc.theWorld.getWorldTime() % 24000L;
        root.addProperty("isNight", dayTime >= 13000L && dayTime < 23000L);
        JsonArray inventory = new JsonArray();
        for (int i = 0; i < mc.thePlayer.inventory.mainInventory.length; i++) {
            ItemStack stack = mc.thePlayer.inventory.mainInventory[i];
            if (stack == null) continue;
            JsonObject item = new JsonObject();
            item.addProperty("slot", i);
            item.addProperty("item", stackKey(stack));
            item.addProperty("damage", stack.getItemDamage());
            item.addProperty("count", stack.stackSize);
            item.addProperty("name", stack.getDisplayName());
            inventory.add(item);
        }
        root.add("inventory", inventory);
        root.addProperty("heldSlot", mc.thePlayer.inventory.currentItem);
        if (mc.objectMouseOver != null && mc.objectMouseOver.typeOfHit == MovingObjectPosition.MovingObjectType.BLOCK) {
            int x = mc.objectMouseOver.blockX, y = mc.objectMouseOver.blockY, z = mc.objectMouseOver.blockZ;
            root.add(
                "lookingAt",
                blockJson(blockKey(mc.theWorld.getBlock(x, y, z), mc.theWorld.getBlockMetadata(x, y, z)), x, y, z));
        }
        root.add("nearbyBlocks", nearbyBlocksJson(mc.thePlayer));
        root.add("storage", storageJson(mc.thePlayer));
        root.add("storageSummary", storage.summaryJson(System.currentTimeMillis()));
        root.add("machines", machinesJson(mc.thePlayer));
        root.add(
            "power",
            powerSurvey.toJson(
                MathHelper.floor_double(mc.thePlayer.posX),
                MathHelper.floor_double(mc.thePlayer.posZ),
                powerSupplies(mc.thePlayer)));
        return root.toString();
    }

    /** The lines tendLine can look after, newest first. */
    private JsonArray linesJson() {
        JsonArray out = new JsonArray();
        List<BuiltLine> built = builtLines.all();
        for (int i = built.size() - 1; i >= 0 && out.size() < MAX_SNAPSHOT_LINES; i--) {
            BuiltLine line = built.get(i);
            JsonObject json = new JsonObject();
            json.addProperty("planId", line.id);
            for (Station station : line.stations) if (station.role == Station.Role.OUTPUT) {
                json.addProperty(
                    "makes",
                    station.perMinute.keySet()
                        .iterator()
                        .next()
                        .canonical());
                json.addProperty("output", station.x + "," + station.y + "," + station.z);
                break;
            }
            json.addProperty("dimension", line.dimension);
            out.add(json);
        }
        return out;
    }

    /**
     * GregTech machines near the bot, one entry per kind, nearest kinds first, so a base with hundreds of machines
     * stays readable. Usable machines are the single-block ones the bot can load and empty, and the multiblocks it may
     * load; a multiblock kind describes its nearest controller.
     */
    private JsonArray machinesJson(final EntityClientPlayerMP player) {
        Map<BlockPos, GregTechMultiblocks.Multiblock> controllers = new HashMap<BlockPos, GregTechMultiblocks.Multiblock>();
        for (GregTechMultiblocks.Multiblock multiblock : multiblocks)
            controllers.put(new BlockPos(multiblock.x, multiblock.y, multiblock.z), multiblock);
        List<GregTechMachines.Machine> sorted = new ArrayList<GregTechMachines.Machine>(machines);
        sorted.sort(new Comparator<GregTechMachines.Machine>() {

            @Override
            public int compare(GregTechMachines.Machine left, GregTechMachines.Machine right) {
                return Double.compare(
                    distSq(player, new BlockPos(left.x, left.y, left.z)),
                    distSq(player, new BlockPos(right.x, right.y, right.z)));
            }
        });
        Map<String, JsonObject> groups = new LinkedHashMap<String, JsonObject>();
        for (GregTechMachines.Machine machine : sorted) {
            JsonObject group = groups.get(machine.name);
            GregTechMultiblocks.Multiblock multiblock = controllers.get(new BlockPos(machine.x, machine.y, machine.z));
            if (group == null) {
                if (groups.size() >= MAX_SNAPSHOT_MACHINES) continue;
                group = new JsonObject();
                group.addProperty("name", machine.name);
                group.addProperty("nearest", machine.x + "," + machine.y + "," + machine.z);
                group.addProperty("maxEuPerTick", multiblock == null ? machine.voltage : multiblock.euPerTick);
                JsonArray maps = new JsonArray();
                for (String map : machine.recipeMaps) maps.add(new JsonPrimitive(map));
                group.add("recipeMaps", maps);
                group.addProperty("count", 0);
                group.addProperty("usable", 0);
                group.addProperty("active", 0);
                if (multiblock != null) {
                    group.addProperty("multiblock", true);
                    if (multiblock.heat >= 0) group.addProperty("heat", multiblock.heat);
                    group.addProperty("inputBuses", multiblock.inputBuses.size());
                    group.addProperty("inputHatches", multiblock.inputHatches.size());
                    group.addProperty("outputBuses", multiblock.outputBuses.size());
                    group.addProperty("outputHatches", multiblock.outputHatches.size());
                    if (multiblock.problem != null) group.addProperty("problem", multiblock.problem);
                }
                groups.put(machine.name, group);
            }
            group.addProperty(
                "count",
                group.get("count")
                    .getAsInt() + 1);
            if (machine.operable || multiblock != null && multiblock.problem == null) group.addProperty(
                "usable",
                group.get("usable")
                    .getAsInt() + 1);
            if (machine.active) group.addProperty(
                "active",
                group.get("active")
                    .getAsInt() + 1);
        }
        JsonArray out = new JsonArray();
        for (JsonObject group : groups.values()) out.add(group);
        return out;
    }

    /**
     * Ranked ways to power a line drawing euPerTick at the voltage tier, from the power survey, the tanks and chests
     * the bot has read, and the fuels and fluid recipes of the recipe index.
     */
    public synchronized String powerPlan(long euPerTick, String voltage) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.thePlayer == null || mc.theWorld == null) return "POWER code=NO_WORLD";
        int tier = PowerTiers.parse(voltage);
        if (tier < 0) return "POWER unknown voltage " + voltage + "; use a tier name such as LV or MV";
        if (euPerTick <= 0) return "POWER euPerTick must be positive";
        if (!recipeIndex.isReady())
            return "POWER the recipe index, which holds fuel values and fluid recipes, is " + recipeIndex.getState()
                .name()
                .toLowerCase(Locale.ROOT) + " (" + recipeIndex.size() + " recipes so far); try again when it is ready";
        List<PowerPlanner.Generator> generators = powerSurvey.generators();
        return PowerPlanner.describe(
            euPerTick,
            tier,
            PowerPlanner.plan(
                euPerTick,
                tier,
                powerSupplies(mc.thePlayer),
                machineMaps(),
                generators,
                recipeIndex.getPowerCatalog()),
            generators,
            3800);
    }

    /** For each recipe map, the most EU/t one of the base's machines for it lets a recipe draw. */
    private Map<String, Long> machineMaps() {
        // Formed multiblocks count with the EU/t their hatches allow; a controller alone is no machine yet.
        Set<BlockPos> controllers = new HashSet<BlockPos>();
        Map<String, Long> maps = new HashMap<String, Long>();
        for (GregTechMultiblocks.Multiblock multiblock : multiblocks) {
            controllers.add(new BlockPos(multiblock.x, multiblock.y, multiblock.z));
            if (multiblock.euPerTick > 0)
                for (String map : multiblock.recipeMaps) maxVoltage(maps, map, multiblock.euPerTick);
        }
        for (GregTechMachines.Machine machine : machines)
            if (!controllers.contains(new BlockPos(machine.x, machine.y, machine.z)))
                for (String map : machine.recipeMaps) maxVoltage(maps, map, machine.voltage);
        return maps;
    }

    /**
     * Designs a line making perMinute of the item in machines of at most the voltage tier, from the recipe index, the
     * machine catalog, the stock and fluids the bot knows of, and the machines nearby, then ranks ways to power it.
     * Nothing is built.
     */
    public synchronized String designLine(String item, int perMinute, String voltage) {
        Minecraft mc = Minecraft.getMinecraft();
        String problem = lineProblem(mc, perMinute, voltage);
        if (problem != null) return "LINE " + problem;
        List<PowerPlanner.Supply> supplies = powerSupplies(mc.thePlayer);
        LineDesign design = design(mc.thePlayer, item, perMinute, voltage, supplies, lineMachines());
        // The power options get what the design leaves of the 3800 characters, and at least 900.
        String text = design.describe(2900, ITEM_NAMES);
        int powerTier = design.dominantTier();
        if (powerTier < 0) return text;
        // One supply at the tier drawing the most, with transformers for the other tiers, carries the whole peak.
        return text + " | "
            + PowerPlanner.describe(
                design.peak(),
                powerTier,
                powerOptions(design, supplies),
                powerSurvey.generators(),
                3800 - text.length() - 3);
    }

    /** Why no line can be designed now, or null. */
    private String lineProblem(Minecraft mc, int perMinute, String voltage) {
        if (mc == null || mc.thePlayer == null || mc.theWorld == null) return "code=NO_WORLD";
        if (PowerTiers.parse(voltage) < 0) return "unknown voltage " + voltage + "; use a tier name such as LV or MV";
        if (perMinute <= 0) return "perMinute must be positive";
        if (!recipeIndex.isReady()) return "the recipe index is " + recipeIndex.getState()
            .name()
            .toLowerCase(Locale.ROOT) + " (" + recipeIndex.size() + " recipes so far); try again when it is ready";
        if (MachineCatalog.all()
            .isEmpty())
            return "the machine catalog is empty: GregTech's machines could not be read, so no line can be designed";
        return null;
    }

    private LineDesign design(EntityClientPlayerMP player, String item, int perMinute, String voltage,
        List<PowerPlanner.Supply> supplies, List<LinePlanner.Machine> existing) {
        return new LinePlanner(
            recipeIndex.getCatalog(),
            MachineCatalog.all(),
            new LinePlanner.Base(resourceLedger(player, Collections.<BlockPos>emptySet()), supplies, existing))
                .design(StackKey.parse(item), perMinute, PowerTiers.parse(voltage));
    }

    /** Ways to power everything the design runs at once, best first, at the tier drawing the most. */
    private List<PowerPlanner.Option> powerOptions(LineDesign design, List<PowerPlanner.Supply> supplies) {
        return PowerPlanner.plan(
            design.peak(),
            design.dominantTier(),
            supplies,
            machineMaps(),
            powerSurvey.generators(),
            recipeIndex.getPowerCatalog());
    }

    /**
     * Designs a line of new machines, finds a clear place for it near the bot, and lays it out there with its power.
     * The plan is kept for buildLine under its id; nothing is built.
     */
    public synchronized String planBuild(String item, int perMinute, String voltage) {
        Minecraft mc = Minecraft.getMinecraft();
        String problem = lineProblem(mc, perMinute, voltage);
        if (problem != null) return "BUILD " + problem;
        final EntityClientPlayerMP player = mc.thePlayer;
        List<PowerPlanner.Supply> supplies = powerSupplies(player);
        // The base's idle machines stand elsewhere, so the line is planned without them.
        LineDesign design = design(
            player,
            item,
            perMinute,
            voltage,
            supplies,
            Collections.<LinePlanner.Machine>emptyList());
        final ResourceLedger stock = resourceLedger(player, Collections.<BlockPos>emptySet());
        Parts parts = PartCatalog.parts(new Parts.Stock() {

            @Override
            public int count(StackKey key) {
                return stock.count(key);
            }

            @Override
            public boolean craftable(StackKey key) {
                return !recipeIndex.getCatalog()
                    .find(key)
                    .isEmpty();
            }
        });
        if (parts == null) return "BUILD GregTech's pipes, cables and generators could not be read";
        BuildPlanner.Layout layout;
        try {
            layout = BuildPlanner.layout(
                design,
                design.dominantTier() < 0 ? Collections.<PowerPlanner.Option>emptyList()
                    : powerOptions(design, supplies),
                parts,
                ITEM_NAMES);
        } catch (BuildPlanner.Refusal refusal) {
            return "BUILD cannot be planned: " + refusal.getMessage();
        }
        final Pos start = PlayerNavigator.standPosition(mc.theWorld, player);
        if (start == null) return "BUILD the bot is not standing on the ground, so it cannot look for a place";
        final GridPathfinder.Terrain terrain = PlayerNavigator.terrain(mc.theWorld);
        WorldBlockGrid grid = new WorldBlockGrid(mc.theWorld);
        SiteFinder.Site site = SiteFinder.find(
            grid,
            layout.width,
            layout.depth,
            BuildPlanner.HEIGHT,
            start,
            buildNeighbours(player, layout.fuel),
            new SiteFinder.Walk() {

                @Override
                public boolean reaches(Pos stand) {
                    GridPathfinder.Status status = GridPathfinder
                        .find(terrain, start, Goal.standAt(stand), MAX_SITE_PATH_NODES).status;
                    return status == GridPathfinder.Status.FOUND || status == GridPathfinder.Status.ARRIVED;
                }
            });
        if (site == null) return "BUILD found no clear place near the bot that it can walk to: the line needs "
            + layout.width
            + "x"
            + layout.depth
            + " blocks of flat floor with "
            + BuildPlanner.HEIGHT
            + " blocks of air above it"
            + (grid.hasWeather() ? ", all of it under a roof or underground, since GregTech machines explode in rain"
                : "")
            + "; go to such a place, or ask the player to make one";
        BuildPlan plan = BuildPlanner.plan(
            // The time keeps ids from repeating after a restart, so an approval of an old plan never names a new one.
            "plan-" + Long.toString(System.currentTimeMillis(), 36) + "-" + ++buildPlanCount,
            design,
            layout,
            site,
            mc.theWorld.provider.dimensionId,
            parts,
            ITEM_NAMES);
        buildPlans.put(plan);
        return plan.brief(3700);
    }

    /**
     * The player's own approval of a plan, from the in-game command only: without a code it shows the whole plan and
     * the code that confirms it, which the companion is never sent. Returns the lines to show.
     */
    synchronized List<String> approvePlan(String id, String code) {
        BuildPlan plan = buildPlans.get(id);
        if (plan == null) return Collections.singletonList(buildPlans.refusal(id));
        if (code != null) return Collections.singletonList(
            buildPlans.approve(id, code) ? "Plan " + id + " is approved; the bot may build it now"
                : "That is not the plan's current code; type /gtnhbot approve " + id
                    + " to see the plan and a new one");
        List<String> lines = new ArrayList<String>(Arrays.asList(plan.lines()));
        lines.add("To let the bot build this, type /gtnhbot approve " + id + " " + buildPlans.review(id));
        return lines;
    }

    /** Where a line should be close to: the middle of the known chests around the bot, and the base's fuel. */
    private List<Pos> buildNeighbours(EntityClientPlayerMP player, String fuel) {
        List<Pos> near = new ArrayList<Pos>();
        long x = 0L, y = 0L, z = 0L;
        int chests = 0;
        for (StorageMemory.Chest chest : usableChests(player)) {
            if (distSq(player, new BlockPos(chest.key.x, chest.key.y, chest.key.z)) > 64.0D * 64.0D) continue;
            x += chest.key.x;
            y += chest.key.y;
            z += chest.key.z;
            chests++;
        }
        if (chests > 0) near.add(new Pos((int) (x / chests), (int) (y / chests), (int) (z / chests)));
        int[] source = powerSurvey.locate(fuel);
        if (source != null) near.add(new Pos(source[0], source[1], source[2]));
        return near;
    }

    /** The base's electric machines as a line design sees them: free when idle and not part of another line. */
    private List<LinePlanner.Machine> lineMachines() {
        List<LinePlanner.Machine> out = new ArrayList<LinePlanner.Machine>();
        Set<BlockPos> controllers = new HashSet<BlockPos>();
        for (GregTechMultiblocks.Multiblock multiblock : multiblocks) {
            controllers.add(new BlockPos(multiblock.x, multiblock.y, multiblock.z));
            out.add(
                new LinePlanner.Machine(
                    multiblock.name,
                    multiblock.recipeMaps,
                    PowerTiers.tierOf(multiblock.euPerTick),
                    multiblock.euPerTick,
                    multiblock.heat,
                    true,
                    !multiblock.active && multiblock.problem == null,
                    multiblock.x + "," + multiblock.y + "," + multiblock.z));
        }
        for (GregTechMachines.Machine machine : machines) {
            if (!machine.electric || controllers.contains(new BlockPos(machine.x, machine.y, machine.z))) continue;
            // A machine with covers is part of someone's automation even while it waits for input.
            out.add(
                new LinePlanner.Machine(
                    machine.name,
                    machine.recipeMaps,
                    PowerTiers.tierOf(machine.voltage),
                    machine.voltage,
                    -1,
                    false,
                    machine.operable && !machine.active,
                    machine.x + "," + machine.y + "," + machine.z));
        }
        return out;
    }

    /** Item display names for line designs; null for fluids and unknown items. */
    private static final LineDesign.Names ITEM_NAMES = new LineDesign.Names() {

        @Override
        public String of(StackKey key) {
            Object item = Item.itemRegistry.getObject(key.getItemId());
            if (!(item instanceof Item)) return null;
            try {
                return new ItemStack((Item) item, 1, key.getDamage() == StackKey.WILDCARD_DAMAGE ? 0 : key.getDamage())
                    .getDisplayName();
            } catch (RuntimeException ex) {
                // Some mods' items throw for a damage value they do not define.
                return null;
            }
        }
    };

    private static void maxVoltage(Map<String, Long> maps, String map, long voltage) {
        Long known = maps.get(map);
        if (known == null || known.longValue() < voltage) maps.put(map, Long.valueOf(voltage));
    }

    /** The base's fluids as the power survey sees them, with the GT tanks the bot has read and fluid in chests. */
    private List<PowerPlanner.Supply> powerSupplies(EntityClientPlayerMP player) {
        List<PowerSurvey.Reading> readings = new ArrayList<PowerSurvey.Reading>();
        for (BlockPos at : storageTanks) {
            TankReading tank = machineTanks.get(at);
            if (tank != null && tank.fluid != null)
                readings.add(new PowerSurvey.Reading(at.x, at.y, at.z, tank.fluid, tank.amount));
        }
        Map<String, Long> contained = new HashMap<String, Long>();
        for (StorageMemory.Chest chest : usableChests(player))
            for (Map.Entry<StackKey, Integer> entry : chest.items.entrySet()) {
                FluidStack fluid = containedFluid(entry.getKey());
                if (fluid == null) continue;
                String name = fluid.getFluid()
                    .getName();
                Long known = contained.get(name);
                contained.put(
                    name,
                    Long.valueOf(
                        (known == null ? 0L : known.longValue()) + (long) fluid.amount * entry.getValue()
                            .intValue()));
            }
        return powerSurvey.supplies(readings, contained);
    }

    /**
     * The highest voltage among the usable machines of each recipe map, leaving out those a craft found unusable, and
     * when asked only those inside a running cleanroom.
     */
    private Map<String, Long> machineVoltage(Set<BlockPos> unusable, boolean inCleanroom) {
        Map<String, Long> voltage = new HashMap<String, Long>();
        for (GregTechMachines.Machine machine : machines) {
            if (!machine.operable || unusable.contains(new BlockPos(machine.x, machine.y, machine.z))
                || inCleanroom && !inCleanroom(machine)) continue;
            for (String map : machine.recipeMaps) {
                Long current = voltage.get(map);
                if (current == null || current.longValue() < machine.voltage)
                    voltage.put(map, Long.valueOf(machine.voltage));
            }
        }
        return voltage;
    }

    private boolean inCleanroom(GregTechMachines.Machine machine) {
        for (GregTechMachines.Cleanroom room : cleanrooms.values())
            if (room.contains(machine.x, machine.y, machine.z)) return true;
        return false;
    }

    private void scanNearbyMachines(Minecraft mc) {
        if (mc.theWorld == null || mc.thePlayer == null) return;
        int playerChunkX = MathHelper.floor_double(mc.thePlayer.posX) >> 4;
        int playerChunkZ = MathHelper.floor_double(mc.thePlayer.posZ) >> 4;
        List<GregTechMachines.Machine> found = new ArrayList<GregTechMachines.Machine>();
        List<FluidSource> sources = new ArrayList<FluidSource>();
        List<BlockPos> tanks = new ArrayList<BlockPos>();
        List<GregTechMultiblocks.Multiblock> foundMultiblocks = new ArrayList<GregTechMultiblocks.Multiblock>();
        // What was seen outside this scan's area is kept: searching far chests must not make the base's machines
        // vanish from the plan.
        for (GregTechMachines.Machine machine : machines)
            if (!inScanArea(machine.x, machine.z, playerChunkX, playerChunkZ)) found.add(machine);
        int scan = multiblockScans++;
        Map<BlockPos, GregTechMultiblocks.Multiblock> checked = new HashMap<BlockPos, GregTechMultiblocks.Multiblock>();
        for (GregTechMultiblocks.Multiblock multiblock : multiblocks) {
            if (!inScanArea(multiblock.x, multiblock.z, playerChunkX, playerChunkZ)) foundMultiblocks.add(multiblock);
            else checked.put(new BlockPos(multiblock.x, multiblock.y, multiblock.z), multiblock);
        }
        int rechecks = 0;
        for (FluidSource source : fluidSources)
            if (!inScanArea(source.at.x, source.at.z, playerChunkX, playerChunkZ)) sources.add(source);
        for (BlockPos tank : storageTanks) if (!inScanArea(tank.x, tank.z, playerChunkX, playerChunkZ)) tanks.add(tank);
        Map<BlockPos, GregTechMachines.Cleanroom> rooms = new HashMap<BlockPos, GregTechMachines.Cleanroom>();
        for (Map.Entry<BlockPos, GregTechMachines.Cleanroom> room : cleanrooms.entrySet())
            if (!inScanArea(room.getKey().x, room.getKey().z, playerChunkX, playerChunkZ))
                rooms.put(room.getKey(), room.getValue());
        PowerSurvey.Scan powerScan = powerSurvey.rescan(playerChunkX, playerChunkZ, CHEST_SCAN_RADIUS_CHUNKS);
        List loaded = mc.theWorld.loadedTileEntityList;
        for (int i = 0; i < loaded.size(); i++) {
            Object o = loaded.get(i);
            if (!(o instanceof TileEntity)) continue;
            TileEntity tile = (TileEntity) o;
            if (!inScanArea(tile.xCoord, tile.zCoord, playerChunkX, playerChunkZ)) continue;
            powerScan.visit(tile);
            GregTechMachines.Cleanroom room = GregTechMachines.cleanroom(tile);
            if (room != null) {
                rooms.put(new BlockPos(tile.xCoord, tile.yCoord, tile.zCoord), room);
                continue;
            }
            GregTechMachines.Machine machine = GregTechMachines.read(tile);
            if (machine != null) {
                found.add(machine);
                if (!machine.operable && GregTechMultiblocks.isController(tile)) {
                    BlockPos at = new BlockPos(tile.xCoord, tile.yCoord, tile.zCoord);
                    GregTechMultiblocks.Multiblock multiblock = checked.get(at);
                    Integer checkedAt = multiblockChecks.get(at);
                    // A structure check walks the whole structure, so a few known controllers repeat theirs per
                    // scan, in turn; whether each runs and is switched on is read every scan.
                    if (multiblock == null || checkedAt == null
                        || scan - checkedAt.intValue() >= MULTIBLOCK_RECHECK_SCANS
                            && rechecks++ < MULTIBLOCK_RECHECKS_PER_SCAN) {
                        multiblock = GregTechMultiblocks.read(tile);
                        multiblockChecks.put(at, Integer.valueOf(scan));
                    } else multiblock = GregTechMultiblocks.refresh(multiblock, tile);
                    if (multiblock != null) foundMultiblocks.add(multiblock);
                }
            } else if (GregTechMachines.isStorageTank(tile))
                tanks.add(new BlockPos(tile.xCoord, tile.yCoord, tile.zCoord));
            else {
                FluidSource source = readFluidSource(tile);
                if (source != null) sources.add(source);
            }
        }
        machines = Collections.unmodifiableList(found);
        multiblocks = Collections.unmodifiableList(foundMultiblocks);
        fluidSources = sources;
        storageTanks = tanks;
        cleanrooms = rooms;
        powerSurvey = powerScan.finish();
    }

    private static boolean inScanArea(int x, int z, int playerChunkX, int playerChunkZ) {
        return Math.abs((x >> 4) - playerChunkX) <= CHEST_SCAN_RADIUS_CHUNKS
            && Math.abs((z >> 4) - playerChunkZ) <= CHEST_SCAN_RADIUS_CHUNKS;
    }

    /** Drops what is known of machines, tanks, and fluid sources, which belong to one world. */
    private void forgetMachines() {
        machines = Collections.emptyList();
        multiblocks = Collections.emptyList();
        multiblockScans = 0;
        multiblockChecks.clear();
        hatchLeftovers.clear();
        machineFluidLeftovers.clear();
        fluidSources = Collections.emptyList();
        storageTanks = Collections.emptyList();
        cleanrooms = Collections.emptyMap();
        powerSurvey = PowerSurvey.EMPTY;
        machineTanks.clear();
    }

    /**
     * A tank or sink the bot can fill containers from by right-clicking it, with what it holds as the client sees it.
     * Only known blocks count: right-clicking an arbitrary fluid handler may do something else entirely.
     */
    private FluidSource readFluidSource(TileEntity tile) {
        if (!(tile instanceof IFluidHandler)) return null;
        Boolean known = fluidSourceClasses.get(tile.getClass());
        if (known == null) {
            known = Boolean.FALSE;
            for (Class<?> type = tile.getClass(); type != null && !known.booleanValue(); type = type.getSuperclass())
                for (String name : FLUID_SOURCE_CLASSES) if (name.equals(type.getName())) known = Boolean.TRUE;
            fluidSourceClasses.put(tile.getClass(), known);
        }
        if (!known.booleanValue()) return null;
        BlockPos at = new BlockPos(tile.xCoord, tile.yCoord, tile.zCoord);
        if (SINK_CLASS.equals(
            tile.getClass()
                .getName())
            && !sinkRequiresWater()) return new FluidSource(at, "water");
        FluidTankInfo[] tanks;
        try {
            tanks = ((IFluidHandler) tile).getTankInfo(ForgeDirection.UNKNOWN);
        } catch (RuntimeException ex) {
            return null;
        }
        FluidStack most = null;
        if (tanks != null) for (FluidTankInfo tank : tanks) {
            FluidStack fluid = tank == null ? null : tank.fluid;
            if (fluid != null && fluid.getFluid() != null
                && fluid.amount > 0
                && (most == null || fluid.amount > most.amount)) most = fluid;
        }
        return most == null ? null
            : new FluidSource(
                at,
                most.getFluid()
                    .getName());
    }

    /** Cooking for Blockheads' setting: when off, a sink gives endless water. */
    private static boolean sinkRequiresWater() {
        try {
            if (sinkRequiresWater == null)
                sinkRequiresWater = Class.forName("net.blay09.mods.cookingforblockheads.CookingConfig")
                    .getField("sinkRequiresWater");
            return sinkRequiresWater.getBoolean(null);
        } catch (Exception ex) {
            return true;
        }
    }

    private static java.lang.reflect.Field sinkRequiresWater;

    /** World tanks and sinks, and the GregTech storage tanks last seen holding fluid. */
    private List<FluidSource> allFluidSources() {
        List<FluidSource> all = new ArrayList<FluidSource>(fluidSources);
        for (BlockPos at : storageTanks) {
            TankReading tank = machineTanks.get(at);
            if (tank != null && tank.fluid != null && tank.amount > 0) all.add(new FluidSource(at, tank.fluid));
        }
        return all;
    }

    /** Fluids some reachable tank or sink fills containers with. */
    private Set<String> fluidSourceFluids() {
        Set<String> fluids = new HashSet<String>();
        for (FluidSource source : allFluidSources()) fluids.add(source.fluid);
        return fluids;
    }

    /** The nearest tank or sink holding the fluid, not excluded, or null. */
    private BlockPos nearestFluidSource(EntityClientPlayerMP player, String fluid, Set<BlockPos> excluded) {
        BlockPos best = null;
        for (FluidSource source : allFluidSources()) {
            if (!source.fluid.equals(fluid) || excluded.contains(source.at)) continue;
            if (best == null || distSq(player, source.at) < distSq(player, best)) best = source.at;
        }
        return best;
    }

    /**
     * The nearest remembered chests in this dimension. Contents are known for chests the bot has opened ("scanned"):
     * verified this session, or believed from an earlier one; crafting opens the others when it needs ingredients.
     */
    private JsonArray storageJson(final EntityClientPlayerMP player) {
        List<StorageMemory.Chest> chests = chestsInDimension(player.worldObj.provider.dimensionId);
        sortByTravel(player, chests);
        long now = System.currentTimeMillis();
        JsonArray out = new JsonArray();
        for (int i = 0; i < Math.min(MAX_SNAPSHOT_CHESTS, chests.size()); i++) {
            StorageMemory.Chest chest = chests.get(i);
            JsonObject json = new JsonObject();
            json.addProperty("x", chest.key.x);
            json.addProperty("y", chest.key.y);
            json.addProperty("z", chest.key.z);
            json.addProperty("scanned", chest.knowsContents());
            if (chest.knowsContents()) {
                json.addProperty(
                    "state",
                    chest.state.name()
                        .toLowerCase(Locale.ROOT));
                json.addProperty("ageMin", Math.max(0L, now - chest.observedAt) / 60000L);
                JsonObject items = new JsonObject();
                for (Map.Entry<StackKey, Integer> item : chest.items.entrySet()) items.addProperty(
                    item.getKey()
                        .canonical(),
                    item.getValue());
                json.add("items", items);
            }
            if (chest.isUnreachable(now)) json.addProperty("unreachable", true);
            out.add(json);
        }
        return out;
    }

    private List<StorageMemory.Chest> chestsInDimension(int dim) {
        List<StorageMemory.Chest> out = new ArrayList<StorageMemory.Chest>();
        for (StorageMemory.Chest chest : storage.all()) if (chest.key.dim == dim) out.add(chest);
        return out;
    }

    /** Nearest first, where climbing or descending counts double, as it usually means stairs or detours. */
    private static void sortByTravel(final EntityClientPlayerMP player, List<StorageMemory.Chest> chests) {
        Collections.sort(chests, new Comparator<StorageMemory.Chest>() {

            @Override
            public int compare(StorageMemory.Chest left, StorageMemory.Chest right) {
                return Double.compare(travelCost(player, left.key), travelCost(player, right.key));
            }
        });
    }

    private static double travelCost(EntityClientPlayerMP player, ChestKey key) {
        double dx = key.x + 0.5D - player.posX;
        double dy = key.y - PlayerNavigator.feetY(player);
        double dz = key.z + 0.5D - player.posZ;
        return dx * dx + dz * dz + 4.0D * dy * dy;
    }

    /** The closest few positions of each tracked block type near the player (storage, stations, machines). */
    private JsonArray nearbyBlocksJson(EntityClientPlayerMP player) {
        final EntityClientPlayerMP p = player;
        Comparator<BlockPos> byDistance = new Comparator<BlockPos>() {

            @Override
            public int compare(BlockPos a, BlockPos b) {
                return Double.compare(distSq(p, a), distSq(p, b));
            }
        };
        List<BlockPos> closest = new ArrayList<BlockPos>();
        final Map<BlockPos, String> keys = new HashMap<BlockPos, String>();
        for (Map.Entry<String, List<BlockPos>> entry : nearbyBlockIndex.entrySet()) {
            List<BlockPos> positions = new ArrayList<BlockPos>(entry.getValue());
            positions.sort(byDistance);
            for (int i = 0; i < Math.min(3, positions.size()); i++) {
                closest.add(positions.get(i));
                keys.put(positions.get(i), entry.getKey());
            }
        }
        closest.sort(byDistance);
        JsonArray out = new JsonArray();
        for (int i = 0; i < Math.min(MAX_SNAPSHOT_BLOCKS, closest.size()); i++) {
            BlockPos pos = closest.get(i);
            JsonObject json = blockJson(keys.get(pos), pos.x, pos.y, pos.z);
            json.addProperty("distance", Math.round(Math.sqrt(distSq(player, pos)) * 10.0D) / 10.0D);
            out.add(json);
        }
        return out;
    }

    private static JsonObject blockJson(String block, int x, int y, int z) {
        JsonObject json = new JsonObject();
        json.addProperty("block", block);
        json.addProperty("x", x);
        json.addProperty("y", y);
        json.addProperty("z", z);
        return json;
    }

    public synchronized String listTasks() {
        List<String> out = new ArrayList<String>();
        for (ClientTask task : tasks) {
            out.add(task.describe());
        }
        return out.toString();
    }

    public synchronized String blockStatus(Minecraft mc, String query) {
        loadColdChunkCacheIfNeeded();
        if (query == null || query.trim()
            .length() == 0) {
            return "LIVE_CHUNKS " + nearbyChunkBlockCache.size()
                + " COLD_CHUNKS "
                + coldChunkBlockCache.size()
                + " LIVE_TYPES "
                + nearbyBlockIndex.size()
                + " COLD_TYPES "
                + coldBlockIndex.size();
        }
        String q = norm(query);
        List<String> out = new ArrayList<String>();
        BlockPos playerPos = null;
        if (mc != null && mc.thePlayer != null) {
            playerPos = new BlockPos(
                MathHelper.floor_double(mc.thePlayer.posX),
                MathHelper.floor_double(PlayerNavigator.feetY(mc.thePlayer) + 0.01D),
                MathHelper.floor_double(mc.thePlayer.posZ));
        }
        Map<String, List<BlockPos>> merged = mergedBlockIndex();
        for (Map.Entry<String, List<BlockPos>> e : merged.entrySet()) {
            if (!norm(e.getKey()).contains(q)) continue;
            List<BlockPos> positions = new ArrayList<BlockPos>(e.getValue());
            if (playerPos != null) {
                final BlockPos p = playerPos;
                positions.sort(new Comparator<BlockPos>() {

                    @Override
                    public int compare(BlockPos a, BlockPos b) {
                        double da = distSq(p, a);
                        double db = distSq(p, b);
                        return da < db ? -1 : da > db ? 1 : 0;
                    }
                });
            }
            int limit = Math.min(3, positions.size());
            StringBuilder sb = new StringBuilder();
            sb.append(e.getKey())
                .append(" count=")
                .append(positions.size());
            for (int i = 0; i < limit; i++) {
                BlockPos pos = positions.get(i);
                sb.append(" @")
                    .append(pos.x)
                    .append(",")
                    .append(pos.y)
                    .append(",")
                    .append(pos.z);
            }
            out.add(sb.toString());
        }
        if (out.isEmpty()) return "BLOCK MISS";
        if (out.size() > MAX_BLOCK_QUERY_RESULTS) {
            out = out.subList(0, MAX_BLOCK_QUERY_RESULTS);
        }
        return out.toString();
    }

    public synchronized String refreshChunkData(Minecraft mc, String arg) {
        loadColdChunkCacheIfNeeded();
        if (mc == null || mc.theWorld == null) {
            return "NO_WORLD";
        }
        String trimmed = arg == null ? "" : arg.trim();
        if (trimmed.length() == 0 || "nearby".equalsIgnoreCase(trimmed)) {
            refreshNearbyBlockCache(mc);
            scanNearbyChests(mc);
            return "REFRESHED nearby live_chunks=" + nearbyChunkBlockCache.size()
                + " cold_chunks="
                + coldChunkBlockCache.size();
        }
        String[] parts = trimmed.split("\\s+");
        if (parts.length == 2) {
            try {
                int chunkX = Integer.parseInt(parts[0]);
                int chunkZ = Integer.parseInt(parts[1]);
                ChunkKey key = new ChunkKey(mc.theWorld.provider.dimensionId, chunkX, chunkZ);
                forceRefreshChunk(mc, key, "manual");
                return "REFRESH_QUEUED chunk=" + chunkX + "," + chunkZ;
            } catch (Exception ignored) {}
        }
        return "Usage: refresh | refresh nearby | refresh <chunkX> <chunkZ>";
    }

    public synchronized String whereStatus() {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.thePlayer == null || mc.theWorld == null) return "NO_WORLD";
        int x = MathHelper.floor_double(mc.thePlayer.posX);
        int y = MathHelper.floor_double(PlayerNavigator.feetY(mc.thePlayer) + 0.01D);
        int z = MathHelper.floor_double(mc.thePlayer.posZ);
        return "POS " + x + " " + y + " " + z + " DIM " + mc.theWorld.provider.dimensionId;
    }

    public synchronized String holdItem(String query) {
        String trimmed = query == null ? "" : query.trim();
        if (trimmed.length() == 0) return "Usage: hold <item query>";
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.thePlayer == null) return "NO_PLAYER";
        EntityClientPlayerMP player = mc.thePlayer;
        int found = -1;
        for (int i = 0; i < player.inventory.mainInventory.length; i++) {
            ItemStack s = player.inventory.mainInventory[i];
            if (s != null && matchesQuery(s, trimmed)) {
                found = i;
                break;
            }
        }
        if (found < 0) return "HOLD MISS " + trimmed;
        if (found < 9) {
            player.inventory.currentItem = found;
            player.inventoryContainer.detectAndSendChanges();
            return "HELD " + stackKey(player.inventory.mainInventory[found]) + " slot=" + found;
        }
        if (player.openContainer != player.inventoryContainer) player.closeScreen();
        int hotbarSlot = player.inventory.currentItem;
        containerSync.click(mc, player.inventoryContainer.windowId, found, hotbarSlot, 2);
        ItemStack now = player.inventory.mainInventory[hotbarSlot];
        return now == null ? "HOLD FAIL " + trimmed : "HELD " + stackKey(now) + " slot=" + hotbarSlot;
    }

    public synchronized String status(String targetArg) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.thePlayer == null || mc.theWorld == null) return "STATUS NO_WORLD";
        DiagnosticTarget target = resolveDiagnosticTarget(mc, targetArg);
        if (target == null) {
            return "STATUS TARGET_MISS arg=\"" + (targetArg == null ? "" : targetArg.trim()) + "\"";
        }
        return buildStatusForTarget(mc, target);
    }

    /** Lists the open GUI's slots as the bot classifies them, to check how a machine GUI maps to its inventory. */
    private String describeOpenContainer(EntityClientPlayerMP player) {
        StringBuilder out = new StringBuilder("CONTAINER ").append(
            player.openContainer.getClass()
                .getName())
            .append(" window=")
            .append(player.openContainer.windowId);
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.objectMouseOver != null && mc.objectMouseOver.typeOfHit == MovingObjectPosition.MovingObjectType.BLOCK) {
            TileEntity looked = mc.theWorld
                .getTileEntity(mc.objectMouseOver.blockX, mc.objectMouseOver.blockY, mc.objectMouseOver.blockZ);
            GregTechMachines.Layout layout = GregTechMachines.layout(looked);
            if (layout != null) out.append(" inputs=")
                .append(layout.firstInput)
                .append('+')
                .append(layout.inputCount)
                .append(" outputs=")
                .append(layout.firstOutput)
                .append('+')
                .append(layout.outputCount)
                .append(" circuit=")
                .append(layout.circuitSlot)
                .append(" autoOutput=")
                .append(GregTechMachines.outputsAutomatically(looked));
        }
        for (Object object : player.openContainer.inventorySlots) {
            Slot slot = (Slot) object;
            ItemStack stack = slot.getStack();
            boolean own = GregTechMachines.isPlayerSlot(slot, player.inventory);
            if (own && stack == null) continue;
            out.append(" | #")
                .append(slot.slotNumber)
                .append(own ? " player" : " machine=" + GregTechMachines.machineIndex(slot))
                .append(" index=")
                .append(slot.getSlotIndex());
            if (stack != null) out.append(' ')
                .append(stack.stackSize)
                .append('x')
                .append(craftingKey(stack).canonical());
            if (out.length() > 3500) break;
        }
        return out.toString();
    }

    public synchronized String diagnose(String targetArg) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.thePlayer == null || mc.theWorld == null) return "DIAG code=NO_WORLD";
        String diagnosticArg = targetArg == null ? "" : targetArg.trim();
        if (diagnosticArg.toLowerCase(Locale.ROOT)
            .startsWith("recipe ")) return recipeIndex.describe(diagnosticArg.substring(7), 3500);
        if (diagnosticArg.toLowerCase(Locale.ROOT)
            .startsWith("item ")) return itemSearch.find(diagnosticArg.substring(5));
        if (diagnosticArg.equalsIgnoreCase("container")) return describeOpenContainer(mc.thePlayer);
        DiagnosticTarget target = resolveDiagnosticTarget(mc, targetArg);
        if (target == null) {
            return "DIAG code=TARGET_MISS recommend=\"refresh nearby; blocks <machine>\"";
        }
        World world = mc.theWorld;
        Block block = world.getBlock(target.x, target.y, target.z);
        if (block == null || block.isAir(world, target.x, target.y, target.z)) {
            return "DIAG code=TARGET_AIR pos=" + target.x
                + ","
                + target.y
                + ","
                + target.z
                + " recommend=\"refresh nearby; blocks "
                + safeQueryToken(target.queryHint)
                + "\"";
        }
        TileEntity tile = world.getTileEntity(target.x, target.y, target.z);
        if (tile == null) {
            return "DIAG code=NOT_A_MACHINE pos=" + target.x
                + ","
                + target.y
                + ","
                + target.z
                + " block="
                + blockKey(block, world.getBlockMetadata(target.x, target.y, target.z))
                + " recommend=\"use "
                + target.x
                + " "
                + target.y
                + " "
                + target.z
                + " 1; status "
                + target.x
                + " "
                + target.y
                + " "
                + target.z
                + "\"";
        }

        InventoryStats inv = readInventoryStats(tile);
        EnergyProbe energy = probeEnergy(tile);
        String key = blockKey(block, world.getBlockMetadata(target.x, target.y, target.z));

        if (inv != null && inv.slots > 0 && inv.used >= inv.slots) {
            return "DIAG code=OUTPUT_OR_BUFFER_FULL pos=" + target.x
                + ","
                + target.y
                + ","
                + target.z
                + " block="
                + key
                + " inv_used="
                + inv.used
                + "/"
                + inv.slots
                + " recommend=\"use "
                + target.x
                + " "
                + target.y
                + " "
                + target.z
                + " 1; use "
                + target.x
                + " "
                + target.y
                + " "
                + target.z
                + " 2; status "
                + target.x
                + " "
                + target.y
                + " "
                + target.z
                + "\"";
        }

        if (energy.hasNumeric && !energy.hasPositiveNumeric) {
            return "DIAG code=NO_POWER pos=" + target.x
                + ","
                + target.y
                + ","
                + target.z
                + " block="
                + key
                + " energy=\""
                + energy.summary()
                + "\" recommend=\"blocks cable; blocks generator; cache coal; prompt make fuel for "
                + safeQueryToken(target.queryHint)
                + "\"";
        }

        if (energy.activeKnown && !energy.active && (inv == null || inv.used > 0)) {
            return "DIAG code=WRONG_SIDE_OR_RECIPE pos=" + target.x
                + ","
                + target.y
                + ","
                + target.z
                + " block="
                + key
                + " energy=\""
                + energy.summary()
                + "\" recommend=\"use "
                + target.x
                + " "
                + target.y
                + " "
                + target.z
                + " 1; use "
                + target.x
                + " "
                + target.y
                + " "
                + target.z
                + " 2; use "
                + target.x
                + " "
                + target.y
                + " "
                + target.z
                + " 3; status "
                + target.x
                + " "
                + target.y
                + " "
                + target.z
                + "\"";
        }

        if (inv != null && inv.used == 0) {
            return "DIAG code=NO_INPUT pos=" + target.x
                + ","
                + target.y
                + ","
                + target.z
                + " block="
                + key
                + " recommend=\"cache "
                + safeQueryToken(target.queryHint)
                + "; prompt make "
                + safeQueryToken(target.queryHint)
                + "\"";
        }

        return "DIAG code=STALLED_UNKNOWN pos=" + target.x
            + ","
            + target.y
            + ","
            + target.z
            + " block="
            + key
            + " energy=\""
            + energy.summary()
            + "\" recommend=\"status "
            + target.x
            + " "
            + target.y
            + " "
            + target.z
            + "; refresh nearby; blocks "
            + safeQueryToken(target.queryHint)
            + "\"";
    }

    private DiagnosticTarget resolveDiagnosticTarget(Minecraft mc, String rawArg) {
        String arg = rawArg == null ? "" : rawArg.trim();
        if (arg.length() == 0) {
            if (mc.objectMouseOver != null
                && mc.objectMouseOver.typeOfHit == MovingObjectPosition.MovingObjectType.BLOCK) {
                int x = mc.objectMouseOver.blockX;
                int y = mc.objectMouseOver.blockY;
                int z = mc.objectMouseOver.blockZ;
                return new DiagnosticTarget(x, y, z, blockQueryHint(mc.theWorld, x, y, z));
            }
            return null;
        }
        String[] parts = arg.split("\\s+");
        if (parts.length == 3) {
            try {
                int x = Integer.parseInt(parts[0]);
                int y = Integer.parseInt(parts[1]);
                int z = Integer.parseInt(parts[2]);
                return new DiagnosticTarget(x, y, z, blockQueryHint(mc.theWorld, x, y, z));
            } catch (Exception ignored) {}
        }
        Map<String, List<BlockPos>> merged = mergedBlockIndex();
        BlockPos nearest = null;
        String matchedKey = null;
        String query = norm(arg);
        BlockPos playerPos = new BlockPos(
            MathHelper.floor_double(mc.thePlayer.posX),
            MathHelper.floor_double(PlayerNavigator.feetY(mc.thePlayer) + 0.01D),
            MathHelper.floor_double(mc.thePlayer.posZ));
        for (Map.Entry<String, List<BlockPos>> e : merged.entrySet()) {
            if (!norm(e.getKey()).contains(query)) continue;
            List<BlockPos> list = e.getValue();
            for (int i = 0; i < list.size(); i++) {
                BlockPos p = list.get(i);
                if (nearest == null || distSq(playerPos, p) < distSq(playerPos, nearest)) {
                    nearest = p;
                    matchedKey = e.getKey();
                }
            }
        }
        if (nearest == null) {
            return null;
        }
        return new DiagnosticTarget(nearest.x, nearest.y, nearest.z, matchedKey == null ? arg : matchedKey);
    }

    private String buildStatusForTarget(Minecraft mc, DiagnosticTarget target) {
        World world = mc.theWorld;
        Block block = world.getBlock(target.x, target.y, target.z);
        if (block == null || block.isAir(world, target.x, target.y, target.z)) {
            return "STATUS TARGET_AIR pos=" + target.x + "," + target.y + "," + target.z;
        }
        int meta = world.getBlockMetadata(target.x, target.y, target.z);
        String key = blockKey(block, meta);
        TileEntity tile = world.getTileEntity(target.x, target.y, target.z);
        StringBuilder sb = new StringBuilder();
        sb.append("STATUS pos=")
            .append(target.x)
            .append(",")
            .append(target.y)
            .append(",")
            .append(target.z)
            .append(" block=")
            .append(key);
        if (tile == null) {
            sb.append(" tile=none");
            return sb.toString();
        }
        sb.append(" tile=")
            .append(
                tile.getClass()
                    .getName());
        InventoryStats inv = readInventoryStats(tile);
        if (inv != null) {
            sb.append(" inv_used=")
                .append(inv.used)
                .append("/")
                .append(inv.slots)
                .append(" inv_stacks=")
                .append(inv.totalStacks);
            if (inv.slots > 0 && inv.used >= inv.slots) {
                sb.append(" inv_full=true");
            }
            if (tile instanceof ISidedInventory) {
                int[] top = ((ISidedInventory) tile).getAccessibleSlotsFromSide(1);
                int[] bottom = ((ISidedInventory) tile).getAccessibleSlotsFromSide(0);
                sb.append(" sided_top=")
                    .append(top == null ? 0 : top.length)
                    .append(" sided_bottom=")
                    .append(bottom == null ? 0 : bottom.length);
            }
        } else {
            sb.append(" inv=none");
        }
        EnergyProbe energy = probeEnergy(tile);
        sb.append(" energy=\"")
            .append(energy.summary())
            .append("\"");
        return sb.toString();
    }

    private InventoryStats readInventoryStats(TileEntity tile) {
        if (!(tile instanceof IInventory)) return null;
        IInventory inv = (IInventory) tile;
        int size = inv.getSizeInventory();
        int used = 0;
        int stacks = 0;
        for (int i = 0; i < size; i++) {
            ItemStack s = inv.getStackInSlot(i);
            if (s != null && s.stackSize > 0) {
                used++;
                stacks += s.stackSize;
            }
        }
        return new InventoryStats(size, used, stacks);
    }

    private EnergyProbe probeEnergy(TileEntity tile) {
        Map<String, String> signals = new HashMap<String, String>();
        boolean hasNumeric = false;
        boolean hasPositiveNumeric = false;
        boolean activeKnown = false;
        boolean active = false;

        String[] methodNames = new String[] { "isActive", "isRunning", "isPowered", "isEnabled", "getActive",
            "getStoredEU", "getEUVar", "getEnergyStored", "getUniversalEnergyStored", "getPower", "getStoredEnergy",
            "getEnergy", "getVoltage", "getInputVoltage", "getOutputVoltage" };
        for (int i = 0; i < methodNames.length; i++) {
            String name = methodNames[i];
            try {
                Method m = tile.getClass()
                    .getMethod(name);
                if (m.getParameterTypes().length != 0) continue;
                Object v = m.invoke(tile);
                if (v == null) continue;
                String lower = name.toLowerCase();
                if (v instanceof Number) {
                    double n = ((Number) v).doubleValue();
                    signals.put(name, String.valueOf(n));
                    hasNumeric = true;
                    if (n > 0.0001D) hasPositiveNumeric = true;
                } else if (v instanceof Boolean) {
                    boolean b = ((Boolean) v).booleanValue();
                    signals.put(name, String.valueOf(b));
                    if (lower.contains("active") || lower.contains("running")
                        || lower.contains("powered")
                        || lower.contains("enabled")) {
                        activeKnown = true;
                        active = b;
                    }
                }
            } catch (Exception ignored) {}
        }

        Field[] fields = tile.getClass()
            .getDeclaredFields();
        for (int i = 0; i < fields.length; i++) {
            if (signals.size() >= 10) break;
            Field f = fields[i];
            String n = f.getName()
                .toLowerCase();
            if (!(n.contains("energy") || n.contains("eu")
                || n.contains("power")
                || n.contains("voltage")
                || n.contains("active")
                || n.contains("running")
                || n.contains("burn"))) continue;
            try {
                f.setAccessible(true);
                Object v = f.get(tile);
                if (v == null) continue;
                if (v instanceof Number) {
                    double num = ((Number) v).doubleValue();
                    signals.put(f.getName(), String.valueOf(num));
                    hasNumeric = true;
                    if (num > 0.0001D) hasPositiveNumeric = true;
                } else if (v instanceof Boolean) {
                    boolean b = ((Boolean) v).booleanValue();
                    signals.put(f.getName(), String.valueOf(b));
                    if (n.contains("active") || n.contains("running") || n.contains("powered")) {
                        activeKnown = true;
                        active = b;
                    }
                }
            } catch (Exception ignored) {}
        }
        return new EnergyProbe(signals, hasNumeric, hasPositiveNumeric, activeKnown, active);
    }

    private String blockQueryHint(World world, int x, int y, int z) {
        if (world == null) return "machine";
        Block block = world.getBlock(x, y, z);
        if (block == null || block.isAir(world, x, y, z)) return "machine";
        int meta = world.getBlockMetadata(x, y, z);
        String key = blockKey(block, meta);
        int colon = key.indexOf(':');
        return colon > 0 ? key.substring(0, colon) : key;
    }

    private String safeQueryToken(String in) {
        String n = norm(in);
        if (n.length() == 0) return "machine";
        String[] parts = n.split("\\s+");
        return parts[0];
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        processApiCalls();
        // Recipes are registered before any world loads, so indexing starts at the main menu.
        recipeIndex.tick();
        // GregTech has registered its machines by the time its recipes are indexed. Reading them now keeps the
        // reflection off the first designLine request; one try, as a failed read would fail again every tick.
        if (!machineCatalogRead && recipeIndex.isReady()) {
            machineCatalogRead = true;
            MachineCatalog.all();
        }
        Minecraft mc = Minecraft.getMinecraft();
        inWorld = mc != null && mc.thePlayer != null && mc.theWorld != null;
        if (!inWorld) {
            if (storageServer != null) {
                // Rejoining reloads memory from disk, so everything seen before counts as believed again.
                storage.saveIfDirty();
                storageServer = null;
            }
            leaving = false;
            diedAtMs = 0L;
            JsonObject interruption = lastInterruption;
            abandonTasks(
                interruption == null ? "Minecraft world disconnected"
                    : "Disconnected for safety: " + interruption.get("reason")
                        .getAsString());
            return;
        }
        if (--recipeIndexCheckCooldown <= 0) {
            recipeIndexCheckCooldown = RECIPE_INDEX_CHECK_TICKS;
            refreshStaleRecipeIndex();
        }
        tickBlockCache(mc);
        tickChestCache(mc);
        pollHumanInput();
        boolean unattended = unattended(
            companionInControl(),
            companionUsed || isTending(),
            System.currentTimeMillis() - lastHumanInputMs);
        // Checked first: the danger rules would read a dead player's health as a reason to leave instead of respawning.
        if (mc.thePlayer.getHealth() <= 0F) {
            tickDead(mc, unattended);
            return;
        }
        diedAtMs = 0L;
        if (!mc.playerController.isInCreativeMode() && unattended) {
            String danger = Survival.danger(mc.thePlayer, mc.theWorld);
            if (danger != null) {
                disconnectForSafety(mc, danger);
                return;
            }
            scheduleAutoEat(mc.thePlayer);
        }
        ClientTask task;
        synchronized (this) {
            task = tasks.peek();
        }
        if (task == null) {
            return;
        }
        TrackedAction tracked = trackedAction(task);
        if (tracked != null && tracked.getStatus() == TrackedAction.Status.ACCEPTED) tracked.running(
            task.kind.name()
                .toLowerCase(),
            "Minecraft is executing the action");
        boolean keep;
        try {
            keep = runTask(mc, task);
        } catch (Exception ex) {
            String why = ex.getMessage() == null ? ex.getClass()
                .getSimpleName() : ex.getMessage();
            // A multiblock run still takes back its inputs and switches the controller on first, and changed machine
            // settings still go back.
            if (task.multiblock != null || task.kind == TaskKind.CRAFT && hasChangedSettings(task))
                keep = failCraft(mc.thePlayer, task, why);
            else {
                keep = false;
                if (task.kind == TaskKind.RESTORE || task.kind == TaskKind.BUILD)
                    failTask(mc.thePlayer, task, withLeftBehind(why));
                else if (task.kind == TaskKind.TEND) failTend(mc.thePlayer, task, why);
                else if (tracked != null) tracked.fail(why);
            }
        }
        if (!keep) {
            if (task.kind == TaskKind.CRAFT) {
                clearOpenCraftingGrid(mc, mc.thePlayer);
                if (mc.thePlayer.openContainer != mc.thePlayer.inventoryContainer) mc.thePlayer.closeScreen();
            } else if ((task.kind == TaskKind.BUILD || task.kind == TaskKind.TEND)
                && mc.thePlayer.openContainer != mc.thePlayer.inventoryContainer) closeMachine(mc, mc.thePlayer);
            if (tracked != null && !tracked.isTerminal()) tracked.complete("Action completed in Minecraft");
            synchronized (this) {
                tasks.poll();
                // The bot stays wherever the companion's task left it, so safety keeps watching from here.
                if (task.actionId != null && task.kind != TaskKind.RESTORE) markCompanionAction();
                navigator.reset();
                if (tasks.isEmpty()) controlSource = "idle";
            }
            mc.thePlayer.addChatComponentMessage(new ChatComponentText("[GTNH AI Bot] Task finished."));
        }
    }

    void processApiCalls() {
        FutureTask<String> call;
        while ((call = apiCalls.poll()) != null) call.run();
    }

    private boolean runTask(Minecraft mc, ClientTask task) {
        EntityClientPlayerMP player = mc.thePlayer;
        if (!task.foodChecked) {
            task.foodChecked = true;
            if (needsFoodReserve(mc, player, task) && queueFoodFetch(player, task)) return true;
        }
        if (task.kind == TaskKind.GOTO) {
            Pos target = new Pos(task.x, task.y, task.z);
            PlayerNavigator.Step step = navigator.tick(mc.theWorld, player, Goal.standAt(target), "goto " + target);
            if (step == PlayerNavigator.Step.FAILED) return failTask(player, task, navigator.getFailure());
            return step == PlayerNavigator.Step.MOVING;
        }
        if (task.kind == TaskKind.FOLLOW) {
            EntityPlayer target = findPlayer(mc, task.targetPlayer);
            if (target == null) return failTask(player, task, "The player to follow is not present");
            Pos targetPosition = new Pos(
                MathHelper.floor_double(target.posX),
                MathHelper.floor_double(PlayerNavigator.feetY(target) + 0.01D),
                MathHelper.floor_double(target.posZ));
            // Replan whenever the followed player moves into a different 4x4x4 region.
            String key = "follow " + task.targetPlayer
                + " "
                + (targetPosition.x >> 2)
                + ","
                + (targetPosition.y >> 2)
                + ","
                + (targetPosition.z >> 2);
            PlayerNavigator.Step step = navigator.tick(mc.theWorld, player, Goal.near(targetPosition, 2), key);
            if (step == PlayerNavigator.Step.FAILED) return failTask(player, task, navigator.getFailure());
            return step == PlayerNavigator.Step.MOVING;
        }
        if (task.kind == TaskKind.BREAK) {
            if (task.collectTicks >= 0) return collectDrops(mc, player, task);
            Pos target = new Pos(task.x, task.y, task.z);
            PlayerNavigator.Step step = navigator
                .tick(mc.theWorld, player, Goal.interact(target, null), "break " + target);
            if (step == PlayerNavigator.Step.FAILED) return failTask(player, task, navigator.getFailure());
            if (step == PlayerNavigator.Step.MOVING) return true;
            if (mc.theWorld.getBlock(task.x, task.y, task.z)
                .getBlockHardness(mc.theWorld, task.x, task.y, task.z) < 0F)
                return failTask(player, task, "The block is unbreakable");
            if (digBlock(mc, player, task)) {
                if (mc.playerController.isInCreativeMode()) return false;
                task.collectTicks = 0;
                return true;
            }
            if (++task.phaseWaitTicks > MAX_BREAK_TICKS)
                return failTask(player, task, "The block did not break within 30 seconds");
            return true;
        }
        if (task.kind == TaskKind.USE || task.kind == TaskKind.PLACE) {
            Pos target = new Pos(task.x, task.y, task.z);
            Pos forbidden = null;
            if (task.kind == TaskKind.PLACE) {
                BlockPos placed = offsetBySide(task.x, task.y, task.z, clampSide(task.side));
                forbidden = new Pos(placed.x, placed.y, placed.z);
            }
            PlayerNavigator.Step step = navigator.tick(
                mc.theWorld,
                player,
                Goal.interact(target, forbidden),
                task.kind.name() + " " + target + " " + task.side);
            if (step == PlayerNavigator.Step.FAILED) return failTask(player, task, navigator.getFailure());
            if (step == PlayerNavigator.Step.MOVING) return true;
            if (!useOrPlace(mc, player, task.x, task.y, task.z, task.side))
                return failTask(player, task, "Minecraft rejected the block interaction");
            TrackedAction action = trackedAction(task);
            if (action != null) action.complete("Block interaction accepted by Minecraft");
            return false;
        }
        if (task.kind == TaskKind.CRAFT) {
            return runCraft(mc, player, task);
        }
        if (task.kind == TaskKind.EAT) return runEat(mc, player, task);
        if (task.kind == TaskKind.CONFIGURE) return runConfigure(mc, player, task);
        if (task.kind == TaskKind.RESTORE) return runRestore(mc, player, task);
        if (task.kind == TaskKind.BUILD) return runBuild(mc, player, task);
        if (task.kind == TaskKind.TEND) return runTend(mc, player, task);
        if (task.kind == TaskKind.COMMAND) {
            if (task.chatMark < 0) {
                task.chatMark = chatLog.mark();
                player.sendChatMessage(task.itemQuery);
                return true;
            }
            if (++task.phaseWaitTicks < COMMAND_REPLY_TICKS) return true;
            String reply = chatLog.since(task.chatMark);
            TrackedAction tracked = trackedAction(task);
            if (tracked != null) tracked.complete(
                reply.isEmpty() ? "Command sent; the server did not reply"
                    : "Server replied: " + (reply.length() > 400 ? reply.substring(0, 400) : reply));
            return false;
        }
        return false;
    }

    private boolean runCraft(Minecraft mc, EntityClientPlayerMP player, ClientTask task) {
        // Reaching the target ends the craft only between steps, and counts as leaving the machine whose settings it
        // changed: a step part way still takes back what it loaded and switches its multiblock back on first.
        boolean reached = !stepInProgress(task) && countByQuery(player, task.itemQuery) >= task.targetCount;
        if (task.configuredMachine != null && (reached || leavingConfiguredMachine(task)))
            return putBackSettings(mc, player, task);
        if (reached) return false;
        if (task.craftPhase == CraftPhase.NEW) refreshStaleRecipeIndex();
        if (recipeIndex.getState() == LiveRecipeIndex.State.FAILED)
            return failCraft(player, task, "Recipe indexing failed: " + recipeIndex.getError());
        if (!recipeIndex.isReady()) {
            updateAction(task, "indexing_recipes", "Indexing loaded recipes: " + recipeIndex.size() + " found so far");
            return true;
        }
        if (task.craftPhase == CraftPhase.NEW || task.craftPhase == CraftPhase.PLANNING) {
            return planCraft(player, task);
        }
        if (task.craftPhase == CraftPhase.SCANNING_STORAGE) return scanStorageForCraft(mc, player, task);
        if (task.craftPhase == CraftPhase.STASHING) return stashUnusedItems(mc, player, task);
        if (task.craftPhase == CraftPhase.SURVEYING_TANKS) return surveyTanks(mc, player, task);
        if (task.craftPhase == CraftPhase.RETRIEVING) return retrieveCraftResources(mc, player, task);
        if (task.craftPhase == CraftPhase.EXECUTING) return executeCraftPlan(mc, player, task);
        return failCraft(player, task, "Unknown crafting state");
    }

    private void refreshStaleRecipeIndex() {
        String changed = recipeIndex.changedRegistry();
        if (changed == null) return;
        System.out.println("[GTNH AI Bot] Recipes changed in " + changed + "; rebuilding the recipe index");
        recipeIndex = new LiveRecipeIndex();
    }

    private CraftPlanner craftPlanner() {
        return new CraftPlanner(
            recipeIndex.getCatalog(),
            PLAN_MAX_NODES,
            PLAN_MAX_DEPTH,
            TimeUnit.MILLISECONDS.toNanos(PLAN_MAX_MILLIS));
    }

    /**
     * Plans on the planning thread from a copy of the stock, fuels, and machines taken now. Returns null until the plan
     * is ready; the caller keeps ticking meanwhile.
     */
    private CraftPlan awaitPlan(EntityClientPlayerMP player, ClientTask task) throws Exception {
        if (task.pendingPlan == null) {
            final StackKey target = StackKey.parse(task.itemQuery);
            final int count = task.targetCount;
            final ResourceLedger resources = resourceLedger(player, task.unusableMachines);
            Set<BlockPos> cleanroomExcluded = new HashSet<BlockPos>(task.unusableMachines);
            cleanroomExcluded.addAll(task.cleanroomRefused);
            final CraftPlanner.Context context = new CraftPlanner.Context(
                furnaceFuels(player),
                machineVoltage(task.unusableMachines, false),
                fluidSourceFluids(),
                Hazards.protectedFromCarrying(player),
                machineVoltage(cleanroomExcluded, true),
                multiblockCapabilities(task));
            final CraftPlanner planner = craftPlanner();
            task.pendingPlan = planningThread.submit(new Callable<CraftPlan>() {

                @Override
                public CraftPlan call() {
                    return planner.plan(target, count, resources, context);
                }
            });
            return null;
        }
        if (!task.pendingPlan.isDone()) return null;
        try {
            return task.pendingPlan.get();
        } finally {
            task.pendingPlan = null;
        }
    }

    private boolean planCraft(EntityClientPlayerMP player, ClientTask task) {
        if (task.phaseWaitTicks > 0) {
            task.phaseWaitTicks--;
            return true;
        }
        if (task.itemQuery == null || task.itemQuery.indexOf(':') < 1)
            return failCraft(player, task, "Crafting requires an exact registry item ID");
        if (task.pendingPlan == null)
            updateAction(task, "planning", "Resolving inventory, storage, machines, and loaded recipe dependencies");
        CraftPlan plan;
        try {
            plan = awaitPlan(player, task);
        } catch (Exception ex) {
            Throwable cause = ex instanceof ExecutionException && ex.getCause() != null ? ex.getCause() : ex;
            return failCraft(player, task, "Planning crashed: " + cause);
        }
        if (plan == null) return true;
        // A food fetch only takes food from storage; it never cooks or scans for it.
        if (task.foodFetch && (!plan.isFeasible() || !plan.getSteps()
            .isEmpty())) return failTask(player, task, "Could not fetch food from storage");
        if (!plan.isFeasible()) {
            String missingFluid = missingFluid(plan.getMissing());
            if (missingFluid != null && !task.tanksSurveyed) {
                // Machines keep fluid in their tanks, which the bot only sees with their GUI open.
                task.tanksSurveyed = true;
                List<BlockPos> unread = unreadTanks(player, missingFluid);
                if (!unread.isEmpty())
                    return startTankSurvey(task, unread, "machine and storage tanks for " + missingFluid);
            }
            List<ChestKey> unknown = unknownNearbyChests(player);
            if (startStorageScan(task, unknown, plan.getMissing())) return true;
            return failCraft(
                player,
                task,
                plan.getFailure() + (plan.getMissing() == null ? ""
                    : ": " + plan.getMissing()
                        .canonical())
                    + (unknown.isEmpty() ? ""
                        : "; " + unknown.size() + " nearby chests are still unscanned, craft again to search them")
                    + (task.unusableMachines.isEmpty() ? ""
                        : "; " + task.unusableMachines.size()
                            + " machines were left out because they output items automatically, were busy, or did not"
                            + " run")
                    + (task.cleanroomRefused.isEmpty() ? ""
                        : "; " + task.cleanroomRefused.size()
                            + " machines inside cleanrooms did not run a cleanroom recipe (a cleanroom needs power and"
                            + " time to get clean)")
                    + (task.chanceRounds == 0 ? ""
                        : "; chanced outputs made less than average " + task.chanceRounds + " times"));
        }
        if (!task.storageTanksSurveyed && usesFluid(plan)) {
            // A storage tank's fluid may make a cheaper plan, but the bot only reads a tank with its GUI open.
            task.storageTanksSurveyed = true;
            List<BlockPos> unread = unreadTanks(player, null);
            if (!unread.isEmpty()) return startTankSurvey(task, unread, "storage tanks for fluids");
        }
        acceptCraftPlan(player, task, plan);
        return true;
    }

    private boolean startTankSurvey(ClientTask task, List<BlockPos> unread, String what) {
        task.tankSurveyQueue = new ArrayDeque<BlockPos>(unread);
        task.craftPhase = CraftPhase.SURVEYING_TANKS;
        updateAction(task, "surveying_tanks", "Checking " + unread.size() + " " + what);
        return true;
    }

    private static boolean usesFluid(CraftPlan plan) {
        for (CraftPlan.Step step : plan.getSteps()) {
            RecipeDefinition recipe = step.getRecipe();
            if (recipe.getStation() == RecipeStation.FLUID_SOURCE
                || recipe.getStation() == RecipeStation.FLUID_CONTAINER) return true;
            MachineRecipe machine = recipe.getMachine();
            if (machine != null && machine.getFluidInput() != null) return true;
        }
        return false;
    }

    private void acceptCraftPlan(EntityClientPlayerMP player, ClientTask task, CraftPlan plan) {
        task.craftPlan = plan;
        task.requiredChestItems = requiredChestItems(plan);
        task.keptItems = planItems(task, plan);
        task.slotsNeeded = slotsNeeded(player, plan);
        if (freeSlots(player) < task.slotsNeeded && stashableSlot(player, player.inventoryContainer, task) != null) {
            task.stashTried.clear();
            task.activeChest = null;
            task.craftPhase = CraftPhase.STASHING;
            updateAction(task, "stashing", "Storing items this craft does not use to make room in the inventory");
            return;
        }
        startCraftPlan(task);
    }

    private void startCraftPlan(ClientTask task) {
        CraftPlan plan = task.craftPlan;
        if (!task.requiredChestItems.isEmpty()) {
            task.craftPhase = CraftPhase.RETRIEVING;
            updateAction(task, "retrieving", "Retrieving planned ingredients from nearby storage");
        } else {
            task.craftPhase = CraftPhase.EXECUTING;
            updateAction(
                task,
                "crafting",
                "Executing " + plan.getSteps()
                    .size() + " verified recipe steps");
        }
    }

    private ResourceLedger resourceLedger(EntityClientPlayerMP player, Set<BlockPos> unusable) {
        Map<StackKey, Integer> inventory = new HashMap<StackKey, Integer>();
        for (int i = 0; i < player.inventory.mainInventory.length; i++) {
            ItemStack stack = player.inventory.mainInventory[i];
            if (stack == null || stack.stackSize <= 0) continue;
            addStock(inventory, craftingKey(stack), stack.stackSize);
            // A registered container is poured by its recipe; any other (universal cells) holds an amount of fluid.
            if (FluidContainerRegistry.getFluidForFilledItem(stack) != null) continue;
            FluidStack inside = containedFluid(stack);
            if (inside != null) addStock(
                inventory,
                Fluids.bulk(
                    inside.getFluid()
                        .getName()),
                inside.amount * stack.stackSize);
        }
        // A step runs in one machine, so each recipe map counts the most any one of its machines holds.
        for (GregTechMachines.Machine machine : machines) {
            BlockPos at = new BlockPos(machine.x, machine.y, machine.z);
            TankReading tank = machineTanks.get(at);
            if (!machine.operable || !machine.electric
                || tank == null
                || tank.fluid == null
                || tank.foreignIn
                || unusable.contains(at)) continue;
            for (String map : machine.recipeMaps) {
                StackKey key = Fluids.inTank(map, tank.fluid);
                Integer held = inventory.get(key);
                if (held == null || held.intValue() < tank.amount) inventory.put(key, Integer.valueOf(tank.amount));
            }
        }
        Map<StackKey, Integer> chests = new HashMap<StackKey, Integer>();
        // Taking a hot or radioactive item out of storage would burn or irradiate the bot.
        boolean hazardProof = Hazards.protectedFromCarrying(player);
        for (StorageMemory.Chest chest : usableChests(player)) {
            for (Map.Entry<StackKey, Integer> entry : chest.items.entrySet()) {
                if (!hazardProof && Hazards.harmsCarrier(entry.getKey())) continue;
                addStock(
                    chests,
                    entry.getKey(),
                    entry.getValue()
                        .intValue());
            }
        }
        return new ResourceLedger(inventory, chests);
    }

    private void addStock(Map<StackKey, Integer> stock, StackKey key, int count) {
        Integer current = stock.get(key);
        stock.put(key, Integer.valueOf((current == null ? 0 : current.intValue()) + count));
    }

    /**
     * Chests in this dimension whose contents are known (verified or believed) and that are not backed off as
     * unreachable. Believed contents are confirmed when the bot opens the chest to retrieve from it.
     */
    private List<StorageMemory.Chest> usableChests(EntityClientPlayerMP player) {
        long now = System.currentTimeMillis();
        List<StorageMemory.Chest> out = new ArrayList<StorageMemory.Chest>();
        for (StorageMemory.Chest chest : chestsInDimension(player.worldObj.provider.dimensionId))
            if (chest.knowsContents() && !chest.isUnreachable(now)) out.add(chest);
        return out;
    }

    /** The fuels in the inventory and known storage, in {@link #FURNACE_FUELS} order. */
    private List<CraftPlanner.Fuel> furnaceFuels(EntityClientPlayerMP player) {
        Set<StackKey> stock = new HashSet<StackKey>();
        for (ItemStack stack : player.inventory.mainInventory) if (stack != null) stock.add(craftingKey(stack));
        for (StorageMemory.Chest chest : usableChests(player)) stock.addAll(chest.items.keySet());
        final Map<CraftPlanner.Fuel, Integer> rank = new HashMap<CraftPlanner.Fuel, Integer>();
        for (StackKey key : stock) {
            Object item = Item.itemRegistry.getObject(key.getItemId());
            if (!(item instanceof Item) || key.getNbt()
                .length() > 0) continue;
            ItemStack stack = new ItemStack((Item) item, 1, key.getDamage());
            int preference = fuelPreference(stack);
            int burnTicks = TileEntityFurnace.getItemBurnTime(stack);
            // A lava bucket leaves its bucket in the fuel slot, which would block the next fuel.
            if (preference < 0 || burnTicks <= 0 || ((Item) item).hasContainerItem(stack)) continue;
            rank.put(new CraftPlanner.Fuel(key, burnTicks), Integer.valueOf(preference));
        }
        List<CraftPlanner.Fuel> fuels = new ArrayList<CraftPlanner.Fuel>(rank.keySet());
        Collections.sort(fuels, new Comparator<CraftPlanner.Fuel>() {

            @Override
            public int compare(CraftPlanner.Fuel left, CraftPlanner.Fuel right) {
                int byRank = rank.get(left)
                    .compareTo(rank.get(right));
                return byRank != 0 ? byRank
                    : left.getKey()
                        .canonical()
                        .compareTo(
                            right.getKey()
                                .canonical());
            }
        });
        return fuels;
    }

    private int fuelPreference(ItemStack stack) {
        String id = stackKey(stack);
        int[] ores = OreDictionary.getOreIDs(stack);
        for (int i = 0; i < FURNACE_FUELS.length; i++) {
            if (FURNACE_FUELS[i].equals(id)) return i;
            for (int ore : ores) if (FURNACE_FUELS[i].equals(OreDictionary.getOreName(ore))) return i;
        }
        return -1;
    }

    private StackKey craftingKey(ItemStack stack) {
        String nbt = stack.hasTagCompound() ? stack.getTagCompound()
            .toString() : "";
        return new StackKey(stackKey(stack), stack.getItemDamage(), nbt);
    }

    /** Unopened, reachable chests within {@link #STORAGE_SCAN_RANGE}, cheapest to walk to first. */
    private List<ChestKey> unknownNearbyChests(EntityClientPlayerMP player) {
        long now = System.currentTimeMillis();
        List<StorageMemory.Chest> candidates = new ArrayList<StorageMemory.Chest>();
        for (StorageMemory.Chest chest : chestsInDimension(player.worldObj.provider.dimensionId)) {
            double dx = chest.key.x + 0.5D - player.posX;
            double dz = chest.key.z + 0.5D - player.posZ;
            if (!chest.knowsContents() && !chest.isUnreachable(now)
                && dx * dx + dz * dz <= STORAGE_SCAN_RANGE * STORAGE_SCAN_RANGE) candidates.add(chest);
        }
        sortByTravel(player, candidates);
        List<ChestKey> unknown = new ArrayList<ChestKey>();
        for (StorageMemory.Chest chest : candidates) unknown.add(chest.key);
        return unknown;
    }

    private Map<StackKey, Integer> requiredChestItems(CraftPlan plan) {
        Map<StackKey, Integer> required = new HashMap<StackKey, Integer>();
        for (ResourceLedger.Withdrawal withdrawal : plan.getWithdrawals()) {
            if (withdrawal.getSource() == ResourceLedger.Source.CHEST)
                addStock(required, withdrawal.getKey(), withdrawal.getCount());
        }
        return required;
    }

    /** Starts opening the chests to look for what is missing. False when there are none or enough were opened. */
    private boolean startStorageScan(ClientTask task, List<ChestKey> unknown, StackKey missing) {
        boolean roundOver = task.scanStartedMs == 0L || task.chestsScanned >= MAX_SCAN_CHESTS;
        if (unknown.isEmpty() || roundOver && task.scanRounds >= MAX_SCAN_ROUNDS) return false;
        if (roundOver) {
            task.scanRounds++;
            task.chestsScanned = 0;
            task.scanStartedMs = System.currentTimeMillis();
        }
        task.storageScanQueue = new ArrayDeque<ChestKey>(
            unknown.subList(0, Math.min(MAX_SCAN_CHESTS - task.chestsScanned, unknown.size())));
        task.craftPhase = CraftPhase.SCANNING_STORAGE;
        task.craftMissingKey = missing;
        task.craftMissing = missing == null ? "unknown" : missing.canonical();
        updateAction(
            task,
            "scanning_storage",
            craftPlanningContext(task) + "; opening nearby storage to find " + task.craftMissing);
        return true;
    }

    private boolean scanStorageForCraft(Minecraft mc, EntityClientPlayerMP player, ClientTask task) {
        boolean outOfTime = System.currentTimeMillis() - task.scanStartedMs > MAX_SCAN_MILLIS;
        if (task.activeChest == null || outOfTime) {
            if (player.openContainer != player.inventoryContainer) player.closeScreen();
            task.activeChest = outOfTime || task.chestsScanned >= MAX_SCAN_CHESTS ? null : task.storageScanQueue.poll();
            task.phaseWaitTicks = 0;
            if (task.activeChest == null) {
                // The round is over; planning goes on with what is known now and may start another round.
                task.scanStartedMs = 0L;
                task.craftPhase = CraftPhase.PLANNING;
                updateAction(task, "planning", "Storage scan round finished; rebuilding the dependency plan");
                return true;
            }
            task.chestsScanned++;
        }
        ChestKey chest = task.activeChest;
        updateAction(
            task,
            "scanning_storage",
            craftPlanningContext(task) + "; missing "
                + task.craftMissing
                + "; inspecting chest at "
                + chest.x
                + ","
                + chest.y
                + ","
                + chest.z);
        PlayerNavigator.Step approach = approachBlock(mc, player, chest.x, chest.y, chest.z);
        if (approach == PlayerNavigator.Step.MOVING) return true;
        if (approach == PlayerNavigator.Step.FAILED) {
            updateAction(
                task,
                "scanning_storage",
                "Skipping chest at " + chest.x + "," + chest.y + "," + chest.z + ": " + navigator.getFailure());
            storage.markUnreachable(chest, System.currentTimeMillis());
            task.activeChest = null;
            return true;
        }
        IInventory inventory = chestInventory(mc, chest);
        if (inventory == null) {
            storage.forget(chest);
            task.activeChest = null;
            return true;
        }
        if (!hasOpenStorageContainer(player)) {
            if (task.phaseWaitTicks % 40 == 0) useOrPlace(mc, player, chest.x, chest.y, chest.z, 1);
            task.phaseWaitTicks++;
            if (task.phaseWaitTicks > MAX_OPEN_WAIT_TICKS) {
                storage.markUnreachable(chest, System.currentTimeMillis());
                task.activeChest = null;
            }
            return true;
        }
        captureOpenStorage(mc, player, chest, true);
        player.closeScreen();
        task.activeChest = null;
        task.phaseWaitTicks = 0;
        // Plan again once a chest held what the last plan lacked; the new plan names the next gap, if any.
        StorageMemory.Chest scanned = storage.get(chest);
        if (scanned != null && task.craftMissingKey != null) {
            for (StackKey held : scanned.items.keySet()) {
                if (!provides(held, task.craftMissingKey)) continue;
                task.craftPhase = CraftPhase.PLANNING;
                break;
            }
        }
        return true;
    }

    /** Whether the item is the wanted one or, when a fluid is wanted, a container of it. */
    private static boolean provides(StackKey held, StackKey wanted) {
        String fluid = Fluids.fluidOf(wanted);
        if (fluid == null) return wanted.matches(held);
        FluidStack contained = containedFluid(held);
        return contained != null && fluid.equals(
            contained.getFluid()
                .getName());
    }

    /** What the plan takes, makes, or burns, and the requested item: none of it is stored away. */
    private List<StackKey> planItems(ClientTask task, CraftPlan plan) {
        List<StackKey> kept = new ArrayList<StackKey>();
        kept.add(StackKey.parse(task.itemQuery));
        for (ResourceLedger.Withdrawal withdrawal : plan.getWithdrawals()) kept.add(withdrawal.getKey());
        for (CraftPlan.Step step : plan.getSteps()) {
            RecipeDefinition recipe = step.getRecipe();
            kept.add(recipe.getOutput());
            for (IngredientRequirement ingredient : recipe.getRequirements()) kept.addAll(ingredient.getAlternatives());
            kept.addAll(
                step.getFuel()
                    .keySet());
        }
        return kept;
    }

    /** One slot for each kind of item the plan brings in or makes that the inventory does not hold yet, plus one. */
    private int slotsNeeded(EntityClientPlayerMP player, CraftPlan plan) {
        Set<String> kinds = new HashSet<String>();
        for (ResourceLedger.Withdrawal withdrawal : plan.getWithdrawals())
            if (withdrawal.getSource() == ResourceLedger.Source.CHEST
                && countCraftingKey(player, withdrawal.getKey()) == 0)
                kinds.add(
                    withdrawal.getKey()
                        .canonical());
        for (CraftPlan.Step step : plan.getSteps()) {
            StackKey output = step.getRecipe()
                .getOutput();
            if (!Fluids.isFluid(output) && countCraftingKey(player, output) == 0) kinds.add(output.canonical());
        }
        return kinds.size() + 1;
    }

    private static int freeSlots(EntityClientPlayerMP player) {
        int free = 0;
        for (ItemStack stack : player.inventory.mainInventory) if (stack == null) free++;
        return free;
    }

    /** A player slot in the container holding something the plan does not use; tools and food stay with the bot. */
    private Slot stashableSlot(EntityClientPlayerMP player, Container container, ClientTask task) {
        for (Object object : container.inventorySlots) {
            if (!(object instanceof Slot)) continue;
            Slot slot = (Slot) object;
            ItemStack stack = slot.getStack();
            if (slot.inventory != player.inventory || slot.getSlotIndex() >= player.inventory.mainInventory.length
                || stack == null
                || !stack.isStackable()
                || Survival.isSafeFood(stack)
                || matchesAny(task.keptItems, craftingKey(stack))) continue;
            return slot;
        }
        return null;
    }

    /**
     * Shift-clicks unused items into the nearest remembered chests until the plan has room; a chest that takes nothing
     * more is full. Gives up quietly after a few chests: the craft then fails only if it really runs out of room.
     */
    private boolean stashUnusedItems(Minecraft mc, EntityClientPlayerMP player, ClientTask task) {
        if (task.pendingStash != null) {
            if (!containerSync.isSettled()) return awaitServer(player, task);
            ItemStack left = task.pendingStash.getStack();
            boolean moved = left == null || left.stackSize < task.pendingStashCount;
            task.pendingStash = null;
            captureOpenStorage(mc, player, task.activeChest, false);
            if (!moved) {
                // Full: try the next chest.
                player.closeScreen();
                task.activeChest = null;
            }
            return true;
        }
        Slot unused = stashableSlot(player, player.openContainer, task);
        if (freeSlots(player) >= task.slotsNeeded || unused == null) {
            if (player.openContainer != player.inventoryContainer) player.closeScreen();
            task.activeChest = null;
            startCraftPlan(task);
            return true;
        }
        if (task.activeChest == null) {
            if (player.openContainer != player.inventoryContainer) player.closeScreen();
            task.activeChest = nextStashChest(player, task);
            task.phaseWaitTicks = 0;
            if (task.activeChest == null) {
                startCraftPlan(task);
                return true;
            }
            task.stashTried.add(task.activeChest);
        }
        ChestKey chest = task.activeChest;
        PlayerNavigator.Step approach = approachBlock(mc, player, chest.x, chest.y, chest.z);
        if (approach == PlayerNavigator.Step.MOVING) return true;
        if (approach == PlayerNavigator.Step.FAILED || chestInventory(mc, chest) == null) {
            if (approach == PlayerNavigator.Step.FAILED) storage.markUnreachable(chest, System.currentTimeMillis());
            task.activeChest = null;
            return true;
        }
        if (!hasOpenStorageContainer(player)) {
            if (task.phaseWaitTicks % 40 == 0) useOrPlace(mc, player, chest.x, chest.y, chest.z, 1);
            if (++task.phaseWaitTicks > MAX_OPEN_WAIT_TICKS) task.activeChest = null;
            return true;
        }
        if (!containerSync.isSettled()) return awaitServer(player, task);
        task.pendingStash = unused;
        task.pendingStashCount = unused.getStack().stackSize;
        containerSync.click(mc, player.openContainer.windowId, unused.slotNumber, 0, 1);
        return true;
    }

    private ChestKey nextStashChest(EntityClientPlayerMP player, ClientTask task) {
        return stashChest(player, task.stashTried, null);
    }

    /**
     * The nearest remembered chest not tried yet to store something in, first those that already hold the item, if one
     * is given. The chests of lines are none: what is stored there would mix with what the line makes.
     */
    private ChestKey stashChest(EntityClientPlayerMP player, Set<ChestKey> tried, StackKey item) {
        if (tried.size() >= MAX_STASH_CHESTS) return null;
        List<StorageMemory.Chest> chests = usableChests(player);
        sortByTravel(player, chests);
        ChestKey nearest = null;
        for (StorageMemory.Chest chest : chests) {
            ChestKey key = chest.key;
            if (tried.contains(key) || builtLines.isStation(key.dim, key.x, key.y, key.z)) continue;
            if (item == null || remembersItem(key, item)) return key;
            if (nearest == null) nearest = key;
        }
        return nearest;
    }

    private boolean retrieveCraftResources(Minecraft mc, EntityClientPlayerMP player, ClientTask task) {
        if (task.pendingRetrieval != null) {
            if (!containerSync.isSettled()) {
                if (++task.phaseWaitTicks > MAX_SYNC_WAIT_TICKS)
                    return failCraft(player, task, "The server did not answer the storage transfer");
                return true;
            }
            StackKey retrieved = task.pendingRetrieval;
            int moved = countCraftingKey(player, retrieved) - task.retrievalCountBefore;
            if (moved <= 0) return failCraft(player, task, "Storage transfer was not confirmed; inventory may be full");
            int remaining = task.requiredChestItems.get(retrieved)
                .intValue() - moved;
            if (remaining <= 0) task.requiredChestItems.remove(retrieved);
            else task.requiredChestItems.put(retrieved, Integer.valueOf(remaining));
            captureOpenStorage(mc, player, task.activeChest, false);
            task.pendingRetrieval = null;
            task.phaseWaitTicks = 0;
            return true;
        }
        StackKey needed = firstRequiredItem(task.requiredChestItems);
        if (needed == null) {
            if (player.openContainer != player.inventoryContainer) player.closeScreen();
            task.craftPlan = null;
            task.craftPhase = CraftPhase.PLANNING;
            task.phaseWaitTicks = 5;
            updateAction(task, "verifying_retrieval", "Verifying retrieved ingredients with the server");
            return true;
        }
        // The chest just used may not hold the next item; memory follows every transfer, so it says where to go.
        if (task.activeChest != null && !remembersItem(task.activeChest, needed)) task.activeChest = null;
        if (task.activeChest == null) {
            if (player.openContainer != player.inventoryContainer) player.closeScreen();
            task.activeChest = findStoredChestWith(player, needed);
            task.activeChestOpened = false;
            task.phaseWaitTicks = 0;
            if (task.activeChest == null)
                return replanFromStorage(player, task, "No remembered chest still holds " + needed.canonical());
        }
        ChestKey chest = task.activeChest;
        String at = chest.x + "," + chest.y + "," + chest.z;
        updateAction(task, "retrieving", "Retrieving " + needed.canonical() + " from " + at);
        PlayerNavigator.Step approach = approachBlock(mc, player, chest.x, chest.y, chest.z);
        if (approach == PlayerNavigator.Step.MOVING) return true;
        if (approach == PlayerNavigator.Step.FAILED) {
            storage.markUnreachable(chest, System.currentTimeMillis());
            return replanFromStorage(player, task, "Cannot reach storage at " + at + ": " + navigator.getFailure());
        }
        IInventory inventory = chestInventory(mc, chest);
        if (inventory == null) {
            storage.forget(chest);
            return replanFromStorage(player, task, "Storage disappeared at " + at);
        }
        if (!hasOpenStorageContainer(player)) {
            if (task.phaseWaitTicks % 40 == 0) useOrPlace(mc, player, chest.x, chest.y, chest.z, 1);
            task.phaseWaitTicks++;
            if (task.phaseWaitTicks > MAX_OPEN_WAIT_TICKS) {
                storage.markUnreachable(chest, System.currentTimeMillis());
                return replanFromStorage(player, task, "Could not open storage at " + at);
            }
            return true;
        }
        if (!task.activeChestOpened) {
            // The first look confirms or corrects what the plan believed about this chest.
            task.activeChestOpened = true;
            captureOpenStorage(mc, player, chest, true);
        }
        task.retrievalCountBefore = countCraftingKey(player, needed);
        if (!shiftClickMatchingChestStack(mc, player, needed))
            return replanFromStorage(player, task, "Storage at " + at + " no longer holds " + needed.canonical());
        task.pendingRetrieval = needed;
        task.phaseWaitTicks = 0;
        return true;
    }

    /**
     * Remembered storage differed from the world: plan again from what is known now, keeping what was already
     * retrieved. A few corrections are expected after time away; more mean storage keeps changing under the bot.
     */
    private boolean replanFromStorage(EntityClientPlayerMP player, ClientTask task, String reason) {
        if (player.openContainer != player.inventoryContainer) player.closeScreen();
        task.activeChest = null;
        if (task.storageReplans >= MAX_STORAGE_REPLANS) return failCraft(
            player,
            task,
            reason + "; storage differed from memory " + MAX_STORAGE_REPLANS + " times during this action");
        task.storageReplans++;
        task.craftPlan = null;
        task.requiredChestItems.clear();
        task.craftPhase = CraftPhase.PLANNING;
        task.phaseWaitTicks = 5;
        updateAction(task, "replanning", reason + "; planning again from updated storage");
        return true;
    }

    private IInventory chestInventory(Minecraft mc, ChestKey key) {
        if (mc == null || mc.theWorld == null || mc.theWorld.provider.dimensionId != key.dim) return null;
        TileEntity tile = mc.theWorld.getTileEntity(key.x, key.y, key.z);
        return tile instanceof IInventory ? (IInventory) tile : null;
    }

    private boolean hasOpenStorageContainer(EntityClientPlayerMP player) {
        if (player == null || player.openContainer == null || player.openContainer == player.inventoryContainer)
            return false;
        return !(player.openContainer instanceof ContainerWorkbench);
    }

    /**
     * Records the open storage's contents. A first look ({@code compare}) counts a difference from memory as a
     * mismatch; later captures follow the bot's own transfers.
     */
    private void captureOpenStorage(Minecraft mc, EntityClientPlayerMP player, ChestKey key, boolean compare) {
        storage.record(
            key,
            blockId(mc.theWorld, key.x, key.y, key.z),
            openStorageItems(player),
            System.currentTimeMillis(),
            compare);
    }

    private Map<StackKey, Integer> openStorageItems(EntityClientPlayerMP player) {
        Map<StackKey, Integer> exactCounts = new HashMap<StackKey, Integer>();
        List slots = player.openContainer.inventorySlots;
        for (int i = 0; i < slots.size(); i++) {
            Object object = slots.get(i);
            if (!(object instanceof Slot)) continue;
            Slot slot = (Slot) object;
            if (slot.inventory == player.inventory) continue;
            ItemStack stack = slot.getStack();
            if (stack == null || stack.stackSize <= 0) continue;
            addStock(exactCounts, craftingKey(stack), stack.stackSize);
        }
        return exactCounts;
    }

    private StackKey firstRequiredItem(Map<StackKey, Integer> required) {
        for (Map.Entry<StackKey, Integer> entry : required.entrySet()) {
            if (entry.getValue()
                .intValue() > 0) return entry.getKey();
        }
        return null;
    }

    private static boolean hasRoomFor(EntityClientPlayerMP player, ItemStack stack) {
        for (ItemStack held : player.inventory.mainInventory) {
            if (held == null) return true;
            if (held.isItemEqual(stack) && ItemStack.areItemStackTagsEqual(held, stack)
                && held.stackSize + stack.stackSize <= held.getMaxStackSize()) return true;
        }
        return false;
    }

    private boolean remembersItem(ChestKey key, StackKey needed) {
        StorageMemory.Chest chest = storage.get(key);
        if (chest == null) return false;
        for (Map.Entry<StackKey, Integer> item : chest.items.entrySet())
            if (needed.matches(item.getKey()) && item.getValue()
                .intValue() > 0) return true;
        return false;
    }

    /** A usable chest remembered to hold the item: one verified this session if any, else the nearest. */
    private ChestKey findStoredChestWith(EntityClientPlayerMP player, StackKey needed) {
        List<StorageMemory.Chest> chests = usableChests(player);
        sortByTravel(player, chests);
        StorageMemory.Chest believed = null;
        for (StorageMemory.Chest chest : chests) {
            for (Map.Entry<StackKey, Integer> item : chest.items.entrySet()) {
                if (!needed.matches(item.getKey()) || item.getValue()
                    .intValue() <= 0) continue;
                if (chest.state == StorageMemory.State.VERIFIED) return chest.key;
                if (believed == null) believed = chest;
                break;
            }
        }
        return believed == null ? null : believed.key;
    }

    private boolean shiftClickMatchingChestStack(Minecraft mc, EntityClientPlayerMP player, StackKey needed) {
        List slots = player.openContainer.inventorySlots;
        for (int i = 0; i < slots.size(); i++) {
            Object object = slots.get(i);
            if (!(object instanceof Slot)) continue;
            Slot slot = (Slot) object;
            ItemStack stack = slot.getStack();
            if (slot.inventory == player.inventory || stack == null || !needed.matches(craftingKey(stack))) continue;
            containerSync.click(mc, player.openContainer.windowId, slot.slotNumber, 0, 1);
            return true;
        }
        return false;
    }

    private boolean executeCraftPlan(Minecraft mc, EntityClientPlayerMP player, ClientTask task) {
        if (task.craftPlan == null) return failCraft(player, task, "Craft plan was lost");
        if (task.craftStepIndex >= task.craftPlan.getSteps()
            .size()) {
            clearOpenCraftingGrid(mc, player);
            if (player.openContainer != player.inventoryContainer) player.closeScreen();
            return countByQuery(player, task.itemQuery) >= task.targetCount ? false
                : failCraft(player, task, "Recipe steps finished but the requested output was not confirmed");
        }
        CraftPlan.Step step = task.craftPlan.getSteps()
            .get(task.craftStepIndex);
        RecipeDefinition recipe = step.getRecipe();
        if (recipe.getStation() == RecipeStation.FLUID_CONTAINER) {
            // The machine step that needs the fluid pours the containers itself.
            task.craftStepIndex++;
            task.craftRepeatIndex = 0;
            task.executionStage = CraftExecutionStage.PREPARE_STATION;
            return true;
        }
        if (recipe.getStation() == RecipeStation.FLUID_SOURCE) return runFluidSourceStep(mc, player, task, step);
        if (recipe.getStation() == RecipeStation.FURNACE) return runFurnaceStep(mc, player, task, step);
        if (recipe.getStation() == RecipeStation.GREGTECH)
            return runsInMultiblock(task, recipe) ? runMultiblockStep(mc, player, task, step)
                : runMachineStep(mc, player, task, step);
        if (recipe.getStation() != RecipeStation.PLAYER_2X2 && recipe.getStation() != RecipeStation.CRAFTING_TABLE)
            return failCraft(player, task, "No executor for recipe station " + recipe.getStationId());
        if (!prepareCraftingContainer(mc, player, task, recipe)) {
            TrackedAction action = trackedAction(task);
            return action == null || !action.isTerminal();
        }
        if (task.executionStage == CraftExecutionStage.CLEAR_GRID) {
            if (shiftClickFirstGridStack(mc, player)) return true;
            if (!containerSync.isSettled()) return awaitServer(player, task);
            task.craftSlotIndex = 0;
            task.rejectionsBefore = containerSync.getRejections();
            task.executionStage = CraftExecutionStage.PLACE_INGREDIENTS;
        }
        if (task.executionStage == CraftExecutionStage.PLACE_INGREDIENTS) {
            List<IngredientRequirement> slots = recipe.getSlots();
            while (task.craftSlotIndex < slots.size() && slots.get(task.craftSlotIndex) == null) task.craftSlotIndex++;
            if (task.craftSlotIndex < slots.size()) {
                IngredientRequirement ingredient = slots.get(task.craftSlotIndex);
                int targetSlot = targetGridSlot(
                    recipe,
                    task.craftSlotIndex,
                    player.openContainer instanceof ContainerPlayer);
                if (!placeIngredient(mc, player, ingredient, targetSlot)) return failCraft(
                    player,
                    task,
                    "Planned ingredient was not present in inventory for " + recipe.getId());
                task.craftSlotIndex++;
                return true;
            }
            task.phaseWaitTicks = 0;
            task.executionStage = CraftExecutionStage.WAIT_OUTPUT;
        }
        if (task.executionStage == CraftExecutionStage.WAIT_OUTPUT) {
            if (!containerSync.isSettled()) return awaitServer(player, task);
            if (containerSync.getRejections() > task.rejectionsBefore) return failCraft(
                player,
                task,
                "The server rejected the ingredient placement for " + recipe.getId() + "; the grid was resynced");
            // The grid is now server-confirmed, so a missing or different output means the server's recipe differs.
            ItemStack output = outputSlot(player).getStack();
            if (output == null || !recipe.getOutput()
                .matches(craftingKey(output)))
                return rejectRecipeAndReplan(mc, player, task, recipe, serverRejected(recipe));
            if (!hasRoomFor(player, output)) return failCraft(
                player,
                task,
                "The inventory is full, so the crafted " + recipe.getOutput()
                    .canonical() + " has nowhere to go; free some inventory slots");
            task.outputCountBefore = countCraftingKey(player, recipe.getOutput());
            containerSync.click(mc, player.openContainer.windowId, outputSlot(player).slotNumber, 0, 1);
            task.phaseWaitTicks = 0;
            task.executionStage = CraftExecutionStage.VERIFY_OUTPUT;
            return true;
        }
        if (task.executionStage == CraftExecutionStage.VERIFY_OUTPUT) {
            if (!containerSync.isSettled()) return awaitServer(player, task);
            if (containerSync.getRejections() > task.rejectionsBefore)
                return rejectRecipeAndReplan(mc, player, task, recipe, serverRejected(recipe));
            if (countCraftingKey(player, recipe.getOutput()) <= task.outputCountBefore)
                return failCraft(player, task, "Server did not confirm crafted output for " + recipe.getId());
            task.craftRepeatIndex++;
            if (task.craftRepeatIndex >= step.getCrafts()) {
                task.craftStepIndex++;
                task.craftRepeatIndex = 0;
            }
            task.executionStage = CraftExecutionStage.PREPARE_STATION;
            task.craftSlotIndex = 0;
            task.phaseWaitTicks = 0;
            updateAction(
                task,
                "crafting",
                "Completed recipe step " + task.craftStepIndex
                    + " of "
                    + task.craftPlan.getSteps()
                        .size());
        }
        return true;
    }

    /**
     * An unattended bot cannot fight, so it leaves when a hostile mob gets close or shoots, or health runs low. What
     * happened is kept for the companion, which sees it in the snapshot (also after the player reconnects) and in the
     * failed actions. The bot never reconnects by itself.
     */
    private void disconnectForSafety(final Minecraft mc, String reason) {
        if (leaving) return;
        leaving = true;
        lastInterruption = interruption(mc, reason);
        lastCompanionActionMs = 0L;
        System.out.println("[GTNH AI Bot] Disconnecting for safety: " + reason);
        // Leave between ticks, as the pause menu does, so other mods never see the world vanish mid-tick.
        mc.func_152344_a(new Runnable() {

            @Override
            public void run() {
                if (mc.theWorld == null) return;
                mc.theWorld.sendQuittingDisconnectingPacket();
                mc.loadWorld((WorldClient) null);
                mc.displayGuiScreen(new GuiMainMenu());
            }
        });
    }

    /**
     * Records the death for the companion and fails the queued actions; the companion can walk the bot back to the
     * death spot, where GTNH's graves keep its items. An unattended bot then respawns, as the death screen's button
     * does, unless someone used the game since it died. Hardcore worlds are left alone: respawning there deletes a
     * single-player world and bans the player from a server.
     */
    private void tickDead(Minecraft mc, boolean unattended) {
        long now = System.currentTimeMillis();
        if (diedAtMs == 0L) {
            diedAtMs = now;
            respawnRequested = false;
            String cause = chatLog.takeDeathOf(mc.thePlayer.getCommandSenderName());
            String reason = cause == null ? "the player died" : cause;
            JsonObject death = interruption(mc, reason);
            death.addProperty("died", true);
            lastInterruption = death;
            String message = "Died at " + death.get("x")
                + " "
                + death.get("y")
                + " "
                + death.get("z")
                + " in dimension "
                + death.get("dimension")
                + ": "
                + reason;
            System.out.println("[GTNH AI Bot] " + message);
            abandonTasks(message);
        }
        // A person who played moments ago may be reading the death screen; moving the mouse there is not seen.
        if (respawnRequested || !unattended
            || now - diedAtMs < RESPAWN_DELAY_MS
            || now - lastHumanInputMs < HUMAN_IDLE_MS
            || mc.theWorld.getWorldInfo()
                .isHardcoreModeEnabled())
            return;
        respawnRequested = true;
        mc.thePlayer.respawnPlayer();
        mc.displayGuiScreen(null);
    }

    /** Where and when the bot was interrupted, and the action it was running. */
    private JsonObject interruption(Minecraft mc, String reason) {
        JsonObject interruption = new JsonObject();
        interruption.addProperty("reason", reason);
        interruption.addProperty("time", System.currentTimeMillis());
        interruption.addProperty("x", MathHelper.floor_double(mc.thePlayer.posX));
        interruption.addProperty("y", MathHelper.floor_double(PlayerNavigator.feetY(mc.thePlayer) + 0.01D));
        interruption.addProperty("z", MathHelper.floor_double(mc.thePlayer.posZ));
        interruption.addProperty("dimension", mc.theWorld.provider.dimensionId);
        synchronized (this) {
            // An eat queued ahead of the action has no ID and no multiblock: look past it.
            ClientTask acting = null;
            String left = null;
            for (ClientTask queued : tasks) {
                if (acting == null && queued.actionId != null) acting = queued;
                if (left == null) left = ownLeftBehind(queued);
            }
            if (acting != null) interruption.addProperty("actionId", acting.actionId);
            left = left == null ? worldLeftBehind() : withLeftBehind(left);
            if (left != null) interruption.addProperty("leftBehind", left);
        }
        return interruption;
    }

    /** Fails every queued action with the reason, then clears the queue. */
    private synchronized void abandonTasks(String reason) {
        for (ClientTask pending : tasks) {
            TrackedAction action = trackedAction(pending);
            String left = leftBehind(pending);
            if (action != null) action.fail(reason + (left == null ? "" : "; " + left));
        }
        stopTasks(false);
    }

    /**
     * Eats between movements when hungry, including the walks between chests of a craft; container work and recipe
     * execution are never interrupted.
     */
    private void scheduleAutoEat(EntityClientPlayerMP player) {
        if (autoEatCooldown > 0) {
            autoEatCooldown--;
            return;
        }
        if (player.getFoodStats()
            .getFoodLevel() > Survival.AUTO_EAT_FOOD_LEVEL) return;
        synchronized (this) {
            ClientTask current = tasks.peek();
            // With no task running, an open screen is one a finished action left behind; eating closes it.
            if (current != null && (!canPauseToEat(current) || player.openContainer != player.inventoryContainer))
                return;
            if (Survival.findFood(player, null) < 0) {
                autoEatCooldown = AUTO_EAT_RETRY_TICKS;
                return;
            }
            tasks.addFirst(ClientTask.eat(null));
        }
        navigator.reset();
        autoEatCooldown = AUTO_EAT_RETRY_TICKS;
    }

    private static boolean canPauseToEat(ClientTask task) {
        // A use or place walks until it clicks, and finishes with the click.
        if (task.kind == TaskKind.GOTO || task.kind == TaskKind.FOLLOW
            || task.kind == TaskKind.USE
            || task.kind == TaskKind.PLACE) return true;
        if (task.kind == TaskKind.BUILD && task.craftPhase != CraftPhase.RETRIEVING)
            return task.build == null || task.build.canPause();
        if (task.kind == TaskKind.TEND && task.craftPhase != CraftPhase.RETRIEVING
            && task.craftPhase != CraftPhase.SCANNING_STORAGE) return task.tender == null || task.tender.canPause();
        if (task.kind != TaskKind.CRAFT && task.kind != TaskKind.BUILD && task.kind != TaskKind.TEND
            || task.pendingRetrieval != null) return false;
        if (task.craftPhase == CraftPhase.NEW || task.craftPhase == CraftPhase.PLANNING) return true;
        // Walking to a chest, not while waiting for one to open.
        return (task.craftPhase == CraftPhase.SCANNING_STORAGE || task.craftPhase == CraftPhase.RETRIEVING)
            && task.phaseWaitTicks == 0;
    }

    /**
     * Crafts and long walks start with a food reserve when the inventory runs low and storage is known to hold food.
     */
    private boolean needsFoodReserve(Minecraft mc, EntityClientPlayerMP player, ClientTask task) {
        if (task.foodFetch || mc.playerController.isInCreativeMode()) return false;
        if (task.kind == TaskKind.GOTO) {
            double dx = task.x + 0.5D - player.posX;
            double dz = task.z + 0.5D - player.posZ;
            if (dx * dx + dz * dz < LONG_TRIP_BLOCKS * LONG_TRIP_BLOCKS) return false;
        } else if (task.kind != TaskKind.CRAFT && task.kind != TaskKind.TEND) return false;
        return Survival.lowOnFood(player);
    }

    /** Queues a fetch of safe food from the nearest remembered chest holding some, ahead of the given task. */
    private boolean queueFoodFetch(EntityClientPlayerMP player, ClientTask task) {
        long now = System.currentTimeMillis();
        List<StorageMemory.Chest> chests = chestsInDimension(player.worldObj.provider.dimensionId);
        sortByTravel(player, chests);
        for (StorageMemory.Chest chest : chests) {
            if (!chest.knowsContents() || chest.isUnreachable(now)) continue;
            // The chest's food that restores the most now: Spice of Life makes foods eaten often worth little.
            Map.Entry<StackKey, Integer> item = null;
            int bestHunger = MIN_FETCH_HUNGER - 1;
            for (Map.Entry<StackKey, Integer> entry : chest.items.entrySet()) {
                StackKey key = entry.getKey();
                Object food = Item.itemRegistry.getObject(key.getItemId());
                if (key.getNbt()
                    .length() > 0 || !(food instanceof Item)) continue;
                int hunger = Survival.worthEating(player, new ItemStack((Item) food, 1, key.getDamage()));
                if (hunger > bestHunger) {
                    bestHunger = hunger;
                    item = entry;
                }
            }
            if (item != null) {
                StackKey key = item.getKey();
                String query = key.getItemId() + "@" + key.getDamage();
                ClientTask fetch = ClientTask
                    .craft(query, countByQuery(player, query) + Math.min(FOOD_FETCH_ITEMS, item.getValue()));
                fetch.foodFetch = true;
                fetch.foodChecked = true;
                synchronized (this) {
                    tasks.addFirst(fetch);
                }
                navigator.reset();
                updateAction(
                    task,
                    "fetching_food",
                    "Low on food; fetching " + query
                        + " from storage at "
                        + chest.key.x
                        + ","
                        + chest.key.y
                        + ","
                        + chest.key.z);
                return true;
            }
        }
        return false;
    }

    /**
     * Eats by sending the use-item packet directly. The vanilla client cancels eating on every tick the use key is not
     * physically held, but the server finishes eating by itself once it has started.
     */
    private boolean runEat(Minecraft mc, EntityClientPlayerMP player, ClientTask task) {
        if (task.eatStage == 0) {
            if (!player.getFoodStats()
                .needFood()) return failTask(player, task, "The player is not hungry");
            int slot = Survival.findFood(player, task.itemQuery);
            if (slot < 0) return failTask(
                player,
                task,
                task.itemQuery == null
                    ? "There is no food in the inventory worth eating; foods eaten often restore little, so a different"
                        + " food is needed"
                    : "No food matches " + task.itemQuery);
            ItemStack food = player.inventory.mainInventory[slot];
            task.eatTicks = Survival.eatingTicks(player, food);
            if (task.eatTicks <= 0) return failTask(player, task, "Minecraft refused to eat " + food.getDisplayName());
            if (task.eatTicks > Survival.MAX_EATING_TICKS) return failTask(
                player,
                task,
                "Eating " + food.getDisplayName()
                    + " would take "
                    + task.eatTicks / 20
                    + " seconds, since it was eaten often lately; a different food is needed");
            // Eating needs no screen; one left open by a finished action is closed first.
            if (player.openContainer != player.inventoryContainer) player.closeScreen();
            task.foodKey = craftingKey(food);
            task.foodBefore = countCraftingKey(player, task.foodKey);
            task.hungerBefore = player.getFoodStats()
                .getFoodLevel();
            if (slot < 9) player.inventory.currentItem = slot;
            else containerSync.click(mc, player.inventoryContainer.windowId, slot, player.inventory.currentItem, 2);
            task.eatStage = 1;
            task.phaseWaitTicks = 0;
            return true;
        }
        if (task.eatStage == 1) {
            // The held-item change is sent at the start of the next tick, before the use packet below.
            if (!containerSync.isSettled()) return ++task.phaseWaitTicks <= MAX_SYNC_WAIT_TICKS
                || failTask(player, task, "The server did not answer the hotbar swap");
            ItemStack held = player.inventory.getCurrentItem();
            if (!Survival.isFood(held)) return failTask(player, task, "Could not hold the food");
            mc.getNetHandler()
                .addToSendQueue(new C08PacketPlayerBlockPlacement(-1, -1, -1, 255, held, 0F, 0F, 0F));
            task.eatStage = 2;
            task.phaseWaitTicks = 0;
            return true;
        }
        int hunger = player.getFoodStats()
            .getFoodLevel();
        if (hunger > task.hungerBefore || countCraftingKey(player, task.foodKey) < task.foodBefore) {
            TrackedAction tracked = trackedAction(task);
            if (tracked != null)
                tracked.complete("Ate " + task.foodKey.canonical() + "; hunger " + task.hungerBefore + " -> " + hunger);
            return false;
        }
        if (++task.phaseWaitTicks > task.eatTicks + EAT_LATENCY_TICKS) {
            // Stop the server's eating, which would otherwise go on until the held item changes.
            mc.getNetHandler()
                .addToSendQueue(new C07PacketPlayerDigging(5, 0, 0, 0, 255));
            return failTask(player, task, "The server did not finish eating");
        }
        return true;
    }

    /**
     * Walks over the items the broken block dropped: they are only picked up within about a block of the player, and
     * mining happens from up to arm's reach away.
     */
    private boolean collectDrops(Minecraft mc, EntityClientPlayerMP player, ClientTask task) {
        task.collectTicks++;
        EntityItem drop = nearestDrop(mc.theWorld, task.x + 0.5D, task.y + 0.5D, task.z + 0.5D);
        TrackedAction tracked = trackedAction(task);
        if (drop == null) {
            if (task.collectTicks < DROP_SPAWN_TICKS) return true;
            if (tracked != null) tracked.complete("Broke the block and picked up its drops");
            return false;
        }
        if (task.collectTicks > MAX_COLLECT_TICKS) {
            if (tracked != null) tracked.complete("Broke the block; some drops were not picked up");
            return false;
        }
        Pos at = new Pos(
            MathHelper.floor_double(drop.posX),
            MathHelper.floor_double(drop.boundingBox.minY + 0.01D),
            MathHelper.floor_double(drop.posZ));
        PlayerNavigator.Step step = navigator
            .tick(mc.theWorld, player, Goal.standAt(at), "collect " + drop.getEntityId());
        if (step == PlayerNavigator.Step.FAILED) {
            if (tracked != null)
                tracked.complete("Broke the block; could not reach its drops: " + navigator.getFailure());
            return false;
        }
        return true;
    }

    private static EntityItem nearestDrop(World world, double x, double y, double z) {
        EntityItem nearest = null;
        double nearestSq = DROP_SEARCH_RADIUS * DROP_SEARCH_RADIUS;
        for (Object o : world.loadedEntityList) {
            if (!(o instanceof EntityItem) || ((EntityItem) o).isDead) continue;
            EntityItem item = (EntityItem) o;
            double distanceSq = item.getDistanceSq(x, y, z);
            if (distanceSq < nearestSq) {
                nearest = item;
                nearestSq = distanceSq;
            }
        }
        return nearest;
    }

    private boolean awaitServer(EntityClientPlayerMP player, ClientTask task) {
        if (++task.phaseWaitTicks > MAX_SYNC_WAIT_TICKS)
            return failCraft(player, task, "The server did not answer the crafting grid clicks");
        return true;
    }

    private static String serverRejected(RecipeDefinition recipe) {
        return "Server rejected " + recipe.getId() + " from " + recipe.getProvider();
    }

    /** Leaves out a recipe that failed in the world for the rest of the session and plans another route. */
    private boolean rejectRecipeAndReplan(Minecraft mc, EntityClientPlayerMP player, ClientTask task,
        RecipeDefinition recipe, String why) {
        if (task.rejectedRecipeCount >= 8) return replanCraft(mc, player, task, why);
        recipeIndex.getCatalog()
            .disable(recipe.getId());
        task.lastRejectedRecipeId = recipe.getId();
        return replanCraft(mc, player, task, why + "; trying the next loaded recipe");
    }

    /** Plans the craft again from the inventory, chests, and tanks as they are now. */
    private boolean replanCraft(Minecraft mc, EntityClientPlayerMP player, ClientTask task, String why) {
        task.rejectedRecipeCount++;
        if (task.rejectedRecipeCount > 8)
            return failCraft(player, task, "Too many recipes failed in the world; last: " + why);
        return restartPlanning(mc, player, task, why);
    }

    private boolean restartPlanning(Minecraft mc, EntityClientPlayerMP player, ClientTask task, String why) {
        clearOpenCraftingGrid(mc, player);
        if (player.openContainer != player.inventoryContainer) closeMachine(mc, player);
        task.craftPlan = null;
        task.craftPhase = CraftPhase.PLANNING;
        task.phaseWaitTicks = 4;
        task.craftStepIndex = 0;
        task.craftRepeatIndex = 0;
        task.craftSlotIndex = 0;
        task.executionStage = CraftExecutionStage.PREPARE_STATION;
        updateAction(task, "replanning", why);
        return true;
    }

    private String craftPlanningContext(ClientTask task) {
        if (task.kind == TaskKind.TEND) return "Restocking line " + task.itemQuery;
        return task.lastRejectedRecipeId == null ? "Planning recipe" : "Rejected " + task.lastRejectedRecipeId;
    }

    private boolean prepareCraftingContainer(Minecraft mc, EntityClientPlayerMP player, ClientTask task,
        RecipeDefinition recipe) {
        if (recipe.getStation() == dev.nottambok.gtnhaibot.client.crafting.RecipeStation.PLAYER_2X2) {
            if (player.openContainer != player.inventoryContainer) player.closeScreen();
            if (!(player.openContainer instanceof ContainerPlayer)) return false;
            if (task.executionStage == CraftExecutionStage.PREPARE_STATION) {
                task.executionStage = CraftExecutionStage.CLEAR_GRID;
                task.phaseWaitTicks = 0;
            }
            return true;
        }
        if (player.openContainer instanceof ContainerWorkbench) {
            if (task.executionStage == CraftExecutionStage.PREPARE_STATION) {
                task.executionStage = CraftExecutionStage.CLEAR_GRID;
                task.phaseWaitTicks = 0;
            }
            return true;
        }
        if (task.craftingTable == null) {
            task.craftingTable = nearestBlock(player, "minecraft:crafting_table", Collections.<BlockPos>emptySet());
            if (task.craftingTable == null) {
                failCraft(player, task, "No nearby crafting table is available for " + recipe.getId());
                return false;
            }
        }
        openStation(mc, player, task, task.craftingTable, "crafting table");
        return false;
    }

    /**
     * Walks to a station block and right-clicks it until its container opens. Returns false once the craft has failed.
     */
    private boolean openStation(Minecraft mc, EntityClientPlayerMP player, ClientTask task, BlockPos at, String name) {
        updateAction(task, "opening_station", "Opening " + name + " at " + at.x + "," + at.y + "," + at.z);
        PlayerNavigator.Step approach = approachBlock(mc, player, at.x, at.y, at.z);
        if (approach == PlayerNavigator.Step.MOVING) return true;
        if (approach == PlayerNavigator.Step.FAILED)
            return failCraft(player, task, "Cannot reach the nearby " + name + ": " + navigator.getFailure());
        if (task.phaseWaitTicks % 40 == 0) useOrPlace(mc, player, at.x, at.y, at.z, 1);
        if (++task.phaseWaitTicks > MAX_OPEN_WAIT_TICKS)
            return failCraft(player, task, "Could not open the nearby " + name);
        return true;
    }

    /**
     * Runs one furnace step: loads the planned inputs and fuel with exact clicks (a shift-click sends logs to the input
     * slot even when they are meant as fuel), collects each output as it finishes, and ends when every input is
     * smelted.
     */
    private boolean runFurnaceStep(Minecraft mc, EntityClientPlayerMP player, ClientTask task, CraftPlan.Step step) {
        RecipeDefinition recipe = step.getRecipe();
        if (!(player.openContainer instanceof ContainerFurnace)) {
            if (task.furnace == null) task.furnace = nearestFurnace(player, task.busyFurnaces);
            if (task.furnace == null) return failCraft(
                player,
                task,
                "No nearby furnace is available for " + recipe.getId()
                    + (task.busyFurnaces.isEmpty() ? "" : "; the nearby ones hold someone else's items"));
            if (player.openContainer != player.inventoryContainer) player.closeScreen();
            return openStation(mc, player, task, task.furnace, "furnace");
        }
        if (!containerSync.isSettled()) return awaitServer(player, task);
        List slots = player.openContainer.inventorySlots;
        Slot input = (Slot) slots.get(0);
        Slot fuelSlot = (Slot) slots.get(1);
        Slot output = (Slot) slots.get(2);
        IngredientRequirement ingredient = recipe.getSlots()
            .get(0);
        if (task.executionStage == CraftExecutionStage.PREPARE_STATION) {
            // Whatever is already in the furnace is someone else's: smelting along with it, or collecting it, would
            // take what the bot did not put in.
            ItemStack busy = input.getStack() != null ? input.getStack() : output.getStack();
            if (busy != null) {
                updateAction(
                    task,
                    "smelting",
                    "The furnace at " + task.furnace
                        + " is in use: it holds "
                        + stackKey(busy)
                        + "; trying another one");
                task.busyFurnaces.add(task.furnace);
                task.furnace = null;
                player.closeScreen();
                return true;
            }
            task.smeltsToLoad = step.getCrafts();
            task.fuelToLoad = new LinkedHashMap<StackKey, Integer>(step.getFuel());
            task.outputCountBefore = countCraftingKey(player, recipe.getOutput());
            task.rejectionsBefore = containerSync.getRejections();
            task.phaseWaitTicks = 0;
            task.furnaceProgress = -1;
            task.executionStage = CraftExecutionStage.SMELTING;
            updateAction(task, "smelting", "Smelting " + step.getCrafts() + " x " + recipe.getOutput());
        }
        if (containerSync.getRejections() > task.rejectionsBefore)
            return failCraft(player, task, "The server rejected a furnace transfer for " + recipe.getId());
        int window = player.openContainer.windowId;
        if (output.getStack() != null) {
            // Collect whatever finished, so the next smelt has room; a settled click that left it there found no room.
            if (++task.collectAttempts > 3)
                return failCraft(player, task, "The inventory is full; cannot take the furnace output");
            containerSync.click(mc, window, output.slotNumber, 0, 1);
            return true;
        }
        task.collectAttempts = 0;
        if (task.smeltsToLoad > 0) {
            int moved = loadSlot(mc, player, input, ingredient.getAlternatives(), task.smeltsToLoad);
            if (moved < 0)
                return failCraft(player, task, "Planned furnace input is not in the inventory for " + recipe.getId());
            if (moved > 0) {
                task.smeltsToLoad -= moved;
                return true;
            }
        }
        if (!task.fuelToLoad.isEmpty()) {
            Map.Entry<StackKey, Integer> next = task.fuelToLoad.entrySet()
                .iterator()
                .next();
            int moved = loadSlot(
                mc,
                player,
                fuelSlot,
                Collections.singletonList(next.getKey()),
                next.getValue()
                    .intValue());
            if (moved < 0)
                return failCraft(player, task, "Planned furnace fuel is not in the inventory: " + next.getKey());
            if (moved > 0) {
                int remaining = next.getValue()
                    .intValue() - moved;
                if (remaining > 0) next.setValue(Integer.valueOf(remaining));
                else task.fuelToLoad.remove(next.getKey());
                return true;
            }
        }
        if (task.smeltsToLoad == 0 && input.getStack() == null) {
            int produced = countCraftingKey(player, recipe.getOutput()) - task.outputCountBefore;
            int expected = step.getCrafts() * recipe.getOutputCount();
            if (produced < expected) return failCraft(
                player,
                task,
                "The furnace produced " + produced + " of " + expected + " " + recipe.getOutput());
            player.closeScreen();
            task.craftStepIndex++;
            task.craftRepeatIndex = 0;
            task.executionStage = CraftExecutionStage.PREPARE_STATION;
            task.phaseWaitTicks = 0;
            updateAction(
                task,
                "crafting",
                "Completed recipe step " + task.craftStepIndex
                    + " of "
                    + task.craftPlan.getSteps()
                        .size());
            return true;
        }
        // The container's furnace mirrors the server's progress bars while the GUI is open.
        TileEntityFurnace furnace = input.inventory instanceof TileEntityFurnace ? (TileEntityFurnace) input.inventory
            : null;
        int cookTime = furnace == null ? 0 : furnace.furnaceCookTime;
        int progress = (input.getStack() == null ? 0 : input.getStack().stackSize) * CraftPlanner.SMELT_TICKS
            + cookTime;
        if (progress != task.furnaceProgress) {
            task.furnaceProgress = progress;
            task.phaseWaitTicks = 0;
            return true;
        }
        if (++task.phaseWaitTicks <= FURNACE_STALL_TICKS) return true;
        // Hand the unsmelted input back before giving up, so it is not stranded in the furnace.
        if (input.getStack() != null) containerSync.click(mc, window, input.slotNumber, 0, 1);
        boolean burning = furnace != null && furnace.furnaceBurnTime > 0;
        return failCraft(
            player,
            task,
            burning ? "The furnace is not smelting " + ingredient.getAlternatives()
                .get(0) + "; the server may not have this recipe" : "The furnace ran out of fuel");
    }

    /**
     * Moves up to count items matching the keys from the inventory into a station slot, stacking onto what the slot
     * holds. Returns how many moved, 0 when the slot has no room for them yet, or -1 when the inventory has none.
     */
    private int loadSlot(Minecraft mc, EntityClientPlayerMP player, Slot target, List<StackKey> keys, int count) {
        ItemStack present = target.getStack();
        Slot source = null;
        boolean inInventory = false;
        for (Object object : player.openContainer.inventorySlots) {
            Slot slot = (Slot) object;
            ItemStack stack = slot.getStack();
            if (!GregTechMachines.isPlayerSlot(slot, player.inventory) || stack == null
                || !matchesAny(keys, craftingKey(stack))) continue;
            inInventory = true;
            if (present == null || present.isItemEqual(stack) && ItemStack.areItemStackTagsEqual(present, stack)) {
                source = slot;
                break;
            }
        }
        if (!inInventory) return -1;
        if (source == null) return 0;
        ItemStack stack = source.getStack();
        int limit = Math.min(target.getSlotStackLimit(), stack.getMaxStackSize());
        int moving = Math.min(count, Math.min(stack.stackSize, limit - (present == null ? 0 : present.stackSize)));
        if (moving <= 0) return 0;
        int window = player.openContainer.windowId;
        containerSync.click(mc, window, source.slotNumber, 0, 0);
        if (moving == stack.stackSize) {
            containerSync.click(mc, window, target.slotNumber, 0, 0);
            return moving;
        }
        // A right-click places exactly one item; the rest goes back where it came from.
        for (int i = 0; i < moving; i++) containerSync.click(mc, window, target.slotNumber, 1, 0);
        containerSync.click(mc, window, source.slotNumber, 0, 0);
        return moving;
    }

    /** The slot with a stack of the items that has room for more, else the first empty one, or null. */
    private Slot slotWithRoom(List<Slot> slots, List<StackKey> keys) {
        Slot empty = null;
        for (Slot slot : slots) {
            ItemStack stack = slot == null ? null : slot.getStack();
            if (stack != null && stack.stackSize < stack.getMaxStackSize() && matchesAny(keys, craftingKey(stack)))
                return slot;
            if (stack == null && slot != null && empty == null) empty = slot;
        }
        return empty;
    }

    /**
     * Runs one GregTech step on a single-block machine. Every basic machine shares one inventory layout, so one
     * executor serves them all: it sets the programmed circuit, gives each ingredient its own input slot and tops it up
     * as the machine consumes it, collects every output, and takes back what stays in the machine (molds, leftovers)
     * when the step is done.
     */
    private boolean runMachineStep(Minecraft mc, EntityClientPlayerMP player, ClientTask task, CraftPlan.Step step) {
        if (task.executionStage == CraftExecutionStage.SWITCH_OFF_OUTPUT) return switchOffOutput(mc, player, task);
        RecipeDefinition recipe = step.getRecipe();
        MachineRecipe machine = recipe.getMachine();
        Map<Integer, Slot> slots = machineSlots(player);
        TileEntity tile = task.machine == null ? null
            : mc.theWorld.getTileEntity(task.machine.x, task.machine.y, task.machine.z);
        if (tile == null || slots.isEmpty()) {
            if (task.machine == null || tile == null) {
                Set<BlockPos> excluded = task.unusableMachines;
                if (machine.needsCleanroom()) {
                    excluded = new HashSet<BlockPos>(excluded);
                    excluded.addAll(task.cleanroomRefused);
                }
                task.machine = chooseMachine(
                    player,
                    machine,
                    machine.getFluidAmount() * step.getCrafts(),
                    excluded,
                    canDrain(player, task));
                task.phaseWaitTicks = 0;
                task.machineOpenTicks = 0;
                task.collectAttempts = 0;
                if (task.machine == null && task.refusedMachines > 0) {
                    // Machines that take the inputs but will not run them point at the recipe: try another route.
                    String why = "No " + machine.getRecipeMap()
                        + " machine would run "
                        + recipe.getOutput()
                        + " (no power or steam, or the server's recipe differs)";
                    task.unusableMachines.clear();
                    task.autoOutputMachines = 0;
                    task.refusedMachines = 0;
                    return rejectRecipeAndReplan(mc, player, task, recipe, why);
                }
                // The cleanroom, not the recipe, is the likely reason machines inside one did not run it.
                if (task.machine == null && machine.needsCleanroom() && !task.cleanroomRefused.isEmpty())
                    return replanCraft(
                        mc,
                        player,
                        task,
                        "No machine inside a running cleanroom ran " + recipe.getOutput()
                            + "; planning a route without them");
                if (task.machine == null && task.unusableMachines.isEmpty()) return failCraft(
                    player,
                    task,
                    "No reachable " + machine.getRecipeMap()
                        + " machine"
                        + (machine.needsCleanroom() ? " inside a running cleanroom" : "")
                        + " accepting "
                        + machine.getEuPerTick()
                        + " EU/t was found");
                // The plan leaves out machines found unusable, so it takes another route if there is one.
                if (task.machine == null) return replanCraft(
                    mc,
                    player,
                    task,
                    "Every reachable " + machine.getRecipeMap()
                        + " machine"
                        + (task.autoOutputMachines == task.unusableMachines.size()
                            ? " outputs automatically and could not be switched off"
                            : " is busy, outputs automatically, or did not run (usually no power or steam)")
                        + "; planning a route without them");
            }
            if (player.openContainer != player.inventoryContainer) player.closeScreen();
            holdHarmlessItem(player);
            return openStation(mc, player, task, task.machine, "machine");
        }
        if (!containerSync.isSettled()) return awaitServer(player, task);
        GregTechMachines.Layout layout = GregTechMachines.layout(tile);
        if (layout == null) return failCraft(player, task, "The block at " + task.machine + " is not a basic machine");
        if (task.executionStage == CraftExecutionStage.PREPARE_STATION) {
            List<IngredientRequirement> ingredients = recipe.getCombinedIngredients();
            if (ingredients.size() > layout.inputCount) return failCraft(
                player,
                task,
                recipe.getId() + " needs " + ingredients.size() + " input slots; the machine has " + layout.inputCount);
            // The GUI syncs the machine's settings over its first ticks.
            if (task.machineOpenTicks++ < MACHINE_SYNC_TICKS) return true;
            // A running machine or someone else's inputs mean the machine is in use: try the next one. One that pushes
            // its output into pipes would lose the result; the bot switches that off for the run, unless the machine
            // has no button for it or the setting is not known to be on.
            GregTechMachines.Setting pushing = pushingSetting(tile, recipe);
            boolean autoOutput = pushing != null && !Boolean.TRUE.equals(GregTechMachines.setting(tile, pushing));
            if (autoOutput || GregTechMachines.isActive(tile)
                || firstStack(slots, layout.firstInput, layout.inputCount) != null) {
                if (autoOutput) task.autoOutputMachines++;
                task.unusableMachines.add(task.machine);
                task.machine = null;
                closeMachine(mc, player);
                return true;
            }
            TankReading tanks = rememberTank(task.machine, player.openContainer);
            // Only what the bot left in a machine is its own, so anything else in its outputs or tanks means someone
            // uses it. A machine that outputs automatically belongs to someone's line: the bot runs it only while it is
            // empty, since even its own leftovers there would mix with the line's.
            String held = null;
            if (firstStack(slots, layout.firstOutput, layout.outputCount) != null) held = "items in its output";
            else if (tanks.foreignIn || tanks.foreignOut
                || pushing != null && (tanks.fluid != null || tanks.outFluid != null)) held = "fluid in its tanks";
            if (held != null) {
                updateAction(
                    task,
                    "processing",
                    "The machine at " + task.machine
                        + " holds "
                        + held
                        + " that the bot may not take, so it leaves the machine alone; trying another one");
                task.unusableMachines.add(task.machine);
                task.machine = null;
                closeMachine(mc, player);
                return true;
            }
            if (tankRank(tanks, true, machine, 0, false) < 0) {
                Boolean draining = drainBlockingTank(mc, player, task, slots, layout, tanks, machine);
                if (draining != null) return draining.booleanValue();
                // No tanks, or another fluid in one that cannot be drained: this machine cannot run the recipe.
                task.unusableMachines.add(task.machine);
                task.machine = null;
                closeMachine(mc, player);
                return true;
            }
            if (pushing != null) {
                task.settingJob = new SettingJob(task.machine, pushing, false);
                task.configuredMachine = task.machine;
                task.executionStage = CraftExecutionStage.SWITCH_OFF_OUTPUT;
                updateAction(
                    task,
                    "configuring",
                    "Switching off the " + pushing.label + " of the machine at " + task.machine + " for the run");
                return true;
            }
            task.machineInputs = new LinkedHashMap<IngredientRequirement, Integer>();
            for (IngredientRequirement ingredient : ingredients) task.machineInputs.put(
                ingredient,
                Integer.valueOf(ingredient.getCount() * (ingredient.isConsumed() ? step.getCrafts() : 1)));
            task.outputCountBefore = heldCount(player, recipe.getOutput());
            task.outputsBefore = new HashMap<StackKey, Integer>();
            for (StackKey made : machine.getItemOutputs()
                .keySet()) task.outputsBefore.put(made, Integer.valueOf(heldCount(player, made)));
            task.machineLoaded = new HashMap<IngredientRequirement, Integer>();
            task.rejectionsBefore = containerSync.getRejections();
            task.collectAttempts = 0;
            task.machineProgress = -1L;
            task.machineStallTicks = 0;
            task.machineStarted = false;
            task.phaseWaitTicks = 0;
            if (machine.getCircuit() != MachineRecipe.NO_CIRCUIT) {
                if (!GregTechMachines.setCircuit(tile, machine.getCircuit()))
                    return failCraft(player, task, "Could not set the machine's programmed circuit");
            } else if (circuitIn(tile, slots, layout) != null) {
                // Someone's leftover circuit could select a different recipe for the same inputs.
                GregTechMachines.clearCircuit(player.openContainer, layout.circuitSlot);
            }
            task.executionStage = machine.getFluidInput() == null ? CraftExecutionStage.CONFIGURE_MACHINE
                : CraftExecutionStage.FILL_TANK;
            task.pourPending = false;
            task.pourFailures = 0;
            task.fluidWaitTicks = 0;
            updateAction(
                task,
                "processing",
                "Running " + step.getCrafts() + " x " + recipe.getOutput() + " in the machine at " + task.machine);
        }
        if (task.executionStage == CraftExecutionStage.FILL_TANK)
            return fillMachineTank(mc, player, task, step, slots, layout);
        if (task.executionStage == CraftExecutionStage.CONFIGURE_MACHINE) {
            // Loading before the circuit is set could start a different recipe on the same inputs.
            ItemStack circuit = circuitIn(tile, slots, layout);
            boolean configured = machine.getCircuit() == MachineRecipe.NO_CIRCUIT ? circuit == null
                : circuit != null && circuit.getItemDamage() == machine.getCircuit();
            if (!configured && task.phaseWaitTicks++ < MACHINE_CIRCUIT_WAIT_TICKS) return true;
            task.executionStage = CraftExecutionStage.PROCESSING;
        }
        if (containerSync.getRejections() > task.rejectionsBefore)
            return failMachine(mc, player, task, slots, layout, "The server rejected a transfer into the machine");
        int expected = recipe.expectedOutput(step.getCrafts());
        final FluidContainer into = recipe.getOutputContainer();
        if (into != null || player.inventory.getItemStack() != null) {
            // A fluid output is drawn into empty containers as it appears; anything else held is put down first, since
            // loading and collecting go through the cursor.
            int filled = heldCount(player, recipe.getOutput()) - task.outputCountBefore;
            int wanted = 0;
            GregTechMachines.FluidSlot outputTank = null;
            if (into != null) {
                outputTank = GregTechMachines.fluidOutput(player.openContainer);
                if (outputTank == null)
                    return failMachine(mc, player, task, slots, layout, "The machine's output tank is not shown");
                FluidStack stored = outputTank.getContent();
                wanted = stored == null || !into.getFluid()
                    .equals(
                        stored.getFluid()
                            .getName()) ? 0 : Math.min(expected - filled, stored.amount / into.getCapacity());
            }
            Boolean drawing = moveFluid(
                mc,
                player,
                task,
                slots,
                layout,
                outputTank,
                into == null ? NO_CONTAINERS : new FluidContainers() {

                    @Override
                    public int millibuckets(ItemStack stack) {
                        return into.getEmpty()
                            .matches(craftingKey(stack)) ? into.getCapacity() : 0;
                    }
                },
                filled,
                wanted,
                "The machine at " + task.machine + " did not fill the held " + (into == null ? "" : into.getEmpty()),
                into == null ? null
                    : "No empty " + into.getEmpty() + " is in the inventory to draw the " + into.getFluid() + " into");
            if (drawing != null) return drawing.booleanValue();
        }
        int window = player.openContainer.windowId;
        Slot output = ownOutput(player, task, slots, layout, recipe, step.getCrafts());
        if (output != null) {
            // Collect as outputs appear, so a full output slot never pauses the machine. A machine making several
            // crafts fills it again and again; only answered clicks that took nothing mean there is no room.
            if (!containerSync.isSettled()) return true;
            int have = heldCount(player, craftingKey(output.getStack()));
            if (have > task.collectedCount) task.collectAttempts = 0;
            task.collectedCount = have;
            if (++task.collectAttempts > 3)
                return failMachine(mc, player, task, slots, layout, "The inventory is full; cannot take the output");
            containerSync.click(mc, window, output.slotNumber, 0, 1);
            return true;
        }
        // Every ingredient goes in during the same tick: the machine checks its recipes whenever its inventory
        // changes, and a partial load can match another recipe of the same machine.
        int inputSlot = layout.firstInput;
        boolean loaded = true;
        boolean movedAny = false;
        for (Map.Entry<IngredientRequirement, Integer> entry : task.machineInputs.entrySet()) {
            Slot target = slots.get(Integer.valueOf(inputSlot++));
            int remaining = entry.getValue()
                .intValue();
            if (remaining <= 0) continue;
            loaded = false;
            if (target == null) return failCraft(player, task, "The machine GUI does not show input slot " + inputSlot);
            List<StackKey> keys = entry.getKey()
                .getAlternatives();
            int moved = loadSlot(mc, player, target, keys, remaining);
            if (moved < 0) return failMachine(
                mc,
                player,
                task,
                slots,
                layout,
                "Planned machine input is not in the inventory: " + keys.get(0));
            if (moved > 0) {
                entry.setValue(Integer.valueOf(remaining - moved));
                Integer loadedBefore = task.machineLoaded.get(entry.getKey());
                task.machineLoaded
                    .put(entry.getKey(), Integer.valueOf((loadedBefore == null ? 0 : loadedBefore.intValue()) + moved));
                task.collectAttempts = 0;
                movedAny = true;
            }
        }
        if (movedAny) return true;
        int produced = heldCount(player, recipe.getOutput()) - task.outputCountBefore;
        boolean active = GregTechMachines.isActive(tile);
        if (loaded && produced >= expected && !active) {
            // What is left of the bot's ingredients, such as a mold, goes back with it. On a line's machine only what
            // the recipe keeps does, since more of a used-up ingredient may be the line's.
            Slot leftover = ownInput(task, slots, layout, lineRun(task));
            if (leftover != null) {
                if (++task.collectAttempts > 3) return failCraft(
                    player,
                    task,
                    "The inventory is full; cannot take back " + craftingKey(leftover.getStack()));
                containerSync.click(mc, window, leftover.slotNumber, 0, 1);
                return true;
            }
            leaveFluids(task, player.openContainer);
            rememberTank(task.machine, player.openContainer);
            player.closeScreen();
            return completeStationStep(task);
        }
        int inputs = 0;
        for (int i = 0; i < layout.inputCount; i++) {
            Slot slot = slots.get(Integer.valueOf(layout.firstInput + i));
            if (slot != null && slot.getStack() != null) inputs += slot.getStack().stackSize;
        }
        if (active || produced > 0) task.machineStarted = true;
        long progress = inputs * 1000003L + produced * 2L + (active ? 1L : 0L);
        if (progress != task.machineProgress) {
            task.machineProgress = progress;
            task.machineStallTicks = 0;
            return true;
        }
        ++task.machineStallTicks;
        if (!active && task.machineStallTicks > MACHINE_START_TICKS
            && loaded
            && recipe.isYieldUncertain()
            && !consumedInputsLeft(slots, layout, task.machineInputs)) {
            // Every input is used, so the machine ran all its crafts: falling short was bad luck, unless making nothing
            // at all was too unlikely for that.
            double nothing = Math
                .pow(1.0D - (double) recipe.getOutputChance() / RecipeDefinition.CERTAIN, step.getCrafts());
            if (produced > 0 || nothing >= UNLUCKY_ENOUGH)
                return replanShortfall(mc, player, task, slots, layout, recipe, produced, expected);
            takeBackInputs(mc, player, task, slots, layout);
            player.closeScreen();
            String why = "The machine at " + task.machine
                + " made no "
                + recipe.getOutput()
                + " in "
                + step.getCrafts()
                + " runs";
            if (machine.needsCleanroom()) task.cleanroomRefused.add(task.machine);
            task.machine = null;
            return machine.needsCleanroom() ? replanCraft(mc, player, task, why + "; its cleanroom is not clean yet")
                : rejectRecipeAndReplan(mc, player, task, recipe, why + "; the server's recipe likely differs");
        }
        if (!active && produced == 0 && task.machineStallTicks > MACHINE_START_TICKS) {
            // The client cannot see a machine's power or steam, but a machine that never starts, or stops without
            // making anything, tells the same: use another. For a cleanroom recipe the cleanroom is the likely cause,
            // so the machine stays usable for other recipes.
            takeBackInputs(mc, player, task, slots, layout);
            player.closeScreen();
            if (machine.needsCleanroom()) task.cleanroomRefused.add(task.machine);
            else {
                task.unusableMachines.add(task.machine);
                task.refusedMachines++;
            }
            updateAction(
                task,
                "processing",
                "The machine at " + task.machine
                    + (task.machineStarted ? " stopped without making anything" : " did not start")
                    + "; trying another one");
            task.machine = null;
            task.executionStage = CraftExecutionStage.PREPARE_STATION;
            task.phaseWaitTicks = 0;
            return true;
        }
        if (task.machineStallTicks <= 2 * machine.getDurationTicks() + MACHINE_STALL_TICKS) return true;
        String reason = active ? "has been running one craft for too long"
            : GregTechMachines.isStuttering(tile) ? "lacks power or steam"
                : "stopped after " + produced + " of " + expected + " " + recipe.getOutput();
        return failMachine(mc, player, task, slots, layout, "The machine at " + task.machine + " " + reason);
    }

    /** Whether an input slot still holds an ingredient the recipe consumes; kept ones such as molds stay there. */
    private static boolean consumedInputsLeft(Map<Integer, Slot> slots, GregTechMachines.Layout layout,
        Map<IngredientRequirement, Integer> inputs) {
        int index = layout.firstInput;
        for (IngredientRequirement ingredient : inputs.keySet()) {
            Slot slot = slots.get(Integer.valueOf(index++));
            if (ingredient.isConsumed() && slot != null && slot.getStack() != null) return true;
        }
        return false;
    }

    /**
     * Whether the step's GregTech recipe runs in a multiblock: one a basic machine cannot run, or one no usable basic
     * machine of its map and voltage is left for. Chosen once per step, so a basic machine found unusable halfway does
     * not hand the step to a multiblock while its fluid sits in the basic machine's tank.
     */
    private boolean runsInMultiblock(ClientTask task, RecipeDefinition recipe) {
        if (task.routedPlan != task.craftPlan || task.routedStep != task.craftStepIndex) {
            MachineRecipe machine = recipe.getMachine();
            Long voltage = machineVoltage(task.unusableMachines, false).get(machine.getRecipeMap());
            task.routedPlan = task.craftPlan;
            task.routedStep = task.craftStepIndex;
            // The planner gives cleanroom recipes only to basic machines inside a cleanroom.
            task.multiblockRoute = !machine.needsCleanroom()
                && (!machine.fitsBasicMachine() || voltage == null || voltage.longValue() < machine.getEuPerTick());
        }
        return task.multiblockRoute;
    }

    /** What each multiblock near the bot can run, leaving out the ones this craft found it cannot use. */
    private List<MultiblockCapability> multiblockCapabilities(ClientTask task) {
        List<MultiblockCapability> capabilities = new ArrayList<MultiblockCapability>();
        for (GregTechMultiblocks.Multiblock multiblock : multiblocks)
            for (String map : multiblock.recipeMaps) capabilities.add(capability(multiblock, map, task));
        return capabilities;
    }

    private static MultiblockCapability capability(GregTechMultiblocks.Multiblock multiblock, String recipeMap,
        ClientTask task) {
        String problem = multiblock.problem != null ? multiblock.problem : task.multiblockProblems.get(at(multiblock));
        return new MultiblockCapability(
            multiblockName(multiblock),
            recipeMap,
            multiblock.euPerTick,
            multiblock.inputSlots(),
            multiblock.inputHatches.size(),
            multiblock.fluidOutputs,
            !multiblock.outputBuses.isEmpty(),
            multiblock.heat,
            problem);
    }

    private static String multiblockName(GregTechMultiblocks.Multiblock multiblock) {
        return multiblock.name + " at " + at(multiblock);
    }

    private static BlockPos at(GregTechMultiblocks.Multiblock multiblock) {
        return new BlockPos(multiblock.x, multiblock.y, multiblock.z);
    }

    /** The idle, then nearest, multiblock that can run the recipe as far as the bot knows, or null. */
    private GregTechMultiblocks.Multiblock chooseMultiblock(EntityClientPlayerMP player, ClientTask task,
        RecipeDefinition recipe) {
        String map = recipe.getMachine()
            .getRecipeMap();
        GregTechMultiblocks.Multiblock best = null;
        for (GregTechMultiblocks.Multiblock multiblock : multiblocks) {
            if (!map.equals(multiblock.recipeMap) || capability(multiblock, map, task).refusal(recipe) != null)
                continue;
            if (best == null || best.active && !multiblock.active
                || best.active == multiblock.active && distSq(player, at(multiblock)) < distSq(player, at(best)))
                best = multiblock;
        }
        return best;
    }

    /** Why each multiblock of the recipe's map cannot run it, as "the X at 1,2,3 needs maintenance; the ...". */
    private String multiblockRefusals(ClientTask task, RecipeDefinition recipe) {
        String map = recipe.getMachine()
            .getRecipeMap();
        StringBuilder refusals = new StringBuilder();
        for (GregTechMultiblocks.Multiblock multiblock : multiblocks) {
            if (!multiblock.recipeMaps.contains(map)) continue;
            String refusal = capability(multiblock, map, task).refusal(recipe);
            if (refusal != null) refusals.append(refusals.length() == 0 ? "the " : "; the ")
                .append(multiblockName(multiblock))
                .append(' ')
                .append(refusal);
        }
        return refusals.toString();
    }

    /**
     * Runs one GregTech step in a multiblock, as a player would: checks the controller's GUI for maintenance and its
     * formed state, opens every input bus and hatch to make sure no one else is using them, then in rounds pours the
     * fluids into input hatches and loads the items and circuit into one input bus, runs the controller, and takes the
     * outputs from its output buses or draws them from its output hatches. Loading hatches and a bus takes many ticks,
     * and a partial load can match another recipe, so the bot switches the controller off meanwhile.
     */
    private boolean runMultiblockStep(Minecraft mc, EntityClientPlayerMP player, ClientTask task, CraftPlan.Step step) {
        RecipeDefinition recipe = step.getRecipe();
        MachineRecipe machine = recipe.getMachine();
        MultiblockRun run = task.multiblock;
        if (run == null) {
            if (player.openContainer != player.inventoryContainer) closeMachine(mc, player);
            GregTechMultiblocks.Multiblock chosen = chooseMultiblock(player, task, recipe);
            if (chosen == null) return noMultiblock(mc, player, task, recipe);
            TileEntity tile = mc.theWorld.getTileEntity(chosen.x, chosen.y, chosen.z);
            if (tile == null) {
                // Remembered from farther away: walk there so its chunk loads.
                PlayerNavigator.Step approach = approachBlock(mc, player, chosen.x, chosen.y, chosen.z);
                if (approach == PlayerNavigator.Step.MOVING) return true;
            }
            // The scan's structure check may be old; the buses and hatches to use come from a fresh one.
            GregTechMultiblocks.Multiblock current = GregTechMultiblocks.read(tile);
            String refusal = current == null ? "is out of reach"
                : capability(current, machine.getRecipeMap(), task).refusal(recipe);
            if (refusal != null) {
                task.multiblockProblems.put(at(chosen), refusal);
                return true;
            }
            task.multiblock = new MultiblockRun(current);
            task.collectAttempts = 0;
            task.rejectionsBefore = containerSync.getRejections();
            updateAction(task, "processing", "Checking the " + task.multiblock.name);
            return true;
        }
        if (!containerSync.isSettled()) return awaitServer(player, task);
        if (run.ending == null && containerSync.getRejections() > task.rejectionsBefore) return endMultiblock(
            mc,
            player,
            task,
            MultiblockEnding.FAILED,
            "The server rejected a transfer into the " + run.name);
        switch (run.stage) {
            case CHECK:
                return checkController(mc, player, task, run, recipe);
            case SURVEY:
                return surveyMultiblock(mc, player, task, run, step);
            case POWER_OFF:
            case POWER_ON:
                return switchController(mc, player, task, run, recipe);
            case FILL:
                return fillHatch(mc, player, task, run);
            case LOAD:
                return loadBus(mc, player, task, run, machine);
            case RUN:
                return watchMultiblock(mc, player, task, run, machine);
            case COLLECT:
                return collectMultiblock(mc, player, task, run, step);
            default:
                return takeBackFromBus(mc, player, task, run, recipe);
        }
    }

    private boolean noMultiblock(Minecraft mc, EntityClientPlayerMP player, ClientTask task, RecipeDefinition recipe) {
        String map = recipe.getMachine()
            .getRecipeMap();
        String refusals = multiblockRefusals(task, recipe);
        if (task.refusedMachines > 0) {
            // Multiblocks that took the inputs but would not run them point at the recipe: try another route.
            task.multiblockProblems.clear();
            task.refusedMachines = 0;
            return rejectRecipeAndReplan(
                mc,
                player,
                task,
                recipe,
                "No " + map + " multiblock would run " + recipe.getOutput() + ": " + refusals);
        }
        if (refusals.isEmpty())
            return failCraft(player, task, "No reachable " + map + " multiblock can run " + recipe.getOutput());
        return replanCraft(
            mc,
            player,
            task,
            "No " + map + " multiblock can run " + recipe.getOutput() + ": " + refusals + "; planning another route");
    }

    /**
     * Walks to the controller, a bus, or a hatch of the multiblock and opens its GUI, closing any other first. Returns
     * null once it is open and synced, else whether the craft goes on.
     */
    private Boolean openPart(Minecraft mc, EntityClientPlayerMP player, ClientTask task, MultiblockRun run,
        BlockPos at) {
        if (!at.equals(run.opened)) {
            if (player.openContainer != player.inventoryContainer) closeMachine(mc, player);
            run.opened = at;
            task.phaseWaitTicks = 0;
            task.machineOpenTicks = 0;
        }
        if (player.openContainer != player.inventoryContainer)
            return task.machineOpenTicks++ < MULTIBLOCK_SYNC_TICKS ? Boolean.TRUE : null;
        PlayerNavigator.Step approach = approachBlock(mc, player, at.x, at.y, at.z);
        if (approach == PlayerNavigator.Step.MOVING) return Boolean.TRUE;
        if (approach == PlayerNavigator.Step.FAILED || task.phaseWaitTicks > MAX_OPEN_WAIT_TICKS) {
            boolean unreachable = approach == PlayerNavigator.Step.FAILED;
            run.opened = null;
            // Before anything is loaded, another multiblock may do.
            if (run.stage == MultiblockStage.CHECK || run.stage == MultiblockStage.SURVEY) return Boolean.valueOf(
                endMultiblock(
                    mc,
                    player,
                    task,
                    MultiblockEnding.UNUSABLE,
                    "has a block at " + at + (unreachable ? " the bot cannot reach" : " that did not open")));
            return Boolean.valueOf(
                endMultiblock(
                    mc,
                    player,
                    task,
                    MultiblockEnding.FAILED,
                    (unreachable ? "Cannot reach" : "Could not open") + " the block at " + at + " of the " + run.name));
        }
        if (task.phaseWaitTicks++ % 40 == 0) {
            holdHarmlessItem(player);
            useOrPlace(mc, player, at.x, at.y, at.z, openSide(mc, at));
        }
        return Boolean.TRUE;
    }

    private boolean checkController(Minecraft mc, EntityClientPlayerMP player, ClientTask task, MultiblockRun run,
        RecipeDefinition recipe) {
        Boolean opening = openPart(mc, player, task, run, run.controller);
        if (opening != null) return opening.booleanValue();
        TileEntity tile = mc.theWorld.getTileEntity(run.controller.x, run.controller.y, run.controller.z);
        String problem = GregTechMultiblocks.guiProblem(tile);
        if (problem == null && GregTechMachines.isActive(tile)) problem = "is busy";
        if (problem == null && !GregTechMultiblocks.isAllowedToWork(tile)) problem = "is switched off";
        if (problem != null) return endMultiblock(mc, player, task, MultiblockEnding.UNUSABLE, problem);
        run.visits.clear();
        run.visits.addAll(run.inputBuses);
        run.visits.addAll(run.inputHatches);
        run.visits.addAll(recipe.getOutputContainer() == null ? run.outputBuses : run.outputHatches);
        run.stage = MultiblockStage.SURVEY;
        return true;
    }

    /**
     * Opens each bus and hatch the step uses. Input buses and hatches must be empty, apart from fluid the bot itself
     * left: what someone else put in is theirs and could start another recipe. Output buses may hold other items,
     * which the bot leaves alone, but not the recipe's output, which it could not tell from its own.
     */
    private boolean surveyMultiblock(Minecraft mc, EntityClientPlayerMP player, ClientTask task, MultiblockRun run,
        CraftPlan.Step step) {
        RecipeDefinition recipe = step.getRecipe();
        BlockPos at = run.visits.peek();
        if (at == null) return assignMultiblock(mc, player, task, run, step);
        Boolean opening = openPart(mc, player, task, run, at);
        if (opening != null) return opening.booleanValue();
        Map<Integer, Slot> slots = machineSlots(player);
        String problem = null;
        if (run.inputBuses.contains(at)) {
            if (firstStack(slots, 0, run.sizes.get(at)) != null)
                problem = "has items in its input bus at " + at + ", so someone else is using it";
            ItemStack circuit = GregTechMultiblocks.busCircuit(mc.theWorld.getTileEntity(at.x, at.y, at.z));
            if (circuit != null) run.busCircuits.put(at, Integer.valueOf(circuit.getItemDamage()));
        } else if (run.outputBuses.contains(at)) {
            Set<Integer> occupied = new HashSet<Integer>();
            for (Map.Entry<Integer, Slot> entry : slots.entrySet()) {
                ItemStack stack = entry.getValue()
                    .getStack();
                if (stack == null) continue;
                if (recipe.getOutput()
                    .matches(craftingKey(stack)))
                    problem = "has " + recipe.getOutput() + " in its output bus at " + at + " already";
                occupied.add(entry.getKey());
            }
            run.occupiedOutputs.put(at, occupied);
        } else {
            GregTechMachines.FluidSlot tank = GregTechMachines.tank(player.openContainer);
            FluidStack content = tank == null ? null : tank.getContent();
            String fluid = content == null ? null
                : content.getFluid()
                    .getName();
            if (tank == null) problem = "shows no tank in its hatch at " + at;
            else if (run.inputHatches.contains(at)) {
                FluidStack left = hatchLeftovers.get(at);
                if (fluid == null) hatchLeftovers.remove(at);
                else if (left == null || !fluid.equals(
                    left.getFluid()
                        .getName())
                    || content.amount > left.amount)
                    problem = "has " + fluid + " in its input hatch at " + at + ", so someone else is using it";
                else if (!takesFluid(recipe.getMachine(), fluid)) problem = "has " + fluid
                    + " the bot left in its input hatch at "
                    + at
                    + ", which could select another recipe";
                else {
                    hatchLeftovers.put(at, content.copy());
                    run.leftovers.put(at, fluid);
                }
            } else {
                // Only an empty hatch is drawn from: fluid already there is not the bot's.
                String wanted = recipe.getOutputContainer()
                    .getFluid();
                TileEntity hatch = mc.theWorld.getTileEntity(at.x, at.y, at.z);
                if (wanted.equals(fluid)) problem = "has " + wanted + " in its output hatch at " + at + " already";
                else if (fluid == null && GregTechMultiblocks.outputHatchTakes(hatch, wanted)) run.drawHatches.add(at);
            }
        }
        if (problem != null) return endMultiblock(mc, player, task, MultiblockEnding.UNUSABLE, problem);
        run.visits.poll();
        return true;
    }

    private static boolean takesFluid(MachineRecipe machine, String fluid) {
        for (MachineRecipe.Fluid input : machine.getFluidInputs()) if (input.getName()
            .equals(fluid)) return true;
        return false;
    }

    /** Picks the input bus and a hatch for each fluid, once the survey found which are free. */
    private boolean assignMultiblock(Minecraft mc, EntityClientPlayerMP player, ClientTask task, MultiblockRun run,
        CraftPlan.Step step) {
        RecipeDefinition recipe = step.getRecipe();
        MachineRecipe machine = recipe.getMachine();
        int items = recipe.getCombinedIngredients()
            .size();
        if (items > 0 || machine.getCircuit() != MachineRecipe.NO_CIRCUIT) {
            for (BlockPos bus : run.inputBuses)
                if (run.sizes.get(bus) >= items && (run.bus == null || run.sizes.get(bus) > run.sizes.get(run.bus)))
                    run.bus = bus;
            if (run.bus == null) return endMultiblock(
                mc,
                player,
                task,
                MultiblockEnding.UNUSABLE,
                "has no input bus with " + items + " slots");
        }
        // The controller searches with every bus's circuit, and another one could select a different recipe for these
        // inputs; the bot does not change a bus it does not load.
        for (Map.Entry<BlockPos, Integer> circuit : run.busCircuits.entrySet()) if (!circuit.getKey()
            .equals(run.bus)
            && circuit.getValue()
                .intValue() != machine.getCircuit())
            return endMultiblock(
                mc,
                player,
                task,
                MultiblockEnding.UNUSABLE,
                "has a programmed circuit in its input bus at " + circuit.getKey()
                    + ", which could select another recipe");
        for (MachineRecipe.Fluid fluid : machine.getFluidInputs()) {
            BlockPos hatch = null;
            // The bot's own leftover of the fluid first, so it is used up.
            for (BlockPos at : run.inputHatches) if (hatch == null && !run.fluidHatches.contains(at)
                && fluid.getName()
                    .equals(run.leftovers.get(at)))
                hatch = at;
            for (BlockPos at : run.inputHatches)
                if (hatch == null && !run.fluidHatches.contains(at) && !run.leftovers.containsKey(at)) hatch = at;
            if (hatch == null) return endMultiblock(
                mc,
                player,
                task,
                MultiblockEnding.UNUSABLE,
                "has no free input hatch for " + fluid.getName());
            if (fluid.getAmount() > run.sizes.get(hatch)) return endMultiblock(
                mc,
                player,
                task,
                MultiblockEnding.UNUSABLE,
                "has an input hatch of " + run.sizes
                    .get(hatch) + " mB; the recipe needs " + fluid.getAmount() + " mB of " + fluid.getName());
            run.fluids.add(fluid);
            run.fluidHatches.add(hatch);
        }
        if (recipe.getOutputContainer() != null && run.drawHatches.isEmpty()) return endMultiblock(
            mc,
            player,
            task,
            MultiblockEnding.UNUSABLE,
            "has no empty output hatch that takes " + recipe.getOutputContainer()
                .getFluid());
        task.outputCountBefore = heldCount(player, recipe.getOutput());
        task.rejectionsBefore = containerSync.getRejections();
        updateAction(
            task,
            "processing",
            "Running " + step.getCrafts() + " x " + recipe.getOutput() + " in the " + run.name);
        return startRound(mc, player, task, run, step);
    }

    /**
     * Sizes the next round to what one stack per ingredient and the hatches hold, and plans its loading. Containers
     * pour whole, so a hatch may take up to a bucket more than the round uses.
     */
    private boolean startRound(Minecraft mc, EntityClientPlayerMP player, ClientTask task, MultiblockRun run,
        CraftPlan.Step step) {
        RecipeDefinition recipe = step.getRecipe();
        int crafts = step.getCrafts() - run.craftsDone;
        List<IngredientRequirement> ingredients = recipe.getCombinedIngredients();
        for (IngredientRequirement ingredient : ingredients) {
            if (!ingredient.isConsumed()) continue;
            int stack = maxStackSize(player, ingredient);
            if (ingredient.getCount() > stack) return endMultiblock(
                mc,
                player,
                task,
                MultiblockEnding.FAILED,
                recipe.getId() + " needs more than a stack of "
                    + ingredient.getAlternatives()
                        .get(0)
                    + " per craft");
            crafts = Math.min(crafts, stack / ingredient.getCount());
        }
        for (int i = 0; i < run.fluids.size(); i++) {
            int room = run.sizes.get(run.fluidHatches.get(i)) - FluidContainerRegistry.BUCKET_VOLUME;
            crafts = Math.min(
                crafts,
                Math.max(
                    1,
                    room / run.fluids.get(i)
                        .getAmount()));
        }
        run.roundCrafts = crafts;
        task.machineInputs = new LinkedHashMap<IngredientRequirement, Integer>();
        // Items that are not used up, such as molds, stay in the bus from the first round on.
        for (IngredientRequirement ingredient : ingredients) task.machineInputs.put(
            ingredient,
            Integer.valueOf(
                ingredient.isConsumed() ? ingredient.getCount() * crafts
                    : run.craftsDone == 0 ? ingredient.getCount() : 0));
        // A running controller searches whenever its inputs change, and a partial load can match another recipe: it
        // stays on only for a load that goes in at once, one ingredient from one inventory stack.
        run.powerCycle = !run.fluids.isEmpty() || !loadsAtOnce(player, task.machineInputs);
        run.fillIndex = 0;
        run.waitTicks = 0;
        task.pourPending = false;
        task.pourFailures = 0;
        task.fluidWaitTicks = 0;
        run.stage = run.powerCycle ? MultiblockStage.POWER_OFF
            : run.bus != null ? MultiblockStage.LOAD : MultiblockStage.RUN;
        startWatching(run);
        return true;
    }

    /** Whether the load is one ingredient that a single inventory stack holds enough of. */
    private boolean loadsAtOnce(EntityClientPlayerMP player, Map<IngredientRequirement, Integer> load) {
        IngredientRequirement only = null;
        for (Map.Entry<IngredientRequirement, Integer> entry : load.entrySet()) {
            if (entry.getValue()
                .intValue() <= 0) continue;
            if (only != null) return false;
            only = entry.getKey();
        }
        if (only == null) return true;
        for (ItemStack stack : player.inventory.mainInventory)
            if (stack != null && matchesAny(only.getAlternatives(), craftingKey(stack))
                && stack.stackSize >= load.get(only)
                    .intValue())
                return true;
        return false;
    }

    /** The most of the ingredient one stack holds, as the inventory's own stack of it tells. */
    private int maxStackSize(EntityClientPlayerMP player, IngredientRequirement ingredient) {
        for (ItemStack stack : player.inventory.mainInventory)
            if (stack != null && matchesAny(ingredient.getAlternatives(), craftingKey(stack)))
                return stack.getMaxStackSize();
        return 64;
    }

    /**
     * Switches the controller off before loading or on after it, with its GUI's power button. The button acts on the
     * client at once, as a guess, so whether the server followed is read from a freshly opened GUI, which the server
     * fills with the real state. A cleanup that switches it back on then ends the multiblock's part in the step.
     */
    private boolean switchController(Minecraft mc, EntityClientPlayerMP player, ClientTask task, MultiblockRun run,
        RecipeDefinition recipe) {
        boolean on = run.stage == MultiblockStage.POWER_ON;
        if (!on || run.poweredOff) {
            SettingSwitch.Next next = run.powerSwitch.next();
            if (next == SettingSwitch.Next.WAIT) return true;
            if (next == SettingSwitch.Next.REOPEN) run.opened = null;
            Boolean opening = openPart(mc, player, task, run, run.controller);
            if (opening != null) return opening.booleanValue();
            TileEntity tile = mc.theWorld.getTileEntity(run.controller.x, run.controller.y, run.controller.z);
            SettingSwitch.Result read = run.powerSwitch.read(GregTechMultiblocks.isAllowedToWork(tile) == on);
            if (read == SettingSwitch.Result.FAILED) return endMultiblock(
                mc,
                player,
                task,
                MultiblockEnding.FAILED,
                "The " + run.name + " did not switch " + (on ? "back on" : "off"));
            if (read == SettingSwitch.Result.CLICK) {
                if (!GregTechMultiblocks.clickPowerSwitch(player.openContainer, tile)) return endMultiblock(
                    mc,
                    player,
                    task,
                    MultiblockEnding.FAILED,
                    "The " + run.name + " shows no power button the bot can find");
                // Counted as off from the click on, so every way out tries to switch it back on.
                if (!on) run.poweredOff = true;
                run.powerSwitch.clicked();
                return true;
            }
            run.waitTicks = 0;
            run.poweredOff = !on;
        }
        if (!on) {
            run.stage = MultiblockStage.FILL;
            return true;
        }
        if (run.ending != null) return finishMultiblock(mc, player, task, recipe);
        run.stage = MultiblockStage.RUN;
        startWatching(run);
        return true;
    }

    /** Pours one fluid of the round into its input hatch, from the containers of it in the inventory. */
    private boolean fillHatch(Minecraft mc, EntityClientPlayerMP player, ClientTask task, MultiblockRun run) {
        if (run.fillIndex >= run.fluids.size()) {
            run.stage = run.bus != null ? MultiblockStage.LOAD : MultiblockStage.POWER_ON;
            return true;
        }
        MachineRecipe.Fluid fluid = run.fluids.get(run.fillIndex);
        BlockPos hatch = run.fluidHatches.get(run.fillIndex);
        Boolean opening = openPart(mc, player, task, run, hatch);
        if (opening != null) return opening.booleanValue();
        GregTechMachines.FluidSlot tank = GregTechMachines.tank(player.openContainer);
        if (tank == null) return endMultiblock(
            mc,
            player,
            task,
            MultiblockEnding.FAILED,
            "The input hatch at " + hatch + " of the " + run.name + " shows no tank");
        final String name = fluid.getName();
        int needed = fluid.getAmount() * run.roundCrafts;
        FluidStack content = tank.getContent();
        int have = content != null && name.equals(
            content.getFluid()
                .getName()) ? content.amount : 0;
        // Everything in the hatch is the bot's: it was empty or held only the bot's own leftover.
        if (have > 0) hatchLeftovers.put(hatch, content.copy());
        FluidContainers filled = new FluidContainers() {

            @Override
            public int millibuckets(ItemStack stack) {
                FluidStack contained = containedFluid(stack);
                return contained != null && name.equals(
                    contained.getFluid()
                        .getName()) ? contained.amount : 0;
            }
        };
        ItemStack held = player.inventory.getItemStack();
        int each = held == null ? 0 : filled.millibuckets(held);
        int wanted = have >= needed ? 0 : each == 0 ? 1 : (needed - have + each - 1) / each;
        Boolean pouring = moveFluid(
            mc,
            player,
            task,
            machineSlots(player),
            null,
            tank,
            filled,
            have,
            wanted,
            null,
            null);
        if (pouring != null) return pouring.booleanValue();
        // A hatch that stops taking the fluid, or containers poured elsewhere, leave less than planned.
        if (have < needed) return endMultiblock(
            mc,
            player,
            task,
            MultiblockEnding.REPLAN,
            "The input hatch at " + hatch
                + " holds "
                + have
                + " of the "
                + needed
                + " mB of "
                + name
                + " needed and no container of it is left");
        run.fillIndex++;
        task.pourPending = false;
        task.pourFailures = 0;
        return true;
    }

    /** Sets the bus's programmed circuit, then loads the round's items into it, each in its own slot, in one tick. */
    private boolean loadBus(Minecraft mc, EntityClientPlayerMP player, ClientTask task, MultiblockRun run,
        MachineRecipe machine) {
        Boolean opening = openPart(mc, player, task, run, run.bus);
        if (opening != null) return opening.booleanValue();
        TileEntity bus = mc.theWorld.getTileEntity(run.bus.x, run.bus.y, run.bus.z);
        if (!run.circuitSent) {
            // Someone's leftover circuit could select a different recipe for the same inputs.
            boolean set = machine.getCircuit() != MachineRecipe.NO_CIRCUIT
                ? GregTechMachines.setCircuit(bus, machine.getCircuit())
                : GregTechMultiblocks.busCircuit(bus) == null
                    || GregTechMachines.clearCircuit(player.openContainer, GregTechMultiblocks.circuitSlot(bus));
            if (!set) return endMultiblock(
                mc,
                player,
                task,
                MultiblockEnding.FAILED,
                "Could not set the programmed circuit of the input bus at " + run.bus);
            run.circuitSent = true;
            run.waitTicks = 0;
            return true;
        }
        ItemStack circuit = GregTechMultiblocks.busCircuit(bus);
        boolean configured = machine.getCircuit() == MachineRecipe.NO_CIRCUIT ? circuit == null
            : circuit != null && circuit.getItemDamage() == machine.getCircuit();
        if (!configured) {
            // Items loaded under a wrong circuit could start another recipe.
            if (run.waitTicks++ < MACHINE_CIRCUIT_WAIT_TICKS) return true;
            return endMultiblock(
                mc,
                player,
                task,
                MultiblockEnding.FAILED,
                "The input bus at " + run.bus + " did not show the programmed circuit the recipe needs");
        }
        Map<Integer, Slot> slots = machineSlots(player);
        boolean movedAny = false;
        for (Map.Entry<IngredientRequirement, Integer> entry : task.machineInputs.entrySet()) {
            int remaining = entry.getValue()
                .intValue();
            if (remaining <= 0) continue;
            List<StackKey> keys = entry.getKey()
                .getAlternatives();
            // The bus sorts its stacks, so an ingredient goes onto its own stack there, else into an empty slot.
            List<Slot> busSlots = new ArrayList<Slot>();
            for (int i = 0; i < run.sizes.get(run.bus); i++) busSlots.add(slots.get(Integer.valueOf(i)));
            Slot target = slotWithRoom(busSlots, keys);
            int moved = target == null ? 0 : loadSlot(mc, player, target, keys, remaining);
            if (moved < 0) return endMultiblock(
                mc,
                player,
                task,
                MultiblockEnding.FAILED,
                "Planned machine input is not in the inventory: " + keys.get(0));
            // A slot that took nothing holds something else or is full: the round was sized to fit.
            if (moved == 0) return endMultiblock(
                mc,
                player,
                task,
                MultiblockEnding.FAILED,
                "The input bus at " + run.bus + " has no room for " + keys.get(0));
            entry.setValue(Integer.valueOf(remaining - moved));
            run.busLoaded = true;
            movedAny = true;
        }
        if (movedAny) return true;
        run.stage = run.powerCycle ? MultiblockStage.POWER_ON : MultiblockStage.RUN;
        startWatching(run);
        return true;
    }

    private static void startWatching(MultiblockRun run) {
        run.waitTicks = 0;
        run.runTicks = 0;
        run.idleTicks = 0;
        run.started = false;
    }

    /**
     * Watches the controller's GUI until the round's recipes are done: the controller ran and has been idle for a
     * while, or never started. What it said of its last recipe search explains a recipe that did not run.
     */
    private boolean watchMultiblock(Minecraft mc, EntityClientPlayerMP player, ClientTask task, MultiblockRun run,
        MachineRecipe machine) {
        Boolean opening = openPart(mc, player, task, run, run.controller);
        if (opening != null) return opening.booleanValue();
        TileEntity tile = mc.theWorld.getTileEntity(run.controller.x, run.controller.y, run.controller.z);
        run.runTicks++;
        if (GregTechMachines.isActive(tile)) {
            run.started = true;
            run.idleTicks = 0;
        } else run.idleTicks++;
        // A recipe of a tick or two may run between two syncs, so one that seems never to start may still be done.
        if (run.started ? run.idleTicks > MULTIBLOCK_IDLE_TICKS : run.runTicks > MULTIBLOCK_START_TICKS) {
            run.problem = GregTechMultiblocks.guiProblem(tile);
            run.result = GregTechMultiblocks.recipeResult(tile);
            run.resultId = GregTechMultiblocks.recipeResultId(tile);
            run.visits.clear();
            run.visits.addAll(run.drawHatches.isEmpty() ? run.outputBuses : run.drawHatches);
            task.collectAttempts = 0;
            task.pourPending = false;
            task.pourFailures = 0;
            run.stage = MultiblockStage.COLLECT;
            return true;
        }
        if (run.runTicks
            > 2L * machine.getDurationTicks() * run.roundCrafts + MACHINE_STALL_TICKS + MULTIBLOCK_START_TICKS)
            return endMultiblock(
                mc,
                player,
                task,
                MultiblockEnding.FAILED,
                "The " + run.name + " has been running " + run.roundCrafts + " crafts for too long");
        return true;
    }

    /**
     * Takes the round's outputs: every new stack in the output buses, from slots that were empty when surveyed, or
     * the target fluid from output hatches that were empty, into empty containers.
     */
    private boolean collectMultiblock(Minecraft mc, EntityClientPlayerMP player, ClientTask task, MultiblockRun run,
        CraftPlan.Step step) {
        RecipeDefinition recipe = step.getRecipe();
        int expected = step.getCrafts() * recipe.getOutputCount();
        BlockPos at = run.visits.peek();
        if (at == null) return endRound(mc, player, task, run, step);
        Boolean opening = openPart(mc, player, task, run, at);
        if (opening != null) return opening.booleanValue();
        final FluidContainer into = recipe.getOutputContainer();
        if (into != null) {
            GregTechMachines.FluidSlot tank = GregTechMachines.tank(player.openContainer);
            if (tank == null) return endMultiblock(
                mc,
                player,
                task,
                MultiblockEnding.FAILED,
                "The output hatch at " + at + " of the " + run.name + " shows no tank");
            int filled = heldCount(player, recipe.getOutput()) - task.outputCountBefore;
            FluidStack stored = tank.getContent();
            int wanted = stored == null || !into.getFluid()
                .equals(
                    stored.getFluid()
                        .getName()) ? 0 : Math.min(expected - filled, stored.amount / into.getCapacity());
            Boolean drawing = moveFluid(mc, player, task, machineSlots(player), null, tank, new FluidContainers() {

                @Override
                public int millibuckets(ItemStack stack) {
                    return into.getEmpty()
                        .matches(craftingKey(stack)) ? into.getCapacity() : 0;
                }
            },
                filled,
                wanted,
                "The output hatch at " + at + " did not fill the held " + into.getEmpty(),
                "No empty " + into.getEmpty() + " is in the inventory to draw the " + into.getFluid() + " into");
            if (drawing != null) return drawing.booleanValue();
        } else {
            Set<Integer> occupied = run.occupiedOutputs.get(at);
            List<Slot> made = new ArrayList<Slot>();
            for (Map.Entry<Integer, Slot> entry : machineSlots(player).entrySet()) if (entry.getValue()
                .getStack() != null && (occupied == null || !occupied.contains(entry.getKey())))
                made.add(entry.getValue());
            Boolean taking = takeAll(mc, player, task, made, "the output from the output bus at " + at);
            if (taking != null) return taking.booleanValue();
        }
        task.collectAttempts = 0;
        run.visits.poll();
        return true;
    }

    /** Starts the next round when this one made all it should, else says why the multiblock stopped. */
    private boolean endRound(Minecraft mc, EntityClientPlayerMP player, ClientTask task, MultiblockRun run,
        CraftPlan.Step step) {
        RecipeDefinition recipe = step.getRecipe();
        int produced = heldCount(player, recipe.getOutput()) - task.outputCountBefore;
        if (produced >= (run.craftsDone + run.roundCrafts) * recipe.getOutputCount()) {
            run.craftsDone += run.roundCrafts;
            if (run.craftsDone >= step.getCrafts()) return endMultiblock(mc, player, task, MultiblockEnding.DONE, null);
            return startRound(mc, player, task, run, step);
        }
        String said = run.result == null || run.result.isEmpty() ? "" : " (it says: " + run.result + ")";
        // Only a controller that found no recipe for the inputs points at the recipe; one short of power or heat, or
        // with full outputs, is only this multiblock's problem.
        if (run.craftsDone == 0 && produced <= 0) return endMultiblock(
            mc,
            player,
            task,
            run.problem == null && "no_recipe".equals(run.resultId) ? MultiblockEnding.REFUSED
                : MultiblockEnding.UNUSABLE,
            run.problem != null ? run.problem : "did not run the recipe" + said);
        return endMultiblock(
            mc,
            player,
            task,
            MultiblockEnding.FAILED,
            "The " + run.name
                + " stopped after "
                + produced
                + " of "
                + step.getCrafts() * recipe.getOutputCount()
                + " "
                + recipe.getOutput()
                + said);
    }

    /**
     * Takes back what the bot loaded into the bus: the recipe's ingredients, which the bus did not hold before. What
     * else someone put in since stays.
     */
    private boolean takeBackFromBus(Minecraft mc, EntityClientPlayerMP player, ClientTask task, MultiblockRun run,
        RecipeDefinition recipe) {
        Boolean opening = openPart(mc, player, task, run, run.bus);
        if (opening != null) return opening.booleanValue();
        Map<Integer, Slot> slots = machineSlots(player);
        List<Slot> loaded = new ArrayList<Slot>();
        for (int i = 0; i < run.sizes.get(run.bus); i++) {
            Slot slot = slots.get(Integer.valueOf(i));
            if (slot != null && slot.getStack() != null && isIngredient(recipe, craftingKey(slot.getStack())))
                loaded.add(slot);
        }
        Boolean taking = takeAll(mc, player, task, loaded, "back the inputs from the input bus at " + run.bus);
        if (taking != null) return taking.booleanValue();
        run.busLoaded = false;
        run.stage = MultiblockStage.POWER_ON;
        return true;
    }

    /**
     * Shift-clicks the first of the slots into the inventory, one answered click at a time. Returns null once none is
     * left, else whether the craft goes on; clicks that leave as many items behind mean the inventory is full.
     */
    private Boolean takeAll(Minecraft mc, EntityClientPlayerMP player, ClientTask task, List<Slot> slots, String what) {
        if (slots.isEmpty()) return null;
        int left = 0;
        for (Slot slot : slots) left += slot.getStack().stackSize;
        if (left < task.collectedCount) task.collectAttempts = 0;
        task.collectedCount = left;
        if (++task.collectAttempts > 3) return Boolean.valueOf(
            endMultiblock(mc, player, task, MultiblockEnding.FAILED, "The inventory is full; cannot take " + what));
        containerSync.click(mc, player.openContainer.windowId, slots.get(0).slotNumber, 0, 1);
        return Boolean.TRUE;
    }

    private static boolean isIngredient(RecipeDefinition recipe, StackKey key) {
        for (IngredientRequirement ingredient : recipe.getCombinedIngredients())
            if (matchesAny(ingredient.getAlternatives(), key)) return true;
        return false;
    }

    /**
     * Plans again from the stock as it is when a machine ran all its crafts yet chance left the output short. Each
     * round plans only the remaining shortfall, and the rounds are bounded so bad luck cannot use up the stock.
     */
    private boolean replanShortfall(Minecraft mc, EntityClientPlayerMP player, ClientTask task,
        Map<Integer, Slot> slots, GregTechMachines.Layout layout, RecipeDefinition recipe, int produced, int expected) {
        String made = "The machine at " + task.machine
            + " made "
            + produced
            + " of "
            + expected
            + " "
            + recipe.getOutput()
            + (recipe.getOutputChance() < RecipeDefinition.CERTAIN
                ? ", which it makes only " + recipe.getOutputChance() / 100.0 + "% of the time"
                : " in a cleanroom that is not yet fully clean");
        if (++task.chanceRounds > MAX_CHANCE_ROUNDS) return failMachine(
            mc,
            player,
            task,
            slots,
            layout,
            made + "; stopped after " + MAX_CHANCE_ROUNDS + " more rounds so the stock is not used up; craft again");
        takeBackInputs(mc, player, task, slots, layout);
        rememberTank(task.machine, player.openContainer);
        task.machine = null;
        task.unusableMachines.clear();
        task.refusedMachines = 0;
        return restartPlanning(mc, player, task, made + "; planning more runs");
    }

    /**
     * Ends the multiblock's part in the step once the bot has taken back what it loaded into the bus and switched the
     * controller back on. A failure while doing so fails the craft at once, naming what was left behind.
     */
    private boolean endMultiblock(Minecraft mc, EntityClientPlayerMP player, ClientTask task, MultiblockEnding ending,
        String message) {
        MultiblockRun run = task.multiblock;
        if (run.ending == null) return beginEnding(task, run, ending, message);
        closeMachine(mc, player);
        return failCraft(player, task, message);
    }

    /** Starts the cleanup that every way out of a multiblock run goes through. */
    private static boolean beginEnding(ClientTask task, MultiblockRun run, MultiblockEnding ending, String message) {
        run.ending = ending;
        run.message = message;
        run.stage = run.busLoaded ? MultiblockStage.TAKE_BACK : MultiblockStage.POWER_ON;
        // The failure may have closed the GUI or used up the wait for the server: start both afresh.
        run.opened = null;
        run.powerSwitch.reset();
        run.waitTicks = 0;
        task.phaseWaitTicks = 0;
        task.collectAttempts = 0;
        return true;
    }

    /** What a multiblock run stopped part way left in the world, or null. */
    private static String leftBehind(MultiblockRun run) {
        if (run == null) return null;
        String bus = run.busLoaded ? "inputs were left in the input bus at " + run.bus + " of the " + run.name : null;
        String off = run.poweredOff ? "the " + run.name + " at " + run.controller + " may still be switched off" : null;
        return bus == null ? off : off == null ? bus : bus + "; " + off;
    }

    /** What only this task leaves: its multiblock's state or the items of its line the bot still carries, or null. */
    private static String ownLeftBehind(ClientTask task) {
        return task.tender != null ? task.tender.leftBehind() : leftBehind(task.multiblock);
    }

    /**
     * What a task stopped part way leaves: its multiblock's state or the items of its line the bot still carries, every
     * machine setting the bot changed and has not seen put back, and every build it has not finished. Null for nothing.
     */
    private String leftBehind(ClientTask task) {
        String own = ownLeftBehind(task);
        String changed = worldLeftBehind();
        return own == null ? changed : changed == null ? own : own + "; " + changed;
    }

    /** The settings not put back and the builds not finished, or null when there are none. */
    private String worldLeftBehind() {
        String settings = settingsLeftBehind();
        String builds = buildPlans.unfinished();
        return settings == null ? builds : builds == null ? settings : settings + "; " + builds;
    }

    /** The ledger as "the item auto-output of the machine at x,y,z may still be off", or null when it is empty. */
    private String settingsLeftBehind() {
        if (settingsLedger.isEmpty()) return null;
        StringBuilder text = new StringBuilder();
        for (Map.Entry<SettingKey, Boolean> changed : settingsLedger.entrySet())
            text.append(text.length() == 0 ? "the " : "; the ")
                .append(changed.getKey().setting.label)
                .append(" of the machine at ")
                .append(changed.getKey().at)
                .append(changed.getKey().dimension == 0 ? "" : " in dimension " + changed.getKey().dimension)
                .append(" may still be ")
                .append(onOff(!changed.getValue()));
        return text.toString();
    }

    private String withLeftBehind(String message) {
        String left = worldLeftBehind();
        return left == null ? message : message + "; " + left;
    }

    /** The settings the bot changed on the machine in this dimension, with the value each had, in ledger order. */
    private Map<GregTechMachines.Setting, Boolean> changedAt(Minecraft mc, BlockPos at) {
        Map<GregTechMachines.Setting, Boolean> changed = new LinkedHashMap<GregTechMachines.Setting, Boolean>();
        if (at == null || mc == null || mc.theWorld == null) return changed;
        for (Map.Entry<SettingKey, Boolean> entry : settingsLedger.entrySet())
            if (entry.getKey().dimension == mc.theWorld.provider.dimensionId && entry.getKey().at.equals(at))
                changed.put(entry.getKey().setting, entry.getValue());
        return changed;
    }

    /** Whether the craft changed settings of its machine that are not back yet. */
    private boolean hasChangedSettings(ClientTask task) {
        return task.configuredMachine != null && !changedAt(Minecraft.getMinecraft(), task.configuredMachine).isEmpty();
    }

    private static String onOff(boolean value) {
        return value ? "on" : "off";
    }

    /**
     * Walks to the machine, opens its GUI and sets the setting with a click on its button, as a player does. Only a
     * GregTech machine with that setting is clicked. Every value is read from a freshly opened GUI, so only the
     * server's word counts: a click enters the setting in the ledger, and a reading that shows its original value
     * again takes it out.
     */
    private SettingState runSettingJob(Minecraft mc, EntityClientPlayerMP player, SettingJob job) {
        BlockPos at = job.machine;
        SettingSwitch.Next next = job.change.next();
        if (next == SettingSwitch.Next.WAIT) return SettingState.WORKING;
        if (next == SettingSwitch.Next.REOPEN) {
            if (player.openContainer != player.inventoryContainer) closeMachine(mc, player);
            job.openTicks = 0;
            job.syncTicks = 0;
        }
        TileEntity tile = mc.theWorld.getTileEntity(at.x, at.y, at.z);
        if (player.openContainer == player.inventoryContainer) {
            PlayerNavigator.Step approach = approachBlock(mc, player, at.x, at.y, at.z);
            if (approach == PlayerNavigator.Step.MOVING) return SettingState.WORKING;
            if (approach == PlayerNavigator.Step.FAILED)
                return job.fail("Cannot reach the machine at " + at + ": " + navigator.getFailure());
            if (GregTechMachines.setting(tile, job.setting) == null)
                return job.fail("The block at " + at + " is not a GregTech machine with " + job.setting.label);
            if (job.openTicks % 40 == 0) {
                holdHarmlessItem(player);
                useOrPlace(mc, player, at.x, at.y, at.z, openSide(mc, at));
            }
            if (++job.openTicks > MAX_OPEN_WAIT_TICKS) return job.fail("Could not open the machine at " + at);
            return SettingState.WORKING;
        }
        if (job.syncTicks++ < MULTIBLOCK_SYNC_TICKS) return SettingState.WORKING;
        Boolean value = GregTechMachines.setting(tile, job.setting);
        if (value == null)
            return job.fail("The block at " + at + " is not a GregTech machine with " + job.setting.label);
        SettingKey key = new SettingKey(mc.theWorld.provider.dimensionId, at, job.setting);
        if (value.equals(settingsLedger.get(key))) settingsLedger.remove(key);
        SettingSwitch.Result read = job.change.read(value.booleanValue() == job.value);
        if (read == SettingSwitch.Result.DONE) return SettingState.DONE;
        if (read == SettingSwitch.Result.FAILED) {
            job.failure = "The machine at " + at + " did not switch its " + job.setting.label + " " + onOff(job.value);
            return SettingState.UNCHANGED;
        }
        // A player's request never changes a machine at work: switching a controller off would stop its recipe.
        if (job.leavesRunningMachines && GregTechMachines.isActive(tile)) return job.fail(
            "The machine at " + at
                + " is running, so the bot leaves its "
                + job.setting.label
                + " "
                + onOff(!job.value));
        if (!GregTechMachines.clickSetting(player.openContainer, tile, job.setting))
            return job.fail("The machine at " + at + " shows no " + job.setting.label + " button the bot can find");
        // Counted as changed from the click on, so every way out tries to put it back.
        if (!settingsLedger.containsKey(key)) settingsLedger.put(key, value);
        job.change.clicked();
        return SettingState.CLICKED;
    }

    /**
     * Runs a configure action, which changes a setting for good: the player asked for it, so the bot no longer owes
     * the machine its old value.
     */
    private boolean runConfigure(Minecraft mc, EntityClientPlayerMP player, ClientTask task) {
        if (task.settingJob == null) {
            task.settingJob = new SettingJob(new BlockPos(task.x, task.y, task.z), task.setting, task.settingValue);
            task.settingJob.leavesRunningMachines = true;
        }
        SettingJob job = task.settingJob;
        SettingState state = runSettingJob(mc, player, job);
        if (state == SettingState.WORKING || state == SettingState.CLICKED) return true;
        if (player.openContainer != player.inventoryContainer) closeMachine(mc, player);
        if (state != SettingState.DONE) return failTask(player, task, job.failure);
        settingsLedger.remove(new SettingKey(mc.theWorld.provider.dimensionId, job.machine, job.setting));
        TrackedAction action = trackedAction(task);
        if (action != null) action
            .complete("The " + job.setting.label + " of the machine at " + job.machine + " is " + onOff(job.value));
        return false;
    }

    /** Runs a buildLine action: takes the plan's materials out of storage as a craft does, then builds it. */
    private boolean runBuild(Minecraft mc, EntityClientPlayerMP player, ClientTask task) {
        if (task.craftPhase == CraftPhase.RETRIEVING) return retrieveCraftResources(mc, player, task);
        if (task.phaseWaitTicks > 0) {
            task.phaseWaitTicks--;
            return true;
        }
        if (task.build == null) {
            String refusal = buildPlans.refusal(task.itemQuery);
            if (refusal != null) return failTask(player, task, withLeftBehind(refusal));
            task.build = new BuildExecutor(
                buildPlans.get(task.itemQuery),
                buildPlans.placed(task.itemQuery),
                new BuildHost(player, task),
                containerSync);
        }
        BuildExecutor.Outcome outcome = task.build.tick(mc, player);
        if (outcome == BuildExecutor.Outcome.WORKING) return true;
        if (player.openContainer != player.inventoryContainer) closeMachine(mc, player);
        if (outcome == BuildExecutor.Outcome.FAILED)
            return failTask(player, task, withLeftBehind(task.build.getMessage()));
        String built = task.build.getMessage();
        try {
            builtLines.add(new BuiltLine(buildPlans.get(task.itemQuery)));
            built += "; tendLine " + task.itemQuery + " keeps it supplied";
        } catch (IOException ex) {
            built += "; tendLine " + task.itemQuery
                + " works only until the game closes, as the line could not be saved: "
                + ex.getMessage();
        }
        TrackedAction action = trackedAction(task);
        if (action != null) action.complete(built);
        return false;
    }

    /**
     * Runs a tendLine action: passes over a line the bot built, each one {@link LineTender}, with a wait in between. It
     * ends after the last pass, when the line is stopped by something the bot cannot put right, or when stopped.
     */
    private boolean runTend(Minecraft mc, EntityClientPlayerMP player, ClientTask task) {
        if (task.craftPhase == CraftPhase.RETRIEVING) return retrieveCraftResources(mc, player, task);
        if (task.craftPhase == CraftPhase.SCANNING_STORAGE) return scanStorageForCraft(mc, player, task);
        if (task.phaseWaitTicks > 0) {
            task.phaseWaitTicks--;
            return true;
        }
        if (System.currentTimeMillis() < task.nextPassMs) return true;
        if (task.tendHost == null) {
            BuiltLine line = builtLines.get(task.itemQuery);
            if (line == null) return failTend(
                player,
                task,
                "the bot has built no line " + task.itemQuery
                    + " here, or did not finish it; it only tends lines it built in full");
            Map<StackKey, Integer> owed = task.tender == null ? Collections.<StackKey, Integer>emptyMap()
                : task.tender.carrying();
            task.scanRounds = 0;
            task.scanStartedMs = 0L;
            task.storageReplans = 0;
            task.tendHost = new TendHost(player, task);
            task.tender = new LineTender(line, owed, task.tendHost, containerSync);
        }
        BuildExecutor.Outcome outcome = task.tender.tick(mc, player);
        if (outcome == BuildExecutor.Outcome.WORKING) return true;
        // A failed pour has reported itself.
        if (task.tendHost.failed) return false;
        if (player.openContainer != player.inventoryContainer) closeMachine(mc, player);
        String report = task.tender.getMessage();
        task.passes++;
        if (outcome == BuildExecutor.Outcome.FAILED || task.tender.isStopped()) return failTend(player, task, report);
        TrackedAction action = trackedAction(task);
        if (action == null) player.addChatComponentMessage(new ChatComponentText("[GTNH AI Bot] " + report));
        if (task.passes >= task.targetCount) {
            String left = leftBehind(task);
            if (action != null) action.complete(report + (left == null ? "" : "; " + left));
            return false;
        }
        task.tendHost = null;
        task.foodChecked = false;
        task.nextPassMs = System.currentTimeMillis() + task.passMinutes * 60000L;
        updateAction(
            task,
            "waiting",
            "Pass " + task.passes
                + " of "
                + task.targetCount
                + " done, the next one in "
                + task.passMinutes
                + " min. "
                + report);
        return true;
    }

    private boolean failTend(EntityClientPlayerMP player, ClientTask task, String message) {
        String left = leftBehind(task);
        return failTask(player, task, left == null ? message : message + "; " + left);
    }

    /** What builds and tended lines use of the controller: walking, storage and reports. */
    private class TaskHost implements WorkHost {

        protected final EntityClientPlayerMP player;
        protected final ClientTask task;

        private TaskHost(EntityClientPlayerMP player, ClientTask task) {
            this.player = player;
            this.task = task;
        }

        @Override
        public PlayerNavigator.Step walk(Goal goal, String key) {
            return navigator.tick(player.worldObj, player, goal, key);
        }

        @Override
        public String walkFailure() {
            return navigator.getFailure();
        }

        @Override
        public StackKey keyOf(ItemStack stack) {
            return craftingKey(stack);
        }

        @Override
        public int stored(StackKey key) {
            boolean hazardProof = Hazards.protectedFromCarrying(player);
            int count = 0;
            for (StorageMemory.Chest chest : usableChests(player))
                for (Map.Entry<StackKey, Integer> item : chest.items.entrySet())
                    if (key.matches(item.getKey()) && (hazardProof || !Hazards.harmsCarrier(item.getKey())))
                        count += item.getValue();
            return count;
        }

        @Override
        public void fetch(Map<StackKey, Integer> items) {
            task.requiredChestItems.clear();
            task.requiredChestItems.putAll(items);
            task.activeChest = null;
            task.craftPhase = CraftPhase.RETRIEVING;
        }

        @Override
        public void progress(String phase, String message) {
            updateAction(task, phase, message);
        }
    }

    /** What a build also uses: machine settings and what it leaves unfinished. */
    private final class BuildHost extends TaskHost implements BuildExecutor.Host {

        private BuildHost(EntityClientPlayerMP player, ClientTask task) {
            super(player, task);
        }

        @Override
        public String set(Pos machine, GregTechMachines.Setting setting, boolean value) {
            if (task.settingJob == null) {
                task.settingJob = new SettingJob(new BlockPos(machine.x, machine.y, machine.z), setting, value);
                task.settingJob.leavesRunningMachines = true;
            }
            Minecraft mc = Minecraft.getMinecraft();
            SettingJob job = task.settingJob;
            SettingState state = runSettingJob(mc, player, job);
            if (state == SettingState.WORKING || state == SettingState.CLICKED) return null;
            task.settingJob = null;
            if (player.openContainer != player.inventoryContainer) closeMachine(mc, player);
            if (state != SettingState.DONE) return job.failure;
            // The plan asks for this value, so the bot does not owe the machine its old one.
            settingsLedger.remove(new SettingKey(mc.theWorld.provider.dimensionId, job.machine, job.setting));
            return "";
        }

        @Override
        public void blockChanged(Pos at) {
            applySingleBlockUpdate(player.worldObj, at.x, at.y, at.z);
        }

        @Override
        public void unfinished(String planId, String what) {
            buildPlans.setUnfinished(planId, what);
        }
    }

    /** What tending a line also uses: the GUIs of its buffers, tanks and chest, and of the remembered chests. */
    private final class TendHost extends TaskHost implements LineTender.Host {

        private final Minecraft mc = Minecraft.getMinecraft();
        /** The block being opened or open. */
        private Pos opened;
        private int openTicks, syncTicks;
        private int filledBefore;
        /** Whether a move of fluid has failed the task. */
        private boolean failed;

        private TendHost(EntityClientPlayerMP player, ClientTask task) {
            super(player, task);
        }

        @Override
        public Opening open(Pos at, Set<Pos> avoid) {
            if (!at.equals(opened)) {
                close();
                opened = at;
                openTicks = 0;
                syncTicks = 0;
            }
            TileEntity tile = mc.theWorld.getTileEntity(at.x, at.y, at.z);
            if (player.openContainer != player.inventoryContainer) {
                if (syncTicks++ < MACHINE_SYNC_TICKS) return Opening.WORKING;
                if (isShown(tile)) return Opening.OPEN;
                closeMachine(mc, player);
                return Opening.WORKING;
            }
            syncTicks = 0;
            PlayerNavigator.Step approach = walk(Goal.interactOutside(at, avoid), "open " + at);
            if (approach == PlayerNavigator.Step.MOVING) return Opening.WORKING;
            int side = tile == null ? -1 : GregTechMachines.uncoveredSide(tile);
            if (approach == PlayerNavigator.Step.FAILED || side < 0 || openTicks > MAX_OPEN_WAIT_TICKS) {
                ChestKey chest = chestAt(at);
                if (tile == null && approach != PlayerNavigator.Step.FAILED) storage.forget(chest);
                else if (storage.get(chest) != null) storage.markUnreachable(chest, System.currentTimeMillis());
                opened = null;
                return Opening.FAILED;
            }
            if (openTicks++ % 40 == 0) {
                holdHarmlessItem(player);
                useOrPlace(mc, player, at.x, at.y, at.z, side);
            }
            return Opening.WORKING;
        }

        /** Whether the open GUI is of the block's kind. */
        private boolean isShown(TileEntity tile) {
            if (GregTechBlocks.isGregTech(tile)) return GregTechMachines.isStorageTank(tile)
                ? GregTechMachines.fluidSlots(player.openContainer)[0] != null
                : !machineSlots(player).isEmpty();
            // The client shows a plain chest through a stand-in inventory, so only its container can be told.
            return tile instanceof IInventory
                && (player.openContainer instanceof ContainerChest || isOpenInventory(player, (IInventory) tile));
        }

        @Override
        public boolean harms(StackKey item) {
            return Hazards.harmsCarrier(item) && !Hazards.protectedFromCarrying(player);
        }

        @Override
        public void close() {
            if (player.openContainer != player.inventoryContainer) closeMachine(mc, player);
            opened = null;
        }

        @Override
        public List<Slot> slots() {
            Map<Integer, Slot> machine = machineSlots(player);
            if (!machine.isEmpty()) return new ArrayList<Slot>(new TreeMap<Integer, Slot>(machine).values());
            List<Slot> slots = new ArrayList<Slot>();
            for (Object object : player.openContainer.inventorySlots)
                if (!GregTechMachines.isPlayerSlot((Slot) object, player.inventory)) slots.add((Slot) object);
            return slots;
        }

        @Override
        public boolean isDoubleChest() {
            // The client is only told how many slots there are, not that two chests make them up.
            return player.openContainer instanceof ContainerChest
                && ((ContainerChest) player.openContainer).getLowerChestInventory()
                    .getSizeInventory() > SINGLE_CHEST_SLOTS;
        }

        @Override
        public FluidStack tank() {
            GregTechMachines.FluidSlot tank = GregTechMachines.fluidSlots(player.openContainer)[0];
            return tank == null ? null : tank.getContent();
        }

        @Override
        public boolean clearCursor() {
            ItemStack held = player.inventory.getItemStack();
            Slot free = held == null ? null : cursorDestination(player, held);
            if (free == null) return false;
            containerSync.click(mc, player.openContainer.windowId, free.slotNumber, 0, 0);
            return true;
        }

        @Override
        public void take(Slot slot) {
            containerSync.click(mc, player.openContainer.windowId, slot.slotNumber, 0, 1);
        }

        @Override
        public int put(StackKey item, int count) {
            List<StackKey> keys = Collections.singletonList(item);
            Slot target = slotWithRoom(slots(), keys);
            return target == null ? 0 : Math.max(0, loadSlot(mc, player, target, keys, count));
        }

        @Override
        public void remember(Pos chest) {
            captureOpenStorage(mc, player, chestAt(chest), false);
        }

        @Override
        public Pos stash(StackKey item, Set<Pos> tried) {
            Set<ChestKey> skipped = new HashSet<ChestKey>();
            for (Pos at : tried) skipped.add(chestAt(at));
            ChestKey chest = stashChest(player, skipped, item);
            return chest == null ? null : new Pos(chest.x, chest.y, chest.z);
        }

        @Override
        public boolean search(StackKey item) {
            return startStorageScan(task, unknownNearbyChests(player), item);
        }

        @Override
        public Map<StackKey, Integer> containers(String fluid) {
            Map<StackKey, Integer> containers = new LinkedHashMap<StackKey, Integer>();
            for (ItemStack stack : player.inventory.mainInventory)
                if (stack != null) addContainer(containers, craftingKey(stack), fluid);
            for (StorageMemory.Chest chest : usableChests(player))
                for (StackKey key : chest.items.keySet()) addContainer(containers, key, fluid);
            return containers;
        }

        private void addContainer(Map<StackKey, Integer> containers, StackKey key, String fluid) {
            int litres = litres(key, fluid);
            if (litres > 0) containers.put(key, litres);
        }

        private int litres(StackKey key, String fluid) {
            FluidStack contained = containedFluid(key);
            return contained != null && fluid.equals(
                contained.getFluid()
                    .getName()) ? contained.amount : 0;
        }

        @Override
        public void startPour() {
            filledBefore = -1;
            task.pourPending = false;
            task.pourFailures = 0;
        }

        @Override
        public Boolean pour(final String fluid, int containers) {
            FluidContainers filled = new FluidContainers() {

                @Override
                public int millibuckets(ItemStack stack) {
                    return litres(craftingKey(stack), fluid);
                }
            };
            ItemStack held = player.inventory.getItemStack();
            int left = held != null && filled.millibuckets(held) > 0 ? held.stackSize : 0;
            for (ItemStack stack : player.inventory.mainInventory)
                if (stack != null && filled.millibuckets(stack) > 0) left += stack.stackSize;
            if (filledBefore < 0) filledBefore = left;
            GregTechMachines.FluidSlot tank = GregTechMachines.fluidSlots(player.openContainer)[0];
            if (tank == null) return null;
            // The generators draw from the tank meanwhile, so the emptied containers tell what went in, not its level.
            int poured = filledBefore - left;
            Boolean going = moveFluid(
                mc,
                player,
                task,
                null,
                null,
                tank,
                filled,
                poured,
                containers - poured,
                null,
                null);
            failed = Boolean.FALSE.equals(going);
            return going;
        }

        @Override
        public void forget(String lineId) {
            try {
                builtLines.forget(lineId);
            } catch (IOException ex) {
                // It is looked for once more after a restart, and forgotten again.
            }
        }

        private ChestKey chestAt(Pos at) {
            return new ChestKey(mc.theWorld.provider.dimensionId, at.x, at.y, at.z);
        }
    }

    /**
     * Puts back, one at a time, the settings the ledger holds for the task's configured machine. Returns null while it
     * works and once all are back, when the task's configured machine is cleared, else why one could not be.
     */
    private String restoreSettings(Minecraft mc, EntityClientPlayerMP player, ClientTask task) {
        Map<GregTechMachines.Setting, Boolean> changed = changedAt(mc, task.configuredMachine);
        if (changed.isEmpty()) {
            if (player.openContainer != player.inventoryContainer) closeMachine(mc, player);
            task.configuredMachine = null;
            task.restoreJob = null;
            return null;
        }
        Map.Entry<GregTechMachines.Setting, Boolean> next = changed.entrySet()
            .iterator()
            .next();
        SettingJob job = task.restoreJob;
        // The job in hand only counts when it restores exactly this setting, whatever ran before it.
        if (job == null || !job.machine.equals(task.configuredMachine)
            || job.setting != next.getKey()
            || job.value != next.getValue()) {
            job = new SettingJob(task.configuredMachine, next.getKey(), next.getValue());
            task.restoreJob = job;
            updateAction(
                task,
                "restoring",
                "Switching the " + job.setting.label
                    + " of the machine at "
                    + job.machine
                    + " back "
                    + onOff(job.value));
        }
        SettingState state = runSettingJob(mc, player, job);
        if (state == SettingState.WORKING || state == SettingState.CLICKED) return null;
        task.restoreJob = null;
        // Done means a fresh GUI showed the old value, which took it out of the ledger.
        return state == SettingState.DONE ? null : job.failure;
    }

    /** Runs the task that puts back what a stopped craft changed. */
    private boolean runRestore(Minecraft mc, EntityClientPlayerMP player, ClientTask task) {
        String failed = restoreSettings(mc, player, task);
        if (failed != null) return failTask(player, task, withLeftBehind(failed));
        if (task.configuredMachine != null) return true;
        TrackedAction action = trackedAction(task);
        if (action != null)
            action.complete("Put back the settings of the machine at " + task.x + "," + task.y + "," + task.z);
        return false;
    }

    /**
     * Whether the craft is done with the machine whose settings it changed: it chose another, left the step, or
     * failed. The settings then go back before anything else.
     */
    private static boolean leavingConfiguredMachine(ClientTask task) {
        return task.configuredMachine != null
            && (task.failureAfterRestore != null || task.craftPhase != CraftPhase.EXECUTING
                || !task.configuredMachine.equals(task.machine));
    }

    /**
     * Whether a step is part way, with the bot's items in a station or its multiblock or machine settings changed:
     * reaching the target ends the craft only after the step has taken back its items and switched things back.
     */
    private static boolean stepInProgress(ClientTask task) {
        return task.craftPhase == CraftPhase.EXECUTING
            && (task.multiblock != null || task.executionStage != CraftExecutionStage.PREPARE_STATION);
    }

    /** Puts the craft's changed settings back; a failure to do so ends the craft, naming what was left. */
    private boolean putBackSettings(Minecraft mc, EntityClientPlayerMP player, ClientTask task) {
        String failed = restoreSettings(mc, player, task);
        String why = task.failureAfterRestore;
        if (failed != null) {
            task.configuredMachine = null;
            task.failureAfterRestore = null;
            return failCraft(player, task, (why == null ? "" : why + "; then: ") + failed);
        }
        if (task.configuredMachine != null || why == null) return true;
        task.failureAfterRestore = null;
        return failCraft(player, task, why);
    }

    /**
     * The auto-output that would push the step's output out of the machine, where the bot cannot collect it, or null:
     * item auto-output for any recipe, fluid auto-output for a fluid the bot draws into containers.
     */
    private static GregTechMachines.Setting pushingSetting(TileEntity tile, RecipeDefinition recipe) {
        if (GregTechMachines.outputsAutomatically(tile)) return GregTechMachines.Setting.ITEM_AUTO_OUTPUT;
        return recipe.getOutputContainer() != null && GregTechMachines.outputsFluidsAutomatically(tile)
            ? GregTechMachines.Setting.FLUID_AUTO_OUTPUT
            : null;
    }

    /**
     * Whether the step runs on a machine of someone's line, whose auto-output the bot switched off: there it takes only
     * the recipe's output and its own ingredients, since anything else in the machine is the line's.
     */
    private static boolean lineRun(ClientTask task) {
        return task.machine != null && task.machine.equals(task.configuredMachine);
    }

    /**
     * Switches off an auto-output of the step's machine, then checks the machine again from a fresh GUI. A machine
     * that keeps its setting is left for another.
     */
    private boolean switchOffOutput(Minecraft mc, EntityClientPlayerMP player, ClientTask task) {
        SettingJob job = task.settingJob;
        SettingState state = runSettingJob(mc, player, job);
        if (state == SettingState.WORKING || state == SettingState.CLICKED) return true;
        task.settingJob = null;
        task.executionStage = CraftExecutionStage.PREPARE_STATION;
        task.machineOpenTicks = 0;
        if (state == SettingState.DONE) return true;
        task.autoOutputMachines++;
        task.unusableMachines.add(task.machine);
        task.machine = null;
        closeMachine(mc, player);
        updateAction(task, "processing", job.failure + "; trying another one");
        return true;
    }

    private boolean finishMultiblock(Minecraft mc, EntityClientPlayerMP player, ClientTask task,
        RecipeDefinition recipe) {
        MultiblockRun run = task.multiblock;
        closeMachine(mc, player);
        task.multiblock = null;
        refreshMultiblock(mc, run.controller);
        switch (run.ending) {
            case DONE:
                String left = byproductFluids(recipe, run.craftsDone);
                if (left != null) player.addChatComponentMessage(
                    new ChatComponentText("[GTNH AI Bot] Left " + left + " in the output hatches of the " + run.name));
                return completeStationStep(task);
            case UNUSABLE:
            case REFUSED:
                task.multiblockProblems.put(run.controller, run.message);
                if (run.ending == MultiblockEnding.REFUSED) task.refusedMachines++;
                updateAction(task, "processing", "The " + run.name + " " + run.message + "; trying another one");
                return true;
            case REPLAN:
                return replanCraft(mc, player, task, run.message);
            default:
                return failCraft(player, task, run.message);
        }
    }

    /** Reads again whether a multiblock the bot ran is on, as the plan after it must not see a scan made meanwhile. */
    private void refreshMultiblock(Minecraft mc, BlockPos at) {
        TileEntity tile = mc.theWorld.getTileEntity(at.x, at.y, at.z);
        List<GregTechMultiblocks.Multiblock> updated = new ArrayList<GregTechMultiblocks.Multiblock>(multiblocks);
        for (int i = 0; i < updated.size(); i++)
            if (at.equals(at(updated.get(i)))) updated.set(i, GregTechMultiblocks.refresh(updated.get(i), tile));
        multiblocks = Collections.unmodifiableList(updated);
    }

    /** The fluids the recipe made besides the one drawn into containers, as "1000 mB hydrogen", or null. */
    private static String byproductFluids(RecipeDefinition recipe, int crafts) {
        StringBuilder left = new StringBuilder();
        String drawn = recipe.getOutputContainer() == null ? null
            : recipe.getOutputContainer()
                .getFluid();
        for (MachineRecipe.Fluid fluid : recipe.getMachine()
            .getFluidOutputs()) {
            if (fluid.getName()
                .equals(drawn)) continue;
            left.append(left.length() == 0 ? "" : ", ")
                .append(fluid.getAmount() * crafts)
                .append(" mB ")
                .append(fluid.getName());
        }
        return left.length() == 0 ? null : left.toString();
    }

    /** Moves on from a machine or fluid-source step whose output is all made. */
    private boolean completeStationStep(ClientTask task) {
        task.machine = null;
        task.multiblock = null;
        task.multiblockProblems.clear();
        task.unusableMachines.clear();
        task.refusedMachines = 0;
        task.craftStepIndex++;
        task.craftRepeatIndex = 0;
        task.executionStage = CraftExecutionStage.PREPARE_STATION;
        task.phaseWaitTicks = 0;
        updateAction(
            task,
            "crafting",
            "Completed recipe step " + task.craftStepIndex
                + " of "
                + task.craftPlan.getSteps()
                    .size());
        return true;
    }

    /** Puts down what the cursor holds, so closing does not drop it, then closes the GUI. */
    private void closeMachine(Minecraft mc, EntityClientPlayerMP player) {
        ItemStack held = player.inventory.getItemStack();
        Slot free = held == null ? null : cursorDestination(player, held);
        if (free != null) containerSync.click(mc, player.openContainer.windowId, free.slotNumber, 0, 0);
        player.closeScreen();
    }

    /** The machine's programmed circuit, from the GUI slot when it shows one, else from the machine's inventory. */
    private static ItemStack circuitIn(TileEntity tile, Map<Integer, Slot> slots, GregTechMachines.Layout layout) {
        Slot slot = slots.get(Integer.valueOf(layout.circuitSlot));
        return slot == null ? GregTechMachines.stackInSlot(tile, layout.circuitSlot) : slot.getStack();
    }

    /** Takes back what is left in the machine's inputs, so a failed step strands nothing, then fails the craft. */
    private boolean failMachine(Minecraft mc, EntityClientPlayerMP player, ClientTask task, Map<Integer, Slot> slots,
        GregTechMachines.Layout layout, String message) {
        takeBackInputs(mc, player, task, slots, layout);
        player.closeScreen();
        return failCraft(player, task, message);
    }

    private void takeBackInputs(Minecraft mc, EntityClientPlayerMP player, ClientTask task, Map<Integer, Slot> slots,
        GregTechMachines.Layout layout) {
        // Closing the GUI with something held drops it on the ground.
        ItemStack held = player.inventory.getItemStack();
        Slot free = held == null ? null : cursorDestination(player, held);
        if (free != null) containerSync.click(mc, player.openContainer.windowId, free.slotNumber, 0, 0);
        if (layout == null) return;
        leaveFluids(task, player.openContainer);
        for (int i = 0; i < layout.inputCount; i++) {
            Slot slot = slots.get(Integer.valueOf(layout.firstInput + i));
            if (slot != null && slot.getStack() != null && ownInput(task, slot.getStack(), false))
                containerSync.click(mc, player.openContainer.windowId, slot.slotNumber, 0, 1);
        }
    }

    /**
     * Remembers the fluid the step leaves in the machine's tanks as the bot's: the tanks held nothing else when the
     * step began. A line's machine pushes it out once its auto-output is back on, so there nothing is remembered.
     */
    private void leaveFluids(ClientTask task, Container container) {
        if (task.machine == null) return;
        if (lineRun(task)) {
            machineFluidLeftovers.remove(task.machine);
            return;
        }
        GregTechMachines.FluidSlot[] tanks = GregTechMachines.fluidSlots(container);
        FluidStack[] left = new FluidStack[2];
        for (int i = 0; i < 2; i++) {
            FluidStack content = tanks[i] == null ? null : tanks[i].getContent();
            left[i] = content == null ? null : content.copy();
        }
        if (left[0] == null && left[1] == null) machineFluidLeftovers.remove(task.machine);
        else machineFluidLeftovers.put(task.machine, left);
    }

    /**
     * Whether a machine tank's content is what the bot left there: the same fluid, and no more of it. Less means some
     * was used since, which is then all the bot owns.
     */
    private boolean ownFluid(BlockPos machine, int tank, FluidStack content) {
        FluidStack[] left = machine == null ? null : machineFluidLeftovers.get(machine);
        FluidStack mine = left == null ? null : left[tank];
        if (content == null || mine == null || !mine.isFluidEqual(content) || content.amount > mine.amount) {
            if (mine != null) left[tank] = null;
            return content == null;
        }
        mine.amount = content.amount;
        return true;
    }

    /**
     * The first output slot holding something the run makes, as long as taking it leaves the run within the most it can
     * have made of that item. Anything else, or more, is not the bot's: a pipe or someone's line put it there.
     */
    private Slot ownOutput(EntityClientPlayerMP player, ClientTask task, Map<Integer, Slot> slots,
        GregTechMachines.Layout layout, RecipeDefinition recipe, int crafts) {
        Map<StackKey, Integer> made = recipe.getMachine()
            .getItemOutputs();
        for (int i = layout.firstOutput; i < layout.firstOutput + layout.outputCount; i++) {
            Slot slot = slots.get(Integer.valueOf(i));
            ItemStack stack = slot == null ? null : slot.getStack();
            if (stack == null) continue;
            StackKey key = craftingKey(stack);
            if (made.isEmpty()) {
                if (recipe.getOutput()
                    .matches(key)
                    && heldCount(player, recipe.getOutput()) - task.outputCountBefore + stack.stackSize
                        <= crafts * recipe.getOutputCount())
                    return slot;
                continue;
            }
            for (Map.Entry<StackKey, Integer> output : made.entrySet()) {
                if (!output.getKey()
                    .matches(key)) continue;
                Integer before = task.outputsBefore == null ? null : task.outputsBefore.get(output.getKey());
                int produced = heldCount(player, output.getKey()) - (before == null ? 0 : before.intValue());
                if (produced + stack.stackSize <= crafts * output.getValue()
                    .intValue()) return slot;
            }
        }
        return null;
    }

    /** The first input slot holding what the bot loaded, only what the recipe keeps when asked, or null. */
    private Slot ownInput(ClientTask task, Map<Integer, Slot> slots, GregTechMachines.Layout layout, boolean keptOnly) {
        for (int i = layout.firstInput; i < layout.firstInput + layout.inputCount; i++) {
            Slot slot = slots.get(Integer.valueOf(i));
            if (slot != null && slot.getStack() != null && ownInput(task, slot.getStack(), keptOnly)) return slot;
        }
        return null;
    }

    /**
     * Whether an input stack can be what the bot loaded: one of the run's ingredients, and no more of it than the bot
     * put in. More of the same item a pipe adds during the run cannot be told apart.
     */
    private boolean ownInput(ClientTask task, ItemStack stack, boolean keptOnly) {
        IngredientRequirement ingredient = ingredientOf(task.machineInputs, stack, keptOnly);
        Integer loaded = ingredient == null || task.machineLoaded == null ? null : task.machineLoaded.get(ingredient);
        return loaded != null && stack.stackSize <= loaded.intValue();
    }

    private IngredientRequirement ingredientOf(Map<IngredientRequirement, Integer> inputs, ItemStack stack,
        boolean keptOnly) {
        if (inputs == null) return null;
        for (IngredientRequirement ingredient : inputs.keySet())
            if ((!keptOnly || !ingredient.isConsumed()) && matchesAny(ingredient.getAlternatives(), craftingKey(stack)))
                return ingredient;
        return null;
    }

    /** The open GUI's machine slots by machine inventory index; empty when no GregTech machine GUI is open. */
    private static Map<Integer, Slot> machineSlots(EntityClientPlayerMP player) {
        Map<Integer, Slot> slots = new HashMap<Integer, Slot>();
        if (player.openContainer == null || player.openContainer == player.inventoryContainer) return slots;
        for (Object object : player.openContainer.inventorySlots) {
            Slot slot = (Slot) object;
            int index = GregTechMachines.machineIndex(slot);
            if (index >= 0 && !slots.containsKey(Integer.valueOf(index))) slots.put(Integer.valueOf(index), slot);
        }
        return slots;
    }

    private static Slot firstStack(Map<Integer, Slot> slots, int first, int count) {
        for (int i = first; i < first + count; i++) {
            Slot slot = slots.get(Integer.valueOf(i));
            if (slot != null && slot.getStack() != null) return slot;
        }
        return null;
    }

    /** Reads the open machine GUI's tanks and remembers them for choosing machines later. */
    private TankReading rememberTank(BlockPos machine, Container container) {
        return rememberTank(machine, GregTechMachines.fluidSlots(container));
    }

    private TankReading rememberTank(BlockPos machine, GregTechMachines.FluidSlot[] tanks) {
        GregTechMachines.FluidSlot input = tanks[0];
        GregTechMachines.FluidSlot output = tanks[1];
        FluidStack in = input == null ? null : input.getContent();
        FluidStack out = output == null ? null : output.getContent();
        TankReading reading = new TankReading(
            input != null,
            output != null,
            in,
            out,
            !ownFluid(machine, 0, in),
            !ownFluid(machine, 1, out));
        if (machine != null) machineTanks.put(machine, reading);
        return reading;
    }

    /** The fluid a missing item stands for: the fluid itself, or a container filled with it. */
    private String missingFluid(StackKey missing) {
        if (missing == null) return null;
        String fluid = Fluids.fluidOf(missing);
        if (fluid != null) return fluid;
        for (RecipeDefinition recipe : recipeIndex.getCatalog()
            .find(missing)) if (recipe.getStation() == RecipeStation.FLUID_SOURCE) return recipe.getStationId();
        return null;
    }

    /**
     * Storage tanks, and electric machines whose recipes take the fluid (none when it is null), whose tanks the bot has
     * not read, nearest first.
     */
    private List<BlockPos> unreadTanks(EntityClientPlayerMP player, String fluid) {
        Set<String> maps = fluid == null ? Collections.<String>emptySet() : recipeIndex.mapsUsingFluid(fluid);
        List<BlockPos> unread = new ArrayList<BlockPos>();
        for (BlockPos at : storageTanks) if (!machineTanks.containsKey(at)) unread.add(at);
        if (!maps.isEmpty()) for (GregTechMachines.Machine machine : machines) {
            BlockPos at = new BlockPos(machine.x, machine.y, machine.z);
            if (!machine.operable || !machine.electric || machineTanks.containsKey(at)) continue;
            for (String map : machine.recipeMaps) if (maps.contains(map)) {
                unread.add(at);
                break;
            }
        }
        final EntityClientPlayerMP from = player;
        Collections.sort(unread, new Comparator<BlockPos>() {

            @Override
            public int compare(BlockPos left, BlockPos right) {
                return Double.compare(distSq(from, left), distSq(from, right));
            }
        });
        return unread.size() > MAX_TANK_SURVEY ? new ArrayList<BlockPos>(unread.subList(0, MAX_TANK_SURVEY)) : unread;
    }

    /** Opens each queued machine just long enough for its GUI to show the tank, then plans again. */
    private boolean surveyTanks(Minecraft mc, EntityClientPlayerMP player, ClientTask task) {
        if (task.machine == null) {
            if (player.openContainer != player.inventoryContainer) player.closeScreen();
            task.machine = task.tankSurveyQueue.poll();
            task.phaseWaitTicks = 0;
            task.machineOpenTicks = 0;
            if (task.machine == null) {
                task.craftPhase = CraftPhase.PLANNING;
                updateAction(task, "planning", "Tank survey finished; rebuilding the dependency plan");
            }
            return true;
        }
        BlockPos at = task.machine;
        if (machineSlots(player).isEmpty()) {
            PlayerNavigator.Step approach = approachBlock(mc, player, at.x, at.y, at.z);
            if (approach == PlayerNavigator.Step.MOVING) return true;
            if (approach == PlayerNavigator.Step.FAILED || ++task.phaseWaitTicks > MAX_OPEN_WAIT_TICKS) {
                task.machine = null;
                return true;
            }
            if (task.phaseWaitTicks % 40 == 1) {
                holdHarmlessItem(player);
                useOrPlace(mc, player, at.x, at.y, at.z, openSide(mc, at));
            }
            return true;
        }
        if (task.machineOpenTicks++ < MACHINE_SYNC_TICKS) return true;
        rememberTank(at, player.openContainer);
        player.closeScreen();
        task.machine = null;
        return true;
    }

    /**
     * Pours the step's fluid in before any item goes in: a pour does not make the machine look for a recipe, so the
     * items loaded afterwards start the planned one. No more containers go in than the step needs; what the tank
     * already holds of the fluid counts.
     */
    private boolean fillMachineTank(Minecraft mc, EntityClientPlayerMP player, ClientTask task, CraftPlan.Step step,
        Map<Integer, Slot> slots, GregTechMachines.Layout layout) {
        MachineRecipe machine = step.getRecipe()
            .getMachine();
        GregTechMachines.FluidSlot[] tanks = GregTechMachines.fluidSlots(player.openContainer);
        GregTechMachines.FluidSlot tank = tanks[0];
        if (tank == null) return failMachine(mc, player, task, slots, layout, "The machine's fluid tank is not shown");
        final String fluid = machine.getFluidInput();
        int needed = machine.getFluidAmount() * step.getCrafts();
        TankReading reading = rememberTank(task.machine, tanks);
        int have = fluid.equals(reading.fluid) ? reading.amount : 0;
        FluidContainers filled = new FluidContainers() {

            @Override
            public int millibuckets(ItemStack stack) {
                FluidStack contained = containedFluid(stack);
                return contained != null && fluid.equals(
                    contained.getFluid()
                        .getName()) ? contained.amount : 0;
            }
        };
        ItemStack held = player.inventory.getItemStack();
        int each = held == null ? 0 : filled.millibuckets(held);
        int wanted = have >= needed ? 0 : each == 0 ? 1 : (needed - have + each - 1) / each;
        Boolean pouring = moveFluid(
            mc,
            player,
            task,
            slots,
            layout,
            tank,
            filled,
            have,
            wanted,
            "The machine at " + task.machine + " did not take the " + fluid + "; its tank may be full",
            null);
        if (pouring != null) return pouring.booleanValue();
        // Fluid poured into a machine that then would not run, or a container's remainder left in another machine's
        // tank, leaves less than planned: plan again from the tanks as they are now.
        if (have < needed) return replanCraft(
            mc,
            player,
            task,
            "The machine's tank holds " + have
                + " of the "
                + needed
                + " mB of "
                + fluid
                + " needed and no container of it is left");
        task.executionStage = CraftExecutionStage.CONFIGURE_MACHINE;
        task.phaseWaitTicks = 0;
        task.pourFailures = 0;
        return true;
    }

    /** Which inventory items a fluid move uses, and how much fluid each one moves. */
    private interface FluidContainers {

        /** Millibuckets one of the stack's items moves, or 0 when it is not one of the containers. */
        int millibuckets(ItemStack stack);
    }

    private static final FluidContainers NO_CONTAINERS = new FluidContainers() {

        @Override
        public int millibuckets(ItemStack stack) {
            return 0;
        }
    };

    /**
     * One move of fluid between the open machine's tank and containers in the inventory, a few ticks apart so the GUI
     * shows each result: picks up a stack of the containers, clicks the tank with it (the whole stack when all of it is
     * wanted, else one container), and puts down what is held once no more moves are wanted. The tank fills or empties
     * only whole containers; a container that does not replace the held stack goes into the inventory, where picking up
     * the whole stack made room.
     *
     * @param level   a measure that rises with every move, to tell a move that did nothing
     * @param wanted  how many more containers to move
     * @param stuck   the failure when moves keep doing nothing, or null to return null then (with something possibly
     *                held: close with {@link #closeMachine})
     * @param missing the failure when no container is at hand, or null to return null then
     * @return null once nothing is wanted (or, without a missing message, nothing can be moved) and nothing is held,
     *         else whether the craft goes on
     */
    private Boolean moveFluid(Minecraft mc, EntityClientPlayerMP player, ClientTask task, Map<Integer, Slot> slots,
        GregTechMachines.Layout layout, GregTechMachines.FluidSlot tank, FluidContainers containers, int level,
        int wanted, String stuck, String missing) {
        if (task.pourPending) {
            if (level <= task.levelBefore && task.fluidWaitTicks-- > 0) return Boolean.TRUE;
            task.pourPending = false;
            if (level > task.levelBefore) task.pourFailures = 0;
            else if (++task.pourFailures > MAX_POUR_FAILURES)
                return stuck == null ? null : Boolean.valueOf(failMachine(mc, player, task, slots, layout, stuck));
        }
        if (!containerSync.isSettled()) return Boolean.valueOf(awaitServer(player, task));
        int window = player.openContainer.windowId;
        ItemStack held = player.inventory.getItemStack();
        if (wanted <= 0 || held != null && containers.millibuckets(held) == 0) {
            if (held == null) return null;
            Slot free = cursorDestination(player, held);
            if (free == null) return Boolean.valueOf(
                failMachine(
                    mc,
                    player,
                    task,
                    slots,
                    layout,
                    "The inventory is full; cannot put down the held " + craftingKey(held).canonical()));
            containerSync.click(mc, window, free.slotNumber, 0, 0);
            return Boolean.TRUE;
        }
        if (held == null) {
            Slot source = null;
            for (Object object : player.openContainer.inventorySlots) {
                Slot slot = (Slot) object;
                if (GregTechMachines.isPlayerSlot(slot, player.inventory) && slot.getStack() != null
                    && containers.millibuckets(slot.getStack()) > 0) {
                    source = slot;
                    break;
                }
            }
            if (source == null)
                return missing == null ? null : Boolean.valueOf(failMachine(mc, player, task, slots, layout, missing));
            containerSync.click(mc, window, source.slotNumber, 0, 0);
            return Boolean.TRUE;
        }
        task.levelBefore = level;
        task.pourPending = true;
        task.fluidWaitTicks = FLUID_WAIT_TICKS;
        if (!tank.click(held.stackSize <= wanted ? 0 : 1))
            return Boolean.valueOf(failMachine(mc, player, task, slots, layout, "Could not click the machine's tank"));
        return Boolean.TRUE;
    }

    /** The fluid a container holds: a registered one (cell, bucket), or one holding any amount (universal cell). */
    private static FluidStack containedFluid(ItemStack stack) {
        if (stack == null) return null;
        FluidStack fluid = FluidContainerRegistry.getFluidForFilledItem(stack);
        if (fluid == null && stack.getItem() instanceof IFluidContainerItem)
            fluid = ((IFluidContainerItem) stack.getItem()).getFluid(stack);
        return fluid == null || fluid.getFluid() == null || fluid.amount < 1 ? null : fluid;
    }

    /**
     * The fluid one of the items holds, or null; items with data of their own are not told apart, so they give null.
     */
    private static FluidStack containedFluid(StackKey key) {
        Object item = Item.itemRegistry.getObject(key.getItemId());
        return !(item instanceof Item) || key.getNbt()
            .length() > 0 ? null : containedFluid(new ItemStack((Item) item, 1, key.getDamage()));
    }

    /**
     * Fills the step's empty containers from a tank or sink holding the fluid: walks to the nearest one, holds the
     * containers, and right-clicks it once per container, as a player would. A source that stops filling is skipped.
     */
    private boolean runFluidSourceStep(Minecraft mc, EntityClientPlayerMP player, ClientTask task,
        CraftPlan.Step step) {
        RecipeDefinition recipe = step.getRecipe();
        String fluid = recipe.getStationId();
        StackKey empty = recipe.getSlots()
            .get(0)
            .getAlternatives()
            .get(0);
        int expected = step.getCrafts() * recipe.getOutputCount();
        if (task.executionStage == CraftExecutionStage.PREPARE_STATION) {
            if (player.openContainer != player.inventoryContainer) player.closeScreen();
            if (task.machine == null) task.outputCountBefore = heldCount(player, recipe.getOutput());
            task.machine = nearestFluidSource(player, fluid, task.unusableMachines);
            if (task.machine == null) return failCraft(
                player,
                task,
                (task.unusableMachines.isEmpty() ? "No reachable tank or sink holds "
                    : "No reachable tank or sink filled ") + empty + " with " + fluid);
            task.pourPending = false;
            task.pourFailures = 0;
            task.fluidWaitTicks = 0;
            task.phaseWaitTicks = 0;
            task.machineOpenTicks = 0;
            task.executionStage = CraftExecutionStage.PROCESSING;
            updateAction(
                task,
                "processing",
                "Filling " + expected + " x " + empty + " with " + fluid + " at " + task.machine);
            return true;
        }
        BlockPos at = task.machine;
        int filled = heldCount(player, recipe.getOutput()) - task.outputCountBefore;
        if (storageTanks.contains(at))
            return fillFromStorageTank(mc, player, task, at, fluid, empty, expected - filled);
        if (task.pourPending) {
            if (filled <= task.levelBefore && task.fluidWaitTicks-- > 0) return true;
            task.pourPending = false;
            if (filled > task.levelBefore) task.pourFailures = 0;
            // Empty, refusing the container, or out of reach: try another source.
            else if (++task.pourFailures > MAX_POUR_FAILURES) return skipFluidSource(mc, player, task, at);
        }
        if (filled >= expected) return completeStationStep(task);
        PlayerNavigator.Step approach = approachBlock(mc, player, at.x, at.y, at.z);
        if (approach == PlayerNavigator.Step.MOVING) return true;
        if (approach == PlayerNavigator.Step.FAILED) return skipFluidSource(mc, player, task, at);
        if (!containerSync.isSettled()) return awaitServer(player, task);
        ItemStack held = player.inventory.getCurrentItem();
        if (held == null || !empty.matches(craftingKey(held))) {
            int slot = -1;
            for (int i = 0; i < player.inventory.mainInventory.length && slot < 0; i++) {
                ItemStack stack = player.inventory.mainInventory[i];
                if (stack != null && empty.matches(craftingKey(stack))) slot = i;
            }
            if (slot < 0)
                return failCraft(player, task, "No empty " + empty + " is in the inventory to fill with " + fluid);
            if (slot < 9) player.inventory.currentItem = slot;
            else containerSync.click(mc, player.inventoryContainer.windowId, slot, player.inventory.currentItem, 2);
            return true;
        }
        task.levelBefore = filled;
        task.pourPending = true;
        task.fluidWaitTicks = FLUID_WAIT_TICKS;
        useOrPlace(mc, player, at.x, at.y, at.z, 1);
        return true;
    }

    /**
     * Opens a GregTech storage tank's GUI and draws the fluid into the step's empty containers through its fluid slot,
     * as a player clicking it with empty cells does. A tank that runs dry or will not give more is skipped.
     */
    private boolean fillFromStorageTank(Minecraft mc, EntityClientPlayerMP player, ClientTask task, BlockPos at,
        String fluid, final StackKey empty, int remaining) {
        if (machineSlots(player).isEmpty()) {
            PlayerNavigator.Step approach = approachBlock(mc, player, at.x, at.y, at.z);
            if (approach == PlayerNavigator.Step.MOVING) return true;
            int side = openSide(mc, at);
            if (approach == PlayerNavigator.Step.FAILED || side < 0 || ++task.phaseWaitTicks > MAX_OPEN_WAIT_TICKS)
                return skipFluidSource(mc, player, task, at);
            if (task.phaseWaitTicks % 40 == 1) {
                holdHarmlessItem(player);
                useOrPlace(mc, player, at.x, at.y, at.z, side);
            }
            return true;
        }
        if (task.machineOpenTicks++ < MACHINE_SYNC_TICKS) return true;
        GregTechMachines.FluidSlot[] tanks = GregTechMachines.fluidSlots(player.openContainer);
        rememberTank(at, tanks);
        final FluidStack stored = tanks[0] == null ? null : tanks[0].getContent();
        FluidContainers empties = new FluidContainers() {

            @Override
            public int millibuckets(ItemStack stack) {
                return stored == null || !empty.matches(craftingKey(stack)) ? 0
                    : Math.max(0, FluidContainerRegistry.getContainerCapacity(stored, stack));
            }
        };
        int wanted = 0;
        if (stored != null && fluid.equals(
            stored.getFluid()
                .getName())) {
            int each = 0;
            for (int i = -1; i < player.inventory.mainInventory.length && each == 0; i++) {
                ItemStack stack = i < 0 ? player.inventory.getItemStack() : player.inventory.mainInventory[i];
                if (stack != null) each = empties.millibuckets(stack);
            }
            if (each > 0) wanted = Math.min(remaining, stored.amount / each);
        }
        int filledNow = expectedFilled(player, task);
        Boolean drawing = moveFluid(
            mc,
            player,
            task,
            Collections.<Integer, Slot>emptyMap(),
            null,
            tanks[0],
            empties,
            filledNow,
            wanted,
            null,
            null);
        if (drawing != null) return drawing.booleanValue();
        closeMachine(mc, player);
        task.machineOpenTicks = 0;
        task.phaseWaitTicks = 0;
        if (remaining <= 0) return completeStationStep(task);
        return skipFluidSource(mc, player, task, at);
    }

    /** How many of the current fill step's filled containers have been made. */
    private int expectedFilled(EntityClientPlayerMP player, ClientTask task) {
        return heldCount(
            player,
            task.craftPlan.getSteps()
                .get(task.craftStepIndex)
                .getRecipe()
                .getOutput())
            - task.outputCountBefore;
    }

    /** Leaves a fluid source that did not fill what the step needs, and looks for another. */
    private boolean skipFluidSource(Minecraft mc, EntityClientPlayerMP player, ClientTask task, BlockPos at) {
        if (player.openContainer != player.inventoryContainer) closeMachine(mc, player);
        task.unusableMachines.add(at);
        task.executionStage = CraftExecutionStage.PREPARE_STATION;
        return true;
    }

    /** The side to right-click a block on to open it: a GregTech block's uncovered side, else the top. */
    private int openSide(Minecraft mc, BlockPos at) {
        TileEntity tile = mc.theWorld.getTileEntity(at.x, at.y, at.z);
        return GregTechMachines.isStorageTank(tile) || GregTechMachines.read(tile) != null
            ? GregTechMachines.uncoveredSide(tile)
            : 1;
    }

    /** How many of the item the inventory holds, counting what the cursor holds. */
    private int heldCount(EntityClientPlayerMP player, StackKey key) {
        ItemStack held = player.inventory.getItemStack();
        return countCraftingKey(player, key) + (held != null && key.matches(craftingKey(held)) ? held.stackSize : 0);
    }

    /** An empty player slot in the open container for the held stack, else one it merges into, or null. */
    private static Slot cursorDestination(EntityClientPlayerMP player, ItemStack cursor) {
        Slot merge = null;
        for (Object object : player.openContainer.inventorySlots) {
            if (!(object instanceof Slot)) continue;
            Slot slot = (Slot) object;
            if (!GregTechMachines.isPlayerSlot(slot, player.inventory)
                || slot.getSlotIndex() >= player.inventory.mainInventory.length) continue;
            ItemStack stack = slot.getStack();
            if (stack == null) return slot;
            if (merge == null && stack.isItemEqual(cursor)
                && ItemStack.areItemStackTagsEqual(stack, cursor)
                && stack.stackSize < stack.getMaxStackSize()) merge = slot;
        }
        return merge;
    }

    private BlockPos chooseMachine(EntityClientPlayerMP player, MachineRecipe recipe, int fluidNeeded,
        Set<BlockPos> excluded, boolean canDrain) {
        GregTechMachines.Machine best = null;
        int bestTank = 0;
        for (GregTechMachines.Machine machine : machines) {
            if (!machine.operable || machine.voltage < recipe.getEuPerTick()
                || !machine.recipeMaps.contains(recipe.getRecipeMap())
                || recipe.needsCleanroom() && !inCleanroom(machine)) continue;
            if (excluded.contains(new BlockPos(machine.x, machine.y, machine.z))) continue;
            int tank = tankRank(
                machineTanks.get(new BlockPos(machine.x, machine.y, machine.z)),
                machine.electric,
                recipe,
                fluidNeeded,
                canDrain);
            if (tank < 0) continue;
            if (best == null || betterMachine(player, machine, tank, best, bestTank)) {
                best = machine;
                bestTank = tank;
            }
        }
        return best == null ? null : new BlockPos(best.x, best.y, best.z);
    }

    /**
     * How well a machine's remembered tanks suit the recipe, lower first, or -1 when they cannot serve it: a fluid
     * recipe wants all the fluid it needs already there, then some, then an empty tank, and an unread tank only when
     * electric (steam machines have none); an item recipe avoids fluid that a variant of it could take. Another fluid
     * in the input tank blocks a fluid recipe and in the output tank any fluid output; such a machine is the last
     * choice, when the bot can drain it.
     */
    private static int tankRank(TankReading tank, boolean electric, MachineRecipe recipe, int fluidNeeded,
        boolean canDrain) {
        // Someone's fluid in a machine is theirs, and could make it run another recipe.
        if (tank != null && (tank.foreignIn || tank.foreignOut)) return -1;
        String in = recipe.getFluidInput();
        String out = recipe.getFluidOutput();
        if (in == null && out == null) return tank != null && tank.fluid != null ? 1 : 0;
        if (tank == null) return electric ? 3 : -1;
        if (in != null && !tank.hasTank || out != null && !tank.hasOutputTank) return -1;
        if (blockedTank(tank, recipe) != 0) return canDrain ? 4 : -1;
        if (in == null) return tank.fluid != null ? 1 : 0;
        if (tank.fluid == null) return 2;
        return tank.amount >= fluidNeeded ? 0 : 1;
    }

    /** 1 when another fluid in the input tank blocks the recipe, 2 when one in the output tank does, else 0. */
    private static int blockedTank(TankReading tank, MachineRecipe recipe) {
        String in = recipe.getFluidInput();
        String out = recipe.getFluidOutput();
        if (in != null && tank.fluid != null && !tank.fluid.equals(in)) return 1;
        return out != null && tank.outFluid != null && !tank.outFluid.equals(out) ? 2 : 0;
    }

    /**
     * Drains another fluid the bot left that blocks the recipe out of the open machine's tank, into empty containers
     * the rest of the plan does not need. The fluid goes back to the bot. Returns null when there is nothing it can
     * drain with or the machine will not let the fluid go.
     */
    private Boolean drainBlockingTank(Minecraft mc, final EntityClientPlayerMP player, ClientTask task,
        Map<Integer, Slot> slots, GregTechMachines.Layout layout, TankReading tanks, MachineRecipe machine) {
        int blocked = blockedTank(tanks, machine);
        if (blocked == 0) return null;
        GregTechMachines.FluidSlot tank = blocked == 1 ? GregTechMachines.fluidInput(player.openContainer)
            : GregTechMachines.fluidOutput(player.openContainer);
        final FluidStack leftover = tank == null ? null : tank.getContent();
        if (leftover == null) return null;
        final Map<StackKey, Integer> reserved = plannedUse(task);
        return moveFluid(mc, player, task, slots, layout, tank, new FluidContainers() {

            @Override
            public int millibuckets(ItemStack stack) {
                return drainCapacity(player, stack, leftover, reserved);
            }
        }, -leftover.amount, 1, null, null);
    }

    /**
     * Millibuckets of the leftover the item takes when it drains it, or 0 when it cannot: a universal cell what it
     * accepts, a registered empty container only its whole capacity, and only one the rest of the plan does not need.
     */
    private int drainCapacity(EntityClientPlayerMP player, ItemStack stack, FluidStack leftover,
        Map<StackKey, Integer> reserved) {
        if (stack.getItem() instanceof IFluidContainerItem)
            return ((IFluidContainerItem) stack.getItem()).fill(stack, leftover, false);
        if (!FluidContainerRegistry.isEmptyContainer(stack)) return 0;
        int capacity = FluidContainerRegistry.getContainerCapacity(leftover, stack);
        if (capacity < 1 || capacity > leftover.amount) return 0;
        // The held stack counts: it is the one being used.
        return heldCount(player, craftingKey(stack)) > reservedCount(reserved, craftingKey(stack)) ? capacity : 0;
    }

    /** Whether the inventory holds a container the bot could drain a blocking fluid with. */
    private boolean canDrain(EntityClientPlayerMP player, ClientTask task) {
        Map<StackKey, Integer> reserved = null;
        for (ItemStack stack : player.inventory.mainInventory) {
            if (stack == null) continue;
            if (stack.getItem() instanceof IFluidContainerItem) {
                if (((IFluidContainerItem) stack.getItem()).getFluid(stack) == null) return true;
                continue;
            }
            if (!FluidContainerRegistry.isEmptyContainer(stack)) continue;
            if (reserved == null) reserved = plannedUse(task);
            if (countCraftingKey(player, craftingKey(stack)) > reservedCount(reserved, craftingKey(stack))) return true;
        }
        return false;
    }

    /** What the plan's remaining steps, this one included, consume, by item. */
    private static Map<StackKey, Integer> plannedUse(ClientTask task) {
        Map<StackKey, Integer> use = new HashMap<StackKey, Integer>();
        if (task.craftPlan == null) return use;
        List<CraftPlan.Step> steps = task.craftPlan.getSteps();
        for (int i = task.craftStepIndex; i < steps.size(); i++) {
            CraftPlan.Step step = steps.get(i);
            for (IngredientRequirement requirement : step.getRecipe()
                .getRequirements()) {
                if (!requirement.isConsumed()) continue;
                for (StackKey key : requirement.getAlternatives()) {
                    Integer had = use.get(key);
                    use.put(
                        key,
                        Integer
                            .valueOf((had == null ? 0 : had.intValue()) + requirement.getCount() * step.getCrafts()));
                }
            }
        }
        return use;
    }

    private static int reservedCount(Map<StackKey, Integer> reserved, StackKey key) {
        int count = 0;
        for (Map.Entry<StackKey, Integer> entry : reserved.entrySet()) if (entry.getKey()
            .matches(key))
            count += entry.getValue()
                .intValue();
        return count;
    }

    /** Idle before busy, a suitable tank, electric before steam, higher tier (faster) before lower, then nearer. */
    private boolean betterMachine(EntityClientPlayerMP player, GregTechMachines.Machine a, int aTank,
        GregTechMachines.Machine b, int bTank) {
        if (a.active != b.active) return !a.active;
        if (aTank != bTank) return aTank < bTank;
        if (a.electric != b.electric) return a.electric;
        if (a.voltage != b.voltage) return a.voltage > b.voltage;
        return distSq(player, new BlockPos(a.x, a.y, a.z)) < distSq(player, new BlockPos(b.x, b.y, b.z));
    }

    /**
     * Right-clicking a machine with a wrench, screwdriver, or other tool turns, configures, or dismantles it instead of
     * opening it, so the bot holds nothing or a stackable item, which tools never are.
     */
    private void holdHarmlessItem(EntityClientPlayerMP player) {
        ItemStack held = player.inventory.getCurrentItem();
        if (held == null || held.isStackable()) return;
        for (int i = 0; i < 9; i++) {
            ItemStack stack = player.inventory.mainInventory[i];
            if (stack == null || stack.isStackable()) {
                player.inventory.currentItem = i;
                return;
            }
        }
    }

    /** Prefers an idle furnace; a lit one is usually busy with someone else's smelting. */
    private BlockPos nearestFurnace(EntityClientPlayerMP player, Set<BlockPos> excluded) {
        BlockPos idle = nearestBlock(player, "minecraft:furnace", excluded);
        return idle != null ? idle : nearestBlock(player, "minecraft:lit_furnace", excluded);
    }

    private static boolean matchesAny(List<StackKey> keys, StackKey actual) {
        for (StackKey key : keys) if (key.matches(actual)) return true;
        return false;
    }

    private BlockPos nearestBlock(EntityClientPlayerMP player, String registryId, Set<BlockPos> excluded) {
        BlockPos closest = null;
        double closestDistance = Double.MAX_VALUE;
        Map<String, List<BlockPos>> blocks = mergedBlockIndex();
        for (Map.Entry<String, List<BlockPos>> entry : blocks.entrySet()) {
            if (!entry.getKey()
                .startsWith(registryId)) continue;
            for (int i = 0; i < entry.getValue()
                .size(); i++) {
                BlockPos position = entry.getValue()
                    .get(i);
                if (excluded.contains(position)) continue;
                double distance = distSq(player, position);
                if (distance < closestDistance) {
                    closest = position;
                    closestDistance = distance;
                }
            }
        }
        return closest;
    }

    private boolean shiftClickFirstGridStack(Minecraft mc, EntityClientPlayerMP player) {
        int size = player.openContainer instanceof ContainerPlayer ? 4 : 9;
        for (int i = 1; i <= size; i++) {
            Slot slot = (Slot) player.openContainer.inventorySlots.get(i);
            if (slot.getStack() == null) continue;
            containerSync.click(mc, player.openContainer.windowId, slot.slotNumber, 0, 1);
            return true;
        }
        return false;
    }

    private void clearOpenCraftingGrid(Minecraft mc, EntityClientPlayerMP player) {
        if (player == null || player.openContainer == null) return;
        if (!(player.openContainer instanceof ContainerPlayer) && !(player.openContainer instanceof ContainerWorkbench))
            return;
        int size = player.openContainer instanceof ContainerPlayer ? 4 : 9;
        for (int i = 1; i <= size; i++) {
            Slot slot = (Slot) player.openContainer.inventorySlots.get(i);
            if (slot.getStack() != null) containerSync.click(mc, player.openContainer.windowId, slot.slotNumber, 0, 1);
        }
    }

    private int targetGridSlot(RecipeDefinition recipe, int recipeSlot, boolean playerGrid) {
        int gridWidth = playerGrid ? 2 : 3;
        if (!recipe.isShaped()) return 1 + recipeSlot;
        int row = recipeSlot / recipe.getWidth();
        int column = recipeSlot % recipe.getWidth();
        return 1 + row * gridWidth + column;
    }

    private boolean placeIngredient(Minecraft mc, EntityClientPlayerMP player, IngredientRequirement ingredient,
        int targetSlotNumber) {
        Slot source = findPlayerInventorySlot(player, ingredient);
        if (source == null) return false;
        Slot target = (Slot) player.openContainer.inventorySlots.get(targetSlotNumber);
        containerSync.click(mc, player.openContainer.windowId, source.slotNumber, 0, 0);
        // Each crafting-grid slot consumes one item per craft.
        containerSync.click(mc, player.openContainer.windowId, target.slotNumber, 1, 0);
        containerSync.click(mc, player.openContainer.windowId, source.slotNumber, 0, 0);
        return true;
    }

    private Slot findPlayerInventorySlot(EntityClientPlayerMP player, IngredientRequirement ingredient) {
        List slots = player.openContainer.inventorySlots;
        for (int i = 0; i < slots.size(); i++) {
            Object object = slots.get(i);
            if (!(object instanceof Slot)) continue;
            Slot slot = (Slot) object;
            ItemStack stack = slot.getStack();
            if (slot.inventory != player.inventory || stack == null || stack.stackSize < ingredient.getCount())
                continue;
            StackKey actual = craftingKey(stack);
            for (int j = 0; j < ingredient.getAlternatives()
                .size(); j++) {
                if (ingredient.getAlternatives()
                    .get(j)
                    .matches(actual)) return slot;
            }
        }
        return null;
    }

    private Slot outputSlot(EntityClientPlayerMP player) {
        return (Slot) player.openContainer.inventorySlots.get(0);
    }

    private int countCraftingKey(EntityClientPlayerMP player, StackKey key) {
        int total = 0;
        for (int i = 0; i < player.inventory.mainInventory.length; i++) {
            ItemStack stack = player.inventory.mainInventory[i];
            if (stack != null && key.matches(craftingKey(stack))) total += stack.stackSize;
        }
        return total;
    }

    private boolean failCraft(EntityClientPlayerMP player, ClientTask task, String message) {
        MultiblockRun run = task.multiblock;
        if (run != null) {
            // Every failure in a multiblock run first takes back the bot's inputs and switches the controller on; one
            // during that cleanup ends the craft, naming what was left.
            if (run.ending == null) return beginEnding(task, run, MultiblockEnding.FAILED, message);
            task.multiblock = null;
            String inside = leftBehind(run);
            message = (run.message == null ? "" : run.message + "; then: ") + message
                + (inside == null ? "" : "; " + inside);
        }
        if (hasChangedSettings(task)) {
            // Every other failure first puts back the machine settings the bot changed; one while doing so, or a
            // second failure meanwhile, ends the craft, naming what was left.
            if (task.failureAfterRestore == null) {
                task.failureAfterRestore = message;
                return true;
            }
            message = task.failureAfterRestore + "; then: " + message;
        }
        task.configuredMachine = null;
        String left = leftBehind(task);
        if (left != null) message += "; " + left;
        TrackedAction action = trackedAction(task);
        if (action != null) action.fail(message);
        player.addChatComponentMessage(
            new ChatComponentText(
                "[GTNH AI Bot] " + (task.kind == TaskKind.CRAFT ? "Craft" : "Action") + " failed: " + message));
        return false;
    }

    private boolean failTask(EntityClientPlayerMP player, ClientTask task, String message) {
        TrackedAction action = trackedAction(task);
        if (action != null) action.fail(message);
        player.addChatComponentMessage(new ChatComponentText("[GTNH AI Bot] Action failed: " + message));
        return false;
    }

    private void updateAction(ClientTask task, String phase, String message) {
        TrackedAction action = trackedAction(task);
        if (action != null) action.running(phase, message);
    }

    private boolean matchesQuery(ItemStack stack, String queryRaw) {
        String query = norm(queryRaw);
        if (queryRaw != null && queryRaw.indexOf(':') >= 0) {
            StackKey wanted = StackKey.parse(queryRaw);
            return norm(stackKey(stack)).equals(norm(wanted.getItemId()))
                && (wanted.getDamage() == StackKey.WILDCARD_DAMAGE || wanted.getDamage() == stack.getItemDamage());
        }
        return norm(stack.getDisplayName()).contains(query) || norm(stackKey(stack)).contains(query);
    }

    private String stackKey(ItemStack stack) {
        Object key = Item.itemRegistry.getNameForObject(stack.getItem());
        return key == null ? stack.getDisplayName() : String.valueOf(key);
    }

    private int countByQuery(EntityClientPlayerMP player, String query) {
        int total = 0;
        for (int i = 0; i < player.inventory.mainInventory.length; i++) {
            ItemStack s = player.inventory.mainInventory[i];
            if (s != null && matchesQuery(s, query)) total += s.stackSize;
        }
        return total;
    }

    private void loadGoalsIfNeeded() {
        if (goalsLoaded) return;
        goalsLoaded = true;
        File file = new File(GOAL_FILE);
        try {
            if (!file.exists()) {
                if (file.getParentFile() != null) file.getParentFile()
                    .mkdirs();
                Properties defaults = new Properties();
                defaults.setProperty("make a motor", "craft electric motor lv 1");
                FileOutputStream out = new FileOutputStream(file);
                defaults.store(out, "Fallback goals");
                out.close();
            }
            FileInputStream in = new FileInputStream(file);
            goals.load(in);
            in.close();
        } catch (Exception ignored) {}
    }

    private void tickBlockCache(Minecraft mc) {
        loadColdChunkCacheIfNeeded();
        blockScanCooldown--;
        coldChunkCacheSaveCooldown--;
        int dim = mc.theWorld.provider.dimensionId;
        if (dim != lastBlockCacheDim) {
            nearbyChunkBlockCache.clear();
            nearbyBlockIndex.clear();
            pendingChunkRefresh.clear();
            lastBlockCacheDim = dim;
            rebuildColdBlockIndex();
            blockScanCooldown = 0;
        }
        processPendingChunkRefreshes(mc);
        if (blockScanCooldown <= 0) {
            refreshNearbyBlockCache(mc);
            blockScanCooldown = BLOCK_SCAN_INTERVAL_TICKS;
        }
        if (coldChunkCacheDirty && coldChunkCacheSaveCooldown <= 0) {
            saveColdChunkCache();
            coldChunkCacheSaveCooldown = COLD_CHUNK_CACHE_SAVE_INTERVAL_TICKS;
        }
    }

    private synchronized void refreshNearbyBlockCache(Minecraft mc) {
        if (mc == null || mc.theWorld == null || mc.thePlayer == null) return;
        World world = mc.theWorld;
        int playerChunkX = MathHelper.floor_double(mc.thePlayer.posX) >> 4;
        int playerChunkZ = MathHelper.floor_double(mc.thePlayer.posZ) >> 4;
        Set<ChunkKey> seen = new HashSet<ChunkKey>();
        for (int cx = playerChunkX - BLOCK_SCAN_RADIUS_CHUNKS; cx <= playerChunkX + BLOCK_SCAN_RADIUS_CHUNKS; cx++) {
            for (int cz = playerChunkZ - BLOCK_SCAN_RADIUS_CHUNKS; cz
                <= playerChunkZ + BLOCK_SCAN_RADIUS_CHUNKS; cz++) {
                if (!world.getChunkProvider()
                    .chunkExists(cx, cz)) {
                    continue;
                }
                Chunk chunk = world.getChunkFromChunkCoords(cx, cz);
                ChunkKey key = new ChunkKey(world.provider.dimensionId, cx, cz);
                seen.add(key);
                ChunkBlockCache cache = scanChunk(world, chunk, world.getTotalWorldTime());
                nearbyChunkBlockCache.put(key, cache);
                coldChunkBlockCache.put(key, cache.copy());
                coldChunkCacheDirty = true;
                pendingChunkRefresh.remove(key);
            }
        }
        Iterator<Map.Entry<ChunkKey, ChunkBlockCache>> it = nearbyChunkBlockCache.entrySet()
            .iterator();
        while (it.hasNext()) {
            Map.Entry<ChunkKey, ChunkBlockCache> e = it.next();
            if (!seen.contains(e.getKey())) {
                coldChunkBlockCache.put(
                    e.getKey(),
                    e.getValue()
                        .copy());
                coldChunkCacheDirty = true;
                it.remove();
            }
        }
        rebuildNearbyBlockIndex();
        rebuildColdBlockIndex();
    }

    private ChunkBlockCache scanChunk(World world, Chunk chunk, long scannedAt) {
        Map<String, List<BlockPos>> byBlock = new HashMap<String, List<BlockPos>>();
        int baseX = chunk.xPosition << 4;
        int baseZ = chunk.zPosition << 4;
        for (int lx = 0; lx < 16; lx++) {
            for (int lz = 0; lz < 16; lz++) {
                for (int y = 0; y < 256; y++) {
                    Block b = chunk.getBlock(lx, y, lz);
                    if (b == null || b.isAir(world, baseX + lx, y, baseZ + lz)) continue;
                    int meta = chunk.getBlockMetadata(lx, y, lz);
                    if (!shouldTrackBlock(b, meta)) continue;
                    String key = blockKey(b, meta);
                    List<BlockPos> list = byBlock.get(key);
                    if (list == null) {
                        list = new ArrayList<BlockPos>();
                        byBlock.put(key, list);
                    }
                    list.add(new BlockPos(baseX + lx, y, baseZ + lz));
                }
            }
        }
        return new ChunkBlockCache(byBlock, scannedAt);
    }

    private boolean shouldTrackBlock(Block block, int meta) {
        if (block == null) return false;
        if (block.hasTileEntity(meta)) return true;
        Object keyObj = Block.blockRegistry.getNameForObject(block);
        if (keyObj == null) return false;
        String key = String.valueOf(keyObj);
        return key.contains("crafting_table") || key.contains("workbench")
            || key.contains("chest")
            || key.contains("furnace");
    }

    private String blockKey(Block block, int meta) {
        Object keyObj = Block.blockRegistry.getNameForObject(block);
        String key = keyObj == null ? block.getLocalizedName() : String.valueOf(keyObj);
        return key + ":" + meta;
    }

    private synchronized void rebuildNearbyBlockIndex() {
        nearbyBlockIndex.clear();
        for (ChunkBlockCache chunk : nearbyChunkBlockCache.values()) {
            for (Map.Entry<String, List<BlockPos>> e : chunk.byBlock.entrySet()) {
                List<BlockPos> list = nearbyBlockIndex.get(e.getKey());
                if (list == null) {
                    list = new ArrayList<BlockPos>();
                    nearbyBlockIndex.put(e.getKey(), list);
                }
                list.addAll(e.getValue());
            }
        }
    }

    private synchronized void rebuildColdBlockIndex() {
        coldBlockIndex.clear();
        for (Map.Entry<ChunkKey, ChunkBlockCache> ce : coldChunkBlockCache.entrySet()) {
            if (lastBlockCacheDim != Integer.MIN_VALUE && ce.getKey().dim != lastBlockCacheDim) continue;
            ChunkBlockCache chunk = ce.getValue();
            for (Map.Entry<String, List<BlockPos>> e : chunk.byBlock.entrySet()) {
                List<BlockPos> list = coldBlockIndex.get(e.getKey());
                if (list == null) {
                    list = new ArrayList<BlockPos>();
                    coldBlockIndex.put(e.getKey(), list);
                }
                list.addAll(e.getValue());
            }
        }
    }

    private synchronized Map<String, List<BlockPos>> mergedBlockIndex() {
        Map<String, List<BlockPos>> merged = new HashMap<String, List<BlockPos>>();
        mergeIndexInto(merged, coldBlockIndex);
        mergeIndexInto(merged, nearbyBlockIndex);
        return merged;
    }

    private void mergeIndexInto(Map<String, List<BlockPos>> out, Map<String, List<BlockPos>> from) {
        for (Map.Entry<String, List<BlockPos>> e : from.entrySet()) {
            List<BlockPos> list = out.get(e.getKey());
            if (list == null) {
                list = new ArrayList<BlockPos>();
                out.put(e.getKey(), list);
            }
            list.addAll(e.getValue());
        }
    }

    private synchronized void applySingleBlockUpdate(World world, int x, int y, int z) {
        if (world == null || y < 0 || y > 255) return;
        int chunkX = x >> 4;
        int chunkZ = z >> 4;
        ChunkKey key = new ChunkKey(world.provider.dimensionId, chunkX, chunkZ);
        ChunkBlockCache cache = nearbyChunkBlockCache.get(key);
        if (cache == null) {
            if (world.getChunkProvider()
                .chunkExists(chunkX, chunkZ)) {
                Chunk chunk = world.getChunkFromChunkCoords(chunkX, chunkZ);
                cache = scanChunk(world, chunk, world.getTotalWorldTime());
                nearbyChunkBlockCache.put(key, cache);
                coldChunkBlockCache.put(key, cache.copy());
                coldChunkCacheDirty = true;
                rebuildNearbyBlockIndex();
                rebuildColdBlockIndex();
            }
            return;
        }
        cache.removeAt(x, y, z);
        Block block = world.getBlock(x, y, z);
        if (block != null && !block.isAir(world, x, y, z)) {
            int meta = world.getBlockMetadata(x, y, z);
            if (shouldTrackBlock(block, meta)) {
                cache.add(blockKey(block, meta), new BlockPos(x, y, z));
            }
        }
        cache.lastScannedTick = world.getTotalWorldTime();
        coldChunkBlockCache.put(key, cache.copy());
        coldChunkCacheDirty = true;
        rebuildNearbyBlockIndex();
        rebuildColdBlockIndex();
    }

    private synchronized void appendNearbyBlockContext(Minecraft mc, StringBuilder body) {
        if (mc == null || mc.thePlayer == null) return;
        BlockPos p = new BlockPos(
            MathHelper.floor_double(mc.thePlayer.posX),
            MathHelper.floor_double(PlayerNavigator.feetY(mc.thePlayer) + 0.01D),
            MathHelper.floor_double(mc.thePlayer.posZ));
        int emitted = 0;
        for (Map.Entry<String, List<BlockPos>> e : nearbyBlockIndex.entrySet()) {
            if (emitted >= 120) break;
            List<BlockPos> positions = new ArrayList<BlockPos>(e.getValue());
            final BlockPos playerPos = p;
            positions.sort(new Comparator<BlockPos>() {

                @Override
                public int compare(BlockPos a, BlockPos b) {
                    double da = distSq(playerPos, a);
                    double db = distSq(playerPos, b);
                    return da < db ? -1 : da > db ? 1 : 0;
                }
            });
            int limit = Math.min(3, positions.size());
            for (int i = 0; i < limit && emitted < 120; i++) {
                BlockPos pos = positions.get(i);
                body.append("block ")
                    .append(e.getKey())
                    .append(" @ ")
                    .append(pos.x)
                    .append(" ")
                    .append(pos.y)
                    .append(" ")
                    .append(pos.z)
                    .append('\n');
                emitted++;
            }
        }
        emitted += appendColdBlockContext(mc, body, MAX_COLD_CONTEXT_LINES);
    }

    private synchronized int appendColdBlockContext(Minecraft mc, StringBuilder body, int maxLines) {
        if (mc == null || mc.thePlayer == null || maxLines <= 0) return 0;
        if (coldBlockIndex.isEmpty()) return 0;
        BlockPos p = new BlockPos(
            MathHelper.floor_double(mc.thePlayer.posX),
            MathHelper.floor_double(PlayerNavigator.feetY(mc.thePlayer) + 0.01D),
            MathHelper.floor_double(mc.thePlayer.posZ));
        int emitted = 0;
        for (Map.Entry<String, List<BlockPos>> e : coldBlockIndex.entrySet()) {
            if (emitted >= maxLines) break;
            if (nearbyBlockIndex.containsKey(e.getKey())) continue;
            List<BlockPos> positions = new ArrayList<BlockPos>(e.getValue());
            final BlockPos playerPos = p;
            positions.sort(new Comparator<BlockPos>() {

                @Override
                public int compare(BlockPos a, BlockPos b) {
                    double da = distSq(playerPos, a);
                    double db = distSq(playerPos, b);
                    return da < db ? -1 : da > db ? 1 : 0;
                }
            });
            int limit = Math.min(1, positions.size());
            for (int i = 0; i < limit && emitted < maxLines; i++) {
                BlockPos pos = positions.get(i);
                body.append("coldblock ")
                    .append(e.getKey())
                    .append(" @ ")
                    .append(pos.x)
                    .append(" ")
                    .append(pos.y)
                    .append(" ")
                    .append(pos.z)
                    .append(" stale 1")
                    .append('\n');
                emitted++;
            }
        }
        return emitted;
    }

    private void processPendingChunkRefreshes(Minecraft mc) {
        if (mc == null || mc.theWorld == null) return;
        if (pendingChunkRefresh.isEmpty()) return;
        List<ChunkKey> copy = new ArrayList<ChunkKey>(pendingChunkRefresh);
        for (int i = 0; i < copy.size(); i++) {
            forceRefreshChunk(mc, copy.get(i), "pending");
        }
    }

    private synchronized void forceRefreshChunk(Minecraft mc, ChunkKey key, String reason) {
        if (mc == null || mc.theWorld == null) return;
        World world = mc.theWorld;
        if (world.provider.dimensionId != key.dim) {
            return;
        }
        if (!world.getChunkProvider()
            .chunkExists(key.chunkX, key.chunkZ)) {
            pendingChunkRefresh.add(key);
            return;
        }
        Chunk chunk = world.getChunkFromChunkCoords(key.chunkX, key.chunkZ);
        ChunkBlockCache refreshed = scanChunk(world, chunk, world.getTotalWorldTime());
        EntityClientPlayerMP player = mc.thePlayer;
        int playerChunkX = player == null ? key.chunkX : (MathHelper.floor_double(player.posX) >> 4);
        int playerChunkZ = player == null ? key.chunkZ : (MathHelper.floor_double(player.posZ) >> 4);
        if (Math.abs(key.chunkX - playerChunkX) <= BLOCK_SCAN_RADIUS_CHUNKS
            && Math.abs(key.chunkZ - playerChunkZ) <= BLOCK_SCAN_RADIUS_CHUNKS) {
            nearbyChunkBlockCache.put(key, refreshed);
            rebuildNearbyBlockIndex();
        } else {
            nearbyChunkBlockCache.remove(key);
            rebuildNearbyBlockIndex();
        }
        coldChunkBlockCache.put(key, refreshed.copy());
        rebuildColdBlockIndex();
        coldChunkCacheDirty = true;
        pendingChunkRefresh.remove(key);
        if ("unexpected".equals(reason) && mc.thePlayer != null) {
            mc.thePlayer.addChatComponentMessage(
                new ChatComponentText("[GTNH AI Bot] Refreshed stale chunk " + key.chunkX + "," + key.chunkZ));
        }
    }

    private void markChunkUnexpected(Minecraft mc, int x, int z) {
        if (mc == null || mc.theWorld == null) return;
        ChunkKey key = new ChunkKey(mc.theWorld.provider.dimensionId, x >> 4, z >> 4);
        if (!coldChunkBlockCache.containsKey(key)) return;
        forceRefreshChunk(mc, key, "unexpected");
    }

    private void tickChestCache(Minecraft mc) {
        String server = serverIdentity(mc);
        if (!server.equals(storageServer)) {
            storage.saveIfDirty();
            storage = StorageMemory.load(
                server.length() == 0 ? null : StorageMemory.fileFor(new File(CONFIG_DIR), server),
                System.currentTimeMillis());
            builtLines = new BuiltLines(
                server.length() == 0 ? null : JsonFile.of(new File(CONFIG_DIR), LINES_FILE_PREFIX, server),
                PartCatalog.parts(null));
            storageServer = server;
            forgetMachines();
            // Leaving and rejoining the same server keeps the ledger: those machines still need their settings.
            if (!server.equals(settingsServer)) {
                settingsLedger.clear();
                buildPlans.clear();
                settingsServer = server;
            }
            chestScanCooldown = 0;
        }
        if (mc.thePlayer != null && mc.thePlayer.dimension != tankDimension) {
            tankDimension = mc.thePlayer.dimension;
            forgetMachines();
            chestScanCooldown = 0;
        }
        chestScanCooldown--;
        chestOpenRefreshCooldown--;
        storageSaveCooldown--;

        if (chestScanCooldown <= 0) {
            scanNearbyChests(mc);
            chestScanCooldown = CHEST_DISCOVERY_INTERVAL_TICKS;
        }

        if (--machineScanCooldown <= 0) {
            scanNearbyMachines(mc);
            machineScanCooldown = MACHINE_SCAN_INTERVAL_TICKS;
        }

        if (mc.currentScreen instanceof GuiChest && chestOpenRefreshCooldown <= 0) {
            scanNearbyChests(mc);
            chestOpenRefreshCooldown = CHEST_OPEN_REFRESH_INTERVAL_TICKS;
        }

        if (storageSaveCooldown <= 0) {
            storage.saveIfDirty();
            storageSaveCooldown = STORAGE_SAVE_INTERVAL_TICKS;
        }
    }

    /** Which server, or which singleplayer world, the client is in; empty when unknown (memory is then not saved). */
    private static String serverIdentity(Minecraft mc) {
        if (mc.isSingleplayer() && mc.getIntegratedServer() != null) return "sp:" + mc.getIntegratedServer()
            .getFolderName();
        ServerData server = mc.func_147104_D();
        return server == null || server.serverIP == null ? ""
            : "mp:" + server.serverIP.trim()
                .toLowerCase(Locale.ROOT);
    }

    /**
     * Adds the chests around the player to memory and refreshes the open one. Remembered chests elsewhere are kept;
     * one is forgotten only when its chunk is loaded and the block there is no longer a chest.
     */
    private void scanNearbyChests(Minecraft mc) {
        if (mc == null || mc.theWorld == null || mc.thePlayer == null) return;
        final World world = mc.theWorld;
        int dim = world.provider.dimensionId;
        int playerChunkX = MathHelper.floor_double(mc.thePlayer.posX) >> 4;
        int playerChunkZ = MathHelper.floor_double(mc.thePlayer.posZ) >> 4;
        ChestKey craftChest;
        synchronized (this) {
            ClientTask task = tasks.peek();
            craftChest = task != null && task.kind == TaskKind.CRAFT ? task.activeChest : null;
        }
        List loaded = world.loadedTileEntityList;
        for (int i = 0; i < loaded.size(); i++) {
            Object o = loaded.get(i);
            if (!(o instanceof TileEntity)) continue;
            TileEntity te = (TileEntity) o;
            if (!(te instanceof IInventory)) continue;
            if (!isChestBlock(world, te.xCoord, te.yCoord, te.zCoord)) continue;
            int chunkX = te.xCoord >> 4;
            int chunkZ = te.zCoord >> 4;
            if (Math.abs(chunkX - playerChunkX) > CHEST_SCAN_RADIUS_CHUNKS
                || Math.abs(chunkZ - playerChunkZ) > CHEST_SCAN_RADIUS_CHUNKS) {
                continue;
            }
            ChestKey key = canonicalChestKey(world, te, dim);
            String block = blockId(world, key.x, key.y, key.z);
            // The chest a craft has open is recorded by the craft, which tells its own transfers from surprises.
            if (!isOpenInventory(mc.thePlayer, (IInventory) te)) storage.discover(key, block);
            else if (!key.equals(craftChest))
                storage.record(key, block, openStorageItems(mc.thePlayer), System.currentTimeMillis(), false);
        }
        storage.sweep(dim, new StorageMemory.BlockView() {

            @Override
            public boolean isLoaded(int x, int z) {
                return !world.getChunkFromBlockCoords(x, z)
                    .isEmpty();
            }

            @Override
            public boolean isChest(int x, int y, int z) {
                return isChestBlock(world, x, y, z);
            }
        });
    }

    private static String blockId(World world, int x, int y, int z) {
        return String.valueOf(Block.blockRegistry.getNameForObject(world.getBlock(x, y, z)));
    }

    private boolean isChestBlock(World world, int x, int y, int z) {
        Block b = world.getBlock(x, y, z);
        if (b == null) return false;
        Object keyObj = Block.blockRegistry.getNameForObject(b);
        if (keyObj == null) return false;
        String name = String.valueOf(keyObj);
        return name.toLowerCase(Locale.ROOT)
            .contains("chest");
    }

    private ChestKey canonicalChestKey(World world, TileEntity tile, int dimension) {
        int x = tile.xCoord;
        int z = tile.zCoord;
        if (tile instanceof TileEntityChest) {
            int[][] neighbours = { { -1, 0 }, { 1, 0 }, { 0, -1 }, { 0, 1 } };
            for (int[] offset : neighbours) {
                TileEntity neighbour = world
                    .getTileEntity(tile.xCoord + offset[0], tile.yCoord, tile.zCoord + offset[1]);
                if (neighbour instanceof TileEntityChest
                    && world.getBlock(neighbour.xCoord, neighbour.yCoord, neighbour.zCoord)
                        == world.getBlock(tile.xCoord, tile.yCoord, tile.zCoord)
                    && (neighbour.xCoord < x || neighbour.xCoord == x && neighbour.zCoord < z)) {
                    x = neighbour.xCoord;
                    z = neighbour.zCoord;
                }
            }
        }
        return new ChestKey(dimension, x, tile.yCoord, z);
    }

    private boolean isOpenInventory(EntityClientPlayerMP player, IInventory inventory) {
        if (player == null || player.openContainer == null) return false;
        List slots = player.openContainer.inventorySlots;
        for (int i = 0; i < slots.size(); i++) {
            Object slot = slots.get(i);
            if (slot instanceof Slot) {
                IInventory open = ((Slot) slot).inventory;
                if (open == inventory || open instanceof InventoryLargeChest
                    && ((InventoryLargeChest) open).isPartOfLargeChest(inventory)) return true;
            }
        }
        return false;
    }

    private synchronized void loadColdChunkCacheIfNeeded() {
        if (coldChunkCacheLoaded) return;
        coldChunkCacheLoaded = true;
        File file = new File(COLD_CHUNK_CACHE_FILE);
        if (!file.exists()) return;
        BufferedReader in = null;
        try {
            in = new BufferedReader(new InputStreamReader(new FileInputStream(file), "UTF-8"));
            String line;
            while ((line = in.readLine()) != null) {
                String trimmed = line.trim();
                if (trimmed.length() == 0 || trimmed.startsWith("#")) continue;
                String[] parts = trimmed.split("\t");
                if (parts.length != 8) continue;
                int dim = Integer.parseInt(parts[0]);
                int chunkX = Integer.parseInt(parts[1]);
                int chunkZ = Integer.parseInt(parts[2]);
                long scannedAt = Long.parseLong(parts[3]);
                String blockKey = parts[4];
                int x = Integer.parseInt(parts[5]);
                int y = Integer.parseInt(parts[6]);
                int z = Integer.parseInt(parts[7]);
                ChunkKey key = new ChunkKey(dim, chunkX, chunkZ);
                ChunkBlockCache cache = coldChunkBlockCache.get(key);
                if (cache == null) {
                    cache = new ChunkBlockCache(new HashMap<String, List<BlockPos>>(), scannedAt);
                    coldChunkBlockCache.put(key, cache);
                }
                cache.add(blockKey, new BlockPos(x, y, z));
                cache.lastScannedTick = Math.max(cache.lastScannedTick, scannedAt);
            }
            rebuildColdBlockIndex();
        } catch (Exception ignored) {
            coldChunkBlockCache.clear();
            coldBlockIndex.clear();
        } finally {
            try {
                if (in != null) in.close();
            } catch (Exception ignored) {}
        }
    }

    private synchronized void saveColdChunkCache() {
        File file = new File(COLD_CHUNK_CACHE_FILE);
        BufferedWriter out = null;
        try {
            if (file.getParentFile() != null) file.getParentFile()
                .mkdirs();
            out = new BufferedWriter(new FileWriter(file, false));
            out.write("# dim\tchunkX\tchunkZ\tscannedAt\tblock\tx\ty\tz");
            out.newLine();
            for (Map.Entry<ChunkKey, ChunkBlockCache> e : coldChunkBlockCache.entrySet()) {
                ChunkKey key = e.getKey();
                ChunkBlockCache cache = e.getValue();
                for (Map.Entry<String, List<BlockPos>> byType : cache.byBlock.entrySet()) {
                    List<BlockPos> positions = byType.getValue();
                    for (int i = 0; i < positions.size(); i++) {
                        BlockPos p = positions.get(i);
                        out.write(
                            key.dim + "\t"
                                + key.chunkX
                                + "\t"
                                + key.chunkZ
                                + "\t"
                                + cache.lastScannedTick
                                + "\t"
                                + byType.getKey()
                                + "\t"
                                + p.x
                                + "\t"
                                + p.y
                                + "\t"
                                + p.z);
                        out.newLine();
                    }
                }
            }
            coldChunkCacheDirty = false;
        } catch (Exception ignored) {} finally {
            try {
                if (out != null) out.close();
            } catch (Exception ignored) {}
        }
    }

    /**
     * Digs with the vanilla protocol: start, accumulate the player's relative hardness each tick, then finish. The
     * player
     * controller cannot do this for a bot, because Minecraft resets its dig progress on every tick the attack key is
     * not
     * held. The block only counts as broken once the server has replaced it with air.
     */
    private boolean digBlock(Minecraft mc, EntityClientPlayerMP player, ClientTask task) {
        int x = task.x;
        int y = task.y;
        int z = task.z;
        Block block = mc.theWorld.getBlock(x, y, z);
        if (block.isAir(mc.theWorld, x, y, z)) {
            applySingleBlockUpdate(mc.theWorld, x, y, z);
            return true;
        }
        player.swingItem();
        if (task.digProgress < 0F) {
            mc.getNetHandler()
                .addToSendQueue(new C07PacketPlayerDigging(0, x, y, z, DIG_FACE));
            task.digProgress = 0F;
            task.digWaitTicks = 0;
        }
        if (task.digProgress < 1F) {
            task.digProgress += block.getPlayerRelativeBlockHardness(player, mc.theWorld, x, y, z);
            if (task.digProgress >= 1F) mc.getNetHandler()
                .addToSendQueue(new C07PacketPlayerDigging(2, x, y, z, DIG_FACE));
        } else if (++task.digWaitTicks > MAX_DIG_CONFIRM_TICKS) {
            // The server kept the block (lag or a changed tool); abort and dig again.
            mc.getNetHandler()
                .addToSendQueue(new C07PacketPlayerDigging(1, x, y, z, DIG_FACE));
            task.digProgress = -1F;
        }
        return false;
    }

    private boolean useOrPlace(Minecraft mc, EntityClientPlayerMP player, int x, int y, int z, int side) {
        if (mc.playerController == null) {
            return false;
        }
        Block beforeTarget = mc.theWorld.getBlock(x, y, z);
        int s = clampSide(side);
        boolean accepted = mc.playerController.onPlayerRightClick(
            player,
            mc.theWorld,
            player.getCurrentEquippedItem(),
            x,
            y,
            z,
            s,
            Vec3.createVectorHelper(0.5D, 0.5D, 0.5D));
        player.swingItem();
        applySingleBlockUpdate(mc.theWorld, x, y, z);
        BlockPos placed = offsetBySide(x, y, z, s);
        applySingleBlockUpdate(mc.theWorld, placed.x, placed.y, placed.z);
        Block afterTarget = mc.theWorld.getBlock(x, y, z);
        if (beforeTarget == afterTarget && s != 1) {
            markChunkUnexpected(mc, x, z);
        }
        return accepted;
    }

    private PlayerNavigator.Step approachBlock(Minecraft mc, EntityClientPlayerMP player, int x, int y, int z) {
        Pos target = new Pos(x, y, z);
        return navigator.tick(mc.theWorld, player, Goal.interact(target, null), "approach " + target);
    }

    private EntityPlayer findPlayer(Minecraft mc, String name) {
        List players = mc.theWorld.playerEntities;
        for (int i = 0; i < players.size(); i++) {
            Object o = players.get(i);
            if (o instanceof EntityPlayer) {
                EntityPlayer p = (EntityPlayer) o;
                if (p.getCommandSenderName()
                    .equalsIgnoreCase(name)) {
                    return p;
                }
            }
        }
        return null;
    }

    private double distSq(EntityClientPlayerMP p, BlockPos pos) {
        double dx = p.posX - (pos.x + 0.5D);
        double dy = PlayerNavigator.feetY(p) - pos.y;
        double dz = p.posZ - (pos.z + 0.5D);
        return dx * dx + dy * dy + dz * dz;
    }

    private static double distSq(BlockPos a, BlockPos b) {
        double dx = a.x - b.x;
        double dy = a.y - b.y;
        double dz = a.z - b.z;
        return dx * dx + dy * dy + dz * dz;
    }

    private int clampSide(int side) {
        if (side < 0) return 1;
        if (side > 5) return 1;
        return side;
    }

    private BlockPos offsetBySide(int x, int y, int z, int side) {
        if (side == 0) return new BlockPos(x, y - 1, z);
        if (side == 1) return new BlockPos(x, y + 1, z);
        if (side == 2) return new BlockPos(x, y, z - 1);
        if (side == 3) return new BlockPos(x, y, z + 1);
        if (side == 4) return new BlockPos(x - 1, y, z);
        if (side == 5) return new BlockPos(x + 1, y, z);
        return new BlockPos(x, y, z);
    }

    private ParsedCommand parse(String input) {
        if (input == null || input.trim()
            .length() == 0) {
            return ParsedCommand.error("Empty command");
        }
        String[] args = input.trim()
            .split("\\s+");
        String sub = args[0].toLowerCase();
        try {
            if ("goto".equals(sub) && args.length == 4) {
                return ParsedCommand.ok(ClientTask.gotoPos(parseInt(args[1]), parseInt(args[2]), parseInt(args[3])));
            }
            if ("follow".equals(sub) && args.length >= 2) {
                return ParsedCommand.ok(ClientTask.follow(join(args, 1, args.length - 1)));
            }
            if (("break".equals(sub) || "mine".equals(sub)) && args.length == 4) {
                return ParsedCommand.ok(ClientTask.breakBlock(parseInt(args[1]), parseInt(args[2]), parseInt(args[3])));
            }
            if ("use".equals(sub) && args.length == 5) {
                return ParsedCommand.ok(
                    ClientTask.useBlock(parseInt(args[1]), parseInt(args[2]), parseInt(args[3]), parseInt(args[4])));
            }
            if ("place".equals(sub) && args.length == 5) {
                return ParsedCommand.ok(
                    ClientTask.placeBlock(parseInt(args[1]), parseInt(args[2]), parseInt(args[3]), parseInt(args[4])));
            }
            if ("eat".equals(sub)) {
                return ParsedCommand.ok(ClientTask.eat(args.length > 1 ? join(args, 1, args.length - 1) : null));
            }
            if ("configure".equals(sub) && args.length == 6) {
                GregTechMachines.Setting setting = GregTechMachines.Setting.byId(args[4]);
                if (setting == null) return ParsedCommand.error("Unknown machine setting " + args[4]);
                if (!"true".equals(args[5]) && !"false".equals(args[5]))
                    return ParsedCommand.error("The setting's value must be true or false");
                return ParsedCommand.ok(
                    ClientTask.configure(
                        parseInt(args[1]),
                        parseInt(args[2]),
                        parseInt(args[3]),
                        setting,
                        "true".equals(args[5])));
            }
            if ("buildline".equals(sub) && args.length == 2) {
                return ParsedCommand.ok(ClientTask.buildLine(args[1]));
            }
            if ("tendline".equals(sub) && args.length >= 2 && args.length <= 4) {
                int passes = args.length > 2 ? parseInt(args[2]) : 1;
                int minutes = args.length > 3 ? parseInt(args[3]) : DEFAULT_PASS_MINUTES;
                if (passes < 1 || passes > MAX_PASSES || minutes < 1 || minutes > MAX_PASS_MINUTES)
                    return ParsedCommand.error(
                        "Usage: tendline <plan id> [passes, 1-" + MAX_PASSES
                            + "] [minutes between them, 1-"
                            + MAX_PASS_MINUTES
                            + "]");
                return ParsedCommand.ok(ClientTask.tendLine(args[1], passes, minutes));
            }
            if ("craft".equals(sub) && args.length >= 2) {
                int count = 1;
                int end = args.length - 1;
                if (args.length >= 3) {
                    try {
                        count = parseInt(args[args.length - 1]);
                        end = args.length - 2;
                    } catch (Exception ignored) {}
                }
                return ParsedCommand.ok(ClientTask.craft(join(args, 1, end), Math.max(1, count)));
            }
            if ("refresh".equals(sub)) {
                Minecraft mc = Minecraft.getMinecraft();
                String arg = args.length > 1 ? join(args, 1, args.length - 1) : "";
                return ParsedCommand.error(refreshChunkData(mc, arg));
            }
            if ("status".equals(sub)) {
                String arg = args.length > 1 ? join(args, 1, args.length - 1) : "";
                return ParsedCommand.error(status(arg));
            }
            if ("diagnose".equals(sub)) {
                String arg = args.length > 1 ? join(args, 1, args.length - 1) : "";
                return ParsedCommand.error(diagnose(arg));
            }
            if ("stop".equals(sub)) {
                stopAll();
                return ParsedCommand.ok(null);
            }
            return ParsedCommand.error("Unknown command");
        } catch (Exception ex) {
            return ParsedCommand.error(ex.getMessage());
        }
    }

    private String join(String[] args, int start, int end) {
        StringBuilder sb = new StringBuilder();
        for (int i = start; i <= end && i < args.length; i++) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(args[i]);
        }
        return sb.toString();
    }

    private int parseInt(String raw) {
        return Integer.parseInt(raw);
    }

    private TrackedAction trackedAction(ClientTask task) {
        return task == null || task.actionId == null ? null : trackedActions.get(task.actionId);
    }

    private String actionResponse(TrackedAction action) {
        JsonObject response = new JsonObject();
        response.addProperty("ok", true);
        response.add("action", action.toJson());
        return response.toString();
    }

    private String norm(String in) {
        if (in == null) return "";
        String lower = in.toLowerCase();
        StringBuilder out = new StringBuilder(lower.length());
        boolean pendingSpace = false;
        for (int i = 0; i < lower.length(); i++) {
            char c = lower.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == ':') {
                if (pendingSpace && out.length() > 0) out.append(' ');
                out.append(c);
                pendingSpace = false;
            } else {
                pendingSpace = true;
            }
        }
        return out.toString();
    }

    private static class ParsedCommand {

        private final ClientTask task;
        private final String error;

        private ParsedCommand(ClientTask task, String error) {
            this.task = task;
            this.error = error;
        }

        private static ParsedCommand ok(ClientTask task) {
            return new ParsedCommand(task, null);
        }

        private static ParsedCommand error(String e) {
            return new ParsedCommand(null, e);
        }
    }

    private enum TaskKind {
        GOTO,
        FOLLOW,
        BREAK,
        USE,
        PLACE,
        CRAFT,
        COMMAND,
        EAT,
        CONFIGURE,
        /** Puts back machine settings a stopped craft changed. */
        RESTORE,
        /** Builds a stored plan. */
        BUILD,
        /** Keeps a built line supplied and emptied. */
        TEND
    }

    private enum CraftPhase {
        NEW,
        PLANNING,
        SCANNING_STORAGE,
        STASHING,
        SURVEYING_TANKS,
        RETRIEVING,
        EXECUTING
    }

    private enum CraftExecutionStage {
        PREPARE_STATION,
        CLEAR_GRID,
        PLACE_INGREDIENTS,
        WAIT_OUTPUT,
        VERIFY_OUTPUT,
        SMELTING,
        FILL_TANK,
        /** Switching off an auto-output that would push the step's output away. */
        SWITCH_OFF_OUTPUT,
        CONFIGURE_MACHINE,
        PROCESSING
    }

    private static class ClientTask {

        private final TaskKind kind;
        private final int x, y, z, side, targetCount;
        private final String targetPlayer, itemQuery;
        private String actionId;
        private CraftPhase craftPhase = CraftPhase.NEW;
        private CraftPlan craftPlan;
        private Queue<ChestKey> storageScanQueue = new ArrayDeque<ChestKey>();
        private Map<StackKey, Integer> requiredChestItems = new HashMap<StackKey, Integer>();
        private int scanRounds;
        private int chestsScanned;
        private long scanStartedMs;
        private int storageReplans;
        private ChestKey activeChest;
        private boolean activeChestOpened;
        /** Items the current plan uses, which stashing leaves in the inventory. */
        private List<StackKey> keptItems = Collections.emptyList();
        private int slotsNeeded;
        private final Set<ChestKey> stashTried = new HashSet<ChestKey>();
        private Slot pendingStash;
        private int pendingStashCount;
        private boolean tanksSurveyed;
        private boolean storageTanksSurveyed;
        private Queue<BlockPos> tankSurveyQueue = new ArrayDeque<BlockPos>();
        /** A fluid move was clicked and its result is awaited. */
        private boolean pourPending;
        private int levelBefore;
        /** Fluid moves in a row that changed nothing. */
        private int pourFailures;
        private int fluidWaitTicks;
        /** Whether the food reserve was checked before this task started. */
        private boolean foodChecked;
        /** A craft queued only to take food from storage. */
        private boolean foodFetch;
        private StackKey pendingRetrieval;
        private int retrievalCountBefore;
        private int phaseWaitTicks;
        private int craftStepIndex;
        private int craftRepeatIndex;
        private int craftSlotIndex;
        private CraftExecutionStage executionStage = CraftExecutionStage.PREPARE_STATION;
        private BlockPos craftingTable;
        private BlockPos furnace;
        private int smeltsToLoad;
        private Map<StackKey, Integer> fuelToLoad;
        private int furnaceProgress;
        private int collectAttempts;
        /** How many of the item in a machine's output slot the inventory held at the last click on it. */
        private int collectedCount;
        private BlockPos machine;
        private final Set<BlockPos> unusableMachines = new HashSet<BlockPos>();
        /** Machines in a cleanroom that did not run a cleanroom recipe; left out of cleanroom recipes for the task. */
        private final Set<BlockPos> cleanroomRefused = new HashSet<BlockPos>();
        /** Rounds planned again because chance left a machine step short. */
        private int chanceRounds;
        private Map<IngredientRequirement, Integer> machineInputs;
        /** Furnaces found holding someone else's items, which the bot leaves alone. */
        private final Set<BlockPos> busyFurnaces = new HashSet<BlockPos>();
        /** How much of each ingredient the bot put into the step's machine: all it may take back. */
        private Map<IngredientRequirement, Integer> machineLoaded;
        /** How many of each of the recipe's outputs the bot held when the step began. */
        private Map<StackKey, Integer> outputsBefore;
        private long machineProgress;
        private int machineStallTicks;
        private boolean machineStarted;
        private int machineOpenTicks;
        private int autoOutputMachines;
        private int refusedMachines;
        /**
         * The machine whose auto-output the craft is switching off for its step; what it changed is in the
         * controller's ledger, and goes back before the bot leaves the machine.
         */
        private BlockPos configuredMachine;
        /** The configure action's or the switch-off's setting change, or null. */
        private SettingJob settingJob;
        /** The change putting a setting back; kept apart so no other job is mistaken for it. */
        private SettingJob restoreJob;
        /** Why the craft failed while settings were still to be put back; it fails with this once they are. */
        private String failureAfterRestore;
        /** What a configure action sets. */
        private GregTechMachines.Setting setting;
        private boolean settingValue;
        /** What runs a build, once it has started. */
        private BuildExecutor build;
        /** The current or last pass over a tended line, and what it uses; the latter is null between passes. */
        private LineTender tender;
        private TendHost tendHost;
        private int passes, passMinutes;
        private long nextPassMs;
        /** The multiblock running the current GregTech step, or null. */
        private MultiblockRun multiblock;
        /** Why multiblocks cannot run this craft's recipes, by controller, as found while running them. */
        private final Map<BlockPos, String> multiblockProblems = new HashMap<BlockPos, String>();
        /** The plan step whose machine kind was chosen, and whether it runs in a multiblock. */
        private CraftPlan routedPlan;
        private int routedStep;
        private boolean multiblockRoute;
        private Future<CraftPlan> pendingPlan;
        private StackKey craftMissingKey;
        private int outputCountBefore;
        private int rejectionsBefore;
        private float digProgress = -1F;
        private long chatMark = -1L;
        private int collectTicks = -1;
        private int eatStage;
        /** How long eating the chosen food takes. */
        private int eatTicks;
        private StackKey foodKey;
        private int foodBefore;
        private int hungerBefore;
        private int digWaitTicks;
        private int rejectedRecipeCount;
        private String lastRejectedRecipeId;
        private String craftMissing;

        private ClientTask(TaskKind k, int x, int y, int z, int side, String tp, String iq, int tc) {
            kind = k;
            this.x = x;
            this.y = y;
            this.z = z;
            this.side = side;
            targetPlayer = tp;
            itemQuery = iq;
            targetCount = tc;
        }

        private static ClientTask gotoPos(int x, int y, int z) {
            return new ClientTask(TaskKind.GOTO, x, y, z, 1, null, null, 0);
        }

        private static ClientTask follow(String n) {
            return new ClientTask(TaskKind.FOLLOW, 0, 0, 0, 1, n, null, 0);
        }

        private static ClientTask breakBlock(int x, int y, int z) {
            return new ClientTask(TaskKind.BREAK, x, y, z, 1, null, null, 0);
        }

        private static ClientTask useBlock(int x, int y, int z, int s) {
            return new ClientTask(TaskKind.USE, x, y, z, s, null, null, 0);
        }

        private static ClientTask placeBlock(int x, int y, int z, int s) {
            return new ClientTask(TaskKind.PLACE, x, y, z, s, null, null, 0);
        }

        private static ClientTask eat(String food) {
            return new ClientTask(TaskKind.EAT, 0, 0, 0, 1, null, food, 0);
        }

        private static ClientTask serverCommand(String command) {
            return new ClientTask(TaskKind.COMMAND, 0, 0, 0, 1, null, command, 0);
        }

        private static ClientTask craft(String q, int c) {
            return new ClientTask(TaskKind.CRAFT, 0, 0, 0, 1, null, q, c);
        }

        private static ClientTask configure(int x, int y, int z, GregTechMachines.Setting setting, boolean value) {
            ClientTask task = new ClientTask(TaskKind.CONFIGURE, x, y, z, 1, null, null, 0);
            task.setting = setting;
            task.settingValue = value;
            return task;
        }

        private static ClientTask buildLine(String planId) {
            return new ClientTask(TaskKind.BUILD, 0, 0, 0, 1, null, planId, 0);
        }

        private static ClientTask tendLine(String planId, int passes, int minutes) {
            ClientTask task = new ClientTask(TaskKind.TEND, 0, 0, 0, 1, null, planId, passes);
            task.passMinutes = minutes;
            return task;
        }

        private static ClientTask restore(BlockPos at) {
            ClientTask task = new ClientTask(TaskKind.RESTORE, at.x, at.y, at.z, 1, null, null, 0);
            task.configuredMachine = at;
            return task;
        }

        private String describe() {
            if (kind == TaskKind.CRAFT) return "CRAFT(" + itemQuery + "," + targetCount + ")";
            if (kind == TaskKind.BUILD) return "BUILD(" + itemQuery + ")";
            if (kind == TaskKind.TEND) return "TEND(" + itemQuery + "," + passes + "/" + targetCount + ")";
            if (kind == TaskKind.FOLLOW) return "FOLLOW(" + targetPlayer + ")";
            return kind.name() + "(" + x + "," + y + "," + z + ")";
        }
    }

    private static class DiagnosticTarget {

        private final int x;
        private final int y;
        private final int z;
        private final String queryHint;

        private DiagnosticTarget(int x, int y, int z, String queryHint) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.queryHint = queryHint == null ? "machine" : queryHint;
        }
    }

    private static class InventoryStats {

        private final int slots;
        private final int used;
        private final int totalStacks;

        private InventoryStats(int slots, int used, int totalStacks) {
            this.slots = slots;
            this.used = used;
            this.totalStacks = totalStacks;
        }
    }

    private static class EnergyProbe {

        private final Map<String, String> signals;
        private final boolean hasNumeric;
        private final boolean hasPositiveNumeric;
        private final boolean activeKnown;
        private final boolean active;

        private EnergyProbe(Map<String, String> signals, boolean hasNumeric, boolean hasPositiveNumeric,
            boolean activeKnown, boolean active) {
            this.signals = signals;
            this.hasNumeric = hasNumeric;
            this.hasPositiveNumeric = hasPositiveNumeric;
            this.activeKnown = activeKnown;
            this.active = active;
        }

        private String summary() {
            if (signals == null || signals.isEmpty()) return "unknown";
            StringBuilder sb = new StringBuilder();
            int emitted = 0;
            for (Map.Entry<String, String> e : signals.entrySet()) {
                if (emitted >= 6) break;
                if (sb.length() > 0) sb.append(',');
                sb.append(e.getKey())
                    .append('=')
                    .append(e.getValue());
                emitted++;
            }
            return sb.toString();
        }
    }

    private static class ChunkKey {

        private final int dim;
        private final int chunkX;
        private final int chunkZ;

        private ChunkKey(int dim, int chunkX, int chunkZ) {
            this.dim = dim;
            this.chunkX = chunkX;
            this.chunkZ = chunkZ;
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof ChunkKey)) return false;
            ChunkKey c = (ChunkKey) o;
            return dim == c.dim && chunkX == c.chunkX && chunkZ == c.chunkZ;
        }

        @Override
        public int hashCode() {
            int h = dim;
            h = 31 * h + chunkX;
            h = 31 * h + chunkZ;
            return h;
        }
    }

    private static class ChunkBlockCache {

        private final Map<String, List<BlockPos>> byBlock;
        private long lastScannedTick;

        private ChunkBlockCache(Map<String, List<BlockPos>> byBlock, long lastScannedTick) {
            this.byBlock = byBlock;
            this.lastScannedTick = lastScannedTick;
        }

        private void add(String key, BlockPos pos) {
            List<BlockPos> list = byBlock.get(key);
            if (list == null) {
                list = new ArrayList<BlockPos>();
                byBlock.put(key, list);
            }
            list.add(pos);
        }

        private void removeAt(int x, int y, int z) {
            Iterator<Map.Entry<String, List<BlockPos>>> byType = byBlock.entrySet()
                .iterator();
            while (byType.hasNext()) {
                Map.Entry<String, List<BlockPos>> e = byType.next();
                List<BlockPos> positions = e.getValue();
                for (int i = positions.size() - 1; i >= 0; i--) {
                    BlockPos p = positions.get(i);
                    if (p.x == x && p.y == y && p.z == z) {
                        positions.remove(i);
                    }
                }
                if (positions.isEmpty()) {
                    byType.remove();
                }
            }
        }

        private ChunkBlockCache copy() {
            Map<String, List<BlockPos>> copy = new HashMap<String, List<BlockPos>>();
            for (Map.Entry<String, List<BlockPos>> e : byBlock.entrySet()) {
                copy.put(e.getKey(), new ArrayList<BlockPos>(e.getValue()));
            }
            return new ChunkBlockCache(copy, lastScannedTick);
        }
    }

    /** A tank or sink that fills containers, and the fluid it held when last scanned. */
    private enum MultiblockStage {
        CHECK,
        SURVEY,
        POWER_OFF,
        FILL,
        LOAD,
        POWER_ON,
        RUN,
        COLLECT,
        TAKE_BACK
    }

    /** How a multiblock's part in a step ends, once the bot has cleaned up after it. */
    private enum MultiblockEnding {
        DONE,
        /** It cannot be used now, such as needing maintenance or holding someone else's inputs. */
        UNUSABLE,
        /** It took the inputs but did not run the recipe, which points at the recipe. */
        REFUSED,
        REPLAN,
        FAILED
    }

    /** A GregTech step running in a multiblock: its buses and hatches, which of them the bot uses, and its progress. */
    private static final class MultiblockRun {

        private final BlockPos controller;
        private final String name;
        private final List<BlockPos> inputBuses, inputHatches, outputBuses, outputHatches;
        /** Item slots of each bus, millibuckets of each input hatch. */
        private final Map<BlockPos, Integer> sizes = new HashMap<BlockPos, Integer>();
        private MultiblockStage stage = MultiblockStage.CHECK;
        /** The part whose GUI the bot opened last. */
        private BlockPos opened;
        /** The parts still to open in this stage. */
        private final Deque<BlockPos> visits = new ArrayDeque<BlockPos>();
        /** The bot's own leftover fluid in input hatches, by hatch. */
        private final Map<BlockPos, String> leftovers = new HashMap<BlockPos, String>();
        /** The programmed circuit of each input bus that has one. */
        private final Map<BlockPos, Integer> busCircuits = new HashMap<BlockPos, Integer>();
        /** Output bus slots that held other items when surveyed, which the bot never takes from. */
        private final Map<BlockPos, Set<Integer>> occupiedOutputs = new HashMap<BlockPos, Set<Integer>>();
        /** Output hatches that were empty when surveyed, which the bot draws the target fluid from. */
        private final List<BlockPos> drawHatches = new ArrayList<BlockPos>();
        private BlockPos bus;
        /** Each fluid input with the hatch it is poured into. */
        private final List<MachineRecipe.Fluid> fluids = new ArrayList<MachineRecipe.Fluid>();
        private final List<BlockPos> fluidHatches = new ArrayList<BlockPos>();
        /** Whether this round's load switches the controller off, as it goes in over several ticks. */
        private boolean powerCycle;
        private boolean poweredOff;
        private final SettingSwitch powerSwitch = new SettingSwitch();
        private boolean busLoaded;
        private boolean circuitSent;
        private int craftsDone, roundCrafts, fillIndex, waitTicks, runTicks, idleTicks;
        private boolean started;
        /** What the controller's GUI said when the round ended. */
        private String problem, result;
        /** The ID of the controller's last recipe check, which tells a missing recipe from a lack of power or heat. */
        private String resultId;
        private MultiblockEnding ending;
        private String message;

        private MultiblockRun(GregTechMultiblocks.Multiblock multiblock) {
            controller = new BlockPos(multiblock.x, multiblock.y, multiblock.z);
            name = multiblockName(multiblock);
            inputBuses = parts(multiblock.inputBuses);
            inputHatches = parts(multiblock.inputHatches);
            outputBuses = parts(multiblock.outputBuses);
            outputHatches = parts(multiblock.outputHatches);
        }

        private List<BlockPos> parts(List<GregTechMultiblocks.Hatch> hatches) {
            List<BlockPos> parts = new ArrayList<BlockPos>();
            for (GregTechMultiblocks.Hatch hatch : hatches) {
                BlockPos at = new BlockPos(hatch.x, hatch.y, hatch.z);
                parts.add(at);
                sizes.put(at, Integer.valueOf(hatch.size));
            }
            return parts;
        }
    }

    /** One machine setting the bot is setting through the machine's GUI. */
    private static final class SettingJob {

        private final BlockPos machine;
        private final GregTechMachines.Setting setting;
        private final boolean value;
        private final SettingSwitch change = new SettingSwitch();
        /** Refuses to click a machine at work, for a player's request. */
        private boolean leavesRunningMachines;
        private int openTicks, syncTicks;
        private String failure;

        private SettingJob(BlockPos machine, GregTechMachines.Setting setting, boolean value) {
            this.machine = machine;
            this.setting = setting;
            this.value = value;
        }

        private SettingState fail(String why) {
            failure = why;
            return SettingState.FAILED;
        }
    }

    /** A machine setting in the ledger. */
    private static final class SettingKey {

        private final int dimension;
        private final BlockPos at;
        private final GregTechMachines.Setting setting;

        private SettingKey(int dimension, BlockPos at, GregTechMachines.Setting setting) {
            this.dimension = dimension;
            this.at = at;
            this.setting = setting;
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof SettingKey)) return false;
            SettingKey key = (SettingKey) o;
            return dimension == key.dimension && at.equals(key.at) && setting == key.setting;
        }

        @Override
        public int hashCode() {
            return (31 * dimension + at.hashCode()) * 31 + setting.hashCode();
        }
    }

    /** How a setting job stands after a tick. */
    private enum SettingState {
        WORKING,
        /** The button was just clicked, so the setting may have changed from here on. */
        CLICKED,
        DONE,
        /** The server kept the setting as it was. */
        UNCHANGED,
        FAILED
    }

    private static final class FluidSource {

        private final BlockPos at;
        private final String fluid;

        private FluidSource(BlockPos at, String fluid) {
            this.at = at;
            this.fluid = fluid;
        }
    }

    /**
     * A machine's tanks as last seen: whether it has each (GTNH machines show a tank only when their recipe map uses
     * it), and the fluid and amount in each.
     */
    private static final class TankReading {

        private final boolean hasTank;
        private final boolean hasOutputTank;
        private final String fluid;
        private final int amount;
        private final String outFluid;
        /** Whether a machine's input or output tank holds fluid the bot did not leave there. */
        private final boolean foreignIn, foreignOut;

        private TankReading(boolean hasTank, boolean hasOutputTank, FluidStack input, FluidStack output,
            boolean foreignIn, boolean foreignOut) {
            this.hasTank = hasTank;
            this.hasOutputTank = hasOutputTank;
            this.foreignIn = foreignIn;
            this.foreignOut = foreignOut;
            this.fluid = input == null ? null
                : input.getFluid()
                    .getName();
            this.amount = input == null ? 0 : input.amount;
            this.outFluid = output == null ? null
                : output.getFluid()
                    .getName();
        }
    }

    private static class BlockPos {

        private final int x, y, z;

        private BlockPos(int x, int y, int z) {
            this.x = x;
            this.y = y;
            this.z = z;
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof BlockPos)) return false;
            BlockPos p = (BlockPos) o;
            return x == p.x && y == p.y && z == p.z;
        }

        @Override
        public int hashCode() {
            int h = x;
            h = 31 * h + y;
            h = 31 * h + z;
            return h;
        }

        @Override
        public String toString() {
            return x + "," + y + "," + z;
        }
    }
}
