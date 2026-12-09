import type {
    Controller,
    CustomSelectorServiceHit,
    CustomSelectorServiceParams,
    CustomSelectorServiceResponseBody,
    Request,
    Response,
    WebSocketResponse,
} from '../core/index';

import {
    expectAssignable,
    expectNotAssignable,
    expectType,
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

// ────────────────────────────────────────────────────────────────────────────
// Scenario: CustomSelector service
// ────────────────────────────────────────────────────────────────────────────
const customSelectorService = {
    get: (req: Request<{params: CustomSelectorServiceParams}>): Response<{body: CustomSelectorServiceResponseBody}> => {
        expectType<string | undefined>(req.params.query);
        return {
            body: {
                total: 1,
                count: 1,
                hits: [{
                    id: '1',
                    displayName: 'First',
                    icon: {data: '<svg/>', type: 'image/svg+xml'},
                }],
            },
        };
    },
};
expectAssignable<Controller>(customSelectorService);

// Resolving selected options sends only ids
expectAssignable<CustomSelectorServiceParams>({
    ids: '1,2',
});

// Searching sends start and count, and query once the user has typed something
expectAssignable<CustomSelectorServiceParams>({
    start: '0',
    count: '10',
});

// Params from the input config can be added with an intersection
type CountrySelectorParams = CustomSelectorServiceParams & {
    region?: string;
};
const countrySelectorService = {
    get: (req: Request<{params: CountrySelectorParams}>): Response<{body: CustomSelectorServiceResponseBody}> => {
        expectType<string | undefined>(req.params.region);
        return {
            body: {total: 0, count: 0, hits: []},
        };
    },
};
expectAssignable<Controller<Request<{params: CountrySelectorParams}>>>(countrySelectorService);

expectAssignable<CustomSelectorServiceHit>({
    id: '2',
    displayName: 'Second',
    description: 'With an icon URL',
    iconUrl: 'https://example.com/icon.png',
});

expectNotAssignable<CustomSelectorServiceHit>({
    id: '3',
});

expectNotAssignable<CustomSelectorServiceResponseBody>({
    total: 1,
    count: 1,
    hits: [{id: '1'}],
});
