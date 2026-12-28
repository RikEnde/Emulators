; SPDX-License-Identifier: BSD-3-Clause

; The Mandelbrot set in all eight of the Spectrum's colours, in 16-bit fixed
; point (4.12). Real -2.25 to 0.94, imaginary -1.18 to 1.18, 32 iterations; the
; top half is calculated and mirrored to the bottom. BREAK stops it. When it is
; done, a key goes back to BASIC.
;
; The screen has 256 x 192 pixels, but each cell of 8 x 8 has only two colours,
; ink and paper. It isn't worth the time to calculate every pixel for that, so a
; point is 2 x 2 pixels, and a cell 4 x 4 points. Outside the set, a point gets
; colour 1 + n MOD 7, where n is how many iterations it took; the numbers go from
; dark to light. Each row of cells is calculated into a buffer first. Then each
; cell gets the two colours it has most of, and a point in any other gets the
; nearest of those two.

breakkey EQU $1F54              ; ROM: no carry if BREAK is down

pixels  EQU $4000
attrs   EQU $5800

step    EQU 102                 ; From one point to the next, 0.025
left    EQU -9216               ; -2.25
top     EQU 4845                ; 1.183, which is 47.5 steps
depth   EQU 32                  ; Iterations

buffer  EQU $9000               ; 4 lines of 128 colours, each in its own page
count   EQU $9800               ; How many of a cell's points have each colour
codes   EQU $9808               ; For each colour, $FF for ink and 0 for paper

        ORG $8000
start
        LD HL,pixels            ; Clear it all to black on black
        LD DE,pixels+1
        LD BC,6911
        LD (HL),0
        LDIR
        XOR A
        OUT ($FE),A
        LD (row),A
        LD HL,top
        LD (ci),HL

; Calculate a row of cells, 4 lines, into the buffer.
cellrow LD A,buffer/256
        LD (line),A
scan    CALL breakkey
        RET NC
        LD HL,left
        LD (cr),HL
        XOR A
        LD (column),A
pixel   CALL point
        LD HL,(column)          ; H is the line
        LD (HL),A
        LD HL,(cr)
        LD DE,step
        ADD HL,DE
        LD (cr),HL
        LD HL,column
        INC (HL)
        JP P,pixel              ; Until 128
        LD HL,(ci)
        LD DE,-step
        ADD HL,DE
        LD (ci),HL
        LD HL,line
        INC (HL)
        LD A,(HL)
        CP buffer/256+4
        JR NZ,scan

        XOR A                   ; Then draw its cells
        LD (cell),A
draw    CALL drawcell
        LD HL,cell
        INC (HL)
        LD A,(HL)
        CP 32
        JR NZ,draw
        LD HL,row
        INC (HL)
        LD A,(HL)
        CP 12
        JR NZ,cellrow

        RES 5,(IY+1)            ; Forget keys pressed while drawing
wait    BIT 5,(IY+1)            ; The ROM's interrupt sets this for a new key
        JR Z,wait
        RES 5,(IY+1)
        RET

; The colour of the point cr + ci i, in A.
point   LD HL,0                 ; z = 0
        LD (zr),HL
        LD (zi),HL
        LD A,depth
        LD (left_),A
iterate LD HL,(zr)              ; ar = |zr|, ai = |zi|; escape if either is 2 or more
        CALL absolute
        LD (ar),HL
        LD A,H
        CP $20
        JR NC,escape
        LD HL,(zi)
        CALL absolute
        LD (ai),HL
        LD A,H
        CP $20
        JR NC,escape
        LD D,H                  ; zi2 = ai * ai
        LD E,L
        LD B,H
        LD C,L
        LD A,4
        CALL multiply
        LD (zi2),DE
        LD DE,(ar)              ; zr2 = ar * ar
        LD B,D
        LD C,E
        LD A,4
        CALL multiply
        LD (zr2),DE
        LD HL,(zi2)             ; Escape if zr2 + zi2 is 4 or more
        ADD HL,DE
        LD A,H
        CP $40
        JR NC,escape
        LD DE,(ar)              ; DE = 2 * ar * ai
        LD BC,(ai)
        LD A,5
        CALL multiply
        LD A,(zr+1)             ; With the sign of zr * zi
        LD HL,zi+1
        XOR (HL)
        JP P,positive
        LD HL,0
        OR A
        SBC HL,DE
        EX DE,HL
positive LD HL,(ci)             ; zi = DE + ci
        ADD HL,DE
        LD (zi),HL
        LD HL,(zr2)             ; zr = zr2 - zi2 + cr
        LD DE,(zi2)
        OR A
        SBC HL,DE
        LD DE,(cr)
        ADD HL,DE
        LD (zr),HL
        LD HL,left_
        DEC (HL)
        JP NZ,iterate
        XOR A                   ; In the set: black
        RET
escape  LD A,(left_)
        LD B,A
        LD A,depth
        SUB B
modulo  SUB 7
        JR NC,modulo
        ADD A,8
        RET

; HL = |HL|
absolute BIT 7,H
        RET Z
        XOR A
        SUB L
        LD L,A
        SBC A,A
        SUB H
        LD H,A
        RET

