package com.enonic.xp.core.impl.issue;

import com.enonic.xp.context.ContextAccessor;
import com.enonic.xp.core.impl.issue.serializer.IssueDataSerializer;
import com.enonic.xp.core.internal.Millis;
import com.enonic.xp.issue.EditableIssue;
import com.enonic.xp.issue.EditablePublishRequestIssue;
import com.enonic.xp.issue.Issue;
import com.enonic.xp.issue.IssueEditor;
import com.enonic.xp.issue.IssueNotFoundException;
import com.enonic.xp.issue.PublishRequestIssue;
import com.enonic.xp.issue.UpdateIssueParams;
import com.enonic.xp.node.NodeId;
import com.enonic.xp.node.NodeNotFoundException;
import com.enonic.xp.node.RefreshMode;
import com.enonic.xp.node.UpdateNodeParams;
import com.enonic.xp.security.User;

import static java.util.Objects.requireNonNullElseGet;

public class UpdateIssueCommand
    extends AbstractIssueCommand
{
    private static final IssueDataSerializer ISSUE_DATA_SERIALIZER = new IssueDataSerializer();

    private final UpdateIssueParams params;

    private UpdateIssueCommand( Builder builder )
    {
        super( builder );
        this.params = builder.params;
    }

    public Issue execute()
    {
        return doExecute();
    }

    private Issue doExecute()
    {
        final UpdateNodeParams updateNodeParams = UpdateNodeParams.create()
            .id( NodeId.from( params.getId() ) )
            .editor( editableNode -> editableNode.data = ISSUE_DATA_SERIALIZER.toUpdateNodeData(
                editIssue( params.getEditor(), IssueNodeTranslator.fromNode( editableNode.build() ) ) ) )
            .refresh( RefreshMode.ALL )
            .build();

        try
        {
            return IssueNodeTranslator.fromNode( this.nodeService.update( updateNodeParams ) );
        }
        catch ( NodeNotFoundException e )
        {
            throw new IssueNotFoundException( params.getId() );
        }
    }

    private Issue editIssue( final IssueEditor editor, final Issue original )
    {
        final EditableIssue editableIssue = original instanceof PublishRequestIssue
            ? new EditablePublishRequestIssue( (PublishRequestIssue) original )
            : new EditableIssue( original );
        if ( editor != null )
        {
            editor.edit( editableIssue );
        }

        return editableIssue.builder().modifiedTime( Millis.now() ).modifier( getCurrentUser().getKey() ).build();
    }

    User getCurrentUser()
    {
        return requireNonNullElseGet( ContextAccessor.current().getAuthInfo().getUser(), User::anonymous );
    }

    public static Builder create()
    {
        return new Builder();
    }

    static class Builder
        extends AbstractIssueCommand.Builder<Builder>
    {

        private UpdateIssueParams params;

        public Builder params( final UpdateIssueParams params )
        {
            this.params = params;
            return this;
        }

        private Builder()
        {
        }

        public UpdateIssueCommand build()
        {
            return new UpdateIssueCommand( this );
        }
    }
}
