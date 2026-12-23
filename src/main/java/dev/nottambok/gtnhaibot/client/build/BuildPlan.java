package dev.nottambok.gtnhaibot.client.build;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import dev.nottambok.gtnhaibot.client.crafting.StackKey;

/**
 * A line the bot has laid out and may build once the player approves it: where it goes, every placement in the order
 * the bot puts them in, and what it needs. Building places blocks only into air inside the area, so the plan's area is
 * also the hard boundary of what the bot may touch.
 */
public final class BuildPlan {

    static final String PART = " | ";

    public final String id;
    /** The dimension the area is in. */
    public final int dimension;
    /** The inclusive box the bot may place into; every placement lies inside it. */
    public final int minX, minY, minZ, maxX, maxY, maxZ;
    /** In build order: machines before their covers, cables and the generator's connection last. */
    public final List<Placement> placements;
    /** Every item the placements use, with how many. */
    public final Map<StackKey, Integer> materials;
    /** Things the player should know, such as what the plan leaves out or what to fill by hand. */
    public final List<String> notes;
    /** Where the line takes in what it uses and puts out what it makes. */
    public final List<Station> stations;
    /** The plan's whole description, as the player is shown it for approval, in parts joined with {@link #PART}. */
    public final String summary;

    public BuildPlan(String id, int dimension, int minX, int minY, int minZ, int maxX, int maxY, int maxZ,
        List<Placement> placements, Map<StackKey, Integer> materials, List<String> notes, List<Station> stations,
        String summary) {
        this.id = id;
        this.dimension = dimension;
        this.minX = Math.min(minX, maxX);
        this.minY = Math.min(minY, maxY);
        this.minZ = Math.min(minZ, maxZ);
        this.maxX = Math.max(minX, maxX);
        this.maxY = Math.max(minY, maxY);
        this.maxZ = Math.max(minZ, maxZ);
        for (Placement placement : placements) if (!contains(placement.x, placement.y, placement.z))
            throw new IllegalArgumentException("placement outside the area: " + placement.purpose);
        this.placements = Collections.unmodifiableList(new ArrayList<Placement>(placements));
        this.materials = Collections.unmodifiableMap(new LinkedHashMap<StackKey, Integer>(materials));
        this.notes = Collections.unmodifiableList(new ArrayList<String>(notes));
        this.stations = Collections.unmodifiableList(new ArrayList<Station>(stations));
        this.summary = summary == null ? "" : summary;
    }

    /** The summary's parts, one for each line of chat. */
    public String[] lines() {
        return summary.split(Pattern.quote(PART));
    }

    /** As much of the summary as fits, in whole parts. */
    public String brief(int maxLength) {
        if (summary.length() <= maxLength) return summary;
        String cut = PART + "truncated; the player sees all of it when reviewing the plan";
        return summary.substring(0, Math.max(0, summary.lastIndexOf(PART, maxLength - cut.length()))) + cut;
    }

    public boolean contains(int x, int y, int z) {
        return x >= minX && x <= maxX && y >= minY && y <= maxY && z >= minZ && z <= maxZ;
    }
}
