package com.enonic.xp.index;

import org.junit.jupiter.api.Test;

import nl.jqno.equalsverifier.EqualsVerifier;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PatternIndexConfigDocumentTest
{
    @Test
    void pattern_best_match()
    {
        final PatternIndexConfigDocument config = PatternIndexConfigDocument.create().
            add( "page", IndexConfig.MINIMAL ).
            add( "page.region.another", IndexConfig.BY_TYPE ).
            add( "page.region.component.textcomponent.text", IndexConfig.FULLTEXT ).
            build();

        assertEquals( IndexConfig.FULLTEXT,
                      config.getConfigForPath( IndexPath.from( String.join( ".","page", "region", "component", "textcomponent", "text" ) ) ) );
        assertEquals( IndexConfig.MINIMAL, config.getConfigForPath( IndexPath.from( "page" ) ) );
        assertEquals( IndexConfig.MINIMAL, config.getConfigForPath( IndexPath.from( "page.region" ) ) );
        assertEquals( IndexConfig.BY_TYPE, config.getConfigForPath( IndexPath.from( "page.region.another.fisk.ost" ) ) );
    }

    @Test
    void no_match_use_default()
    {
        final PatternIndexConfigDocument config = PatternIndexConfigDocument.create().
            add( "page", IndexConfig.NONE ).
            add( "page.region", IndexConfig.FULLTEXT ).
            add( "page.region.**", IndexConfig.FULLTEXT ).
            defaultConfig( IndexConfig.MINIMAL ).
            build();

        assertEquals( IndexConfig.MINIMAL, config.getConfigForPath( IndexPath.from( "site.data.ost" ) ) );
        assertEquals( IndexConfig.NONE, config.getConfigForPath( IndexPath.from( "page" ) ) );
        assertEquals( IndexConfig.FULLTEXT, config.getConfigForPath( IndexPath.from( "page.region" ) ) );
    }

    @Test
    void pattern_wildcard_match()
    {
        final PatternIndexConfigDocument config = PatternIndexConfigDocument.create().
            add( "page", IndexConfig.MINIMAL ).
            add( "page.regions.**.text", IndexConfig.FULLTEXT ).
            add( "page.regions.*.center.*.text", IndexConfig.NONE ).
            build();

        assertEquals( IndexConfig.FULLTEXT, config.getConfigForPath(
            IndexPath.from( "page.regions.main.components.regions.fisk.components.text" ) ) );
        assertEquals( IndexConfig.NONE,
                      config.getConfigForPath( IndexPath.from( "page.regions.main.center.components.text" ) ) );
        assertEquals( IndexConfig.MINIMAL, config.getConfigForPath( IndexPath.from( "page" ) ) );
        assertEquals( IndexConfig.MINIMAL, config.getConfigForPath( IndexPath.from( "page.region" ) ) );
    }

    @Test
    void literal_pattern_with_regex_characters_matches_by_prefix()
    {
        final PatternIndexConfigDocument config = PatternIndexConfigDocument.create()
            .add( "a+b.c(d|e", IndexConfig.FULLTEXT )
            .defaultConfig( IndexConfig.MINIMAL )
            .build();

        assertEquals( IndexConfig.FULLTEXT, config.getConfigForPath( IndexPath.from( "a+b.c(d|e" ) ) );
        assertEquals( IndexConfig.FULLTEXT, config.getConfigForPath( IndexPath.from( "a+b.c(d|e.f" ) ) );
        assertEquals( IndexConfig.MINIMAL, config.getConfigForPath( IndexPath.from( "aab.c" ) ) );
    }

    @Test
    void every_glob_construct_matches()
    {
        final PatternIndexConfigDocument config = PatternIndexConfigDocument.create()
            .add( "single.a?c", IndexConfig.FULLTEXT )
            .add( "class.[ab]x", IndexConfig.PATH )
            .add( "group.{one,two}", IndexConfig.NGRAM )
            .add( "escaped.a\\*", IndexConfig.NONE )
            .defaultConfig( IndexConfig.MINIMAL )
            .build();

        assertEquals( IndexConfig.FULLTEXT, config.getConfigForPath( IndexPath.from( "single.abc" ) ) );
        assertEquals( IndexConfig.PATH, config.getConfigForPath( IndexPath.from( "class.bx" ) ) );
        assertEquals( IndexConfig.NGRAM, config.getConfigForPath( IndexPath.from( "group.two" ) ) );
        assertEquals( IndexConfig.NONE, config.getConfigForPath( IndexPath.from( "escaped.a*" ) ) );
        assertEquals( IndexConfig.MINIMAL, config.getConfigForPath( IndexPath.from( "group.three" ) ) );
    }

    @Test
    void equalsContract()
    {
        EqualsVerifier.forClass( PatternIndexConfigDocument.class ).withIgnoredFields( "pathIndexConfigMap" ).verify();
    }
}
