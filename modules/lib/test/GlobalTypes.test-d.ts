import type {
    Controller,
    Request,
    Response,
    WebSocketResponse,
} from '../core/index';

import {
    expectAssignable,
    expectNotAssignable,
} from 'tsd';

// ────────────────────────────────────────────────────────────────────────────
// Scenario: WebSocketResponse with typed data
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

expectNotAssignable<Response>({
    webSocket: {
        data: {count: 1},
    },
});

type ChatResponse = Response<{webSocket: WebSocketResponse<ChatData>}>;

const webSocketController = {
    get: (_request: Request): ChatResponse => ({
        webSocket: {
            data: {room: 'lobby', nickname: 'alice'},
        },
    }),
};
expectAssignable<Controller<Request, ChatResponse>>(webSocketController);
