package com.enonic.xp.lib.auth;

import java.util.Map;
import java.util.Optional;

import com.enonic.xp.convert.Converters;
import com.enonic.xp.lib.common.PrincipalMapper;
import com.enonic.xp.script.ScriptValue;
import com.enonic.xp.script.bean.BeanContext;
import com.enonic.xp.script.bean.ScriptBean;
import com.enonic.xp.security.EditableUser;
import com.enonic.xp.security.PrincipalKey;
import com.enonic.xp.security.SecurityService;
import com.enonic.xp.security.UpdateUserParams;
import com.enonic.xp.security.User;

public final class ModifyUserHandler
    implements ScriptBean
{
    private BeanContext beanContext;

    private ScriptValue editor;

    private PrincipalKey principalKey;

    public void setEditor( final ScriptValue editor )
    {
        this.editor = editor;
    }

    public void setPrincipalKey( final String principalKey )
    {
        this.principalKey = PrincipalKey.from( principalKey );
    }

    public PrincipalMapper modifyUser()
    {
        return beanContext.withService( SecurityService.class, this::doModifyUser );
    }

    private PrincipalMapper doModifyUser( final SecurityService securityService )
    {
        final Optional<User> existingUser = securityService.getUser( principalKey );

        if ( existingUser.isPresent() )
        {
            final UpdateUserParams params = UpdateUserParams.create().
                userKey( this.principalKey ).
                editor( this::newUserEditor ).
                build();

            return new PrincipalMapper( securityService.updateUser( params ) );
        }
        return null;
    }

    private void newUserEditor( final EditableUser edit )
    {
        final ScriptValue value = this.editor.call( new PrincipalMapper( edit.source ) );
        if ( value != null )
        {
            updateUser( edit, value.getMap() );
        }
    }

    private void updateUser( final EditableUser target, final Map map )
    {
        final String displayName = Converters.convert( map.get( "displayName" ), String.class );
        if ( displayName != null )
        {
            target.displayName = displayName;
        }

        final String email = Converters.convert( map.get( "email" ), String.class );
        if ( email != null )
        {
            target.email = email;
        }

        final Boolean disabled = Converters.convert( map.get( "disabled" ), Boolean.class );
        if ( disabled != null )
        {
            target.loginDisabled = disabled;
        }
    }

    @Override
    public void initialize( final BeanContext context )
    {
        this.beanContext = context;
    }
}
