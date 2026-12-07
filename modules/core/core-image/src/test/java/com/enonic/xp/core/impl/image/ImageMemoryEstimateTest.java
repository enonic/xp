package com.enonic.xp.core.impl.image;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ImageMemoryEstimateTest
{
    @Test
    void jpegScaledUp()
    {
        assertEquals( 48, ImageServiceImpl.estimateMemoryRequirements( 1500L * 1500, 3, false, 3200L * 3200, 4, false, false ) );
    }

    @Test
    void jpegScaledDown()
    {
        assertEquals( 99, ImageServiceImpl.estimateMemoryRequirements( 6000L * 4000, 3, false, 480L * 320, 4, false, false ) );
    }

    @Test
    void pngWithAlphaToJpeg()
    {
        assertEquals( 111, ImageServiceImpl.estimateMemoryRequirements( 2560L * 2560, 4, false, 3200L * 3200, 4, false, true ) );
    }

    @Test
    void grayScaled()
    {
        assertEquals( 12, ImageServiceImpl.estimateMemoryRequirements( 3000L * 3000, 1, false, 1000L * 1000, 1, false, false ) );
    }

    @Test
    void rotateAndFilterWithoutScale()
    {
        assertEquals( 13, ImageServiceImpl.estimateMemoryRequirements( 1000L * 1000, 3, true, 0, 4, true, true ) );
    }

    @Test
    void atLeastOneMegabyte()
    {
        assertEquals( 1, ImageServiceImpl.estimateMemoryRequirements( 10L * 10, 3, false, 0, 4, false, false ) );
    }
}
