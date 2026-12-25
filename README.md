<p align="center"><img src="docs/icon.png" width="96" alt="DirtCheck icon"></p>

# DirtCheck

An Android app for USB 8-in-1 soil probes. It reads moisture, temperature, conductivity (EC),
pH, nitrogen, phosphorus, potassium, salinity and TDS, and checks each one against **your own**
target ranges, for each plant and each growth stage.

## Features

- **Connects by itself:** plug the probe in and DirtCheck connects and starts reading. It picks
  up the adapter you used last, and reconnects if the probe is unplugged and plugged back in.
- **Finds the probe's settings:** if the probe doesn't answer, DirtCheck tries the common baud
  rates and addresses and saves the one that works.
- **Readings at a glance:** each reading is a tile marked *Too low*, *In range* or *Too high*
  against your target, colour coded amber, green or red. Auto refresh reads every 5 seconds.
- **Your own targets:** every plant profile has an editable min and max for each reading. Leave
  one box empty for a one-sided limit, or both for no target.
- **Plant library:** about 95 plants (vegetables, herbs, fruit and nuts, Australian natives,
  ornamentals, lawns and indoor plants) with ranges for every reading. The search copes with
  misspellings and other names (cilantro, chard, shallots and so on).
- **Growth stages:** fruiting, bulb and root crops have separate targets for Seedling, Growing,
  Flowering or bulbing or root development, and Ripening or before harvest. Pick the plant and
  the stage from two dropdowns.
