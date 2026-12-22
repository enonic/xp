exports.filter = function (req, next) {
    var response = next(req);
    response.body = req.body;
    return response;
};
