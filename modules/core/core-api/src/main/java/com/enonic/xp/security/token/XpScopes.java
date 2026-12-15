package com.enonic.xp.security.token;

import java.util.List;
import java.util.Set;

import org.jspecify.annotations.NullMarked;

import com.enonic.xp.annotation.PublicApi;
import com.enonic.xp.app.ApplicationKey;

/**
 * Defines the scopes that are built into XP.
 * <p>
 * {@link #GLOBAL} grants unrestricted access, including every scope that is defined by an application.
 * {@link #XP_READ} grants read access to everything that XP itself provides. The other scopes are named {@code <area>} or {@code <area>.read}. An area has a scope only where access to it remains limited
 * to that area. Modifying applications or users is equivalent to unrestricted access, therefore those areas have a
 * read scope only.
 * <p>
 * The management APIs require these scopes. A read request requires the read scope of the area of the API. Any other
 * request requires the scope of the area, or {@link #GLOBAL} if the area has no such scope. An API that belongs to
 * no area requires {@link #XP_READ} for a read request and {@link #GLOBAL} for any other request. An API of an application may require these scopes as well.
 * <p>
 * The scope identifiers are {@link #isReserved reserved}. The scopes belong to the {@link ApplicationKey#SYSTEM system}
 * application, which provides their localized titles and descriptions. The titles and descriptions defined in this
 * class are used when no localized phrase is available.
 */
@PublicApi
@NullMarked
public final class XpScopes
{
    /**
     * Unrestricted access. Includes every other scope, including scopes that are defined by applications.
     */
    public static final String GLOBAL = "global";

    /**
     * Read access to everything that XP itself provides. Includes the read scope of every area.
     */
    public static final String XP_READ = "xp.read";

    /**
     * Read and write access to content and projects.
     */
    public static final String CMS = "cms";

    /**
     * Read access to content and projects.
     */
    public static final String CMS_READ = "cms.read";

    /**
     * Read access to the installed applications and their state.
     */
    public static final String APP_READ = "app.read";

    /**
     * Read access to ID providers and their users, groups and roles.
     */
    public static final String IAM_READ = "iam.read";

    private static final Set<String> AREAS = Set.of( "global", "xp", "cms", "app", "iam" );

    private static final Scopes ALL = build();

    private XpScopes()
    {
    }

    /**
     * Returns the built-in scopes, ordered from the broadest to the narrowest.
     *
     * @return the built-in scopes
     */
    public static Scopes all()
    {
        return ALL;
    }

    /**
     * Checks whether a scope identifier is reserved for XP. An identifier is reserved if it is the name of a built-in
     * area ({@code <area>}) or starts with the name of a built-in area followed by a dot ({@code <area>.<name>}),
     * regardless of whether a scope with that identifier is currently defined. An application cannot define a scope
     * with a reserved identifier.
     *
     * @param id the scope identifier
     * @return {@code true} if the identifier is reserved, {@code false} otherwise
     */
    public static boolean isReserved( final String id )
    {
        return AREAS.contains( id.split( "\\.", 2 )[0] );
    }

    private static Scopes build()
    {
        return Scopes.from( List.of( scope( GLOBAL, "Full access", "Everything your account has access to", List.of( XP_READ, CMS ) ),
                                     scope( XP_READ, "Read-only access to XP",
                                            "Read everything in XP your account has access to, including users, settings and all data",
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
     * Returns the localization key of a scope phrase in the system application: {@code system.scope.<id>.<what>}.
     */
    private static String i18nKey( final String id, final String what )
    {
        return "system.scope." + id + "." + what;
    }
}
