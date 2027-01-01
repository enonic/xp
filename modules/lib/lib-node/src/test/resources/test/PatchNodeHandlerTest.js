var nodeLib = require('/lib/xp/node');
var assert = require('/lib/xp/testing');

exports.editorAppliesToEachVersion = function () {
    var result = nodeLib.connect({
        repoId: 'com.enonic.cms.default',
        branch: 'draft'
    }).patch({
        key: 'a',
        branches: ['draft', 'master'],
        editor: function (node) {
            node.patched = true;
            return node;
        }
    });

    assert.assertEquals('draft', result.branchResults[0].node.text);
    assert.assertEquals('master', result.branchResults[1].node.text);
    assert.assertEquals(true, result.branchResults[0].node.patched);
    assert.assertEquals(true, result.branchResults[1].node.patched);
};
