import type {
    Controller,
    LiteralUnion,
    Request,
    Response,
    ResponseBody,
    WebSocketResponse,
} from '../core/index';

import {
    expectAssignable,
	expectNotAssignable,
    expectType,
} from 'tsd';


// Scenario: Empty OK response
const emptyOkResponse = {};
expectAssignable<Response>(emptyOkResponse);


// Scenario: Response with just status
const notFoundResponse  = {
    status: 404,
};
expectAssignable<Response>(notFoundResponse);

// ────────────────────────────────────────────────────────────────────────────
// Scenario: Strictify Response down to a specific Response
// ────────────────────────────────────────────────────────────────────────────
type NotFoundResponse = Response<{
    status: 404
}>;

expectAssignable<NotFoundResponse>({
    status: 404 as const,
});

expectNotAssignable<NotFoundResponse>({
    status: 200,
});

// ────────────────────────────────────────────────────────────────────────────
// Scenario: JSON body
// ────────────────────────────────────────────────────────────────────────────
interface MyObject {
    key: string
};
const object = {
    key: 'value',
};

type JsonResponse<Body extends ResponseBody> = Response<{
    body: Body,
    contentType: LiteralUnion<'application/json'>
}>;

const jsonResponse = {
    body: object,
    // Changing contentType is allowed since it's a LiteralUnion
    contentType: 'application/json;charset=utf-8',
};

// printType(jsonResponse);

// Untyped body object allowed
expectAssignable<Response>(jsonResponse);

// Typed body object also allowed
expectAssignable<JsonResponse<MyObject>>(jsonResponse);


expectAssignable<Response>({
    body: undefined,
});

// expectAssignable<Response>({
//     body: null,
// });

expectAssignable<Response>({
    cookies: {}, // Empty cookies object
});

expectAssignable<Response>({
    headers: {}, // Empty headers object
});

// Scenario: Response with "everything"
const fullResponse = {
    applyFilters: true,
    body: 'Hello, world!',
    contentType: 'text/plain',
    cookies: {
        simpleCookie: 'string',
        complexCookie: {
            value: 'string',
            path: 'string',
            domain: 'string',
            comment: 'string',
            maxAge: 123,
            secure: true,
            httpOnly: true,
            sameSite: 'string',
        },
    },
    headers: {
        'Cache-Control': 'http1',
        'content-encoding': 'http2',
        Etag: 123,
        'X-My-Header': 'my-value',
    },
    postProcess: true,
    redirect: '/some/other/url',
    status: 200,
};
expectAssignable<Response>(fullResponse);

// Check illegal values
expectNotAssignable<Response>({
    applyFilters: 'notBoolean',
});

expectNotAssignable<Response>({
    contentType: true, // Not string!
});

expectNotAssignable<Response>({
    cookies: true, // Not Record<string,string|ComplexCookie>!
});

expectNotAssignable<Response>({
    cookies: {
        'string': 123, // Not string|ComplexCookie !
    },
});

expectNotAssignable<Response>({
    postProcess: 'notBoolean',
});

expectNotAssignable<Response>({
    redirect: true, // Not string!
});

expectNotAssignable<Response>({
    status: '200', // Not number!
});

// ────────────────────────────────────────────────────────────────────────────
// Scenario: Switch the connection to a WebSocket
// ────────────────────────────────────────────────────────────────────────────

// Minimal: just signal the upgrade
expectAssignable<Response>({
    webSocket: {},
});

expectAssignable<Response>({
    webSocket: {
        data: {
            user: 'alice',
        },
        subProtocols: ['chat', 'superchat'],
        checkOrigin: (origin) => origin === 'https://example.com',
        terminateOnSessionExit: false,
        sessionAccess: true,
        sessionAccessThrottleMs: 30000,
    },
});

// data values must be strings
expectNotAssignable<Response>({
    webSocket: {
        data: {
            count: 42, // Not string!
        },
    },
});

// checkOrigin receives null when the request has no Origin header
expectAssignable<WebSocketResponse>({
    checkOrigin: (origin) => {
        expectType<string | null>(origin);
        return origin === null || origin.endsWith('.example.com');
    },
});

// checkOrigin handlers typed with a string parameter stay assignable
const legacyCheckOrigin = (origin: string): boolean => origin === 'https://example.com';
expectAssignable<WebSocketResponse>({
    checkOrigin: legacyCheckOrigin,
});

expectNotAssignable<WebSocketResponse>({
    checkOrigin: (origin: string | null) => origin,
});

// ────────────────────────────────────────────────────────────────────────────
// Scenario: WebSocket with typed data
// ────────────────────────────────────────────────────────────────────────────
interface ChatData {
    room: string;
    nickname: string;
}

expectAssignable<WebSocketResponse>({
    data: {anything: 'value'},
});

expectAssignable<WebSocketResponse<ChatData>>({
    data: {room: 'lobby', nickname: 'alice'},
});

expectNotAssignable<WebSocketResponse<ChatData>>({
    data: {room: 'lobby'},
});

expectNotAssignable<WebSocketResponse>({
    data: {count: 1},
});

// @ts-expect-error data values must be strings
type InvalidWebSocketResponse = WebSocketResponse<{count: number}>;

// @ts-expect-error data properties must be required
type OptionalWebSocketData = WebSocketResponse<{room?: string}>;

type ChatResponse = Response<{webSocket: WebSocketResponse<ChatData>}>;

const webSocketController = {
    get: (_request: Request): ChatResponse => ({
        webSocket: {
            data: {room: 'lobby', nickname: 'alice'},
        },
    }),
};
expectAssignable<Controller<Request, ChatResponse>>(webSocketController);

// ────────────────────────────────────────────────────────────────────────────
// Scenario: Switch the connection to a Server-Sent Events stream
// ────────────────────────────────────────────────────────────────────────────

// Minimal: just signal the switch
expectAssignable<Response>({
    sse: {},
});

// attributes may hold arbitrary (not only string) values
expectAssignable<Response>({
    sse: {
        attributes: {
            user: 'alice',
            count: 42,
        },
        retry: 5000,
        timeout: 60000,
    },
});

expectNotAssignable<Response>({
    sse: {
        retry: 'soon', // Not number!
    },
});

expectNotAssignable<Response>({
    sse: {
        timeout: true, // Not number!
    },
});
