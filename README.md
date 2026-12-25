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
- **Plant library:** about 90 plants (vegetables, herbs, fruit and nuts, Australian natives,
  ornamentals, lawns and indoor plants) with ranges for every reading. The search copes with
  misspellings and other names (cilantro, chard, shallots and so on).
- **Growth stages:** fruiting, bulb and root crops have separate targets for Seedling, Growing,
  Flowering or bulbing or root development, and Ripening or before harvest. Pick the plant and
  the stage from two dropdowns.
- **Add plants over adb:** add your own plants to the library from a computer without reinstalling
  (see [Adding plants over adb](#adding-plants-over-adb)).
- **Works with different probes:** register map, scaling, signed values and per-reading
  calibration (multiplier and offset) are all editable, with presets for the common layouts.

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

### About the numbers

- pH and soil temperature ranges are set for each plant individually.
- Moisture, EC, N/P/K, salinity and TDS come from each plant's class: how wet it likes the soil,
  how heavily it feeds, how well it copes with salt, and whether it's phosphorus-sensitive like
  many Australian natives. Published per-plant figures for these vary widely between sources and
  soils, so treat the library as a starting point and adjust it to your own soil test.
- Cheap probes **estimate** N, P and K from conductivity rather than measuring them. Use those
  readings for trends, not as lab results. In the same way, salinity and TDS are worked out
  from EC.
- The probe only measures the top 10–15 cm. For trees, test about halfway between the trunk and
  the edge of the canopy.

## Adding plants over adb

Your own plants live in `plants.json` in the app's storage
(`/sdcard/Android/data/com.odiousapps.dirtcheck/files/`). They're combined with the built-in
library and marked with ★. A plant with the same name as a built-in one replaces it.
`tools/plants.sh` manages them:

```sh
tools/plants.sh add plant.json            # add or replace plants (an object or an array)
tools/plants.sh add '{"name": ...}'       # or straight from JSON text
tools/plants.sh remove "Turmeric"
tools/plants.sh list
tools/plants.sh pull                      # back up plants.json from the phone
tools/plants.sh template                  # an example entry with every option
```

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
| `targets` | Optional exact ranges per reading (`moisture`, `temperature`, `ec`, `ph`, `n`, `p`, `k`, `salinity`, `tds`) that override the class values. Use `null` for no limit. |

Bad entries are rejected with a clear message and aren't saved. New plants appear the next time
the library is opened. The app only accepts these commands from senders holding
`android.permission.DUMP`, which adb's shell has and ordinary apps don't. Uninstalling the app
deletes `plants.json`, so `pull` a backup first.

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
  PlantLibrary.kt           built-in plants, classes, growth stages, search
  PlantLibraryActivity.kt   library browser
  CustomPlants.kt           plants.json: parsing, checking, storage
  PlantAdbReceiver.kt       adb add, remove and list
  ProfileEditActivity.kt    target editor, including per-stage targets
  ProbeSettingsActivity.kt  connection, register map and calibration
  Ui.kt                     layout helpers, number formatting, natural sort
app/src/test/               unit tests (protocol, library, stages, search, custom plants)
tools/plants.sh             adb helper for your own plants
```
