/**
 * Functions and constants to find and manipulate content.
 *
 * @example
 * var contentLib = require('/lib/xp/content');
 *
 * @module content
 */

declare global {
    interface XpLibraries {
        '/lib/xp/content': typeof import('./content');
    }
}

import {
    Aggregations,
    AggregationsResult,
    AggregationsToAggregationResults,
    Attachment,
    ByteSource,
    ConfigValue,
    Content,
    ContentComponent,
    ContentComponentConstraint,
    ContentInheritValue,
    Filter,
    FormItem,
    Highlight,
    HighlightResult,
    Layout,
    LayoutComponent,
    Page,
    PageComponent,
    Part,
    PartComponent,
    PublishInfo,
    QueryDsl,
    ScriptValue,
    SortDsl,
    UserKey,
    ValidationError,
    Workflow,
    WorkflowState,
} from '@enonic-types/core';

const isString = (value: unknown): value is string => value instanceof String || typeof value === 'string';

const isNumber = (value: unknown): value is number => typeof value === 'number' && isFinite(value);

function checkRequiredString<T extends object>(obj: T, name: keyof T): void {
    checkRequired(obj, name);
    if (!isString(obj[name])) {
        throw Error(`Required parameter '${String(name)}' is not a string!`);
    }
}

function checkOptionalString<T extends object>(obj: T, name: keyof T): void {
    if (obj?.[name] != null && !isString(obj[name])) {
        throw Error(`Optional parameter '${String(name)}' is not a string!`);
    }
}

function checkOptionalNumber<T extends object>(obj: T, name: keyof T): void {
    if (obj?.[name] != null && !isNumber(obj[name])) {
        throw Error(`Optional parameter '${String(name)}' is not a number!`);
    }
}

function checkRequiredArg<T>(value: T, name: string): NonNullable<T> {
    if (value == null) {
        throw new Error(`Parameter '${String(name)}' is required`);
    }
    return value;
}

export type {
    Aggregation,
    Aggregations,
    AggregationsResult,
    Attachment,
    BooleanDslExpression,
    BooleanFilter,
    Bucket,
    BucketsAggregationResult,
    BucketsAggregationsUnion,
    ByteSource,
    Component,
    Content,
    ContentComponent,
    ContentComponentConstraint,
    DateBucket,
    DateHistogramAggregation,
    DateRange,
    DateRangeAggregation,
    DistanceUnit,
    DslOperator,
    DslQueryType,
    ExistsDslExpression,
    ExistsFilter,
    FieldSortDsl,
    Filter,
    FormItem,
    FormItemFormFragment,
    FormItemInput,
    FormItemLayout,
    FormItemOptionSet,
    FormItemSet,
    FulltextDslExpression,
    GeoDistanceAggregation,
    GeoDistanceSortDsl,
    GroupKey,
    HasValueFilter,
    Highlight,
    HighlightResult,
    HistogramAggregation,
    IdsFilter,
    InDslExpression,
    InputType,
    LikeDslExpression,
    MatchAllDslExpression,
    MaxAggregation,
    MinAggregation,
    NgramDslExpression,
    NotExistsFilter,
    NumericBucket,
    NumericRange,
    NumericRangeAggregation,
    PathMatchDslExpression,
    PublishInfo,
    QueryDsl,
    RangeDslExpression,
    Region,
    RoleKey,
    ScriptValue,
    SingleValueMetricAggregationResult,
    SingleValueMetricAggregationsUnion,
    SortDirection,
    SortDsl,
    StatsAggregation,
    StatsAggregationResult,
    StemmedDslExpression,
    TermDslExpression,
    TermsAggregation,
    UserKey,
    ValueCountAggregation,
    ValueType,
    ConfigValue,
} from '@enonic-types/core';

type Attachments = Content['attachments'];

export type PageComponentWhenAutomaticTemplate = Record<string, never>;

export interface PageComponentWhenSpecificTemplate {
    path: '/';
    template: string;
    type: 'page';
}

export type Schedule = Omit<PublishInfo, 'first'>;

export interface PatchableContent<
    Data extends Record<string, unknown> = Record<string, unknown>,
    Type extends string = string,
    _Component extends ContentComponentConstraint<Type> = ContentComponent<Type>
> {
    displayName: string;
    data: Type extends 'portal:fragment' ? Record<string, never> : Data;
    x: XpMixin;
    page: Type extends 'portal:fragment' ? never : _Component;
    valid: boolean;
    owner: UserKey;
    language: string;
    creator: UserKey;
    createdTime: string;
    modifier: UserKey;
    modifiedTime: string;
    publish: PublishInfo;
    processedReferences: string[];
    workflow: Workflow;
    manualOrderValue: number;
    inherit: ContentInheritValue[];
    variantOf: string;
    attachments: Attachments;
    validationErrors: ValidationError[];
    /**
     * Read-only. Available on the content passed to the patcher, but assigning it has no effect.
     */
    readonly type: Type;
    childOrder: string;
    originProject: string;
    originalParentPath: string;
    originalName: string;
    archivedTime: string;
    archivedBy: UserKey;
}

/* eslint-disable @typescript-eslint/no-explicit-any*/
declare const Java: any;

export const ARCHIVE_ROOT_PATH = Java.type('com.enonic.xp.archive.ArchiveConstants').ARCHIVE_ROOT_PATH as string;

export const CONTENT_ROOT_PATH = Java.type('com.enonic.xp.content.ContentConstants').CONTENT_ROOT_PATH as string;

/* eslint-enable @typescript-eslint/no-explicit-any */

function checkRequired<T extends object, K extends keyof T>(
    obj: T,
    name: K,
): NonNullable<T[K]> {
    if (obj == null || obj[name] == null) {
        throw new Error(`Parameter '${String(name)}' is required`);
    }
    return obj[name];
}

export interface GetContentParams {
    key: string;
    versionId?: string | null;
}

interface GetContentHandler {
    setKey(value: string): void;

    setVersionId(value: string | null): void;

    execute<Hit extends Content<unknown>>(): Hit | null;
}

interface GetAttachmentsHandler {
    setKey(value: string): void;

    execute(): Attachments | null;
}

/**
 * This function fetches a content.
 *
 * @example-ref examples/content/get.js
 *
 * @param {object} params JSON with the parameters.
 * @param {string} params.key Path or id to the content.
 * @param {string} [params.versionId] Version Id of the content.
 *
 * @returns {object} The content (as JSON) fetched from the repository.
 */
export function get<Hit extends Content<unknown> = Content>(params: GetContentParams): Hit | null {
    const key = checkRequired(params, 'key');

    const bean: GetContentHandler = __.newBean<GetContentHandler>('com.enonic.xp.lib.content.GetContentHandler');

    bean.setKey(key);
    bean.setVersionId(__.nullOrValue(params.versionId));

    return __.toNativeObject(bean.execute<Hit>());
}

/**
 * This function returns a content attachments.
 *
 * @example-ref examples/content/getAttachments.js
 *
 * @param {string} key Path or id to the content.
 *
 * @returns {object} An object with all the attachments that belong to the content, where the key is the attachment name. Or null if the content cannot be found.
 */
export function getAttachments(key: string): Attachments | null {
    checkRequiredArg(key, 'key');
    const bean: GetAttachmentsHandler = __.newBean<GetAttachmentsHandler>('com.enonic.xp.lib.content.GetAttachmentsHandler');
    bean.setKey(key);
    return __.toNativeObject(bean.execute());
}

export interface GetAttachmentStreamParams {
    key: string;
    name: string;
}

interface GetAttachmentStreamHandler {
    setKey(value: string): void;

    setName(value: string): void;

    getStream(): ByteSource | null;
}

/**
 * This function returns a data-stream for the specified content attachment.
 *
 * @example-ref examples/content/getAttachmentStream.js
 *
 * @param {object} params JSON with the parameters.
 * @param {string} params.key Path or id to the content.
 * @param {string} params.name Attachment name.
 *
 * @returns {*} Stream of the attachment data.
 */
export function getAttachmentStream(params: GetAttachmentStreamParams): ByteSource | null {
    const key = checkRequired(params, 'key');
    const name = checkRequired(params, 'name');

    const bean: GetAttachmentStreamHandler = __.newBean<GetAttachmentStreamHandler>('com.enonic.xp.lib.content.GetAttachmentStreamHandler');

    bean.setKey(key);
    bean.setName(name);

    return bean.getStream();
}

