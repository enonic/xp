package com.enonic.xp.lib.node;

import java.util.List;

import com.enonic.xp.context.Context;
import com.enonic.xp.node.NodeService;
import com.enonic.xp.node.SearchTarget;
import com.enonic.xp.node.SearchTargets;
import com.enonic.xp.script.bean.BeanContext;

public class MultiRepoNodeHandler
{
    private final SearchTargets searchTargets;

    private final Context context;

    private final BeanContext beanContext;

    private MultiRepoNodeHandler( final Builder builder )
    {
        searchTargets = SearchTargets.from( builder.searchTargets );
        context = builder.context;
        beanContext = builder.beanContext;
    }

    public static Builder create()
    {
        return new Builder();
    }

    @SuppressWarnings("unused")
    public Object query( final QueryNodeHandlerParams params )
    {
        final var builder = FindNodesByMultiNodeQueryHandler.create()
            .searchTargets( this.searchTargets )
            .query( params.getQuery() )
            .aggregations( params.getAggregations() )
            .suggestions( params.getSuggestions() )
            .highlight( params.getHighlight() )
            .count( params.getCount() )
            .start( params.getStart() )
            .sort( params.getSort() )
            .filters( params.getFilters() )
            .explain( params.isExplain() )
            .parent( params.getParent() )
            .recursive( params.isRecursive() )
            .returns( params.getReturns() );
        return beanContext.withService( NodeService.class, service -> context.callWith( builder.nodeService( service ).build()::execute ) );
    }

    public static final class Builder
    {
        private List<SearchTarget> searchTargets;

        private Context context;

        private BeanContext beanContext;

        private Builder()
        {
        }

        public Builder searchTargets( final List<SearchTarget> val )
        {
            searchTargets = val;
            return this;
        }

        public Builder context( final Context val )
        {
            context = val;
            return this;
        }

        public Builder beanContext( final BeanContext val )
        {
            beanContext = val;
            return this;
        }

        public MultiRepoNodeHandler build()
        {
            return new MultiRepoNodeHandler( this );
        }
    }
}
