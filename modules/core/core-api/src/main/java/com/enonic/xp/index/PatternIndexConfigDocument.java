package com.enonic.xp.index;

import java.util.Objects;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.function.Function;

import com.google.common.base.CharMatcher;
import com.google.common.collect.ImmutableMap;
import com.google.common.collect.ImmutableSortedSet;

import com.enonic.xp.util.GlobPatternMatcher;


public final class PatternIndexConfigDocument
    implements IndexConfigDocument
{
    private static final CharMatcher GLOB_CHARACTERS = CharMatcher.anyOf( "*?[]{}\\" );

    private static final PatternIndexConfigDocument EMPTY = PatternIndexConfigDocument.create().build();

    private final String analyzer;

    private final ImmutableSortedSet<PathIndexConfig> pathIndexConfigs;

    private final ImmutableMap<IndexPath, PathIndexConfig> pathIndexConfigMap;

    private final IndexConfig defaultConfig;

    private final AllTextIndexConfig allTextConfig;

    public IndexConfig getDefaultConfig()
    {
        return defaultConfig;
    }

    private PatternIndexConfigDocument( final Builder builder )
    {
        this.analyzer = builder.analyzer;
        this.pathIndexConfigs = ImmutableSortedSet.copyOf( builder.pathIndexConfigs );
        this.pathIndexConfigMap =
            builder.pathIndexConfigs.stream().collect( ImmutableMap.toImmutableMap( PathIndexConfig::getIndexPath, Function.identity() ) );
        this.defaultConfig = builder.defaultConfig;
        this.allTextConfig = builder.allTextIndexConfig.build();
    }

    public static Builder create()
    {
        return new Builder();
    }

    public static Builder create( final PatternIndexConfigDocument source )
    {
        return new Builder( source );
    }

    public static PatternIndexConfigDocument empty()
    {
        return EMPTY;
    }

    @Override
    public String getAnalyzer()
    {
        return this.analyzer;
    }

    public SortedSet<PathIndexConfig> getPathIndexConfigs()
    {
        return pathIndexConfigs;
    }

    @Override
    public IndexConfig getConfigForPath( final IndexPath indexPath )
    {
        final PathIndexConfig exactMatch = pathIndexConfigMap.get( indexPath );

        if ( exactMatch != null )
        {
            return exactMatch.getIndexConfig();
        }

        final String path = indexPath.toString();
        for ( final PathIndexConfig pathIndexConfig : pathIndexConfigs )
        {
            final String pattern = pathIndexConfig.getIndexPath().toString();
            if ( GLOB_CHARACTERS.matchesAnyOf( pattern ) && GlobPatternMatcher.match( pattern, path, "." ) )
            {
                return pathIndexConfig.getIndexConfig();
            }

            if ( pathIndexConfig.matches( path ) )
            {
                return pathIndexConfig.getIndexConfig();
            }
        }

        return defaultConfig;
    }

    @Override
    public AllTextIndexConfig getAllTextConfig()
    {
        return allTextConfig;
    }

    @Override
    public boolean equals( final Object object )
    {
        return object == this || object instanceof PatternIndexConfigDocument that && Objects.equals( analyzer, that.analyzer ) &&
            Objects.equals( pathIndexConfigs, that.pathIndexConfigs ) && Objects.equals( defaultConfig, that.defaultConfig ) &&
            Objects.equals( allTextConfig, that.allTextConfig );
    }

    @Override
    public int hashCode()
    {
        return Objects.hash( analyzer, pathIndexConfigs, defaultConfig, allTextConfig );
    }

    public static final class Builder
    {
        private String analyzer;

        private SortedSet<PathIndexConfig> pathIndexConfigs = new TreeSet<>();

        private IndexConfig defaultConfig = IndexConfig.BY_TYPE;

        private AllTextIndexConfig.Builder allTextIndexConfig = AllTextIndexConfig.create();

        private Builder()
        {
        }

        private Builder( final PatternIndexConfigDocument source )
        {
            this.pathIndexConfigs = new TreeSet<>( source.pathIndexConfigs );
            this.defaultConfig = IndexConfig.create( source.defaultConfig ).build();
            this.allTextIndexConfig = AllTextIndexConfig.create( source.allTextConfig );
        }

        public Builder analyzer( final String analyzer )
        {
            this.analyzer = analyzer;
            return this;
        }

        public Builder add( final String path, final IndexConfig indexConfig )
        {
            add( PathIndexConfig.create().path( IndexPath.from( path ) ).indexConfig( indexConfig ).build() );

            return this;
        }

        public Builder add( final IndexPath path, final IndexConfig indexConfig )
        {
            add( PathIndexConfig.create().path( path ).indexConfig( indexConfig ).build() );

            return this;
        }

        public Builder add( final PathIndexConfig pathIndexConfig )
        {
            this.pathIndexConfigs.add( pathIndexConfig );
            return this;
        }

        public Builder remove( final PathIndexConfig pathIndexConfig )
        {
            this.pathIndexConfigs.remove( pathIndexConfig );
            return this;
        }

        public Builder defaultConfig( IndexConfig defaultConfig )
        {
            this.defaultConfig = defaultConfig;
            return this;
        }

        public Builder allTextConfig( AllTextIndexConfig allTextIndexConfig )
        {
            this.allTextIndexConfig = AllTextIndexConfig.create( allTextIndexConfig );
            return this;
        }

        public PatternIndexConfigDocument build()
        {
            return new PatternIndexConfigDocument( this );
        }
    }
}
