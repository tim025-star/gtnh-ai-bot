package dev.nottambok.gtnhaibot.client.build;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Collections;

import org.junit.jupiter.api.Test;

import dev.nottambok.gtnhaibot.client.crafting.StackKey;

class BuildPlansTest {

    private final BuildPlans plans = new BuildPlans();

    private void add(String id) {
        plans.put(
            new BuildPlan(
                id,
                0,
                0,
                64,
                0,
                4,
                66,
                4,
                Collections.<Placement>emptyList(),
                Collections.<StackKey, Integer>emptyMap(),
                Collections.<String>emptyList(),
                Collections.<Station>emptyList(),
                ""));
    }

    @Test
    void refusesAPlanUntilThePlayerConfirmsItWithTheCodeOfItsReview() {
        add("p1");
        add("p2");
        String refusal = plans.refusal("p1");
        assertTrue(refusal.contains("/gtnhbot approve p1"), refusal);
        assertFalse(plans.approve("p1", null));
        assertFalse(plans.approve("p1", "confirm"));

        String code = plans.review("p1");
        assertFalse(plans.approve("p1", "confirm"));
        // A wrong code uses the review up, so codes cannot be tried one after another.
        assertFalse(plans.approve("p1", code));
        assertNotNull(plans.refusal("p1"));

        assertTrue(plans.approve("p1", plans.review("p1")));
        assertNull(plans.refusal("p1"));
        assertNotNull(plans.refusal("p2"));
    }

    @Test
    void neverForgetsAPlanWithAnUnfinishedBuild() {
        add("started");
        plans.setUnfinished("started", "built 1 of 2");
        for (int i = 0; i < 20; i++) add("p" + i);
        assertNotNull(plans.get("started"));
        assertNull(plans.get("p0"));
        assertNotNull(plans.get("p19"));
    }
}
