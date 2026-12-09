export type ComponentDescriptor = `${string}:${string}`;

export interface NestedRecord {
    [name: PropertyKey]: NestedRecord | unknown
}

declare global {
    interface XpBeans {}

    // These must stay interfaces, so applications can add their own descriptors with declaration merging.
    // A type alias like Record<ComponentDescriptor, NestedRecord> can't be merged.
    /* eslint-disable @typescript-eslint/consistent-indexed-object-style -- see comment above */
    interface XpLayoutMap {
        [layoutDescriptor: ComponentDescriptor]: NestedRecord;
    }

    interface XpLibraries {}

    interface XpPageMap {
        [pageDescriptor: ComponentDescriptor]: NestedRecord;
    }

    interface XpPartMap {
        [partDescriptor: ComponentDescriptor]: NestedRecord;
    }

    interface XpMixin {
        [applicationKey: string]: Record<string, Record<string, unknown>>;
    }
    /* eslint-enable @typescript-eslint/consistent-indexed-object-style */
}

export type AppConfig = Readonly<Record<string, string | undefined>>;

export interface App {
    /**
     * The name of the application.
     *
     * @type string
     */
    readonly name: string;
    /**
     * Version of the application.
     *
     * @type string
     */
    readonly version: string;
    /**
     * Values from the application’s configuration file.
     * This can be set using $XP_HOME/config/<app.name>.cfg.
     * Every time the configuration is changed the app is restarted.
     *
     * @type Object
     */
    readonly config: AppConfig;
}

export interface DoubleUnderscore {
    /**
     * Creates a new JavaScript bean that wraps the given Java class and makes its methods available to be called from JavaScript.
     */
    newBean: NewBean;
    /**
     * Converts arrays or complex Java objects to JSON.
     * @param value Value to convert
     */
    toNativeObject: <T = unknown>(value: T) => T;
    /**
     * Converts JSON to a Java Map structure that can be used as parameters to a Java method on a bean created with newBean.
     * @param value Value to convert
     */
    toScriptValue: <T = unknown>(value: T) => T extends null | undefined ? null : ScriptValue;
    /**
     * Add a disposer that is called when the app is stopped.
     * @param callback Function to call
     */
    disposer: (callback: (...args: unknown[]) => unknown) => void;
    /**
     * Converts a JavaScript variable that is undefined to a Java <code>null</code> object.
     * If the JavaScript variable is defined, it is returned as is.
     * @param value Value to convert
     */
    nullOrValue: <T = unknown>(value: T) => T extends null | undefined ? null : T;
    /**
     * Doc registerMock.
     *
     * @param name Name of mock.
     * @param value Value to register.
     */
    registerMock: (name: string, value: object) => void
}

/**
 * Logger of the current application.
 *
 * The message may contain `%s` placeholders, filled by the arguments that follow it.
 * Objects and arrays are written as JSON.
 * An exception passed as the last argument is logged with its stack trace.
 */
export interface Log {
    /**
     * Log debug message.
     *
     * @param {Array} args... logging arguments.
     */
    debug: (...args: unknown[]) => void;

    /**
     * Log info message.
     *
     * @param {Array} args... logging arguments.
     */
    info: (...args: unknown[]) => void;

    /**
     * Log warning message.
     *
     * @param {Array} args... logging arguments.
     */
    warning: (...args: unknown[]) => void;

    /**
     * Log error message.
     *
     * @param {Array} args... logging arguments.
     */
    error: (...args: unknown[]) => void;
}

export type NewBean = <T = unknown, Bean extends keyof XpBeans | string = string>(bean: Bean) =>
    Bean extends keyof XpBeans ? XpBeans[Bean] : T;

export type Resolve = (path: string) => ResourceKey;

export interface ScriptValue {
    isArray(): boolean;

    isObject(): boolean;

    isValue(): boolean;

    isFunction(): boolean;

    getValue(): unknown;

    getKeys(): string[];

    hasMember(key: string): boolean;

    getMember(key: string): ScriptValue;

    getArray(): ScriptValue[];

    getMap(): Record<string, unknown>;

    getList(): object[];
}

export type XpRequire = <Key extends keyof XpLibraries | string = string>(path: Key) =>
    Key extends keyof XpLibraries ? XpLibraries[Key] : unknown;

export type LiteralUnion<T extends U, U = string> = T | (U & Record<never, never>);

export type Merge<
    A,
    B = Record<string, never>
> = B extends Record<string, never>
    ? A
    : Pick<A, Exclude<keyof A, keyof B>> & B;

export interface ComplexCookie {
    /**
     * The value of the cookie (optional).
     *
     * @type string
     */
    value: string;
    /**
     * A comment (rfc2109) to document the cookie (optional).
     *
     * @type string
     */
    comment?: string;
    /**
     * The expiration date and time for the cookie (optional).
     *
     * @type string
     */
    expires?: Date;
    /**
     * The domain name for which the cookie is set.
     *
     * @type string
     */
    domain?: string;
    /**
     *  Indicates whether the cookie should not be accessible via JavaScript (optional).
     *
     * @type string
     */
    httpOnly?: boolean;
    /**
     * The maximum age of the cookie in seconds (optional).
     *
     * @type string
     */
    maxAge?: number;
    /**
     * The path on the server where the cookie should be available.
     *
     * @type string
     */
    path?: string;
    /**
     *  Specifies the SameSite attribute (draft RFC) for the cookie (optional).
     *
     * @type string
     */
    sameSite?: LiteralUnion<'lax' | 'strict' | 'none'>;
    /**
     * Indicates whether the cookie should only be sent over HTTPS (optional).
     *
     * @type string
     */
    secure?: boolean;
}

