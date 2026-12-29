// Real-browser coverage for the tengok page.
//
// The page's interesting code runs only in a browser: MIDI parsing and the
// piano roll, the Web Audio synthesis behind playback, and the game. A Node run
// cannot execute any of it, and jsdom has neither MIDI nor an audio graph.
//
// Chrome ships no MIDI device, so the present-device path needs a stub installed
// before the page's own scripts run; the absent-device path is then the real
// one. Autoplay is allowed so the audio graph starts without a click.
//
// The page is plain scripts under docs/, so a script's URL is its source file.
//
// Usage: node tools/browser-coverage.cjs [--out coverage-browser.json]
'use strict';

const http = require('node:http');
const fs = require('node:fs');
const path = require('node:path');
const { collect, mergeEntries } = require('./v8-coverage.cjs');

const ROOT = path.join(__dirname, '..');
const DOCS = path.join(ROOT, 'docs');
const TYPES = {
  '.js': 'text/javascript',
  '.css': 'text/css',
  '.html': 'text/html',
  '.json': 'application/json',
  '.png': 'image/png',
  '.svg': 'image/svg+xml',
  '.mid': 'audio/midi',
};

// A small valid MIDI file: one track, one note on/off, tempo and a program
// change, so the parser and the synth both have something real to chew on.
const MIDI_BYTES = [
  0x4d, 0x54, 0x68, 0x64, 0x00, 0x00, 0x00, 0x06, 0x00, 0x00, 0x00, 0x01, 0x00, 0x60,
  0x4d, 0x54, 0x72, 0x6b, 0x00, 0x00, 0x00, 0x17,
  0x00, 0xff, 0x51, 0x03, 0x07, 0xa1, 0x20,
  0x00, 0xc0, 0x00,
  0x00, 0x90, 0x3c, 0x64,
  0x83, 0x60, 0x80, 0x3c, 0x00,
  0x00, 0xff, 0x2f, 0x00,
];

// The stub the page sees as a MIDI device, installed before its scripts run.
const MIDI_STUB = `
  (() => {
    const listeners = {};
    const input = {
      id: 'stub-in',
      name: 'Stub MIDI In',
      manufacturer: 'coverage',
      state: 'connected',
      addEventListener: (type, fn) => { (listeners[type] = listeners[type] || []).push(fn); },
      removeEventListener: () => {},
    };
    const output = {
      id: 'stub-out',
      name: 'Stub MIDI Out',
      manufacturer: 'coverage',
      state: 'connected',
      send: () => {},
      clear: () => {},
      addEventListener: () => {},
      removeEventListener: () => {},
    };
    const access = {
      inputs: new Map([['stub-in', input]]),
      outputs: new Map([['stub-out', output]]),
      sysexEnabled: false,
      onstatechange: null,
      addEventListener: (type, fn) => { (listeners[type] = listeners[type] || []).push(fn); },
      removeEventListener: () => {},
    };
    Object.defineProperty(navigator, 'requestMIDIAccess', {
      configurable: true,
      value: () => Promise.resolve(access),
    });
    window.__midiStub = { input, output, access, listeners };
  })();
`;

function serve(dir) {
  const server = http.createServer((req, res) => {
    const url = decodeURIComponent(req.url.split('?')[0]);
    let file = path.join(dir, url === '/' ? 'index.html' : url);
    if (!file.startsWith(dir)) {
      res.statusCode = 403;
      return res.end('no');
    }
    if (!fs.existsSync(file) || fs.statSync(file).isDirectory()) {
      res.statusCode = 404;
      return res.end('not found');
    }
    res.setHeader('content-type', TYPES[path.extname(file)] || 'application/octet-stream');
    res.end(fs.readFileSync(file));
  });
  return new Promise((resolve) => server.listen(0, '127.0.0.1', () => resolve(server)));
}

