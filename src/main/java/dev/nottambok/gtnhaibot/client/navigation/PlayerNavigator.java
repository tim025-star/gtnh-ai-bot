package dev.nottambok.gtnhaibot.client.navigation;

import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import net.minecraft.block.Block;
import net.minecraft.block.BlockDoor;
import net.minecraft.block.BlockFenceGate;
import net.minecraft.block.BlockTrapDoor;
import net.minecraft.block.material.Material;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.MathHelper;
import net.minecraft.util.Vec3;
import net.minecraft.world.World;

import dev.nottambok.gtnhaibot.client.navigation.GridPathfinder.Goal;
import dev.nottambok.gtnhaibot.client.navigation.GridPathfinder.Move;
import dev.nottambok.gtnhaibot.client.navigation.GridPathfinder.Pos;
import dev.nottambok.gtnhaibot.client.navigation.GridPathfinder.Result;

/**
 * Walks the client player along grid paths. When it stalls it jumps, backs off, then marks the move blocked and
 * replans; it fails when it stops reaching path nodes.
 */
public final class PlayerNavigator {

    public enum Step {
        MOVING,
        ARRIVED,
        FAILED
    }

    private static final int MAX_PATH_NODES = 150000;
    /** Search positions expanded per tick, so a long search is spread over ticks instead of freezing the client. */
    private static final int NODES_PER_TICK = 3000;
    private static final double WALK_SPEED = 0.2D;
    private static final double NODE_REACHED_SQ = 0.2D * 0.2D;
    private static final int STALL_TICKS = 20;
    private static final double STALL_DISTANCE_SQ = 0.22D * 0.22D;
    private static final int NO_PROGRESS_TICKS = 200;
    private static final int MAX_REPLANS = 6;
    private static final int BLOCKED_MOVE_TICKS = 600;
    private static final int BACK_OFF_TICKS = 20;
    private static final int OPEN_WAIT_TICKS = 4;
    private static final int MAX_UNSTANDABLE_TICKS = 60;
    /** How long an exact destination may wait for its chunk to arrive, as chunks do for a while after joining. */
    private static final int CHUNK_WAIT_TICKS = 100;
    /** Off the ground this long, the player heads for the nearest ground instead of the next path node. */
    private static final int RECOVERY_TICKS = 20;
    private static final double FALLING_SPEED = -0.2D;
    private static final double LADDER_CLIMB_SPEED = 0.2D;
    private static final double LADDER_DESCENT_SPEED = -0.15D;
    /** On a ladder the feet hold within this height above a node, inside the tolerance for reaching it. */
    private static final double LADDER_HOLD_BAND = 0.25D;

    private final Deque<Pos> path = new ArrayDeque<Pos>();
    /** Moves that failed in the world, with the tick their block expires. */
    private final Map<Move, Integer> blockedMoves = new HashMap<Move, Integer>();
    /** Stand positions a flexible goal must not end at again, because the player got stuck reaching them. */
    private final Set<Pos> rejectedStands = new HashSet<Pos>();
    private GridPathfinder.Search search;
    private String goalKey;
    private String failure = "";
    private int ticks;
    private int lastProgressTick;
    private int replans;
    private int unstandableTicks;
    private int stallCheckTick;
    private int stalls;
    private double stallX, stallY, stallZ;
    /** The last path node reached, which backing off returns to. */
    private Pos lastNode;
    private Pos backOff;
    private int backOffUntil;
    /** The door, gate or trapdoor clicked open for {@link #openingMove}, and when. */
    private Pos opening;
    private Move openingMove;
    private int openedTick;
    /** The last move given up on, for failure reports after the path is cleared. */
    private Move lastStuck;
    private double closestSq = Double.MAX_VALUE;

    public void reset() {
        path.clear();
        blockedMoves.clear();
        rejectedStands.clear();
        search = null;
        goalKey = null;
        failure = "";
        ticks = 0;
        lastProgressTick = 0;
        replans = 0;
        unstandableTicks = 0;
        stallCheckTick = 0;
        stalls = 0;
        lastNode = null;
        backOff = null;
        opening = null;
        openingMove = null;
        lastStuck = null;
        closestSq = Double.MAX_VALUE;
    }

