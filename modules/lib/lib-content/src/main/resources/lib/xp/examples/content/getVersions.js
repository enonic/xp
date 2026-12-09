const contentLib = require('/lib/xp/content');
const assert = require('/lib/xp/testing');

// BEGIN
// Fetch first page
let result = contentLib.getVersions({
    key: 'contentid',
    count: 2
});

log.info('Total versions: %s', result.total);

// Fetch next page using cursor
if (result.cursor) {
    var nextPage = contentLib.getVersions({
        key: 'contentid',
        count: 2,
        cursor: result.cursor
    });
}
// END

let expected = {
    'total': 5,
    'count': 2,
    'cursor': 'eyJ0cyI6MTcwNDA2NzIwMDAwMCwiaWQiOiJ2ZXJzaW9uMiJ9',
    'hits': [
        {
            'versionId': 'version1',
            'contentId': 'contentid',
            'path': '/my-content',
            'timestamp': '2024-01-01T00:00:00Z',
            'actions': [
                {
                    'operation': 'content.publish',
                    'editorial': 'editorial-version',
                    'user': 'user:system:admin',
                    'opTime': '2024-01-01T00:00:00Z'
                }
            ]
        },
        {
            'versionId': 'version2',
            'contentId': 'contentid',
            'path': '/my-content',
            'timestamp': '2023-12-01T00:00:00Z',
            'actions': [
                {
                    'operation': 'content.update',
                    'fields': ['displayName', 'data'],
                    'user': 'user:system:admin',
                    'opTime': '2023-12-01T00:00:00Z'
                }
            ]
        }
    ]
};

assert.assertJsonEquals(expected, result);
