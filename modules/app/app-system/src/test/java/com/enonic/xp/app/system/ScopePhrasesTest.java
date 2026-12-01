package com.enonic.xp.app.system;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

import org.junit.jupiter.api.Test;

import com.enonic.xp.security.token.XpScopes;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * XP's scopes name phrases of this application. The default bundle has every one of them, with the text the scope
 * carries in code for a language without the phrase.
 */
class ScopePhrasesTest
{
    @Test
    void the_default_bundle_words_every_scope_of_xp()
        throws Exception
    {
        final Properties phrases = new Properties();
        try (InputStream in = getClass().getResourceAsStream( "/i18n/phrases.properties" ))
        {
            phrases.load( new InputStreamReader( in, StandardCharsets.UTF_8 ) );
        }

        assertThat( XpScopes.all() ).isNotEmpty().allSatisfy( scope -> {
            assertThat( phrases.getProperty( scope.getTitleI18nKey() ) ).as( scope.getTitleI18nKey() ).isEqualTo( scope.getTitle() );
            assertThat( phrases.getProperty( scope.getDescriptionI18nKey() ) ).as( scope.getDescriptionI18nKey() )
                .isEqualTo( scope.getDescription() );
        } );
        assertThat( phrases.stringPropertyNames() ).filteredOn( key -> key.startsWith( "system.scope." ) )
            .as( "no phrase for a scope XP does not have" )
            .hasSize( XpScopes.all().getSize() * 2 );
    }
}
