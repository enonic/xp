import type {
    MacroContext,
    MacroController,
    MacroParams,
    Request,
    Response,
} from '../core/index';

import {
    expectAssignable,
    expectNotAssignable,
    expectType,
} from 'tsd';

declare const request: Request;

// ────────────────────────────────────────────────────────────────────────────
// Scenario: Default params
// ────────────────────────────────────────────────────────────────────────────
declare const defaultContext: MacroContext;

expectType<MacroParams>(defaultContext.params);
expectType<string | string[] | undefined>(defaultContext.params.anything);

expectAssignable<MacroContext>({
    name: 'youtube',
    body: '',
    params: {url: 'https://www.youtube.com/', tag: ['a', 'b']},
    document: '<p>[youtube url="https://www.youtube.com/" tag="a" tag="b"/]</p>',
    request,
});

expectNotAssignable<MacroContext>({
    name: 'youtube',
    body: '',
    params: {count: 1},
    document: '',
    request,
});

// ────────────────────────────────────────────────────────────────────────────
// Scenario: Typed params with optional and repeated attributes
// ────────────────────────────────────────────────────────────────────────────
interface YoutubeParams {
    url: string;
    title?: string;
    tag?: string | string[];
}

const youtubeMacro = (context: MacroContext<YoutubeParams>): Response => {
    expectType<string>(context.params.url);
    expectType<string | undefined>(context.params.title);
    expectType<string | string[] | undefined>(context.params.tag);
    return {
        body: `<iframe src="${context.params.url}" title="${context.params.title ?? ''}"></iframe>`,
    };
};

expectAssignable<Response>(youtubeMacro({
    name: 'youtube',
    body: '',
    params: {url: 'https://www.youtube.com/'},
    document: '',
    request,
}));

expectAssignable<Response>(youtubeMacro({
    name: 'youtube',
    body: '',
    params: {url: 'https://www.youtube.com/', title: 'Video', tag: ['a', 'b']},
    document: '',
    request,
}));

// ────────────────────────────────────────────────────────────────────────────
// Scenario: Params with non-string values are rejected
// ────────────────────────────────────────────────────────────────────────────
interface NumericParams {
    count: number;
}

// @ts-expect-error number is not a valid macro param value
export type NumericMacroContext = MacroContext<NumericParams>;

// ────────────────────────────────────────────────────────────────────────────
// Scenario: MacroController
// ────────────────────────────────────────────────────────────────────────────
const youtubeController: MacroController<YoutubeParams> = {
    macro: youtubeMacro,
};

expectAssignable<MacroController>({
    macro: (context: MacroContext) => ({
        body: `<div>${context.body}</div>`,
    }),
});

expectNotAssignable<MacroController>({
    get: () => ({body: ''}),
});

expectType<MacroController<YoutubeParams>>(youtubeController);
