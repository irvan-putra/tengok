// Proves the CDP collector against a real browser: a page whose script has one
// called and one uncalled function must come back with exactly that, and the
// coverage must come from Chrome rather than from a fake. Skips when no Chrome
// binary is installed, so a machine without a browser does not fail the suite.
'use strict';

const { test } = require('node:test');
const assert = require('node:assert/strict');
const http = require('node:http');
const { existsSync } = require('node:fs');
const { collect } = require('./v8-coverage.cjs');

const CHROME =
  process.env.CHROME_PATH ||
  ['/usr/bin/google-chrome', '/usr/bin/chromium', '/usr/bin/chromium-browser'].find((p) =>
    existsSync(p)
  );

const PAGE = `<!doctype html><html><body><button id="b">go</button>
<script src="app.js"></script></body></html>`;

const APP = `function used(x) { return x * 2; }
function unused(x) { return x + 1; }
document.getElementById('b').addEventListener('click', function () { used(21); });
window.__ready = true;`;

function serve() {
  const server = http.createServer((req, res) => {
    if (req.url === '/app.js') {
      res.setHeader('content-type', 'text/javascript');
      return res.end(APP);
    }
    res.setHeader('content-type', 'text/html');
    res.end(PAGE);
  });
  return new Promise((resolve) => {
    server.listen(0, '127.0.0.1', () => resolve(server));
  });
}

test('a real browser reports which functions ran', { skip: !CHROME }, async () => {
  const server = await serve();
  const port = server.address().port;
  try {
    const result = await collect({
      url: `http://127.0.0.1:${port}/`,
      setup: async ({ cdp, sessionId, sleep }) => {
        await cdp.send(
          'Runtime.evaluate',
          { expression: "document.getElementById('b').click()" },
          sessionId
        );
        await sleep(200);
      },
    });

    const scripts = result.scripts.map((s) => s.url);
    assert.equal(scripts.length, 1, `expected only the page's own script, got ${scripts}`);
    assert.ok(scripts[0].endsWith('/app.js'));

    const functions = result.scripts[0].functions;
    const byName = (name) => functions.find((f) => f.functionName === name);
    assert.ok(byName('used'), 'used() should be in the report');
    assert.ok(byName('unused'), 'unused() should be in the report');
    assert.ok(
      byName('used').ranges.some((r) => r.count > 0),
      'used() ran, so it must have a covered range'
    );
    assert.ok(
      byName('unused').ranges.every((r) => r.count === 0),
      'unused() never ran, so every range must be zero'
    );
    assert.deepEqual(result.consoleErrors, []);
  } finally {
    server.close();
  }
});
