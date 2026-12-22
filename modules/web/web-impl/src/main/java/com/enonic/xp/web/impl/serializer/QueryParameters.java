package com.enonic.xp.web.impl.serializer;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import com.google.common.collect.ListMultimap;
import com.google.common.collect.MultimapBuilder;

@NullMarked
final class QueryParameters
{
    private QueryParameters()
    {
    }

    static ListMultimap<String, String> parse( final @Nullable String query )
    {
        final ListMultimap<String, String> params = MultimapBuilder.linkedHashKeys().arrayListValues().build();
        if ( query == null || query.isBlank() )
        {
            return params;
        }

        final Token token = new Token( query.length() );
        String name = null;
        int i = 0;
        while ( i < query.length() )
        {
            final char c = query.charAt( i );
            switch ( c )
            {
                case '&' ->
                {
                    add( params, name, token.take() );
                    name = null;
                }
                case '=' ->
                {
                    if ( name == null )
                    {
                        name = token.take();
                    }
                    else
                    {
                        token.append( c );
                    }
                }
                case '+' -> token.append( ' ' );
                case '%' ->
                {
                    if ( i + 2 >= query.length() )
                    {
                        throw new IllegalArgumentException( "Incomplete percent-encoding in query string" );
                    }
                    token.append( (byte) ( hexDigit( query.charAt( i + 1 ) ) << 4 | hexDigit( query.charAt( i + 2 ) ) ) );
                    i += 2;
                }
                default -> token.append( c );
            }
            i++;
        }
        add( params, name, token.take() );
        return params;
    }

    private static void add( final ListMultimap<String, String> params, final @Nullable String name, final String value )
    {
        if ( name != null )
        {
            params.put( name, value );
        }
        else if ( !value.isEmpty() )
        {
            params.put( value, "" );
        }
    }

    private static int hexDigit( final char c )
    {
        if ( c >= '0' && c <= '9' )
        {
            return c - '0';
        }
        if ( c >= 'a' && c <= 'f' )
        {
            return c - 'a' + 10;
        }
        if ( c >= 'A' && c <= 'F' )
        {
            return c - 'A' + 10;
        }
        throw new IllegalArgumentException( "Invalid percent-encoding in query string" );
    }

    private static final class Token
    {
        private final StringBuilder chars = new StringBuilder();

        private final ByteBuffer bytes;

        private final CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput( CodingErrorAction.REPORT )
            .onUnmappableCharacter( CodingErrorAction.REPORT );

        Token( final int queryLength )
        {
            this.bytes = ByteBuffer.allocate( queryLength / 3 );
        }

        void append( final char c )
        {
            decodeBytes();
            this.chars.append( c );
        }

        void append( final byte b )
        {
            this.bytes.put( b );
        }

        String take()
        {
            decodeBytes();
            final String value = this.chars.toString();
            this.chars.setLength( 0 );
            return value;
        }

        private void decodeBytes()
        {
            if ( this.bytes.position() == 0 )
            {
                return;
            }
            this.bytes.flip();
            try
            {
                this.chars.append( this.decoder.decode( this.bytes ) );
            }
            catch ( CharacterCodingException e )
            {
                throw new IllegalArgumentException( "Invalid UTF-8 in query string", e );
            }
            this.bytes.clear();
        }
    }
}
