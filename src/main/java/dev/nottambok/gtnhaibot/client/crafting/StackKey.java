package dev.nottambok.gtnhaibot.client.crafting;

public final class StackKey {

    public static final int WILDCARD_DAMAGE = 32767;

    private final String itemId;
    private final int damage;
    private final String nbt;

    public StackKey(String itemId, int damage, String nbt) {
        if (itemId == null || itemId.trim()
            .length() == 0) throw new IllegalArgumentException("itemId is required");
        this.itemId = itemId.trim();
        this.damage = damage;
        this.nbt = nbt == null ? "" : nbt;
    }

    /**
     * Parses an item request: a registry id, optionally followed by {@code @damage} to name one variant, as GregTech
     * parts all share a handful of item ids. Without a damage value every variant matches.
     */
    public static StackKey parse(String query) {
        String trimmed = query == null ? "" : query.trim();
        int at = trimmed.lastIndexOf('@');
        if (at > 0 && at < trimmed.length() - 1) {
            try {
                return new StackKey(trimmed.substring(0, at), Integer.parseInt(trimmed.substring(at + 1)), "");
            } catch (NumberFormatException ignored) {}
        }
        return new StackKey(trimmed, WILDCARD_DAMAGE, "");
    }

    /**
     * Parses {@link #canonical()}: {@code itemId@damage}, optionally followed by {@code #nbt}. Null for anything else.
     */
    public static StackKey parseCanonical(String canonical) {
        int at = canonical == null ? -1 : canonical.indexOf('@');
        if (at < 1) return null;
        int hash = canonical.indexOf('#', at);
        String damage = hash < 0 ? canonical.substring(at + 1) : canonical.substring(at + 1, hash);
        try {
            int value = Integer.parseInt(damage);
            if (value < Short.MIN_VALUE || value > Short.MAX_VALUE) return null;
            return new StackKey(canonical.substring(0, at), value, hash < 0 ? "" : canonical.substring(hash + 1));
        } catch (RuntimeException malformed) {
            return null;
        }
    }

    public String getItemId() {
        return itemId;
    }

    public int getDamage() {
        return damage;
    }

    public String getNbt() {
        return nbt;
    }

    public boolean matches(StackKey actual) {
        if (actual == null || !itemId.equals(actual.itemId)) return false;
        if (damage != WILDCARD_DAMAGE && actual.damage != WILDCARD_DAMAGE && damage != actual.damage) return false;
        return nbt.length() == 0 || nbt.equals(actual.nbt);
    }

    public String canonical() {
        return itemId + "@" + damage + (nbt.length() == 0 ? "" : "#" + nbt);
    }

    @Override
    public boolean equals(Object other) {
        if (!(other instanceof StackKey)) return false;
        StackKey key = (StackKey) other;
        return damage == key.damage && itemId.equals(key.itemId) && nbt.equals(key.nbt);
    }

    @Override
    public int hashCode() {
        int result = itemId.hashCode();
        result = 31 * result + damage;
        result = 31 * result + nbt.hashCode();
        return result;
    }

    @Override
    public String toString() {
        return canonical();
    }
}
