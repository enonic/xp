exports.filter = function (req, next) {
    req.body = 'changed';
    return next(req);
};