export type RequestBranch = 'draft' | 'master';
export type RequestGetHeaderFunction = (headerName: string) => string | null;
export type RequestMethod = 'GET' | 'POST' | ' HEAD' | 'OPTIONS' | ' PUT' | 'DELETE' | 'PATCH' | 'TRACE' | 'CONNECT';
export type RequestMode = 'edit' | 'inline' | 'live' | 'preview' | 'admin';
export type RequestParams = Record<string, string | string[] | undefined>;
export type RequestScheme = 'http' | 'https';

export type RequestCookies = Record<string, string | undefined>;
export type ResponseCookies = Record<string, string | ComplexCookie | undefined>;

export type RequestHeaders = Record<string, string | undefined>;
export type ResponseHeaders = Record<string, string | number | (string | number)[] | undefined>;

export interface DefaultRequestCookies
    extends RequestCookies {
    JSESSIONID?: string;
}

export type SecFetchDest =
    'audio'
    | 'audioworklet'
    | 'document'
    | 'embed'
    | 'empty'
    | 'fencedframe'
    | 'font'
    | 'frame'
    | 'iframe'
    | 'image'
    | 'manifest'
    | 'object'
    | 'paintworklet'
    | 'report'
    | 'script'
    | 'serviceworker'
    | 'sharedworker'
    | 'style'
    | 'track'
    | 'video'
    | 'webidentity'
    | 'worker'
    | 'xslt';
export type SecFetchMode = 'cors' | 'navigate' | 'no-cors' | 'same-origin' | 'websocket';
export type SecFetchSite = 'cross-site' | 'same-origin' | 'same-site' | 'none';

export interface DefaultRequestHeaders
    extends RequestHeaders {
    Accept?: string;
    'Accept-Charset'?: string;
    'Accept-Encoding'?: string;
    'Accept-Language'?: string;
    Authorization?: string;
    'Cache-Control'?: string;
    Connection?: string;
    'Content-Length'?: string;
    'Content-Type'?: string;
    Cookie?: string;
    Host?: string;
    'If-None-Match'?: string;
    Priority?: string;
    Referer?: string;
    'Sec-Fetch-Dest'?: LiteralUnion<SecFetchDest>;
    'Sec-Fetch-Mode'?: LiteralUnion<SecFetchMode>;
    'Sec-Fetch-Site'?: LiteralUnion<SecFetchSite>
    'Sec-Fetch-User'?: '?1';
    'Upgrade-Insecure-Requests'?: '1';
    'User-Agent'?: string;
    'X-Forwarded-For'?: string;
    'X-Forwarded-Host'?: string;
    'X-Forwarded-Proto'?: LiteralUnion<RequestScheme>;
    'X-Forwarded-Server'?: string;
}

/**
 * The access token the request was authenticated with.
 */
export interface RequestAccessToken {
    /** Who issued the token: XP's issuer name, or the upstream issuer of a promoted token. */
    issuer: string;
    /** The client that obtained the token, as it named itself, or null. */
    clientId: string | null;
    /** The grant the token was issued under, or null. */
    grantId: string | null;
    /** The scopes the request was granted, sorted. */
    scope: string[];
    /** The audiences the token names, sorted. */
    audience: string[];
}

export interface OAuthConsentUser {
    key: string;
    login: string;
    displayName: string;
    email?: string;
}

export interface OAuthConsentScope {
    id: string;
    /** The scope's title, as XP or its application defines it; the id when it has none. */
    title: string;
    /** What approving the scope allows, in the user's words, when the definition says. */
    description?: string;
    /** Whether the user may not drop it. */
    required: boolean;
}

interface OAuthConsentBase {
    idProvider: string;
    user: OAuthConsentUser;
}

export interface OAuthConsentEnter extends OAuthConsentBase {
    action: 'enter';
    /** Why the previous code was refused, when one was. */
    error?: string;
}

/**
 * A client as the consent page may present it: the name and links it registered with the ID
 * provider, or, unregistered, its id alone.
 */
export interface OAuthConsentClient {
    id: string;
    /** The registered name, or the id when the client is not registered. */
    displayName: string;
    uri?: string;
    logoUri?: string;
    policyUri?: string;
    tosUri?: string;
    /** Whether the ID provider has a record of the client. */
    registered: boolean;
}

export interface OAuthConsentConfirm extends OAuthConsentBase {
    action: 'confirm';
    /** Which flow asks: device login, or the authorization code flow sending the browser back to the client. */
    flow: 'device' | 'code';
    /** The device flow's user code; the form posts it back as user_code. */
    userCode?: string;
    /** The code flow's request id; the form posts it back as request. */
    requestId?: string;
    /** How the client named itself; not a verified name. */
    clientId: string;
    /** The client's record, or its id alone when it has none. */
    client: OAuthConsentClient;
    scope: OAuthConsentScope[];
    /** Whether the client asked for no scope, so an approved token carries the user's full memberships. */
    unrestricted: boolean;
    audience: string[];
    /** The form must post it back as _csrf. */
    csrf: string;
}

export interface OAuthConsentDone extends OAuthConsentBase {
    action: 'done';
    flow: 'device';
    approved: boolean;
}

export interface OAuthConsentWrongAccount extends OAuthConsentBase {
    action: 'wrongAccount';
}

/**
 * The data a consent page renders, handed to an id provider's oauthConsent function as
 * request.oauthConsent, for device login and for the authorization code flow alike.
 */
export type OAuthConsent = OAuthConsentEnter | OAuthConsentConfirm | OAuthConsentDone | OAuthConsentWrongAccount;

/**
 * An ID provider's settings on the virtual host serving the request (`mapping.<name>.idProvider.<idp>.*`
 * and the mapping's audience): what the host serves for it.
 */