export interface AddAttachmentParam {
    key: string;
    name: string;
    mimeType: string;
    data: ByteSource;
    label?: string;
}

interface AddAttachmentHandler {
    setKey(value: string): void;

    setName(value: string): void;

    setMimeType(value: string): void;

    setData(value: ByteSource): void;

    setLabel(value: string | null): void;

    execute(): void;
}

/**
 * Adds an attachment to an existing content.
 *
 * @example-ref examples/content/addAttachment.js
 *
 * @param {object} params JSON with the parameters.
 * @param {string} params.key Path or id to the content.
 * @param {string} params.name Attachment name.
 * @param {string} params.mimeType Attachment content type.
 * @param {string} [params.label] Attachment label.
 * @param {object} params.data Stream with the binary data for the attachment.
 */
export function addAttachment(params: AddAttachmentParam): void {
    const key = checkRequired(params, 'key');
    const name = checkRequired(params, 'name');
    const mimeType = checkRequired(params, 'mimeType');
    const data = checkRequired(params, 'data');

    const bean: AddAttachmentHandler = __.newBean<AddAttachmentHandler>('com.enonic.xp.lib.content.AddAttachmentHandler');

    bean.setKey(key);
    bean.setName(name);
    bean.setMimeType(mimeType);
    bean.setData(data);
    bean.setLabel(__.nullOrValue(params.label));

    bean.execute();
}

export interface RemoveAttachmentParams {
    key: string;
    name: string | string[];
}

interface RemoveAttachmentHandler {
    setKey(value: string): void;

    setName(value: string[]): void;

    execute(): void;
}

/**
 * Removes an attachment from an existing content.
 *
 * @example-ref examples/content/removeAttachment.js
 *
 * @param {object} params JSON with the parameters.
 * @param {string} params.key Path or id to the content.
 * @param {string|string[]} params.name Attachment name, or array of names.
 */
export function removeAttachment(params: RemoveAttachmentParams): void {
    const key = checkRequired(params, 'key');
    const name = checkRequired(params, 'name');

    const bean: RemoveAttachmentHandler = __.newBean<RemoveAttachmentHandler>('com.enonic.xp.lib.content.RemoveAttachmentHandler');
    bean.setKey(key);
    bean.setName(([] as string[]).concat(name));
    bean.execute();
}

export interface SiteConfig<Config> {
    applicationKey: string;
    config: Config;
}

export type Site<Config> = Content<{
    description?: string;
    siteConfig: SiteConfig<Config> | SiteConfig<Config>[];
}, 'portal:site'>;

export interface GetSiteParams {
    key: string;
}

interface GetSiteHandler {
    setKey(value: string): void;

    execute<Config>(): Site<Config> | null;
}

/**
 * This function returns the parent site of a content.
 *
 * @example-ref examples/content/getSite.js
 *
 * @param {object} params JSON with the parameters.
 * @param {string} params.key Path or id to the content.
 *
 * @returns {object} The current site as JSON.
 */
export function getSite<Config = Record<string, unknown>>(params: GetSiteParams): Site<Config> | null {
    const key = checkRequired(params, 'key');

    const bean: GetSiteHandler = __.newBean<GetSiteHandler>('com.enonic.xp.lib.content.GetSiteHandler');
    bean.setKey(key);
    return __.toNativeObject(bean.execute());
}

export interface GetSiteConfigParams {
    key: string;
    applicationKey: string;
}

interface GetSiteConfigHandler {
    setKey(value: string): void;

    setApplicationKey(value: string | null): void;

    execute<Config>(): Config | null;
}

/**
 * This function returns the site configuration for this app in the parent site of a content.
 *
 * @example-ref examples/content/getSiteConfig.js
 *
 * @param {object} params JSON with the parameters.
 * @param {string} params.key Path or id to the content.
 * @param {string} params.applicationKey Application key.
 *
 * @returns {object} The site configuration for current application as JSON.
 */
export function getSiteConfig<Config = Record<string, unknown>>(params: GetSiteConfigParams): Config | null {
    const key = checkRequired(params, 'key');

    const bean: GetSiteConfigHandler = __.newBean<GetSiteConfigHandler>('com.enonic.xp.lib.content.GetSiteConfigHandler');
    bean.setKey(key);
    bean.setApplicationKey(__.nullOrValue(params.applicationKey));

    return __.toNativeObject(bean.execute<Config>());
}

export interface DeleteContentParams {
    key: string;
}

interface DeleteContentHandler {
    setKey(value: string): void;

    execute(): boolean;
}

/**
 * This function deletes a content.
 *
 * @example-ref examples/content/delete.js
 *
 * @param {object} params JSON with the parameters.
 * @param {string} params.key Path or id to the content.
 *
 * @returns {boolean} True if deleted, false otherwise.
 */
export function deleteContent(params: DeleteContentParams): boolean {
    const key = checkRequired(params, 'key');

    const bean: DeleteContentHandler = __.newBean<DeleteContentHandler>('com.enonic.xp.lib.content.DeleteContentHandler');
    bean.setKey(key);
    return bean.execute();
}

export {
    deleteContent as delete,
};

export interface ContentsResult<
    Hit extends Content<unknown>,
    AggregationOutput extends Record<string, AggregationsResult> | undefined = undefined
> {
    total: number;
    count: number;
    hits: Hit[];
    aggregations: AggregationOutput;
    highlight?: Record<string, HighlightResult>;
}

/**
 * A hit returned by {@link query} when `returns: 'ids'` is requested.
 */
export interface ContentIdHit {
    id: string;
    score: number;
}

/**
 * A hit returned by {@link query} when `returns` names content fields, which are supplied in `fields`.
 */
export interface ContentFieldsHit {
    id: string;
    score: number;
    fields?: Record<string, unknown>;
}

export interface ContentHitsResult<
    Hit,
    AggregationOutput extends Record<string, AggregationsResult> | undefined = undefined
> {
    total: number;
    count: number;
    hits: Hit[];
    aggregations: AggregationOutput;
    highlight?: Record<string, HighlightResult>;
}

/**
 * @deprecated Use {@link QueryContentParams} with `parent` instead.
 */
export interface GetChildContentParams {
    key: string;
    start?: number;
    count?: number;
    sort?: string;
}

interface GetChildContentHandler {
    setKey(value: string): void;

    setStart(value: number): void;

    setCount(value: number): void;

    setSort(value: string | null): void;

    execute<
        Hit extends Content<unknown>,
        AggregationOutput extends Record<string, AggregationsResult>
    >(): ContentsResult<Hit, AggregationOutput>;
}

/**
 * This function fetches children of a content.
 *
 * @example-ref examples/content/getChildren.js
 *
 * @deprecated Use {@link query} with `parent` instead. It accepts the same path or id, applies the same child order of the parent where
 * `sort` is omitted, and additionally supports filters, content types, aggregations and highlighting.
 *
 * @param {object} params JSON with the parameters.
 * @param {string} params.key Path or id to the parent content.
 * @param {number} [params.start=0] Start index (used for paging).
 * @param {number} [params.count=10] Number of contents to fetch.
 * @param {string} [params.sort] Sorting expression.
 *
 * @returns {Object} Result (of content) fetched from the repository.
 */
export function getChildren<
    Hit extends Content<unknown> = Content,
    AggregationOutput extends Record<string, AggregationsResult> = never
>(params: GetChildContentParams): ContentsResult<Hit, AggregationOutput> {
    const key = checkRequired(params, 'key');

    const {
        start = 0,
        count = 10,
        sort,
    } = params ?? {};

    const bean: GetChildContentHandler = __.newBean<GetChildContentHandler>('com.enonic.xp.lib.content.GetChildContentHandler');
    bean.setKey(key);
    bean.setStart(start);
    bean.setCount(count);
    bean.setSort(__.nullOrValue(sort));
    return __.toNativeObject(bean.execute<Hit, AggregationOutput>());
}

export type IdGeneratorSupplier = (value: string) => string;

