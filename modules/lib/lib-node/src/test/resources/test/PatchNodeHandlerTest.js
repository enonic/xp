var nodeLib = require('/lib/xp/node.js');

var repo = nodeLib.connect({
    repoId: 'com.enonic.cms.default',
    branch: 'master'
});

exports.editDataAndOrderKey = function () {
    repo.patch({
        key: 'nodeid',
        branches: ['master', 'draft'],
        editor: (node) => {
            node.displayName = 'Updated display name';
            node._orderKey = '3/updated/';
            return node;
        }
    });
};
