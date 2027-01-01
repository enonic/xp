package com.enonic.xp.repo.impl.elasticsearch.snapshot;

import java.nio.file.Path;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

import org.elasticsearch.action.admin.cluster.repositories.get.GetRepositoriesRequest;
import org.elasticsearch.action.admin.cluster.repositories.get.GetRepositoriesResponse;
import org.elasticsearch.action.admin.cluster.repositories.put.PutRepositoryAction;
import org.elasticsearch.action.admin.cluster.repositories.put.PutRepositoryRequestBuilder;
import org.elasticsearch.action.admin.cluster.snapshots.delete.DeleteSnapshotRequest;
import org.elasticsearch.action.admin.cluster.snapshots.get.GetSnapshotsAction;
import org.elasticsearch.action.admin.cluster.snapshots.get.GetSnapshotsRequest;
import org.elasticsearch.action.admin.cluster.snapshots.get.GetSnapshotsRequestBuilder;
import org.elasticsearch.action.admin.cluster.snapshots.get.GetSnapshotsResponse;
import org.elasticsearch.client.Client;
import org.elasticsearch.cluster.metadata.RepositoryMetaData;
import org.elasticsearch.common.settings.Settings;
import org.elasticsearch.repositories.RepositoryException;
import org.elasticsearch.repositories.RepositoryMissingException;
import org.elasticsearch.snapshots.SnapshotInfo;
import org.elasticsearch.snapshots.SnapshotState;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.enonic.xp.core.internal.cache.ScopedCache;
import com.enonic.xp.event.EventPublisher;
import com.enonic.xp.node.DeleteSnapshotParams;
import com.enonic.xp.node.DeleteSnapshotsResult;
import com.enonic.xp.node.RestoreParams;
import com.enonic.xp.node.RestoreResult;
import com.enonic.xp.node.SnapshotParams;
import com.enonic.xp.node.SnapshotResult;
import com.enonic.xp.node.SnapshotResults;
import com.enonic.xp.repo.impl.RepositoryEvents;
import com.enonic.xp.repo.impl.SecurityHelper;
import com.enonic.xp.repo.impl.config.RepoConfiguration;
import com.enonic.xp.repo.impl.index.IndexServiceInternal;
import com.enonic.xp.repo.impl.node.NodeHelper;
import com.enonic.xp.repo.impl.repository.IndexNameResolver;
import com.enonic.xp.repo.impl.repository.RepositoryEntryService;
import com.enonic.xp.repository.RepositoryId;
import com.enonic.xp.repository.RepositoryIds;
import com.enonic.xp.snapshot.SnapshotService;