    public String getFailure() {
        return failure;
    }

    /** True when the player's current stand position already satisfies the goal. */
    public boolean isSatisfied(World world, EntityPlayer player, Goal goal) {
        Pos stand = standPosition(world, player);
        return stand != null && GridPathfinder.isSatisfied(terrain(world), stand, goal);
    }

    /**
     * Advances movement toward a goal by one client tick. A different {@code key} starts a fresh navigation, so callers
     * pass a stable description of the destination.
     */
    public Step tick(World world, EntityPlayer player, Goal goal, String key) {
        if (!key.equals(goalKey)) {
            reset();
            goalKey = key;
            markStallStart(player);
        }
        if (player.capabilities.isFlying) {
            // Paths are walked; a creative player lands first.
            player.capabilities.isFlying = false;
            player.sendPlayerAbilities();
        }
        GridPathfinder.Terrain terrain = terrain(world);
        Pos stand = standPosition(world, player);
        ticks++;
        if (stand != null && GridPathfinder.isSatisfied(terrain, stand, goal)) {
            stopHorizontal(player);
            path.clear();
            return Step.ARRIVED;
        }
        if (stand == null) return recover(world, player, terrain);
        unstandableTicks = 0;
        recordApproach(stand, goal);
        if (ticks - lastProgressTick > NO_PROGRESS_TICKS)
            return fail("No progress for 10 seconds. " + stuckReport(world, terrain, stand, goal));
        if (opening != null) {
            if (ticks - openedTick < OPEN_WAIT_TICKS) {
                stopHorizontal(player);
                markStallStart(player);
                return Step.MOVING;
            }
            if (terrain.isOpenable(opening.x, opening.y, opening.z)) blockMove(openingMove, goal);
            opening = null;
        }
        checkStall(player, stand, goal);
        if (!path.isEmpty()) {
            Pos next = path.peekFirst();
            if (Math.abs(stand.x - next.x) + Math.abs(stand.z - next.z) > 2 || Math.abs(stand.y - next.y) > 3)
                path.clear();
        }
        if (path.isEmpty()) {
            if (search == null) {
                // An unloaded chunk reads as air, so an exact destination in one looks like nowhere to stand.
                if (goal.isExact() && isUnloaded(world, goal.target())) {
                    stopHorizontal(player);
                    return ticks <= CHUNK_WAIT_TICKS ? Step.MOVING
                        : fail(
                            "The destination " + goal.target()
                                + " is not loaded; it is beyond the client's view distance");
                }
                if (++replans > MAX_REPLANS) return fail(
                    "No progress after " + MAX_REPLANS + " replans. " + stuckReport(world, terrain, stand, goal));
                search = GridPathfinder
                    .search(terrain, stand, goal, activeBlockedMoves(), rejectedStands, MAX_PATH_NODES);
            }
            Result result = search.advance(NODES_PER_TICK);
            if (result == null) {
                stopHorizontal(player);
                markStallStart(player);
                return Step.MOVING;
            }
            search = null;
            switch (result.status) {
                case ARRIVED:
                    stopHorizontal(player);
                    return Step.ARRIVED;
                case FOUND:
                case PARTIAL:
                    path.addAll(result.path);
                    lastNode = stand;
                    break;
                case INVALID_GOAL:
                    return fail("The destination " + goal.target() + " is not a place the player can stand");
                case BLOCKED_START:
                    return fail("The player is not standing on walkable ground" + whereStanding(world, player));
                case SEARCH_LIMIT:
                    return fail(
                        "No route found from " + stand
                            + " to "
                            + goal.target()
                            + " within "
                            + result.explored
                            + " searched positions; none was closer than the start");
                default:
                    return fail(
                        "No walkable path from " + stand
                            + " to "
                            + goal.target()
                            + " (searched "
                            + result.explored
                            + " positions; nearest reachable "
                            + result.closest
                            + " is "
                            + distance(result.closest, goal.target())
                            + " blocks away)");
            }
        }
        Pos next = path.peekFirst();
        if (reachedNode(player, terrain, next)) {
            lastNode = path.pollFirst();
            lastProgressTick = ticks;
            replans = 0;
            stalls = 0;
            if (path.isEmpty()) return Step.MOVING;
            next = path.peekFirst();
        }
        if (backOff != null) {
            if (ticks < backOffUntil && !reachedNode(player, terrain, backOff)) {
                steer(player, backOff, stand);
                return Step.MOVING;
            }
            backOff = null;
        }
        Pos closed = closedOpenable(terrain, next);
        if (closed != null) {
            open(world, player, closed);
            opening = closed;
            openingMove = new Move(stand, next);
            openedTick = ticks;
            markStallStart(player);
            return Step.MOVING;
        }
        steer(player, next, stand);
        return Step.MOVING;
    }

