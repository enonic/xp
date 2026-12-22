exports.GET = req => ({
    status: 200,
    contentType: 'text/plain',
    body: req.method
});

exports.POST = req => ({
    status: 200,
    contentType: 'text/plain',
    body: JSON.stringify(req.params)
});
