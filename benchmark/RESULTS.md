# 2.0.1 against 2.1.0

Android 15 emulator (Pixel 6 profile, arm64) on an M-series Mac mini. **These are not phone numbers.**
Both builds fully compiled, 170 keys at 110 ms each, three runs of each, taken in turn: old, new, old, new.
The Mac was busy with other work (load 6 to 18), so the times wander. Middle run, with the lowest and highest in brackets.

| | 2.0.1 | 2.1.0 |
| --- | --- | --- |
| Janky frames while typing | 21.9% (19.8 to 35.3) | 1.3% (1.0 to 1.6) |
| Memory allocated per key | 72 KB (72 to 78) | 24 KB (12 to 24) |
| Main thread work per key | 5.7 ms (4.7 to 11.0) | 3.4 ms (2.9 to 4.0) |
| Letter press to text, median | 3.0 ms (2.5 to 6.4) | 3.6 ms (2.9 to 3.7) |
| Space press to text, median | 5.1 ms (3.7 to 13.3) | 3.9 ms (3.8 to 4.3) |
| Keyboard open, median | 20.4 ms (19.9 to 25.8) | 13.5 ms (13.2 to 21.1) |
| Swipe to text, median | 4.0 ms (3.2 to 9.9) | 4.5 ms (3.8 to 9.9) |
| Swipes read correctly | 38 of 48 | 45 of 48 |
| Word list load on the main thread | 29 to 77 ms | none seen |

Letters and swipes do not arrive measurably faster. The render thread does about the same work per key
(14.5 and 15.3 ms) because 2.1.0 draws more frames for its animations. The start-up profile caught only part of
the new build's start, so no total is given.
