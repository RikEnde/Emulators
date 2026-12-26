# ROM inputs

These Apple ROM images are used by the emulator and copied into its jar. They
are not covered by the project's BSD source licence.

| File | Size | Contents | Model |
|---|---|---|---|
| `apple2.rom` | 12,288 bytes | Integer BASIC and the original monitor, `$D000-$FFFF` | Apple II |
| `apple2plus.rom` | 12,288 bytes | Applesoft and the Autostart monitor, `$D000-$FFFF` | Apple II Plus |
| `apple2e.rom` | 16,384 bytes | Applesoft, the monitor and the 80-column firmware, `$C000-$FFFF` | Apple IIe |
| `apple2e-enhanced.rom` | 16,384 bytes | The same, revised for the 65C02 | Enhanced Apple IIe |
| `video.rom` | 2,048 bytes | Character generator | II and II Plus |
| `video-iie.rom` | 4,096 bytes | Character generator, with lower case | Apple IIe |
| `video-iie-enhanced.rom` | 4,096 bytes | Character generator, with MouseText | Enhanced Apple IIe |
| `disk2.rom` | 256 bytes | Disk II boot ROM (P5, 16-sector) | All |

The acquisition source of `apple2plus.rom`, `video.rom` and `disk2.rom` was not
recorded in this checkout. The others were copied from the ROM images that
Thomas Harte's Clock Signal emulator carries (`ROMImages/AppleII`):
`apple2.rom` is its `apple2o.rom`; `apple2e.rom` and `apple2e-enhanced.rom` are
the last 16 KiB of its `apple2eu.rom` and `apple2e.rom`; and `video-iie.rom` and
`video-iie-enhanced.rom` are its IIe character ROMs.

SHA-256:

```
68d9db6bb4c305d40c3fa89fa0f2d7b7f71516a9431e3138859f23bc5bddb2d1  apple2.rom
fc3e9d41e9428534a883df5aa10eb55b73ea53d2fcbb3ee4f39bed1b07a82905  apple2plus.rom
1fb812584c6633fa16b77b20915986ed1178d1e6fc07a647f7ee8d4e6ab9d40b  apple2e.rom
aab38a03ca8deabbb2f868733148c2efd6f655a59cd9c5d058ef3e0b7aa86a1a  apple2e-enhanced.rom
08f5d22230481019844492dde0a29a018cb193712a9e4a43770a3870608f28de  video.rom
ed5bdd4afa509134e85f1d020685af7ff50e279226eb869a17825b471cc1634c  video-iie.rom
52c3b87900ac939f6525402cab1ccfd8f8259290fc6df54da48fb4c98ae3ed0f  video-iie-enhanced.rom
de1e3e035878bab43d0af8fe38f5839c527e9548647036598ee6fe7ec74d2a7d  disk2.rom
```

Use `--roms DIR` to supply alternative compatible images, with the same names.
