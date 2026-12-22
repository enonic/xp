exports.filter = function (req, next) {
    req.params.a = 'changed';
    req.params.b = 'added';
    return next(req);
};
