# EX2 Data

Shows and records live data from a Geely EX2 (head unit IHU629G, Android 9). It only reads; no code here writes to the car.

| Value | Where it comes from | Certainty |
|---|---|---|
| Speed, steering angle, brake pedal, gear, range, 12 V, outside temperature, doors, turn signals | Car property service | Logged on real EX2 cars by the projects below |
| Which door is open, front trunk, tailgate | Car property service `0x16400B00`, else the maker's own signals `0x264020A9`, `0x2140801E`, `0x21402013` | First one confirmed on a real EX2 by Ex2-Live-3D for all six; the others are a backup from Ex2-Energia |
| Headlights | Car property service `0x21121400`, `0x21121300` | Logged on a real EX2 by Ex2-Live-3D |
| Battery %, drive mode, regen level | Car property service | Same, may differ by firmware |
| Gear, battery % | Also `0x11400400`, `0x2140A605`, `0x20061000` and `0x404000`, whichever answers | From logs of Ex2-Live-3D and Ex2-Energia |
| Average consumption | Instrument cluster `0x2140A6AA` | From Ex2-Energia, not confirmed |
| Battery kW, volts, amps, accelerator % | Shared CAN reader `@roadcast` | Needs an app that runs the reader, such as Drive Assist or Energia EX2 |
| Accelerator "raw" (shown when there is no CAN reader) | Car property `0x21408016` | Unconfirmed, unit unknown |

The brake is an on/off switch, not pressure. kWh and kWh/100 km are calculated from battery kW and speed while the app runs.

## Screens

- **Parked:** a big 3D car, with battery, range, outside temperature, paint and engine sound in a panel on the right. Drag the car to turn it. When a door, the front trunk or the tailgate opens on the real car, it opens here too: the view turns to it, and back once it is closed.
- **Driving:** gear, speed, power and the road stay on the left. Energy, Sound, Details or Signals is open on the right. The app switches by itself when you shift into or out of P, except while Signals is open.
- **Energy** keeps the last 30 km, also between drives. With a CAN reader it uses battery kW. Without one it is estimated: how far the car got on each step of the battery %, for a usable 39.4 kWh (`CarState.USABLE_KWH`).
- **Details** has "Flip steering", in case the wheel turns the wrong way on screen.

The 3D car comes from the Blender model `Untitled.blend`, reduced to what shows from outside (`assets/com/ex2/cardata/car.bin`). Its original part names look like Geely CAD data, so check you may share it before passing the app on. Pick its paint, or mix your own, next to the car when parked; the shades are matched by eye.

## Engine sound

Ten petrol presets and one EV sound you shape with sliders, played inside the cabin. The sound is generated live: a pretend engine and six-speed gearbox follow your speed and accelerator. It uses accelerator % if there is a CAN reader, else the raw pedal value, else how fast the speed rises.

It is silent without speed data, when the car is off and during calls. The EV sound is also silent in P. **Hold to rev** only works when stopped. Keep the volume low enough to hear horns, sirens and the car's own warnings.

**Signals** lists everything the car reports, latest change first. Press something in the car and watch what jumps to the top.

**Record** writes 10 rows a second to `Android/data/com.ex2.cardata/files/drive-<date>.csv`. Uninstalling the app deletes these files.

## Updating the car

The car page shows the version and an **Update** button. It reads `update.txt` in this repository, downloads `EX2-Data.apk` if that is newer, checks it and opens Android's installer. You confirm there; settings are kept. The app also looks once each time it opens, and the button turns blue when there is something new. The head unit needs internet, for example your phone's hotspot. Update while parked.

To publish a version: raise `versionCode` and `versionName` in `AndroidManifest.xml`, run the build, then commit and push `EX2-Data.apk` and `update.txt` to `main` together.

`debug.keystore`, the signing key, is deliberately not in this repository: whoever has it can make updates that the car accepts. Keep your own copy next to `build.ps1`, and a backup.

## Build

`powershell -ExecutionPolicy Bypass -File build.ps1` runs the tests and writes `EX2-Data.apk` and `update.txt`. It needs `debug.keystore`.

## To change

- Property IDs and units: `src/com/ex2/cardata/VhalDecoder.java`
- CAN signals: `CanDecoder.java`
- Screens: `AppView.java`, how the 3D car is drawn: `CarModel.java`, its shape: `car.bin`, invented demo drive: `Demo.java`
- Engine presets: `Preset.java` (run the build afterwards: `SoundTests` checks they are equally loud)
- Sound itself: `Synth.java`, gear changes: `Gearbox.java`

## Credits

Signal IDs: [Ex2-Live-3D](https://github.com/saullomiguel-lab/Ex2-Live-3D), [drive_assist](https://github.com/SuspiciousRepair/drive_assist), [Ex2-Energia](https://github.com/saullomiguel-lab/Ex2-Energia). CAN reader protocol: [roadcast](https://github.com/Timoteohss/roadcast). The code here is written from scratch; the 3D car's shape is not.