    /** Off the ground: follow the path through a jump or fall, otherwise head for the nearest ground. */
    private Step recover(World world, EntityPlayer player, GridPathfinder.Terrain terrain) {
        if (player.isInWater()) player.motionY = Math.max(player.motionY, 0.04D);
        // A long fall (such as landing from creative flight) is not stuck; only count time spent off the ground
        // otherwise.
        if (player.motionY > FALLING_SPEED && ++unstandableTicks > MAX_UNSTANDABLE_TICKS) return fail(
            "The player is not standing on walkable ground (swimming, climbing, or falling)"
                + whereStanding(world, player));
        Pos target = !path.isEmpty() && unstandableTicks <= RECOVERY_TICKS ? path.peekFirst()
            : nearestStand(terrain, player);
        if (target != null) steer(player, target, null);
        return Step.MOVING;
    }

    /**
     * Every {@link #STALL_TICKS} without moving, escalates: jump if pushing against something, back off to the last
     * node, then block the move and replan.
     */
    private void checkStall(EntityPlayer player, Pos stand, Goal goal) {
        if (ticks - stallCheckTick < STALL_TICKS) return;
        double dx = player.posX - stallX, dy = player.posY - stallY, dz = player.posZ - stallZ;
        boolean stalled = dx * dx + dy * dy + dz * dz < STALL_DISTANCE_SQ && !path.isEmpty();
        markStallStart(player);
        if (!stalled) return;
        stalls++;
        if (stalls == 1 && player.isCollidedHorizontally) {
            if (player.onGround) player.motionY = 0.42D;
        } else if (stalls <= 2 && lastNode != null) {
            backOff = lastNode;
            backOffUntil = ticks + BACK_OFF_TICKS;
        } else {
            blockMove(new Move(stand, path.peekFirst()), goal);
        }
    }

    /** Keeps searches off a move for a while and, for a flexible goal, off the stand position the path ended at. */
    private void blockMove(Move move, Goal goal) {
        blockedMoves.put(move, Integer.valueOf(ticks + BLOCKED_MOVE_TICKS));
        if (!goal.isExact() && !path.isEmpty()) rejectedStands.add(path.peekLast());
        lastStuck = move;
        path.clear();
        stalls = 0;
        backOff = null;
    }

    private Set<Move> activeBlockedMoves() {
        for (Iterator<Map.Entry<Move, Integer>> it = blockedMoves.entrySet()
            .iterator(); it.hasNext();) {
            if (it.next()
                .getValue()
                .intValue() <= ticks) it.remove();
        }
        return blockedMoves.keySet();
    }

    private void markStallStart(EntityPlayer player) {
        stallCheckTick = ticks;
        stallX = player.posX;
        stallY = player.posY;
        stallZ = player.posZ;
    }

    private void recordApproach(Pos stand, Goal goal) {
        Pos target = goal.target();
        double dx = stand.x - target.x, dy = stand.y - target.y, dz = stand.z - target.z;
        closestSq = Math.min(closestSq, dx * dx + dy * dy + dz * dz);
    }

