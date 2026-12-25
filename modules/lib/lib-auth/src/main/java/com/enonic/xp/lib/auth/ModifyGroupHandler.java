package com.enonic.xp.lib.auth;

import java.util.Map;
import java.util.Optional;

import com.enonic.xp.convert.Converters;
import com.enonic.xp.lib.common.PrincipalMapper;
import com.enonic.xp.script.ScriptValue;
import com.enonic.xp.script.bean.BeanContext;
import com.enonic.xp.script.bean.ScriptBean;
import com.enonic.xp.security.EditableGroup;
import com.enonic.xp.security.Group;
import com.enonic.xp.security.PrincipalKey;
import com.enonic.xp.security.SecurityService;
import com.enonic.xp.security.UpdateGroupParams;

public final class ModifyGroupHandler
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
        if ( principalKey == null )
        {
            this.principalKey = null;
        }
        else
        {
            this.principalKey = PrincipalKey.from( principalKey );
        }
    }

    public PrincipalMapper modifyGroup()
    {
        return beanContext.withService( SecurityService.class, this::doModifyGroup );
    }

    private PrincipalMapper doModifyGroup( final SecurityService securityService )
    {
        final Optional<Group> existingGroup = securityService.getGroup( principalKey );

        if ( existingGroup.isPresent() )
        {
            final UpdateGroupParams params = UpdateGroupParams.create().
                groupKey( this.principalKey ).
                editor( this::newGroupEditor ).
                build();

            return new PrincipalMapper( securityService.updateGroup( params ) );
        }
        return null;
    }

    private void newGroupEditor( final EditableGroup edit )
    {
        final ScriptValue value = this.editor.call( new PrincipalMapper( edit.source ) );
        if ( value != null )
        {
            updateGroup( edit, value.getMap() );
        }
    }

    private void updateGroup( final EditableGroup target, final Map map )
    {
        final String displayName = Converters.convert( map.get( "displayName" ), String.class );
        if ( displayName != null )
        {
            target.displayName = displayName;
        }

        final String description = Converters.convert( map.get( "description" ), String.class );
        if ( description != null )
        {
            target.description = description;
        }
    }

    @Override
    public void initialize( final BeanContext context )
    {
        this.beanContext = context;
    }
}