export interface IdProviderSettings {
    /** The flows the host serves for the ID provider, sorted. Empty means no restriction. */
    flows: string[];
    /** The audiences the host serves, sorted: its own identifier, the URL of the request's mapping, and its configured list. */
    audience: string[];
}

export interface RequestConstructorParams {
    body?: string;
    branch?: LiteralUnion<RequestBranch>;
    /**
     * Path of the content being rendered. Set by the site service.
     *
     * Assigning it in a site mapping filter, on the request passed to `next`, re-routes rendering to
     * that content: the requested URL is unchanged, but content, site and context path are re-resolved.
     */
    contentPath?: string;
    contentType?: string;
    contextPath?: string;
    cookies: RequestCookies;
    headers: RequestHeaders;
    host: string;
    method: LiteralUnion<RequestMethod>;
    mode: LiteralUnion<RequestMode>;
    params: RequestParams;
    path: string;
    port: number;
    rawPath: string;
    remoteAddress: string;
    repositoryId?: string;
    scheme: LiteralUnion<RequestScheme>;
    url: string;
    validTicket?: boolean;
    webSocket: boolean;
    locales: string[];
    /** Present on a request authenticated with an access token. */
    accessToken?: RequestAccessToken;
    /**
     * The virtual host's settings for the request's ID provider, on the ID provider's own function
     * calls when the host maps that provider.
     */
    idProviderSettings?: IdProviderSettings;
    /** Present when an id provider's oauthConsent function is called. */
    oauthConsent?: OAuthConsent;
}

export interface RequestInterface
    extends RequestConstructorParams {
    getHeader: RequestGetHeaderFunction;
}

export interface DefaultRequest
    extends RequestInterface {
    cookies: DefaultRequestCookies;
    headers: DefaultRequestHeaders;
}

export type Request<
    T extends Partial<RequestInterface> = Record<string, never>
> = Merge<DefaultRequest, T>;

export type SerializableRequest<T extends RequestInterface = DefaultRequest> = Omit<
    Partial<T>,
    'body' | 'contextPath' | 'rawPath' | 'repositoryId' | 'webSocket'
> & {
    body?: unknown[] | Record<string, unknown> | boolean | number | string | null;
};

export interface DefaultResponseHeaders
    extends ResponseHeaders {
    'Cache-Control'?: string;
    'Content-Encoding'?: string;
    'Content-Type'?: string;
    'Content-Security-Policy'?: string;
    'Date'?: string;
    Etag?: string | number;
    Location?: string;
}

// NOTE Even though PortalResponseSerializer allows non-array values,
// when it comes back from Java the PortalResponseMapper will always return an array.
// So perhaps it's better to enforce that, so it's consistent both ways.
// It also causes problems in ResponseProcessors, since they work with both from and to Java.
export interface PageContributions {
    headBegin?: string[];
    headEnd?: string[];
    bodyBegin?: string[];
    bodyEnd?: string[];
}

export type ResponseBody = unknown[] | object | boolean | number | string | null | ByteSource;

export interface MappedResponse {
    applyFilters: boolean;
    body?: ResponseBody;
    contentType: string;
    cookies: ResponseCookies;
    headers: ResponseHeaders;
    pageContributions: PageContributions;
    postProcess: boolean;
    status: number;
}

export interface ResponseInterface
    extends Partial<MappedResponse> {
    redirect?: string;
    webSocket?: WebSocketResponse<object>;
    sse?: SseResponse;
}

export interface DefaultResponse
    extends ResponseInterface {
    contentType?: LiteralUnion<'text/html' | 'application/json'>;
    headers?: DefaultResponseHeaders;
    webSocket?: WebSocketResponse;
}

export type Response<
    T extends Partial<ResponseInterface> = Record<string, never>
> = Merge<DefaultResponse, T>;

export type RequestHandler<
    RequestFromJava extends RequestInterface = DefaultRequest,
    ResponseToJava extends ResponseInterface = DefaultResponse
> = (request: RequestFromJava) => ResponseToJava;

type AutoLoginRequestHandler<
    RequestFromJava extends RequestInterface = DefaultRequest
> = (request: RequestFromJava) => void;

export type HttpFilterNext<
    RequestToJava extends SerializableRequest = SerializableRequest<DefaultRequest>,
    ResponseToJava extends ResponseInterface = DefaultResponse
> = (request: RequestToJava) => ResponseToJava;

/**
 * @template Data Shape of `data`. Every property must be a required string. Declare it as an `interface` or a `type`.
 */
export interface WebSocketResponse<Data extends Record<keyof Data, string> = Record<string, string>> {
    /**
     * Data attached to the WebSocket session. It is available as `event.data` in `webSocketEvent`.
     * To type it there, declare the event parameter of the handler as `WebSocketEvent<Data>` with the same `Data`.
     */
    data?: Data;

    /**
     * Subprotocols the server supports. During the handshake, the first subprotocol in the client's
     * `Sec-WebSocket-Protocol` header that is also listed here is selected. A single string is the same as a
     * one-item array. By default no subprotocol is negotiated.
     */
    subProtocols?: string | string[];

    /**
     * Decides whether to accept the WebSocket upgrade, based on the `Origin` header. Return `true` to accept;
     * any other return value, or a thrown error, rejects the upgrade. It replaces the default same-origin check.
     *
     * The function is called during the handshake, after the controller has returned, and receives only the
     * `Origin` header value (`null` when the header is absent, as with non-browser clients). Capture any other
     * request data it needs in a closure.
     *
     * When omitted, XP accepts the upgrade if the origin matches the request's scheme, host and port, or if
     * there is no `Origin` header. Opaque origins (`"null"`) are rejected. If `websocket.defaultOriginCheck`
     * is set to `false` in `com.enonic.xp.web.jetty.cfg`, any origin is accepted instead.
     */
    checkOrigin?: (origin: string) => boolean;