    /** Where the player is stuck, the move it was trying, what blocks it, and how close it got. */
    private String stuckReport(World world, GridPathfinder.Terrain terrain, Pos stand, Goal goal) {
        StringBuilder report = new StringBuilder("Stuck at ").append(stand);
        Move move = path.isEmpty() ? lastStuck : new Move(stand, path.peekFirst());
        if (move != null) {
            report.append(" moving to ")
                .append(move.to);
            String blocker = blocker(world, terrain, move.from, move.to);
            if (blocker != null) report.append("; blocked by ")
                .append(blocker);
        }
        report.append("; closest approach ");
        if (closestSq == Double.MAX_VALUE) report.append("unknown");
        else report.append(String.format(Locale.ROOT, "%.1f", Math.sqrt(closestSq)))
            .append(" blocks");
        return report.append(" from ")
            .append(goal.target())
            .toString();
    }

    /** The first solid cell in the way of a move, or the missing floor under its destination. */
    private static String blocker(World world, GridPathfinder.Terrain terrain, Pos from, Pos to) {
        List<Pos> cells = new ArrayList<Pos>();
        cells.add(to);
        cells.add(new Pos(to.x, to.y + 1, to.z));
        if (to.y > from.y) cells.add(new Pos(from.x, from.y + 2, from.z));
        for (Pos cell : cells) {
            if (!terrain.isPassable(cell.x, cell.y, cell.z))
                return blockName(world, cell.x, cell.y, cell.z) + " at " + cell;
        }
        if (GridPathfinder.canStand(terrain, to) || GridPathfinder.canHold(terrain, to)) return null;
        return "no floor under " + to + " (" + blockName(world, to.x, to.y - 1, to.z) + ")";
    }

    private static String distance(Pos a, Pos b) {
        double dx = a.x - b.x, dy = a.y - b.y, dz = a.z - b.z;
        return String.format(Locale.ROOT, "%.1f", Math.sqrt(dx * dx + dy * dy + dz * dz));
    }

    private Step fail(String message) {
        failure = message;
        path.clear();
        search = null;
        return Step.FAILED;
    }

    /**
     * Ladder and water nodes need the feet within half a block, or the player lets go of a rung or floats past before
     * reaching it.
     */
    private static boolean reachedNode(EntityPlayer player, GridPathfinder.Terrain terrain, Pos node) {
        double dx = player.posX - (node.x + 0.5D);
        double dz = player.posZ - (node.z + 0.5D);
        double tolerance = terrain.isClimbable(node.x, node.y, node.z) || terrain.isWater(node.x, node.y, node.z)
            ? 0.49D
            : 1.0D;
        return dx * dx + dz * dz <= NODE_REACHED_SQ && Math.abs(feetY(player) - node.y) < tolerance;
    }

    /** A closed door, gate or trapdoor in the feet or head cell of a node. */
    private static Pos closedOpenable(GridPathfinder.Terrain terrain, Pos node) {
        if (terrain.isOpenable(node.x, node.y, node.z)) return node;
        if (terrain.isOpenable(node.x, node.y + 1, node.z)) return new Pos(node.x, node.y + 1, node.z);
        return null;
    }

