package com.enonic.xp.repo.impl.branch.storage;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Collectors;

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
import com.enonic.xp.node.NodePath;
import com.enonic.xp.node.NodePaths;
import com.enonic.xp.node.NodeStorageException;
import com.enonic.xp.query.filter.ValueFilter;
import com.enonic.xp.repo.impl.InternalContext;
import com.enonic.xp.repo.impl.NodeBranchEntries;
import com.enonic.xp.repo.impl.NodeBranchEntry;
import com.enonic.xp.repo.impl.ReturnFields;
import com.enonic.xp.repo.impl.SearchPreference;
import com.enonic.xp.repo.impl.SingleRepoStorageSource;
import com.enonic.xp.repo.impl.StorageSource;
import com.enonic.xp.repo.impl.branch.BranchService;
import com.enonic.xp.repo.impl.branch.search.NodeBranchQuery;
import com.enonic.xp.repo.impl.branch.search.NodeBranchQueryResultFactory;
import com.enonic.xp.repo.impl.cache.BranchPath;
import com.enonic.xp.repo.impl.index.IndexValueNormalizer;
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
import com.enonic.xp.repository.RepositoryId;

@Component
public class BranchServiceImpl
    implements BranchService
{
    private static final ReturnFields BRANCH_RETURN_FIELDS = ReturnFields.from( BranchIndexPath.entryFields() );

    private static final int PATHS_BATCH_SIZE = 1_000;

    private static final int CACHED_PATHS_TIMEOUT_SECONDS = 5;

    private final Cache<BranchPath, NodeId> cache = Caffeine.newBuilder().maximumSize( 100000 ).build();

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

        BranchLookupCache.forgetStored( nodeBranchEntry.getNodeId(), repositoryId, branch );

        cache.asMap().compute( new BranchPath( repositoryId, branch, nodeBranchEntry.getNodePath() ), ( cK, inCache ) -> {
            this.storageDao.store( BranchStorageRequestFactory.create( nodeBranchEntry, cK.getRepositoryId(), cK.getBranch() ) );
            return nodeBranchEntry.getNodeId();
        } );
    }

    @Override
    public void store( final NodeBranchEntry nodeBranchEntry, final InternalContext context )
    {
        final RepositoryId repositoryId = context.getRepositoryId();
        final Branch branch = context.getBranch();

        final InternalContext primaryContext = InternalContext.create( context ).searchPreference( SearchPreference.PRIMARY ).build();

        BranchLookupCache.forgetStored( nodeBranchEntry.getNodeId(), repositoryId, branch );

        cache.asMap().compute( new BranchPath( repositoryId, branch, nodeBranchEntry.getNodePath() ), ( cK, inCache ) -> {
            if ( inCache != null && !inCache.equals( nodeBranchEntry.getNodeId() ) &&
                getAtPath( inCache, cK.getPath(), primaryContext ).or( () -> findOccupant( cK.getPath(), primaryContext ) )
                    .filter( current -> !current.getNodeId().equals( nodeBranchEntry.getNodeId() ) )
                    .isPresent() )
            {
                throw new NodeAlreadyExistAtPathException( nodeBranchEntry.getNodePath(), repositoryId, branch );
            }

            this.storageDao.store( BranchStorageRequestFactory.create( nodeBranchEntry, cK.getRepositoryId(), cK.getBranch() ) );
            return nodeBranchEntry.getNodeId();
        } );
    }

    @Override
    public void delete( final Collection<NodeBranchEntry> entries, final InternalContext context )
    {
        final RepositoryId repositoryId = context.getRepositoryId();
        final Branch branch = context.getBranch();

        entries.forEach( entry -> BranchLookupCache.forgetDeleted( entry.getNodeId(), repositoryId, branch ) );

        try
        {
            storageDao.delete( DeleteRequests.create()
                                   .ids( entries.stream()
                                             .map( entry -> BranchDocumentId.asRoutableId( entry.getNodeId(), branch ) )
                                             .collect( Collectors.toList() ) )
                                   .settings( createStorageSettings( repositoryId ) )
                                   .build() );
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
        return existsAsync( nodeId, context ).getAsBoolean();
    }

    @Override
    public BooleanSupplier existsAsync( final NodeId nodeId, final InternalContext context )
    {
        final boolean isRoot = NodeId.ROOT.equals( nodeId );
        if ( isRoot && BranchLookupCache.isBranchFound( context ) )
        {
            return () -> true;
        }

        final GetByIdRequest getByIdRequest = GetByIdRequest.create()
            .id( BranchDocumentId.asString( nodeId, context.getBranch() ) )
            .storageSettings( createStorageSettings( context.getRepositoryId() ) )
            .searchPreference( context.getSearchPreference() )
            .routing( nodeId.toString() )
            .build();
        final Supplier<GetResult> result = this.storageDao.getByIdAsync( getByIdRequest );
        return () -> {
            final boolean exists = !result.get().isEmpty();
            if ( exists && isRoot )
            {
                BranchLookupCache.rememberBranch( context );
            }
            return exists;
        };
    }

    private NodeBranchEntry doGetById( final NodeId nodeId, final InternalContext context )
    {
        final Optional<NodeBranchEntry> cached = BranchLookupCache.find( nodeId, context );
        if ( cached.isPresent() )
        {
            return cached.get();
        }
        if ( BranchLookupCache.isMissing( nodeId, context ) )
        {
            return null;
        }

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
            BranchLookupCache.rememberMissing( nodeId, context );
            return null;
        }

        return BranchLookupCache.remember( NodeBranchVersionFactory.create( getResult.getReturnValues() ), context );
    }

    @Override
    public NodeBranchEntries get( final Iterable<NodeId> nodeIds, final InternalContext context )
    {
        return doGetByIds( nodeIds, new GetByIdsRequest( context.getSearchPreference() ), context );
    }

    private NodeBranchEntries doGetByIds( final Iterable<NodeId> nodeIds, final GetByIdsRequest getByIdsRequest,
                                          final InternalContext context )
    {
        final StorageSource storageSettings = createStorageSettings( context.getRepositoryId() );

        final Map<NodeId, Optional<NodeBranchEntry>> entries = new LinkedHashMap<>();
        for ( final NodeId nodeId : nodeIds )
        {
            final Optional<NodeBranchEntry> cached = BranchLookupCache.find( nodeId, context );
            entries.put( nodeId, cached );
            if ( cached.isPresent() || BranchLookupCache.isMissing( nodeId, context ) )
            {
                continue;
            }

            getByIdsRequest.add( GetByIdRequest.create()
                                     .id( BranchDocumentId.asString( nodeId, context.getBranch() ) )
                                     .storageSettings( storageSettings )
                                     .searchPreference( context.getSearchPreference() )
                                     .returnFields( BRANCH_RETURN_FIELDS )
                                     .routing( nodeId.toString() )
                                     .build() );
        }

        final List<GetResult> getResults = this.storageDao.getByIds( getByIdsRequest );

        getResults.stream()
            .filter( Predicate.not( GetResult::isEmpty ) )
            .map( GetResult::getReturnValues )
            .map( NodeBranchVersionFactory::create )
            .forEach( entry -> entries.put( entry.getNodeId(), Optional.of( BranchLookupCache.remember( entry, context ) ) ) );

        final NodeBranchEntries.Builder builder = NodeBranchEntries.create();
        entries.forEach( ( nodeId, entry ) -> entry.ifPresentOrElse( builder::add,
                                                                     () -> BranchLookupCache.rememberMissing( nodeId, context ) ) );
        return builder.build();
    }

    @Override
    public NodeBranchEntry get( final NodePath nodePath, final InternalContext context )
    {
        if ( nodePath.isRoot() )
        {
            return doGetById( NodeId.ROOT, context );
        }
        if ( BranchLookupCache.isMissing( nodePath, context ) )
        {
            return null;
        }

        final RepositoryId repositoryId = context.getRepositoryId();
        final Branch branch = context.getBranch();
        final BranchPath cacheKey = new BranchPath( repositoryId, branch, nodePath );

        final NodeId cachedNodeId = cache.getIfPresent( cacheKey );
        if ( cachedNodeId != null )
        {
            final Optional<NodeBranchEntry> cachedNode = getAtPath( cachedNodeId, nodePath, context );
            if ( cachedNode.isPresent() )
            {
                return cachedNode.get();
            }
        }

        final AtomicReference<NodeBranchEntry> found = new AtomicReference<>();
        cache.asMap().compute( cacheKey, ( cK, inCache ) -> {
            if ( inCache != null )
            {
                final Optional<NodeBranchEntry> cachedNode = getAtPath( inCache, nodePath, context );
                if ( cachedNode.isPresent() )
                {
                    found.set( cachedNode.get() );
                    return inCache;
                }
            }

            return findAtPath( nodePath, context ).map( nodeBranchEntry -> {
                found.set( nodeBranchEntry );
                return nodeBranchEntry.getNodeId();
            } ).orElse( null );
        } );
        return found.get();
    }

    @Override
    public boolean isPathCached( final NodePath nodePath, final InternalContext context )
    {
        return nodePath.isRoot() ||
            cache.getIfPresent( new BranchPath( context.getRepositoryId(), context.getBranch(), nodePath ) ) != null;
    }

    private Optional<NodeBranchEntry> findAtPath( final NodePath nodePath, final InternalContext context )
    {
        final boolean refreshed = storageDao.refresh( StoreStorageName.from( context.getRepositoryId() ) );
        final SearchResult result = searchByPaths( List.of( nodePath ), 1, context );
        if ( result.isEmpty() && refreshed && result.isComplete() )
        {
            BranchLookupCache.rememberMissing( nodePath, context );
        }
        return getFirstEntry( result );
    }

    private Optional<NodeBranchEntry> findOccupant( final NodePath nodePath, final InternalContext context )
    {
        final boolean refreshed = storageDao.refresh( StoreStorageName.from( context.getRepositoryId() ) );
        final SearchResult result = searchByPaths( List.of( nodePath ), 1, context );
        if ( result.isEmpty() && !( refreshed && result.isComplete() ) )
        {
            throw new NodeStorageException( "Cannot verify that no node exists at path " + nodePath + ", refresh or search is incomplete" );
        }
        return getFirstEntry( result );
    }

    private static Optional<NodeBranchEntry> getFirstEntry( final SearchResult result )
    {
        return result.isEmpty()
            ? Optional.empty()
            : Optional.of( NodeBranchVersionFactory.create( result.getHits().getFirst().getReturnValues() ) );
    }

    private Optional<NodeBranchEntry> getAtPath( final NodeId nodeId, final NodePath nodePath, final InternalContext context )
    {
        return Optional.ofNullable( doGetById( nodeId, context ) ).filter( entry -> entry.getNodePath().equals( nodePath ) );
    }

    @Override
    public Map<NodePath, NodeBranchEntry> getByPaths( final NodePaths nodePaths, final InternalContext context )
    {
        final Map<NodePath, NodeBranchEntry> result = new LinkedHashMap<>();
        final Set<NodePath> unresolved = new LinkedHashSet<>( nodePaths.getSet() );
        unresolved.removeIf( nodePath -> BranchLookupCache.isMissing( nodePath, context ) );

        final Map<NodePath, NodeId> cachedIds = getCachedIds( nodePaths, context );
        for ( final List<NodeId> batch : Iterables.partition( cachedIds.values(), PATHS_BATCH_SIZE ) )
        {
            doGetByIds( batch, new GetByIdsRequest( context.getSearchPreference(), CACHED_PATHS_TIMEOUT_SECONDS ), context ).stream()
                .filter( entry -> entry.getNodeId().equals( cachedIds.get( entry.getNodePath() ) ) )
                .filter( entry -> unresolved.remove( entry.getNodePath() ) )
                .forEach( entry -> result.put( entry.getNodePath(), entry ) );
        }

        final List<NodePath> readSeparately = new ArrayList<>( unresolved.stream().filter( cachedIds::containsKey ).toList() );
        readSeparately.forEach( unresolved::remove );
        if ( unresolved.size() == 1 )
        {
            readSeparately.addAll( unresolved );
            unresolved.clear();
        }
        for ( final NodePath nodePath : readSeparately )
        {
            final NodeBranchEntry entry = get( nodePath, context );
            if ( entry != null )
            {
                result.put( nodePath, entry );
            }
        }

        if ( !unresolved.isEmpty() )
        {
            final boolean refreshed = storageDao.refresh( StoreStorageName.from( context.getRepositoryId() ) );
            Iterables.partition( unresolved, PATHS_BATCH_SIZE ).forEach( batch -> {
                final Map<NodePath, NodeBranchEntry> found = searchAllByPaths( batch, refreshed, context );
                cacheIfAbsent( found, context );
                result.putAll( found );
            } );
        }

        return result;
    }

    private Map<NodePath, NodeId> getCachedIds( final NodePaths nodePaths, final InternalContext context )
    {
        final Map<NodePath, NodeId> cachedIds = new LinkedHashMap<>();
        for ( final NodePath nodePath : nodePaths )
        {
            final NodeId cached = nodePath.isRoot() ? NodeId.ROOT : getCachedId( nodePath, context );
            if ( cached != null )
            {
                cachedIds.put( nodePath, cached );
            }
        }
        return cachedIds;
    }

    private NodeId getCachedId( final NodePath nodePath, final InternalContext context )
    {
        final BranchPath cacheKey = new BranchPath( context.getRepositoryId(), context.getBranch(), nodePath );
        final NodeId cached = cache.getIfPresent( cacheKey );
        return cached != null ? cached : cache.asMap().compute( cacheKey, ( _, inCache ) -> inCache );
    }

    private void cacheIfAbsent( final Map<NodePath, NodeBranchEntry> entries, final InternalContext context )
    {
        entries.forEach( ( nodePath, entry ) -> {
            if ( entry.getNodePath().equals( nodePath ) )
            {
                cache.asMap()
                    .putIfAbsent( new BranchPath( context.getRepositoryId(), context.getBranch(), nodePath ), entry.getNodeId() );
            }
        } );
    }

    private Map<NodePath, NodeBranchEntry> searchAllByPaths( final List<NodePath> nodePaths, final boolean refreshed,
                                                             final InternalContext context )
    {
        final SearchResult firstResult = searchByPaths( nodePaths, nodePaths.size(), context );
        final SearchResult searchResult = firstResult.getTotalHits() > nodePaths.size() ? searchByPaths( nodePaths,
                                                                                                         NodeSearchService.GET_ALL_SIZE_FLAG,
                                                                                                         context ) : firstResult;

        final Map<String, NodeBranchEntry> entriesByIndexedPath = new HashMap<>();
        for ( final NodeBranchEntry entry : NodeBranchQueryResultFactory.create( searchResult ) )
        {
            entriesByIndexedPath.putIfAbsent( toIndexedPath( entry.getNodePath() ), entry );
        }

        final Map<NodePath, NodeBranchEntry> result = new LinkedHashMap<>();
        for ( final NodePath nodePath : nodePaths )
        {
            final NodeBranchEntry entry = entriesByIndexedPath.get( IndexValueNormalizer.normalize( nodePath.toString() ) );
            if ( entry != null )
            {
                result.put( nodePath, entry );
            }
            else if ( refreshed && searchResult.isComplete() )
            {
                BranchLookupCache.rememberMissing( nodePath, context );
            }
        }
        return result;
    }

    private static String toIndexedPath( final NodePath nodePath )
    {
        return nodePath.toString()
            .codePoints()
            .map( Character::toLowerCase )
            .collect( StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append )
            .toString();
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

    @Override
    public void evictPath( final NodePath nodePath, final InternalContext context )
    {
        cache.invalidate( new BranchPath( context.getRepositoryId(), context.getBranch(), nodePath ) );
    }

    @Override
    public void evictAllPaths()
    {
        BranchLookupCache.forgetAll();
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

    private static StorageSource createStorageSettings( final RepositoryId repositoryId )
    {
        return StorageSource.create().storageName( StoreStorageName.from( repositoryId ) ).storageType( StaticStorageType.BRANCH ).build();
    }
}

