package com.enonic.xp.impl.server.rest.model;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

public class ApplicationActionResultJson
{
    private final List<ActionResult> results;

    public ApplicationActionResultJson( final List<ActionResult> results )
    {
        this.results = results;
    }

    public List<ActionResult> getResults()
    {
        return results;
    }

    public record ActionResult(String id, boolean success, @JsonInclude(JsonInclude.Include.NON_NULL) String message,
                               @JsonInclude(JsonInclude.Include.NON_DEFAULT) boolean forceRequired)
    {
        public ActionResult( final String id, final boolean success )
        {
            this( id, success, null );
        }

        public ActionResult( final String id, final boolean success, final String message )
        {
            this( id, success, message, false );
        }

        /**
         * The action was refused because it removes what exists as nodes only; the same request with {@code force} carries it out.
         */
        public static ActionResult forceRequired( final String id, final String message )
        {
            return new ActionResult( id, false, message, true );
        }
    }
}
