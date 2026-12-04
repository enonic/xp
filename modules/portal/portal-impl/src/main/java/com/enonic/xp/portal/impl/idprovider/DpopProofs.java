package com.enonic.xp.portal.impl.idprovider;

import java.io.IOException;
import java.math.BigInteger;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.security.AlgorithmParameters;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.ECFieldFp;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.security.spec.ECPoint;
import java.security.spec.ECPublicKeySpec;
import java.security.spec.EllipticCurve;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.servlet.http.HttpServletRequest;

import com.enonic.xp.core.internal.json.ObjectMapperHelper;
import com.enonic.xp.core.internal.security.MessageDigests;
import com.enonic.xp.shared.SharedMap;
import com.enonic.xp.shared.SharedMapService;

/**
 * DPoP proofs (RFC 9449) as XP takes them: a JWT typed {@code dpop+jwt}, signed {@value #ALGORITHM}
 * by the P-256 key its {@code jwk} header carries, with no critical header parameters
 * ({@code crit}, RFC 7515 section 4.1.11), naming the method ({@code htm}) and the URL
 * ({@code htu}, compared without query and fragment) of the request it came with, issued
 * ({@code iat}) within {@value #WINDOW_SECONDS} seconds of now, and, with an access token, carrying
 * the token's hash ({@code ath}). XP sends no nonce.
 * <p>
 * A proof counts once. Checking one keeps nothing, so a request is checked for the credentials it
 * came with first, and its proof is taken as they are acted on, in the same step where a credential
 * is consumed: taking keeps the proof's {@code jti} in a shared map for as long as the proof could be
 * presented again, on any node. A request without credentials that hold leaves nothing behind.
 */
@NullMarked
final class DpopProofs
{
    static final String HEADER = "DPoP";

    static final String ALGORITHM = "ES256";

    static final String MAP_NAME = "com.enonic.xp.portal.idprovider.dpop";

    static final int WINDOW_SECONDS = 60;

    private static final String TYPE = "dpop+jwt";

    private static final int MAX_LENGTH = 2048;

    private static final int MAX_ID_LENGTH = 128;

    private static final int COORDINATE_BYTES = 32;

    private static final int SIGNATURE_BYTES = 64;

    private static final int SEEN_TTL_SECONDS = 2 * WINDOW_SECONDS + 10;

    private static final ObjectMapper MAPPER = ObjectMapperHelper.create();

    private static final Base64.Encoder B64 = Base64.getUrlEncoder().withoutPadding();

    private static final Base64.Decoder B64D = Base64.getUrlDecoder();

    private static final ECParameterSpec P256 = p256();

    private final SharedMap<String, Boolean> seen;

    private final Clock clock;

    DpopProofs( final SharedMapService sharedMapService, final Clock clock )
    {
        this.seen = sharedMapService.getSharedMap( MAP_NAME );
        this.clock = clock;
    }

    /**
     * What a request's proofs come to: none, one that holds for the request, or one that does not.
     */
    sealed interface Result
        permits Absent, Valid, Refused
    {
    }

    /**
     * The request carries no proof.
     */
    record Absent()
        implements Result
    {
    }

    /**
     * The proof holds for the request and is signed by the key with this JWK SHA-256 thumbprint
     * (RFC 7638). It proves possession of the key once it is {@link #take taken}.
     *
     * @param id the proof's {@code jti}
     */
    record Valid(String keyThumbprint, String id)
        implements Result
    {
    }

    /**
     * The proof does not hold, for a reason fit to tell the client.
     */
    record Refused(String reason)
        implements Result
    {
    }

    /**
     * The proofs a request carries; a request with one proof is the only one that can prove anything.
     */
    static List<String> headers( final HttpServletRequest request )
    {
        final var values = request.getHeaders( HEADER );
        return values == null ? List.of() : Collections.list( values );
    }

    /**
     * Checks the proofs of a request that carries no access token, as at the token endpoint. Keeps nothing.
     *
     * @param url the URL the request came to, as the client sees it
     */
    Result check( final List<String> proofs, final String method, final String url )
    {
        return check( proofs, method, url, Optional.empty() );
    }

    /**
     * Checks the proofs of a request that carries the access token. Keeps nothing.
     *
     * @param url the URL the request came to, as the client sees it
     */
    Result check( final List<String> proofs, final String method, final String url, final String accessToken )
    {
        return check( proofs, method, url, Optional.of( accessToken ) );
    }

