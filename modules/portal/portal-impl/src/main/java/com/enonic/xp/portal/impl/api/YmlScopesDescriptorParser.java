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
 * Parses a scopes descriptor into the scopes that an application defines. The identifier of each scope is used
 * exactly as it is written in the descriptor.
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
     * Parses a scopes descriptor. A scope with a {@link XpScopes#isReserved reserved} identifier is skipped and removed
     * from the scopes that include it.
     *
     * @param yaml        the descriptor content
     * @param application the application that owns the descriptor
     * @return the scopes, in the order of the descriptor
     * @throws IllegalArgumentException if an identifier is not a valid scope name or is defined more than once, or if
     *                                  a scope includes an identifier that is not another scope of the descriptor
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
     * A scope definition of the descriptor.
     *
     * @param id          the scope identifier
     * @param title       the title shown on the consent page, as text or as text with an i18n key; {@code null} to
     *                    use the identifier
     * @param description the description of the access that the scope grants; may be {@code null}
     * @param includes    the identifiers of the scopes of the descriptor that this scope includes; {@code null} for
     *                    none
     * @param required    {@code true} if the user cannot deselect the scope when approving a request that asks for it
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
