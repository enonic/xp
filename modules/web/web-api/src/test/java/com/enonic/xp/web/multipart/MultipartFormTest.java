package com.enonic.xp.web.multipart;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

class MultipartFormTest
{
    @Test
    @SuppressWarnings("deprecation")
    void emptyForm()
    {
        final MultipartForm form = MultipartForm.empty();

        assertThat( form.isEmpty() ).isTrue();
        assertThat( form.getSize() ).isZero();
        assertThat( form ).isEmpty();
        assertThat( form.get( "file" ) ).isNull();
        assertThat( form.get( "file", 1 ) ).isNull();
        assertThat( form.getAsString( "file" ) ).isNull();
        assertDoesNotThrow( form::delete );
    }
}
