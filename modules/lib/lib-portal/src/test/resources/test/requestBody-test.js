var assert = require('/lib/xp/testing.js');
var portal = require('/lib/xp/portal.js');

exports.getBody = function () {
    assert.assertEquals('text', portal.getBody());
    assert.assertEquals('text', portal.getBody({}));
};

exports.getBodyWithMaxSize = function () {
    assert.assertEquals('text', portal.getBody({maxSize: 2048}));
};

exports.getBody_none = function () {
    assert.assertTrue(portal.getBody() === null);
    assert.assertTrue(portal.getBody({maxSize: 2048}) === null);
};

exports.getBody_set = function () {
    assert.assertEquals('set', portal.getBody());
    assert.assertEquals('set', portal.getBody({maxSize: 1}));
};

exports.getBody_negativeMaxSize = function () {
    portal.getBody({maxSize: -1});
};
