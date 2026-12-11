package com.enonic.xp.core.impl.image.effect;

import org.jspecify.annotations.NullMarked;

import com.enonic.xp.core.impl.image.ImageFunction;

@NullMarked
public interface ImageScaleFunction
    extends ImageFunction
{
    Resolution estimateResolution( int sourceWidth, int sourceHeight );

    record Resolution(int rasterPixels, long outputPixels)
    {
    }
}
