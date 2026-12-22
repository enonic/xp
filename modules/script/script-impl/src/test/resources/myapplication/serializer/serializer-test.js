var assert = Java.type('org.junit.jupiter.api.Assertions');

exports.testObject = function (o) {
    assert.assertEquals('{"a":1,"b":"2","c":3,"d":4}', JSON.stringify(o));
};

exports.testArray = function (o) {
    assert.assertEquals('[{"a":1,"b":2},2]', JSON.stringify(o));
};

exports.testMapValue = function (o) {
    assert.assertEquals('{"map":{"value2":true,"value1":1,"value4":{"child2":2,"child1":1},"value3":"string"},"b":2}',
        JSON.stringify(o));
};

exports.testListValue = function (o) {
    assert.assertEquals('{"root":[1,true,"string",["list1A","list1B",["list2A","list2B"]],{"mapValue":1},{"multimapValue":[1,2]}]}',
        JSON.stringify(o));
};

exports.testMultimapValue = function (o) {
    assert.assertEquals('{"multimap":{"value2":[false,true],"value1":[1,2,3],"value4":{"children":[5,6,7]},"value3":"string1"}}',
        JSON.stringify(o));
};

exports.testNumber = function (o) {
    assert.assertTrue(typeof o['longEnough'] === 'number');
    assert.assertTrue(typeof o['longAsInt'] === 'number');
    assert.assertTrue(typeof o['maxSafe'] === 'number');
    assert.assertTrue(typeof o['minSafe'] === 'number');
    assert.assertTrue(typeof o['integer'] === 'number');
    assert.assertTrue(typeof o['float'] === 'number');
    assert.assertTrue(typeof o['double'] === 'number');
    assert.assertTrue(typeof o['short'] === 'number');
    assert.assertTrue(typeof o['byte'] === 'number');

    assert.assertTrue(o['longAsInt'] === 42);
    assert.assertTrue(o['longEnough'] === 2147483648);
    assert.assertTrue(o['maxSafe'] === 9007199254740991);
    assert.assertTrue(o['minSafe'] === -9007199254740991);

    // Exact values for standard types
    assert.assertTrue(o['integer'] === 2147483647);
    assert.assertTrue(o['short'] === 32767);
    assert.assertTrue(o['byte'] === 127);

    // BigInteger, BigDecimal and integers outside the JS safe range pass through as-is (not
    // converted). The engines surface such a Java value differently - GraalJS presents a Java
    // long as a JS number - so assert the value survives, which is what passing through means.
    assert.assertEquals('9223372036854775807', String(o['maxLong']));
    assert.assertEquals('9223372036854775807', String(o['bigInteger']));
    assert.assertEquals('1.7976931348623157E+308', String(o['bigDecimal']));
};

exports.testLazyMap = function (o, loads) {
    assert.assertEquals('a,lazy,b', Object.keys(o).join(','));
    assert.assertTrue('lazy' in o);
    assert.assertTrue(o.hasOwnProperty('lazy'));
    assert.assertTrue(loads.get() === 0);

    assert.assertEquals('1', o.lazy.x);
    assert.assertTrue(loads.get() === 1);
    assert.assertTrue(o.lazy === o.lazy);
    assert.assertTrue(Object.getPrototypeOf(o.lazy) === Object.prototype);
    assert.assertTrue(Array.isArray(o.lazy.y));
    assert.assertEquals('{"a":1,"lazy":{"x":"1","y":["2","3"]},"b":2}', JSON.stringify(o));

    o.lazy.z = 'added';
    assert.assertEquals('added', o.lazy.z);

    var copy = {};
    for (var key in o) {
        copy[key] = o[key];
    }
    assert.assertTrue(copy.lazy === o.lazy);

    o.lazy = {replaced: true};
    assert.assertEquals('{"a":1,"lazy":{"replaced":true},"b":2}', JSON.stringify(o));
    assert.assertTrue(loads.get() === 1);
};

exports.testLazyMapNeverRead = function (o) {
    assert.assertEquals('a,lazy,b', Object.keys(o).join(','));

    o.lazy = 'replaced';
    assert.assertEquals('replaced', o.lazy);
    assert.assertEquals('{"a":1,"lazy":"replaced","b":2}', JSON.stringify(o));

    delete o.lazy;
    assert.assertTrue(o.lazy === undefined);
    assert.assertEquals('a,b', Object.keys(o).join(','));
};

exports.testLazyMapFailure = function (o) {
    return o.lazy;
};

exports.testLazyMapIsProducedAgainAfterFailure = function (o) {
    var failed = false;
    try {
        o.lazy;
    } catch (e) {
        failed = true;
    }
    assert.assertTrue(failed);
    assert.assertEquals('{"lazy":{"x":"1"}}', JSON.stringify(o));
};

exports.testLazyValues = function (o, loads) {
    assert.assertEquals('a,text,nothing,list,map,multimap,number,b', Object.keys(o).join(','));
    assert.assertTrue(loads.get() === 0);

    assert.assertTrue(o.text === 'hello');
    assert.assertTrue(o.text === 'hello');
    assert.assertTrue(loads.get() === 1);

    assert.assertTrue(o.nothing === undefined);
    assert.assertTrue('nothing' in o);

    assert.assertTrue(Array.isArray(o.list));
    assert.assertEquals('1,2', o.list.join(','));
    assert.assertTrue(o.list === o.list);

    assert.assertTrue(Object.getPrototypeOf(o.map) === Object.prototype);
    assert.assertEquals('{"k":"v","n":[1,2]}', JSON.stringify(o.map));
    assert.assertEquals('{"x":"1","y":["2","3"]}', JSON.stringify(o.multimap));
    assert.assertTrue(o.number === 42);

    assert.assertEquals(
        '{"a":1,"text":"hello","list":["1","2"],"map":{"k":"v","n":[1,2]},"multimap":{"x":"1","y":["2","3"]},"number":42,"b":2}',
        JSON.stringify(o));
};

exports.testUnreadMemberUntouched = function (o) {
    Object.keys(o);
    Object.getOwnPropertyDescriptor(o, 'lazy');
    return o;
};

exports.testUnreadMemberRead = function (o) {
    o.lazy;
    return o;
};

exports.testUnreadMemberAssigned = function (o) {
    o.lazy = 'assigned';
    return o;
};

exports.testUnreadMemberInherited = function (o) {
    return Object.create(o);
};

exports.testUnreadMemberImitated = function () {
    var o = {};
    var get = function () {
        return 'own';
    };
    get.unread = function () {
        return true;
    };
    Object.defineProperty(o, 'lazy', {get: get, enumerable: true, configurable: true});
    return o;
};

exports.testLazyMapInherited = function (o) {
    var child = Object.create(o);
    child.lazy = 'own';

    assert.assertEquals('own', child.lazy);
    assert.assertEquals('lazy', Object.keys(child).join(','));
    assert.assertEquals('1', o.lazy.x);

    var reader = Object.create(o);
    assert.assertTrue(reader.lazy === o.lazy);
    assert.assertEquals('', Object.keys(reader).join(','));
};