    /**
     * When `true` (default), the WebSocket is closed with code 1008 when its HTTP session ends — either
     * through logout (invalidation) or idle-timeout expiry. Set to `false` to let the socket outlive the
     * session.
     */
    terminateOnSessionExit?: boolean;

    /**
     * When `true`, inbound WebSocket messages refresh (access) the HTTP session, keeping it alive.
     * Server-to-client messages never count. Defaults to `false`.
     */
    sessionAccess?: boolean;

    /**
     * Minimum interval, in milliseconds, between session refreshes when `sessionAccess` is enabled.
     * Defaults to 60000.
     */
    sessionAccessThrottleMs?: number;
}

export interface WebSocketSession {
    id: string;
    params: Record<string, string | string[]>;
    path: string;
    user: Omit<User, 'type'>;
}

export type WebSocketEventType = 'open' | 'message' | 'error' | 'close';

export interface WebSocketEvent<T> {
    data: T;
    closeReason?: number;
    error?: string;
    message?: string;
    session: WebSocketSession;
    type: WebSocketEventType;
}

type WebSocketEventHandler<T = Record<string, unknown>> = (event: WebSocketEvent<T>) => void;

export interface SseResponse<T = Record<string, unknown>> {
    /**
     * Per-connection state, exposed (unchanged) on every {@link SseEvent} fired for this connection. Lets an
     * `sseEvent` handler share setup-time state between the `open` event and the later `close` / `timeout` /
     * `error` events. Defaults to an empty object.
     */
    attributes?: T;

    /**
     * Client reconnection hint in milliseconds, sent to the browser as the initial `retry:` field. A negative
     * value (the default) is not sent, leaving the client to use its own default.
     */
    retry?: number;

    /**
     * Async context timeout in milliseconds. A value of zero or less (the default) means no timeout.
     */
    timeout?: number;
}

export type SseEventType = 'open' | 'close' | 'timeout' | 'error';

export interface SseEvent<T = Record<string, unknown>> {
    type: SseEventType;
    clientId: string;
    lastEventId?: string;
    attributes?: T;
    error?: string;
}

type SseEventHandler<T = Record<string, unknown>> = (event: SseEvent<T>) => void;

export interface Controller<
    Request extends RequestInterface = DefaultRequest,
    Response extends ResponseInterface = DefaultResponse,
> {
    all?: RequestHandler<Request, Response>;
    connect?: RequestHandler<Request, Response>;
    delete?: RequestHandler<Request, Response>;
    get?: RequestHandler<Request, Response>;
    head?: RequestHandler<Request, Response>;
    options?: RequestHandler<Request, Response>;
    patch?: RequestHandler<Request, Response>;
    post?: RequestHandler<Request, Response>;
    put?: RequestHandler<Request, Response>;
    trace?: RequestHandler<Request, Response>;
    webSocketEvent?: WebSocketEventHandler;
    sseEvent?: SseEventHandler;
}

/**
 * Parameters of a macro, keyed by attribute name. Only the attributes written in the macro are present.
 * An attribute written once is a string; an attribute repeated in the macro is an array of its values.
 */
export type MacroParams = Record<string, string | string[] | undefined>;

/**
 * Context passed to the `macro` function of a macro controller.
 *
 * @template Params Shape of the macro parameters. Declare attributes the macro may omit as optional,
 * and attributes that may be repeated as `string | string[]`.
 */
export interface MacroContext<
    Params extends Partial<Record<keyof Params, string | string[]>> = MacroParams,
> {
    name: string;
    body: string;
    params: Params;
    document: string;
    request: Request;
}

/**
 * A macro controller. Its `macro` function renders a macro and returns the response that replaces it.
 *
 * @template Params Shape of the macro parameters, as in {@link MacroContext}.
 */
export interface MacroController<
    Params extends Partial<Record<keyof Params, string | string[]>> = MacroParams,
> {
    macro: (context: MacroContext<Params>) => Response;
}

/**
 * Parameters that Content Studio sends to the service of a CustomSelector input. Which ones are set depends
 * on the call: resolving already selected options sends only `ids`, while searching and paging sends
 * `start`, `count` and `query` (when the user has typed something). Any `params` from the input config are
 * sent as well, and can be added with an intersection.
 *
 * @example Request<{ params: CustomSelectorServiceParams }>
 */
// Must be a type alias, not an interface, so it is assignable to RequestParams (which has an index signature).
// eslint-disable-next-line @typescript-eslint/consistent-type-definitions
export type CustomSelectorServiceParams = {
    /**
     * Maximum number of hits to return.
     */
    count?: string;
    /**
     * Offset of the first hit to return, used for paging.
     */
    start?: string;
    /**
     * Comma-separated ids of options that are already selected, and must be resolved.
     */
    ids?: string;
    /**
     * Search text the user has typed.
     */
    query?: string;
};

/**
 * One option returned by the service of a CustomSelector input.
 */
export interface CustomSelectorServiceHit {
    id: string;
    displayName: string;
    description?: string;
    iconUrl?: string;
    icon?: {
        data: string;
        type: string;
    };
}

/**
 * Response body that the service of a CustomSelector input must return.
 *
 * @example Response<{ body: CustomSelectorServiceResponseBody }>
 */
export interface CustomSelectorServiceResponseBody {
    total: number;
    count: number;
    hits: CustomSelectorServiceHit[];
}

