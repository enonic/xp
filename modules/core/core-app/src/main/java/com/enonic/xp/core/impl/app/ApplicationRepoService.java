package com.enonic.xp.core.impl.app;

import java.time.Instant;
import java.util.Map;

import com.google.common.io.ByteSource;

import com.enonic.xp.app.ApplicationKey;
import com.enonic.xp.icon.IconUpdate;
import com.enonic.xp.node.Node;
import com.enonic.xp.node.NodeId;
import com.enonic.xp.node.Nodes;

/**
 * The application nodes in the application repository, laid out as {@link SchemaNodeLayout} describes: the application node holds
 * the manifest, the bundle, the application descriptor and its icon; the {@code cms} node below it holds the schema the
 * application owns.
 */
public interface ApplicationRepoService
{
    /**
     * Creates or replaces the node of an application installed from a jar: it carries what the manifest declares and the jar as
     * the bundle binary. The node of a codeless application, whose jar is no bundle, carries what its descriptor declares in
     * place of the manifest and no binary; the binary of a bundle the node held before is dropped.
     */
    Node upsertApplicationNode( AppInfo application, ByteSource source );

    /**
     * As {@link #upsertApplicationNode(AppInfo, ByteSource)}, with the node carrying the given time as the one the application
     * was installed at: for an application migrated from the legacy repository, which recorded its last install.
     */
    Node upsertApplicationNode( AppInfo application, ByteSource source, Instant installedTime );

    /**
     * Creates the node of an application that has no bundle: it carries nothing but its modified time, the descriptor
     * persisted on it is what the application consists of. Fails if the node exists.
     */
    Node createApplicationNode( ApplicationKey applicationKey );

    void deleteApplicationNode( ApplicationKey application );

    /**
     * Stores the schema resources of the application: the application descriptor ({@code enonic.yaml}) and its icon on the
     * application node, the {@code cms} subtree below it. A previously persisted schema is replaced.
     *
     * @param applicationKey application key
     * @param resources      schema resources as {@link AppSchemaResolver} returns them: paths relative to the application root
     *                       mapped to resource content
     */
    void persistApplicationSchema( ApplicationKey applicationKey, Map<String, ByteSource> resources );

    /**
     * {@code true} when the application descriptor ({@code enonic.yaml}) is persisted on the application node.
     */
    boolean hasApplicationDescriptor( ApplicationKey applicationKey );

    /**
     * {@code true} when the cms descriptor ({@code cms/cms.yaml}) is persisted: the application owns a schema.
     */
    boolean hasCmsDescriptor( ApplicationKey applicationKey );

    /**
     * Writes the application descriptor ({@code enonic.yaml}) on the application node, which must exist. The icon attached to it
     * is kept, removed or replaced as told by {@code iconUpdate}. Written over a descriptor the node holds, this is a change of the
     * application since its install or creation and counts up its schema revision; the first descriptor of a node is part of its
     * creation and counts nothing. Every application bundle ships a descriptor, so the descriptor of an installed application is
     * always there to be written over.
     *
     * @return the application node as written
     */
    Node upsertApplicationDescriptor( ApplicationKey applicationKey, String descriptor, IconUpdate iconUpdate );

    Node getApplicationNode( ApplicationKey applicationKey );

    ByteSource getApplicationSource( NodeId nodeId );

    Nodes getApplications();

    Node updateStartedState( ApplicationKey applicationKey, boolean started );

    /**
     * {@code true} when no migration from the legacy repository is under way: the applications persisted by an earlier version were
     * moved into this repository, see {@link ApplicationRepoMigrator}. {@code false} on a repository no migration has run on, and
     * while one runs.
     */
    boolean isMigrated();

    /**
     * Records on the repository whether the migration from the legacy repository is done, see {@link #isMigrated()}.
     */
    void markMigrated( boolean migrated );
}
