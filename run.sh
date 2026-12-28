#!/bin/sh
# SPDX-License-Identifier: BSD-3-Clause
#
# Run a program, tape or disc on one of the emulators: ./run.sh --help
# It picks the emulator's options from the file's extension, and leaves
# building and starting it to the run.sh in the emulator's folder.
set -eu

usage() {
    cat <<'EOF'
Usage: ./run.sh EMULATOR [FILE] [options]

Starts FILE on EMULATOR. Without FILE, just starts the emulator.

  EMULATOR             FILE
  electron             .bas .asm .bin@ADDR .uef .adf .adl .rom .elkstate
  bbc                  .bas .asm .bin@ADDR .uef .ssd .dsd .beebstate
  c64                  .bas .asm .bin@ADDR .prg .d64 .tap .c64state
  apple2               .bas .asm .bin@ADDR .dsk .do .po .nib .wav .a2state
  archimedes           .bas .asm .bin@ADDR .adf .adl .arcstate
  spectrum             .bas .asm .bin@ADDR .tap .tzx .z80 .sna .zxstate

The folder names work too, such as bbc-micro. ADDR is where machine code
loads, in hex: game.bin@1900 is the file game.bin, loaded at &1900.

Options go to the emulator, after the ones this script picks, so
--model plus1+3 replaces the Electron's plus3 for a disc. To list them:
  ./run.sh bbc --help

Examples:
  ./run.sh electron acorn-electron/programs/hello.bas
  ./run.sh bbc bbc-micro/discs/welcome.ssd --scale 2
  ./run.sh c64 commodore-64/disks/trex64.d64
EOF
}

fail() {
    echo "run.sh: $1" >&2
    exit 1
}

# The emulators run in their own folders, so paths must not depend on this one.
absolute() {
    case $1 in
        /*) printf '%s\n' "$1" ;;
        *) printf '%s\n' "$PWD/$1" ;;
    esac
}

case ${1:-} in
    "" | --help | -h) usage; exit 0 ;;
    electron | acorn-electron) folder=acorn-electron ;;
    bbc | bbc-micro) folder=bbc-micro ;;
    c64 | commodore-64) folder=commodore-64 ;;
    apple2 | appleII) folder=appleII ;;
    archimedes | acorn-archimedes) folder=acorn-archimedes ;;
    spectrum | zx-spectrum) folder=zx-spectrum ;;
    *) fail "no emulator called '$1': use electron, bbc, c64, apple2, archimedes or spectrum" ;;
esac
emulator=$1
shift

file=
case ${1:-} in
    "" | -*) ;;
    *) file=$(absolute "$1"); shift ;;
esac

# Make the paths among the options absolute, putting each back at the end.
count=$#
option=
for argument; do
    case $option in
        --rom | --roms | --tape | --run | --disc | --disc1 | --disk | --disk2 | --prg | --cartridge | \
            --printer | --state | --screenshot | --hd | --cmos) argument=$(absolute "$argument") ;;
    esac
    set -- "$@" "$argument"
    option=$argument
done
shift "$count"

if [ -n "$file" ]; then
    # In game.bin@1900 the file is game.bin; other names may hold an @.
    case $file in
        *.[Bb][Ii][Nn]@*) on_disk=${file%@*} ;;
        *) on_disk=$file ;;
    esac
    [ -f "$on_disk" ] || fail "no such file: $on_disk"
    name=${on_disk##*/}
    case $name in
        *.*) type=$(printf '%s' "${name##*.}" | tr '[:upper:]' '[:lower:]') ;;
        *) type= ;;
    esac
    [ "$type" != bin ] || [ "$file" != "$on_disk" ] ||
        fail "say where $name loads, in hex, as in $name@1900"

    # The \n are for the emulators' --type, which reads them as RETURN.
    case $folder:$type in
        *:bas | *:asm | *:bin) set -- --run "$file" "$@" ;;
        acorn-electron:uef | bbc-micro:uef | commodore-64:d64 | zx-spectrum:tap | zx-spectrum:tzx)
            set -- --run "$file" "$@"
            ;;
        acorn-electron:adf | acorn-electron:adl) set -- --model plus3 --disc "$file" --boot "$@" ;;
        acorn-electron:rom) set -- --model plus1 --cartridge "$file" "$@" ;;
        bbc-micro:ssd | bbc-micro:dsd) set -- --disc "$file" --boot "$@" ;;
        commodore-64:prg) set -- --prg "$file" "$@" ;;
        commodore-64:tap)
            set -- --tape "$file" --type 'LOAD\n' "$@"
            echo "At PRESS PLAY ON TAPE, choose Tape > Play. Type RUN when it has loaded."
            ;;
        appleII:dsk | appleII:do | appleII:po | appleII:nib) set -- --disk "$file" "$@" ;;
        appleII:wav) set -- --no-disk --tape "$file" --type 'LOAD\nRUN\n' "$@" ;;
        acorn-archimedes:adf | acorn-archimedes:adl)
            set -- --disc "$file" "$@"
            echo "The disc is in drive 0: click its icon at the bottom left of the desktop."
            ;;
        acorn-electron:elkstate | bbc-micro:beebstate | commodore-64:c64state | appleII:a2state | \
            acorn-archimedes:arcstate | zx-spectrum:zxstate | zx-spectrum:z80 | zx-spectrum:sna)
            set -- --state "$file" "$@"
            ;;
        *) fail "$emulator can't run $name: see ./run.sh --help for the files each emulator takes" ;;
    esac
fi

exec "$(dirname "$0")/$folder/run.sh" "$@"