export interface ErrorRequest<T extends RequestInterface = DefaultRequest> {
    exception?: unknown;
    message: string;
    request: T;
    status: number;
}

export type ErrorRequestHandler<
    Err extends ErrorRequest = ErrorRequest,
    ResponseToJava extends ResponseInterface = DefaultResponse
> = (err: Err) => ResponseToJava;

export interface ErrorController {
    handle400?: ErrorRequestHandler;
    handle401?: ErrorRequestHandler;
    handle402?: ErrorRequestHandler;
    handle403?: ErrorRequestHandler;
    handle404?: ErrorRequestHandler;
    handle405?: ErrorRequestHandler;
    handle406?: ErrorRequestHandler;
    handle407?: ErrorRequestHandler;
    handle408?: ErrorRequestHandler;
    handle409?: ErrorRequestHandler;
    handle410?: ErrorRequestHandler;
    handle411?: ErrorRequestHandler;
    handle412?: ErrorRequestHandler;
    handle413?: ErrorRequestHandler;
    handle414?: ErrorRequestHandler;
    handle415?: ErrorRequestHandler;
    handle416?: ErrorRequestHandler;
    handle417?: ErrorRequestHandler;
    handle418?: ErrorRequestHandler;
    handle421?: ErrorRequestHandler;
    handle422?: ErrorRequestHandler;
    handle423?: ErrorRequestHandler;
    handle424?: ErrorRequestHandler;
    handle425?: ErrorRequestHandler;
    handle426?: ErrorRequestHandler;
    handle428?: ErrorRequestHandler;
    handle429?: ErrorRequestHandler;
    handle431?: ErrorRequestHandler;
    handle451?: ErrorRequestHandler;
    handle500?: ErrorRequestHandler;
    handle501?: ErrorRequestHandler;
    handle502?: ErrorRequestHandler;
    handle503?: ErrorRequestHandler;
    handle504?: ErrorRequestHandler;
    handle505?: ErrorRequestHandler;
    handle506?: ErrorRequestHandler;
    handle507?: ErrorRequestHandler;
    handle508?: ErrorRequestHandler;
    handle510?: ErrorRequestHandler;
    handle511?: ErrorRequestHandler;
    handleError?: ErrorRequestHandler;
}

export interface IdProviderController
    extends Controller {
    autoLogin?: AutoLoginRequestHandler;
    handle401?: RequestHandler;
    login?: RequestHandler;
    logout?: RequestHandler;
}

export interface HttpFilterController<
    RequestFromJava extends RequestInterface = DefaultRequest,
    ResponseFromNext extends ResponseInterface = Response,
    ResponseToJava extends ResponseInterface = ResponseFromNext
> {
    filter: (
        request: RequestFromJava,
        next: HttpFilterNext<
            SerializableRequest<RequestFromJava>,
            ResponseFromNext
        >
    ) => ResponseToJava;
}

export interface ResponseProcessorController<
    RequestFromJava extends RequestInterface = DefaultRequest,
    ResponseFromJava extends MappedResponse = MappedResponse,
    ResponseToJava extends ResponseInterface = Partial<ResponseFromJava>
> {
    responseProcessor: (request: RequestFromJava, response: ResponseFromJava) => ResponseToJava;
}

export type UserKey = `user:${string}:${string}`;
export type GroupKey = `group:${string}:${string}`;
export type RoleKey = `role:${string}`;

export type PrincipalKey = UserKey | GroupKey | RoleKey;

export type PrincipalType = 'user' | 'group' | 'role';

export interface User {
    type: 'user';
    key: UserKey;
    displayName: string;
    modifiedTime?: string;
    disabled?: boolean;
    email?: string;
    login: string;
    idProvider: string;
    hasPassword: boolean;
}

export interface Group {
    type: 'group';
    key: GroupKey;
    displayName: string;
    modifiedTime: string;
    description?: string;
}

export interface Role {
    type: 'role';
    key: RoleKey;
    displayName: string;
    modifiedTime: string;
    description?: string;
}

export type Principal = User | Group | Role;

export interface Attachment {
    name: string;
    label?: string;
    size: number;
    mimeType: string;
    sha512?: string | null;
}

export interface DataValidationError
    extends ValidationError {
    propertyPath: string;
}

export interface AttachmentValidationError
    extends ValidationError {
    attachment: string;
}

export interface ValidationErrorCode {
    applicationKey: string;
    code: string;
}

export interface ValidationError {
    message: string | null;
    i18n: string | null;
    errorCode: ValidationErrorCode;
    /* eslint-disable @typescript-eslint/no-explicit-any*/
    args?: any[];
}

export interface PublishInfo {
    from?: string;
    to?: string;
    first?: string;
    /**
     * Marker used to detect whether there is anything to publish from draft.
     * If this field exists, draft matches the published version.
     * If it is missing, draft differs from the published version.
     *
     * The value itself is only a hint and should not be interpreted.
     */
    time?: string;
}

export interface FragmentComponent {
    type: 'fragment'
    fragment: string;
    path: string;
}

export interface LayoutComponent<
    Descriptor extends LayoutDescriptor = LayoutDescriptor,
    Config extends NestedRecord = Descriptor extends LayoutDescriptor
                                  ? XpLayoutMap[Descriptor]
                                  : NestedRecord,
    Regions extends Record<string, Region<(FragmentComponent | PartComponent | TextComponent)[]>> =
        Record<string, Region<(FragmentComponent | Part | TextComponent)[]>>
> {
    type: 'layout'
    descriptor: Descriptor
    config: Config
    path?: string // Missing in fragmentPreview https://github.com/enonic/xp/issues/10116
    regions: Regions;
}

