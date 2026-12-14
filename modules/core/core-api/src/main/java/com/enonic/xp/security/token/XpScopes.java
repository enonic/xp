package com.enonic.xp.security.token;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.jspecify.annotations.NullMarked;

import com.enonic.xp.annotation.PublicApi;
import com.enonic.xp.app.ApplicationKey;

/**
 * The scopes XP defines for its own facilities. {@link #GLOBAL} is everything and {@link #GLOBAL_READ} reading
 * everything. An area that is worth granting on its own has a scope named after it, for full access to the area, and
 * one for reading it, {@code <area>.read}, which the former includes.
 * <p>
 * XP's management APIs accept them: reading an API takes the read scope of its area, anything else the area's own. An
 * API in no area takes the global ones. An application's API may accept them too.
 * <p>
 * Their ids have no application prefix, and they belong to the {@link ApplicationKey#SYSTEM system} application: its
 * phrases word them, and the titles and descriptions here are what is shown in a language it has no phrase for.
 */
@PublicApi
@NullMarked
public final class XpScopes
{
    /**
     * Content and projects.
     */
    public static final String CONTENT = "content";

    /**
     * Applications: installing, starting and stopping them.
     */
    public static final String APP = "app";

    /**
     * Everything.
     */
    public static final String GLOBAL = "global";

    /**
     * Reading everything {@link #GLOBAL} gives access to.
     */
    public static final String GLOBAL_READ = "global.read";

    private static final List<String> AREAS = List.of( CONTENT, APP );

    private static final Scopes ALL = build();

    private XpScopes()
    {
    }

    /**
     * The read scope of an area, or of everything: {@code <area>.read}.
     *
     * @param area an area's scope, or {@link #GLOBAL}
     */
    public static String read( final String area )
    {
        return area + ".read";
    }

    /**
     * XP's scopes: the widest first, then each area's scope followed by its read scope.
     */
    public static Scopes all()
    {
        return ALL;
    }

    private static Scopes build()
    {
        final List<Scope> scopes = new ArrayList<>();
        final List<String> everything = new ArrayList<>( AREAS );
        everything.add( GLOBAL_READ );
        scopes.add( scope( GLOBAL, "Full access", "Do everything you can do", everything ) );
        scopes.add( scope( GLOBAL_READ, "Read-only access to everything",
                           "Read everything you can read, including users, settings and all data",
                           AREAS.stream().map( XpScopes::read ).toList() ) );
        add( scopes, CONTENT, "content", "content and projects" );
        add( scopes, APP, "applications", "applications" );
        return Scopes.from( scopes );
    }

    private static void add( final List<Scope> scopes, final String area, final String name, final String what )
    {
        scopes.add( scope( area, "Manage " + name, "Read and change " + what, List.of( read( area ) ) ) );
        scopes.add( scope( read( area ), "Read " + name, "Read " + what, List.of() ) );
    }

    private static Scope scope( final String id, final String title, final String description, final List<String> includes )
    {
        return Scope.create()
            .id( id )
            .application( ApplicationKey.SYSTEM )
            .title( title )
            .titleI18nKey( i18nKey( id, "title" ) )
            .description( description )
            .descriptionI18nKey( i18nKey( id, "description" ) )
            .includes( Set.copyOf( includes ) )
            .build();
    }

    /**
     * The key of a scope's phrase among the system application's: {@code system.scope.<id>.<what>}.
     */
    private static String i18nKey( final String id, final String what )
    {
        return "system.scope." + id + "." + what;
    }
}
