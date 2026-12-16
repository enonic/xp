exports.execute = function (args) {
    if (arguments.length !== 1) {
        throw new Error('Expected one arguments object');
    }
    var invocation = testInstance.currentInvocation();
    var supported = invocation.isProgressSupported();
    var completed = 0;

    invocation.progress(0);
    invocation.progress(0.25, 'Starting');
    invocation.progress(0.5, args.steps);

    for (var step = 1; step <= args.steps; step++) {
        completed++;
        invocation.progress(completed, args.steps, 'Step ' + completed);
    }

    return {
        content: [{type: 'text', text: 'Completed ' + completed + ' steps'}],
        structuredContent: {
            completedSteps: completed,
            progressSupported: supported
        },
        isError: false
    };
};