export interface CreateContentParams<Data, Type extends string, _Component extends (
    Type extends 'portal:fragment'
    ? LayoutComponent | PartComponent
    : PageComponent
    ) = (
    Type extends 'portal:fragment'
    ? Layout | Part
    : Page
    )> {
    name?: string;
    parentPath: string;
    displayName?: string;
    requireValid?: boolean;
    refresh?: boolean;
    contentType: Type;
    language?: string;
    childOrder?: string;
    data: Data;
    page?: Type extends 'portal:fragment' ? never : _Component;
    x?: XpMixin;
    idGenerator?: IdGeneratorSupplier;
    workflow?: Workflow;
}

interface CreateContentHandler {
    setName(value: string | null): void;

    setParentPath(value: string | null): void;

    setDisplayName(value: string | null): void;

    setContentType(value: string | null): void;

    setRequireValid(value: boolean | null): void;

    setRefresh(value: boolean | null): void;

    setLanguage(value: string | null): void;

    setChildOrder(value: string | null): void;

    setData(value: ScriptValue | null): void;

    setPage(value: ScriptValue | null): void;

    setX(value: ScriptValue | null): void;

    setWorkflow(value: ScriptValue | null): void;

    setIdGenerator(value: IdGeneratorSupplier | string | null): void;

    execute<Data, Type extends string>(): Content<Data, Type>;
}

/**
 * This function creates a content.
 *
 * The parameter `name` is optional, but if it is not set then `displayName` must be specified. When name is not set, the
 * system will auto-generate a `name` based on the `displayName`, by lower-casing and replacing certain characters. If there
 * is already a content with the auto-generated name, a suffix will be added to the `name` in order to make it unique.
 *
 * To create a content where the name is not important and there could be multiple instances under the same parent content,
 * skip the `name` parameter and specify a `displayName`.
 *
 * @example-ref examples/content/create.js
 *
 * @param {object} params JSON with the parameters.
 * @param {string} [params.name] Name of content.
 * @param {string} params.parentPath Path to place content under.
 * @param {string} [params.displayName] Display name. Default is same as `name`.
 * @param {boolean} [params.requireValid=true] The content has to be valid, according to the content type, to be created. If requireValid=true and the content is not strictly valid, an error will be thrown.
 * @param {boolean} [params.refresh=true] If refresh is true, the created content will to be searchable through queries immediately, else within 1 second. Since there is a performance penalty doing this refresh, refresh should be set to false for bulk operations.
 * @param {string} params.contentType Content type to use.
 * @param {string} [params.language] The language tag representing the content’s locale.
 * @param {string} [params.childOrder] Default ordering of children when doing getChildren if no order is given in query
 * @param {object} params.data Actual content data.
 * @param {object} [params.page] Page configuration to use.
 * @param {object} [params.x] eXtra data to use.
 * @param {function} [params.idGenerator] Function used to generate the id-suffix appended to the content name.
 * @param {object} [params.workflow] Workflow information to use. Default has state READY and empty check list.
 *
 * @returns {object} Content created as JSON.
 */
export function create<
    Data = Record<string, unknown>,
    Type extends string = string
>(params: CreateContentParams<Data, Type>): Content<Data, Type> {
    const {
        name,
        parentPath,
        displayName,
        requireValid = true,
        refresh = true,
        contentType,
        language,
        childOrder,
        data,
        page,
        x,
        idGenerator,
        workflow,
    } = params ?? {};

    const bean: CreateContentHandler = __.newBean<CreateContentHandler>('com.enonic.xp.lib.content.CreateContentHandler');

    bean.setName(__.nullOrValue(name));
    bean.setParentPath(__.nullOrValue(parentPath));
    bean.setDisplayName(__.nullOrValue(displayName));
    bean.setContentType(__.nullOrValue(contentType));
    bean.setRequireValid(__.nullOrValue(requireValid));
    bean.setRefresh(__.nullOrValue(refresh));
    bean.setLanguage(__.nullOrValue(language));
    bean.setChildOrder(__.nullOrValue(childOrder));

    bean.setData(__.toScriptValue(data));
    bean.setX(__.toScriptValue(x));
    bean.setPage(__.toScriptValue(page));

    bean.setIdGenerator(__.nullOrValue(idGenerator));
    bean.setWorkflow(__.toScriptValue(workflow));

    return __.toNativeObject(bean.execute<Data, Type>());
}

export interface QueryContentParams<AggregationInput extends Aggregations = never> {
    start?: number;
    count?: number;
    parent?: string;
    recursive?: boolean;
    returns?: 'contents' | 'ids' | string[];
    query?: QueryDsl | string;
    sort?: string | SortDsl | SortDsl[];
    filters?: Filter | Filter[];
    aggregations?: AggregationInput;
    contentTypes?: string[];
    highlight?: Highlight;
}

interface QueryContentHandler {
    setStart(value: number | null): void;

    setCount(value: number | null): void;

    setParent(value: string | null): void;

    setRecursive(value: boolean | null): void;

    setReturns(value: ScriptValue | null): void;

    setQuery(value: ScriptValue | null): void;

    setSort(value: ScriptValue | null): void;

    setAggregations(value: ScriptValue | null): void;

    setContentTypes(value: ScriptValue | null): void;

    setFilters(value: ScriptValue | null): void;

    setHighlight(value: ScriptValue | null): void;

    execute<
        Hit extends Content<unknown>,
        AggregationInput extends Aggregations = never
    >(): ContentsResult<Hit, AggregationsToAggregationResults<AggregationInput>>;
}

/**
 * This command queries content.
 *
 * @example-ref examples/content/query.js
 * @example-ref examples/content/queryChildren.js
 *
 * @param {object} params JSON with the parameters.
 * @param {number} [params.start=0] Start index (used for paging).
 * @param {number} [params.count=10] Number of contents to fetch.
 * @param {string} [params.parent] Path or id of a content to whose direct children the query is restricted. Where `sort` is not
 * specified, the children are returned in the child order of the parent. A parent that does not exist matches nothing. A path is relative
 * to the content root of the calling context; as the same API also serves the archive, an identical path denotes a different content
 * depending on the context.
 * @param {boolean} [params.recursive=false] Matches every descendant of `parent` rather than its direct children only. Requires
 * `parent`. The child order of the parent is not applied to a subtree, since it orders siblings rather than levels, so specify `sort`
 * where the order of a recursive result is significant.
 * @param {string|string[]} [params.returns='contents'] Determines what each hit carries: `'contents'` for the whole content, which is
 * the default, `'ids'` for id and score, or a list of content field names — `_name`, `_path`, `displayName`, `type`, `creator`,
 * `modifier`, `createdTime`, `modifiedTime`, `owner`, `language` — supplied as `fields` on the hit. Any other name is an error, as is an
 * empty list; request `'ids'` where no fields are required. Only fields a content exposes are available, so a hit returns exactly what
 * the content would return. Every shape other than the default is answered without reading the contents at all.
 * @param {string|object} [params.query] Query expression.
 * @param {object|object[]} [params.filters] Filters to apply to query result
 * @param {string|object|object[]} [params.sort] Sorting expression.
 * @param {object} [params.aggregations] Aggregations expression.
 * @param {string[]} [params.contentTypes] Content types to filter on.
 * @param {object} [params.highlight] Highlight expression.
 *
 * @returns {object} Result of query.
 */

export function query<
    Hit extends Content<unknown> = Content,
    AggregationInput extends Aggregations = never
>(params: QueryContentParams<AggregationInput> & {returns: 'ids'}): ContentHitsResult<ContentIdHit, AggregationsToAggregationResults<AggregationInput>>;
export function query<
    Hit extends Content<unknown> = Content,
    AggregationInput extends Aggregations = never
>(params: QueryContentParams<AggregationInput> & {returns: string[]}): ContentHitsResult<ContentFieldsHit, AggregationsToAggregationResults<AggregationInput>>;
export function query<
    Hit extends Content<unknown> = Content,
    AggregationInput extends Aggregations = never
>(params: QueryContentParams<AggregationInput>): ContentsResult<Hit, AggregationsToAggregationResults<AggregationInput>>;
export function query<
    Hit extends Content<unknown> = Content,
    AggregationInput extends Aggregations = never
