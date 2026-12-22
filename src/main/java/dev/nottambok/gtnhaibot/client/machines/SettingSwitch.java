package dev.nottambok.gtnhaibot.client.machines;

/**
 * Changes one machine setting the way a player does, with a click on the machine's GUI, and confirms it from the
 * server. The click changes the setting on the client at once, as a guess, so the value is read only from a freshly
 * opened GUI, which the server fills with the real state: once before the click, and again after it has had time to
 * act on it.
 */
public final class SettingSwitch {

    /** Ticks between the click and reopening the GUI to read what the server did. */
    public static final int CLICK_TICKS = 10;

    /** What the caller does this tick. */
    public enum Next {
        /** Close any GUI, open the machine's afresh, and once it has synced pass what it shows to read. */
        REOPEN,
        /** Go on opening the GUI, or pass what the open one shows to read. */
        READ,
        /** Nothing: the server is acting on the click. */
        WAIT
    }

    /** What a reading means. */
    public enum Result {
        /** The setting has the wanted value. */
        DONE,
        /** Click the setting's button, then call {@link #clicked}. */
        CLICK,
        /** The server did not follow the click. */
        FAILED
    }

    private static final int START = 0, OPEN = 1, CLICKED = 2, REOPENED = 3;
    private int step = START;
    private int waitTicks;

    public Next next() {
        if (step == START) {
            step = OPEN;
            return Next.REOPEN;
        }
        if (step != CLICKED) return Next.READ;
        if (waitTicks++ < CLICK_TICKS) return Next.WAIT;
        step = REOPENED;
        return Next.REOPEN;
    }

    /** Takes whether the freshly opened GUI shows the wanted value. */
    public Result read(boolean wanted) {
        if (!wanted && step != REOPENED) return Result.CLICK;
        reset();
        return wanted ? Result.DONE : Result.FAILED;
    }

    public void clicked() {
        step = CLICKED;
        waitTicks = 0;
    }

    /** Starts over, with a fresh reading. */
    public void reset() {
        step = START;
        waitTicks = 0;
    }
}
