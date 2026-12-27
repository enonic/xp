var nodeLib = require('/lib/xp/node');
var assert = require('/lib/xp/testing');

var repo = nodeLib.connect({
    repoId: 'com.enonic.cms.default',
    branch: 'master'
});

// BEGIN
// Sort node
var result = repo.sort({
    key: 'nodeid',
    childOrder: 'field DESC'
});
// END

// BEGIN
// Node sorted
var expected = {
    node: {
        '_id': 'nodeid',
        '_name': 'my-name',
        '_path': '/my-name',
        '_childOrder': 'field DESC',
        '_indexConfig': {
            'default': {
                'decideByType': false,
                'enabled': true,
                'nGram': false,
                'fulltext': false,
                'includeInAllText': false,
                'path': false,
                'indexValueProcessors': [],
                'languages': []
            },
            'configs': [
                {
                    'path': 'displayname',
                    'config': {
                        'decideByType': false,
                        'enabled': true,
                        'nGram': true,
                        'fulltext': true,
                        'includeInAllText': true,
                        'path': false,
                        'indexValueProcessors': [],
                        'languages': []
                    }
                }
            ],
            'allText': {
                'enabled': true,
                'nGram': true,
                'fulltext': true,
                'languages': []
            }
        },
        '_permissions': [
            {
                'principal': 'role:admin',
                'allow': [
                    'READ',
                    'CREATE',
                    'MODIFY',
                    'DELETE',
                    'PUBLISH',
                    'READ_PERMISSIONS',
                    'WRITE_PERMISSIONS'
                ],
                'deny': []
            }
        ],
        '_nodeType': 'default',
        '_versionKey': 'versionkey',
        '_ts': '2010-10-10T10:10:10.100Z',
        'displayName': 'This is brand new node',
        'someData': {
            'cars': [
                'skoda',
                'tesla model x'
            ],
            'likes': 'plywood',
            'numberOfUselessGadgets': 123
        }
    },
    reorderedNodes: []
};
// END

assert.assertJsonEquals(expected, result);

// BEGIN
// Switch to manual ordering and move a child after the last sibling.
var reordered = repo.sort({
    key: 'nodeid',
    childOrder: 'manual',
    reorder: [{
        nodeId: 'child-node-id',
        moveAfter: 'last-sibling-id'
    }]
});
// END

assert.assertEquals('nodeid', reordered.node._id);