>(params: QueryContentParams<AggregationInput>):
    ContentsResult<Hit, AggregationsToAggregationResults<AggregationInput>>
    | ContentHitsResult<ContentIdHit | ContentFieldsHit, AggregationsToAggregationResults<AggregationInput>> {
    const bean: QueryContentHandler = __.newBean<QueryContentHandler>('com.enonic.xp.lib.content.QueryContentHandler');

    bean.setStart(__.nullOrValue(params.start));
    bean.setCount(__.nullOrValue(params.count));
    bean.setParent(__.nullOrValue(params.parent));
    bean.setRecursive(__.nullOrValue(params.recursive));
    bean.setReturns(__.toScriptValue(params.returns));
    bean.setQuery(__.toScriptValue((params.query)));
    bean.setSort(__.toScriptValue(params.sort));
    bean.setAggregations(__.toScriptValue(params.aggregations));
    bean.setContentTypes(__.toScriptValue(params.contentTypes));
    bean.setFilters(__.toScriptValue(params.filters));
    bean.setHighlight(__.toScriptValue(params.highlight));

    return __.toNativeObject(bean.execute<Hit, AggregationInput>());
}

/**
 * @deprecated Use {@link UpdateContentParams} instead.
 */
export interface ModifyContentParams<Data, Type extends string> {
    key: string;
    editor: (v: Content<Data, Type>) => Content<Data, Type>;
    requireValid?: boolean;
}

export interface UpdateContentParams<Data, Type extends string> {
    key: string;
    editor: (v: Content<Data, Type>) => Content<Data, Type>;
    requireValid?: boolean;
}

export interface ModifyAttachmentParam {
    name: string;
    label?: string;
    mimeType?: string;
    sha512?: string;
    size?: number;
}

export interface CreateAttachmentParam {
    name: string;
    label?: string;
    mimeType?: string;
    data?: ByteSource | string;
}

export interface PatchAttachmentsParam {
    createAttachments?: CreateAttachmentParam[];
    modifyAttachments?: ModifyAttachmentParam[];
    removeAttachments?: string[];
}

export interface PatchContentParams {
    key: string;
    patcher: (v: PatchableContent) => PatchableContent | void;
    attachments?: PatchAttachmentsParam;
    branches?: string[];
    skipSync?: boolean;
}

export interface PatchContentResult<Data extends Record<string, unknown> = Record<string, unknown>, Type extends string = string> {
    contentId: string;
    results: BranchPatchResult<Data, Type>[];
}

export interface BranchPatchResult<Data extends Record<string, unknown> = Record<string, unknown>, Type extends string = string> {
    branch: string;
    content: Content<Data, Type> | null;
}

interface UpdateContentHandler {
    setKey(value: string): void;

    setEditor(value: ScriptValue): void;

    setRequireValid(value: boolean): void;

    execute<Data, Type extends string>(): Content<Data, Type> | null;
}

interface PatchContentHandler {
    setKey(value: string): void;

    setPatcher(value: ScriptValue): void;

    setAttachments(value: ScriptValue | null): void;

    setBranches(value: string[]): void;

    setSkipSync(value: boolean): void;

    execute(): PatchContentResult;
}

/**
 * This function modifies a content.
 *
 * @deprecated Use {@link update} instead.
 *
 * @param {object} params JSON with the parameters.
 * @param {string} params.key Path or id to the content.
 * @param {function} params.editor Editor callback function.
 * @param {boolean} [params.requireValid=true] The content has to be valid, according to the content type, to be updated. If requireValid=true and the content is not strictly valid, an error will be thrown.
 *
 * @returns {object} Modified content as JSON.
 */
export function modify<Data = Record<string, unknown>, Type extends string = string>(params: ModifyContentParams<Data, Type>): Content<Data, Type> | null {
    const key = checkRequired(params, 'key');
    const editor = checkRequired(params, 'editor');

    const {
        requireValid = true,
    } = params ?? {};

    const bean: UpdateContentHandler = __.newBean<UpdateContentHandler>('com.enonic.xp.lib.content.UpdateContentHandler');

    bean.setKey(key);
    bean.setEditor(__.toScriptValue(editor));
    bean.setRequireValid(requireValid);

    return __.toNativeObject(bean.execute<Data, Type>());
}

/**
 * This function updates a content.
 *
 * @example-ref examples/content/update.js
 *
 * @param {object} params JSON with the parameters.
 * @param {string} params.key Path or id to the content.
 * @param {function} params.editor Editor callback function.
 * @param {boolean} [params.requireValid=true] The content has to be valid, according to the content type, to be updated. If requireValid=true and the content is not strictly valid, an error will be thrown.
 *
 * @returns {object} Modified content as JSON.
 */

// update<number, string>({key: '/my/content', editor: (v) => {return v} });


export function update<Data extends Record<string, unknown> = Record<string, unknown>, Type extends string = string>(params: UpdateContentParams<Data, Type>): Content<Data, Type> | null {
    const key = checkRequired(params, 'key');
    const editor = checkRequired(params, 'editor');

    const {
        requireValid = true,
    } = params ?? {};

    const bean: UpdateContentHandler = __.newBean<UpdateContentHandler>('com.enonic.xp.lib.content.UpdateContentHandler');

    bean.setKey(key);
    bean.setEditor(__.toScriptValue(editor));
    bean.setRequireValid(requireValid);

    return __.toNativeObject(bean.execute<Data, Type>());
}


/**
 * This function patches a content.
 *
 * @example-ref examples/content/patch.js
 *
 * @param {object} params JSON with the parameters.
 * @param {string} params.key Path or id to the content.
 * @param {function} params.patcher Patcher callback function.
 * @param {object} [params.attachments] Attachments to create, modify or remove on the patched content.
 * @param {object[]} [params.attachments.createAttachments] Attachments to add to the content.
 * @param {object[]} [params.attachments.modifyAttachments] Existing attachments to modify on the content.
 * @param {string[]} [params.attachments.removeAttachments] Names of attachments to remove from the content.
 * @param {boolean} [params.skipSync=false] If true, the content will not be immediately synced to the child projects.
 * @param {string[]} [params.branches=[]] List of branches to patch the content in. If not specified, the context's branch is used.
 *
 * @returns {object} Patched content as JSON.
 */
export function patch(params: PatchContentParams): PatchContentResult {
    const key = checkRequired(params, 'key');
    const patcher = checkRequired(params, 'patcher');

    const {
        attachments,
        branches = [],
        skipSync = false,
    } = params ?? {};

    const bean: PatchContentHandler = __.newBean<PatchContentHandler>('com.enonic.xp.lib.content.PatchContentHandler');

    bean.setKey(key);
    bean.setPatcher(__.toScriptValue(patcher));
    bean.setAttachments(__.toScriptValue(attachments));
    bean.setBranches(branches);
    bean.setSkipSync(!!skipSync);

    return __.toNativeObject(bean.execute());
}

export interface EditableContentMetadata {
    source: Content;
    owner?: string;
    variantOf?: string;
}

export interface UpdateMetadataParams {
    key: string;
    editor: (v: EditableContentMetadata) => EditableContentMetadata;
}

export interface UpdateMetadataResult<Data extends Record<string, unknown> = Record<string, unknown>, Type extends string = string> {
    content: Content<Data, Type>;
}

interface UpdateMetadataHandler {
    setKey(value: string): void;

    setEditor(value: ScriptValue): void;

    execute(): UpdateMetadataResult;
}

/**
 * This function updates metadata (owner and variantOf) for a content.
 * The update is applied to both master and draft branches.
 *
 * @example-ref examples/content/updateMetadata.js
 *
 * @param {object} params JSON with the parameters.
 * @param {string} params.key Path or id to the content.
 * @param {function} params.editor Editor callback function to modify metadata.
 *
 * @returns {object} Updated content metadata result as JSON.
 */
export function updateMetadata(params: UpdateMetadataParams): UpdateMetadataResult {
    const key = checkRequired(params, 'key');
    const editor = checkRequired(params, 'editor');

    const bean: UpdateMetadataHandler = __.newBean<UpdateMetadataHandler>('com.enonic.xp.lib.content.UpdateMetadataHandler');

    bean.setKey(key);
    bean.setEditor(__.toScriptValue(editor));

    return __.toNativeObject(bean.execute());
}

export interface EditableWorkflow {
    source: Content;
    state: WorkflowState;
}

export interface UpdateWorkflowParams {
    key: string;
    editor: (v: EditableWorkflow) => EditableWorkflow;
}

export interface UpdateWorkflowResult<Data extends Record<string, unknown> = Record<string, unknown>, Type extends string = string> {
    content: Content<Data, Type>;
}

