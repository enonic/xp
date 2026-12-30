package com.enonic.xp.repo.impl.branch.storage;

import java.time.Duration;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

import com.google.common.collect.Iterables;

import com.enonic.xp.branch.Branch;
import com.enonic.xp.branch.Branches;
import com.enonic.xp.data.ValueFactory;
import com.enonic.xp.node.NodeAlreadyExistAtPathException;
import com.enonic.xp.node.NodeId;
import com.enonic.xp.node.NodeIds;
import com.enonic.xp.node.NodePath;
import com.enonic.xp.node.NodePaths;
import com.enonic.xp.node.NodeVersion;
import com.enonic.xp.query.filter.ValueFilter;
import com.enonic.xp.repo.impl.InternalContext;
import com.enonic.xp.repo.impl.NodeBranchEntries;
import com.enonic.xp.repo.impl.NodeBranchEntry;
import com.enonic.xp.repo.impl.ReturnFields;
import com.enonic.xp.repo.impl.SingleRepoStorageSource;
import com.enonic.xp.repo.impl.StorageSource;
import com.enonic.xp.repo.impl.branch.BranchService;
import com.enonic.xp.repo.impl.branch.search.NodeBranchQuery;
import com.enonic.xp.repo.impl.branch.search.NodeBranchQueryResultFactory;
import com.enonic.xp.repo.impl.cache.BranchPath;
import com.enonic.xp.repo.impl.search.NodeSearchService;
import com.enonic.xp.repo.impl.search.SearchDao;
import com.enonic.xp.repo.impl.search.SearchRequest;
import com.enonic.xp.repo.impl.search.result.SearchResult;
import com.enonic.xp.repo.impl.storage.DeleteRequests;
import com.enonic.xp.repo.impl.storage.GetByIdRequest;
import com.enonic.xp.repo.impl.storage.GetByIdsRequest;
import com.enonic.xp.repo.impl.storage.GetResult;
import com.enonic.xp.repo.impl.storage.StaticStorageType;
import com.enonic.xp.repo.impl.storage.StorageDao;
import com.enonic.xp.repo.impl.storage.StoreStorageName;
import com.enonic.xp.repo.impl.version.VersionStorageDocFactory;
import com.enonic.xp.repository.RepositoryId;