    /**
     * Takes the proof as used, on every node, for as long as it could be presented again. False if
     * it was taken before.
     */
    boolean take( final Valid proof )
    {
        final List<Boolean> first = new ArrayList<>( 1 );
        seen.modify( seenKey( proof ), value -> {
            if ( value == null )
            {
                first.add( Boolean.TRUE );
            }
            return Boolean.TRUE;
        }, SEEN_TTL_SECONDS );
        return !first.isEmpty();
    }

    /**
     * Whether the proof was taken before. Keeps nothing.
     */
    boolean isTaken( final Valid proof )
    {
        return seen.get( seenKey( proof ) ) != null;
    }

    private static String seenKey( final Valid proof )
    {
        return proof.keyThumbprint() + ":" + proof.id();
    }

    private Result check( final List<String> proofs, final String method, final String url, final Optional<String> accessToken )
    {
        if ( proofs.isEmpty() )
        {
            return new Absent();
        }
        if ( proofs.size() > 1 )
        {
            return new Refused( "More than one DPoP proof" );
        }
        final String proof = proofs.getFirst().trim();
        final String[] parts = proof.split( "\\.", -1 );
        if ( proof.length() > MAX_LENGTH || parts.length != 3 )
        {
            return new Refused( "The DPoP proof is not a JWT" );
        }
        final JsonNode header;
        final JsonNode claims;
        final byte[] signature;
        try
        {
            header = MAPPER.readTree( B64D.decode( parts[0] ) );
            claims = MAPPER.readTree( B64D.decode( parts[1] ) );
            signature = B64D.decode( parts[2] );
        }
        catch ( IllegalArgumentException | IOException e )
        {
            return new Refused( "The DPoP proof is not a JWT" );
        }
        if ( header == null || claims == null || !header.isObject() || !claims.isObject() )
        {
            return new Refused( "The DPoP proof is not a JWT" );
        }
        if ( !TYPE.equalsIgnoreCase( text( header, "typ" ) ) )
        {
            return new Refused( "The DPoP proof is not typed " + TYPE );
        }
        if ( !ALGORITHM.equals( text( header, "alg" ) ) )
        {
            return new Refused( "The DPoP proof is not signed with " + ALGORITHM );
        }
        if ( header.has( "crit" ) )
        {
            return new Refused( "The DPoP proof has critical header parameters, and XP takes none" );
        }
        final Optional<Key> key = key( header.get( "jwk" ) );
        if ( key.isEmpty() )
        {
            return new Refused( "The DPoP proof carries no P-256 public key" );
        }
        if ( !isSigned( parts[0] + "." + parts[1], signature, key.get().publicKey() ) )
        {
            return new Refused( "The DPoP proof's signature does not hold" );
        }
        final String id = text( claims, "jti" );
        if ( id == null || id.isBlank() || id.length() > MAX_ID_LENGTH )
        {
            return new Refused( "The DPoP proof has no usable jti" );
        }
        if ( !method.equals( text( claims, "htm" ) ) )
        {
            return new Refused( "The DPoP proof is for another method" );
        }
        final Optional<String> requested = normalized( url );
        final String htu = text( claims, "htu" );
        if ( requested.isEmpty() || htu == null || !requested.equals( normalized( htu ) ) )
        {
            return new Refused( "The DPoP proof is for another URL" );
        }
        final long now = clock.instant().getEpochSecond();
        final JsonNode issuedAt = claims.get( "iat" );
        if ( issuedAt == null || !issuedAt.isNumber() || !issuedAt.canConvertToLong() || issuedAt.asLong() < now - WINDOW_SECONDS ||
            issuedAt.asLong() > now + WINDOW_SECONDS )
        {
            return new Refused( "The DPoP proof was not issued within " + WINDOW_SECONDS + " seconds of now" );
        }
        if ( accessToken.isPresent() && !isHashOf( text( claims, "ath" ), accessToken.get() ) )
        {
            return new Refused( "The DPoP proof is for another access token" );
        }
        return new Valid( key.get().thumbprint(), id );
    }

