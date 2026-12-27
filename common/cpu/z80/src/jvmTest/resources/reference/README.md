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

## ZEXDOC and ZEXALL

Frank D. Cringle's Z80 instruction set exerciser, in two versions: `zexdoc`
looks only at the documented flags, `zexall` at all of them. The checksums it
compares with came from a real Z80.

Repository: https://github.com/agn453/ZEXALL, which took them from the emulator
YAZE-AG.

Pinned commit: `8f71d418bae69a476a5a0e5c6e122c8801b8d9f4`

`zexdoc.com` and `zexall.com` are the unmodified CP/M programs, with their
assembler sources `zexdoc.z80` and `zexall.z80`. They load at $0100 and start
there, print through CP/M's function calls at $0005, and end by jumping to $0000.
`Zex.kt` runs them; they take about a minute each, so they are Gradle tasks of
their own instead of part of `jvmTest`.

SHA-256:

- `zexdoc.com`: `34923a7ed82285d3038b2d54bd64899e12173eebb61f9d07b4fc72e78af2ae8f`
- `zexall.com`: `6e2da55147a04f28d303d5da6a1e6b771557ac244653590a0f24a2d39c8537e8`
- `zexdoc.z80`: `4f7b83d5ed1b4ce34f1b6f19b996e40588e3698db9aa2e31bece377db5b91d99`
- `zexall.z80`: `495f686b3f4418d50a110ba6ae4c6d86d715506e1eb6117040bd6f1eb4e011c5`

License: GPL-2.0 or later, Copyright (C) 1994 Frank D. Cringle; see the sources
and `zex-LICENSE.txt`.
