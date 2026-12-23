package dev.nottambok.gtnhaibot.client.build;

import java.security.SecureRandom;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import dev.nottambok.gtnhaibot.client.navigation.GridPathfinder.Pos;

/**
 * The plans laid out since the game started, by id, with what the player decided and what the bot has built of each.
 * Building names a plan by its id and never takes one from the companion. The oldest go when there are too many, except
 * those with an unfinished build.
 *
 * <p>
 * Only {@link #approve} approves a plan, and it takes the code {@link #review} made up. The code is only printed in the
 * player's own chat window and sent to neither the companion nor the server: a server message can carry a link that
 * runs a client command when clicked, so the command alone would not prove that the player read the plan.
 */
public final class BuildPlans {

    private static final int MAX_PLANS = 8;

    private static final class Entry {

        private final BuildPlan plan;
        /** Where the bot has put blocks of the plan. */
        private final Set<Pos> placed = new HashSet<Pos>();
        private boolean approved;
        /** What confirms the plan once the player has been shown it, or null. */
        private String code;
        /** What a build that stopped part way left in the world, or null. */
        private String unfinished;

        private Entry(BuildPlan plan) {
            this.plan = plan;
        }
    }

    private final Map<String, Entry> plans = new LinkedHashMap<String, Entry>();
    private final SecureRandom random = new SecureRandom();

    public synchronized void put(BuildPlan plan) {
        Iterator<Entry> oldest = plans.values()
            .iterator();
        while (plans.size() >= MAX_PLANS && oldest.hasNext()) if (oldest.next().unfinished == null) oldest.remove();
        plans.put(plan.id, new Entry(plan));
    }

    public synchronized BuildPlan get(String id) {
        Entry entry = plans.get(id);
        return entry == null ? null : entry.plan;
    }

    /** Starts the player's review of a plan: the code that approves it, or null when there is no such plan. */
    public synchronized String review(String id) {
        Entry entry = plans.get(id);
        return entry == null ? null : (entry.code = String.valueOf(1000 + random.nextInt(9000)));
    }

    /** Approves the plan if the code is the one of its last review. A wrong code takes a new review. */
    public synchronized boolean approve(String id, String code) {
        Entry entry = plans.get(id);
        if (entry == null || entry.code == null) return false;
        boolean right = entry.code.equals(code);
        entry.code = null;
        entry.approved |= right;
        return right;
    }

    /** Why the plan may not be built, or null when the player has approved it. */
    public synchronized String refusal(String id) {
        Entry entry = plans.get(id);
        if (entry == null) return "There is no build plan " + id
            + "; plans are lost when the game restarts or joins another server, so lay it out again";
        return entry.approved ? null
            : "The player has not approved plan " + id
                + ": they must type /gtnhbot approve "
                + id
                + " in the game's chat, read the plan there, and confirm it as it says";
    }

    /** Where the bot has put blocks of the plan; the builder keeps it up to date. */
    public synchronized Set<Pos> placed(String id) {
        return plans.get(id).placed;
    }

    /** Notes what a build stopped now would leave behind, or null for nothing. */
    public synchronized void setUnfinished(String id, String what) {
        Entry entry = plans.get(id);
        if (entry != null) entry.unfinished = what;
    }

    /** What the unfinished builds left in the world, or null when there are none. */
    public synchronized String unfinished() {
        StringBuilder text = new StringBuilder();
        for (Entry entry : plans.values()) if (entry.unfinished != null) text.append(text.length() == 0 ? "" : "; ")
            .append(entry.unfinished);
        return text.length() == 0 ? null : text.toString();
    }

    public synchronized void clear() {
        plans.clear();
    }
}
