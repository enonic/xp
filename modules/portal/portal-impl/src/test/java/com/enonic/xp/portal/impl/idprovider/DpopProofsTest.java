package com.enonic.xp.portal.impl.idprovider;

import java.math.BigInteger;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class DpopProofsTest
{
    private static final String TOKEN_URL = "https://admin.example.com/_/idprovider/system/token";

    private static final String RESOURCE_URL = "http://localhost:4848/api/app";

    private volatile Instant now = Instant.parse( "2026-10-14T12:00:00Z" );

    private final DpopProofs proofs = new DpopProofs( new InMemorySharedMapService(), new Clock()
    {
        @Override
        public ZoneId getZone()
        {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone( final ZoneId zone )
        {
            return this;
        }

        @Override
        public Instant instant()
        {
            return now;
        }
    } );

    private final DpopTestKey key = new DpopTestKey();

    @Test
    void a_proof_for_the_request_proves_its_key()
    {
        assertThat( verify( key.proof( "POST", TOKEN_URL, now.getEpochSecond() ) ) ).isEqualTo( new Proven( key.thumbprint() ) );
        assertThat( verify( List.of( key.proof( "GET", RESOURCE_URL, now.getEpochSecond(), "the-token" ) ), "GET", RESOURCE_URL, "the-token" ) )
            .isEqualTo( new Proven( key.thumbprint() ) );
    }

    @Test
    void the_example_of_rfc_9449_proves_its_key()
    {
        final String proof = "eyJ0eXAiOiJkcG9wK2p3dCIsImFsZyI6IkVTMjU2IiwiandrIjp7Imt0eSI6IkVDIiwieCI6Imw4dEZyaHgtMzR0VjNoUklDUkRZOXpDa0RscEJoRjQyVVFVZldWQVdCRnM" +
            "iLCJ5IjoiOVZFNGpmX09rX282NHpiVFRsY3VOSmFqSG10NnY5VERWclUwQ2R2R1JEQSIsImNydiI6IlAtMjU2In19.eyJqdGkiOiItQndDM0VTYzZhY2MybFRjIiwiaHRtIjoiUE9TV" +
            "CIsImh0dSI6Imh0dHBzOi8vc2VydmVyLmV4YW1wbGUuY29tL3Rva2VuIiwiaWF0IjoxNTYyMjYyNjE2fQ.2-GxA6T8lP4vfrg8v-FdWP0A0zdrj8igiMLvqRMUvwnQg4PtFLbdLXiOS" +
            "sX0x7NVY-FNyJK70nfbV37xRZT3Lg";
        now = Instant.ofEpochSecond( 1562262616 );

        assertThat( verify( List.of( proof ), "POST", "https://server.example.com/token" ) ).as(
            "the proof of RFC 9449 section 5, and the thumbprint its access token is bound to in section 6.1" )
            .isEqualTo( new Proven( "0ZcOCORZNYy-DWpqq30jZyJGHTN0d2HglBV3uiguA4I" ) );
    }

    @Test
    void proofs_made_by_enonic_cli_prove_their_key()
    {
        final String thumbprint = "qkW7SSJVlJ_8kVJwsDhEw_sUlNuNTBCeakdksm8m_UU";
        now = Instant.ofEpochSecond( 1796327636 );

        final String atTokenEndpoint =
            "eyJhbGciOiJFUzI1NiIsImp3ayI6eyJjcnYiOiJQLTI1NiIsImt0eSI6IkVDIiwieCI6Ill1VTR5cWhfOUZVTlNDWTYzT3ZKa1YzN215TE1Sdj" +
            "NGX2NONHA0LTFhUjAiLCJ5IjoiOWxOU3RsYnR1Wll2SEdFQ2tHUjQyQ1o1VDZsdDdqR25oVERVR3lZcGVRayJ9LCJ0eXAiOiJkcG9wK2p3dCJ9" +
            ".eyJodG0iOiJQT1NUIiwiaHR1IjoiaHR0cHM6Ly9leGFtcGxlLmNvbS9fL2lkcHJvdmlkZXIvc3lzdGVtL3Rva2VuIiwiaWF0IjoxNzk2MzI3N" +
            "jM2LCJqdGkiOiJLRnJVZWxaQ1BjaThOWWN5OGlybWhUb01EbGMifQ.MHj1hVqo63YcWt4uXbeFQUp-tU84l8H4GBE5-Gc9ZFBnIbxOLTrlrpTg" +
            "tr0OngxLsevyi53lk9lgpbJrPe8MbQ";
        assertThat( verify( List.of( atTokenEndpoint ), "POST", "https://example.com/_/idprovider/system/token" ) ).isEqualTo( new Proven( thumbprint ) );

        final String withToken =
            "eyJhbGciOiJFUzI1NiIsImp3ayI6eyJjcnYiOiJQLTI1NiIsImt0eSI6IkVDIiwieCI6Ill1VTR5cWhfOUZVTlNDWTYzT3ZKa1YzN215TE1Sdj" +
            "NGX2NONHA0LTFhUjAiLCJ5IjoiOWxOU3RsYnR1Wll2SEdFQ2tHUjQyQ1o1VDZsdDdqR25oVERVR3lZcGVRayJ9LCJ0eXAiOiJkcG9wK2p3dCJ9" +
            ".eyJhdGgiOiJBWGpQR3kzRWFERG9zYklDbmhtUXA2ZEYxbEtkVHpXZlQxa2g2dGN5UzFZIiwiaHRtIjoiR0VUIiwiaHR1IjoiaHR0cDovL2xvY" +
            "2FsaG9zdDo0ODQ4L2FwaS9hcHAiLCJpYXQiOjE3OTYzMjc2MzYsImp0aSI6ImFLbGtiSlFZWXFUTEM5MzB4Yy0xVXJqaUdwWSJ9.hP3GOtQFeA" +
            "sNb-ajZgZHPZ6-CPiuKt2EaWCnRzA5J0jibnp2VhZeUfWrUSxkC1AqZ78CiaGSMS3w7Qgx1PJODA";
        assertThat( verify( List.of( withToken ), "GET", "http://localhost:4848/api/app", "eyJhbGciOiJIUzUxMiJ9.sample-access-token.signature" ) ).isEqualTo( new Proven( thumbprint ) );

        final String atEncodedPath =
            "eyJhbGciOiJFUzI1NiIsImp3ayI6eyJjcnYiOiJQLTI1NiIsImt0eSI6IkVDIiwieCI6Ill1VTR5cWhfOUZVTlNDWTYzT3ZKa1YzN215TE1Sdj" +
            "NGX2NONHA0LTFhUjAiLCJ5IjoiOWxOU3RsYnR1Wll2SEdFQ2tHUjQyQ1o1VDZsdDdqR25oVERVR3lZcGVRayJ9LCJ0eXAiOiJkcG9wK2p3dCJ9" +
            ".eyJhdGgiOiJVZHRxSkJ4MTdrOTU2Q3BQb1JqTEg2MUI3V19jZFhIMUh6dlFVR1MwX2FBIiwiaHRtIjoiUE9TVCIsImh0dSI6Imh0dHBzOi8vb" +
            "WdtdC5leGFtcGxlLmNvbTo4NDQzL3NlcnZlcjpkdW1wL2ElMkZiL2xvYWQiLCJpYXQiOjE3OTYzMjc2MzYsImp0aSI6IjFQTUdISmZaSXFxZW9" +
            "Fa0JCVEk4ZlhRUE1DayJ9.sbS6ABvvvAOsQ2zlut8tM1j5_ufDE6Od8xP8A2xJtv-v6yB1TVYhKGGJhbY3U4nLa6hO4AyC5T_CS9SSWpIyWA";
        assertThat( verify( List.of( atEncodedPath ), "POST", "https://mgmt.example.com:8443/server:dump/a%2Fb/load", "another.access.token" ) ).as(
            "the path compares as it was sent, percent-encoding and all" ).isEqualTo( new Proven( thumbprint ) );
    }

    @Test
    void no_proof_and_several_proofs()
    {
        assertThat( verify( List.of(), "POST", TOKEN_URL ) ).isEqualTo( new DpopProofs.Absent() );
        final String one = key.proof( "POST", TOKEN_URL, now.getEpochSecond() );
        final String two = key.proof( "POST", TOKEN_URL, now.getEpochSecond() );
        assertThat( verify( List.of( one, two ), "POST", TOKEN_URL ) ).isInstanceOf( DpopProofs.Refused.class );
        assertThat( verify( one ) ).as( "refused together, neither was used" ).isInstanceOf( Proven.class );
    }

    @Test
    void what_is_not_a_proof_is_refused()
    {
        assertThat( verify( "" ) ).isInstanceOf( DpopProofs.Refused.class );
        assertThat( verify( "a.b" ) ).isInstanceOf( DpopProofs.Refused.class );
        assertThat( verify( "a.b.c.d" ) ).isInstanceOf( DpopProofs.Refused.class );
        assertThat( verify( "!.!.!" ) ).isInstanceOf( DpopProofs.Refused.class );
        assertThat( verify( "bnVsbA.bnVsbA.AA" ) ).as( "JSON null for header and claims" ).isInstanceOf( DpopProofs.Refused.class );
        assertThat( verify( "W10.W10.AA" ) ).as( "arrays" ).isInstanceOf( DpopProofs.Refused.class );
        final Map<String, Object> claims = DpopTestKey.claims( "POST", TOKEN_URL, now.getEpochSecond() );
        claims.put( "padding", "x".repeat( 2048 ) );
        assertThat( verify( key.sign( key.header(), claims ) ) ).as( "longer than a proof is" ).isInstanceOf( DpopProofs.Refused.class );
    }

    @Test
    void the_header_must_type_the_proof_and_carry_a_p256_public_key()
    {
        assertThat( withHeader( header -> header.put( "typ", "JWT" ) ) ).isInstanceOf( DpopProofs.Refused.class );
        assertThat( withHeader( header -> header.remove( "typ" ) ) ).isInstanceOf( DpopProofs.Refused.class );
        assertThat( withHeader( header -> header.put( "alg", "none" ) ) ).isInstanceOf( DpopProofs.Refused.class );
        assertThat( withHeader( header -> header.put( "alg", "HS256" ) ) ).isInstanceOf( DpopProofs.Refused.class );
        assertThat( withHeader( header -> header.put( "alg", "RS256" ) ) ).isInstanceOf( DpopProofs.Refused.class );
        assertThat( withHeader( header -> header.remove( "jwk" ) ) ).isInstanceOf( DpopProofs.Refused.class );
        assertThat( withHeader( header -> header.put( "jwk", "key" ) ) ).isInstanceOf( DpopProofs.Refused.class );
        assertThat( withJwk( jwk -> jwk.put( "d", "AA" ) ) ).as( "a private key" ).isInstanceOf( DpopProofs.Refused.class );
        assertThat( withJwk( jwk -> jwk.put( "kty", "RSA" ) ) ).isInstanceOf( DpopProofs.Refused.class );
        assertThat( withJwk( jwk -> jwk.put( "crv", "P-384" ) ) ).isInstanceOf( DpopProofs.Refused.class );
        assertThat( withJwk( jwk -> jwk.remove( "x" ) ) ).isInstanceOf( DpopProofs.Refused.class );
        assertThat( withJwk( jwk -> jwk.put( "y", "AA" ) ) ).as( "a short coordinate" ).isInstanceOf( DpopProofs.Refused.class );
        assertThat( withJwk( jwk -> jwk.put( "y", "!!" ) ) ).isInstanceOf( DpopProofs.Refused.class );
        assertThat( withJwk( jwk -> jwk.put( "y", jwk.get( "x" ) ) ) ).as( "a point off the curve" )
            .isEqualTo( new DpopProofs.Refused( "The DPoP proof carries no P-256 public key" ) );
        assertThat( withHeader( header -> header.put( "typ", "DPoP+JWT" ) ) ).as( "media types compare without case" )
            .isInstanceOf( Proven.class );
    }

    @Test
    void a_proof_with_critical_header_parameters_is_refused()
    {
        assertThat( withHeader( header -> {
            header.put( "crit", List.of( "custom-expiry" ) );
            header.put( "custom-expiry", 0 );
        } ) ).isEqualTo( new DpopProofs.Refused( "The DPoP proof has critical header parameters, and XP takes none" ) );
        assertThat( withHeader( header -> header.put( "crit", List.of() ) ) ).isInstanceOf( DpopProofs.Refused.class );
        assertThat( withHeader( header -> header.put( "custom-expiry", 0 ) ) ).as( "a parameter that is not critical is left alone" )
            .isInstanceOf( Proven.class );
    }

    @Test
    void the_signature_must_be_the_carried_keys()
    {
        final Map<String, Object> header = key.header();
        final String byAnother = new DpopTestKey().sign( header, DpopTestKey.claims( "POST", TOKEN_URL, now.getEpochSecond() ) );
        assertThat( verify( byAnother ) ).isEqualTo( new DpopProofs.Refused( "The DPoP proof's signature does not hold" ) );

        final String proof = key.proof( "POST", TOKEN_URL, now.getEpochSecond() );
        final String[] parts = proof.split( "\\." );
        final String otherClaims = key.proof( "POST", TOKEN_URL, now.getEpochSecond() ).split( "\\." )[1];
        assertThat( verify( parts[0] + "." + otherClaims + "." + parts[2] ) ).as( "claims swapped under the signature" )
            .isInstanceOf( DpopProofs.Refused.class );
        assertThat( verify( parts[0] + "." + parts[1] + "." ) ).isInstanceOf( DpopProofs.Refused.class );
        assertThat( verify( parts[0] + "." + parts[1] + "." + "A".repeat( 86 ) ) ).as( "r and s of zero" ).isInstanceOf( DpopProofs.Refused.class );
        assertThat( verify( proof ) ).isInstanceOf( Proven.class );
    }

    @Test
    void the_proof_is_for_the_requests_method_and_url()
    {
        assertThat( verify( key.proof( "GET", TOKEN_URL, now.getEpochSecond() ) ) ).isEqualTo(
            new DpopProofs.Refused( "The DPoP proof is for another method" ) );
        assertThat( verify( key.proof( "post", TOKEN_URL, now.getEpochSecond() ) ) ).isInstanceOf( DpopProofs.Refused.class );
        assertThat( withClaims( claims -> claims.remove( "htm" ) ) ).isInstanceOf( DpopProofs.Refused.class );

        assertThat( verify( key.proof( "POST", "https://admin.example.com/_/idprovider/other/token", now.getEpochSecond() ) ) ).isEqualTo(
            new DpopProofs.Refused( "The DPoP proof is for another URL" ) );
        assertThat( verify( key.proof( "POST", "http://admin.example.com/_/idprovider/system/token", now.getEpochSecond() ) ) ).isInstanceOf(
            DpopProofs.Refused.class );
        assertThat( verify( key.proof( "POST", "https://evil.example.com/_/idprovider/system/token", now.getEpochSecond() ) ) ).isInstanceOf(
            DpopProofs.Refused.class );
        assertThat( verify( key.proof( "POST", "https://admin.example.com:8443/_/idprovider/system/token", now.getEpochSecond() ) ) ).isInstanceOf(
            DpopProofs.Refused.class );
        assertThat( verify( key.proof( "POST", "/_/idprovider/system/token", now.getEpochSecond() ) ) ).isInstanceOf( DpopProofs.Refused.class );
        assertThat( verify( key.proof( "POST", "not a url", now.getEpochSecond() ) ) ).isInstanceOf( DpopProofs.Refused.class );
        assertThat( withClaims( claims -> claims.remove( "htu" ) ) ).isInstanceOf( DpopProofs.Refused.class );

        assertThat( verify( key.proof( "POST", TOKEN_URL + "?a=b#c", now.getEpochSecond() ) ) ).as( "query and fragment are left out" )
            .isInstanceOf( Proven.class );
        assertThat( verify( key.proof( "POST", "HTTPS://Admin.Example.com:443/_/idprovider/system/token", now.getEpochSecond() ) ) ).as(
            "scheme and host compare without case, the default port is no port" ).isInstanceOf( Proven.class );
    }

    @Test
    void urls_are_compared_in_one_form()
    {
        assertThat( DpopProofs.normalized( "HTTP://LocalHost:80" ) ).contains( "http://localhost/" );
        assertThat( DpopProofs.normalized( "http://localhost:4848/api/app?x=1#y" ) ).contains( "http://localhost:4848/api/app" );
        assertThat( DpopProofs.normalized( "https://[::1]:8443/a%20b" ) ).contains( "https://[::1]:8443/a%20b" );
        assertThat( DpopProofs.normalized( "https://user@example.com/" ) ).isEmpty();
        assertThat( DpopProofs.normalized( "mailto:someone@example.com" ) ).isEmpty();
        assertThat( DpopProofs.normalized( "/path" ) ).isEmpty();
        assertThat( DpopProofs.normalized( "http://exa mple.com/" ) ).isEmpty();
    }

    @Test
    void the_proof_is_issued_within_the_window()
    {
        final long issuedAt = now.getEpochSecond();
        assertThat( verify( key.proof( "POST", TOKEN_URL, issuedAt - DpopProofs.WINDOW_SECONDS ) ) ).isInstanceOf( Proven.class );
        assertThat( verify( key.proof( "POST", TOKEN_URL, issuedAt + DpopProofs.WINDOW_SECONDS ) ) ).isInstanceOf( Proven.class );
        assertThat( verify( key.proof( "POST", TOKEN_URL, issuedAt - DpopProofs.WINDOW_SECONDS - 1 ) ) ).isInstanceOf( DpopProofs.Refused.class );
        assertThat( verify( key.proof( "POST", TOKEN_URL, issuedAt + DpopProofs.WINDOW_SECONDS + 1 ) ) ).isInstanceOf( DpopProofs.Refused.class );
        assertThat( withClaims( claims -> claims.remove( "iat" ) ) ).isInstanceOf( DpopProofs.Refused.class );
        assertThat( withClaims( claims -> claims.put( "iat", String.valueOf( issuedAt ) ) ) ).isInstanceOf( DpopProofs.Refused.class );
    }

    @Test
    void an_issue_time_far_from_now_is_refused_however_far()
    {
        final long issuedAt = now.getEpochSecond();
        assertThat( verify( key.proof( "POST", TOKEN_URL, Long.MIN_VALUE + issuedAt ) ) ).as( "the difference to now does not fit a long" )
            .isInstanceOf( DpopProofs.Refused.class );
        assertThat( verify( key.proof( "POST", TOKEN_URL, Long.MIN_VALUE ) ) ).isInstanceOf( DpopProofs.Refused.class );
        assertThat( verify( key.proof( "POST", TOKEN_URL, Long.MAX_VALUE ) ) ).isInstanceOf( DpopProofs.Refused.class );
        assertThat( withClaims( claims -> claims.put( "iat", new BigInteger( "18446744073709551616" ).add( BigInteger.valueOf( issuedAt ) ) ) ) )
            .as( "a number that wraps around to now as a long" ).isInstanceOf( DpopProofs.Refused.class );
        assertThat( withClaims( claims -> claims.put( "iat", 1e300 ) ) ).isInstanceOf( DpopProofs.Refused.class );
        assertThat( withClaims( claims -> claims.put( "iat", issuedAt + 0.5 ) ) ).as( "a time with a fraction of a second, within the window" )
            .isInstanceOf( Proven.class );
    }

    @Test
    void with_an_access_token_the_proof_names_its_hash()
    {
        final long issuedAt = now.getEpochSecond();
        assertThat( verify( List.of( key.proof( "GET", RESOURCE_URL, issuedAt ) ), "GET", RESOURCE_URL, "the-token" ) ).isEqualTo(
            new DpopProofs.Refused( "The DPoP proof is for another access token" ) );
        assertThat( verify( List.of( key.proof( "GET", RESOURCE_URL, issuedAt, "another-token" ) ), "GET", RESOURCE_URL, "the-token" ) )
            .isInstanceOf( DpopProofs.Refused.class );
        assertThat( verify( List.of( key.proof( "POST", TOKEN_URL, issuedAt, "any-token" ) ), "POST", TOKEN_URL ) ).as(
            "without an access token the hash is not asked for" ).isInstanceOf( Proven.class );
        assertThat( DpopProofs.hashOf( "Kz~8mXK1EalYznwH-LC-1fBAo.4Ljp~zsPE_NeO.gxU" ) ).as( "the example of RFC 9449 section 7.1" )
            .isEqualTo( "fUHyO2r2Z3DZ53EsNrWBb0xWXoaNy59IiKCAqksmQEo" );
    }

    @Test
    void a_proof_is_taken_once()
    {
        final String proof = key.proof( "POST", TOKEN_URL, now.getEpochSecond() );
        assertThat( verify( proof ) ).isInstanceOf( Proven.class );
        assertThat( verify( proof ) ).isEqualTo( new UsedBefore() );

        final Map<String, Object> claims = DpopTestKey.claims( "POST", TOKEN_URL, now.getEpochSecond() );
        final DpopTestKey another = new DpopTestKey();
        assertThat( verify( key.sign( key.header(), claims ) ) ).isInstanceOf( Proven.class );
        assertThat( verify( another.sign( another.header(), claims ) ) ).as( "another key's proof may carry the same id" )
            .isInstanceOf( Proven.class );
        assertThat( verify( key.sign( key.header(), claims ) ) ).as( "signed again, it is the same proof" ).isEqualTo( new UsedBefore() );

        assertThat( withClaims( c -> c.remove( "jti" ) ) ).isInstanceOf( DpopProofs.Refused.class );
        assertThat( withClaims( c -> c.put( "jti", " " ) ) ).isInstanceOf( DpopProofs.Refused.class );
        assertThat( withClaims( c -> c.put( "jti", "x".repeat( 129 ) ) ) ).isInstanceOf( DpopProofs.Refused.class );
    }

    @Test
    void checking_a_proof_keeps_nothing()
    {
        final List<String> proof = List.of( key.proof( "POST", TOKEN_URL, now.getEpochSecond() ) );

        final DpopProofs.Result first = proofs.check( proof, "POST", TOKEN_URL );
        assertThat( first ).isInstanceOf( DpopProofs.Valid.class );
        assertThat( proofs.check( proof, "POST", TOKEN_URL ) ).as( "checked again, it holds as before" ).isEqualTo( first );
        assertThat( ( (DpopProofs.Valid) first ).keyThumbprint() ).isEqualTo( key.thumbprint() );

        assertThat( proofs.take( (DpopProofs.Valid) first ) ).isTrue();
        assertThat( proofs.take( (DpopProofs.Valid) first ) ).as( "taken once" ).isFalse();
        assertThat( proofs.check( proof, "POST", TOKEN_URL ) ).as( "a check does not say whether the proof was taken" ).isEqualTo( first );
    }

    @Test
    void a_refused_proof_is_not_counted_as_used()
    {
        final String early = key.proof( "POST", TOKEN_URL, now.getEpochSecond() + DpopProofs.WINDOW_SECONDS + 30 );
        assertThat( verify( early ) ).isInstanceOf( DpopProofs.Refused.class );
        now = now.plusSeconds( 30 );
        assertThat( verify( early ) ).isInstanceOf( Proven.class );
    }

    /**
     * The request proved possession of the key: its proof holds and was taken for the first time.
     */
    private record Proven(String keyThumbprint)
    {
    }

    /**
     * The request's proof holds and was taken before.
     */
    private record UsedBefore()
    {
    }

    private Object verify( final String proof )
    {
        return verify( List.of( proof ), "POST", TOKEN_URL );
    }

    private Object verify( final List<String> proofs, final String method, final String url )
    {
        return taken( this.proofs.check( proofs, method, url ) );
    }

    private Object verify( final List<String> proofs, final String method, final String url, final String accessToken )
    {
        return taken( this.proofs.check( proofs, method, url, accessToken ) );
    }

    private Object taken( final DpopProofs.Result result )
    {
        if ( result instanceof DpopProofs.Valid valid )
        {
            return proofs.take( valid ) ? new Proven( valid.keyThumbprint() ) : new UsedBefore();
        }
        return result;
    }

    private Object withHeader( final Consumer<Map<String, Object>> change )
    {
        final Map<String, Object> header = key.header();
        change.accept( header );
        return verify( key.sign( header, DpopTestKey.claims( "POST", TOKEN_URL, now.getEpochSecond() ) ) );
    }

    private Object withJwk( final Consumer<Map<String, Object>> change )
    {
        return withHeader( header -> {
            final Map<String, Object> jwk = new LinkedHashMap<>( key.jwk() );
            change.accept( jwk );
            header.put( "jwk", jwk );
        } );
    }

    private Object withClaims( final Consumer<Map<String, Object>> change )
    {
        final Map<String, Object> claims = DpopTestKey.claims( "POST", TOKEN_URL, now.getEpochSecond() );
        change.accept( claims );
        return verify( key.sign( key.header(), claims ) );
    }
}
