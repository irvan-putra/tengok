# tengok release notes history

Earlier versions' notes, kept as a record. Releases do not use this file:
each release body is built from `release-notes/<version>.md` only, so no
release repeats another version's notes.

0.7.1: tap stored/deflated ZIP entries to open text, images, audio, MIDI or hex in memory. No temporary files or new permissions. Entry opening is limited to 16 MB and 100:1 compression, with CRC checks. Nested ZIPs and Android videos inside ZIP use hex; no password opening.

0.7.0 adds read-only ZIP contents: paths, sizes and encrypted-entry labels. Bounded to 32 MB and 2,000 entries; no extraction, ZIP64, split ZIPs or password opening. Archive contents are never decompressed or written. Still offline, zero Android permissions.

0.6.1 fixes re-opening a file another app shared (like a bidik recording) from the recent-files list after the one-time share access has lapsed: it now shows the same "pick the file again" card as any other lost access instead of an error with a hex offer that could only fail the same way, and tengok declares visibility of bidik's share provider so such files reach that path at all. The file itself is never touched. Still offline, still zero Android permissions.

0.6.0 plays video: mp4/mkv/webm/mov/3gp open in a real player instead of the hex view. Variable frame-rate recordings play at the speed they were recorded - each frame's own timestamp is honored, the MP4 index is found wherever the muxer wrote it (including at the end of the file behind a 64-bit mdat size), sound starts on its own offset, and silent recordings with no audio track play fine. Proven on the emulator against real Bidik screen recordings, byte-identical captures from bidik's record-check CI. Still offline, still zero Android permissions.

Game mode turns any MIDI song into falling notes you can tap on an on-screen piano or play on a USB MIDI keyboard. Velocity and human timing stay as played, with no snapping. Scores and the diagnostic log stay on the phone; sharing a crash or diagnostics is always your tap.

0.3.2 makes the on-screen piano playable on a phone: keys keep a finger-sized minimum width and the board pans by itself to keep the next notes in view; drag sideways on the keys to look around without striking. A tap still grades at the instant the finger lands. A live letter rank (D up to SSS, from accuracy plus your streak, so a miss pulls it down) shows in the lane while you play and as the final grade. The home screen keeps a recent-files list so a file opened once is one tap away: removing an entry only clears the list, the file itself is never touched, and reopening uses the access Android already granted. Still offline, still zero Android permissions.

0.4.0: every finger is heard on the game keyboard, so notes that need keys together can be struck together - chords work now. Files can also be saved in a different format from the viewer (re-encode an image, or re-encode text as UTF-8) through the normal system save picker; the original file is never modified. Still offline, still zero Android permissions.

0.3.9 finishes the glide work from 0.3.8: a board sweep now always glides all the way to its target and eases out there instead of stopping dead at the edge of the comfort zone, and a paused or interrupted sweep can never snap to its end when the song resumes.

0.3.8 polishes game feel: a struck note keeps sinking into the piano instead of vanishing on tap, the board glide sweeps smoothly to the next notes with no lurch at the start or end, and hit sparks stay in a tight column right at the border between the falling notes and the piano instead of spreading over the screen.

The built-in folder explorer lists a folder you pick once, so you can open files without leaving the app. Browsing is read-only: no delete, rename or move.
