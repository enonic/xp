package com.enonic.xp.security.token;

import java.util.List;
import java.util.Set;

import org.jspecify.annotations.NullMarked;

import com.enonic.xp.annotation.PublicApi;
import com.enonic.xp.app.ApplicationKey;

/**
 * The scopes XP defines for its own facilities. {@link #GLOBAL} is everything and {@link #GLOBAL_READ} reading
 * everything. Narrower scopes, named {@code <area>} and {@code <area>.read}, exist where granting an area on its own
 * stays within it: changing applications or users is as good as everything, so only reading them has a scope.
 * <p>
 * XP's management APIs accept them: reading an API takes the read scope of its area, anything else the area's own, or
 * {@link #GLOBAL} where the area has none. An API in no area takes the global ones. An application's API may accept
 * them too.
 * <p>
 * Their ids are {@link #isReserved reserved}, and they belong to the {@link ApplicationKey#SYSTEM system} application: its
 * phrases word them, and the titles and descriptions here are what is shown in a language it has no phrase for.
 */
@PublicApi
@NullMarked
public final class XpScopes
{
    /**
     * Everything.
     */
    public static final String GLOBAL = "global";

    /**
     * Reading everything {@link #GLOBAL} gives access to.
     */
    public static final String GLOBAL_READ = "global.read";

    /**
     * Content and projects.
     */
    public static final String CMS = "cms";

    /**
     * Reading content and projects.
     */
    public static final String CMS_READ = "cms.read";

    /**
     * Reading which applications are installed and how they are doing.
     */
    public static final String APP_READ = "app.read";

    /**
     * Reading id providers and their users, groups and roles.
     */
    public static final String IAM_READ = "iam.read";

    private static final Set<String> AREAS = Set.of( "global", "cms", "app", "iam" );

    private static final Scopes ALL = build();

    private XpScopes()
    {
    }

    /**
     * XP's scopes: the widest first.
     */
    public static Scopes all()
    {
        return ALL;
    }

    /**
     * Whether a scope's id is XP's to define: an area of XP's, {@code <area>}, or a name in one, {@code <area>.<name>},
     * whether or not XP defines that scope today. An application does not define such a scope.
     */
    public static boolean isReserved( final String id )
    {
        return AREAS.contains( id.split( "\\.", 2 )[0] );
    }

    private static Scopes build()
    {
        return Scopes.from( List.of( scope( GLOBAL, "Full access", "Do everything you can do", List.of( GLOBAL_READ, CMS ) ),
                                     scope( GLOBAL_READ, "Read-only access to everything",
                                            "Read everything you can read, including users, settings and all data",
                                            List.of( CMS_READ, APP_READ, IAM_READ ) ),
                                     scope( CMS, "Manage content", "Read and change content and projects", List.of( CMS_READ ) ),
                                     scope( CMS_READ, "Read content", "Read content and projects", List.of() ),
                                     scope( APP_READ, "Read applications", "Read which applications are installed", List.of() ),
                                     scope( IAM_READ, "Read users", "Read ID providers and their users, groups and roles",
                                            List.of() ) ) );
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
