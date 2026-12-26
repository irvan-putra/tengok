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
