package com.enonic.xp.web.impl.multipart;

import jakarta.servlet.http.HttpServletRequest;

import org.osgi.service.component.annotations.Component;

import com.enonic.xp.web.impl.serializer.ServletRequestInput;
import com.enonic.xp.web.multipart.MultipartForm;
import com.enonic.xp.web.multipart.MultipartService;

@Component
@SuppressWarnings("deprecation")
public final class MultipartServiceImpl
    implements MultipartService
{
    @Override
    public MultipartForm parse( final HttpServletRequest req )
    {
        return ServletRequestInput.multipartForm( req );
    }
}
