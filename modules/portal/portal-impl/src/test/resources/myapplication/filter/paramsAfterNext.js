exports.filter = function (req, next) {
    var response = next(req);
    response.body = JSON.stringify(req.params);
    return response;
};
