package com.enonic.xp.lib.content.deserializer;

import java.util.Map;
import java.util.function.Function;

import com.enonic.xp.app.ApplicationKey;
import com.enonic.xp.data.PropertyTree;
import com.enonic.xp.form.Form;
import com.enonic.xp.form.PropertyTreeMarshallerService;
import com.enonic.xp.schema.content.ContentType;
import com.enonic.xp.schema.content.ContentTypeName;
import com.enonic.xp.schema.content.ContentTypeService;
import com.enonic.xp.schema.content.GetContentTypeParams;
import com.enonic.xp.schema.mixin.MixinDescriptor;
import com.enonic.xp.schema.mixin.MixinName;
import com.enonic.xp.schema.mixin.MixinService;
import com.enonic.xp.script.bean.BeanContext;
import com.enonic.xp.site.CmsDescriptor;
import com.enonic.xp.site.CmsService;

public final class PropertyTreeTranslator
{
    private final BeanContext beanContext;

    private final Function<ContentTypeName, Boolean> strictValidationResolver;

    public PropertyTreeTranslator( BeanContext beanContext, Function<ContentTypeName, Boolean> strictValidationResolver )
    {
        this.beanContext = beanContext;
        this.strictValidationResolver = strictValidationResolver;
    }

    public PropertyTree translate( Map<String, Object> map )
    {
        return marshal( map, Form.create().build(), false );
    }

    public PropertyTree translate( Map<String, Object> map, ContentTypeName contentTypeName )
    {
        final GetContentTypeParams params = GetContentTypeParams.from( contentTypeName );
        ContentType contentType = beanContext.withService( ContentTypeService.class, service -> service.getByName( params ) );
        if ( contentType == null )
        {
            throw new IllegalArgumentException( "Unknown content type: " + contentTypeName );
        }
        return marshal( map, contentType.getForm(), strictValidationResolver.apply( contentTypeName ) );
    }

    public PropertyTree translate( Map<String, Object> map, MixinName mixinName, ContentTypeName contentTypeName )
    {
        MixinDescriptor mixinDescriptor = beanContext.withService( MixinService.class, service -> service.getByName( mixinName ) );
        if ( mixinDescriptor == null )
        {
            throw new IllegalArgumentException( "Unknown mixin: " + mixinName );
        }
        return marshal( map, mixinDescriptor.getForm(), strictValidationResolver.apply( contentTypeName ) );
    }

    public PropertyTree translate( Map<String, Object> map, ApplicationKey appKey, ContentTypeName contentTypeName )
    {
        CmsDescriptor descriptor = beanContext.withService( CmsService.class, service -> service.getDescriptor( appKey ) );
        if ( descriptor == null )
        {
            throw new IllegalArgumentException( "Unknown site descriptor: " + appKey );
        }
        Form form = descriptor.getForm();
        return marshal( map, form, strictValidationResolver.apply( contentTypeName ) );
    }

    private PropertyTree marshal( Map<String, Object> map, Form form, boolean strict )
    {
        return beanContext.withService( PropertyTreeMarshallerService.class, service -> service.marshal( map, form, strict ) );
    }
}
