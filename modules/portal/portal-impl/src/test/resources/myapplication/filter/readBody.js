exports.filter = function (req, next) {
    var body = req.body;
    var response = next(req);
    response.body = body + req.body;
    return response;
};
