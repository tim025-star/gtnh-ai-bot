package dev.nottambok.gtnhaibot.client.power;

/**
 * The fuel-burning generators the planner can propose, with the rules GTNH 5.09.51 applies to them. A basic generator
 * (MTEBasicGenerator) puts out one amp of its tier's voltage and turns one litre of fuel into fuelValue * efficiency /
 * 100 EU, rounded down, where fuelValue is the special value of the fuel's recipe in the generator's fuel map. The
 * efficiencies are those GregTech registers each tier with.
 */
public enum GeneratorType {

    /** MTEDieselGenerator, registered at 95/90/85 % for LV to HV. */
    COMBUSTION("Combustion Generator", "gt.recipe.dieselgeneratorfuel", 0, 95, 90, 85),
    /** MTEGasTurbine, registered at 95/90/85/60/50 % for LV to IV. */
    GAS_TURBINE("Gas Turbine", "gt.recipe.gasturbinefuel", 0, 95, 90, 85, 60, 50),
    /** GT++ MTESemiFluidGenerator, 100 - 5 * tier % for LV to IV. */
    SEMIFLUID("Semifluid Generator", "gtpp.recipe.semifluidgeneratorfuels", 0, 95, 90, 85, 80, 75),
    /**
     * MTESteamTurbine burns any steam with no fuel map: each operation takes 6 + tier litres and gives 3 EU, so 600 /
     * (6 + tier) % of GregTech's nominal 2 litres per EU.
     */
    STEAM_TURBINE("Steam Turbine", null, 0, 600 / 7, 600 / 8, 600 / 9),
    /**
     * MTEDieselEngine: an EV multiblock that, once warmed up, puts out 2048 EU/t burning 2048 / fuelValue litres a tick
     * in integer division, so a fuel worth more than 2048 EU per litre fails, and one litre of lubricant every 72
     * ticks.
     * It burns that every tick whatever the load: onRunningTick drops what its dynamo hatches do not take. Two litres
     * of oxygen a tick raise its efficiency cap to 300% for 4096 / fuelValue litres a tick and two of lubricant.
     */
    LARGE_COMBUSTION_ENGINE("Large Combustion Engine", "gt.recipe.dieselgeneratorfuel", 0, 0, 0, 0, 100);

    /** What MTEDieselEngine.getNominalOutput returns. */
    static final int ENGINE_OUTPUT = 2048;
    /** Steam is the one fuel a steam turbine burns. */
    public static final String STEAM = "steam";

    private final String label;
    private final String fuelMap;
    /** Percent by tier; 0 where GregTech has no such generator. */
    private final int[] efficiency;

    GeneratorType(String label, String fuelMap, int... efficiency) {
        this.label = label;
        this.fuelMap = fuelMap;
        this.efficiency = efficiency;
    }

    public String label() {
        return label;
    }

    /** The recipe map whose recipes list this generator's fuels, or null for steam. */
    public String fuelMap() {
        return fuelMap;
    }

    public boolean hasTier(int tier) {
        return tier >= 0 && tier < efficiency.length && efficiency[tier] > 0;
    }

    /** The efficiency in percent GregTech registers the tier with, or 0. */
    public int efficiency(int tier) {
        return hasTier(tier) ? efficiency[tier] : 0;
    }

    /** EU/t one generator of the tier puts out at most. */
    public long output(int tier) {
        return this == LARGE_COMBUSTION_ENGINE ? ENGINE_OUTPUT : PowerTiers.voltage(tier);
    }

    /** Generators of the tier the EU/t takes. */
    public int count(long euPerTick, int tier) {
        return (int) ((euPerTick + output(tier) - 1) / output(tier));
    }

    /**
     * EU one litre of the fuel gives in a generator of this type and tier running at the efficiency, or 0 when it does
     * not burn it.
     *
     * @param fuelValue the special value of the fuel's recipe in {@link #fuelMap()}; ignored for steam
     */
    public double euPerLitre(int tier, int fuelValue, int efficiency) {
        if (this == STEAM_TURBINE) return 3.0D / (6 + tier);
        if (fuelValue <= 0) return 0.0D;
        if (this == LARGE_COMBUSTION_ENGINE) {
            int litres = ENGINE_OUTPUT / fuelValue;
            return litres > 0 ? (double) ENGINE_OUTPUT / litres : 0.0D;
        }
        return (long) fuelValue * efficiency / 100L;
    }

    /**
     * Litres a tick the generators the EU/t takes burn, or 0 when they do not burn the fuel: a basic generator burns
     * only what its buffer has room for, an engine its full rate.
     */
    public double litresPerTick(long euPerTick, int tier, int fuelValue, int efficiency) {
        double perLitre = euPerLitre(tier, fuelValue, efficiency);
        if (perLitre <= 0.0D) return 0.0D;
        return this == LARGE_COMBUSTION_ENGINE ? (double) count(euPerTick, tier) * (ENGINE_OUTPUT / fuelValue)
            : euPerTick / perLitre;
    }
}
