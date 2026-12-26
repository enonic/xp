var nodeLib = require('/lib/xp/node.js');

var repo = nodeLib.connect({
    repoId: 'com.enonic.cms.default',
    branch: 'master'
});

exports.editData = function () {
    repo.patch({
        key: 'nodeid',
        branches: ['master', 'draft'],
        editor: (node) => {
            node.displayName = 'Updated display name';
            return node;
        }
    });
};
