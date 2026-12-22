package dev.nottambok.gtnhaibot.client.power;

import java.util.Locale;

/**
 * GregTech voltage tiers as GTValues.V and VN define them: each tier carries four times the voltage of the one below.
 * A machine fed more than its own tier's voltage explodes (BaseMetaTileEntity.injectEnergyUnits), so a line is powered
 * at exactly its tier or through a transformer; one amp is one packet of that voltage per tick.
 */
public final class PowerTiers {

    private static final String[] NAMES = { "ULV", "LV", "MV", "HV", "EV", "IV", "LuV", "ZPM", "UV", "UHV", "UEV",
        "UIV", "UMV", "UXV", "MAX" };
    /** GTValues.V caps the last tier just below Integer.MAX_VALUE. */
    private static final long MAX_VOLTAGE = 2147483640L;

    private PowerTiers() {}

    public static long voltage(int tier) {
        if (tier < 0 || tier >= NAMES.length) throw new IllegalArgumentException("no voltage tier " + tier);
        return tier == NAMES.length - 1 ? MAX_VOLTAGE : 8L << (2 * tier);
    }

    public static String name(int tier) {
        return tier >= 0 && tier < NAMES.length ? NAMES[tier] : "tier " + tier;
    }

    /** The tier named (LV, mv) or whose voltage is given (32), or -1. */
    public static int parse(String text) {
        if (text == null) return -1;
        String trimmed = text.trim();
        for (int tier = 0; tier < NAMES.length; tier++) if (NAMES[tier].equalsIgnoreCase(trimmed)) return tier;
        try {
            long volts = Long.parseLong(
                trimmed.toUpperCase(Locale.ROOT)
                    .replace("V", ""));
            for (int tier = 0; tier < NAMES.length; tier++) if (voltage(tier) == volts) return tier;
        } catch (NumberFormatException ignored) {}
        return -1;
    }

    /** "LV (32 V)". */
    public static String describe(int tier) {
        return name(tier) + " (" + voltage(tier) + " V)";
    }
}
