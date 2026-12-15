package com.enonic.xp.impl.server.rest.model;

import com.fasterxml.jackson.annotation.JsonProperty;

public class ApplicationInstallParams
{
    @JsonProperty("URL")
    private String url;

    private String sha512;

    private boolean force;

    public String getUrl()
    {
        return url;
    }

    public boolean isForce()
    {
        return force;
    }

    public String getSha512()
    {
        return sha512;
    }
}
