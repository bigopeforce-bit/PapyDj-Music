# License and compliance notes for the master-prompt upgrade

This document records the license position of the reference projects listed in
the master build prompt and confirms that no reference source code was copied
into PapyDj-Music.

## Project license

PapyDj-Music is licensed under the GNU General Public License v3.0 (see the
top-level `LICENSE`). The base project began as a fork of Convx, an Android
music player originally built on an open-source GPL-3.0 player; the fork has
been independently developed and substantially modified. See `NOTICE`.

## Reference projects

| Reference | Upstream license | Compatibility | Code copied? |
| --- | --- | --- | --- |
| FireTheDJ (https://github.com/suryablaze02-byte/FireTheDJ) | GPL-3.0 | Compatible with GPL-3.0 | No — architecture studied, features re-implemented independently |
| DJ Sugar (https://github.com/winnerspiros/djsugar) | Mixxx 2.7-alpha, GPL-2.0-or-later | Not directly compatible; no code copied | No — architecture studied, features re-implemented independently |
| Stem separation (Demucs path) | Demucs license (see upstream) | Optional feature | No — invoked as an external/local processing path, no copied source bundled |

## Existing third-party adaptations

See `NOTICE` for the already-documented adaptations (BitChord, Flamingo,
compose-hig, MeloX-Android, Square).

## Compliance rules followed

- No file from FireTheDJ, DJ Sugar, or Mixxx was copied into this repository.
- No GPL-2.0-only code was vendored; the project remains GPL-3.0.
- All new code added for the master-prompt requirements is original and
  written against the existing architecture.
