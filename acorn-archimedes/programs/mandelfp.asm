; Mandelfp: the Mandelbrot set in MODE 9 once more, now with floating point
; instructions, in double precision. The view and colours are mandelbrot.asm's.
; They run on every machine: without an FPA10, RISC OS's FPEmulator does each
; one in software, which is much slower.
; Run with: ./run.sh --run programs/mandelfp.asm --model A5000
;      and: ./run.sh --run programs/mandelfp.asm --model A5000 --fpa
;
; Registers in the main loop:
;   R3 Y (0-127)       R4 X (0-319)       R9 N (iterations)
;   F0 ZR    F1 ZI     F2 CR    F3 CI     F4 ZR*ZR   F5 ZI*ZI   F6 scratch
;   F7 the width of a pixel
; R0-R2 carry SWI arguments; SWIs keep the other registers.

depth   = 32          ; iterations before a point counts as in the set

.start    SWI    "OS_WriteI"+22         ; MODE 9
          SWI    "OS_WriteI"+9
          ADR    R0, cursorOff          ; VDU 23,1,0;0;0;0; hides the cursor
          MOV    R1, #10
          SWI    "OS_WriteN"

; Colours 1-15 run from deep blue to yellow: VDU 19,C,16,R,G,B.
          MOV    R3, #1
.palette  SWI    "OS_WriteI"+19
          MOV    R0, R3
          SWI    "OS_WriteC"
          SWI    "OS_WriteI"+16
          ADD    R0, R3, R3, LSL #4     ; red C*17
          SWI    "OS_WriteC"
          MUL    R0, R3, R3             ; green C*C
          SWI    "OS_WriteC"
          ADD    R0, R3, R3, LSL #4     ; blue 255-C*17
          RSB    R0, R0, #255
          SWI    "OS_WriteC"
          ADD    R3, R3, #1
          CMP    R3, #16
          BNE    palette

          SWI    "OS_ReadMonotonicTime"
          STR    R0, startTime

          LDFD   F7, width
          MOV    R3, #0                 ; Y
.row      RSB    R0, R3, #128           ; CI = (128-Y)*width
          FLTD   F3, R0
          MUFD   F3, F3, F7
          MOV    R4, #0                 ; X
.column   SUB    R0, R4, #160           ; CR = (X-160)*width - left
          FLTD   F2, R0
          MUFD   F2, F2, F7
          LDFD   F6, left
          SUFD   F2, F2, F6
          MVFD   F0, #0                 ; Z = 0
          MVFD   F1, #0
          MOV    R9, #0

.iterate  MUFD   F4, F0, F0             ; ZR*ZR
          MUFD   F5, F1, F1             ; ZI*ZI
          MUFD   F1, F0, F1             ; ZI = 2*ZR*ZI + CI
          ADFD   F1, F1, F1
          ADFD   F1, F1, F3
          SUFD   F0, F4, F5             ; ZR = ZR*ZR - ZI*ZI + CR
          ADFD   F0, F0, F2
          ADD    R9, R9, #1
          CMP    R9, #depth
          BEQ    inside
          ADFD   F6, F4, F5             ; |Z|^2 beyond 4 escapes
          CMF    F6, #4
          BLE    iterate

          MOV    R0, R9                 ; outside: colour N MOD 15 + 1
.modulo   CMP    R0, #15
          SUBGE  R0, R0, #15
          BGE    modulo
          ADD    R0, R0, #1
          B      plot
.inside   MOV    R0, #0                 ; in the set: black

.plot     SWI    "OS_WriteI"+18         ; GCOL 0,R0
          SWI    "OS_WriteI"+0
          SWI    "OS_WriteC"
          MOV    R0, #69                ; PLOT 69 (a point) above the axis...
          MOV    R1, R4, LSL #2
          MOV    R2, R3, LSL #2
          RSB    R2, R2, #1020
          SWI    "OS_Plot"
          MOV    R2, R3, LSL #2         ; ...and below it
          SWI    "OS_Plot"

          ADD    R4, R4, #1
          CMP    R4, #320
          BNE    column
          ADD    R3, R3, #1
          CMP    R3, #128
          BNE    row

; "Drawn in N seconds", in white at the top left.
          SWI    "OS_ReadMonotonicTime"
          LDR    R1, startTime
          SUB    R3, R0, R1             ; centiseconds
          SWI    "OS_WriteI"+17         ; COLOUR 15
          SWI    "OS_WriteI"+15
          SWI    "OS_WriteI"+31         ; TAB(0,0)
          SWI    "OS_WriteI"+0
          SWI    "OS_WriteI"+0
          ADR    R0, drawnIn
          SWI    "OS_Write0"
          FLTS   F0, R3                 ; to the nearest second
          MVFS   F1, #10
          MUFS   F1, F1, F1
          DVFS   F0, F0, F1
          FIX    R0, F0
          ADR    R1, number
          MOV    R2, #12
          SWI    "OS_BinaryToDecimal"   ; R2 digits at R1
          MOV    R0, R1
          MOV    R1, R2
          SWI    "OS_WriteN"
          ADR    R0, seconds
          SWI    "OS_Write0"
          SWI    "OS_ReadC"             ; wait for a key
          ADR    R0, cursorOn
          MOV    R1, #10
          SWI    "OS_WriteN"
          SWI    "OS_Exit"

.startTime  EQUD 0
.width      EQUFD 0.01                  ; of a pixel
.left       EQUFD 0.6                   ; the picture is centred on -0.6
.number     EQUD 0, 0, 0
.cursorOff  EQUB 23, 1, 0, 0, 0, 0, 0, 0, 0, 0
.cursorOn   EQUB 23, 1, 1, 0, 0, 0, 0, 0, 0, 0
.drawnIn    EQUS "Drawn in " : EQUB 0
.seconds    EQUS " seconds" : EQUB 0
