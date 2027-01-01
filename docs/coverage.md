# Coverage

The gate is `tools/coverage-gate.py` over the JaCoCo report at
`app/build/reports/jacoco/jacocoTestReport/jacocoTestReport.xml`. It requires 100% of
instructions, branches, functions and lines, with no exclusions and no ignore list, and it
refuses to let any file fall below the figure recorded in `tools/coverage-baseline.json`.

```sh
./gradlew :app:testDebugUnitTest :app:jacocoTestReport   # the whole suite, then the report
python3 tools/coverage-gate.py                        # the gate
```

The report task merges `app/build/jacoco/testDebugUnitTest.exec` with `app/build/jacoco-parts/*.exec`,
so a sharded run (`-Pshard=N`) still produces one report. That merge is only sound when every
slice is current: if you changed one test class, re-running just that class and regenerating the
report gives the right numbers for that class, but the total is then nine old slices plus one new
one. Say so when you quote it, and run the whole suite before quoting the total.

The report task refuses to run at all when it finds no exec data, or when any exec file in that set
is zero bytes. JacocoReport's own behaviour in the first case is to skip itself and leave the
previous report on disk, which reads as a green build with a stale number. A killed test
run leaves one behind, and merging it silently produces a report that looks measured but carries no
hits for the classes it was meant to cover.

`--update` rewrites the baseline, and it refuses while any measure is short of 100%: the record
only ever says what the whole suite actually reached.

## The probe rule that costs a day

A block whose every execution ends in a throw is never credited. JaCoCo puts a block's probe at
the end of the block, so a guard that only ever throws leaves its line at zero no matter how many
tests throw into it, and no fixture fixes that.

The way through is the other path: make the same block complete at least once. `ZipIndex` line
111 is the worked example. The arm `else require(inflater.finished(), "ZIP compressed data is
truncated or invalid.")` could only throw, and cutting a deflate stream short by one byte, nine
bytes or half all left it uncovered. An entry with no content carries a final empty deflate block,
so inflate returns nothing with the stream finished, the arm completes, and the line is credited.

So when a line refuses to move, ask which of the two paths through it a test could complete,
rather than writing a fifth fixture for the path that throws.

Some calls cannot be made to succeed in a JVM test at all, and then no fixture will ever credit the
line. `MediaPlayer.setDataSource(MediaDataSource)` is one: every `AudioPanel` test builds the panel
from a `Source.BytesSource`, so line 77 runs on every one of them, and it still reads as missed
because the call throws in Robolectric and the block never completes. `MidiPanel` line 299 is the
same line in the other panel. The MIDI keyboard is the other shape: `MidiOutputPort` cannot be
constructed in a test at all - `NoSuchMethodException` on its only constructor, and a shadow
constructor does not add one - so the port-opening path can never run.

The same rule explains a line that a test plainly executes and the report still shows as missed.
A statement like `return ctx.getContentResolver().openFileDescriptor(uri, "r");` or
`player.setDataSource(path);` sits at the end of its block, so its probe is placed after the call.
When the framework call throws - an unregistered provider, a media player that refuses a data
source in a test - the probe never runs and the line reads as unexecuted even though the call was
made. Source line 164 and AudioPanel line 77 are both this. The fix is a fixture that lets the
call succeed, not another test that makes it fail.

## Browser coverage

`tools/browser-coverage.cjs` measures the page in headless Chrome: the MIDI parse and the piano
roll, the Web Audio synth behind playback, the sniffed viewers, and the raw-bytes viewer. The Node
tests under `docs/tests/` cover the logic with fakes; this covers what has no fake, which is
everything that needs a browser.

```sh
node tools/browser-coverage.cjs          # writes coverage-browser.json
```

Read the figure per file. The total is not comparable across changes: V8 records coverage only for
the functions a page entered, so a drive that opens one more viewer moves every denominator in the
run. `synth.js` read 3/16 before the harness could open a MIDI file and 24/42 after, and the second
number is not "eight times better" - it is a different set of functions. Compare a file's own ratio
before and after; never compare two totals.

A missing figure means the drive did not reach the code, not that the code is unused. The harness
throws when the page never opens the MIDI view, rather than clicking nothing and publishing a green
run with the synth untested.

### How many uncovered ranges are allowed

