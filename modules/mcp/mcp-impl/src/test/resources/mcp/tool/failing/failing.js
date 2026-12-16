exports.execute = function (args) {
    if (arguments.length !== 1) {
        throw new Error('Expected one arguments object');
    }
    var invocation = testInstance.currentInvocation();
    invocation.progress(0, 'Started');
    if (args.kind === 'returned') {
        return {
            content: [{type: 'text', text: 'Visible failure for the model'}],
            isError: true
        };
    }
    if (args.kind === 'script') {
        throw new Error('secret-js boom');
    }
    testInstance.fail(args.kind);
    return {content: []};
};
