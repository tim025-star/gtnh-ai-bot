package dev.nottambok.gtnhaibot.client.machines;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class SettingSwitchTest {

    @Test
    void aSettingThatAlreadyHasTheValueIsNotClicked() {
        SettingSwitch change = new SettingSwitch();

        assertEquals(SettingSwitch.Next.REOPEN, change.next());
        assertEquals(SettingSwitch.Result.DONE, change.read(true));
    }

    @Test
    void theClickCountsOnlyOnceAFreshGuiShowsIt() {
        SettingSwitch change = new SettingSwitch();
        assertEquals(SettingSwitch.Next.REOPEN, change.next());
        assertEquals(SettingSwitch.Next.READ, change.next());
        assertEquals(SettingSwitch.Result.CLICK, change.read(false));
        change.clicked();
        for (int i = 0; i < SettingSwitch.CLICK_TICKS; i++) assertEquals(SettingSwitch.Next.WAIT, change.next());

        assertEquals(SettingSwitch.Next.REOPEN, change.next());
        assertEquals(SettingSwitch.Result.FAILED, change.read(false));
        // The failed change starts over with a fresh reading.
        assertEquals(SettingSwitch.Next.REOPEN, change.next());
    }
}