interface UpdateWorkflowHandler {
    setKey(value: string): void;

    setEditor(value: ScriptValue): void;

    execute(): UpdateWorkflowResult;
}

/**
 * This function updates workflow information (state and checks) for a content.
 * The update is applied to the draft branch only.
 *
 * @param {object} params JSON with the parameters.
 * @param {string} params.key Path or id to the content.
 * @param {function} params.editor Editor callback function to modify workflow.
 *
 * @returns {object} Updated workflow result as JSON.
 */
export function updateWorkflow(params: UpdateWorkflowParams): UpdateWorkflowResult {
    const key = checkRequired(params, 'key');
    const editor = checkRequired(params, 'editor');

    const bean: UpdateWorkflowHandler = __.newBean<UpdateWorkflowHandler>('com.enonic.xp.lib.content.UpdateWorkflowHandler');

    bean.setKey(key);
    bean.setEditor(__.toScriptValue(editor));

    return __.toNativeObject(bean.execute());
}

export interface PublishContentParams {
    keys: string[];
    schedule?: Schedule;
    /**
     * @deprecated Use excludeDescendantsOf instead.
     */
    excludeChildrenIds?: string[];
    excludeDescendantsOf?: string[];
    includeDependencies?: boolean;
    message?: string;
}

export type PublishFailureReason = 'ALREADY_EXIST' | 'PARENT_NOT_FOUND' | 'ACCESS_DENIED' | 'INVALID' | 'NOT_READY';

export interface PublishFailure {
    id: string;
    reason: PublishFailureReason;
}

export interface PublishContentResult {
    pushedContents: string[];
    failedContents: string[];
    /**
     * One entry per content the publish engine rejected, with the reason it was rejected.
     *
     * Keys that could not be resolved to any content never reach the engine and so have no reason;
     * they are listed in `failedContents` only.
     */
    failed: PublishFailure[];
}

interface PublishContentHandler {
    setKeys(value: string[]): void;

    setContentPublishInfo(value: ScriptValue | null): void;

    setExcludeDescendantsOf(value: string[]): void;

    setIncludeDependencies(value: boolean | null): void;

    setMessage(value: string | null): void;

    execute(): PublishContentResult;
}

/**
 * This function publishes content from the draft branch to the master branch.
 *
 * @example-ref examples/content/publish.js
 *
 * @param {object} params JSON with the parameters.
 * @param {string[]} params.keys List of all content keys(path or id) that should be published.
 * to another, and publishing user content from master to draft is therefore also valid usage of this function, which may be practical if user input to a web-page is stored on master.
 * @param {object} [params.schedule] Schedule the publish.
 * @param {string} [params.schedule.from] Time from which the content is considered published. Defaults to the time of the publish
 * @param {string} [params.schedule.to] Time until which the content is considered published.
 * @param {string[]} [params.excludeChildrenIds] Deprecated. Use excludeDescendantsOf instead.
 * @param {string[]} [params.excludeDescendantsOf] List of all content keys which children should be excluded from publishing content.
 * @param {boolean} [params.includeDependencies=true] Whether all related content should be included when publishing content.
 * @param {string} [params.message] Publish message.
 *
 * @returns {object} Status of the publish operation in JSON. In addition to the `pushedContents` and `failedContents` id arrays,
 * `failed` holds one `{id, reason}` entry per content the engine rejected, where reason is one of
 * `ALREADY_EXIST`, `PARENT_NOT_FOUND`, `ACCESS_DENIED`, `INVALID` or `NOT_READY`. Keys that could not be resolved to any
 * content never reach the engine and are listed in `failedContents` only.
 */
export function publish(params: PublishContentParams): PublishContentResult {
    const keys = checkRequired(params, 'keys');

    const bean: PublishContentHandler = __.newBean<PublishContentHandler>('com.enonic.xp.lib.content.PublishContentHandler');
    bean.setKeys(keys);
    if (params.schedule) {
        bean.setContentPublishInfo(__.toScriptValue(params.schedule));
    }
    if (params.excludeDescendantsOf) {
        bean.setExcludeDescendantsOf(params.excludeDescendantsOf);
    } else if (params.excludeChildrenIds) {
        bean.setExcludeDescendantsOf(params.excludeChildrenIds);
    }
    bean.setIncludeDependencies(__.nullOrValue(params.includeDependencies));
    bean.setMessage(__.nullOrValue(params.message));
    return __.toNativeObject(bean.execute());
}

export interface UnpublishContentParams {
    keys: string[];
}

interface UnpublishContentHandler {
    setKeys(value: string[]): void;

    execute(): string[];
}

/**
 * This function unpublishes content that had been published to the master branch.
 *
 * @example-ref examples/content/unpublish.js
 *
 * @param {object} params JSON with the parameters.
 * @param {string[]} params.keys List of all content keys(path or id) that should be unpublished.
 *
 * @returns {string[]} List with ids of the content that were unpublished.
 */
export function unpublish(params: UnpublishContentParams): string[] {
    const keys = checkRequired(params, 'keys');

    const bean: UnpublishContentHandler = __.newBean<UnpublishContentHandler>('com.enonic.xp.lib.content.UnpublishContentHandler');
    bean.setKeys(keys);
    return __.toNativeObject(bean.execute());
}


export interface ContentExistsParams {
    key: string;
}

interface ContentExistsHandler {
    setKey(value: string): void;

    execute(): boolean;
}

/**
 * Check if content exists.
 *
 * @example-ref examples/content/exists.js
 *
 * @param {object} params JSON with the parameters.
 * @param {string} params.key Path or id of the content.
 *
 * @returns {boolean} True if exist, false otherwise.
 */
export function exists(params: ContentExistsParams): boolean {
    const key = checkRequired(params, 'key');

    const bean: ContentExistsHandler = __.newBean<ContentExistsHandler>('com.enonic.xp.lib.content.ContentExistsHandler');

    bean.setKey(key);

    return __.toNativeObject(bean.execute());
}

export interface CreateMediaParams {
    name: string;
    parentPath?: string;
    focalX?: number;
    focalY?: number;
    artist?: string | string[];
    tags?: string | string[];
    caption?: string;
    altText?: string;
    copyright?: string;
    data: ByteSource;
    idGenerator?: (v: string) => string;
}

interface CreateMediaHandler {
    setName(value: string): void;

    setParentPath(value: string | null): void;

    setFocalX(value: number): void;

    setFocalY(value: number): void;

    setArtist(value: string[]): void;

    setTags(value: string[]): void;

    setCaption(value: string | null): void;

    setAltText(value: string | null): void;

    setCopyright(value: string | null): void;

    setData(value: ByteSource | null): void;

    setIdGenerator(value: IdGeneratorSupplier | null): void;

    execute<Data, Type extends string>(): Content<Data, Type>;
}

/**
 * Creates a media content.
 *
 * @example-ref examples/content/createMedia.js
 *
 * @param {object} params JSON with the parameters.
 * @param {string} params.name Name of content.
 * @param {string} [params.parentPath=/] Path to place content under.
 * @param {number} [params.focalX] Focal point for X axis (if it's an image).
 * @param {number} [params.focalY] Focal point for Y axis (if it's an image).
 * @param {string|string[]} [params.artist] Artist of the media.
 * @param {string|string[]} [params.tags] Tags of the media.
 * @param {string} [params.caption] Caption of the media.
 * @param {string} [params.altText] Alt text of the media.
 * @param {string} [params.copyright] Copyright of the media.
 * @param  params.data Data (as stream) to use.
 *
 * @returns {object} Returns the created media content.
 */
export function createMedia<Data = Record<string, unknown>, Type extends string = string>(params: CreateMediaParams): Content<Data, Type> {
    const name = checkRequired(params, 'name');

    const bean: CreateMediaHandler = __.newBean<CreateMediaHandler>('com.enonic.xp.lib.content.CreateMediaHandler');

    bean.setName(name);
    bean.setParentPath(__.nullOrValue(params.parentPath));
    bean.setData(__.nullOrValue(params.data));
    bean.setIdGenerator(__.nullOrValue(params.idGenerator));
    bean.setCaption(__.nullOrValue(params.caption));
    bean.setAltText(__.nullOrValue(params.altText));
    bean.setCopyright(__.nullOrValue(params.copyright));

    if (params.focalX != null) {
        bean.setFocalX(params.focalX);
    }
    if (params.focalY != null) {
        bean.setFocalY(params.focalY);
    }
    if (params.artist != null) {
        bean.setArtist(([] as string[]).concat(params.artist));
    }
    if (params.tags != null) {
        bean.setTags(([] as string[]).concat(params.tags));
    }

    return __.toNativeObject(bean.execute<Data, Type>());
}

