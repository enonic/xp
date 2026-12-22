exports.filter = function (req, next) {
    var response = next({params: {a: 'changed', b: ['added', 'twice']}});
    response.body = JSON.stringify(req.params);
    return response;
};
