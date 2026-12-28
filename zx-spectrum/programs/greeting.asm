; SPDX-License-Identifier: BSD-3-Clause

; Prints a line through the ROM, then returns to BASIC. A label starts its
; line, $ is hex, and ORG says where the code goes.

chanopen EQU $1601              ; Send what is printed to stream A
print   EQU $10                 ; Print the character in A; an RST

        ORG $8000               ; 32768
start
        LD A,2                  ; The top of the screen
        CALL chanopen
        LD HL,message
loop
        LD A,(HL)
        OR A                    ; A zero byte ends the message
        RET Z                   ; Back to BASIC
        RST print
        INC HL
        JR loop

message
        DEFB 22, 10, 6          ; AT 10,6
        DEFB "Hello from Z80 code", 13, 0
