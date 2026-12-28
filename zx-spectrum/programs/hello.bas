REM Hello, from a source file built outside the Spectrum.
REM Lines without numbers are numbered 10, 20, 30...
BORDER 1: PAPER 1: INK 7: CLS
FOR i=2 TO 7
  PRINT TAB i*2; INK i; "Hello, ZX Spectrum"
NEXT i
GO SUB 1000
STOP
1000 PRINT '"Built with the Spectrum devkit"
BEEP .1,12: BEEP .2,16.5
RETURN