    /** Looks at a door, gate or trapdoor and right-clicks it once. */
    private static void open(World world, EntityPlayer player, Pos cell) {
        stopHorizontal(player);
        double dx = cell.x + 0.5D - player.posX;
        double dy = cell.y + 0.5D - (feetY(player) + GridPathfinder.EYE_HEIGHT);
        double dz = cell.z + 0.5D - player.posZ;
        player.rotationYaw = (float) (Math.atan2(dz, dx) * 180.0D / Math.PI) - 90.0F;
        player.rotationPitch = (float) (-Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)) * 180.0D / Math.PI);
        // The face toward the player: 0 down, 1 up, 2 north, 3 south, 4 west, 5 east.
        int side;
        if (Math.abs(dx) >= Math.abs(dz) && Math.abs(dx) >= Math.abs(dy)) side = dx > 0 ? 4 : 5;
        else if (Math.abs(dz) >= Math.abs(dy)) side = dz > 0 ? 2 : 3;
        else side = dy > 0 ? 0 : 1;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.playerController == null) return;
        mc.playerController.onPlayerRightClick(
            player,
            world,
            player.getCurrentEquippedItem(),
            cell.x,
            cell.y,
            cell.z,
            side,
            Vec3.createVectorHelper(cell.x + 0.5D, cell.y + 0.5D, cell.z + 0.5D));
        player.swingItem();
    }

    /** The standable cell within two blocks closest to the player's feet. */
    private static Pos nearestStand(GridPathfinder.Terrain terrain, EntityPlayer player) {
        double feet = feetY(player);
        int px = MathHelper.floor_double(player.posX);
        int py = MathHelper.floor_double(feet + 0.01D);
        int pz = MathHelper.floor_double(player.posZ);
        Pos best = null;
        double bestSq = Double.MAX_VALUE;
        for (int dx = -2; dx <= 2; dx++) for (int dy = -2; dy <= 2; dy++) for (int dz = -2; dz <= 2; dz++) {
            Pos cell = new Pos(px + dx, py + dy, pz + dz);
            if (!GridPathfinder.canStand(terrain, cell)) continue;
            double ex = cell.x + 0.5D - player.posX, ey = cell.y - feet, ez = cell.z + 0.5D - player.posZ;
            double sq = ex * ex + ey * ey + ez * ez;
            if (sq < bestSq) {
                bestSq = sq;
                best = cell;
            }
        }
        return best;
    }

    /**
     * Pushes the player toward a node. On a ladder or in water it climbs or swims to the node's height and holds there;
     * centred on the node's column it stops pushing sideways, which vanilla would turn into a climb. On land it jumps
     * for a node above it.
     */
    private static void steer(EntityPlayer player, Pos next, Pos stand) {
        double feet = feetY(player);
        double dx = next.x + 0.5D - player.posX;
        double dz = next.z + 0.5D - player.posZ;
        double distance = Math.sqrt(dx * dx + dz * dz);
        boolean holding = player.isOnLadder() || player.isInWater();
        if (holding && distance * distance <= NODE_REACHED_SQ) stopHorizontal(player);
        else if (distance > 0.0001D) {
            double speed = Math.min(WALK_SPEED, distance);
            player.motionX = dx / distance * speed;
            player.motionZ = dz / distance * speed;
            player.rotationYaw = (float) (Math.atan2(dz, dx) * 180.0D / Math.PI) - 90.0F;
        }
        int level = stand != null ? stand.y : MathHelper.floor_double(feet + 0.01D);
        if (holding) player.motionY = ladderSpeed(feet, next.y);
        else if (next.y > level && player.onGround) player.motionY = 0.42D;
    }

    /**
     * Vertical speed on a ladder or in water toward a node: climb while the feet are below it, descend while they are
     * clearly above it, otherwise hold. The feet's exact height counts, since they can be most of a block above a node
     * in its cell.
     */
    static double ladderSpeed(double feet, int nodeY) {
        if (feet < nodeY) return LADDER_CLIMB_SPEED;
        return feet > nodeY + LADDER_HOLD_BAND ? LADDER_DESCENT_SPEED : 0.0D;
    }

    private static void stopHorizontal(EntityPlayer player) {
        player.motionX = 0.0D;
        player.motionZ = 0.0D;
    }

    /**
     * Height of the player's feet. In 1.7.10 the client's own player has posY at eye level (feet + yOffset), so posY
     * cannot be used for block positions.
     */
    public static double feetY(EntityPlayer player) {
        return player.boundingBox.minY;
    }

    /** Where the player is and what its feet are in and above, so a stand failure can be acted on. */
    private static String whereStanding(World world, EntityPlayer player) {
        int x = MathHelper.floor_double(player.posX);
        int y = MathHelper.floor_double(feetY(player) + 0.01D);
        int z = MathHelper.floor_double(player.posZ);
        return " at " + x
            + ","
            + y
            + ","
            + z
            + " (feet in "
            + blockName(world, x, y, z)
            + ", above "
            + blockName(world, x, y - 1, z)
            + ")";
    }

    private static boolean isUnloaded(World world, Pos p) {
        return world.getChunkFromBlockCoords(p.x, p.z)
            .isEmpty();
    }

    private static String blockName(World world, int x, int y, int z) {
        Object name = Block.blockRegistry.getNameForObject(world.getBlock(x, y, z));
        return name + ":" + world.getBlockMetadata(x, y, z);
    }

    public static Pos standPosition(World world, EntityPlayer player) {
        Pos raw = new Pos(
            MathHelper.floor_double(player.posX),
            MathHelper.floor_double(feetY(player) + 0.01D),
            MathHelper.floor_double(player.posZ));
        GridPathfinder.Terrain terrain = terrain(world);
        if (GridPathfinder.canStand(terrain, raw)) return raw;
        if (GridPathfinder.canHold(terrain, raw)) return raw;
        if (!player.onGround) return null;
        // Standing on a slab or similar partial block puts the feet inside the block's cell, and a player overhanging
        // an edge is held up by the floor under a corner of its bounding box rather than under its centre.
        double half = player.width / 2.0D;
        for (int dy = 1; dy >= 0; dy--) {
            for (int corner = dy == 1 ? -1 : 0; corner < 4; corner++) {
                Pos cell = corner < 0 ? new Pos(raw.x, raw.y + dy, raw.z)
                    : new Pos(
                        MathHelper.floor_double(player.posX + ((corner & 1) == 0 ? -half : half)),
                        raw.y + dy,
                        MathHelper.floor_double(player.posZ + ((corner & 2) == 0 ? -half : half)));
                if (GridPathfinder.canStand(terrain, cell)) return cell;
            }
        }
        return null;
    }

    public static GridPathfinder.Terrain terrain(final World world) {
        return new GridPathfinder.Terrain() {

            @Override
            public boolean isPassable(int x, int y, int z) {
                if (y < 0 || y > 255) return y > 255;
                Block block = world.getBlock(x, y, z);
                if (block == null || block.isAir(world, x, y, z)) return true;
                // A trapdoor reports the reverse of its open state here (mobs walk over closed ones), so doors,
                // gates and trapdoors are asked directly.
                if (isOpenableType(block)) return isOpen(block, world, x, y, z);
                Material material = block.getMaterial();
                if (material == Material.lava || material == Material.fire
                    || material == Material.cactus
                    || material == Material.web) return false;
                // Block.getBlocksMovement returns true when entities can pass through the block.
                return block.getBlocksMovement(world, x, y, z);
            }

            @Override
            public boolean isFloor(int x, int y, int z) {
                if (y < 0 || y > 255) return false;
                Block block = world.getBlock(x, y, z);
                if (block == null || block.isAir(world, x, y, z)) return false;
                Material material = block.getMaterial();
                if (material.isLiquid() || material == Material.fire || material == Material.cactus) return false;
                // A ladder's thin box is climbed and a door's is too thin to stand on. A player sinks into a passable
                // block with a box (lily pad, carpet) and stands in its cell instead, see isLowFloor.
                if (block instanceof BlockDoor || isLadder(block, world, x, y, z) || isPassable(x, y, z)) return false;
                // The collision box is what holds the player up: quicksand has a solid material but none, so the player
                // sinks through it and suffocates. A fence or wall rises half a block above its cell, which is too
                // high to step onto.
                double top = collisionTop(world, block, x, y, z);
                return !Double.isNaN(top) && top <= y + 1.001D;
            }

            @Override
            public boolean isLowFloor(int x, int y, int z) {
                if (y < 0 || y > 255) return false;
                Block block = world.getBlock(x, y, z);
                if (block == null || block.isAir(world, x, y, z) || !isPassable(x, y, z)) return false;
                double top = collisionTop(world, block, x, y, z);
                return !Double.isNaN(top) && top < y + 0.999D;
            }

            @Override
            public boolean isClimbable(int x, int y, int z) {
                if (y < 0 || y > 255) return false;
                Block block = world.getBlock(x, y, z);
                return block != null && isLadder(block, world, x, y, z);
            }

            @Override
            public boolean isWater(int x, int y, int z) {
                if (y < 0 || y > 255) return false;
                Block block = world.getBlock(x, y, z);
                return block != null && block.getMaterial() == Material.water;
            }

            @Override
            public boolean isOpenable(int x, int y, int z) {
                if (y < 0 || y > 255) return false;
                Block block = world.getBlock(x, y, z);
                return block != null && isOpenableType(block)
                    && block.getMaterial() != Material.iron
                    && !isOpen(block, world, x, y, z);
            }

            @Override
            public boolean isHazard(int x, int y, int z) {
                if (y < 0 || y > 255) return false;
                Block block = world.getBlock(x, y, z);
                if (block == null || block.isAir(world, x, y, z) || !reactsToContact(block)) return false;
                // Only a block the body can overlap touches the player; a full cube's hook never fires.
                AxisAlignedBB box = block.getCollisionBoundingBoxFromPool(world, x, y, z);
                return box == null || box.minX > x
                    || box.minY > y
                    || box.minZ > z
                    || box.maxX < x + 1
                    || box.maxY < y + 1
                    || box.maxZ < z + 1;
            }
        };
    }

    private static boolean isOpenableType(Block block) {
        return block instanceof BlockDoor || block instanceof BlockFenceGate || block instanceof BlockTrapDoor;
    }

    private static boolean isOpen(Block block, World world, int x, int y, int z) {
        if (block instanceof BlockDoor) return ((BlockDoor) block).func_150015_f(world, x, y, z);
        int meta = world.getBlockMetadata(x, y, z);
        if (block instanceof BlockTrapDoor) return BlockTrapDoor.func_150118_d(meta);
        return BlockFenceGate.isFenceGateOpen(meta);
    }

    /**
     * Top of the block's collision boxes, or NaN when it has none. Asks for every box, since fences, walls and many
     * modded blocks report only part of their shape from getCollisionBoundingBoxFromPool.
     */
    private static double collisionTop(World world, Block block, int x, int y, int z) {
        List<AxisAlignedBB> boxes = new ArrayList<AxisAlignedBB>();
        AxisAlignedBB mask = AxisAlignedBB
            .getBoundingBox(x - 0.01D, y - 0.01D, z - 0.01D, x + 1.01D, y + 2.0D, z + 1.01D);
        try {
            // No entity is colliding; a mod that needs one throws, and its plain box is used instead.
            block.addCollisionBoxesToList(world, x, y, z, mask, boxes, null);
        } catch (RuntimeException ex) {
            boxes.clear();
            AxisAlignedBB box = block.getCollisionBoundingBoxFromPool(world, x, y, z);
            if (box != null) boxes.add(box);
        }
        double top = Double.NaN;
        for (AxisAlignedBB box : boxes) if (Double.isNaN(top) || box.maxY > top) top = box.maxY;
        return top;
    }

    /** Ladders and vines; asked without an entity, which a mod's override might not expect. */
    private static boolean isLadder(Block block, World world, int x, int y, int z) {
        try {
            return block.isLadder(world, x, y, z, null);
        } catch (RuntimeException ex) {
            return false;
        }
    }

    private static final Map<Class<?>, Boolean> CONTACT_HOOKS = new HashMap<Class<?>, Boolean>();

    /**
     * True when the block's class overrides the contact hooks (onEntityCollidedWithBlock, onEntityWalking), which is
     * how vanilla and modded blocks hurt, slow, or trap entities inside them: fire, cobwebs, portals, thorny or
     * poisonous plants, mud. Pressure plates and tripwires match too, which is harmless.
     */
    static synchronized boolean reactsToContact(Block block) {
        Boolean known = CONTACT_HOOKS.get(block.getClass());
        if (known != null) return known.booleanValue();
        boolean reacts = false;
        for (Class<?> type = block.getClass(); type != null && type != Block.class
            && !reacts; type = type.getSuperclass()) {
            for (Method method : type.getDeclaredMethods()) {
                Class<?>[] parameters = method.getParameterTypes();
                if (method.getReturnType() == void.class && parameters.length == 5
                    && parameters[0] == World.class
                    && parameters[1] == int.class
                    && parameters[2] == int.class
                    && parameters[3] == int.class
                    && parameters[4] == Entity.class) {
                    reacts = true;
                    break;
                }
            }
        }
        CONTACT_HOOKS.put(block.getClass(), Boolean.valueOf(reacts));
        return reacts;
    }
}