@Component
public class SnapshotServiceImpl
    implements SnapshotService
{
    private static final Logger LOG = LoggerFactory.getLogger( SnapshotServiceImpl.class );

    private static final String SNAPSHOT_REPOSITORY_NAME = "enonic-xp-snapshot-repo";

    private final Client client;

    private final RepoConfiguration configuration;

    private final RepositoryEntryService repositoryEntryService;

    private final EventPublisher eventPublisher;

    private final IndexServiceInternal indexServiceInternal;

    @Activate
    public SnapshotServiceImpl( @Reference final Client client, @Reference final RepoConfiguration configuration,
                                @Reference final RepositoryEntryService repositoryEntryService,
                                @Reference final EventPublisher eventPublisher, @Reference final IndexServiceInternal indexServiceInternal )
    {
        this.client = client;
        this.configuration = configuration;
        this.repositoryEntryService = repositoryEntryService;
        this.eventPublisher = eventPublisher;
        this.indexServiceInternal = indexServiceInternal;
    }

    @Override
    public SnapshotResult snapshot( final SnapshotParams snapshotParams )
    {
        SecurityHelper.requireAdmin();
        checkSnapshotRepository();

        return NodeHelper.runAsAdmin( () -> doSnapshot( snapshotParams ) );
    }

    private RepositoryIds resolveRepositoriesIdsToSnapshot()
    {
        final RepositoryIds.Builder result = RepositoryIds.create();

        repositoryEntryService.findRepositoryEntryIds()
            .stream()
            .map( repositoryEntryService::getRepositoryEntry )
            .filter( Objects::nonNull )
            .filter( repository -> !repository.isTransient() )
            .forEach( repository -> result.add( repository.getId() ) );

        return result.build();
    }

    private SnapshotResult doSnapshot( final SnapshotParams snapshotParams )
    {
        final RepositoryIds repositoriesToSnapshot = Optional.ofNullable( snapshotParams.getRepositoryId() )
            .map( RepositoryIds::from )
            .orElseGet( this::resolveRepositoriesIdsToSnapshot );

        LOG.debug( "Creating snapshot with name {}, Repositories to snapshot: {}", snapshotParams.getSnapshotName(),
                   repositoriesToSnapshot );

        final SnapshotResult result = SnapshotExecutor.create()
            .snapshotName( snapshotParams.getSnapshotName() )
            .repositories( repositoriesToSnapshot )
            .client( this.client )
            .snapshotRepositoryName( SNAPSHOT_REPOSITORY_NAME )
            .build()
            .execute();

        LOG.debug( "Snapshot '{}' completed with state: {}", result.getName(), result.getState() );

        return result;
    }

    @Override
    public RestoreResult restore( final RestoreParams restoreParams )
    {
        SecurityHelper.requireAdmin();
        checkSnapshotRepository();

        try
        {
            return NodeHelper.runAsAdmin( () -> doRestore( restoreParams ) );
        }
        finally
        {
            ScopedCache.forgetAll();
        }
    }

    private RestoreResult doRestore( final RestoreParams restoreParams )
    {
        final String snapshotName = restoreParams.isLatest() ? determineNameOfLatestSnapshot() : restoreParams.getSnapshotName();

        if ( snapshotName == null || snapshotName.isBlank() )
        {
            throw new SnapshotException( "Failed to restore snapshot: Snapshot name is required when 'latest' is not set" );
        }

        validateSnapshot( snapshotName );

        final RepositoryId repositoryToRestore = restoreParams.getRepositoryId();
        boolean restoreAll = repositoryToRestore == null;

        this.eventPublisher.publish( RepositoryEvents.restoreInitialized() );

        final RepositoryIds repositoriesBeforeRestore;
        final RepositoryIds repositoriesToClose;
        final RepositoryIds repositoriesToRestore;
        if ( restoreAll )
        {
            LOG.info( "Restoring all repositories from snapshot" );
            repositoriesBeforeRestore = repositoryEntryService.findRepositoryEntryIds();
            repositoriesToClose = repositoriesBeforeRestore;
            repositoriesToRestore = RepositoryIds.empty();
        }
        else
        {
            LOG.info( "Restoring repository {} from snapshot", repositoryToRestore );
            repositoriesBeforeRestore = null;
            repositoriesToClose = RepositoryIds.from( repositoryToRestore );
            repositoriesToRestore = RepositoryIds.from( repositoryToRestore );
        }

        final RestoreResult result = SnapshotRestoreExecutor.create()
            .snapshotName( snapshotName )
            .repositoriesToClose( repositoriesToClose )
            .repositoriesToRestore( repositoriesToRestore )
            .force( restoreParams.isForce() )
            .client( this.client )
            .snapshotRepositoryName( SNAPSHOT_REPOSITORY_NAME )
            .indexServiceInternal( this.indexServiceInternal )
            .build()
            .execute();

        indexServiceInternal.waitForYellowStatus();

        if ( restoreAll )
        {
            final Set<RepositoryId> repositoriesAfterRestore = new HashSet<>();

            for ( RepositoryId repositoryId : repositoryEntryService.findRepositoryEntryIds() )
            {
                if ( repositoryEntryService.getRepositoryEntry( repositoryId ).isTransient() )
                {
                    repositoryEntryService.deleteRepositoryEntry( repositoryId );
                }
                else
                {
                    repositoriesAfterRestore.add( repositoryId );
                }
            }

            repositoriesBeforeRestore.stream().filter( Predicate.not( repositoriesAfterRestore::contains ) ).forEach( repositoryId -> {
                LOG.info( "Deleting repository {} indices missing in snapshot", repositoryId );
                indexServiceInternal.deleteIndices( IndexNameResolver.resolveIndexNames( repositoryId ).toArray( String[]::new ) );
            } );
        }

        LOG.info( "Snapshot Restore completed" );
        this.eventPublisher.publish( RepositoryEvents.restored() );

        return result;
    }

    @Override
    public SnapshotResults list()
    {
        SecurityHelper.requireAdmin();
        checkSnapshotRepository();

        return doListSnapshots();
    }

    private SnapshotResults doListSnapshots()
    {
        final GetSnapshotsRequest getSnapshotsRequest = new GetSnapshotsRequest( SNAPSHOT_REPOSITORY_NAME );

        final GetSnapshotsResponse getSnapshotsResponse = this.client.admin().cluster().getSnapshots( getSnapshotsRequest ).actionGet();

        return getSnapshotsResponse.getSnapshots().stream().map( SnapshotResultFactory::create ).collect( SnapshotResults.collector() );
    }

    @Override
    public DeleteSnapshotsResult delete( final DeleteSnapshotParams params )
    {
        SecurityHelper.requireAdmin();
        checkSnapshotRepository();

        return doDelete( params );
    }

    private void validateSnapshot( final String snapshotName )
    {
        try
        {
            final SnapshotInfo snapshot = this.getSnapshot( snapshotName );

            if ( snapshot == null )
            {
                throw new SnapshotException( "Failed to restore snapshot: Snapshot with name '" + snapshotName + "' not found" );
            }

            if ( snapshot.state().equals( SnapshotState.FAILED ) )
            {
                throw new SnapshotException( "Failed to restore snapshot: Snapshot with name '" + snapshotName + "' is not valid" );
            }
        }
        catch ( RepositoryMissingException e )
        {
            throw new SnapshotException( "Failed to restore snapshot [" + snapshotName + "]: Repository not initialized '" );
        }
        catch ( Exception e )
        {
            throw new SnapshotException( "Failed to restore snapshot", e );
        }
    }

    private void checkSnapshotRepository()
    {
        if ( !snapshotRepositoryExists() )
        {
            registerRepository();
        }
    }

    private boolean snapshotRepositoryExists()
    {
        final RepositoryMetaData snapshotRepo = getSnapshotRepo();

        if ( snapshotRepo == null )
        {
            return false;
        }

        return snapshotRepo.settings().get( "location" ).equals( getSnapshotsDir().toString() );
    }

    private RepositoryMetaData getSnapshotRepo()
    {
        try
        {
            final GetRepositoriesRequest getRepositoriesRequest = new GetRepositoriesRequest( new String[]{SNAPSHOT_REPOSITORY_NAME} );

            final GetRepositoriesResponse response = this.client.admin().cluster().getRepositories( getRepositoriesRequest ).actionGet();

            for ( final RepositoryMetaData repo : response.repositories() )
            {
                if ( repo.name().equals( SNAPSHOT_REPOSITORY_NAME ) )
                {
                    return repo;
                }
            }
        }
        catch ( RepositoryException e )
        {
            return null;
        }

        return null;
    }

    private void registerRepository()
    {
        final Path snapshotsDir = getSnapshotsDir();

        LOG.debug( "Registering snapshot repository '{}' at location: {}", SNAPSHOT_REPOSITORY_NAME, snapshotsDir );

        final PutRepositoryRequestBuilder requestBuilder =
            new PutRepositoryRequestBuilder( this.client.admin().cluster(), PutRepositoryAction.INSTANCE ).setName(
                    SNAPSHOT_REPOSITORY_NAME )
                .setType( "fs" )
                .setSettings( Settings.settingsBuilder().put( "compress", true ).put( "location", snapshotsDir ).build() );

        this.client.admin().cluster().putRepository( requestBuilder.request() ).actionGet();

        LOG.debug( "Snapshot repository '{}' registered successfully", SNAPSHOT_REPOSITORY_NAME );
    }

    private Path getSnapshotsDir()
    {
        return this.configuration.getSnapshotsDir();
    }

    private SnapshotInfo getSnapshot( final String snapshotName )
    {
        final GetSnapshotsRequestBuilder getSnapshotsRequestBuilder =
            new GetSnapshotsRequestBuilder( this.client.admin().cluster(), GetSnapshotsAction.INSTANCE ).setRepository(
                SNAPSHOT_REPOSITORY_NAME ).setSnapshots( snapshotName );

        final GetSnapshotsResponse getSnapshotsResponse =
            this.client.admin().cluster().getSnapshots( getSnapshotsRequestBuilder.request() ).actionGet();

        final List<SnapshotInfo> snapshots = getSnapshotsResponse.getSnapshots();

        if ( snapshots.isEmpty() )
        {
            return null;
        }
        else
        {
            return snapshots.get( 0 );
        }
    }

    private DeleteSnapshotsResult doDelete( final DeleteSnapshotParams params )
    {
        final DeleteSnapshotsResult.Builder builder = DeleteSnapshotsResult.create();

        if ( !params.getSnapshotNames().isEmpty() )
        {
            deleteByName( builder, params.getSnapshotNames() );
        }

        if ( params.getBefore() != null )
        {
            deleteByBefore( builder, params.getBefore() );
        }

        return builder.build();
    }

    private void deleteByBefore( final DeleteSnapshotsResult.Builder builder, final Instant before )
    {
        final SnapshotResults snapshots = doListSnapshots();

        for ( final SnapshotResult snapshot : snapshots )
        {
            if ( !snapshot.getState().equals( SnapshotResult.State.IN_PROGRESS ) && snapshot.getTimestamp().isBefore( before ) )
            {
                try
                {
                    doDeleteSnapshot( snapshot.getName() );
                    builder.add( snapshot.getName() );
                }
                catch ( Exception e )
                {
                    LOG.error( "Snapshot delete failed: {}", snapshot.getName(), e );
                    builder.addFailed( snapshot.getName() );
                }
            }
        }
    }

    private void deleteByName( final DeleteSnapshotsResult.Builder builder, final Set<String> snapshotNames )
    {
        for ( final String name : snapshotNames )
        {
            try
            {
                doDeleteSnapshot( name );
                builder.add( name );
            }
            catch ( Exception e )
            {
                LOG.error( "Snapshot delete failed: {}", name, e );
                builder.addFailed( name );
            }
        }
    }

    private void doDeleteSnapshot( final String snapshotName )
    {
        LOG.debug( "Deleting snapshot: {}", snapshotName );

        final DeleteSnapshotRequest deleteSnapshotRequest = new DeleteSnapshotRequest( SNAPSHOT_REPOSITORY_NAME, snapshotName );

        this.client.admin().cluster().deleteSnapshot( deleteSnapshotRequest ).actionGet();

        LOG.debug( "Snapshot '{}' deleted successfully", snapshotName );
    }

    private String determineNameOfLatestSnapshot()
    {
        final SnapshotResults snapshotResults = list();

        if ( snapshotResults == null || snapshotResults.isEmpty() )
        {
            throw new SnapshotException( "No snapshots found" );
        }

        final SnapshotResult snapshotResult = snapshotResults.stream()
            .skip( snapshotResults.getSize() - 1 )
            .findFirst()
            .orElseThrow( () -> new SnapshotException( "No snapshots found" ) );

        LOG.debug( "Latest snapshot determined: {}", snapshotResult.getName() );

        return snapshotResult.getName();
    }
}