export interface MoveContentParams {
    source: string;
    target: string;
}

interface MoveContentHandler {
    setSource(value: string): void;

    setTarget(value: string): void;

    execute<Data, Type extends string>(): Content<Data, Type>;
}

/**
 * Rename a content or move it to a new path.
 *
 * @example-ref examples/content/move.js
 *
 * @param {object} params JSON with the parameters.
 * @param {string} params.source Path or id of the content to be moved or renamed.
 * @param {string} params.target New path or name for the content. If the target ends in slash '/', it specifies the parent path where to be moved. Otherwise it means the new desired path or name for the content.
 *
 * @returns {object} The content that was moved or renamed.
 */
export function move<Data = Record<string, unknown>, Type extends string = string>(params: MoveContentParams): Content<Data, Type> {
    const source = checkRequired(params, 'source');
    const target = checkRequired(params, 'target');

    const bean: MoveContentHandler = __.newBean<MoveContentHandler>('com.enonic.xp.lib.content.MoveContentHandler');

    bean.setSource(source);
    bean.setTarget(target);

    return __.toNativeObject(bean.execute<Data, Type>());
}

export interface ReorderContentParams {
    contentId: string;
    afterOrderKey?: string;
    beforeOrderKey?: string;
    moveBefore?: string;
    moveAfter?: string;
}

export interface SortContentParams {
    key: string;
    childOrder?: string;
    reorder?: ReorderContentParams[];
}

export interface SortContentResult<Data = Record<string, unknown>, Type extends string = string> {
    content: Content<Data, Type>;
    movedChildren: string[];
}

interface SortContentHandler {
    setKey(value: string): void;

    setChildOrder(value: string | null): void;

    setReorder(value: ScriptValue | null): void;

    execute<Data, Type extends string>(): SortContentResult<Data, Type>;
}

/**
 * Sets the ordering of a content's children, and/or moves individual children to new positions among their siblings.
 *
 * Repositioning children requires manual ordering, expressed by the `childOrder` value `'manual'`. Each `reorder` entry
 * places one child relative to its siblings using order keys - the `_orderKey` values read off the sibling contents:
 * `afterOrderKey` is the sibling directly above the drop point, `beforeOrderKey` the one directly below. Both keys place
 * the child between them. A single key places it on the specified side of that sibling. Use `moveBefore` or
 * `moveAfter` with a sibling ID to anchor to a sibling without an order key. With no anchors, the child moves to the top.
 * When `reorder` is given without `childOrder`, the children are switched to manual ordering. Switching with a
 * `reorder` starts from the current display order and resolves anchors against that order. Setting only
 * `childOrder: 'manual'` uses the children's existing keys.
 *
 * @example-ref examples/content/sort.js
 *
 * @param {object} params JSON with the parameters.
 * @param {string} params.key Path or id of the content whose children are sorted.
 * @param {string} [params.childOrder] New ordering of the children: `'manual'` for manual ordering, or an ordering expression, e.g. `'displayName ASC'`. Required unless `reorder` is given.
 * @param {object[]} [params.reorder] Children to reposition, in order. Each entry has `contentId` and optional order-key or sibling-ID anchors.
 *
 * @returns {object} `content` is the sorted content, `movedChildren` lists the ids of the repositioned children.
 */
export function sort<Data = Record<string, unknown>, Type extends string = string>(params: SortContentParams): SortContentResult<Data, Type> {
    const key = checkRequired(params, 'key');

    const bean: SortContentHandler = __.newBean<SortContentHandler>('com.enonic.xp.lib.content.SortContentHandler');

    bean.setKey(key);
    bean.setChildOrder(__.nullOrValue(params.childOrder));
    bean.setReorder(__.toScriptValue(params.reorder));

    return __.toNativeObject(bean.execute<Data, Type>());
}

export interface ArchiveContentParams {
    content: string;
}

interface ArchiveContentHandler {
    setContent(value: string): void;

    execute(): string[];
}

/**
 * Archive a content.
 *
 * @example-ref examples/content/archive.js
 *
 * @param {object} params JSON with the parameters.
 * @param {string} params.content Path or id of the content to be archived.
 *
 * @returns {string[]} List with ids of the contents that were archived.
 */
export function archive(params: ArchiveContentParams): string[] {
    const content = checkRequired(params, 'content');

    const bean: ArchiveContentHandler = __.newBean<ArchiveContentHandler>('com.enonic.xp.lib.content.ArchiveContentHandler');
    bean.setContent(content);
    return __.toNativeObject(bean.execute());
}

export interface RestoreContentParams {
    content: string;
    path?: string;
}

interface RestoreContentHandler {
    setContent(value: string): void;

    setPath(value: string | null): void;

    execute(): string[];
}

/**
 * Restore a content from the archive.
 *
 * @example-ref examples/content/restore.js
 *
 * @param {object} params JSON with the parameters.
 * @param {string} params.content Path or id of the content to be restored.
 * @param {string} [params.path] Path of parent for restored content.
 *
 * @returns {string[]} List with ids of the contents that were restored.
 */
export function restore(params: RestoreContentParams): string[] {
    const content = checkRequired(params, 'content');

    const bean: RestoreContentHandler = __.newBean<RestoreContentHandler>('com.enonic.xp.lib.content.RestoreContentHandler');
    bean.setContent(content);
    bean.setPath(__.nullOrValue(params.path));
    return __.toNativeObject(bean.execute());
}

export type Permission = 'READ' | 'CREATE' | 'MODIFY' | 'DELETE' | 'PUBLISH' | 'READ_PERMISSIONS' | 'WRITE_PERMISSIONS';

export interface AccessControlEntry {
    principal: string;
    allow?: Permission[];
    deny?: Permission[];
}

export interface ApplyPermissionsParams {
    key: string;
    scope?: 'SINGLE' | 'TREE' | 'SUBTREE';
    permissions?: AccessControlEntry[];
    addPermissions?: AccessControlEntry[];
    removePermissions?: AccessControlEntry[];
}

export type ApplyPermissionsResult = Record<string, Permissions>;

/**
 * @deprecated Never emitted by `applyPermissions`, which returns one `Permissions` object per content id.
 * Kept only so existing imports keep resolving.
 */
export interface BranchResult {
    branch: string;
    permissions: AccessControlEntry[];
}

export interface Permissions {
    permissions?: AccessControlEntry[];
}

interface ApplyPermissionsHandler {
    setKey(value: string): void;

    setScope(value: string): void;

    setPermissions(value: ScriptValue | null): void;

    setAddPermissions(value: ScriptValue | null): void;

    setRemovePermissions(value: ScriptValue | null): void;

    execute(): ApplyPermissionsResult;
}

/**
 * Applies permissions to a content.
 *
 * @example-ref examples/content/applyPermissions.js
 *
 * @param {object} params JSON parameters.
 * @param {string} params.key Path or id of the content.
 * @param {string} [params.scope] Scope of operation. Possible values are 'SINGLE', 'TREE' or 'SUBTREE'. Default is 'SINGLE'.
 * @param {array} [params.permissions] Array of permissions. Cannot be used together with addPermissions and removePermissions.
 * @param {string} params.permissions.principal Principal key.
 * @param {array} [params.permissions.allow] Allowed permissions.
 * @param {array} [params.permissions.deny] Denied permissions.
 * @param {array} [params.addPermissions] Array of permissions to add. Cannot be used together with permissions.
 * @param {array} [params.removePermissions] Array of permissions to remove. Cannot be used together with permissions.
 *
 * @returns {object} Result of the apply permissions operation.
 */
