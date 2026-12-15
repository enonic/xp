package com.enonic.xp.impl.server.rest.model;

import com.fasterxml.jackson.annotation.JsonInclude;

public class ApplicationInstallResultJson
{
    private final ApplicationInstalledJson applicationInstalledJson;

    private final String failure;

    private final boolean forceRequired;

    private ApplicationInstallResultJson( final ApplicationInstalledJson applicationInstalledJson, final String failure,
                                          final boolean forceRequired )
    {
        this.applicationInstalledJson = applicationInstalledJson;
        this.failure = failure;
        this.forceRequired = forceRequired;
    }

    public static ApplicationInstallResultJson success( final ApplicationInfoJson application )
    {
        return new ApplicationInstallResultJson( new ApplicationInstalledJson( new ApplicationJson( application ) ), null, false );
    }

    public static ApplicationInstallResultJson failure( final String failure )
    {
        return new ApplicationInstallResultJson( null, failure, false );
    }

    /**
     * The installation was refused because it replaces what exists as nodes only; the same request with {@code force} installs.
     */
    public static ApplicationInstallResultJson forceRequired( final String failure )
    {
        return new ApplicationInstallResultJson( null, failure, true );
    }

    public String getFailure()
    {
        return failure;
    }

    @JsonInclude(JsonInclude.Include.NON_DEFAULT)
    public boolean isForceRequired()
    {
        return forceRequired;
    }

    public ApplicationInstalledJson getApplicationInstalledJson()
    {
        return applicationInstalledJson;
    }

    public static class ApplicationInstalledJson
    {
        private final ApplicationJson application;

        private ApplicationInstalledJson( final ApplicationJson application )
        {
            this.application = application;
        }

        public ApplicationJson getApplication()
        {
            return application;
        }
    }
}
