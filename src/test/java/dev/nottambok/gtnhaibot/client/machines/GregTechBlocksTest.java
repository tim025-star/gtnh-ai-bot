package dev.nottambok.gtnhaibot.client.machines;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

import gregtech.api.metatileentity.implementations.MTEBuffer;

class GregTechBlocksTest {

    @Test
    void wrenchesABufferOnTheSideOppositeItsFront() {
        final int north = 2, south = 3;
        MTEBuffer chestBuffer = new MTEBuffer() {};
        assertEquals(south, GregTechBlocks.wrenchSide(chestBuffer, north));
        assertEquals(north, GregTechBlocks.wrenchSide(new Object(), north));
    }
}
