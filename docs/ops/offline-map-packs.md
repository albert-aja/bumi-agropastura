# Offline map packs

The phone can download a street map of a farm and use it without a connection. The server cuts one small file per farm from a larger regional `.pmtiles` file that you keep on the server.

**Do not release this to users until the licence has been confirmed.** Protomaps allows cutting and self-hosting extracts and requires OpenStreetMap attribution, but its documentation does not say whether extracts may be copied to phones.

## Set it up once

1. Get the `pmtiles` command line tool from the releases page of `protomaps/go-pmtiles` and put it on the server.
2. Pick a recent build from <https://maps.protomaps.com/builds> and cut Indonesia from it. Replace the date with the build you picked.

   ```bash
   pmtiles extract https://build.protomaps.com/YYYYMMDD.pmtiles indonesia.pmtiles --bbox=94.9,-11.1,141.1,6.1 --maxzoom=15
   ```

   This downloads several gigabytes and can take a long time. Check the free disk space first. The full Indonesia cut has not been run yet, so record its size here when you do it.
3. Set the variables and restart the server.

| Variable | Meaning | Default |
|---|---|---|
| `BUMI_MAP_PACKS_SOURCE` | Path of the regional file. Blank turns the feature off. | blank |
| `BUMI_MAP_PACKS_DIR` | Folder for the per-farm files. | `data/map-packs` |
| `BUMI_MAP_PACKS_TOOL` | Path of the `pmtiles` program. | `pmtiles` |
| `BUMI_MAP_PACKS_MAX_BYTES` | Largest per-farm file offered to phones. | 104857600 (100 MB) |

## Refresh it

We suggest every three months. Cut a new file under another name, then move it over the old one. Each farm's file is cut again the next time a phone asks, and the old one is deleted.

## Size

A test cut of 5 x 5 km around a town centre, to zoom 15, was 3.1 MB. A farm's cut covers its mapped shapes plus 2 km on every side.

## When the phone says the map is not available

| Reason | Meaning |
|---|---|
| `not_configured` | `BUMI_MAP_PACKS_SOURCE` is blank. |
| `no_map` | The farm has no mapped shapes. |
| `too_large` | The farm's file is above the size limit. |
| `failed` | The source file is missing, the tool could not run, or it ran longer than 60 seconds. See the server log. A failed cut is tried again after 5 minutes. The server cuts at most two farms at once, so a phone can also get this answer while other farms are being cut. |
