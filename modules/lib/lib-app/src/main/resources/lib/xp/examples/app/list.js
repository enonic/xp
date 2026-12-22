var appLib = require('/lib/xp/app');
var assert = require('/lib/xp/testing');

/* global log*/

// BEGIN
// List apps.
var result = appLib.list();

log.info('Listed apps: ' + result.map((app) => app.key).join(', '));

// END


assert.assertJsonEquals([
    {
        key: 'app1',
        version: '1.0.0',
        systemVersion: '1.21.3',
        minSystemVersion: '2.0.0',
        maxSystemVersion: '3.0.0',
        installedTime: '2020-09-24T10:00:00Z',
        modifiedTime: '2020-09-25T10:00:00Z',
        started: true,
        system: false,
        codeless: false,
        onThisNode: true,
        schemaWritable: true
    },
    {
        key: 'app2',
        version: '4.1.2',
        systemVersion: '1.2.33-SNAPSHOT',
        minSystemVersion: '5.3.11',
        maxSystemVersion: '3.0.6',
        installedTime: '2021-09-24T10:00:00Z',
        modifiedTime: '2021-09-25T10:00:00Z',
        started: false,
        system: true,
        codeless: false,
        onThisNode: true,
        schemaWritable: false
    }
], result);

