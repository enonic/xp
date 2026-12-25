package com.enonic.xp.script.impl.bean;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;
import org.osgi.framework.BundleContext;
import org.osgi.framework.Constants;

import com.enonic.xp.core.impl.app.BundleBasedTest;
import com.enonic.xp.core.internal.Dictionaries;
import com.enonic.xp.script.bean.BeanContext;
import com.enonic.xp.script.impl.executor.ScriptExecutor;
import com.enonic.xp.script.impl.service.ServiceRegistryImpl;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@NullMarked
class BeanContextServiceTest
    extends BundleBasedTest
{
    @Test
    void releasesTheAcquiredReferenceEvenWhenRankingChanges()
    {
        final var context = getBundleContext();
        final var bean = beanContext( context );
        final var ref = context.registerService( CharSequence.class, "first", null ).getReference();

        final String result = bean.withService( CharSequence.class, service -> {
            assertNotNull( ref.getUsingBundles() );
            context.registerService( CharSequence.class, "second", Dictionaries.of( Constants.SERVICE_RANKING, 1 ) );
            return service.toString();
        } );

        assertEquals( "first", result );
        assertNull( ref.getUsingBundles() );
        assertEquals( "second", bean.withService( CharSequence.class, CharSequence::toString ) );
    }

    @Test
    void releasesTheServiceWhenTheActionThrows()
    {
        final var context = getBundleContext();
        final var bean = beanContext( context );
        final var ref = context.registerService( CharSequence.class, "value", null ).getReference();
        final var failure = new IllegalStateException();

        assertThatThrownBy( () -> bean.withService( CharSequence.class, service -> {
            throw failure;
        } ) ).isSameAs( failure );
        assertNull( ref.getUsingBundles() );
    }

    @Test
    void preservesAnExistingUseWhenTheActionReturnsNull()
    {
        final var context = getBundleContext();
        final var bean = beanContext( context );
        final var ref = context.registerService( CharSequence.class, "value", null ).getReference();
        final var held = bean.getService( CharSequence.class ).get();

        assertNull( bean.withService( CharSequence.class, service -> {
            assertSame( held, service );
            return null;
        } ) );
        assertNotNull( ref.getUsingBundles() );
        context.ungetService( ref );
        assertNull( ref.getUsingBundles() );
    }

    @Test
    void retriesAfterAMissingService()
    {
        final var context = getBundleContext();
        final var bean = beanContext( context );

        assertThatThrownBy( () -> bean.withService( CharSequence.class, CharSequence::toString ) )
            .isInstanceOf( IllegalArgumentException.class ).hasMessage( "Service [java.lang.CharSequence] not found" );

        final var ref = context.registerService( CharSequence.class, "available", null ).getReference();
        assertEquals( "available", bean.withService( CharSequence.class, CharSequence::toString ) );
        assertNull( ref.getUsingBundles() );
    }

    @Test
    void skipsReleaseIfTheServiceDisappearsDuringAcquisition()
    {
        final var ref = getBundleContext().registerService( CharSequence.class, "value", null ).getReference();
        final var context = mock( BundleContext.class );
        when( context.getServiceReference( CharSequence.class ) ).thenReturn( ref );
        final var bean = beanContext( context );

        assertThatThrownBy( () -> bean.withService( CharSequence.class, CharSequence::toString ) )
            .isInstanceOf( IllegalArgumentException.class ).hasMessage( "Service [java.lang.CharSequence] not found" );
        verify( context, never() ).ungetService( ref );
    }

    private static BeanContext beanContext( final BundleContext context )
    {
        final var executor = mock( ScriptExecutor.class );
        when( executor.getServiceRegistry() ).thenReturn( new ServiceRegistryImpl( context ) );
        final var bean = new BeanContextImpl();
        bean.setExecutor( executor );
        return bean;
    }
}
