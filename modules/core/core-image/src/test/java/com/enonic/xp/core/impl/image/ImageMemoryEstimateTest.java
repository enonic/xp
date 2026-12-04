package com.enonic.xp.core.impl.image;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ImageMemoryEstimateTest
{
    @Test
    void jpegScaledUp()
    {
        // 1500x1500 RGB jpeg to block-3200-3200: measured peak heap ~89 MB
        assertEquals( 84, ImageServiceImpl.estimateMemoryRequirements( 1500L * 1500, 3, false, 3200L * 3200, false, false ) );
    }

    @Test
    void jpegScaledDown()
    {
        // 6000x4000 RGB jpeg to block-320-320: measured peak heap ~73 MB
        assertEquals( 69, ImageServiceImpl.estimateMemoryRequirements( 6000L * 4000, 3, false, 480L * 320, false, false ) );
    }

    @Test
    void pngWithAlphaToJpeg()
    {
        // 2560x2560 RGBA png to block-3200-3200 jpeg: decoded source, scaled result and AWT buffer, background-filled copy
        assertEquals( 142, ImageServiceImpl.estimateMemoryRequirements( 2560L * 2560, 4, false, 3200L * 3200, false, true ) );
    }

    @Test
    void rotateAndFilterWithoutScale()
    {
        assertEquals( 13, ImageServiceImpl.estimateMemoryRequirements( 1000L * 1000, 3, true, 0, true, true ) );
    }

    @Test
    void atLeastOneMegabyte()
    {
        assertEquals( 1, ImageServiceImpl.estimateMemoryRequirements( 10L * 10, 3, false, 0, false, false ) );
    }
}
