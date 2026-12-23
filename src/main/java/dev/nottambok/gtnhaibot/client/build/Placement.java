package dev.nottambok.gtnhaibot.client.build;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import dev.nottambok.gtnhaibot.client.crafting.StackKey;

/**
 * One thing the bot puts into the world while building a line: a block placed into empty air, or a cover put on a side
 * of a block the plan placed earlier. Sides and facings are ForgeDirection ordinals: 0 down, 1 up, 2 north (-z), 3
 * south
 * (+z), 4 west (-x), 5 east (+x).
 */
public final class Placement {

    /** What the placement is, which decides how the bot puts it in and checks it. */
    public enum Kind {
        /** A GregTech processing machine or multiblock part. */
        MACHINE,
        /** A generator, boiler, or anything else that makes power. */
        GENERATOR,
        /** A transformer, battery buffer, or other power part between generators and machines. */
        POWER_PART,
        /** A cable or wire. */
        CABLE,
        /** An item pipe. */
        ITEM_PIPE,
        /** A fluid pipe. */
        FLUID_PIPE,
        /** A cover, such as a conveyor or pump module, put on {@link #side} of the block at the position. */
        COVER,
        /** A tank, chest, or other storage block. */
        STORAGE,
        /** Any other block, such as a casing of a multiblock. */
        OTHER
    }

    public final Kind kind;
    /** The block item placed, or the cover item applied. */
    public final StackKey item;
    public final int x, y, z;
    /** The face a block's front must point to, or -1 when it does not matter. */
    public final int facing;
    /** The face a GregTech machine outputs to, set with a wrench after placing; -1 to leave it as placed. */
    public final int outputSide;
    /** For a cover, the side of the block at x, y, z it goes on; -1 otherwise. */
    public final int side;
    /**
     * Machine settings to apply once placed, by the setting ids of GregTechMachines.Setting (such as itemAutoOutput),
     * in order.
     */
    public final Map<String, Boolean> settings;
    /** Why it is there, for progress text, such as "step #2 Basic Macerator 1 of 3". */
    public final String purpose;

    public Placement(Kind kind, StackKey item, int x, int y, int z, int facing, int outputSide, int side,
        Map<String, Boolean> settings, String purpose) {
        if (kind == null || item == null) throw new IllegalArgumentException("kind and item required");
        this.kind = kind;
        this.item = item;
        this.x = x;
        this.y = y;
        this.z = z;
        this.facing = facing;
        this.outputSide = outputSide;
        this.side = side;
        this.settings = settings == null ? Collections.<String, Boolean>emptyMap()
            : Collections.unmodifiableMap(new LinkedHashMap<String, Boolean>(settings));
        this.purpose = purpose == null ? "" : purpose;
    }
}
