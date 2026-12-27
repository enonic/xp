var contentLib = require('/lib/xp/content');
var assert = require('/lib/xp/testing');

// BEGIN
// Order children alphabetically by display name.
var byName = contentLib.sort({
    key: '/my-site/my-list',
    childOrder: 'displayName ASC'
});
// END

// BEGIN
// Use the children's existing order keys for manual ordering.
var manual = contentLib.sort({
    key: '/my-site/my-list',
    childOrder: 'manual'
});
// END

// BEGIN
// Move a child into the gap between two adjacent siblings.
var moved = contentLib.sort({
    key: '/my-site/my-list',
    reorder: [{
        contentId: 'b7fd8fa8-5bda-4933-a04c-a3b46bccc4fa',
        moveAfter: 'above-sibling-id',
        moveBefore: 'below-sibling-id'
    }]
});

log.info('Repositioned ' + moved.movedChildren.length + ' children');
// END

assert.assertEquals('/a/b/mycontent', byName.content._path);
assert.assertEquals('/a/b/mycontent', manual.content._path);
assert.assertEquals(1, moved.movedChildren.length);
assert.assertEquals('b7fd8fa8-5bda-4933-a04c-a3b46bccc4fa', moved.movedChildren[0]);