type LayoutDescriptor = keyof XpLayoutMap;
/* eslint-disable @typescript-eslint/no-explicit-any*/
type Layout = LayoutDescriptor extends any // this lets us iterate over every member of the union
              ? LayoutComponent<LayoutDescriptor, XpLayoutMap[LayoutDescriptor]>
              : never;

export interface PartComponent<
    Descriptor extends PartDescriptor = PartDescriptor,
    Config extends NestedRecord =
        Descriptor extends PartDescriptor
        ? XpPartMap[Descriptor]
        : NestedRecord
> {
    type: 'part'
    descriptor: Descriptor
    config: Config
    path?: string // Missing in fragmentPreview https://github.com/enonic/xp/issues/10116
}

type PartDescriptor = keyof XpPartMap;
/* eslint-disable @typescript-eslint/no-explicit-any*/
type Part = PartDescriptor extends any // this lets us iterate over every member of the union
            ? PartComponent<PartDescriptor, XpPartMap[PartDescriptor]>
            : never;

// NOTE: This reflect lib-portal.getContent where page templates are resolved.
// WARNING: This does NOT reflect lib-content.getContent where page templates are NOT resolved!
export interface PageComponent<
    Descriptor extends PageDescriptor = PageDescriptor,
    Config extends NestedRecord =
        Descriptor extends PageDescriptor
        ? XpPageMap[Descriptor]
        : NestedRecord,
    Regions extends Record<string, Region<(FragmentComponent | LayoutComponent | PartComponent | TextComponent)[]>> =
        Record<string, Region<(FragmentComponent | Layout | Part | TextComponent)[]>>
> {
    config: Config
    descriptor: Descriptor
    path: '/'
    regions: Regions;
    template?: string;
    type: 'page'
}

type PageDescriptor = keyof XpPageMap;
/* eslint-disable @typescript-eslint/no-explicit-any*/
type Page = PageDescriptor extends any // this lets us iterate over every member of the union
            ? PageComponent<PageDescriptor, XpPageMap[PageDescriptor]>
            : never;

export interface TextComponent {
    type: 'text'
    path: string
    text: string
}

export type Component<
    Descriptor extends ComponentDescriptor = ComponentDescriptor,
    Config extends NestedRecord = NestedRecord,
    Regions extends (
        Descriptor extends LayoutDescriptor
        ? Record<string, Region<(FragmentComponent | PartComponent | TextComponent)[]>>
        : Record<string, Region>
        ) = Descriptor extends LayoutDescriptor
            ? Record<string, Region<(FragmentComponent | PartComponent | TextComponent)[]>>
            : Record<string, Region>,
> =
    | FragmentComponent
    | LayoutComponent<Descriptor, Config, Regions>
    | PageComponent<Descriptor, Config, Regions>
    | PartComponent<Descriptor, Config>
    | TextComponent;

export interface PageRegion<
    Components extends (FragmentComponent | LayoutComponent | PartComponent | TextComponent)[] =
        (FragmentComponent | Layout | Part | TextComponent)[]
> {
    name: string;
    components: Components;
}

export interface LayoutRegion<
    Components extends (FragmentComponent | PartComponent | TextComponent)[] =
        (FragmentComponent | Part | TextComponent)[]
> {
    name: string;
    components: Components;
}

export type Region<
    Components extends (FragmentComponent | LayoutComponent | PartComponent | TextComponent)[] =
        (FragmentComponent | Layout | Part | TextComponent)[]
// @ts-expect-error TODO LayoutRegion can't eat LayoutComponent nor Layout!!!
> = PageRegion<Components> | LayoutRegion<Components>;

export interface Content<
    Data = Record<string, unknown>,
    Type extends string = string,
    _Component extends ContentComponentConstraint<Type> = ContentComponent<Type>
> {
    _id: string;
    _name: string;
    _path: string;
    _score?: number;
    creator: UserKey;
    modifier?: UserKey;
    createdTime: string;
    modifiedTime?: string;
    owner: string;
    data: Type extends 'portal:fragment' ? Record<string, never> : Data;
    type: Type;
    displayName: string;
    hasChildren: boolean;
    language?: string;
    valid: boolean;
    validationErrors?: ValidationError[];
    originProject?: string;
    childOrder?: string;
    _sort?: object[];
    page?: Type extends 'portal:fragment' ? never : _Component;
    x: XpMixin;
    attachments: Record<string, Attachment>;
    publish?: PublishInfo;
    workflow?: Workflow;
    inherit?: ContentInheritValue[];
    variantOf?: string;
    fragment?: Type extends 'portal:fragment' ? _Component : never;
}

export type WorkflowState = 'IN_PROGRESS' | 'PENDING_APPROVAL' | 'REJECTED' | 'READY';

export interface Workflow {
    state: WorkflowState;
}

export type ContentInheritValue = 'CONTENT' | 'PARENT' | 'NAME' | 'SORT';

export type ContentComponentConstraint<Type extends string> =
    Type extends 'portal:fragment'
    ? LayoutComponent | PartComponent
    : PageComponent;

export type ContentComponent<Type extends string> =
    Type extends 'portal:fragment'
    ? Layout | Part
    : Page;

// Compliant with npm module ts-brand
type Brand<
    Base,
    Branding
> = Base & {
    '__type__': Branding
};

export type ByteSource = Brand<object, 'ByteSource'>;

//
// RESOURCES
//
export interface Resource {
    getSize(): number;

    /**
     * @deprecated Not a dependable measure of when a resource last changed. A resource served from an
     * application bundle reports the time recorded in its jar entry, and build tools normalize that value
     * to a constant so that builds are reproducible — Gradle does so by default as of version 9. Two
     * different builds of an application therefore report identical timestamps, making the value a
     * property of the build rather than of the file. Only resources backed by a repository node carry a
     * genuine modification time; for file-backed resources the value is meaningful in development mode
     * alone.
     */
    getTimestamp(): number;