The gate does not demand that the figure be complete. It counts the ranges no pass covered - each
file's `total` minus its `covered`, summed over the report - and holds that count to the fewest this
repository has ever recorded, the `floor` in `tools/browser-coverage-floor.json`, which may only
fall (Irvan, 31 December 2026: a gate holds the best a repository has recorded and may only rise).

- A run with more uncovered ranges than the floor fails, and prints both numbers.
- A run with fewer lowers the floor. The gate writes the new number and the workflow's last step
  commits it, so the record moves with the run that earned it.
- A run at the floor passes.

The count is ranges rather than files on purpose: a file-count floor cannot move until a whole file
is complete, and a file that gained ranges and then lost them again would leave the count unchanged
and the regression unseen. Every run prints the floor, the tolerance and this run's count together, with
`N uncovered range(s) of M across K file(s)` above them, so the count and its denominator are never
two numbers someone has to open a file to compare.

The count is judged at its floor plus a tolerance, and the tolerance is derived rather than picked:
it is the widest spread ever seen between two runs of one source, where the source is a hash of the
blobs the run measured. It applies at every source, because the jitter is the instrument's and not
the code's - V8 compiles one more nested block lazily in one run than the other - and it widens only
from a pair of runs at one source, never from a run being judged. Every run prints what it excuses
as a number and a share, and with no pair recorded yet the tolerance is zero and the line says so.

One range in this repository is known to be a V8 attribution artefact rather than unreached code -
app.js line 83, `renderDay`'s `if (!day) return;`, recorded above - and it sits inside the floor
rather than being excused out of it, because the count does not need an exclusion list to stay
honest: it only needs to fall.

## The per-function table is a hint

The gate reads the total. A per-function table from this harness is a hint, not proof: a zero can
mean the line never ran, or that the compilation which ran it was not kept by the collector. In
sahut, one of five zeros checked by hand was the second kind - the drive asserted the sentence the
line produces, and the report still read zero. Read a zero as a question to answer, never as a gap
to fill, and compare per function between two runs rather than two totals.

## The sweep across repositories: where it stands

Written 27 December 2026, for whoever picks this up next. One section per repository: the figure
per file as it stands, what the harness drives, what it does not drive, and the next concrete
step. Every figure is ranges covered/total from that repository's own harness; the ratio per file
is the thing to compare, never the total (see the traps below).

### The traps, first

**A fixture can lie for as long as the harness exists.** tengok's browser harness fed the page a
MIDI file whose track chunk declared 28 bytes over 23 bytes of track data. The page's parser
refused it, the page fell back to the raw-bytes card, no transport was rendered, and the harness's
Play click found no button and returned quietly. synth.js read 3/16 for as long as the harness had
existed: module level only, because nothing ever called into it. The fix was three lines, and the
part that matters is the second: a missing Play button now throws. A harness that cannot find the
thing it came to click must fail, not publish a figure.

**Denominators move when new code paths run.** V8 records coverage only for the functions a page
entered, so opening one more viewer moves every denominator in the run. tengok's synth.js went
3/16 to 24/42 in one change: not eight times the coverage, a different set of functions. Quote the
ratio per file, and compare a file against its own past, never two totals.

**A coverage step that throws writes no file, and a missing file reads as "not measured yet".**
Twice in one night a flow reported nothing because it failed, not because the code was unmeasured:
denting's guide-viewport called `cov.stop(p)` where `p` was out of scope, and tengok's harness
clicked a Play button that was not there. Both looked like a gap in coverage and both were a
broken harness. The check is mechanical: a flow must either write its file or fail the run. If a
figure is missing, read the run before you read the number.

**A reload throws away what the page's scripts did before it, and the collector now keeps it.**
V8 reports one entry per script and nothing for a compilation whose context is gone, so a page that
reloads itself was measured only on its last load: simak read 39/45 while its code was at 68/70.
`tools/v8-coverage.cjs` now takes snapshots the drive calls between phases and merges them by
script and range, so a range counts if any compilation ran it, and it can pause on a breakpoint so
a line that navigates away - a reload handler - is measured while it is still there. Any drive that
reloads the page needs the snapshots; a drive that never reloads is unaffected, which is why
tengok, munyuk and daya keep their figures after taking the same collector.

### sahut

Ranges 135/311 across ten files: main.js 90/197, thread.js 5/30, storage.js 12/21, stage.js 11/15,
archive.js 1/13, capabilities.js 5/11, player.js 5/10, recorder.js 3/10, boot.js 2/2,
examples.js 1/2.