export function applyPermissions(params: ApplyPermissionsParams): ApplyPermissionsResult {
    const bean: ApplyPermissionsHandler = __.newBean<ApplyPermissionsHandler>('com.enonic.xp.lib.content.ApplyPermissionsHandler');

    if (params.key) {
        bean.setKey(params.key);
    }
    if (params.scope) {
        bean.setScope(params.scope);
    }
    if (params.permissions) {
        bean.setPermissions(__.toScriptValue(params.permissions));
    }
    if (params.addPermissions) {
        bean.setAddPermissions(__.toScriptValue(params.addPermissions));
    }
    if (params.removePermissions) {
        bean.setRemovePermissions(__.toScriptValue(params.removePermissions));
    }

    return __.toNativeObject(bean.execute());
}

export interface GetPermissionsParams {
    key: string;
}

interface GetPermissionsHandler {
    setKey(key: string): void;

    execute(): Permissions | null;
}

/**
 * Gets permissions on a content.
 *
 * @example-ref examples/content/getPermissions.js
 *
 * @param {object} params JSON parameters.
 * @param {string} params.key Path or id of the content.
 * @returns {object} Content permissions.
 */
export function getPermissions(params: GetPermissionsParams): Permissions | null {
    const bean: GetPermissionsHandler = __.newBean<GetPermissionsHandler>('com.enonic.xp.lib.content.GetPermissionsHandler');

    if (params.key) {
        bean.setKey(params.key);
    }
    return __.toNativeObject(bean.execute());
}

export interface Icon {
    data: ByteSource;
    mimeType: string;
    /**
     * @deprecated Not a dependable measure of when the icon last changed, and unsuitable for cache
     * invalidation. Icons are loaded from application resources, so this derives from a jar entry timestamp
     * that build tools normalize to a constant for reproducibility, from the install time of the bundle
     * providing the icon, or from the time the icon happened to be read.
     */
    modifiedTime: string;
}

/**
 * @typedef ContentType
 * @type Object
 * @property {string} name Name of the content type.
 * @property {string} title Title of the content type.
 * @property {string} description Description of the content type.
 * @property {string} superType Name of the super type, or null if it has no super type.
 * @property {boolean} abstract Whether or not content of this type may be instantiated.
 * @property {boolean} final Whether or not it may be used as super type of other content types.
 * @property {boolean} allowChildContent Whether or not allow creating child items on content of this type.
 * @property {string} modifiedTime Modified time of the content type. Deprecated: derives from the build
 * rather than from an edit whenever the content type comes from an application.
 * @property {object} [icon] Icon of the content type.
 * @property {object} [icon.data] Stream with the binary data for the icon.
 * @property {string} [icon.mimeType] Mime type of the icon image.
 * @property {string} [icon.modifiedTime] Modified time of the icon. Deprecated: derives from the build
 * rather than from an edit to the icon, so it must not be used for caching.
 * @property {object[]} form Form schema represented as an array of form items: Input, ItemSet, Layout, OptionSet.
 * @property {object} config Custom schema configuration for the descriptor.
 */
export interface ContentType {
    name: string;
    title: string;
    description: string;
    superType: string;
    abstract: boolean;
    final: boolean;
    allowChildContent: boolean;
    /**
     * @deprecated Not a dependable measure of when the content type last changed. Read from an application
     * resource, this derives from a jar entry timestamp that build tools normalize to a constant for
     * reproducibility; only a dynamic schema stored in a repository node carries a genuine time, and the two
     * cannot be told apart here.
     */
    modifiedTime: string;
    icon?: Icon;
    form: FormItem[];
    config: Record<string, ConfigValue>;
}

interface ContentTypeHandler {
    setName(value: string): void;

    getContentType(): ContentType | null;

    getAllContentTypes(): ContentType[];
}

/**
 * Returns the properties and icon of the specified content type.
 *
 * @example-ref examples/content/getType.js
 *
 * @param {string} name Name of the content type, as 'app:name' (e.g. 'com.enonic.myapp:article').
 * @returns {ContentType} The content type object if found, or null otherwise. See ContentType type definition below.
 */
export function getType(name: string): ContentType | null {
    const bean: ContentTypeHandler = __.newBean<ContentTypeHandler>('com.enonic.xp.lib.content.ContentTypeHandler');
    bean.setName(__.nullOrValue(name));
    return __.toNativeObject(bean.getContentType());
}

/**
 * Returns the list of all the content types currently registered in the system.
 *
 * @example-ref examples/content/getTypes.js
 *
 * @returns {ContentType[]} Array with all the content types found. See ContentType type definition below.
 */
export function getTypes(): ContentType[] {
    const bean: ContentTypeHandler = __.newBean<ContentTypeHandler>('com.enonic.xp.lib.content.ContentTypeHandler');
    return __.toNativeObject(bean.getAllContentTypes());
}

export interface GetOutboundDependenciesParams {
    key: string;
}

interface GetOutboundDependenciesHandler {
    setKey(value: string): void;

    execute(): string[];
}

/**
 * Returns outbound dependencies on a content.
 *
 * @param {object} params JSON parameters.
 * @param {string} params.key Path or id of the content.
 * @returns {string[]} List of content ids.
 */
export function getOutboundDependencies(params: GetOutboundDependenciesParams): string[] {
    const key = checkRequired(params, 'key');

    const bean: GetOutboundDependenciesHandler = __.newBean<GetOutboundDependenciesHandler>(
        'com.enonic.xp.lib.content.GetOutboundDependenciesHandler');

    bean.setKey(key);

    return __.toNativeObject(bean.execute());
}

export interface ResetInheritanceParams {
    key: string;
    projectName: string;
    inherit: ContentInheritValue[];
}

export interface ResetInheritanceHandler {
    setKey(value: string): void;

    setProjectName(value: string): void;

    setInherit(value: ContentInheritValue[]): void;

    execute(): void;
}

/** Resets dropped inherit flags back.
 *
 * @param {object} params JSON parameters.
 * @param {string} params.key Path or id of the content.
 * @param {string} params.projectName name of project with content.
 * @param {string[]} params.inherit flags to be reset.
 */
export function resetInheritance(params: ResetInheritanceParams): void {
    const key = checkRequired(params, 'key');
    const projectName = checkRequired(params, 'projectName');
    const inherit = checkRequired(params, 'inherit');

    const bean: ResetInheritanceHandler = __.newBean<ResetInheritanceHandler>('com.enonic.xp.lib.content.ResetInheritanceHandler');

    bean.setKey(key);
    bean.setProjectName(projectName);
    bean.setInherit(inherit);

    bean.execute();
}

/**
 * @deprecated Use {@link UpdateMediaParams} instead.
 */
export interface ModifyMediaParams {
    key: string;
    name: string;
    data: ByteSource;
    artist?: string | string[];
    caption?: string;
    copyright?: string;
    focalX?: number;
    focalY?: number;
    tags?: string | string[];
}

export interface UpdateMediaParams {
    key: string;
    name: string;
    data: ByteSource;
    artist?: string | string[];
    caption?: string;
    copyright?: string;
    focalX?: number;
    focalY?: number;
    tags?: string | string[];
}

/**
 * @deprecated Use {@link UpdateMediaHandler} instead.
 */
interface ModifyMediaHandler {
    setKey(value: string): void;

    setName(value: string): void;

    setData(value: ByteSource): void;

    setFocalX(value: number): void;

    setFocalY(value: number): void;

    setArtist(value: string[]): void;

    setCaption(value: string | null): void;

    setCopyright(value: string | null): void;

    setTags(value: string[]): void;

    execute<Data, Type extends string>(): Content<Data, Type>;
}

interface UpdateMediaHandler {
    setKey(value: string): void;

    setName(value: string): void;

    setData(value: ByteSource): void;

    setFocalX(value: number): void;

    setFocalY(value: number): void;

    setArtist(value: string[]): void;

    setCaption(value: string | null): void;

    setCopyright(value: string | null): void;

    setTags(value: string[]): void;

    execute<Data, Type extends string>(): Content<Data, Type>;
}

/** This function modifies a media content.
 *
 * deprecated Use {@link updateMedia} instead.
 *
 * @param {object} params JSON with the parameters.
 * @param {string} params.key Path or id to the content.
 * @param {string} params.name Name to the content.
 * @param {function} params.data Data (as stream) to use.
 * @param {string|string[]} [params.artist] Artist to the content.
 * @param {string} [params.caption] Caption to the content.
 * @param {string} [params.copyright] Copyright to the content.
 * @param {string|string[]} [params.tags] Tags to the content.
 * @param {number} [params.focalX] Focal point for X axis (if it's an image).
 * @param {number} [params.focalY] Focal point for Y axis (if it's an image).
 *
 * @returns {object} Modified content as JSON.
 */
