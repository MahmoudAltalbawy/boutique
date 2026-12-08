
const assert = require('node:assert');

const currencies = require('./data/currency_conversion.json');

assert.ok(Object.keys(currencies).length > 0);

console.log('Currency service test passed!');

