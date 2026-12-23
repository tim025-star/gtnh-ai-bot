package dev.nottambok.gtnhaibot.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonObject;

class BotControlServerTest {

    @Test
    void repeatingAnImmediateActionDoesNotExecuteItAgain() {
        final int[] selections = { 0 };
        ClientBotController controller = new ClientBotController() {

            @Override
            public synchronized String holdItem(String item) {
                selections[0]++;
                return "HELD " + item;
            }
        };
        BotControlServer server = new BotControlServer(
            controller,
            new PairingManager("01234567890123456789012345678901"));
        JsonObject action = new JsonObject();
        action.addProperty("type", "selectItem");
        action.addProperty("item", "minecraft:stick");

        String first = server.executeAction("12345678-abcd", action);
        String repeated = server.executeAction("12345678-abcd", action);

        assertEquals(first, repeated);
        assertEquals(1, selections[0]);
    }

    @Test
    void doesNotTruncateFractionalCoordinatesIntoAnotherAction() {
        BotControlServer server = new BotControlServer(
            new ClientBotController(),
            new PairingManager("01234567890123456789012345678901"));
        JsonObject action = new JsonObject();
        action.addProperty("type", "goto");
        action.addProperty("x", 1.5);
        action.addProperty("y", 64);
        action.addProperty("z", 1);

        assertThrows(IllegalArgumentException.class, () -> server.executeAction("12345678-abcd", action));
    }

    @Test
    void configuresOnlyWhitelistedMachineSettings() {
        ClientBotController controller = new ClientBotController();
        BotControlServer server = new BotControlServer(
            controller,
            new PairingManager("01234567890123456789012345678901"));
        JsonObject action = new JsonObject();
        action.addProperty("type", "configure");
        action.addProperty("x", 752);
        action.addProperty("y", 54);
        action.addProperty("z", -161);
        action.addProperty("setting", "mAllowInputFromOutputSide");
        action.addProperty("value", false);

        assertThrows(IllegalArgumentException.class, () -> server.executeAction("12345678-abcd", action));
        action.addProperty("setting", "itemAutoOutput");
        server.executeAction("12345678-abce", action);

        assertEquals("[CONFIGURE(752,54,-161)]", controller.listTasks());
    }

    @Test
    void neverSendsTheModsOwnCommands() {
        PairingManager pairing = new PairingManager("01234567890123456789012345678901");
        ClientBotController controller = new ClientBotController(true);
        BotControlServer server = new BotControlServer(controller, pairing);
        JsonObject action = new JsonObject();
        action.addProperty("type", "command");
        for (String command : new String[] { "/gtnhbot approve p1 1234", "/GTNHBot approve p1", "/ gtnhbot stop",
            "/tellraw @p {\"clickEvent\":{\"value\":\"/gtnhbot approve p1\"}}" }) {
            action.addProperty("command", command);
            assertThrows(IllegalArgumentException.class, () -> server.executeAction("12345678-abcd", action), command);
        }
        assertEquals("[]", controller.listTasks());
        action.addProperty("command", "/time set day");
        server.executeAction("12345678-abcd", action);
        assertEquals("[COMMAND(0,0,0)]", controller.listTasks());
    }

    @Test
    void aDecisionCannotOverrideAnInGameCommandIssuedAfterItsSnapshot() {
        ClientBotController controller = new ClientBotController() {

            @Override
            public synchronized void stopAll() {}
        };
        BotControlServer server = new BotControlServer(
            controller,
            new PairingManager("01234567890123456789012345678901"));
        controller.enqueueFromGame("craft minecraft:stick 1");
        JsonObject action = new JsonObject();
        action.addProperty("type", "goto");
        action.addProperty("x", 1);
        action.addProperty("y", 64);
        action.addProperty("z", 1);
        action.addProperty("expectedControlRevision", 0);

        assertThrows(IllegalArgumentException.class, () -> server.executeAction("12345678-abcd", action));
        assertEquals("[CRAFT(minecraft:stick,1)]", controller.listTasks());
    }

    @Test
    void tendsLinesOnlyWithinBounds() {
        ClientBotController controller = new ClientBotController();
        BotControlServer server = new BotControlServer(
            controller,
            new PairingManager("01234567890123456789012345678901"));
        JsonObject action = new JsonObject();
        action.addProperty("type", "tendLine");
        action.addProperty("planId", "plan-1");
        action.addProperty("passes", 6);
        action.addProperty("intervalMinutes", 61);
        assertThrows(IllegalArgumentException.class, () -> server.executeAction("12345678-abcd", action));
        action.addProperty("intervalMinutes", 60);
        for (int passes : new int[] { 0, 1001 }) {
            action.addProperty("passes", passes);
            assertThrows(IllegalArgumentException.class, () -> server.executeAction("12345678-abcd", action));
        }
        action.addProperty("passes", 6);
        action.addProperty("planId", "plan-1 1000");
        assertThrows(IllegalArgumentException.class, () -> server.executeAction("12345678-abcd", action));
        assertEquals("[]", controller.listTasks());
        action.addProperty("planId", "plan-1");
        server.executeAction("12345678-abcd", action);
        assertEquals("[TEND(plan-1,0/6)]", controller.listTasks());
    }
}
