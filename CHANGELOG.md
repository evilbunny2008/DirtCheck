# Changelog

## 0.0.3

- Fix a crash on every start in the Play release (0.0.2), caused by how R8 shrank the app.

## 0.0.2

- Every plant in `library/plants.json` now lists all its ranges (moisture, EC, N, P, K, salinity,
  TDS) instead of taking them from its class. Values are unchanged.
- Unit tests run again when only the library file changes.
- `library/plants.json` is sorted naturally by name.

## 0.0.1

DirtCheck reads USB 8-in-1 soil probes (Modbus over a CH340 adapter) and checks the readings
against targets for each plant.

- Live readings with plant profiles, growth stages and your own target ranges.
- Built-in plant library (`library/plants.json`) with search, plus your own plants. Add plants or
  sync the library over adb without reinstalling.
- Probe settings: register map presets and calibration.
- Backups to a folder you choose, named with the date and time. Old backups are never deleted.
- Restore checks the whole file first and saves a copy of your settings before replacing them.
