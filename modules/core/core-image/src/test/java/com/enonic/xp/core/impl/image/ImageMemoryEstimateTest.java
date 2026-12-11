package com.enonic.xp.core.impl.image;

import java.awt.Rectangle;
import java.awt.image.BufferedImage;

import javax.imageio.ImageTypeSpecifier;

import org.junit.jupiter.api.Test;

import com.enonic.xp.core.impl.image.ImageServiceImpl.SourceRaster;
import com.enonic.xp.core.impl.image.effect.ImageScaleFunction.Resolution;
import com.enonic.xp.core.impl.image.effect.ScaleCalculator;
import com.enonic.xp.core.impl.image.effect.ScaledFunction;
import com.enonic.xp.image.Cropping;
import com.enonic.xp.media.ImageOrientation;

import static com.enonic.xp.core.impl.image.ImageServiceImpl.GifEncoding.DIRECT;
import static com.enonic.xp.core.impl.image.ImageServiceImpl.GifEncoding.NONE;
import static com.enonic.xp.core.impl.image.ImageServiceImpl.GifEncoding.QUANTIZED;
import static org.junit.jupiter.api.Assertions.assertEquals;

class ImageMemoryEstimateTest
{
    @Test
    void jpegScaledUp()
    {
        final long sourcePixels = 1500L * 1500;
        final int scaledPixels = 3200 * 3200;
        assertEquals( 48, ImageServiceImpl.estimateMemoryRequirements( new SourceRaster( sourcePixels, 3, false ), false, sourcePixels,
                                                                      new Resolution( scaledPixels, scaledPixels ), 4, 0, false, NONE ) );
    }

    @Test
    void jpegScaledDown()
    {
        final long sourcePixels = 6000L * 4000;
        final int scaledPixels = 480 * 320;
        assertEquals( 99, ImageServiceImpl.estimateMemoryRequirements( new SourceRaster( sourcePixels, 3, false ), false, sourcePixels,
                                                                      new Resolution( scaledPixels, scaledPixels ), 4, 0, false, NONE ) );
    }

    @Test
    void pngWithAlphaToJpegWithScale()
    {
        final long sourcePixels = 2560L * 2560;
        final int scaledPixels = 3200 * 3200;
        assertEquals( 111, ImageServiceImpl.estimateMemoryRequirements( new SourceRaster( sourcePixels, 4, false ), false, sourcePixels,
                                                                       new Resolution( scaledPixels, scaledPixels ), 4, 0, true, NONE ) );
    }

    @Test
    void pngWithAlphaToJpegWithoutScale()
    {
        final long sourcePixels = 2560L * 2560;
        assertEquals( 75, ImageServiceImpl.estimateMemoryRequirements( new SourceRaster( sourcePixels, 4, false ), false, sourcePixels,
                                                                      new Resolution( 0, sourcePixels ), 4, 0, true, NONE ) );
    }

    @Test
    void grayScaled()
    {
        final long sourcePixels = 3000L * 3000;
        final int scaledPixels = 1000 * 1000;
        assertEquals( 12, ImageServiceImpl.estimateMemoryRequirements( new SourceRaster( sourcePixels, 1, false ), false, sourcePixels,
                                                                      new Resolution( scaledPixels, scaledPixels ), 1, 0, false, NONE ) );
    }

    @Test
    void rotateAndFilterWithoutScale()
    {
        final long sourcePixels = 1000L * 1000;
        assertEquals( 20, ImageServiceImpl.estimateMemoryRequirements( new SourceRaster( sourcePixels, 3, false ), true, sourcePixels,
                                                                      new Resolution( 0, sourcePixels ), 4, 1, true, NONE ) );
    }

    @Test
    void scaledImageWithFilterChain()
    {
        final long sourcePixels = 2048L * 2048;
        final int scaledPixels = 1024 * 1024;
        assertEquals( 41, ImageServiceImpl.estimateMemoryRequirements( new SourceRaster( sourcePixels, 3, false ), false, sourcePixels,
                                                                      new Resolution( scaledPixels, scaledPixels ), 4, 2, false, NONE ) );
    }

    @Test
    void widthScaleUsesOrientedCropDimensions()
    {
        final Cropping cropping = Cropping.create().left( 0.25 ).right( 0.50 ).top( 0.25 ).bottom( 0.75 ).build();
        final Rectangle bounds = ImageServiceImpl.cropBounds( 120, 80, ImageOrientation.RightTop, cropping );
        assertEquals( new Rectangle( 20, 30, 20, 60 ), bounds );
        assertEquals( new Resolution( 30_000, 30_000 ),
                      new ScaledFunction( ScaleCalculator.width( 100 ) ).estimateResolution( bounds.width, bounds.height ) );
    }

    @Test
    void scaledGrayWithAlphaReservesConversionRaster()
    {
        final long sourcePixels = 2000L * 2000;
        final int scaledPixels = 4000 * 4000;
        assertEquals( 89, ImageServiceImpl.estimateMemoryRequirements( new SourceRaster( sourcePixels, 2, true ), false, sourcePixels,
                                                                      new Resolution( scaledPixels, scaledPixels ), 4, 0, false, NONE ) );
    }

    @Test
    void gifQuantizationCopiesCroppedImagesBackingRaster()
    {
        final long sourcePixels = 3000L * 3000;
        final long outputPixels = 300L * 3000;
        assertEquals( 54, ImageServiceImpl.estimateMemoryRequirements( new SourceRaster( sourcePixels, 3, false ), false, outputPixels,
                                                                      new Resolution( 0, outputPixels ), 4, 0, false, QUANTIZED ) );
        assertEquals( 108, ImageServiceImpl.estimateMemoryRequirements( new SourceRaster( sourcePixels, 3, false ), false, sourcePixels,
                                                                       new Resolution( (int) sourcePixels, outputPixels ), 4, 0, false,
                                                                       QUANTIZED ) );
    }

    @Test
    void gifQuantizationDependsOnInputToWriter()
    {
        final ImageTypeSpecifier indexed = ImageTypeSpecifier.createFromBufferedImageType( BufferedImage.TYPE_BYTE_INDEXED );
        final ImageTypeSpecifier rgb = ImageTypeSpecifier.createFromBufferedImageType( BufferedImage.TYPE_INT_RGB );
        assertEquals( DIRECT, ImageServiceImpl.gifEncoding( "gif", indexed, false, 4, false ) );
        assertEquals( QUANTIZED, ImageServiceImpl.gifEncoding( "gif", indexed, true, 4, false ) );
        assertEquals( QUANTIZED, ImageServiceImpl.gifEncoding( "gif", indexed, false, 4, true ) );
        assertEquals( QUANTIZED, ImageServiceImpl.gifEncoding( "gif", rgb, false, 4, false ) );
    }

    @Test
    void atLeastOneMegabyte()
    {
        assertEquals( 1, ImageServiceImpl.estimateMemoryRequirements( new SourceRaster( 100, 3, false ), false, 100,
                                                                     new Resolution( 0, 100 ), 4, 0, false, NONE ) );
    }
}
