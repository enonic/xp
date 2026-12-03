var authLib = require('/lib/xp/auth');
var t = require('/lib/xp/testing');

// BEGIN
// A controller that requires a scope for changing orders.
exports.post = function (req) {
    if (!authLib.hasScope('com.example.orders:write')) {
        return authLib.insufficientScope('com.example.orders:write');
    }
    return {status: 204};
};
// END

t.assertEquals(403, exports.post({}).status);
t.assertEquals('Bearer error="insufficient_scope", scope="com.example.orders:write"', exports.post({}).headers['WWW-Authenticate']);
