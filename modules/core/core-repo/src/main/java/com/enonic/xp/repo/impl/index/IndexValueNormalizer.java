package com.enonic.xp.repo.impl.index;

public class IndexValueNormalizer
{
    public static String normalize( final String value )
    {
        return value == null ? null : lowerCase( value.trim() );
    }

    private static String lowerCase( final String value )
    {
        return value.codePoints()
            .map( Character::toLowerCase )
            .collect( StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append )
            .toString();
    }
}
