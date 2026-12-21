package dev.nottambok.gtnhaibot.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.TimeoutException;

import org.junit.jupiter.api.Test;

class ClientBotControllerTest {

    @Test
    void aTimedOutBridgeRequestCannotExecuteOnALaterTick() {
        ClientBotController controller = new ClientBotController();
        final int[] executions = { 0 };

        assertThrows(TimeoutException.class, () -> controller.callOnClientThread(() -> {
            executions[0]++;
            return "executed";
        }));
        controller.processApiCalls();

        assertEquals(0, executions[0]);
    }

    @Test
    void aBotLeftIdleAfterATaskStaysProtectedUntilSomeoneUsesTheGame() {
        assertTrue(ClientBotController.unattended(false, true, 61000L));
        assertFalse(ClientBotController.unattended(false, true, 1000L));
        assertFalse(ClientBotController.unattended(false, false, 61000L));
    }
}