- **Backups:** choose a folder once and DirtCheck backs up automatically after each change,
  with no internet access needed (see [Backups](#backups)).
- **Add plants over adb:** add your own plants to the library from a computer without reinstalling
  (see [Adding plants over adb](#adding-plants-over-adb)).
- **Works with different probes:** register map, scaling, signed values and per-reading
  calibration (multiplier and offset) are all editable, with presets for the common layouts.

## Screenshots

<table>
  <tr>
    <td align="center"><img src="docs/screenshots/main.png" width="250" alt="Main screen with reading tiles"><br>Readings against your targets</td>
    <td align="center"><img src="docs/screenshots/stages.png" width="250" alt="Growth stage dropdown"><br>Plant and growth stage</td>
    <td align="center"><img src="docs/screenshots/targets.png" width="250" alt="Target editor"><br>Editing targets per stage</td>
  </tr>
  <tr>
    <td align="center"><img src="docs/screenshots/library.png" width="250" alt="Plant library"><br>Plant library</td>
    <td align="center"><img src="docs/screenshots/plant.png" width="250" alt="Plant details"><br>A plant's ranges and stages</td>
    <td align="center"><img src="docs/screenshots/backups.png" width="250" alt="Backups screen"><br>Automatic backups</td>
  </tr>
  <tr>
    <td align="center"><img src="docs/screenshots/probe.png" width="250" alt="Probe settings"><br>Probe settings and calibration</td>
    <td></td>
    <td></td>
  </tr>
</table>

The probe was out of the soil for these, so most readings show zero.

## Hardware

Most "8-in-1" soil probes are RS485 Modbus RTU sensors sold with a USB-to-RS485 adapter.
DirtCheck talks to them through [usb-serial-for-android](https://github.com/mik3y/usb-serial-for-android),
which supports the usual adapter chips (CH340/CH341/CH9102, FTDI, CP210x and PL2303).

You need:

- An Android phone or tablet with **USB host (OTG)** support, running Android 10 or later.
- An OTG adapter or cable.
- **Separate power for the probe.** Most probes need 5–24 V DC on their power wires (usually red
  or brown, plus black). The USB adapter normally only carries the data wires, **A** and **B**
  (often yellow and blue).

If the probe doesn't answer, check its power first, then try swapping A and B.

Default settings are 4800 baud, address 1, function 3 (read holding registers), with the generic
8-in-1 register map:

| Register | Reading | Scale |
|---|---|---|
| 0x0000 | Moisture (%) | ×0.1 |
| 0x0001 | Temperature (°C, signed) | ×0.1 |
| 0x0002 | Conductivity (µS/cm) | ×1 |
| 0x0003 | pH | ×0.1 |
| 0x0004–0x0006 | N, P, K (mg/kg) | ×1 |
| 0x0007 | Salinity (mg/L) | ×1 |
| 0x0008 | TDS (mg/L), off by default | ×1 |

Many probes use 9600 baud instead. **Find probe** in the menu works this out. A JXCT-style
register layout is also built in. For anything else, edit the map in **Probe settings**.

## Using the app

1. Plug the probe in. Android asks once for permission to use the USB device. Choose
   **Always allow** so it stops asking.
2. Push the probe well into damp soil and give the readings a few seconds to settle.
3. Pick a **Plant**, and a **Stage** if that plant has stages.
4. Tap **Edit targets**, or any tile, to change the ranges.

Menu (⋮):

- **Add from plant library:** browse or search, preview the ranges, then add a plant as a profile.
- **New profile / Delete profile:** manage your own profiles.
- **Probe settings:** connection settings, register map presets, and turning readings on or off
  and calibrating them. Calibration works like this:
  shown value = probe value × multiplier + offset.
- **Find probe:** auto-detects the baud rate and address.
- **Backups:** choose the backup folder, back up now, or restore.

### About the numbers

- Every plant's ranges are written out in `library/plants.json`, so each one can be tuned on its
  own. pH and soil temperature are set for each plant individually.
- Moisture, EC, N/P/K, salinity and TDS started from each plant's class: how wet it likes the
  soil, how heavily it feeds, how well it copes with salt, and whether it's phosphorus-sensitive
  like many Australian natives, so plants in the same class still share the same numbers.
  Published per-plant figures for these vary widely between sources and soils, so treat the
  library as a starting point and adjust it to your own soil test.
- Cheap probes **estimate** N, P and K from conductivity rather than measuring them. Use those
  readings for trends, not as lab results. In the same way, salinity and TDS are worked out
  from EC.
- The probe only measures the top 10–15 cm. For trees, test about halfway between the trunk and
  the edge of the canopy.

## Backups

In **Backups**, choose a folder with Android's folder picker. DirtCheck then saves a backup there
a few seconds after you change a profile, the probe settings or your own plants, as
`dirtcheck-YYYY-MM-DD-HHMMSS.json`. DirtCheck never deletes backups, so how many you keep is up
to you. A backup holds your profiles
and targets (including growth stages), probe settings and calibration, and your own library
plants. Plants that are exactly the same as one in the built-in library are left out, since the
app already has them.

- Android doesn't allow the top of Downloads itself, so make a folder inside it, such as
  `Download/DirtCheck`.
- Pick a folder that Syncthing or a similar app syncs to keep copies off the phone.
- **Restore** lists the backups in the folder, or lets you pick any backup file. It checks the
  whole file before changing anything. Before it replaces your settings, it saves a copy of them
  to the folder as `dirtcheck-before-restore-….json`.
- If DirtCheck can't write to the folder (for example, it was deleted), it tells you once and
  shows the error in Backups until you choose a folder again.

DirtCheck has no internet permission. Backups only go where you put them.

## The plant library file

The built-in library is [`library/plants.json`](library/plants.json), a plain JSON file that the
build packs into the app, so it works offline. To add or correct a plant, edit that file and
rebuild. The unit tests load the file and check every entry: a mistake fails
`./gradlew testDebugUnitTest` with the plant's name, rather than the plant quietly going missing.

Entries use the same format as plants added over adb (see the table below). Every built-in plant
spells out all its ranges: `ph` and `temp`, plus `moisture`, `ec`, `n`, `p`, `k`, `salinity` and
`tds` in `targets`, and the tests check that none are missing. Its `water`, `feed` and `salt`
classes then only label it in the library. Keep only `plants.json` in the `library` folder,
because everything in it is packed into the app.

### Updating the library on a phone between versions

There's no need to rebuild and reinstall to try out library changes:

```sh
tools/plants.sh sync              # send the repo's library/plants.json to the phone
tools/plants.sh sync other.json   # or another copy of the file
tools/plants.sh unsync            # back to the library the installed app was built with
tools/plants.sh list              # shows whether the phone's library is synced
```

The app checks every entry first: if any is invalid, nothing changes. It then compares the file
with the library it was built with and keeps only the differences (new, changed and removed
plants).

The differences last until you install a version of the app with a different library. That
version was built from the repo, so it already has them, and the app drops the old sync. An old
sync never wins over a newer fix.

The usual routine: edit `library/plants.json`, run `tools/plants.sh sync` to see it on the phone
straight away, and commit. The next release includes the change.

## Adding plants over adb

Your own plants live in `plants.json` in the app's storage
(`/sdcard/Android/data/com.odiousapps.dirtcheck/files/`). They're combined with the built-in
library and marked with ★. A plant with the same name as a built-in one replaces it. A plant
that's exactly the same as the built-in entry isn't saved. Once a plant makes it into
`library/plants.json`, an identical copy on the phone is ignored and left out of backups.
`tools/plants.sh` manages them:

```sh
tools/plants.sh add plant.json            # add or replace plants (an object or an array)
tools/plants.sh add '{"name": ...}'       # or straight from JSON text
tools/plants.sh remove "Turmeric"
tools/plants.sh list
tools/plants.sh pull                      # back up plants.json from the phone
tools/plants.sh template                  # an example entry with every option
```

These are your own plants, separate from the library and its `sync` above: they stay until you
remove them.

Add `-s SERIAL` (or set `ANDROID_SERIAL`) when more than one device is connected.

Example entry:

```json
{
  "name": "Turmeric",
  "category": "Herbs",
  "ph": [5.5, 6.5],
  "temp": [22, 32],
  "water": "MOIST",
  "feed": "HEAVY",
  "salt": "SENSITIVE",
  "note": "Care tip shown in the preview",
  "stages": "ROOT",
  "germ": [22, 30],
  "dryOff": true,
  "aliases": ["curcuma"],
  "targets": { "salinity": [null, 300] }
}
```

| Field | Values |
|---|---|
| `name`, `category`, `ph`, `temp` | Required. Ranges are `[min, max]`. |
| `water` | Required: `VERY_DRY`, `DRY`, `MODERATE`, `MOIST`, `WET` |
| `feed` | Required: `LOW_P`, `LIGHT`, `MEDIUM`, `HEAVY` |
| `salt` | Required: `SENSITIVE`, `MODERATE`, `TOLERANT` |
| `stages` | Optional: `FRUITING`, `BULB`, `ROOT` |
| `germ` | Optional germination soil temperature, used for the Seedling stage |
| `dryOff` | Optional: lowers the moisture target in the last stage |
| `aliases` | Optional other names for searching |
| `targets` | Exact ranges per reading (`moisture`, `temperature`, `ec`, `ph`, `n`, `p`, `k`, `salinity`, `tds`) that override the class values. Use `null` for no limit. Optional for your own plants; built-in plants list all except `ph` and `temperature`. |

Bad entries are rejected with a clear message and aren't saved. New plants appear the next time
the library is opened. The app only accepts these commands from senders holding
`android.permission.DUMP`, which adb's shell has and ordinary apps don't. Uninstalling the app
deletes `plants.json`, so make sure it's in a backup first, or `pull` it.

## Building

Requirements: the Android SDK (compile SDK 37) and a JDK to start Gradle. The build runs on
JDK 25, which Gradle downloads by itself if it isn't installed. Android Studio works, or use the
command line:

```sh
./gradlew assembleDebug            # app/build/outputs/apk/debug/app-debug.apk
./gradlew installDebug             # build and install on a connected device
./gradlew testDebugUnitTest        # unit tests
```

The USB serial library comes from JitPack, so the first build needs internet access.

Wireless adb is handy here, because the phone's USB port is taken by the probe.

## Project layout

```
app/src/main/java/com/odiousapps/dirtcheck/
  MainActivity.kt           main screen: connection, plant and stage pickers, reading tiles
  Probe.kt                  USB serial connection, reads, auto-detect
  Modbus.kt                 Modbus RTU frames and CRC
  Model.kt                  channels, probe config, targets, profiles and stages, storage
  DirtCheckApp.kt           loads the built-in library when the app starts
  LibrarySync.kt            library updates over adb between versions
  PlantLibrary.kt           plant classes, growth stages, search
  PlantLibraryActivity.kt   library browser
  CustomPlants.kt           plants.json: parsing, checking, storage
  Backup.kt                 backup file format, backup folder, automatic backups
  BackupActivity.kt         backup folder, back up now, restore
  PlantAdbReceiver.kt       adb add, remove, list and library sync
  ProfileEditActivity.kt    target editor, including per-stage targets
  ProbeSettingsActivity.kt  connection, register map and calibration
  Ui.kt                     layout helpers, number formatting, natural sort
app/src/test/               unit tests (protocol, library, stages, search, custom plants, backups, sync)
library/plants.json         the built-in plant library
tools/plants.sh             adb helper: your own plants and library sync
```
