var appLib = require('/lib/xp/app');
var assert = require('/lib/xp/testing');

/* global log*/

// BEGIN
// Get app.
var result = appLib.get({
    key: 'my_app',
});

log.info('Fetched app: ' + result.key);

// END


assert.assertJsonEquals({
    key: 'my_app',
    version: '1.0.0',
    systemVersion: '4.2.3-SNAPSHOT',
    minSystemVersion: '2.0.0',
    maxSystemVersion: '3.0.0',
    installedTime: '2020-09-24T10:00:00Z',
    modifiedTime: '2020-09-25T10:00:00Z',
    started: true,
    system: true,
    codeless: false,
    onThisNode: true,
    schemaWritable: false
}, result);

