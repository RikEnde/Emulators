# Acknowledgements

This emulator exists because many people worked out how the Archimedes behaves, and
wrote it down. This is a record of the work it relies on.

## The machine

The Acorn Archimedes was launched in 1987. Sophie Wilson designed the ARM
instruction set and Steve Furber its implementation; the ARM2, MEMC, IOC and
VIDC chips were designed at Acorn by a small team. RISC OS 3.11 (1992) is the
operating system the emulator runs.

The ARM3 put a cache on the chip with the ARM2's core, for the A540 of 1990 and
the A5000 of 1991.
The ARM250 of 1992 put the CPU, MEMC, IOC and VIDC on one chip, for the A3010,
A3020 and A4000.

## Sources

- **Acorn's data sheets** for the ARM2, MEMC1a, IOC and VIDC1a, and the
  *Archimedes Technical Reference Manual* and *RISC OS Programmer's Reference
  Manuals*: the registers, timings, the keyboard protocol and ADFS formats.
- **Acorn's *A500/R200 Technical Reference Manual***: the A540's memory map, with a
  MEMC for every 4MB, and its latch C.
- **[MAME](https://github.com/mamedev/mame)**: its Archimedes driver and its
  MEMC, IOC, VIDC, 82C711 and µPD765 devices were read as a reference for behaviour,
  such as the RAM row mirroring on 512K and 1M machines. No code was copied. Its ROM
  hashes confirmed our RISC OS 3.11 image.
- **[Arculator](https://b-em.bbcmicro.com/arculator/)**, by Sarah Walker, was
  read as a reference for the ARM250 machines: that the CPU has SWP but no
  coprocessor 15, and where the IOEB and 82C711 answer; and for the ARM3: the
  registers of its coprocessor 15 and the timing of its cache. No code was copied.
- The Philips **PCF8583** and Western Digital **WD1772** data sheets.
- **[The FPA10 data sheet](https://chrisacorns.computinghistory.org.uk/docs/GECPlessey/GECPlessey_FPA10DataSheet.pdf)**
  by GEC Plessey, and Acorn's
  **[FPA upgrade instructions](https://chrisacorns.computinghistory.org.uk/docs/Acorn/Tech/Acorn_FPA_Upgrade.pdf)**,
  both from Chris's Acorns: the floating point chip's instructions, registers and
  timing, and which machines take it.
- **FPEmulator** 4.39, which [RISC OS Open](https://www.riscosopen.org/) publishes, showed
  how the FPA10 and its support code work together, and was run beside the
  emulated chip to compare their results. No code was copied, and it isn't included.
