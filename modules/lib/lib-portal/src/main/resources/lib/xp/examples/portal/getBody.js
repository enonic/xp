var portalLib = require('/lib/xp/portal');
var assert = require('/lib/xp/testing');

// BEGIN
// Reads a request body of up to 50 MiB.
var body = portalLib.getBody({maxSize: 50 * 1024 * 1024});
var data = JSON.parse(body);
// END

assert.assertEquals('value', data.key);