    /**
     * A URL in the form two URLs for the same request compare equal in: lower-case scheme and host,
     * no default port, a path, and neither query nor fragment. Empty for anything else.
     */
    static Optional<String> normalized( final String url )
    {
        final URI uri;
        try
        {
            uri = new URI( url );
        }
        catch ( URISyntaxException e )
        {
            return Optional.empty();
        }
        final String scheme = uri.getScheme();
        final String host = uri.getHost();
        if ( scheme == null || host == null || uri.getRawUserInfo() != null )
        {
            return Optional.empty();
        }
        final String path = uri.getRawPath() == null || uri.getRawPath().isEmpty() ? "/" : uri.getRawPath();
        return Optional.of(
            OAuthMetadata.origin( scheme.toLowerCase( Locale.ROOT ), host.toLowerCase( Locale.ROOT ), uri.getPort() ) + path );
    }

    /**
     * The hash of an access token as a proof names it: the base64url SHA-256 of its ASCII form.
     */
    static String hashOf( final String accessToken )
    {
        return B64.encodeToString( MessageDigests.sha256().digest( accessToken.getBytes( StandardCharsets.US_ASCII ) ) );
    }

    private static boolean isHashOf( final @Nullable String hash, final String accessToken )
    {
        return hash != null &&
            MessageDigest.isEqual( hash.getBytes( StandardCharsets.US_ASCII ), hashOf( accessToken ).getBytes( StandardCharsets.US_ASCII ) );
    }

    private record Key(PublicKey publicKey, String thumbprint)
    {
    }

    private static Optional<Key> key( final @Nullable JsonNode jwk )
    {
        if ( jwk == null || !jwk.isObject() || jwk.has( "d" ) || !"EC".equals( text( jwk, "kty" ) ) || !"P-256".equals( text( jwk, "crv" ) ) )
        {
            return Optional.empty();
        }
        final byte[] x;
        final byte[] y;
        try
        {
            x = B64D.decode( String.valueOf( text( jwk, "x" ) ) );
            y = B64D.decode( String.valueOf( text( jwk, "y" ) ) );
        }
        catch ( IllegalArgumentException e )
        {
            return Optional.empty();
        }
        if ( x.length != COORDINATE_BYTES || y.length != COORDINATE_BYTES )
        {
            return Optional.empty();
        }
        final ECPoint point = new ECPoint( new BigInteger( 1, x ), new BigInteger( 1, y ) );
        if ( !isOnCurve( point ) )
        {
            return Optional.empty();
        }
        try
        {
            final PublicKey publicKey = KeyFactory.getInstance( "EC" ).generatePublic( new ECPublicKeySpec( point, P256 ) );
            final String canonical =
                "{\"crv\":\"P-256\",\"kty\":\"EC\",\"x\":\"" + B64.encodeToString( x ) + "\",\"y\":\"" + B64.encodeToString( y ) + "\"}";
            return Optional.of(
                new Key( publicKey, B64.encodeToString( MessageDigests.sha256().digest( canonical.getBytes( StandardCharsets.US_ASCII ) ) ) ) );
        }
        catch ( GeneralSecurityException e )
        {
            return Optional.empty();
        }
    }

    private static boolean isOnCurve( final ECPoint point )
    {
        final EllipticCurve curve = P256.getCurve();
        final BigInteger p = ( (ECFieldFp) curve.getField() ).getP();
        final BigInteger x = point.getAffineX();
        final BigInteger y = point.getAffineY();
        if ( x.compareTo( p ) >= 0 || y.compareTo( p ) >= 0 )
        {
            return false;
        }
        final BigInteger right = x.pow( 3 ).add( curve.getA().multiply( x ) ).add( curve.getB() ).mod( p );
        return y.pow( 2 ).mod( p ).equals( right );
    }

    private static boolean isSigned( final String signed, final byte[] signature, final PublicKey key )
    {
        if ( signature.length != SIGNATURE_BYTES )
        {
            return false;
        }
        try
        {
            final Signature verifier = Signature.getInstance( "SHA256withECDSAinP1363Format" );
            verifier.initVerify( key );
            verifier.update( signed.getBytes( StandardCharsets.US_ASCII ) );
            return verifier.verify( signature );
        }
        catch ( GeneralSecurityException e )
        {
            return false;
        }
    }

    private static @Nullable String text( final JsonNode node, final String name )
    {
        final JsonNode value = node.get( name );
        return value != null && value.isTextual() ? value.asText() : null;
    }

    private static ECParameterSpec p256()
    {
        try
        {
            final AlgorithmParameters parameters = AlgorithmParameters.getInstance( "EC" );
            parameters.init( new ECGenParameterSpec( "secp256r1" ) );
            return parameters.getParameterSpec( ECParameterSpec.class );
        }
        catch ( GeneralSecurityException e )
        {
            throw new IllegalStateException( e );
        }
    }
}
