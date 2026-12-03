package com.enonic.xp.portal.impl.idprovider;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.Signature;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * A client's DPoP key in tests: signs proofs the way a client does, and any other JWT a test wants signed.
 */
final class DpopTestKey
{
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final Base64.Encoder B64 = Base64.getUrlEncoder().withoutPadding();

    private final KeyPair keyPair;

    DpopTestKey()
    {
        try
        {
            final KeyPairGenerator generator = KeyPairGenerator.getInstance( "EC" );
            generator.initialize( new ECGenParameterSpec( "secp256r1" ) );
            this.keyPair = generator.generateKeyPair();
        }
        catch ( GeneralSecurityException e )
        {
            throw new IllegalStateException( e );
        }
    }

    Map<String, Object> jwk()
    {
        final ECPublicKey publicKey = (ECPublicKey) keyPair.getPublic();
        final Map<String, Object> jwk = new LinkedHashMap<>();
        jwk.put( "kty", "EC" );
        jwk.put( "crv", "P-256" );
        jwk.put( "x", coordinate( publicKey.getW().getAffineX() ) );
        jwk.put( "y", coordinate( publicKey.getW().getAffineY() ) );
        return jwk;
    }

    String thumbprint()
    {
        final Map<String, Object> jwk = jwk();
        final String canonical = "{\"crv\":\"P-256\",\"kty\":\"EC\",\"x\":\"" + jwk.get( "x" ) + "\",\"y\":\"" + jwk.get( "y" ) + "\"}";
        return B64.encodeToString( sha256( canonical ) );
    }

    Map<String, Object> header()
    {
        final Map<String, Object> header = new LinkedHashMap<>();
        header.put( "typ", "dpop+jwt" );
        header.put( "alg", "ES256" );
        header.put( "jwk", jwk() );
        return header;
    }

    static Map<String, Object> claims( final String method, final String url, final long issuedAt )
    {
        final Map<String, Object> claims = new LinkedHashMap<>();
        claims.put( "jti", UUID.randomUUID().toString() );
        claims.put( "htm", method );
        claims.put( "htu", url );
        claims.put( "iat", issuedAt );
        return claims;
    }

    static String hashOf( final String accessToken )
    {
        return B64.encodeToString( sha256( accessToken ) );
    }

    String proof( final String method, final String url, final long issuedAt )
    {
        return sign( header(), claims( method, url, issuedAt ) );
    }

    String proof( final String method, final String url, final long issuedAt, final String accessToken )
    {
        final Map<String, Object> claims = claims( method, url, issuedAt );
        claims.put( "ath", hashOf( accessToken ) );
        return sign( header(), claims );
    }

    String sign( final Map<String, Object> header, final Map<String, Object> claims )
    {
        try
        {
            final String signed = B64.encodeToString( MAPPER.writeValueAsBytes( header ) ) + "." + B64.encodeToString( MAPPER.writeValueAsBytes( claims ) );
            final Signature signer = Signature.getInstance( "SHA256withECDSAinP1363Format" );
            signer.initSign( keyPair.getPrivate() );
            signer.update( signed.getBytes( StandardCharsets.US_ASCII ) );
            return signed + "." + B64.encodeToString( signer.sign() );
        }
        catch ( GeneralSecurityException | JsonProcessingException e )
        {
            throw new IllegalStateException( e );
        }
    }

    private static String coordinate( final BigInteger value )
    {
        final byte[] bytes = value.toByteArray();
        final byte[] fixed = new byte[32];
        final int length = Math.min( bytes.length, 32 );
        System.arraycopy( bytes, bytes.length - length, fixed, 32 - length, length );
        return B64.encodeToString( fixed );
    }

    private static byte[] sha256( final String text )
    {
        try
        {
            return MessageDigest.getInstance( "SHA-256" ).digest( text.getBytes( StandardCharsets.US_ASCII ) );
        }
        catch ( GeneralSecurityException e )
        {
            throw new IllegalStateException( e );
        }
    }
}