    getStream(): ByteSource;

    exists(): boolean;
}

export interface ResourceKey {
    getApplicationKey(): string;

    getPath(): string;

    getUri(): string;

    isRoot(): boolean;

    getName(): string;

    getExtension(): string;
}

//
// DSL QUERIES
//
export type DslQueryType = 'dateTime' | 'time';

export type DslOperator = 'OR' | 'AND';

export interface TermDslExpression {
    field: string;
    value: unknown;
    type?: DslQueryType;
    boost?: number;
}

export interface InDslExpression {
    field: string;
    values: unknown[];
    type?: DslQueryType;
    boost?: number;
}

export interface LikeDslExpression {
    field: string;
    value: string;
    type?: DslQueryType;
    boost?: number;
}

export interface RangeDslExpression {
    field: string;
    type?: DslQueryType;
    lt?: unknown;
    lte?: unknown;
    gt?: unknown;
    gte?: unknown;
    boost?: number;
}

export interface PathMatchDslExpression {
    field: string;
    path: string;
    minimumMatch?: number;
    boost?: number;
}

export interface MatchAllDslExpression {
    boost?: number;
}

export interface FulltextDslExpression {
    fields: string[];
    query: string;
    operator?: DslOperator;
    boost?: number;
}

export interface NgramDslExpression {
    fields: string[];
    query: string;
    operator?: DslOperator;
    boost?: number;
}

export interface StemmedDslExpression {
    fields: string[];
    query: string;
    language: string;
    operator?: DslOperator;
    boost?: number;
}

export interface ExistsDslExpression {
    field: string;
    boost?: number;
}

export interface BooleanDslExpression {
    should?: QueryDsl | QueryDsl[];
    must?: QueryDsl | QueryDsl[];
    mustNot?: QueryDsl | QueryDsl[];
    filter?: QueryDsl | QueryDsl[];
    boost?: number;
}

export type QueryDsl = {
    boolean: BooleanDslExpression;
} | {
    ngram: NgramDslExpression;
} | {
    stemmed: StemmedDslExpression;
} | {
    fulltext: FulltextDslExpression;
} | {
    matchAll: MatchAllDslExpression;
} | {
    pathMatch: PathMatchDslExpression;
} | {
    range: RangeDslExpression;
} | {
    like: LikeDslExpression;
} | {
    in: InDslExpression;
} | {
    term: TermDslExpression;
} | {
    exists: ExistsDslExpression;
};

export type SortDirection = 'ASC' | 'DESC';

export type DistanceUnit =
    | 'm'
    | 'meters'
    | 'in'
    | 'inch'
    | 'yd'
    | 'yards'
    | 'ft'
    | 'feet'
    | 'km'
    | 'kilometers'
    | 'NM'
    | 'nmi'
    | 'nauticalmiles'
    | 'mm'
    | 'millimeters'
    | 'cm'
    | 'centimeters'
    | 'mi'
    | 'miles';

export interface FieldSortDsl {
    field: string;
    direction?: SortDirection;
    language?: string;
}

export interface GeoDistanceSortDsl
    extends FieldSortDsl {

    unit?: DistanceUnit;
    location?: {
        lat: number;
        lon: number;
    }
}

export type SortDsl = FieldSortDsl | GeoDistanceSortDsl;

//
// START AGGREGATIONS, FILTERS
//
export type Bucket<SubAggregations extends Aggregations = Record<never, never>> = AggregationsToAggregationResults<SubAggregations> & {
    key: string;
    docCount: number;
};

export type NumericBucket<SubAggregations extends Aggregations = Record<never, never>> = Bucket<SubAggregations> & {
    from?: number;
    to?: number;
};

export type DateBucket<SubAggregations extends Aggregations = Record<never, never>> = Bucket<SubAggregations> & {
    from?: string;
    to?: string;
};

export interface BucketsAggregationResult<SubAggregations extends Aggregations = Record<never, never>> {
    buckets: (DateBucket<SubAggregations> | NumericBucket<SubAggregations>)[];
}

export interface StatsAggregationResult {
    count: number;
    min: number;
    max: number;
    avg: number;
    sum: number;
}

export interface SingleValueMetricAggregationResult {
    value: number;
}

export type AggregationsResult<SubAggregations extends Aggregations = Record<never, never>> =
    | BucketsAggregationResult<SubAggregations>
    | StatsAggregationResult
    | SingleValueMetricAggregationResult;

export type AggregationsToAggregationResults<AggregationInput extends Aggregations = never> = {
    [Key in keyof AggregationInput]: AggregationToAggregationResult<AggregationInput[Key]>;
};

type AggregationOrNone<T> = T extends Aggregation ? T : Record<never, never>;

export type AggregationToAggregationResult<Type extends Aggregation> = Type extends GeoDistanceAggregation
                                                                       ? BucketsAggregationResult
                                                                       : Type extends Exclude<BucketsAggregationsUnion, GeoDistanceAggregation>
                                                                         ? BucketsAggregationResult<AggregationOrNone<Type['aggregations']>>
                                                                         : Type extends SingleValueMetricAggregationsUnion
                                                                           ? SingleValueMetricAggregationResult
                                                                           : Type extends StatsAggregation
                                                                             ? StatsAggregationResult
                                                                             : never;

export type BucketsAggregationsUnion =
    | TermsAggregation
    | GeoDistanceAggregation
    | NumericRangeAggregation
    | DateRangeAggregation
    | HistogramAggregation
    | DateHistogramAggregation;

