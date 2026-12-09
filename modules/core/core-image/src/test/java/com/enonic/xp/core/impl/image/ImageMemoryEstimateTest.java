package com.enonic.xp.core.impl.image;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ImageMemoryEstimateTest
{
    @Test
    void jpegScaledUp()
    {
        assertEquals( 48, ImageServiceImpl.estimateMemoryRequirements( 1500L * 1500, 3, false, 3200L * 3200, 4, 0, false ) );
    }

    @Test
    void jpegScaledDown()
    {
        assertEquals( 99, ImageServiceImpl.estimateMemoryRequirements( 6000L * 4000, 3, false, 480L * 320, 4, 0, false ) );
    }

    @Test
    void pngWithAlphaToJpegWithScale()
    {
        assertEquals( 111, ImageServiceImpl.estimateMemoryRequirements( 2560L * 2560, 4, false, 3200L * 3200, 4, 0, true ) );
    }

    @Test
    void pngWithAlphaToJpegWithoutScale()
    {
        assertEquals( 75, ImageServiceImpl.estimateMemoryRequirements( 2560L * 2560, 4, false, 0, 4, 0, true ) );
    }

    @Test
    void grayScaled()
    {
        assertEquals( 12, ImageServiceImpl.estimateMemoryRequirements( 3000L * 3000, 1, false, 1000L * 1000, 1, 0, false ) );
    }

    @Test
    void rotateAndFilterWithoutScale()
    {
        assertEquals( 20, ImageServiceImpl.estimateMemoryRequirements( 1000L * 1000, 3, true, 0, 4, 1, true ) );
    }

    @Test
    void scaledImageWithFilterChain()
    {
        assertEquals( 41, ImageServiceImpl.estimateMemoryRequirements( 2048L * 2048, 3, false, 1024L * 1024, 4, 2, false ) );
    }

    @Test
    void atLeastOneMegabyte()
    {
        assertEquals( 1, ImageServiceImpl.estimateMemoryRequirements( 10L * 10, 3, false, 0, 4, 0, false ) );
    }
}
