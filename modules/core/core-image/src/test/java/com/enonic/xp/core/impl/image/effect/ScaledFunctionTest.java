package com.enonic.xp.core.impl.image.effect;

import org.junit.jupiter.api.Test;

import com.enonic.xp.core.impl.image.effect.ImageScaleFunction.Resolution;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ScaledFunctionTest
{
    @Test
    void estimateResolution()
    {
        final ScaledFunction scaledFunction = new ScaledFunction( ScaleCalculator.block( 10, 15, 0.5, 0.5 ) );
        assertEquals( new Resolution( 150, 150 ), scaledFunction.estimateResolution( 1000, 1500 ) );
    }

    @Test
    void estimateResolutionWithCroppedOutput()
    {
        final ScaledFunction scaledFunction = new ScaledFunction( ScaleCalculator.block( 10, 10, 0.5, 0.5 ) );
        assertEquals( new Resolution( 150, 100 ), scaledFunction.estimateResolution( 1000, 1500 ) );
    }
}
