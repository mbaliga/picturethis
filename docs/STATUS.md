# Status

Version 0.1.0 (1). First Android release candidate. Not tested on a phone.

The WebView prototype (P0) is gone, as the specification planned. It stays in the history of pull request 1.

## Built

| Specification | State |
| --- | --- |
| CAP01 capabilities | Read from the open camera each time. Rings exist only for controls it reports. No stored report per device |
| CAP02 controls | Exposure compensation, shutter speed and ISO, focus, white balance presets, tap to focus and meter, exposure and white balance lock, lens stops, zoom, flash, timer, grid, level |
| CAP03 JPEG | Saved to DCIM / Picture This through MediaStore, upright with rotation locked, front camera saved unmirrored |
| CAP04 permission and faults | Import works with the camera refused. In use, disabled, missing and failed cameras give a message and a retry. The camera is released when the screen is left |
| Section 6 scene, commands | Immutable scene, revisions, one undo per drag, late and repeated changes refused, clamped and validated JSON, newer schemas open to look at and export |
| Section 7 exact protection | Applied last, in preview and export. PNG exports are read back and compared. A shadow that meets a protected area stops there and says so |
| Section 8 local rendering | Light, disc, stars, haze, cast shadow, foreground and background blur with shaped openings, full-size export |
| Projects | Autosave, atomic writes, recovery, reopen with undo, delete. The original's SHA-256 is checked when a project opens and before export |
| Both surfaces | OLED and metal, same controls and labels |
| Accessibility | Every ring and glass is a labelled, adjustable control with step buttons. Text to 200 percent, landscape, left hand |

## How the picture is made

- Depth is not estimated. It is the ground plane below the horizon line the person sets, plus the subject they paint, which stands at the foot line. All of it is labelled approximate in the app.
- A cast shadow uses the standard perspective construction from the light, the horizon and the foot line. It is right for flat ground and an upright subject.
- Blur is worked out on a copy of 1280 pixels on the long side and laid over full-size rows. In-focus areas stay full size.
- Photos above 25 megapixels are edited and exported at half their width and height. The protected baseline is that half-size picture. The original file is untouched.
- Everything is worked on in 8 bit sRGB input. Wide-gamut photos are converted.

## Proven, and by what

- `core` unit tests: exact protection under every edit at once, on fine and coarse grids; tiled and whole rendering equal; bokeh shapes; shadow direction, length and tip position; no halo round a focused subject; undo; malformed, torn and future project files; the original byte for byte the same after editing.
- Emulator journey, Android 16 (API 36): first launch without the camera, import through the share menu, every lens, the ring and swipe gestures, PNG export with an independent pixel comparison, reopening after the activity is rebuilt, JPEG export at 200 percent text and in landscape, both surfaces, and one start of the shrunk release build.
- Emulator camera, API 31 and 36: manual rings, tap to focus, a photo taken and opened in the editor, and the camera given back and taken again. This uses the emulator's simulated camera.

## Not proven

Anything about a real camera: lens names, manual ranges, orientation, focus, colour, speed, heat. The system photo picker itself (the emulator test uses the share menu instead). See `DEVICE_CHECKS.md`. The performance targets in section 11 have not been measured.

## Left out of this version, on purpose

- P3: any generative model, prompt or upload.
- P4: mosaics, photospheres, fisheye, bracketing, focus stacking, long exposure. The shutter ring stops at 1 second.
- RAW capture, histogram, highlight warning and focus peaking (CAP02, CAP03). They need checking on real cameras first.
- Depth or object estimation. The subject is painted by hand.
- Crop, straighten and geometry correction, imported opening shapes, several lights at once, identity-preserving protection.
- Portable project archives.
