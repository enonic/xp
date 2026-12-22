exports.filter = function (req, next) {
    var copy = {};
    for (var key in req) {
        copy[key] = req[key];
    }
    return next(copy);
};