Drives: a page load with a real camera-less getUserMedia path, the permission decision, the
MediaStream lifecycle, the device-gone path, MediaRecorder, and the layout.

Not driven: threads and archive. A hand run gives 135/312 rather than 135/311 - the recorder has a
timing dependency, recorded and left rather than chased.

Next: thread.js (5/30) and archive.js (1/13) are the two largest gaps and neither needs a new
capability, only more of the page driven. The harness runs in CI: `.github/workflows/browser-coverage.yml`.

### tengok

Ranges 520/808: app.js 50/79, convert.js 27/44, game-core.js 67/95, game.js 79/126,
midi-view.js 40/57, midi.js 58/104, sniffer.js 99/146, synth.js 32/52, viewers.js 30/54, zip.js 38/51.

Two passes. The first drives the page in a browser that has everything: every sniffer route, a MIDI
file dropped through the file input, the piano roll and its transport (stop the roll that opens
playing, start it again, stop it, seek), the raw-bytes viewer, the play-along game (a track picked,
the song started, keys struck while it runs, pause and resume, the final card, Play again, Restart,
Back), the ZIP sample's listing with one entry opened in memory, and the Convert card three times - a text
file saved as another encoding, an audio file saved as WAV, an image saved as another format.

The second pass is a browser without Web Audio: both AudioContext constructors are deleted before
the page's scripts load, the MIDI sample is opened and Play is pressed, and the page has to say
"This browser has no Web Audio support." and leave the transport on Play. That sentence is real and
a person meets it; nothing in the first pass could ever reach it. The two passes are merged by
script and range, so a range counts if either browser ran it - which is why every denominator moved
again when the second pass arrived.

Two traps are worth naming, both the same shape. "Start the game" opens the track picker, not the
board, so with no track picked there was no song clock, no falling note and no judging, and
game-core.js read 3/40 while eight key strikes scored nothing. And the fixture song is under a
second long: pressing Play and looking for Pause a second later finds the roll already finished and
the label back on Play, which reads exactly like a roll that will not start. It does start - the
Pause is there within 50 ms - so the transport drive polls for it and asserts on the clock moving
after a seek, not on the label.

The archive viewer's failure arms are driven too: a ZIP carrying a folder, an encrypted entry and an
entry whose checksum does not match its bytes, each of which has its own sentence in the viewer and
each of which is a file a person can be handed. The harness throws when a sentence is not the one the
viewer promises.

A second MIDI file drives the parser's real-world branches: format 1 with two tracks, running
status, a tempo, a time signature, a key signature and a program change. The first fixture is one
track and one note, so everything a file from anywhere actually uses never ran.

And the seven ways a MIDI file arrives broken - too short, wrong magic, unknown format, no tracks, a
bad SMPTE division, a missing track chunk, running status with nothing running - each asserted by the
words the person sees rather than by a function returning.

The lesson of this sitting, in one line: **a fixture that is not what a person opens tests the happy
path and calls it coverage.** The game's "Start the game" opened a picker, the ZIP sample held only
a good entry, and the MIDI fixture was one track and one note - three times in one sitting, and each
time the figure looked like a driven page.

Not driven: the rest of midi-view.js and midi.js.

Next: midi.js and midi-view.js again, then the two cards the sniffer offers that still read low.

### simak

Ranges 68/69: app.js 46/47, sw.js 20/20, data.js 2/2.

Drives: the page's controls (star a session, unstar it, open its note, close it, type in it, Day 2,
Guide, back to Day 1), the legacy card with saved state, the worker's fetch handler on a cache hit,
a cache miss that is then cached, and a non-GET; then four deploys - a new worker replacing one
whose cache is still on the device (which reloads the page once through `controllerchange`), a
deploy missing a precached asset, a deploy with no worker script, and a deploy whose `data.js` has
lost the day the tabs still offer.

The reload handler used to carry a `swReloaded` flag with a `return` branch that no browser can
reach; it removes its own listener before reloading instead, so the branch is gone. The missing-day
deploy runs as its own browser, because a worker that claims the page reloads it and takes the
guard's run with it.

One arm still reads zero: app.js line 83, `renderDay`'s `if (!day) return;`. It is a V8 attribution
artefact, recorded in the repository's own `docs/coverage.md` with the evidence - a breakpoint on
the line is hit, the block reports 1 when the coverage is taken at that pause, and 0 when it is
taken at the end of the same run.