export type SingleValueMetricAggregationsUnion =
    | MinAggregation
    | MaxAggregation
    | ValueCountAggregation;

export type Aggregation =
    | TermsAggregation
    | HistogramAggregation
    | DateHistogramAggregation
    | NumericRangeAggregation
    | DateRangeAggregation
    | StatsAggregation
    | GeoDistanceAggregation
    | MinAggregation
    | MaxAggregation
    | ValueCountAggregation;

export type Aggregations = Record<string, Aggregation>;

export interface TermsAggregation {
    terms: {
        field: string;
        order?: string;
        size?: number;
        minDocCount?: number;
    };
    aggregations?: Aggregations;
}

export interface HistogramAggregation {
    histogram: {
        field: string;
        order?: string;
        interval?: number;
        extendedBoundMin?: number;
        extendedBoundMax?: number;
        minDocCount?: number;
    };
    aggregations?: Aggregations;
}

export interface DateHistogramAggregation {
    dateHistogram: {
        field: string;
        interval?: string;
        minDocCount?: number;
        format: string;
    };
    aggregations?: Aggregations;
}

export interface NumericRange {
    from?: number;
    to?: number;
    key?: string;
}

export interface NumericRangeAggregation {
    range: {
        field: string;
        ranges?: NumericRange[];
    };
    aggregations?: Aggregations;
}

export interface DateRange {
    from?: string;
    to?: string;
    key?: string;
}

export interface DateRangeAggregation {
    dateRange: {
        field: string;
        format: string;
        ranges: DateRange[];
    };
    aggregations?: Aggregations;
}

export interface StatsAggregation {
    stats: {
        field: string;
    };
}

export interface GeoDistanceAggregation {
    geoDistance: {
        field: string;
        unit?: string;
        origin: {
            lat: string;
            lon: string;
        };
        ranges: NumericRange[];
    };
}

export interface MinAggregation {
    min: {
        field: string;
    };
}

export interface MaxAggregation {
    max: {
        field: string;
    };
}

export interface ValueCountAggregation {
    count: {
        field: string;
    };
}

export interface Highlight {
    encoder?: 'default' | 'html';
    tagsSchema?: 'styled';
    fragmenter?: 'simple' | 'span';
    fragmentSize?: number;
    noMatchSize?: number;
    numberOfFragments?: number;
    order?: 'score' | 'none';
    preTag?: string;
    postTag?: string;
    requireFieldMatch?: boolean;
    properties?: Record<string, Highlight>;
}

export type HighlightResult = Record<string, string[]>;

export interface ExistsFilter {
    exists: {
        field: string;
    };
}

export interface NotExistsFilter {
    notExists: {
        field: string;
    };
}

export interface HasValueFilter {
    hasValue: {
        field: string;
        values: unknown[];
    };
}

export interface IdsFilter {
    ids: {
        values: string[];
    };
}

export interface BooleanFilter {
    boolean: {
        must?: Filter | Filter[];
        mustNot?: Filter | Filter[];
        should?: Filter | Filter[];
    };
}

export type Filter = ExistsFilter | NotExistsFilter | HasValueFilter | IdsFilter | BooleanFilter;

//
// FORM ITEMS
//
export type InputType =
    | 'Time'
    | 'DateTime'
    | 'Instant'
    | 'CheckBox'
    | 'ComboBox'
    | 'Long'
    | 'Double'
    | 'RadioButton'
    | 'TextArea'
    | 'ContentTypeFilter'
    | 'GeoPoint'
    | 'TextLine'
    | 'Tag'
    | 'CustomSelector'
    | 'AttachmentUploader'
    | 'ContentSelector'
    | 'MediaSelector'
    | 'ImageSelector'
    | 'Date'
    | 'MediaUploader'
    | 'SiteConfigurator'
    | 'HtmlArea';

export interface FormItemSet {
    formItemType: 'ItemSet';
    name: string;
    label: string;
    helpText: string;
    maximize: boolean;
    inputType: InputType;
    occurrences: {
        maximum: number;
        minimum: number;
    };
    items: FormItem[];
}

export interface FormItemLayout {
    formItemType: 'Layout';
    name: string;
    label: string;
    items: FormItem[];
}

export type ValueType =
    | 'BinaryReference'
    | 'Boolean'
    | 'DateTime'
    | 'Double'
    | 'GeoPoint'
    | 'Link'
    | 'LocalDateTime'
    | 'LocalDate'
    | 'LocalTime'
    | 'Long'
    | 'PropertySet'
    | 'Reference'
    | 'String'
    | 'Xml';

export interface FormItemInput {
    formItemType: 'Input';
    name: string;
    label: string;
    helpText: string;
    validationRegexp: string;
    maximize: boolean;
    inputType: InputType;
    occurrences: {
        maximum: number;
        minimum: number;
    };
    default: {
        value: string;
        type: ValueType;
    }
    config: Record<string, {
        [attributeKey: string]: string;
        value: string;
    }[]>
}

export interface FormItemOptionSet {
    formItemType: 'OptionSet';
    name: string;
    label: string;
    expanded: boolean;
    helpText: string;
    occurrences: {
        maximum: number;
        minimum: number;
    };
    selection: {
        maximum: number;
        minimum: number;
    };
    options: {
        name: string;
        label: string;
        helpText: string;
        default: boolean;
        items: FormItem[]
    }[];
}

export interface FormItemFormFragment {
    formItemType: 'FormFragment';
    name: string;
}

export type FormItem = FormItemSet | FormItemLayout | FormItemOptionSet | FormItemInput | FormItemFormFragment;

export type ConfigValue = string | number | boolean | ConfigObject | ConfigValue[];

export interface ConfigObject {
    [key: string]: ConfigValue
}
