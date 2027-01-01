package com.enonic.xp.repo.impl.index;

import java.io.IOException;
import java.io.StringReader;

import org.apache.lucene.analysis.core.KeywordTokenizer;
import org.apache.lucene.analysis.core.LowerCaseFilter;
import org.apache.lucene.analysis.tokenattributes.CharTermAttribute;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class IndexValueNormalizerTest
{
    @ParameterizedTest
    @ValueSource(strings = {"/target/My Node", "/target/\u039f\u03a3", "/\u039f\u03a3/child", "/\u0130stanbul", "/\u00c6\u00d8\u00c5", "/\ud801\udc00"})
    void same_lower_case_as_in_index( final String value )
        throws IOException
    {
        assertThat( IndexValueNormalizer.normalize( value ) ).isEqualTo( analyze( value ) );
    }

    @Test
    void surrounding_whitespace_is_removed()
    {
        assertThat( IndexValueNormalizer.normalize( " Value " ) ).isEqualTo( "value" );
    }

    @Test
    void null_value()
    {
        assertThat( IndexValueNormalizer.normalize( null ) ).isNull();
    }

    private static String analyze( final String value )
        throws IOException
    {
        final KeywordTokenizer tokenizer = new KeywordTokenizer();
        tokenizer.setReader( new StringReader( value ) );
        try (LowerCaseFilter filter = new LowerCaseFilter( tokenizer ))
        {
            filter.reset();
            assertThat( filter.incrementToken() ).isTrue();
            return filter.getAttribute( CharTermAttribute.class ).toString();
        }
    }
}
