package com.enonic.xp.portal.impl.idprovider;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;

import org.junit.jupiter.api.Test;

import com.enonic.xp.app.ApplicationKey;
import com.enonic.xp.security.IdProviderKey;
import com.enonic.xp.security.PrincipalKey;
import com.enonic.xp.security.PrincipalKeys;
import com.enonic.xp.security.RoleRestriction;
import com.enonic.xp.shared.SharedMap;
import com.enonic.xp.shared.SharedMapService;

import static org.assertj.core.api.Assertions.assertThat;

class DeviceCodeStoreTest
{
    private static final IdProviderKey IDP = IdProviderKey.system();

    private static final PrincipalKey ALICE = PrincipalKey.ofUser( IDP, "alice" );

    private Instant now = Instant.parse( "2026-10-14T12:00:00Z" );

    private final List<Integer> ttlsWritten = new ArrayList<>();

    private final DeviceCodeStore store = new DeviceCodeStore( recording( new InMemorySharedMapService() ), new Clock()
    {
        @Override
        public ZoneOffset getZone()
        {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone( final java.time.ZoneId zone )
        {
            return this;
        }

        @Override
        public Instant instant()
        {
            return now;
        }
    } );

    @Test
    void create_find_approve_poll()
    {
        final DeviceCodeStore.Pending pending = store.create( IDP, "cli", Set.of( "content:read" ), Set.of( "api" ) );
        assertThat( pending.deviceCode() ).hasSize( 43 );
        assertThat( pending.userCode() ).hasSize( 8 ).matches( "[BCDFGHJKLMNPQRSTVWXZ]{8}" );
        assertThat( pending.status() ).isEqualTo( DeviceCodeStore.Status.PENDING );
        assertThat( DeviceCodeStore.formatUserCode( pending.userCode() ) ).matches( "[A-Z]{4}-[A-Z]{4}" );

        final String typed = " " + DeviceCodeStore.formatUserCode( pending.userCode() ).toLowerCase() + " ";
        assertThat( store.findByUserCode( IDP, typed ) ).map( DeviceCodeStore.Pending::deviceCode ).contains( pending.deviceCode() );
        assertThat( store.findByUserCode( IDP, "ZZZZ-ZZZZ" ) ).isEmpty();
        assertThat( store.findByUserCode( IdProviderKey.from( "other" ), pending.userCode() ) ).as( "scoped by id provider" ).isEmpty();

        assertThat( store.poll( IDP, pending.deviceCode(), "cli" ) ).isInstanceOf( DeviceCodeStore.Outcome.Waiting.class );
        now = now.plusSeconds( 2 );
        assertThat( store.poll( IDP, pending.deviceCode(), "cli" ) ).isInstanceOf( DeviceCodeStore.Outcome.SlowDown.class );
        now = now.plusSeconds( DeviceCodeStore.POLL_INTERVAL_SECONDS );
        assertThat( store.poll( IDP, pending.deviceCode(), "cli" ) ).isInstanceOf( DeviceCodeStore.Outcome.Waiting.class );

        store.show( IDP, typed, ALICE );
        assertThat( store.resolve( IDP, typed, true, ALICE, Map.of( "content:read", ApplicationKey.SYSTEM ), RoleRestriction.to( PrincipalKeys.from( "role:cms.cm.app" ) ) ) ).isEqualTo( DeviceCodeStore.Resolution.RESOLVED );
        assertThat( store.resolve( IDP, typed, false, ALICE, Map.of(), RoleRestriction.none() ) ).as( "already resolved" ).isEqualTo( DeviceCodeStore.Resolution.GONE );
        assertThat( store.findByUserCode( IDP, typed ) ).map( DeviceCodeStore.Pending::status ).contains( DeviceCodeStore.Status.APPROVED );

        final DeviceCodeStore.Pending approved = switch ( store.poll( IDP, pending.deviceCode(), "cli" ) )
        {
            case DeviceCodeStore.Outcome.Approved( var request ) -> request;
            case DeviceCodeStore.Outcome other -> throw new AssertionError( "Expected approved, got " + other );
        };
        assertThat( approved.subject() ).isEqualTo( ALICE );
        assertThat( approved.clientId() ).isEqualTo( "cli" );
        assertThat( approved.scope() ).containsExactly( "content:read" );
        assertThat( approved.approvedScope() ).containsOnly( Map.entry( "content:read", ApplicationKey.SYSTEM ) );
        assertThat( approved.approvedRestriction() ).isEqualTo( RoleRestriction.to( PrincipalKeys.from( "role:cms.cm.app" ) ) );
        assertThat( approved.audience() ).containsExactly( "api" );

        assertThat( store.poll( IDP, pending.deviceCode(), "cli" ) ).isInstanceOf( DeviceCodeStore.Outcome.Expired.class );
        assertThat( store.findByUserCode( IDP, typed ) ).isEmpty();
    }

    @Test
    void polling_and_approval_never_move_the_deadline()
    {
        final DeviceCodeStore.Pending pending = store.create( IDP, "cli", Set.of(), Set.of( "api" ) );
        final Instant deadline = now.plusSeconds( DeviceCodeStore.CODE_TTL_SECONDS );
        ttlsWritten.clear();

        for ( int i = 0; i < 100; i++ )
        {
            now = now.plusSeconds( DeviceCodeStore.POLL_INTERVAL_SECONDS );
            assertThat( store.poll( IDP, pending.deviceCode(), "cli" ) ).as( "poll %d", i ).isInstanceOf( DeviceCodeStore.Outcome.Waiting.class );
            assertThat( ttlsWritten.getLast() ).as( "write %d carries the time left, not a fresh lifetime", i )
                .isLessThanOrEqualTo( (int) ( deadline.getEpochSecond() - now.getEpochSecond() ) )
                .isGreaterThan( 0 );
        }
        assertThat( now ).isEqualTo( deadline.minusSeconds( 100 ) );

        now = deadline.minusSeconds( 1 );
        assertThat( store.findByUserCode( IDP, pending.userCode() ) ).isPresent();
        store.show( IDP, pending.userCode(), ALICE );
        assertThat( store.resolve( IDP, pending.userCode(), true, ALICE, Map.of(), RoleRestriction.none() ) ).isEqualTo( DeviceCodeStore.Resolution.RESOLVED );
        assertThat( ttlsWritten.getLast() ).isEqualTo( 1 );

        now = deadline;
        assertThat( store.poll( IDP, pending.deviceCode(), "cli" ) ).as( "approved, but past the advertised lifetime" )
            .isInstanceOf( DeviceCodeStore.Outcome.Expired.class );
        assertThat( store.findByUserCode( IDP, pending.userCode() ) ).isEmpty();
        assertThat( store.resolve( IDP, pending.userCode(), true, ALICE, Map.of(), RoleRestriction.none() ) ).isEqualTo( DeviceCodeStore.Resolution.GONE );
    }

    @Test
    void a_pending_request_expires_at_the_deadline_however_often_polled()
    {
        final DeviceCodeStore.Pending pending = store.create( IDP, "cli", Set.of(), Set.of() );
        now = now.plusSeconds( DeviceCodeStore.CODE_TTL_SECONDS - 1 );
        assertThat( store.poll( IDP, pending.deviceCode(), "cli" ) ).isInstanceOf( DeviceCodeStore.Outcome.Waiting.class );
        now = now.plusSeconds( 1 );
        assertThat( store.poll( IDP, pending.deviceCode(), "cli" ) ).isInstanceOf( DeviceCodeStore.Outcome.Expired.class );
        assertThat( store.resolve( IDP, pending.userCode(), true, ALICE, Map.of(), RoleRestriction.none() ) ).as( "nothing left to approve" ).isEqualTo( DeviceCodeStore.Resolution.GONE );
    }

    @Test
    void a_wrong_clients_poll_does_not_consume_the_approval()
    {
        final DeviceCodeStore.Pending pending = store.create( IDP, "cli", Set.of(), Set.of() );
        store.show( IDP, pending.userCode(), ALICE );
        assertThat( store.resolve( IDP, pending.userCode(), true, ALICE, Map.of(), RoleRestriction.none() ) ).isEqualTo( DeviceCodeStore.Resolution.RESOLVED );
        now = now.plusSeconds( DeviceCodeStore.POLL_INTERVAL_SECONDS );

        assertThat( store.poll( IDP, pending.deviceCode(), "other" ) ).isInstanceOf( DeviceCodeStore.Outcome.ClientMismatch.class );
        assertThat( store.poll( IDP, pending.deviceCode(), "other" ) ).as( "still there" ).isInstanceOf( DeviceCodeStore.Outcome.ClientMismatch.class );
        assertThat( store.findByUserCode( IDP, pending.userCode() ) ).isPresent();

        assertThat( store.poll( IDP, pending.deviceCode(), "cli" ) ).isInstanceOf( DeviceCodeStore.Outcome.Approved.class );
        assertThat( store.poll( IDP, pending.deviceCode(), "cli" ) ).as( "consumed by the right client" ).isInstanceOf( DeviceCodeStore.Outcome.Expired.class );
    }

    private DeviceCodeStore.Pending approved()
    {
        final DeviceCodeStore.Pending pending = store.create( IDP, "cli", Set.of(), Set.of( "api" ) );
        assertThat( store.show( IDP, pending.userCode(), ALICE ) ).isTrue();
        assertThat( store.resolve( IDP, pending.userCode(), true, ALICE, Map.of(), RoleRestriction.none() ) ).isEqualTo(
            DeviceCodeStore.Resolution.RESOLVED );
        return pending;
    }

    @Test
    void a_polls_condition_is_asked_only_to_take_an_approval()
    {
        final DeviceCodeStore.Pending pending = store.create( IDP, "cli", Set.of(), Set.of( "api" ) );
        final List<String> asked = new ArrayList<>();
        assertThat( store.poll( IDP, pending.deviceCode(), "cli", () -> asked.add( "pending" ) ) ).isInstanceOf(
            DeviceCodeStore.Outcome.Waiting.class );
        assertThat( store.poll( IDP, "no-such-code", "cli", () -> asked.add( "unknown" ) ) ).isInstanceOf( DeviceCodeStore.Outcome.Expired.class );

        assertThat( store.show( IDP, pending.userCode(), ALICE ) ).isTrue();
        store.resolve( IDP, pending.userCode(), true, ALICE, Map.of(), RoleRestriction.none() );
        assertThat( store.poll( IDP, pending.deviceCode(), "another-client", () -> asked.add( "another client" ) ) ).isInstanceOf(
            DeviceCodeStore.Outcome.ClientMismatch.class );
        assertThat( asked ).isEmpty();

        assertThat( store.poll( IDP, pending.deviceCode(), "cli", () -> asked.add( "approved" ) ) ).isInstanceOf(
            DeviceCodeStore.Outcome.Approved.class );
        assertThat( asked ).containsExactly( "approved" );
    }

    @Test
    void an_approval_stays_when_the_polls_condition_does_not_hold()
    {
        final DeviceCodeStore.Pending pending = approved();

        assertThat( store.poll( IDP, pending.deviceCode(), "cli", () -> false ) ).isEqualTo( new DeviceCodeStore.Outcome.Withheld() );
        assertThat( store.poll( IDP, pending.deviceCode(), "cli", () -> false ) ).as( "still there" )
            .isEqualTo( new DeviceCodeStore.Outcome.Withheld() );
        assertThat( store.findByUserCode( IDP, pending.userCode() ) ).isPresent();

        assertThat( store.poll( IDP, pending.deviceCode(), "cli", () -> true ) ).isInstanceOf( DeviceCodeStore.Outcome.Approved.class );
        assertThat( store.poll( IDP, pending.deviceCode(), "cli", () -> true ) ).isInstanceOf( DeviceCodeStore.Outcome.Expired.class );
    }

    /**
     * Two polls arrive together for one approval. The first is inside its condition, which will not
     * hold, when the second arrives: the second waits, and then takes the approval the first left.
     */
    @Test
    void a_poll_whose_condition_fails_leaves_the_approval_to_a_poll_that_arrived_meanwhile()
        throws Exception
    {
        final DeviceCodeStore.Pending pending = approved();
        final CountDownLatch firstAsked = new CountDownLatch( 1 );
        final CountDownLatch secondStarted = new CountDownLatch( 1 );
        final AtomicBoolean secondAskedWhileFirstWasAsked = new AtomicBoolean();
        final AtomicBoolean secondAsked = new AtomicBoolean();

        try (ExecutorService polls = Executors.newFixedThreadPool( 2 ))
        {
            final Future<DeviceCodeStore.Outcome> first = polls.submit( () -> store.poll( IDP, pending.deviceCode(), "cli", () -> {
                firstAsked.countDown();
                await( secondStarted );
                pause();
                secondAskedWhileFirstWasAsked.set( secondAsked.get() );
                return false;
            } ) );
            final Future<DeviceCodeStore.Outcome> second = polls.submit( () -> {
                await( firstAsked );
                secondStarted.countDown();
                return store.poll( IDP, pending.deviceCode(), "cli", () -> {
                    secondAsked.set( true );
                    return true;
                } );
            } );

            assertThat( first.get( 10, TimeUnit.SECONDS ) ).isEqualTo( new DeviceCodeStore.Outcome.Withheld() );
            assertThat( second.get( 10, TimeUnit.SECONDS ) ).isInstanceOf( DeviceCodeStore.Outcome.Approved.class );
        }
        assertThat( secondAskedWhileFirstWasAsked ).as( "one poll at a time decides on an approval" ).isFalse();
    }

    private static void await( final CountDownLatch latch )
    {
        try
        {
            assertThat( latch.await( 10, TimeUnit.SECONDS ) ).isTrue();
        }
        catch ( InterruptedException e )
        {
            Thread.currentThread().interrupt();
            throw new IllegalStateException( e );
        }
    }

    private static void pause()
    {
        try
        {
            Thread.sleep( 200 );
        }
        catch ( InterruptedException e )
        {
            Thread.currentThread().interrupt();
            throw new IllegalStateException( e );
        }
    }

    @Test
    void a_decision_counts_only_for_the_user_the_request_was_shown_to()
    {
        final PrincipalKey bob = PrincipalKey.ofUser( IDP, "bob" );
        final DeviceCodeStore.Pending pending = store.create( IDP, "cli", Set.of(), Set.of() );
        assertThat( store.resolve( IDP, pending.userCode(), true, ALICE, Map.of(), RoleRestriction.none() ) ).as( "never shown" )
            .isEqualTo( DeviceCodeStore.Resolution.SHOWN_TO_ANOTHER );
        assertThat( store.show( IDP, pending.userCode(), ALICE ) ).isTrue();
        assertThat( store.resolve( IDP, pending.userCode(), true, bob, Map.of(), RoleRestriction.none() ) ).as( "shown to Alice" )
            .isEqualTo( DeviceCodeStore.Resolution.SHOWN_TO_ANOTHER );
        assertThat( store.findByUserCode( IDP, pending.userCode() ) ).map( DeviceCodeStore.Pending::status )
            .contains( DeviceCodeStore.Status.PENDING );
        assertThat( store.show( IDP, pending.userCode(), bob ) ).isTrue();
        assertThat( store.resolve( IDP, pending.userCode(), true, bob, Map.of(), RoleRestriction.none() ) )
            .isEqualTo( DeviceCodeStore.Resolution.RESOLVED );
        assertThat( store.findByUserCode( IDP, pending.userCode() ) ).map( DeviceCodeStore.Pending::subject ).contains( bob );
        assertThat( store.show( IDP, pending.userCode(), ALICE ) ).as( "decided already" ).isFalse();
        assertThat( store.show( IDP, "ZZZZZZZZ", ALICE ) ).isFalse();
    }

    @Test
    void deny_is_consumed_too()
    {
        final DeviceCodeStore.Pending pending = store.create( IDP, "cli", Set.of(), Set.of() );
        store.show( IDP, pending.userCode(), ALICE );
        assertThat( store.resolve( IDP, pending.userCode(), false, ALICE, Map.of(), RoleRestriction.none() ) ).isEqualTo( DeviceCodeStore.Resolution.RESOLVED );
        assertThat( store.poll( IDP, pending.deviceCode(), "cli" ) ).isInstanceOf( DeviceCodeStore.Outcome.Denied.class );
        assertThat( store.poll( IDP, pending.deviceCode(), "cli" ) ).isInstanceOf( DeviceCodeStore.Outcome.Expired.class );
    }

    @Test
    void unknown_codes()
    {
        assertThat( store.poll( IDP, "nope", "cli" ) ).isInstanceOf( DeviceCodeStore.Outcome.Expired.class );
        assertThat( store.resolve( IDP, "ZZZZZZZZ", true, ALICE, Map.of(), RoleRestriction.none() ) ).isEqualTo( DeviceCodeStore.Resolution.GONE );
        assertThat( store.findByUserCode( IDP, null ) ).isEmpty();
        final Optional<DeviceCodeStore.Pending> none = store.findByUserCode( IDP, "" );
        assertThat( none ).isEmpty();
    }

    @Test
    void device_codes_are_scoped_by_id_provider()
    {
        final DeviceCodeStore.Pending pending = store.create( IDP, "cli", Set.of(), Set.of() );
        assertThat( store.poll( IdProviderKey.from( "other" ), pending.deviceCode(), "cli" ) ).isInstanceOf( DeviceCodeStore.Outcome.Expired.class );
        assertThat( store.poll( IDP, pending.deviceCode(), "cli" ) ).isInstanceOf( DeviceCodeStore.Outcome.Waiting.class );
    }


    private SharedMapService recording( final SharedMapService delegate )
    {
        return new SharedMapService()
        {
            @Override
            public <K, V> SharedMap<K, V> getSharedMap( final String name )
            {
                final SharedMap<K, V> map = delegate.getSharedMap( name );
                return new SharedMap<>()
                {
                    @Override
                    public V get( final K key )
                    {
                        return map.get( key );
                    }

                    @Override
                    public void delete( final K key )
                    {
                        map.delete( key );
                    }

                    @Override
                    public void set( final K key, final V value )
                    {
                        map.set( key, value );
                    }

                    @Override
                    public void set( final K key, final V value, final int ttlSeconds )
                    {
                        ttlsWritten.add( ttlSeconds );
                        map.set( key, value, ttlSeconds );
                    }

                    @Override
                    public V modify( final K key, final Function<V, V> modifier )
                    {
                        return map.modify( key, modifier );
                    }

                    @Override
                    public V modify( final K key, final Function<V, V> modifier, final int ttlSeconds )
                    {
                        ttlsWritten.add( ttlSeconds );
                        return map.modify( key, modifier, ttlSeconds );
                    }
                };
            }
        };
    }
}
