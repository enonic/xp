package com.enonic.xp.core.impl.image;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ImageMemoryEstimateTest
{
    @Test
    void jpegScaledUp()
    {
        assertEquals( 84, ImageServiceImpl.estimateMemoryRequirements( 1500L * 1500, 3, false, 3200L * 3200, false, false ) );
    }

    @Test
    void jpegScaledDown()
    {
        assertEquals( 69, ImageServiceImpl.estimateMemoryRequirements( 6000L * 4000, 3, false, 480L * 320, false, false ) );
    }

    @Test
    void pngWithAlphaToJpeg()
    {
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
