package com.enonic.xp.portal.impl.api;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import com.enonic.xp.app.ApplicationKey;
import com.enonic.xp.core.impl.schema.YmlParserBase;
import com.enonic.xp.schema.LocalizedText;
import com.enonic.xp.security.token.Scope;
import com.enonic.xp.security.token.Scopes;
import com.enonic.xp.security.token.XpScopes;

import static com.google.common.base.Preconditions.checkArgument;

/**
 * Reads a scopes descriptor: the scopes an application defines, each with the id a client asks for and a token
 * carries, as it is written.
 */
@NullMarked
public final class YmlScopesDescriptorParser
{
    private static final Logger LOG = LoggerFactory.getLogger( YmlScopesDescriptorParser.class );

    private static final YmlParserBase PARSER = new YmlParserBase();

    private YmlScopesDescriptorParser()
    {
    }

    /**
     * The scopes of a descriptor, in its order. A scope whose id is {@link XpScopes#isReserved XP's to define} is left
     * out, with what includes it no longer including it.
     *
     * @throws IllegalArgumentException when an id is not a scope name or is defined twice, or a scope includes what
     *                                  is not another scope of the descriptor
     */
    public static Scopes parse( final String resource, final ApplicationKey application )
    {
        final List<Definition> defined = PARSER.parse( "Scopes", resource, Descriptor.class, application ).scopes();
        final Set<String> ids = defined.stream().map( Definition::id ).collect( Collectors.toSet() );
        checkArgument( ids.size() == defined.size(), "a scope is defined twice" );
        defined.forEach( scope -> scope.includes()
            .forEach( included -> checkArgument( ids.contains( included ) && !included.equals( scope.id() ),
                                                 "scope [%s] includes [%s], which is not another scope of the descriptor", scope.id(),
                                                 included ) ) );
        final Set<String> reserved = ids.stream().filter( XpScopes::isReserved ).collect( Collectors.toSet() );
        if ( !reserved.isEmpty() )
        {
            LOG.warn( "Application [{}] defines {}, which are XP's to define, so they are left out", application, reserved );
        }
        return defined.stream()
            .filter( scope -> !reserved.contains( scope.id() ) )
            .map( scope -> Scope.create()
                .id( scope.id() )
                .application( application )
                .title( scope.title() == null ? null : scope.title().text() )
                .titleI18nKey( scope.title() == null ? null : scope.title().i18n() )
                .description( scope.description() == null ? null : scope.description().text() )
                .descriptionI18nKey( scope.description() == null ? null : scope.description().i18n() )
                .includes( scope.includes().stream().filter( included -> !reserved.contains( included ) ).toList() )
                .required( scope.required() )
                .build() )
            .collect( Scopes.collector() );
    }

    @JsonIgnoreProperties("kind")
    private record Descriptor(@Nullable List<Definition> scopes)
    {
        private Descriptor
        {
            scopes = scopes == null ? List.of() : List.copyOf( scopes );
        }
    }

    /**
     * A scope as the descriptor defines it.
     *
     * @param id          the scope's id
     * @param title       a short title for the consent page, as text or as text with an i18n key, or null for the id
     * @param description what approving the scope allows, in the user's words, or null
     * @param includes    the ids of the descriptor's scopes this one includes, or null for none
     * @param required    whether the user may not drop the scope when approving a request that names it
     */
    private record Definition(String id, @Nullable LocalizedText title, @Nullable LocalizedText description,
                              @Nullable List<String> includes, boolean required)
    {
        private Definition
        {
            checkArgument( id != null, "a scope has no id" );
            includes = includes == null ? List.of() : List.copyOf( includes );
        }
    }
}