@Component
public class BranchServiceImpl
    implements BranchService
{
    private static final ReturnFields BRANCH_RETURN_FIELDS = ReturnFields.from( BranchIndexPath.entryFields() );

    private static final int PATHS_BATCH_SIZE = 1_000;

    private final Cache<BranchPath, NodeBranchEntry> cache =
        Caffeine.newBuilder().maximumSize( 100000 ).expireAfterAccess( Duration.ofMinutes( 10 ) ).build();

    private final StorageDao storageDao;

    private final SearchDao searchDao;

    @Activate
    public BranchServiceImpl( @Reference final StorageDao storageDao, @Reference final SearchDao searchDao )
    {
        this.storageDao = storageDao;
        this.searchDao = searchDao;
    }

    @Override
    public void push( final NodeBranchEntry nodeBranchEntry, final InternalContext context )
    {
        final RepositoryId repositoryId = context.getRepositoryId();
        final Branch branch = context.getBranch();

        cache.asMap().compute( new BranchPath( repositoryId, branch, nodeBranchEntry.getNodePath() ), ( cK, inCache ) -> {
            this.storageDao.store( BranchStorageRequestFactory.create( nodeBranchEntry, cK.getRepositoryId(), cK.getBranch() ) );
            return nodeBranchEntry;
        } );
    }

    @Override
    public void pushAll( final Collection<NodeBranchEntry> nodeBranchEntries, final InternalContext context )
    {
        final RepositoryId repositoryId = context.getRepositoryId();
        final Branch branch = context.getBranch();

        final Map<BranchPath, NodeBranchEntry> entriesByPath = new LinkedHashMap<>();
        nodeBranchEntries.forEach( entry -> entriesByPath.put( new BranchPath( repositoryId, branch, entry.getNodePath() ), entry ) );

        cache.putAll( entriesByPath );
        try
        {
            for ( final List<NodeBranchEntry> level : groupByDepth( nodeBranchEntries ).values() )
            {
                this.storageDao.storeAll(
                    level.stream().map( entry -> BranchStorageRequestFactory.create( entry, repositoryId, branch ) ).toList() );
            }
        }
        catch ( RuntimeException e )
        {
            cache.invalidateAll( entriesByPath.keySet() );
            throw e;
        }
        cache.putAll( entriesByPath );
    }

    @Override
    public void storeWithVersion( final NodeVersion nodeVersion, final InternalContext context )
    {
        final RepositoryId repositoryId = context.getRepositoryId();
        final Branch branch = context.getBranch();
        final NodeBranchEntry nodeBranchEntry = NodeBranchEntry.fromNodeVersion( nodeVersion );

        cache.asMap().compute( new BranchPath( repositoryId, branch, nodeBranchEntry.getNodePath() ), ( cK, inCache ) -> {
            if ( inCache != null && !inCache.getNodeId().equals( nodeBranchEntry.getNodeId() ) )
            {
                throw new NodeAlreadyExistAtPathException( nodeBranchEntry.getNodePath(), repositoryId, branch );
            }
            this.storageDao.storeAll( List.of( VersionStorageDocFactory.create( nodeVersion, cK.getRepositoryId() ),
                                               BranchStorageRequestFactory.create( nodeBranchEntry, cK.getRepositoryId(),
                                                                                   cK.getBranch() ) ) );
            return nodeBranchEntry;
        } );
    }

    @Override
    public void delete( final Collection<NodeBranchEntry> entries, final InternalContext context )
    {
        final RepositoryId repositoryId = context.getRepositoryId();
        final Branch branch = context.getBranch();

        try
        {
            for ( final List<NodeBranchEntry> level : groupByDepth( entries ).descendingMap().values() )
            {
                storageDao.delete( DeleteRequests.create()
                                       .ids( level.stream()
                                                 .map( entry -> BranchDocumentId.asRoutableId( entry.getNodeId(), branch ) )
                                                 .toList() )
                                       .settings( createStorageSettings( repositoryId ) )
                                       .build() );
            }
        }
        finally
        {
            cache.invalidateAll(
                entries.stream().map( nbe -> new BranchPath( repositoryId, branch, nbe.getNodePath() ) ).collect( Collectors.toList() ) );
        }
    }

    @Override
    public NodeBranchEntry get( final NodeId nodeId, final InternalContext context )
    {
        return doGetById( nodeId, context );
    }

    @Override
    public boolean exists( final NodeId nodeId, final InternalContext context )
    {
        final GetByIdRequest getByIdRequest = GetByIdRequest.create()
            .id( BranchDocumentId.asString( nodeId, context.getBranch() ) )
            .storageSettings( createStorageSettings( context.getRepositoryId() ) )
            .searchPreference( context.getSearchPreference() )
            .routing( nodeId.toString() )
            .build();
        return !this.storageDao.getById( getByIdRequest ).isEmpty();
    }

    private NodeBranchEntry doGetById( final NodeId nodeId, final InternalContext context )
    {
        final GetByIdRequest getByIdRequest = GetByIdRequest.create()
            .id( BranchDocumentId.asString( nodeId, context.getBranch() ) )
            .storageSettings( createStorageSettings( context.getRepositoryId() ) )
            .searchPreference( context.getSearchPreference() )
            .returnFields( BRANCH_RETURN_FIELDS )
            .routing( nodeId.toString() )
            .build();
        final GetResult getResult = this.storageDao.getById( getByIdRequest );

        if ( getResult.isEmpty() )
        {
            return null;
        }

        return NodeBranchVersionFactory.create( getResult.getReturnValues() );
    }

    @Override
    public NodeBranchEntries get( final Iterable<NodeId> nodeIds, final InternalContext context )
    {
        final GetByIdsRequest getByIdsRequest = new GetByIdsRequest( context.getSearchPreference() );

        final StorageSource storageSettings = createStorageSettings( context.getRepositoryId() );

        for ( final NodeId nodeId : nodeIds )
        {
            getByIdsRequest.add( GetByIdRequest.create()
                                     .id( BranchDocumentId.asString( nodeId, context.getBranch() ) )
                                     .storageSettings( storageSettings )
                                     .searchPreference( context.getSearchPreference() )
                                     .returnFields( BRANCH_RETURN_FIELDS )
                                     .routing( nodeId.toString() )
                                     .build() );
        }

        final List<GetResult> getResults = this.storageDao.getByIds( getByIdsRequest );

        final NodeBranchEntries.Builder builder = NodeBranchEntries.create();

        getResults.stream()
            .filter( Predicate.not( GetResult::isEmpty ) )
            .map( GetResult::getReturnValues )
            .map( NodeBranchVersionFactory::create )
            .forEach( builder::add );

        return builder.build();
    }

    @Override
    public NodeBranchEntry get( final NodePath nodePath, final InternalContext context )
    {
        if ( nodePath.isRoot() )
        {
            return doGetById( NodeId.ROOT, context );
        }

        final RepositoryId repositoryId = context.getRepositoryId();
        final Branch branch = context.getBranch();
        final BranchPath cacheKey = new BranchPath( repositoryId, branch, nodePath );

        final NodeBranchEntry current = getCurrent( cache.getIfPresent( cacheKey ), nodePath, context );
        if ( current != null )
        {
            return current;
        }

        return cache.asMap().compute( cacheKey, ( cK, inCache ) -> {
            final NodeBranchEntry nodeBranchEntry = getCurrent( inCache, nodePath, context );
            if ( nodeBranchEntry != null )
            {
                return nodeBranchEntry;
            }

            storageDao.refresh( StoreStorageName.from( repositoryId ) );

            final SearchResult result = searchByPaths( List.of( nodePath ), 1, context );
            if ( result.isEmpty() )
            {
                return null;
            }
            return NodeBranchVersionFactory.create( result.getHits().getFirst().getReturnValues() );
        } );
    }

    @Override
    public NodeBranchEntries getByPaths( final NodePaths nodePaths, final InternalContext context )
    {
        final RepositoryId repositoryId = context.getRepositoryId();
        final Branch branch = context.getBranch();

        final NodeBranchEntries.Builder result = NodeBranchEntries.create();
        final Set<NodePath> unresolved = new LinkedHashSet<>( nodePaths.getSet() );

        final NodeIds cachedIds = nodePaths.stream()
            .map( nodePath -> cache.getIfPresent( new BranchPath( repositoryId, branch, nodePath ) ) )
            .filter( Objects::nonNull )
            .map( NodeBranchEntry::getNodeId )
            .collect( NodeIds.collector() );

        if ( cachedIds.isNotEmpty() )
        {
            get( cachedIds, context ).stream().filter( entry -> unresolved.remove( entry.getNodePath() ) ).forEach( result::add );
        }

        if ( unresolved.size() == 1 )
        {
            final NodeBranchEntry entry = get( unresolved.iterator().next(), context );
            if ( entry != null )
            {
                result.add( entry );
            }
        }
        else if ( !unresolved.isEmpty() )
        {
            storageDao.refresh( StoreStorageName.from( repositoryId ) );

            for ( final List<NodePath> batch : Iterables.partition( unresolved, PATHS_BATCH_SIZE ) )
            {
                NodeBranchQueryResultFactory.create( searchByPaths( batch, NodeSearchService.GET_ALL_SIZE_FLAG, context ) )
                    .forEach( entry -> {
                        cache.asMap().putIfAbsent( new BranchPath( repositoryId, branch, entry.getNodePath() ), entry );
                        result.add( entry );
                    } );
            }
        }

        return result.build();
    }

    private SearchResult searchByPaths( final Collection<NodePath> nodePaths, final int size, final InternalContext context )
    {
        final NodeBranchQuery query = NodeBranchQuery.create()
            .addQueryFilter( ValueFilter.create()
                                 .fieldName( BranchIndexPath.PATH.getPath() )
                                 .addValues( nodePaths.stream().map( NodePath::toString ).toList() )
                                 .build() )
            .addQueryFilter( ValueFilter.create()
                                 .fieldName( BranchIndexPath.BRANCH_NAME.getPath() )
                                 .addValue( ValueFactory.newString( context.getBranch().getValue() ) )
                                 .build() )
            .size( size )
            .build();

        return this.searchDao.search( SearchRequest.create()
                                          .searchSource( SingleRepoStorageSource.create( context.getRepositoryId(),
                                                                                         StaticStorageType.BRANCH ) )
                                          .returnFields( BRANCH_RETURN_FIELDS )
                                          .query( query )
                                          .searchPreference( context.getSearchPreference() )
                                          .build() );
    }

    private @Nullable NodeBranchEntry getCurrent( final @Nullable NodeBranchEntry cached, final NodePath nodePath,
                                                  final InternalContext context )
    {
        if ( cached == null )
        {
            return null;
        }
        final NodeBranchEntry stored = doGetById( cached.getNodeId(), context );
        return stored != null && stored.getNodePath().equals( nodePath ) ? stored : null;
    }

    @Override
    public void evictPath( final NodePath nodePath, final InternalContext context )
    {
        cache.invalidate( new BranchPath( context.getRepositoryId(), context.getBranch(), nodePath ) );
    }

    @Override
    public void evictAllPaths()
    {
        cache.invalidateAll();
    }

    @Override
    public Branches getBranches( NodeId nodeId, RepositoryId repositoryId )
    {
        final NodeBranchQuery query = NodeBranchQuery.create()
            .addQueryFilter( ValueFilter.create()
                                 .fieldName( BranchIndexPath.NODE_ID.getPath() )
                                 .addValue( ValueFactory.newString( nodeId.toString() ) )
                                 .build() )
            .build();

        final SearchResult searchResult = this.searchDao.search( SearchRequest.create()
                                                                     .searchSource( SingleRepoStorageSource.create( repositoryId,
                                                                                                                    StaticStorageType.BRANCH ) )
                                                                     .query( query )
                                                                     .build() );

        return searchResult.getHits()
            .stream()
            .map( hit -> Branch.from( hit.getId().substring( hit.getId().lastIndexOf( '_' ) + 1 ) ) )
            .collect( Branches.collector() );
    }

    private static NavigableMap<Integer, List<NodeBranchEntry>> groupByDepth( final Collection<NodeBranchEntry> entries )
    {
        return entries.stream()
            .collect( Collectors.groupingBy( entry -> entry.getNodePath().getParentPaths().size(), TreeMap::new, Collectors.toList() ) );
    }

    private static StorageSource createStorageSettings( final RepositoryId repositoryId )
    {
        return StorageSource.create().storageName( StoreStorageName.from( repositoryId ) ).storageType( StaticStorageType.BRANCH ).build();
    }
}

