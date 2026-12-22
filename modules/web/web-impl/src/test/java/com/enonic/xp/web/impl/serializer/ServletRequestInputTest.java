package com.enonic.xp.web.impl.serializer;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.charset.UnsupportedCharsetException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.google.common.collect.ImmutableListMultimap;
import com.google.common.collect.Multimap;

import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.Part;

import com.enonic.xp.web.HttpStatus;
import com.enonic.xp.web.WebException;
import com.enonic.xp.web.multipart.MultipartForm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ServletRequestInputTest
{
    private final Map<String, Object> attributes = new HashMap<>();

    private HttpServletRequest request;

    @BeforeEach
    void setUp()
    {
        this.request = mock( HttpServletRequest.class );
        doAnswer( invocation -> this.attributes.put( invocation.getArgument( 0 ), invocation.getArgument( 1 ) ) ).when( this.request )
            .setAttribute( any(), any() );
        when( this.request.getAttribute( any() ) ).thenAnswer( invocation -> this.attributes.get( invocation.<String>getArgument( 0 ) ) );
    }

    @Test
    void inputWithoutBodyNeverReadsTheBody()
        throws Exception
    {
        when( this.request.getQueryString() ).thenReturn( "a=1&b=2" );
        when( this.request.getContentType() ).thenReturn( "multipart/form-data; boundary=x" );

        final ServletRequestInput input = ServletRequestInput.withoutBody( this.request );

        assertThat( input.params() ).isEqualTo( ImmutableListMultimap.of( "a", "1", "b", "2" ) );
        assertThat( input.body() ).isEmpty();
        assertThat( input.multipartForm().isEmpty() ).isTrue();
        verify( this.request, never() ).getParameterMap();
        verify( this.request, never() ).getInputStream();
        verify( this.request, never() ).getParts();
    }

    @Test
    void inputWithoutBodyTakesFormFieldsWhenCreated()
    {
        when( this.request.getQueryString() ).thenReturn( "a=1" );
        when( this.request.getContentType() ).thenReturn( "application/x-www-form-urlencoded" );
        when( this.request.getParameterMap() ).thenReturn( parameters( "a", new String[]{"1"}, "b", new String[]{"3"} ) );

        final ServletRequestInput input = ServletRequestInput.withoutBody( this.request );
        verify( this.request, times( 1 ) ).getParameterMap();

        assertThat( input.params() ).isEqualTo( ImmutableListMultimap.of( "a", "1", "b", "3" ) );
        verify( this.request, times( 1 ) ).getParameterMap();
    }

    @Test
    void inputWithoutBodyLeavesTheServletRequestAloneOnceCreated()
    {
        when( this.request.getQueryString() ).thenReturn( "a=1" );
        when( this.request.getContentType() ).thenReturn( "application/json" );

        final ServletRequestInput input = ServletRequestInput.withoutBody( this.request );
        verify( this.request, never() ).getParameterMap();
        clearInvocations( this.request );

        assertThat( input.params() ).isEqualTo( ImmutableListMultimap.of( "a", "1" ) );
        assertThat( input.body() ).isEmpty();
        assertThat( input.multipartForm().isEmpty() ).isTrue();
        input.discardUnreadBody();
        assertThat( input.params() ).isEqualTo( ImmutableListMultimap.of( "a", "1" ) );
        verifyNoInteractions( this.request );
    }

    @Test
    void inputWithoutBodyLeavesOutAQueryThatCanNotBeRead()
    {
        when( this.request.getQueryString() ).thenReturn( "a=1&b=%zz" );

        final ServletRequestInput input = ServletRequestInput.withoutBody( this.request );

        assertThat( input.params().isEmpty() ).isTrue();
        verify( this.request, never() ).getParameterMap();
    }

    @Test
    void inputWithoutBodyLeavesOutAFormThatCanNotBeRead()
    {
        when( this.request.getQueryString() ).thenReturn( "a=1" );
        when( this.request.getContentType() ).thenReturn( "application/x-www-form-urlencoded" );
        when( this.request.getParameterMap() ).thenThrow( new IllegalStateException( "Unable to parse form content" ) );

        final ServletRequestInput input = ServletRequestInput.withoutBody( this.request );

        assertThat( input.params() ).isEqualTo( ImmutableListMultimap.of( "a", "1" ) );
    }

    @Test
    void formThatAnInputWithoutBodyCouldNotReadIsBadRequestForTheInputWithBody()
    {
        final IllegalStateException failure = new IllegalStateException( "Unable to parse form content" );
        when( this.request.getQueryString() ).thenReturn( "a=1" );
        when( this.request.getContentType() ).thenReturn( "application/x-www-form-urlencoded" );
        when( this.request.getParameterMap() ).thenThrow( failure ).thenReturn( parameters( "a", new String[]{"1"} ) );

        ServletRequestInput.withoutBody( this.request );
        final Multimap<String, String> params = ServletRequestInput.withBody( this.request, 100 ).params();

        assertThatThrownBy( params::isEmpty ).isInstanceOfSatisfying( WebException.class, e -> {
            assertThat( e.getStatus() ).isEqualTo( HttpStatus.BAD_REQUEST );
            assertThat( e.getCause() ).isSameAs( failure );
        } );
        verify( this.request, times( 1 ) ).getParameterMap();
    }

    @Test
    void formThatTheInputWithBodyCouldNotReadIsLeftOutOfAnInputWithoutBody()
    {
        when( this.request.getQueryString() ).thenReturn( "a=1" );
        when( this.request.getContentType() ).thenReturn( "application/x-www-form-urlencoded" );
        when( this.request.getParameterMap() ).thenThrow( new IllegalStateException( "Unable to parse form content" ) )
            .thenReturn( parameters( "a", new String[]{"1"}, "b", new String[]{"partly read"} ) );

        final Multimap<String, String> params = ServletRequestInput.withBody( this.request, 100 ).params();
        assertThatThrownBy( params::isEmpty ).isInstanceOf( WebException.class );

        assertThat( ServletRequestInput.withoutBody( this.request ).params() ).isEqualTo( ImmutableListMultimap.of( "a", "1" ) );
        verify( this.request, times( 1 ) ).getParameterMap();
    }

    @Test
    void inputWithoutBodyLeavesAMultipartParsedLaterAlone()
        throws Exception
    {
        multipart( "title" );
        when( this.request.getQueryString() ).thenReturn( "a=1" );

        final ServletRequestInput input = ServletRequestInput.withoutBody( this.request );
        assertThat( ServletRequestInput.multipartForm( this.request ) ).extracting( "name" ).containsExactly( "title" );

        assertThat( input.params() ).isEqualTo( ImmutableListMultimap.of( "a", "1" ) );
        assertThat( input.multipartForm().isEmpty() ).isTrue();
        verify( this.request, never() ).getParameterMap();
    }

    @Test
    void queryIsParsedOnFirstUseOfParams()
    {
        when( this.request.getQueryString() ).thenReturn( "a=%zz" );

        final Multimap<String, String> params = ServletRequestInput.withBody( this.request, 100 ).params();

        assertThatThrownBy( params::size ).isInstanceOf( WebException.class );
        verify( this.request, never() ).getParameterMap();
    }

    @Test
    void formFieldsAreReadOnFirstUseOfParams()
    {
        when( this.request.getQueryString() ).thenReturn( "a=1" );
        when( this.request.getContentType() ).thenReturn( "Application/X-WWW-Form-Urlencoded ; charset=UTF-8" );
        when( this.request.getParameterMap() ).thenReturn( parameters( "a", new String[]{"1", "2"}, "b", new String[]{"3"} ) );

        final Multimap<String, String> params = ServletRequestInput.withBody( this.request, 100 ).params();
        verify( this.request, never() ).getParameterMap();

        assertThat( params ).isEqualTo( ImmutableListMultimap.of( "a", "1", "a", "2", "b", "3" ) );
        assertThat( params.get( "b" ) ).containsExactly( "3" );
        verify( this.request, times( 1 ) ).getParameterMap();
    }

    @Test
    void formFieldsAreNotReadAfterDiscard()
    {
        when( this.request.getQueryString() ).thenReturn( "a=1" );
        when( this.request.getContentType() ).thenReturn( "application/x-www-form-urlencoded" );

        final ServletRequestInput input = ServletRequestInput.withBody( this.request, 100 );
        input.discardUnreadBody();

        assertThat( input.params() ).isEqualTo( ImmutableListMultimap.of( "a", "1" ) );
        verify( this.request, never() ).getParameterMap();
    }

    @Test
    void formFieldsReadBeforeDiscardStay()
    {
        when( this.request.getContentType() ).thenReturn( "application/x-www-form-urlencoded" );
        when( this.request.getParameterMap() ).thenReturn( parameters( "b", new String[]{"3"} ) );

        final ServletRequestInput input = ServletRequestInput.withBody( this.request, 100 );
        input.params().put( "c", "4" );
        input.discardUnreadBody();

        assertThat( input.params() ).isEqualTo( ImmutableListMultimap.of( "b", "3", "c", "4" ) );
    }

    @Test
    void paramsOfOtherContentTypesComeFromTheQuery()
    {
        when( this.request.getQueryString() ).thenReturn( "a=1" );
        when( this.request.getContentType() ).thenReturn( "application/json" );

        assertThat( ServletRequestInput.withBody( this.request, 100 ).params() ).isEqualTo( ImmutableListMultimap.of( "a", "1" ) );
        verify( this.request, never() ).getParameterMap();
    }

    @Test
    void multipartIsNotParsedByParams()
        throws Exception
    {
        when( this.request.getQueryString() ).thenReturn( "a=1" );
        when( this.request.getContentType() ).thenReturn( "multipart/form-data; boundary=x" );

        assertThat( ServletRequestInput.withBody( this.request, 100 ).params() ).isEqualTo( ImmutableListMultimap.of( "a", "1" ) );
        verify( this.request, never() ).getParameterMap();
        verify( this.request, never() ).getParts();
    }

    @Test
    void multipartFormIsParsedOnce()
        throws Exception
    {
        multipart( "title", "file" );

        final ServletRequestInput input = ServletRequestInput.withBody( this.request, 100 );
        verify( this.request, never() ).getParts();

        final MultipartForm form = input.multipartForm();
        assertThat( form ).extracting( "name" ).containsExactly( "title", "file" );
        assertThat( input.multipartForm() ).isSameAs( form );
        verify( this.request, times( 1 ) ).getParts();
    }

    @Test
    void multipartFormIsParsedWithoutReadingTheParams()
        throws Exception
    {
        multipart( "title" );
        when( this.request.getQueryString() ).thenReturn( "a=1" );

        final ServletRequestInput input = ServletRequestInput.withBody( this.request, 100 );

        assertThat( input.multipartForm() ).extracting( "name" ).containsExactly( "title" );
        verify( this.request, never() ).getParameterMap();
    }

    @Test
    void multipartFormOfARequestWithAnUnreadableQueryIsTheSameOnEveryCall()
        throws Exception
    {
        multipart( "title" );
        when( this.request.getQueryString() ).thenReturn( "a=%zz" );
        when( this.request.getParameterMap() ).thenThrow( new IllegalStateException( "Unable to parse URI query" ) );

        final ServletRequestInput input = ServletRequestInput.withBody( this.request, 100 );
        final MultipartForm form = input.multipartForm();

        assertThat( form ).extracting( "name" ).containsExactly( "title" );
        assertThat( input.multipartForm() ).isSameAs( form );

        final Multimap<String, String> params = input.params();
        assertThatThrownBy( params::isEmpty ).isInstanceOfSatisfying( WebException.class, e -> assertThat( e.getStatus() ).isEqualTo(
            HttpStatus.BAD_REQUEST ) );
        assertThatThrownBy( params::isEmpty ).isInstanceOf( WebException.class );
        assertThat( input.multipartForm() ).isSameAs( form );
        verify( this.request, times( 1 ) ).getParts();
    }

    @Test
    void multipartFormIsParsedAfterTheParamsCouldNotBeRead()
        throws Exception
    {
        multipart( "title" );
        when( this.request.getQueryString() ).thenReturn( "a=%zz" );
        when( this.request.getParameterMap() ).thenThrow( new IllegalStateException( "Unable to parse URI query" ) );

        final ServletRequestInput input = ServletRequestInput.withBody( this.request, 100 );
        final Multimap<String, String> params = input.params();
        assertThatThrownBy( params::isEmpty ).isInstanceOf( WebException.class );

        final MultipartForm form = input.multipartForm();

        assertThat( form ).extracting( "name" ).containsExactly( "title" );
        assertThat( input.multipartForm() ).isSameAs( form );
        assertThatThrownBy( params::isEmpty ).isInstanceOfSatisfying( WebException.class, e -> assertThat( e.getStatus() ).isEqualTo(
            HttpStatus.BAD_REQUEST ) );
    }

    @Test
    void multipartFormOfOtherContentTypesIsEmpty()
        throws Exception
    {
        when( this.request.getContentType() ).thenReturn( "application/x-www-form-urlencoded" );

        assertThat( ServletRequestInput.withBody( this.request, 100 ).multipartForm().isEmpty() ).isTrue();
        assertThat( ServletRequestInput.multipartForm( this.request ).isEmpty() ).isTrue();
        verify( this.request, never() ).getParts();
    }

    @Test
    void multipartFieldsJoinParamsThatAreAlreadyUsed()
        throws Exception
    {
        multipart( "title" );
        when( this.request.getQueryString() ).thenReturn( "a=1&gone=2" );

        final ServletRequestInput input = ServletRequestInput.withBody( this.request, 100 );
        final Multimap<String, String> params = input.params();
        params.removeAll( "gone" );
        params.put( "added", "3" );

        when( this.request.getParameterMap() ).thenReturn(
            parameters( "a", new String[]{"1", "field"}, "gone", new String[]{"2"}, "title", new String[]{"Hello"} ) );
        input.multipartForm();
        input.multipartForm();

        assertThat( params ).isEqualTo( ImmutableListMultimap.of( "a", "1", "a", "field", "added", "3", "title", "Hello" ) );
    }

    @Test
    void multipartFieldsThatCanNotJoinUsedParamsAreBadRequestUntilDiscard()
        throws Exception
    {
        multipart( "title" );
        when( this.request.getQueryString() ).thenReturn( "a=1" );
        when( this.request.getParameterMap() ).thenThrow( new IllegalStateException( "Too many form keys" ) );

        final ServletRequestInput input = ServletRequestInput.withBody( this.request, 100 );
        final Multimap<String, String> params = input.params();
        assertThat( params ).isEqualTo( ImmutableListMultimap.of( "a", "1" ) );

        final MultipartForm form = input.multipartForm();
        assertThat( input.multipartForm() ).isSameAs( form );

        assertThatThrownBy( params::isEmpty ).isInstanceOfSatisfying( WebException.class, e -> assertThat( e.getStatus() ).isEqualTo(
            HttpStatus.BAD_REQUEST ) );
        assertThatThrownBy( params::isEmpty ).isInstanceOf( WebException.class );
        verify( this.request, times( 1 ) ).getParameterMap();

        assertDoesNotThrow( input::discardUnreadBody );
        assertThat( params ).isEqualTo( ImmutableListMultimap.of( "a", "1" ) );
        assertThat( input.multipartForm() ).isSameAs( form );
    }

    @Test
    void multipartFieldsJoinUsedParamsWhenTheUnreadBodyIsDiscarded()
        throws Exception
    {
        multipart( "title" );
        when( this.request.getQueryString() ).thenReturn( "a=1" );

        final ServletRequestInput input = ServletRequestInput.withBody( this.request, 100 );
        final Multimap<String, String> params = input.params();
        assertThat( params ).isEqualTo( ImmutableListMultimap.of( "a", "1" ) );

        when( this.request.getParameterMap() ).thenReturn( parameters( "a", new String[]{"1"}, "title", new String[]{"Hello"} ) );
        input.multipartForm();
        input.discardUnreadBody();
        clearInvocations( this.request );

        assertThat( params ).isEqualTo( ImmutableListMultimap.of( "a", "1", "title", "Hello" ) );
        verifyNoInteractions( this.request );
    }

    @Test
    void multipartFieldsThatCanNotBeReadAreLeftOutWhenTheUnreadBodyIsDiscarded()
        throws Exception
    {
        multipart( "title" );
        when( this.request.getQueryString() ).thenReturn( "a=1" );
        when( this.request.getParameterMap() ).thenThrow( new IllegalStateException( "Too many form keys" ) );

        final ServletRequestInput input = ServletRequestInput.withBody( this.request, 100 );
        input.multipartForm();

        assertDoesNotThrow( input::discardUnreadBody );
        assertThat( input.params() ).isEqualTo( ImmutableListMultimap.of( "a", "1" ) );
    }

    @Test
    void multipartFieldsAreInParamsUsedAfterTheFormIsParsed()
        throws Exception
    {
        multipart( "title" );
        when( this.request.getQueryString() ).thenReturn( "a=1" );
        when( this.request.getParameterMap() ).thenReturn( parameters( "a", new String[]{"1"}, "title", new String[]{"Hello"} ) );

        final ServletRequestInput input = ServletRequestInput.withBody( this.request, 100 );
        input.multipartForm();

        assertThat( input.params() ).isEqualTo( ImmutableListMultimap.of( "a", "1", "title", "Hello" ) );
    }

    @Test
    void multipartFormAndFieldsStayAvailableAfterDiscard()
        throws Exception
    {
        multipart( "title" );
        when( this.request.getParameterMap() ).thenReturn( parameters( "title", new String[]{"Hello"} ) );

        final ServletRequestInput input = ServletRequestInput.withBody( this.request, 100 );
        final MultipartForm form = input.multipartForm();
        input.discardUnreadBody();

        assertThat( input.multipartForm() ).isSameAs( form );
        assertThat( input.params() ).isEqualTo( ImmutableListMultimap.of( "title", "Hello" ) );
    }

    @Test
    void multipartFormIsNotParsedAfterDiscard()
        throws Exception
    {
        multipart( "title" );

        final ServletRequestInput input = ServletRequestInput.withBody( this.request, 100 );
        input.discardUnreadBody();

        assertThat( input.multipartForm().isEmpty() ).isTrue();
        verify( this.request, never() ).getParts();
    }

    @Test
    void unreadableMultipartIsBadRequestUntilDiscard()
        throws Exception
    {
        when( this.request.getContentType() ).thenReturn( "multipart/form-data; boundary=x" );
        when( this.request.getParts() ).thenThrow( new ServletException( "bad multipart" ) );

        final ServletRequestInput input = ServletRequestInput.withBody( this.request, 100 );

        assertThatThrownBy( input::multipartForm ).isInstanceOfSatisfying( WebException.class, e -> assertThat(
            e.getStatus() ).isEqualTo( HttpStatus.BAD_REQUEST ) );
        assertThatThrownBy( input::multipartForm ).isInstanceOf( WebException.class );
        verify( this.request, times( 1 ) ).getParts();

        input.discardUnreadBody();
        assertThat( input.multipartForm().isEmpty() ).isTrue();
    }

    @Test
    void multipartReadFailureIsUnchecked()
        throws Exception
    {
        when( this.request.getContentType() ).thenReturn( "multipart/form-data; boundary=x" );
        when( this.request.getParts() ).thenThrow( new IOException( "connection reset" ) );

        final ServletRequestInput input = ServletRequestInput.withBody( this.request, 100 );

        assertThatThrownBy( input::multipartForm ).isInstanceOf( UncheckedIOException.class ).hasRootCauseMessage( "connection reset" );
    }

    @Test
    void servletRequestMultipartFormIsTheFormOfItsInput()
        throws Exception
    {
        multipart( "title" );
        when( this.request.getQueryString() ).thenReturn( "a=1" );
        when( this.request.getParameterMap() ).thenReturn( parameters( "a", new String[]{"1"}, "title", new String[]{"Hello"} ) );

        final ServletRequestInput input = ServletRequestInput.withBody( this.request, 100 );
        final Multimap<String, String> params = input.params();
        assertThat( params ).isEqualTo( ImmutableListMultimap.of( "a", "1" ) );

        final MultipartForm form = ServletRequestInput.multipartForm( this.request );

        assertThat( form ).isSameAs( input.multipartForm() );
        assertThat( params ).isEqualTo( ImmutableListMultimap.of( "a", "1", "title", "Hello" ) );
        verify( this.request, times( 1 ) ).getParts();
    }

    @Test
    void servletRequestMultipartFormParsedBeforeTheInputIsCreated()
        throws Exception
    {
        multipart( "title" );
        when( this.request.getQueryString() ).thenReturn( "a=1" );
        when( this.request.getParameterMap() ).thenReturn( parameters( "a", new String[]{"1"}, "title", new String[]{"Hello"} ) );

        assertThat( ServletRequestInput.multipartForm( this.request ) ).extracting( "name" ).containsExactly( "title" );

        assertThat( ServletRequestInput.withBody( this.request, 100 ).params() ).isEqualTo(
            ImmutableListMultimap.of( "a", "1", "title", "Hello" ) );
        assertThat( ServletRequestInput.withoutBody( this.request ).params() ).isEqualTo(
            ImmutableListMultimap.of( "a", "1", "title", "Hello" ) );
    }

    @Test
    void servletRequestMultipartFormParsedAfterDiscardLeavesParamsAlone()
        throws Exception
    {
        multipart( "title" );
        when( this.request.getQueryString() ).thenReturn( "a=1" );

        final ServletRequestInput input = ServletRequestInput.withBody( this.request, 100 );
        input.discardUnreadBody();

        assertThat( ServletRequestInput.multipartForm( this.request ) ).extracting( "name" ).containsExactly( "title" );
        assertThat( input.params() ).isEqualTo( ImmutableListMultimap.of( "a", "1" ) );
        assertThat( input.multipartForm().isEmpty() ).isTrue();
        verify( this.request, never() ).getParameterMap();
    }

    @Test
    void unreadableFormIsBadRequestUntilDiscard()
    {
        when( this.request.getQueryString() ).thenReturn( "a=1" );
        when( this.request.getContentType() ).thenReturn( "application/x-www-form-urlencoded" );
        when( this.request.getParameterMap() ).thenThrow( new IllegalStateException( "Unable to parse form content" ) );

        final ServletRequestInput input = ServletRequestInput.withBody( this.request, 100 );
        final Multimap<String, String> params = input.params();

        assertThatThrownBy( params::isEmpty ).isInstanceOfSatisfying( WebException.class, e -> assertThat( e.getStatus() ).isEqualTo(
            HttpStatus.BAD_REQUEST ) );
        assertThatThrownBy( params::isEmpty ).isInstanceOf( WebException.class );
        verify( this.request, times( 1 ) ).getParameterMap();

        input.discardUnreadBody();
        assertThat( params ).isEqualTo( ImmutableListMultimap.of( "a", "1" ) );
    }

    @Test
    void malformedQueryIsBadRequestUntilDiscard()
    {
        when( this.request.getQueryString() ).thenReturn( "a=%zz" );

        final ServletRequestInput input = ServletRequestInput.withBody( this.request, 100 );
        final Multimap<String, String> params = input.params();

        assertThatThrownBy( params::isEmpty ).isInstanceOfSatisfying( WebException.class, e -> assertThat( e.getStatus() ).isEqualTo(
            HttpStatus.BAD_REQUEST ) );

        input.discardUnreadBody();
        assertThat( params.isEmpty() ).isTrue();
    }

    @Test
    void textBodyIsReadOnce()
        throws Exception
    {
        textBody( "Hello" );

        final ServletRequestInput input = ServletRequestInput.withBody( this.request, 100 );
        verify( this.request, never() ).getInputStream();

        assertThat( input.body() ).contains( "Hello" );
        assertThat( input.body() ).contains( "Hello" );
        verify( this.request, times( 1 ) ).getInputStream();
    }

    @Test
    void bodyIsNotReadAfterDiscard()
        throws Exception
    {
        textBody( "Hello" );

        final ServletRequestInput input = ServletRequestInput.withBody( this.request, 100 );
        input.discardUnreadBody();

        assertThat( input.body() ).isEmpty();
        verify( this.request, never() ).getInputStream();
    }

    @Test
    void bodyReadBeforeDiscardStays()
        throws Exception
    {
        textBody( "Hello" );

        final ServletRequestInput input = ServletRequestInput.withBody( this.request, 100 );
        input.body();
        input.discardUnreadBody();

        assertThat( input.body() ).contains( "Hello" );
    }

    @Test
    void tooLargeBodyIsRejectedUntilDiscard()
        throws Exception
    {
        textBody( "Hello World" );

        final ServletRequestInput input = ServletRequestInput.withBody( this.request, 5 );

        assertTooLarge( input::body );
        assertTooLarge( input::body );
        assertTooLarge( () -> input.body( 11 ) );
        verify( this.request, times( 1 ) ).getInputStream();

        input.discardUnreadBody();
        assertThat( input.body() ).isEmpty();
    }

    @Test
    void bodyIsReadWithinTheLimitOfTheCall()
        throws Exception
    {
        textBody( "Hello World" );

        final ServletRequestInput input = ServletRequestInput.withBody( this.request, 5 );

        assertThat( input.body( 11 ) ).contains( "Hello World" );
        assertThat( input.body() ).contains( "Hello World" );
        verify( this.request, times( 1 ) ).getInputStream();
    }

    @Test
    void bodyLargerThanTheLimitOfTheCallIsRejected()
        throws Exception
    {
        textBody( "Hello World" );

        final ServletRequestInput input = ServletRequestInput.withBody( this.request, 100 );

        assertTooLarge( () -> input.body( 10 ) );
        assertTooLarge( input::body );
        assertTooLarge( () -> input.body( 100 ) );
        verify( this.request, times( 1 ) ).getInputStream();
    }

    @Test
    void bodyOfADeclaredSizeOverTheDefaultLimitIsRejectedUntilDiscardWithoutReading()
        throws Exception
    {
        textBody( "Hello World" );
        when( this.request.getContentLengthLong() ).thenReturn( 11L );

        final ServletRequestInput input = ServletRequestInput.withBody( this.request, 5 );

        assertTooLarge( input::body );
        assertTooLarge( () -> input.body( 11 ) );
        assertTooLarge( () -> input.body( Long.MAX_VALUE ) );
        assertTooLarge( input::body );
        assertThat( input.hasBody() ).isTrue();

        input.discardUnreadBody();
        assertThat( input.body() ).isEmpty();
        assertThat( input.body( 11 ) ).isEmpty();
        assertThat( input.hasBody() ).isFalse();
        verify( this.request, never() ).getInputStream();
    }

    @Test
    void bodyOfADeclaredSizeOverTheLimitOfTheFirstCallIsRejectedWithoutReading()
        throws Exception
    {
        textBody( "Hello World" );
        when( this.request.getContentLengthLong() ).thenReturn( 11L );

        final ServletRequestInput input = ServletRequestInput.withBody( this.request, 100 );

        assertTooLarge( () -> input.body( 10 ) );
        assertTooLarge( input::body );
        assertTooLarge( () -> input.body( 100 ) );
        verify( this.request, never() ).getInputStream();
    }

    @Test
    void laterCallsRepeatTheRejectionOfTheFirstCall()
        throws Exception
    {
        textBody( "Hello World" );
        when( this.request.getContentLengthLong() ).thenReturn( 11L );

        final ServletRequestInput input = ServletRequestInput.withBody( this.request, 100 );

        assertThatThrownBy( () -> input.body( 10 ) ).hasMessage( "Request body exceeds the maximum of 10 bytes" );
        assertThatThrownBy( input::body ).hasMessage( "Request body exceeds the maximum of 10 bytes" );
        assertThatThrownBy( () -> input.body( 7 ) ).hasMessage( "Request body exceeds the maximum of 10 bytes" );
    }

    @Test
    void bodyThatIsAlreadyReadIsReturnedWhateverTheLimitOfTheCall()
        throws Exception
    {
        textBody( "Hello World" );

        final ServletRequestInput input = ServletRequestInput.withBody( this.request, 100 );
        input.body();

        assertThat( input.body( 0 ) ).contains( "Hello World" );
        assertThat( input.body( 10 ) ).contains( "Hello World" );
        assertThat( input.body() ).contains( "Hello World" );
        verify( this.request, times( 1 ) ).getInputStream();
    }

    @Test
    void bodyInAnUnsupportedCharsetIsUnsupportedMediaTypeUntilDiscardWithoutReading()
        throws Exception
    {
        unsupportedCharset( "text/plain; charset=nope" );

        final ServletRequestInput input = ServletRequestInput.withBody( this.request, 100 );

        assertThat( input.hasBody() ).isTrue();
        assertUnsupportedMediaType( input::body );
        assertUnsupportedMediaType( () -> input.body( 5 ) );
        assertUnsupportedMediaType( input::body );

        input.discardUnreadBody();
        assertThat( input.body() ).isEmpty();
        assertThat( input.hasBody() ).isFalse();
        verify( this.request, never() ).getInputStream();
    }

    @Test
    void bodyOfADeclaredSizeOverTheLimitInAnUnsupportedCharsetIsTooLarge()
        throws Exception
    {
        unsupportedCharset( "application/json; charset=nope" );
        when( this.request.getContentLengthLong() ).thenReturn( 11L );

        final ServletRequestInput input = ServletRequestInput.withBody( this.request, 5 );

        assertTooLarge( input::body );
        verify( this.request, never() ).getInputStream();
    }

    @Test
    void requestWithAnUnsupportedCharsetHasItsQueryParams()
    {
        unsupportedCharset( "text/plain; charset=nope" );
        when( this.request.getQueryString() ).thenReturn( "a=1" );

        assertThat( ServletRequestInput.withBody( this.request, 100 ).params() ).isEqualTo( ImmutableListMultimap.of( "a", "1" ) );
        assertThat( ServletRequestInput.withoutBody( this.request ).params() ).isEqualTo( ImmutableListMultimap.of( "a", "1" ) );
        assertThat( ServletRequestInput.withoutBody( this.request ).body() ).isEmpty();
        verify( this.request, never() ).getParameterMap();
    }

    @Test
    void formInAnUnsupportedCharsetIsBadRequestWhenTheParamsAreUsed()
    {
        unsupportedCharset( "application/x-www-form-urlencoded; charset=nope" );
        when( this.request.getQueryString() ).thenReturn( "a=1" );
        when( this.request.getParameterMap() ).thenThrow( new IllegalStateException( "Unable to parse form content" ) );

        final ServletRequestInput input = ServletRequestInput.withBody( this.request, 100 );

        assertThat( input.hasBody() ).isFalse();
        assertThat( input.body() ).isEmpty();
        assertBadRequest( () -> input.params().isEmpty() );
        assertThat( ServletRequestInput.withoutBody( this.request ).params() ).isEqualTo( ImmutableListMultimap.of( "a", "1" ) );
    }

    @Test
    void multipartFormInAnUnsupportedCharsetIsBadRequestWhenItIsAskedFor()
        throws Exception
    {
        unsupportedCharset( "multipart/form-data; boundary=x; charset=nope" );
        when( this.request.getParts() ).thenThrow( new ServletException( "bad multipart", new UnsupportedCharsetException( "nope" ) ) );

        final ServletRequestInput input = ServletRequestInput.withBody( this.request, 100 );
        verify( this.request, never() ).getParts();

        assertBadRequest( input::multipartForm );
        assertThat( ServletRequestInput.withoutBody( this.request ).multipartForm().isEmpty() ).isTrue();
    }

    @Test
    void multipartFormOfAServletRequestWithAnUnsupportedCharsetIsBadRequest()
        throws Exception
    {
        unsupportedCharset( "multipart/form-data; boundary=x; charset=nope" );
        when( this.request.getParts() ).thenThrow( new ServletException( "bad multipart", new UnsupportedCharsetException( "nope" ) ) );

        assertBadRequest( () -> ServletRequestInput.multipartForm( this.request ) );
    }

    @Test
    void hasBodyLeavesTheBodyUnread()
        throws Exception
    {
        textBody( "Hello" );

        final ServletRequestInput unread = ServletRequestInput.withBody( this.request, 100 );
        assertThat( unread.hasBody() ).isTrue();
        verify( this.request, never() ).getInputStream();

        unread.discardUnreadBody();
        assertThat( unread.hasBody() ).isFalse();

        final ServletRequestInput read = ServletRequestInput.withBody( this.request, 100 );
        read.body();
        read.discardUnreadBody();
        assertThat( read.hasBody() ).isTrue();

        assertThat( ServletRequestInput.withoutBody( this.request ).hasBody() ).isFalse();
    }

    @Test
    void requestOfAnotherContentTypeHasNoBody()
        throws Exception
    {
        when( this.request.getContentType() ).thenReturn( "application/octet-stream" );

        final ServletRequestInput input = ServletRequestInput.withBody( this.request, 100 );

        assertThat( input.hasBody() ).isFalse();
        assertThat( input.body() ).isEmpty();
        assertThat( input.body( 0 ) ).isEmpty();
        verify( this.request, never() ).getInputStream();
    }

    @Test
    void bodyReadFailureIsUnchecked()
        throws Exception
    {
        when( this.request.getContentType() ).thenReturn( "text/plain" );
        when( this.request.getInputStream() ).thenThrow( new IOException( "connection reset" ) );

        final ServletRequestInput input = ServletRequestInput.withBody( this.request, 100 );

        assertThatThrownBy( input::body ).isInstanceOf( UncheckedIOException.class ).hasRootCauseMessage( "connection reset" );
    }

    private void unsupportedCharset( final String contentType )
    {
        when( this.request.getContentType() ).thenThrow( new UnsupportedCharsetException( "nope" ) );
        when( this.request.getHeader( "Content-Type" ) ).thenReturn( contentType );
        when( this.request.getCharacterEncoding() ).thenReturn( "nope" );
        when( this.request.getContentLengthLong() ).thenReturn( -1L );
    }

    private static void assertBadRequest( final ThrowingCallable call )
    {
        assertThatThrownBy( call ).isInstanceOfSatisfying( WebException.class, e -> assertThat( e.getStatus() ).isEqualTo(
            HttpStatus.BAD_REQUEST ) );
    }

    private static void assertUnsupportedMediaType( final ThrowingCallable body )
    {
        assertThatThrownBy( body ).isInstanceOfSatisfying( WebException.class, e -> {
            assertThat( e.getStatus() ).isEqualTo( HttpStatus.UNSUPPORTED_MEDIA_TYPE );
            assertThat( e.getCause() ).isInstanceOf( UnsupportedCharsetException.class );
        } );
    }

    private static void assertTooLarge( final ThrowingCallable body )
    {
        assertThatThrownBy( body ).isInstanceOfSatisfying( WebException.class,
                                                           e -> assertThat( e.getStatus() ).isEqualTo( HttpStatus.PAYLOAD_TOO_LARGE ) );
    }

    private void multipart( final String... partNames )
        throws Exception
    {
        final List<Part> parts = Arrays.stream( partNames ).map( name -> {
            final Part part = mock( Part.class );
            when( part.getName() ).thenReturn( name );
            return part;
        } ).toList();
        when( this.request.getContentType() ).thenReturn( "Multipart/Form-Data; boundary=x" );
        when( this.request.getParts() ).thenReturn( parts );
    }

    private void textBody( final String text )
        throws IOException
    {
        when( this.request.getContentType() ).thenReturn( "text/plain" );
        when( this.request.getContentLengthLong() ).thenReturn( -1L );
        when( this.request.getInputStream() ).thenReturn(
            mock( ServletInputStream.class, delegatesTo( new ByteArrayInputStream( text.getBytes( StandardCharsets.ISO_8859_1 ) ) ) ) );
    }

    private static Map<String, String[]> parameters( final Object... namesAndValues )
    {
        final Map<String, String[]> parameters = new LinkedHashMap<>();
        for ( int i = 0; i + 1 < namesAndValues.length; i += 2 )
        {
            parameters.put( (String) namesAndValues[i], (String[]) namesAndValues[i + 1] );
        }
        return parameters;
    }
}
