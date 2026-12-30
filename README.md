# Picture This

An Android camera, and a set of lenses for the photo you just took. Turn a lens's ring to change a value, swipe its glass to swap it for the next. It works offline, always keeps the original, and has no prompt box and no AI model.

## What it does

- **Camera.** Exposure, focus, shutter speed, ISO, white balance, lens switch, zoom, flash, timer, grid, level and exposure lock. Only what the phone's camera reports is shown.
- **Light.** A moon or sun you drag across the picture.
- **Focus.** Refocus and open the lens after the shot, with round, six-sided, heart or star shaped bokeh.
- **Subject.** Paint what stands on its own. It holds its own focus, hides the moon and casts the shadow.
- **Shadow.** Set the horizon and the foot line; the subject's shadow falls away from the light.
- **Air and Glass.** Hour of day, haze and stars; tints, exposure, contrast, vignette and grain.
- **Protect.** Painted pixels are copied from the original last. PNG export reads the saved file back and compares them.
- **Projects.** Saved as you go, with undo that survives closing the app.

Light, shadow and blur are drawn from the lines and areas you mark. They are approximate.

## Where things are

| Path | What |
| --- | --- |
| `core/` | Scene model, history, masks, rendering, project files. Plain Kotlin, unit tested, no Android classes |
| `app/` | The app: Jetpack Compose and CameraX |
| `widget-kit/` | The shared home screen widget kit, copied. What the widgets show: `docs/WIDGETS.md` |
| `testdata/` | A drawn test scene. No photographs |
| `docs/SPEC.md`, `docs/EXECUTION_PLAN.md` | The product specification and its plan |
| `docs/STATUS.md` | What is built, tested and missing |
| `docs/DEVICE_CHECKS.md` | What still needs a real phone |
| `docs/PRIVACY.md`, `docs/PLAY_DATA_SAFETY.md`, `fastlane/metadata/` | Store material |

## Build

Java 17, Gradle 8.11.1, Android SDK platform 36.

```
gradle :core:test
gradle :app:assembleDebug :app:lintDebug
```

The signed Play bundle is built by hand: Actions, Release AAB, Run workflow. The secrets it needs are listed at the top of `.github/workflows/release.yml`.

## Licence

Source-available, free for noncommercial use under the [PolyForm Noncommercial License 1.0.0](LICENSE) (SPDX: `PolyForm-Noncommercial-1.0.0`). Copyright 2026 Madhav Baliga. For commercial use, contact the copyright holder.
