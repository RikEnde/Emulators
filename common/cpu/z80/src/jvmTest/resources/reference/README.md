# Recorded results

Test inputs, not production code, stored here so that tests need no network
connection.

## SingleStepTests / z80

Repository: https://github.com/SingleStepTests/z80

Pinned commit: `ebe1875d48f374bcfd4b505d8eb8ee751568b5f7`

`z80-vectors.jsonl.gz` has cases from the start of each of the 1,604 files in
`v1`, one file for each opcode, prefixes included:

- all 1,000 cases of `27.json` (DAA);
- the first 200 of the 16 block instructions, `ed a0.json` to `ed bb.json`;
- the first 15 of every other file.

They are in order of file name, then upstream order: 28,005 cases. Each JSON
object is unchanged, but written compactly on one line, and the whole is
compressed with gzip with no time stamp.

The runner compares every register, including WZ and Q, with memory, the ports,
and the pins in each clock cycle. It doesn't look at `ei` and `p`, which only
matter to an interrupt after the instruction; `Z80Test` covers those.

When the CPU was written, it matched all 1,604,000 upstream cases.

SHA-256: `2c25936e30f97d9f9f8b111c5b95376fff37710ee50829e0d8ad222079bf36ea`

License: MIT, Copyright (c) 2024 SingleStepTests. See `single-step-LICENSE.txt`.
The cases come from another emulator (a corrected translation of ares), not from
a chip.
