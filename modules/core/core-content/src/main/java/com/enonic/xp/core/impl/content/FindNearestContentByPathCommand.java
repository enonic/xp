package com.enonic.xp.core.impl.content;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.enonic.xp.content.Content;
import com.enonic.xp.content.ContentName;
import com.enonic.xp.content.ContentPath;
import com.enonic.xp.node.Node;
import com.enonic.xp.node.NodePath;
import com.enonic.xp.node.NodePaths;
import com.enonic.xp.node.Nodes;

import static java.util.Objects.requireNonNull;

public final class FindNearestContentByPathCommand
    extends AbstractContentCommand
{
    private static final int ANCESTORS_BATCH_SIZE = 10;

    private final ContentPath contentPath;

    private final Predicate<Content> predicate;

    private FindNearestContentByPathCommand( final Builder builder )
    {
        super( builder );
        this.contentPath = builder.contentPath;
        this.predicate = builder.predicate;
    }

    public static Builder create()
    {
        return new Builder();
    }

    Content execute()
    {
        final Iterator<ContentName> names =
            contentPath.isRoot() ? Collections.emptyIterator() : contentPath.getParentPath().iterator();

        List<ContentPath> ancestors = nextAncestors( ContentPath.ROOT, names );
        Function<ContentPath, Content> reader = readTogether( Stream.concat( Stream.of( contentPath ), ancestors.stream() ).toList() );

        final Content content = reader.apply( contentPath );
        if ( content != null && predicate.test( content ) )
        {
            return content;
        }

        Content nearest = null;
        while ( !ancestors.isEmpty() )
        {
            for ( final ContentPath ancestorPath : ancestors )
            {
                final Content ancestor = reader.apply( ancestorPath );
                if ( ancestor == null )
                {
                    return nearest;
                }
                if ( predicate.test( ancestor ) )
                {
                    nearest = ancestor;
                }
            }
            ancestors = nextAncestors( ancestors.getLast(), names );
            reader = readTogether( ancestors );
        }
        return nearest;
    }

    private static List<ContentPath> nextAncestors( final ContentPath from, final Iterator<ContentName> names )
    {
        final List<ContentPath> ancestors = new ArrayList<>( ANCESTORS_BATCH_SIZE );
        ContentPath path = from;
        while ( names.hasNext() && ancestors.size() < ANCESTORS_BATCH_SIZE )
        {
            path = ContentPath.from( path, names.next() );
            ancestors.add( path );
        }
        return ancestors;
    }

    private Function<ContentPath, Content> readTogether( final List<ContentPath> paths )
    {
        if ( paths.size() < 2 )
        {
            return this::executeGetByPath;
        }

        final Nodes nodes =
            nodeService.getByPaths( paths.stream().map( ContentNodeHelper::translateContentPathToNodePath ).collect( NodePaths.collector() ) );
        final Map<NodePath, Node> nodesByPath = nodes.stream().collect( Collectors.toMap( Node::path, Function.identity(), ( a, _ ) -> a ) );
        final boolean allPathsRecognized = paths.stream()
            .map( ContentNodeHelper::translateContentPathToNodePath )
            .filter( nodesByPath::containsKey )
            .count() == nodes.getSize();

        return path -> {
            final Node node = nodesByPath.get( ContentNodeHelper.translateContentPathToNodePath( path ) );
            if ( node != null )
            {
                return filter( ContentNodeTranslator.fromNode( node ) );
            }
            return allPathsRecognized ? null : executeGetByPath( path );
        };
    }

    private Content executeGetByPath( final ContentPath path )
    {
        return GetContentByPathCommand.create( path )
            .nodeService( this.nodeService )
            .contentTypeService( this.contentTypeService )
            .eventPublisher( this.eventPublisher )
            .build()
            .execute();
    }

    public static class Builder
        extends AbstractContentCommand.Builder<Builder>
    {
        private ContentPath contentPath;

        private Predicate<Content> predicate;

        Builder()
        {
        }

        public Builder contentPath( final ContentPath contentPath )
        {
            this.contentPath = contentPath;
            return this;
        }

        public Builder predicate( final Predicate<Content> predicate )
        {
            this.predicate = predicate;
            return this;
        }

        @Override
        void validate()
        {
            super.validate();
            requireNonNull( contentPath, "contentPath must be set" );
            requireNonNull( predicate, "predicate must be set" );
        }

        public FindNearestContentByPathCommand build()
        {
            validate();
            return new FindNearestContentByPathCommand( this );
        }
    }

}