Next: nothing on this page. The harness runs in CI: `.github/workflows/browser-coverage.yml`.

### tuju

Ranges 64/106: meter 24/45, review 40/61. Eight checks pass. The harness is tools/coverage.mjs
with a V8 client, against a build.

Next: review (40/61) - the harness reaches the tool but not its second half.

### aiq

Ranges 91/108: App.tsx 19/24, Diagrams.tsx 59/65, QuantumScene.tsx 12/15, index.tsx 1/4, with
three.js measured under SwiftShader. The harness is tools/coverage.mjs against the Vite dev
server.

The page it measures is not deployed: vanipy.com/aiq/ answers 404 and no pages workflow exists, so
the harness measures a page nobody can open. Issue #1 records that.

Next: index.tsx (1/4) and App.tsx (19/24); the deploy question is separate and belongs to Irvan.

### denting

There is no separate harness here, and there does not need to be one: `tests/browser/coverage.cjs`
switches coverage on inside the playwright flows that already drive the page, and merges what each
flow collected. Six flows call it. Five report, one does not:

  guide-flow       1249/2748
  player-timeline  1084/2564
  assistant-bridge 1062/2519
  fresh-aim        1082/2551
  score-chords     1524/2990
  guide-viewport   383/1450

Every total is two thirds vendor: `web/vendor/abcjs-basic-min.js` is 970-1195 ranges of it. Read
the ratios for `web/` and `core/` instead - app.js runs 36-46 of 80-106 depending on the flow,
core/smf.js 42-55 of 64-74, and core/handoff.js 1/4 in five of the six.

core/handoff.js was 1/4 in all six until denting b8cc447: the guide flow exported the .mid and
stopped, and the handover notes - the other half of what leaves the product - were never exported
by anything. That flow now clicks Export handover notes and reads the document, so the file is
18/35 there and the flow's own total is 1267/2774. The other five flows still report 1/4, which is
true of them.

Fixed 27 December: guide-viewport called `cov.stop(p)` after its viewport loop, where `p` is out
of scope, so it threw ReferenceError on every run and had never written a figure. It reports now.

Two traps specific to this repository: `score-chords` starts its own server on 8140 whatever base
URL it is given, so any other port gets ERR_CONNECTION_REFUSED; and the flows serve `~/denting`,
so a checkout somewhere else has to be reachable at that path.

Not driven: the five flows that do not export the handover notes, and whatever else the page
offers that no flow touches. The CI job now runs all six (`.github/workflows/browser-coverage.yml`,
denting 0c6e400, run 52022524365 passed with all six figures printed), so these are numbers the
repository reports about itself.

The workflow that runs all six is in the repository (`.github/workflows/browser-coverage.yml`,
denting 0c6e400): one job, the same order as a hand run, the checkout linked to `~/denting`, and
the six JSON files uploaded. Run 52022524365 passed and printed 1249/2743, 383/1448, 1084/2559,
1062/2515, 1082/2546 and 1524/2984 in that order - the same numerators as the local run above and
denominators up to six ranges smaller, so treat a denominator as the runner's own and compare
ratios, not the raw totals.

Next: the ratios for `web/` and `core/` in the five flows that do not export the notes, and the
page paths no flow touches at all.

### Not started, and why

pantau, sanggup, tangkai, daya, bayang: deferred by Irvan's order, not half-built. When they come
up, read each one first: pantau is Kotlin with jest and a JaCoCo gate (not Ruby), bayang is a Node
package with c8, and sanggup has an android/tools/coverage-baseline.json. tumbuh's twelve branches
and its Robolectric route belong to another agent. kokok is closed at 92 uncovered lines of 1891
covered with 230 tests green; its device-only lines wait on Irvan's answer about the emulator
route, and the question page is
https://vanipy.com/kaji/coverage-gate-device-only-lines/.

### The rest of the web repositories

These have a tools/coverage.mjs and were measured earlier in this sweep; re-run `node
tools/coverage.mjs` in each for its current figure rather than trusting a number written here:

bakat, bidik, buat, cabang, cetakan, denyut, fantasi, jumpa, kapan, kemas, masak, menit, munyuk,
naga, onda, pythonid-10-2026, saku, sambung, singgah, singkap, tagih, tindak, unggun.

Next: the same three questions as above for each - does a CI job run the harness, what does it
drive, and which file has the worst ratio. A harness checked in that no job runs is a number
someone typed into a terminal.
