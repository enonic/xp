exports.GET = req => ({
    status: 200,
    contentType: 'text/plain',
    body: Object.keys(req).filter(key => key === 'contentType' || key === 'body').join(',')
});

exports.POST = req => ({
    status: 200,
    contentType: 'text/plain',
    body: req.body + req.body
});

exports.PUT = req => {
    try {
        return {status: 200, contentType: 'text/plain', body: req.body};
    } catch (e) {
        return {status: 422, contentType: 'text/plain', body: 'rejected'};
    }
};

exports.DELETE = req => ({
    status: 200,
    contentType: 'text/plain',
    body: typeof req.body + ',' + ('body' in req)
});