; DE = the high half of DE * BC, unsigned, after A shifts to the left.
multiply PUSH AF
        LD HL,0
        LD A,16
mulbit  ADD HL,HL               ; DE and HL together are the product so far, and
        RL E                    ; what is left of DE goes out on the left
        RL D
        JR NC,mulnext
        ADD HL,BC
        JR NC,mulnext
        INC DE
mulnext DEC A
        JR NZ,mulbit
        POP AF
shift   ADD HL,HL
        RL E
        RL D
        DEC A
        JR NZ,shift
        RET

; Draw a cell from the buffer, and its mirror.
drawcell
        LD HL,count             ; Count the points of each colour
        LD B,8
clear   LD (HL),0
        INC L
        DJNZ clear
        CALL cellpixels
        LD H,count/256
        LD C,4
countln LD B,4
countpx LD A,(DE)
        LD L,A
        INC (HL)
        INC E
        DJNZ countpx
        CALL nextline
        DEC C
        JR NZ,countln
        CALL most
        LD (paper),A
        CALL most
        LD (ink),A

        LD HL,codes             ; Is each colour nearer to the ink or the paper?
        LD B,0
code    LD A,(paper)
        CALL distance
        LD D,A
        LD A,(ink)
        CALL distance
        CP D
        SBC A,A                 ; $FF if the ink is nearer
        LD (HL),A
        INC L
        INC B
        BIT 3,B
        JR Z,code

        LD A,(paper)            ; The attributes, with BRIGHT
        ADD A,A
        ADD A,A
        ADD A,A
        LD HL,ink
        OR (HL)
        OR $40
        LD C,A
        LD A,(row)
        CALL attribute
        LD (HL),C
        LD A,(row)
        CALL mirror
        CALL attribute
        LD (HL),C

        LD A,(row)              ; The pixels, from the top down and from the bottom up
        CALL address
        LD (upper),HL
        LD A,(row)
        CALL mirror
        CALL address
        LD A,H
        ADD A,7
        LD H,A
        LD (lower),HL
        CALL cellpixels
        LD B,4
drawln  PUSH BC
        LD H,codes/256
        LD B,4
drawpx  LD A,(DE)
        ADD A,codes-count       ; count starts a page, so this is the low byte
        LD L,A
        LD A,(HL)
        RRA                     ; Its code, into the byte in C, for two pixels
        RL C
        RRA
        RL C
        INC E
        DJNZ drawpx
        CALL nextline
        LD HL,(upper)
        LD (HL),C
        INC H                   ; Two lines down
        LD (HL),C
        INC H
        LD (upper),HL
        LD HL,(lower)
        LD (HL),C
        DEC H                   ; Two lines up
        LD (HL),C
        DEC H
        LD (lower),HL
        POP BC
        DJNZ drawln
        RET

; DE = the cell's first point in the buffer.
cellpixels LD A,(cell)
        ADD A,A
        ADD A,A
        LD E,A
        LD D,buffer/256
        RET

; DE = the first of the next four points, from the last four's end.
nextline LD A,E
        SUB 4
        LD E,A
        INC D
        RET

; A = the colour with the highest count. It won't be chosen again.
most    LD HL,count
        LD BC,$0800             ; Eight colours; the highest count is in C
        LD E,0
mostnxt LD A,(HL)
        CP C
        JR C,mostno
        JR Z,mostno
        LD C,A
        LD E,L
mostno  INC L
        DJNZ mostnxt
        LD L,E
        LD (HL),0
        LD A,E
        RET

; A = |A - B|
distance SUB B
        RET NC
        NEG
        RET

; A = 23 - A, the row of cells as far from the bottom as A is from the top.
mirror  CPL
        ADD A,24
        RET

; HL = the attribute of the current cell in row A.
attribute LD L,A
        LD H,0
        ADD HL,HL
        ADD HL,HL
        ADD HL,HL
        ADD HL,HL
        ADD HL,HL
        LD DE,attrs
        ADD HL,DE
        LD DE,(cell)            ; D is a byte that stays 0
        ADD HL,DE
        RET

; HL = the top pixels of the current cell in row A.
address LD E,A
        AND $18                 ; Which third of the screen
        OR pixels/256
        LD H,A
        LD A,E
        AND 7
        RRCA
        RRCA
        RRCA
        LD L,A
        LD A,(cell)
        OR L
        LD L,A
        RET

row     DEFB 0                  ; Row of cells, 0 to 11
cell    DEFW 0                  ; Cell in the row, 0 to 31
column  DEFB 0                  ; Point in the line, and
line    DEFB 0                  ; the buffer's page for the line
cr      DEFW 0                  ; c, the point being tested
ci      DEFW 0
zr      DEFW 0                  ; z
zi      DEFW 0
zr2     DEFW 0                  ; Their squares
zi2     DEFW 0
ar      DEFW 0                  ; Without their signs
ai      DEFW 0
left_   DEFB 0                  ; Iterations left
paper   DEFB 0
ink     DEFB 0
upper   DEFW 0                  ; Where the next line goes, and
lower   DEFW 0                  ; its mirror
