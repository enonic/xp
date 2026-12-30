package com.enonic.xp.perftest.content;

import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.TearDown;
import org.openjdk.jmh.annotations.Warmup;

import com.enonic.xp.content.ContentConstants;
import com.enonic.xp.data.PropertySet;
import com.enonic.xp.data.PropertyTree;
import com.enonic.xp.index.IndexConfig;
import com.enonic.xp.index.PatternIndexConfigDocument;
import com.enonic.xp.node.CreateNodeParams;
import com.enonic.xp.node.Node;

/**
 * Creates nodes with as many properties and index configurations as an ordinary content has.
 */
@BenchmarkMode( Mode.AverageTime )
@OutputTimeUnit( TimeUnit.MICROSECONDS )
@Warmup( iterations = 1, time = 5, timeUnit = TimeUnit.SECONDS )
@Measurement( iterations = 1, time = 10, timeUnit = TimeUnit.SECONDS )
@Fork( 1 )
@State( Scope.Benchmark )
public class NodeCreateBenchmark
{
    private static final List<String> MINIMAL_PATHS =
        List.of( "creator", "modifier", "createdTime", "modifiedTime", "owner", "page", "page.regions", "x", "type", "attachment", "site",
                 "publish", "inherit", "variantOf", "originProject", "validationErrors", "workflow", "displayName", "language" );

    private final AtomicInteger seq = new AtomicInteger();

    private Bootstrap bs;

    private PatternIndexConfigDocument indexConfig;

    @Setup( Level.Trial )
    public void setUp()
        throws Exception
    {
        bs = new Bootstrap();
        bs.start();
        bs.setRefreshInterval( "1s" );
        bs.setStoreThrottleType( "merge" );

        final PatternIndexConfigDocument.Builder builder = PatternIndexConfigDocument.create().defaultConfig( IndexConfig.BY_TYPE );
        MINIMAL_PATHS.forEach( path -> builder.add( path, IndexConfig.MINIMAL ) );
        indexConfig = builder.build();
    }

    @TearDown( Level.Trial )
    public void tearDown()
    {
        bs.stop();
    }

    @Benchmark
    public Node create()
    {
        return bs.callInDraftContext( () -> bs.nodeService.create( CreateNodeParams.create()
                                                                       .name( "node-" + seq.getAndIncrement() )
                                                                       .parent( ContentConstants.CONTENT_ROOT_PATH )
                                                                       .data( createData() )
                                                                       .indexConfigDocument( indexConfig )
                                                                       .build() ) );
    }

    private static PropertyTree createData()
    {
        final PropertyTree tree = new PropertyTree();
        tree.setString( "displayName", "Some content" );
        tree.setString( "type", "app:article" );
        final PropertySet data = tree.addSet( "data" );
        for ( int i = 0; i < 30; i++ )
        {
            data.addString( "field" + i, "some text value number " + i );
        }
        for ( int block = 0; block < 5; block++ )
        {
            final PropertySet blockSet = data.addSet( "blocks" );
            for ( int i = 0; i < 6; i++ )
            {
                blockSet.addString( "text" + i, "<p>block text " + i + "</p>" );
            }
        }
        return tree;
    }
}