export function modifyMedia<Data = Record<string, unknown>, Type extends string = string>(params: ModifyMediaParams): Content<Data, Type> | null {
    const data = checkRequired(params, 'data');
    checkRequiredString(params, 'key');
    checkRequiredString(params, 'name');
    checkOptionalString(params, 'caption');
    checkOptionalString(params, 'copyright');
    checkOptionalNumber(params, 'focalX');
    checkOptionalNumber(params, 'focalY');

    const {
        key,
        name,
        caption,
        copyright,
        focalX,
        focalY,
        artist = [],
        tags = [],
    } = params;

    const bean: UpdateMediaHandler = __.newBean<UpdateMediaHandler>('com.enonic.xp.lib.content.UpdateMediaHandler');

    bean.setKey(key);
    bean.setName(name);
    bean.setData(data);
    bean.setCaption(__.nullOrValue(caption));
    bean.setCopyright(__.nullOrValue(copyright));
    bean.setArtist(([] as string[]).concat(artist));
    bean.setTags(([] as string[]).concat(tags));

    if (focalX != null) {
        bean.setFocalX(focalX);
    }
    if (focalY != null) {
        bean.setFocalY(focalY);
    }

    return __.toNativeObject(bean.execute());
}

/** This function updates a media content.
 *
 * @example-ref examples/content/updateMedia.js
 *
 * @param {object} params JSON with the parameters.
 * @param {string} params.key Path or id to the content.
 * @param {string} params.name Name to the content.
 * @param {function} params.data Data (as stream) to use.
 * @param {string|string[]} [params.artist] Artist to the content.
 * @param {string} [params.caption] Caption to the content.
 * @param {string} [params.copyright] Copyright to the content.
 * @param {string|string[]} [params.tags] Tags to the content.
 * @param {number} [params.focalX] Focal point for X axis (if it's an image).
 * @param {number} [params.focalY] Focal point for Y axis (if it's an image).
 *
 * @returns {object} Modified content as JSON.
 */
export function updateMedia<Data = Record<string, unknown>, Type extends string = string>(params: UpdateMediaParams): Content<Data, Type> | null {
    const data = checkRequired(params, 'data');
    checkRequiredString(params, 'key');
    checkRequiredString(params, 'name');
    checkOptionalString(params, 'caption');
    checkOptionalString(params, 'copyright');
    checkOptionalNumber(params, 'focalX');
    checkOptionalNumber(params, 'focalY');

    const {
        key,
        name,
        caption,
        copyright,
        focalX,
        focalY,
        artist = [],
        tags = [],
    } = params;

    const bean: UpdateMediaHandler = __.newBean<UpdateMediaHandler>('com.enonic.xp.lib.content.UpdateMediaHandler');

    bean.setKey(key);
    bean.setName(name);
    bean.setData(data);
    bean.setCaption(__.nullOrValue(caption));
    bean.setCopyright(__.nullOrValue(copyright));
    bean.setArtist(([] as string[]).concat(artist));
    bean.setTags(([] as string[]).concat(tags));

    if (focalX != null) {
        bean.setFocalX(focalX);
    }
    if (focalY != null) {
        bean.setFocalY(focalY);
    }

    return __.toNativeObject(bean.execute());
}

export interface DuplicateContentParams {
    contentId: string;
    workflow?: Workflow;
    includeChildren?: boolean;
    variant?: boolean;
    parent?: string;
    name?: string;
}

export interface DuplicateContentsResult {
    contentName: string;
    sourceContentPath: string;
    duplicatedContents: string[];
}

interface DuplicateContentHandler {
    setContentId(value: string): void;

    setWorkflow(value: ScriptValue | null): void;

    setIncludeChildren(value: boolean): void;

    setVariant(value: boolean): void;

    setName(value: string): void;

    setParentPath(value: string): void;

    execute(): DuplicateContentsResult;
}

/** This function duplicates a content.
 *
 * @example-ref examples/content/duplicate.js
 *
 * @param {object} params JSON with the parameters.
 * @param {string} params.contentId Id to the content.
 * @param {object} [params.workflow] Workflow information to use. Default has state READY and empty check list.
 * @param {boolean} [params.includeChildren=true] Indicates that children contents must be duplicated, too. Default value `true`. Ignored if `variant=true`.
 * @param {boolean} [params.variant=false] Indicates that duplicated content is a variant. Default value `false`.
 * @param {string} [params.parent] Destination parent path. By default, a duplicated content will be added as a sibling of the source content.
 * @param {string} [params.name] New content name.
 *
 * @returns {object} summary about duplicated content.
 */
export function duplicate(params: DuplicateContentParams): DuplicateContentsResult {
    const contentId = checkRequired(params, 'contentId');

    const {
        workflow,
        includeChildren = true,
        variant = false,
        parent,
        name,
    } = params ?? {};

    const bean: DuplicateContentHandler = __.newBean<DuplicateContentHandler>('com.enonic.xp.lib.content.DuplicateContentHandler');

    bean.setContentId(contentId);
    bean.setWorkflow(__.toScriptValue(workflow));
    if (name != null) {
        bean.setName(name);
    }
    if (parent != null) {
        bean.setParentPath(parent);
    }
    bean.setIncludeChildren(includeChildren);
    bean.setVariant(variant);

    return __.toNativeObject(bean.execute());
}

export interface GetVersionsParams {
    key: string;
    count?: number;
    cursor?: string;
}

export interface ContentVersion {
    versionId: string;
    contentId: string;
    path: string;
    timestamp: string;
    comment?: string;
    actions?: ContentVersionAction[];
}

export interface ContentVersionAction {
    operation: string;
    /**
     * Names of the content fields the operation changed.
     */
    fields?: string[];
    /**
     * Branch the operation was performed in.
     */
    origin?: string;
    /**
     * Version id of the editorial content this version originates from.
     */
    editorial?: string;
    user: string;
    opTime: string;
}

export interface ContentVersionsResult {
    total: number;
    count: number;
    cursor: string | null;
    hits: ContentVersion[];
}

interface GetVersionsHandler {
    setKey(value: string): void;

    setCount(value: number | null): void;

    setCursor(value: string | null): void;

    execute(): ContentVersionsResult;
}

/**
 * This function returns content versions.
 *
 * @example-ref examples/content/getVersions.js
 *
 * @param {object} params JSON with the parameters.
 * @param {string} params.key Path or ID of the content.
 * @param {number} [params.count=10] Number of content versions to fetch.
 * @param {string} [params.cursor] Cursor for pagination.
 *
 * @returns {object} Content versions result.
 */
export function getVersions(params: GetVersionsParams): ContentVersionsResult {
    const key = checkRequired(params, 'key');

    const {
        count,
        cursor,
    } = params ?? {};

    const bean: GetVersionsHandler = __.newBean<GetVersionsHandler>('com.enonic.xp.lib.content.GetVersionsHandler');

    bean.setKey(key);
    bean.setCursor(__.nullOrValue(cursor));
    bean.setCount(__.nullOrValue(count));

    return __.toNativeObject(bean.execute());
}

export interface GetActiveVersionsParams {
    key: string;
    branches: string[];
}

export type ActiveContentVersions = Record<string, ContentVersion>;

interface GetActiveVersionsHandler {
    setKey(value: string): void;

    setBranches(value: string[]): void;

    execute(): ActiveContentVersions;
}

/**
 * This function returns the active content version for each specified branch.
 *
 * @example-ref examples/content/getActiveVersions.js
 *
 * @param {object} params JSON with the parameters.
 * @param {string} params.key Path or ID of the content.
 * @param {string[]} params.branches Array of branch names to get active versions for.
 *
 * @returns {object} Object with branch names as keys and content versions as values.
 */
export function getActiveVersions(params: GetActiveVersionsParams): ActiveContentVersions {
    const key = checkRequired(params, 'key');
    const branches = checkRequired(params, 'branches');

    const bean: GetActiveVersionsHandler = __.newBean<GetActiveVersionsHandler>('com.enonic.xp.lib.content.GetActiveVersionsHandler');

    bean.setKey(key);
    bean.setBranches(branches);

    return __.toNativeObject(bean.execute());
}