// Feed the page a MIDI file through its own file input, then let the piano roll
// and the synth do their work.
async function drive({ cdp, sessionId, sleep }) {
  const evaluate = (expression) =>
    cdp.send('Runtime.evaluate', { expression, awaitPromise: true }, sessionId);
  await sleep(1500);
  // The sniffer decides which viewer a dropped file gets, and the MIDI fixture only ever
  // takes one of its routes. Exercise the rest the way a file drop would: magic bytes for
  // every kind it knows, then a declared MIME, then an extension, then a head that is only
  // text, and finally a head it cannot place.
  await evaluate(`(() => {
    const S = window.TengokSniffer;
    if (!S) return false;
    const b = (...v) => new Uint8Array(v);
    const zip = b(0x50, 0x4b, 0x03, 0x04);
    const png = b(0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a);
    const jpg = b(0xff, 0xd8, 0xff, 0xe0);
    const gif = b(0x47, 0x49, 0x46, 0x38, 0x39, 0x61);
    const wave = b(0x52, 0x49, 0x46, 0x46, 0, 0, 0, 0, 0x57, 0x41, 0x56, 0x45);
    const mp4 = b(0, 0, 0, 0x20, 0x66, 0x74, 0x79, 0x70, 0x69, 0x73, 0x6f, 0x6d);
    const midi = b(0x4d, 0x54, 0x68, 0x64);
    const text = b(0x23, 0x20, 0x68, 0x65, 0x6c, 0x6c, 0x6f, 0x0a, 0x74, 0x68, 0x65, 0x72, 0x65);
    const binary = b(0x00, 0x01, 0x02, 0x03, 0x04, 0x05);
    const empty = b();
    S.sniff('a.zip', '', zip);
    S.sniff('a.png', '', png);
    S.sniff('a.jpg', '', jpg);
    S.sniff('a.gif', '', gif);
    S.sniff('a.wav', '', wave);
    S.sniff('a.mp4', '', mp4);
    S.sniff('a.mid', '', midi);
    S.sniff('a.txt', '', text);
    S.sniff('a.bin', '', binary);
    S.sniff('', 'audio/midi', binary);
    S.sniff('', 'image/png', binary);
    S.sniff('', 'audio/wav', binary);
    S.sniff('', 'video/mp4', binary);
    S.sniff('', 'text/plain', binary);
    S.sniff('a.mid', '', binary);
    S.sniff('a.png', '', binary);
    S.sniff('a.txt', '', binary);
    S.sniff('a.zip', '', binary);
    S.sniff('a.m4a', '', binary);
    S.sniff('', '', empty);
    S.byMagic(zip);
    S.byMagic(binary);
    S.byMime('audio/midi');
    S.byMime('');
    S.byExtension('a.mid');
    S.byExtension('');
    S.looksLikeText(text);
    S.looksLikeText(binary);
    return true;
  })()`);
  await evaluate(`(() => {
    const input = document.getElementById('file-input');
    const bytes = new Uint8Array(${JSON.stringify(MIDI_BYTES)});
    const file = new File([bytes], 'coverage.mid', { type: 'audio/midi' });
    const dt = new DataTransfer();
    dt.items.add(file);
    input.files = dt.files;
    input.dispatchEvent(new Event('change'));
    return true;
  })()`);
  await sleep(2500);
  // Play it, so the Web Audio path runs rather than only the parse. The transport only exists
  // once the page has accepted the file and opened the MIDI view, so a missing Play button means
  // the drop did not land: fail here rather than publish a page figure with the synth untested.
  const clicked = await cdp.send('Runtime.evaluate', {
    expression: `(() => {
      const play = [...document.querySelectorAll('button')].find((b) => /play/i.test(b.textContent));
      if (!play) return 'no transport';
      play.click();
      return 'clicked';
    })()`,
    awaitPromise: true,
    returnByValue: true,
  }, sessionId).then((r) => r.result.value);
  if (clicked !== 'clicked') throw new Error('browser coverage: the MIDI view never opened (' + clicked + ')');
  await sleep(2000);
  // The transport: the roll is already playing when the view opens, so stop it, start it again and
  // stop it once more, then seek. The fixture is a two-second song, so the pause has to be caught
  // while it is there rather than looked for after a second.
  const transportSaid = await cdp.send('Runtime.evaluate', {
    expression: `(async () => {
      const btn = () => [...document.querySelectorAll('.toolbar button')].find((b) => /Play|Pause/.test(b.textContent));
      const wait = (ms) => new Promise((r) => setTimeout(r, ms));
      if (!btn()) return { error: 'no transport button' };
      if (btn().textContent.includes('Pause')) { btn().click(); await wait(300); }
      if (!btn().textContent.includes('Play')) return { error: 'the roll did not stop' };
      btn().click();
      let paused = false;
      for (let i = 0; i < 10 && !paused; i += 1) {
        await wait(50);
        paused = !!btn() && btn().textContent.includes('Pause');
      }
      if (!paused) return { error: 'pressing Play never started the roll' };
      btn().click();
      await wait(200);
      const seek = document.querySelector('input.seek');
      if (!seek) return { error: 'no seek slider' };
      seek.value = String(Math.floor(Number(seek.max) / 2));
      seek.dispatchEvent(new Event('change'));
      await wait(200);
      const clock = [...document.querySelectorAll('.toolbar .muted')].map((e) => e.textContent.trim()).join('');
      return { clock, label: btn().textContent.trim() };
    })()`,
    awaitPromise: true,
    returnByValue: true,
  }, sessionId).then((r) => r.result.value);
  if (transportSaid.error) throw new Error('browser coverage: ' + transportSaid.error);
  if (/^0:00 /.test(transportSaid.clock))
    throw new Error('browser coverage: seeking left the clock at ' + JSON.stringify(transportSaid.clock));

  // A second MIDI file, and a harder one: format 1 with two tracks, running status, a tempo, a time
  // signature, a key signature and a program change. The first fixture is one track and one note, so
  // the parser's other branches - the ones a real file from anywhere uses - never ran.
  const richerMidi = 'TVRoZAAAAAYAAQACAGBNVHJrAAAAKwD/UQMHoSAA/1gEBAIYCAD/WQIAAQDAAACQPGRgPAAAkEBQYIBAAAD/LwBNVHJrAAAADACRMEAwgTAAAP8vAA==';
  const droppedRicher = await cdp.send('Runtime.evaluate', {
    expression: `(() => {
      const input = document.getElementById('file-input');
      if (!input) return 'no file input';
      const raw = atob(${JSON.stringify(richerMidi)});
      const bytes = new Uint8Array(raw.length);
      for (let i = 0; i < raw.length; i += 1) bytes[i] = raw.charCodeAt(i);
      const file = new File([bytes], 'two-tracks.mid', { type: 'audio/midi' });
      const dt = new DataTransfer();
      dt.items.add(file);
      input.files = dt.files;
      input.dispatchEvent(new Event('change'));
      return 'dropped';
    })()`,
    awaitPromise: true,
    returnByValue: true,
  }, sessionId).then((r) => r.result.value);
  if (droppedRicher !== 'dropped') throw new Error('browser coverage: ' + droppedRicher);
  await sleep(1800);
  const richerSaid = await cdp.send('Runtime.evaluate', {
    expression: `[...document.querySelectorAll('.card-title, .muted')].map((e) => e.textContent.trim()).slice(0, 12).join(' | ')`,
    awaitPromise: true,
    returnByValue: true,
  }, sessionId).then((r) => r.result.value);
  if (!/2 tracks/.test(richerSaid))
    throw new Error('browser coverage: a two-track MIDI did not read as two tracks: ' + JSON.stringify(richerSaid));
  if (!/C minor|C major/.test(richerSaid))
    throw new Error('browser coverage: the key signature was not read: ' + JSON.stringify(richerSaid));

  // The play-along game is the other half of the page and nothing drove it: the MIDI view's
  // "Start the game" button hands the same song to the falling-notes game, which is where
  // game.js and game-core.js live. Strike a few keys while it runs so the judging path runs too.
  const gameStarted = await cdp.send('Runtime.evaluate', {
    expression: `(() => {
      const go = [...document.querySelectorAll('button')].find((b) => /start the game/i.test(b.textContent));
      if (!go) return 'no game button';
      go.click();
      return 'started';
    })()`,
    awaitPromise: true,
    returnByValue: true,
  }, sessionId).then((r) => r.result.value);
  if (gameStarted !== 'started') throw new Error('browser coverage: the game never started (' + gameStarted + ')');
  await sleep(1200);
  // The game screen that opens is the track picker, not the board: until a track is picked there is
  // no song clock, no falling note and no judging, which is why game-core.js sat at 3/40 while the
  // harness struck keys at a picker. Pick the first track, then start it.
  const clickButton = async (text, within = 'button') => {
    const said = await cdp.send('Runtime.evaluate', {
      expression: `(() => {
        const b = [...document.querySelectorAll(${JSON.stringify(within)})]
          .find((el) => el.textContent.includes(${JSON.stringify(text)}));
        if (!b) return 'missing';
        b.click();
        return 'clicked';
      })()`,
      awaitPromise: true,
      returnByValue: true,
    }, sessionId).then((r) => r.result.value);
    if (said !== 'clicked') {
      const seen = await cdp.send('Runtime.evaluate', {
        expression: `[...document.querySelectorAll(${JSON.stringify(within)})].map((b) => b.textContent.trim()).join(' | ')`,
        awaitPromise: true,
        returnByValue: true,
      }, sessionId).then((r) => r.result.value);
      throw new Error('browser coverage: the game has no "' + text + '" control (' + said + '); it has: ' + seen);
    }
  };
  const clickIfPresent = async (text, within = 'button') => {
    const said = await cdp.send('Runtime.evaluate', {
      expression: `(() => {
        const b = [...document.querySelectorAll(${JSON.stringify(within)})]
          .find((el) => el.textContent.includes(${JSON.stringify(text)}));
        if (!b) return false;
        b.click();
        return true;
      })()`,
      awaitPromise: true,
      returnByValue: true,
    }, sessionId).then((r) => r.result.value);
    return said === true;
  };
  await clickButton('Track 1', 'button.track-pick');
  await sleep(900);
  const boardUp = await cdp.send('Runtime.evaluate', {
    expression: `!!document.querySelector('canvas.game-canvas')`,
    awaitPromise: true,
    returnByValue: true,
  }, sessionId).then((r) => r.result.value);
  if (!boardUp) throw new Error('browser coverage: picking a track drew no game board');
  await clickButton('Start', '.toolbar button');
  await sleep(600);
  // The fixture is a handful of notes, so the song can be over before the pause: take the pause when
  // it is there, and otherwise take the resume, which is the same clock in the other direction.
  const paused = await clickIfPresent('Pause', '.toolbar button');
  await sleep(400);
  await clickIfPresent('Resume', '.toolbar button');
  await sleep(400);
  // Keys while the song runs: the judging path, the sparks and the live rank.
  await evaluate(`(() => {
    const keys = ['a','s','d','f','g','h','j','k'];
    for (const k of keys) {
      window.dispatchEvent(new KeyboardEvent('keydown', { key: k }));
      window.dispatchEvent(new KeyboardEvent('keyup', { key: k }));
    }
    return true;
  })()`);
  await sleep(1200);
  // A short song runs out: the game says so and offers the two ways on, which is the arm a person
  // reaches at the end of every song.
  const finishedSaid = await cdp.send('Runtime.evaluate', {
    expression: `(() => {
      const card = [...document.querySelectorAll('.card.final')][0];
      return card ? card.textContent.slice(0, 40) : '';
    })()`,
    awaitPromise: true,
    returnByValue: true,
  }, sessionId).then((r) => r.result.value);
  if (!finishedSaid) throw new Error('browser coverage: the song ended and the game said nothing');
  if (!/Song finished/.test(finishedSaid))
    throw new Error('browser coverage: the final card said ' + JSON.stringify(finishedSaid));
  await clickButton('Play again', '.card.final button');
  await sleep(700);
  // Restart takes the game back to its first note, and Back returns to the viewer.
  await clickButton('Restart', '.toolbar button');
  await sleep(600);
  await clickButton('Back', '.toolbar button');
  await sleep(900);

  // A file the sniffer cannot place lands on the hex viewer. Drive that on purpose: until now
  // the only reason the hex path ran was that the MIDI fixture was malformed.
  await evaluate(`(() => {
    const input = document.getElementById('file-input');
    const bytes = new Uint8Array([0x00, 0x01, 0x02, 0x03, 0x04, 0x05]);
    const file = new File([bytes], 'coverage.bin', { type: '' });
    const dt = new DataTransfer();
    dt.items.add(file);
    input.files = dt.files;
    input.dispatchEvent(new Event('change'));
    return true;
  })()`);
  await sleep(1000);

  // The archive viewer: the page's own ZIP sample, its listing, and one entry opened in memory.
  // A ZIP is the one viewer the sniffer offers that nothing opened.
  await clickButton('ZIP archive');
  await sleep(1500);
  const zipTitle = await cdp.send('Runtime.evaluate', {
    expression: `(() => {
      const t = [...document.querySelectorAll('.card-title')].map((e) => e.textContent).join(' | ');
      return t;
    })()`,
    awaitPromise: true,
    returnByValue: true,
  }, sessionId).then((r) => r.result.value);
  if (!/ZIP contents/.test(zipTitle))
    throw new Error('browser coverage: the ZIP sample opened no listing; the page says ' + JSON.stringify(zipTitle));
  const openedEntry = await cdp.send('Runtime.evaluate', {
    expression: `(() => {
      const b = [...document.querySelectorAll('button')].find((el) => el.textContent.includes('Open: '));
      if (!b) return 'no entry to open';
      b.click();
      return 'clicked';
    })()`,
    awaitPromise: true,
    returnByValue: true,
  }, sessionId).then((r) => r.result.value);
  if (openedEntry !== 'clicked')
    throw new Error('browser coverage: the ZIP listing has no entry to open (' + openedEntry + ')');
  await sleep(1500);

  // A ZIP is a file a person can be handed, and most of the ways one goes wrong have their own
  // sentence in the viewer. This one carries a folder, an encrypted entry and an entry whose
  // checksum does not match its bytes - all three things a real archive from someone else can hold.
  const brokenZip = 'UEsDBBQAAAAAAAAAAAAAAAAAAAAAAAAAAAAHAAAAZm9sZGVyL1BLAwQUAAEAAAAAAAAA5eiiXAYAAAAGAAAACgAAAGxvY2tlZC50eHRzZWNyZXRQSwMEFAAAAAAAAAAAAHhWNBIFAAAABQAAAAsAAABjb3JydXB0LnR4dGhlbGxvUEsBAhQAFAAAAAAAAAAAAAAAAAAAAAAAAAAAAAcAAAAAAAAAAAAAAAAAAAAAAGZvbGRlci9QSwECFAAUAAEAAAAAAAAA5eiiXAYAAAAGAAAACgAAAAAAAAAAAAAAAAAlAAAAbG9ja2VkLnR4dFBLAQIUABQAAAAAAAAAAAB4VjQSBQAAAAUAAAALAAAAAAAAAAAAAAAAAFMAAABjb3JydXB0LnR4dFBLBQYAAAAAAwADAKYAAACBAAAAAAA=';
  const droppedZip = await cdp.send('Runtime.evaluate', {
    expression: `(() => {
      const input = document.getElementById('file-input');
      if (!input) return 'no file input';
      const raw = atob(${JSON.stringify(brokenZip)});
      const bytes = new Uint8Array(raw.length);
      for (let i = 0; i < raw.length; i += 1) bytes[i] = raw.charCodeAt(i);
      const file = new File([bytes], 'broken.zip', { type: 'application/zip' });
      const dt = new DataTransfer();
      dt.items.add(file);
      input.files = dt.files;
      input.dispatchEvent(new Event('change'));
      return 'dropped';
    })()`,
    awaitPromise: true,
    returnByValue: true,
  }, sessionId).then((r) => r.result.value);
  if (droppedZip !== 'dropped') throw new Error('browser coverage: ' + droppedZip);
  await sleep(1500);
  const zipRows = await cdp.send('Runtime.evaluate', {
    expression: `[...document.querySelectorAll('.zip-entry')].map((r) => r.textContent.trim()).join(' | ')`,
    awaitPromise: true,
    returnByValue: true,
  }, sessionId).then((r) => r.result.value);
  if (!/folder\//.test(zipRows) || !/Folder/.test(zipRows))
    throw new Error('browser coverage: the folder entry did not read as a folder: ' + JSON.stringify(zipRows));
  const openEntry = async (name) => {
    const said = await cdp.send('Runtime.evaluate', {
      expression: `(() => {
        const b = [...document.querySelectorAll('.zip-entry button')].find((el) => el.textContent.includes(${JSON.stringify(name)}));
        if (!b) return 'no entry named ' + ${JSON.stringify(name)};
        b.click();
        return 'clicked';
      })()`,
      awaitPromise: true,
      returnByValue: true,
    }, sessionId).then((r) => r.result.value);
    if (said !== 'clicked') throw new Error('browser coverage: ' + said);
    await sleep(900);
    return cdp.send('Runtime.evaluate', {
      expression: `[...document.querySelectorAll('.zip-entry')].map((r) => r.textContent.trim()).join(' | ')`,
      awaitPromise: true,
      returnByValue: true,
    }, sessionId).then((r) => r.result.value);
  };
  const locked = await openEntry('locked.txt');
  if (!/Encrypted entries cannot be opened/.test(locked))
    throw new Error('browser coverage: an encrypted entry said ' + JSON.stringify(locked));
  const corrupt = await openEntry('corrupt.txt');
  if (!/checksum check failed/.test(corrupt))
    throw new Error('browser coverage: an entry with a bad checksum said ' + JSON.stringify(corrupt));

  // An archive with nothing in it: a real file to be handed, and the viewer has its own sentence
  // for it rather than an empty card that looks broken.
  const emptyZip = await cdp.send('Runtime.evaluate', {
    expression: `(() => {
      const input = document.getElementById('file-input');
      if (!input) return 'no file input';
      // the end-of-central-directory record alone, which is a ZIP with no entries
      const bytes = new Uint8Array([0x50, 0x4b, 0x05, 0x06, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0]);
      const file = new File([bytes], 'empty.zip', { type: 'application/zip' });
      const dt = new DataTransfer();
      dt.items.add(file);
      input.files = dt.files;
      input.dispatchEvent(new Event('change'));
      return 'dropped';
    })()`,
    awaitPromise: true,
    returnByValue: true,
  }, sessionId).then((r) => r.result.value);
  if (emptyZip !== 'dropped') throw new Error('browser coverage: ' + emptyZip);
  await sleep(1500);
  const emptySaid = await cdp.send('Runtime.evaluate', {
    expression: `(() => {
      const card = [...document.querySelectorAll('.card')].find((el) => /ZIP contents/.test(el.textContent));
      return card ? card.textContent.trim() : 'no ZIP card';
    })()`,
    awaitPromise: true,
    returnByValue: true,
  }, sessionId).then((r) => r.result.value);
  if (!/0 entries/.test(emptySaid) || !/This ZIP is empty\./.test(emptySaid))
    throw new Error('browser coverage: an empty ZIP read as ' + JSON.stringify(emptySaid));

  // An archive past the viewer's limit: a person can hand the page a big one, and it says so
  // rather than reading a third of a gigabyte into memory.
  const bigZip = await cdp.send('Runtime.evaluate', {
    expression: `(() => {
      const input = document.getElementById('file-input');
      if (!input) return 'no file input';
      const bytes = new Uint8Array(33 * 1024 * 1024);
      bytes[0] = 0x50; bytes[1] = 0x4b; bytes[2] = 0x03; bytes[3] = 0x04;
      const file = new File([bytes], 'big.zip', { type: 'application/zip' });
      const dt = new DataTransfer();
      dt.items.add(file);
      input.files = dt.files;
      input.dispatchEvent(new Event('change'));
      return 'dropped';
    })()`,
    awaitPromise: true,
    returnByValue: true,
  }, sessionId).then((r) => r.result.value);
  if (bigZip !== 'dropped') throw new Error('browser coverage: ' + bigZip);
  await sleep(1500);
  const bigSaid = await cdp.send('Runtime.evaluate', {
    expression: `(() => {
      const card = [...document.querySelectorAll('.card')].find((el) => /ZIP/.test(el.textContent));
      return card ? card.textContent.trim() : 'no ZIP card';
    })()`,
    awaitPromise: true,
    returnByValue: true,
  }, sessionId).then((r) => r.result.value);
  if (!/limited to 32 MB archives/.test(bigSaid))
    throw new Error('browser coverage: a 33 MB ZIP read as ' + JSON.stringify(bigSaid));

  // A name from before UTF-8: one byte above 127 with the UTF-8 flag clear, which the viewer reads
  // through the legacy code page. Old archives carry these, and the name has to come out readable.
  const legacyZip = await cdp.send('Runtime.evaluate', {
    expression: `(() => {
      const input = document.getElementById('file-input');
      if (!input) return 'no file input';
      const raw = atob('UEsDBBQAAAAAAAAAAACGphA2BQAAAAUAAAABAAAAgmhlbGxvUEsBAhQAFAAAAAAAAAAAAIamEDYFAAAABQAAAAEAAAAAAAAAAAAAAAAAAAAAAIJQSwUGAAAAAAEAAQAvAAAAJAAAAAAA');
      const bytes = new Uint8Array(raw.length);
      for (let i = 0; i < raw.length; i += 1) bytes[i] = raw.charCodeAt(i);
      const file = new File([bytes], 'legacy.zip', { type: 'application/zip' });
      const dt = new DataTransfer();
      dt.items.add(file);
      input.files = dt.files;
      input.dispatchEvent(new Event('change'));
      return 'dropped';
    })()`,
    awaitPromise: true,
    returnByValue: true,
  }, sessionId).then((r) => r.result.value);
  if (legacyZip !== 'dropped') throw new Error('browser coverage: ' + legacyZip);
  await sleep(1500);
  const legacyRows = await cdp.send('Runtime.evaluate', {
    expression: `[...document.querySelectorAll('.zip-entry')].map((r) => r.textContent.trim()).join(' | ')`,
    awaitPromise: true,
    returnByValue: true,
  }, sessionId).then((r) => r.result.value);
  if (!/Open: é/.test(legacyRows))
    throw new Error('browser coverage: a legacy-encoded name read as ' + JSON.stringify(legacyRows));

  // The Convert card under a viewer: a text file saved as another encoding, and an audio file saved
  // as WAV. Both are whole conversions the page offers and nothing drove.
  const convertOne = async (sample, label) => {
    await clickButton(sample);
    await sleep(1500);
    const said = await cdp.send('Runtime.evaluate', {
      expression: `(() => {
        const b = [...document.querySelectorAll('button')].find((el) => el.textContent.includes(${JSON.stringify(label)}));
        if (!b) return 'no ' + ${JSON.stringify(label)} + ' control';
        b.click();
        return 'clicked';
      })()`,
      awaitPromise: true,
      returnByValue: true,
    }, sessionId).then((r) => r.result.value);
    if (said !== 'clicked') throw new Error('browser coverage: ' + said);
    await sleep(2000);
    const status = await cdp.send('Runtime.evaluate', {
      expression: `(() => {
        const line = [...document.querySelectorAll('.card .muted')]
          .map((e) => e.textContent.trim())
          .filter((t) => /^(Saved |Could not convert)/.test(t));
        return line.join(' | ');
      })()`,
      awaitPromise: true,
      returnByValue: true,
    }, sessionId).then((r) => r.result.value);
    if (!status) throw new Error('browser coverage: ' + label + ' said nothing after the click');
    if (status.startsWith('Could not convert'))
      throw new Error('browser coverage: ' + label + ' failed: ' + status);
    return status;
  };
  await convertOne('text', 'Save as ');
  await convertOne('audio', 'Save as WAV');
  await convertOne('image', 'Save as ');
}

// A browser without Web Audio. Chrome has one, so the page's "This browser has no Web Audio
// support." card never appears in the main run: this pass removes both constructors before the
// page's scripts load, which is the only way a person meets that sentence.
const NO_AUDIO = `
  delete window.AudioContext;
  delete window.webkitAudioContext;
`;

async function driveNoAudio({ cdp, sessionId, sleep }) {
  const value = (expression) =>
    cdp.send('Runtime.evaluate', { expression, awaitPromise: true, returnByValue: true }, sessionId)
      .then((r) => r.result.value);
  await sleep(1500);
  const opened = await value(`(() => {
    const b = [...document.querySelectorAll('button')].find((el) => el.textContent.trim() === 'MIDI song');
    if (!b) return 'no MIDI sample on the page';
    b.click();
    return 'clicked';
  })()`);
  if (opened !== 'clicked') throw new Error('browser coverage: ' + opened);
  await sleep(1500);
  const played = await value(`(() => {
    const b = [...document.querySelectorAll('.toolbar button')].find((el) => /Play/.test(el.textContent));
    if (!b) return 'no Play control in the transport';
    b.click();
    return 'clicked';
  })()`);
  if (played !== 'clicked') throw new Error('browser coverage: ' + played);
  await sleep(800);
  const said = await value(`[...document.querySelectorAll('.card')].map((c) => c.textContent).join(' | ')`);
  if (!said.includes('no Web Audio support'))
    throw new Error('browser coverage: with no AudioContext the page said ' + JSON.stringify(said.slice(0, 200)));
  const label = await value(`(() => {
    const b = [...document.querySelectorAll('.toolbar button')].find((el) => /Play/.test(el.textContent));
    return b ? b.textContent.trim() : 'none';
  })()`);
  if (!label.includes('Play'))
    throw new Error('browser coverage: with no AudioContext the transport reads ' + JSON.stringify(label));
}

async function main() {
  const outIndex = process.argv.indexOf('--out');
  const outFile = outIndex > -1 ? process.argv[outIndex + 1] : path.join(ROOT, 'coverage-browser.json');
  const server = await serve(DOCS);
  const origin = `http://127.0.0.1:${server.address().port}`;
  try {
    const result = await collect({
      url: `${origin}/`,
      origin,
      settleMs: 2000,
      setup: drive,
      chromeArgs: ['--autoplay-policy=no-user-gesture-required'],
      beforeNavigate: async ({ cdp, sessionId }) => {
        await cdp.send(
          'Page.addScriptToEvaluateOnNewDocument',
          { source: MIDI_STUB },
          sessionId
        );
      },
    });

    const noAudio = await collect({
      url: `${origin}/`,
      origin,
      settleMs: 2000,
      setup: driveNoAudio,
      chromeArgs: ['--autoplay-policy=no-user-gesture-required'],
      beforeNavigate: async ({ cdp, sessionId }) => {
        await cdp.send('Page.addScriptToEvaluateOnNewDocument', { source: MIDI_STUB }, sessionId);
        await cdp.send('Page.addScriptToEvaluateOnNewDocument', { source: NO_AUDIO }, sessionId);
      },
    });
    const scripts = mergeEntries([...result.scripts, ...noAudio.scripts]);

    const files = [];
    for (const script of scripts) {
      const parsed = new URL(script.url);
      if (parsed.origin !== origin) continue;
      const file = path.join(DOCS, parsed.pathname);
      if (!fs.existsSync(file)) continue;
      let covered = 0;
      let total = 0;
      for (const fn of script.functions) {
        for (const range of fn.ranges) {
          total += 1;
          if (range.count > 0) covered += 1;
        }
      }
      files.push({ file: path.relative(ROOT, file), covered, total });
    }
    files.sort((a, b) => a.file.localeCompare(b.file));
    const covered = files.reduce((n, f) => n + f.covered, 0);
    const total = files.reduce((n, f) => n + f.total, 0);

    fs.writeFileSync(outFile, JSON.stringify({ scripts, files }, null, 1));
    console.log(`browser coverage: ${files.length} page files, ranges ${covered}/${total}`);
    for (const f of files) console.log(`  ${f.file} ${f.covered}/${f.total}`);
    if (result.consoleErrors.length) {
      console.log(`  page errors: ${result.consoleErrors.slice(0, 3).join(' | ')}`);
    }
    console.log(`  written to ${outFile}`);
    return 0;
  } finally {
    server.close();
  }
}

main().then(
  (code) => {
    process.exitCode = code;
  },
  (err) => {
    console.error(`browser coverage failed: ${err.stack || err.message}`);
    process.exitCode = 1;
  }
);
