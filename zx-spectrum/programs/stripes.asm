; SPDX-License-Identifier: BSD-3-Clause

; Rainbow stripes that move through the border, until you press a key.
;
; The Spectrum has one border colour, so the program changes it while the beam
; draws the picture, once in every line. A line is 224 CPU cycles, and so is the
; loop. If the ULA holds up an OUT in the first line, the loop is in step from
; then on, as every line is the same.
;
; The loop has to start at the same moment in every frame. The ROM's interrupt
; routine doesn't always take as long, so this has its own, in mode 2. The CPU
; then finds its address in a table, at I x 256 + whatever is on the data bus.
; All 257 bytes of the table are the same, so it always finds $FDFD.

ula     EQU $FE                 ; Out: the border. In: the keyboard
colours EQU $9000               ; Starts a page, so INC L goes round
table   EQU $FE00
routine EQU $FDFD               ; The interrupt routine

        ORG $8000
start
        LD HL,colours           ; 256 stripes: each colour four times
fill    LD A,L
        RRCA
        RRCA
        AND 7
        LD (HL),A
        INC L
        JR NZ,fill

        LD HL,table             ; 257 times $FD
        LD DE,table+1
        LD BC,256
        LD (HL),routine/256
        LDIR
        LD A,$C9                ; The routine is only a RET: the frame loop has the EI
        LD (routine),A
        LD A,table/256
        DI
        LD I,A
        IM 2

frame   EI
        HALT                    ; Wait for the beam to go back to the top
        LD BC,130               ; Sixteen lines, until the border is in sight
top     DEC BC
        LD A,B
        OR C
        JR NZ,top

        LD HL,(first)           ; A stripe further than last time
        INC L
        LD (first),HL
        LD C,0                  ; 256 lines
line    LD A,(HL)               ; 7 cycles
        OUT (ula),A             ; 11
        INC L                   ; 4
        LD B,14                 ; 7
wait    DJNZ wait               ; 13 x 13 + 8
        NOP                     ; 4
        DEC C                   ; 4
        JP NZ,line              ; 10, which makes 224

        XOR A                   ; All the keys at once: 0 is down
        IN A,(ula)
        CPL
        AND $1F
        JR Z,frame

        LD A,7                  ; White again, and the ROM's interrupts
        OUT (ula),A
        LD A,$3F
        LD I,A
        IM 1
        EI
        RET

first   DEFW colours
