package dev.nottambok.gtnhaibot.client.build;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import dev.nottambok.gtnhaibot.client.crafting.Fluids;
import dev.nottambok.gtnhaibot.client.crafting.StackKey;

/** A buffer, chest or tank where a line takes in what it uses or puts out what it makes. */
public final class Station {

    public enum Role {
        INPUT,
        /** The generators' fuel, whose rate is that at full load. */
        FUEL,
        OUTPUT
    }

    public final Role role;
    public final int x, y, z;
    /** The items, or the one fluid, that pass through it, with how many or how many litres a minute. */
    public final Map<StackKey, Double> perMinute;

    public Station(Role role, int x, int y, int z, Map<StackKey, Double> perMinute) {
        if (role == null || perMinute.isEmpty()) throw new IllegalArgumentException("role and contents required");
        this.role = role;
        this.x = x;
        this.y = y;
        this.z = z;
        this.perMinute = Collections.unmodifiableMap(new LinkedHashMap<StackKey, Double>(perMinute));
    }

    Station at(int x, int y, int z) {
        return new Station(role, x, y, z, perMinute);
    }

    /** The fluid of a tank, or null for items. */
    String fluid() {
        return Fluids.fluidOf(
            perMinute.keySet()
                .iterator()
                .next());
    }

    boolean carries(StackKey item) {
        for (StackKey key : perMinute.keySet()) if (key.matches(item)) return true;
        return false;
    }
}
