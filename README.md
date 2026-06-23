# BrutalistCam

A brutalist, hyper-functional **manual camera** for Android, built with Jetpack
Compose and the **Camera2 API** for granular manual control. Designed against
the reference video `46874.mp4` and tuned for the **Samsung Galaxy A55 5G**.

> Pitch-black UI, high-contrast monospaced type, a dynamic global accent colour,
> and direct control over ISO, shutter speed, exposure compensation and focus.

---

## Requirements

- **Minimum / target SDK: Android 15 (API 35).** `compileSdk = 35`.
- Android Studio Ladybug (or newer) with AGP 8.7.x.
- JDK 17+.
- Kotlin 2.0.21 (Compose compiler Gradle plugin).

Open the project in Android Studio and run the `app` configuration on a device
running Android 15. (A physical Galaxy A55 is ideal — manual sensor control and
the preview pipeline can only be fully validated on real camera hardware.)

```bash
./gradlew :app:assembleDebug
```

---

## Orientation

The app is **adaptive** — it works in both **portrait** and **landscape**
(`screenOrientation="fullUser"`), recomposing the layout for each:

- **Portrait** — full-bleed viewfinder, a vertical aspect-ratio strip at the
  bottom, swipe up to reveal the manual control panel, swipe up again to open
  the full-screen settings.
- **Landscape** — viewfinder on the left, the manual control rail on the right.

Both orientations share the same three control blocks (status / exposure /
dials).

---

## Architecture

Modular Compose structure. The three headline files requested in the brief:

| File | Responsibility |
| --- | --- |
| `camera/CameraViewModel.kt` | Camera2 device + session lifecycle, capability checks, the unified manual-control state pipeline, capture, tap-to-focus. Exposes a single `StateFlow<CameraUiState>`. |
| `camera/CameraPreview.kt` | `AndroidView` wrapper around an `AutoFitTextureView` with an orientation-correct, aspect-accurate (non-stretching) preview transform. |
| `ui/CameraUiComponents.kt` | Brutalist building blocks: dials, EV ruler, status readouts, aspect pill/strip, accent swatches, focus reticle, and the dynamic shutter button (`+` ⇄ `×`). |

Supporting modules:

- `camera/CameraCapabilities.kt` — **Phase 1** hardware discovery: enumerates
  back-camera IDs, detects `REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR`, reads
  the manual ranges and stream sizes, and classifies lenses into
  ultra-wide / main / macro by 35 mm-equivalent focal length and resolution.
- `camera/Exposure.kt` — standard ISO / shutter scales + formatters (dial
  labels, `1/x` stamps, mixed-fraction EV like `-1 2/5`).
- `camera/SizeUtils.kt` — **Phase 3** aspect-accurate stream-size selection.
- `data/SettingsRepository.kt` — DataStore persistence (accent, owner, aspect).
- `data/PhotoStore.kt` — MediaStore capture/save with the technical stamp in
  EXIF, gallery read-back, and "DESTROY ALL PHOTOS".
- `ui/CameraScreen.kt` — adaptive portrait/landscape composition, settings
  overlay, gallery, tap-to-focus, hold-to-destroy.
- `ui/GalleryScreen.kt` — stamped gallery item view.

### Phase 2 — manual control pipeline

UI dial changes flow straight into `CaptureRequest.Builder`:

| Control | Camera2 key |
| --- | --- |
| ISO | `SENSOR_SENSITIVITY` (with `CONTROL_AE_MODE_OFF`) |
| Shutter | `SENSOR_EXPOSURE_TIME` |
| Exposure comp. | `CONTROL_AE_EXPOSURE_COMPENSATION` (AUTO mode) |
| Manual focus | `LENS_FOCUS_DISTANCE` (with `CONTROL_AF_MODE_OFF`) |
| Tap-to-focus | `CONTROL_AF_REGIONS` + `CONTROL_AF_TRIGGER` |

In **AUTO** mode the dials reflect the AE-chosen ISO/shutter (read back from
`TotalCaptureResult`); in **MANUAL** mode they drive the sensor directly.

---

## Samsung Galaxy A55 5G — camera research

Hardware (back):

| Lens | Sensor | Aperture | Notes |
| --- | --- | --- | --- |
| Main | 50 MP | f/1.8 | OIS, ~24 mm equiv, PDAF — full `MANUAL_SENSOR` |
| Ultra-wide | 12 MP (Sony IMX258) | f/2.2 | 123° FOV, ~13 mm equiv, fixed focus |
| Macro | 5 MP | f/2.4 | fixed focus |
| Front | 32 MP (Sony IMX616) | f/2.2 | — |

**Camera2 reality:** the **main** camera reports `MANUAL_SENSOR`, so manual ISO
and exposure time work. The **macro** sensor is typically *not* exposed as a
separately openable Camera2 device on Samsung A-series (it is driven by
Samsung's own app), and the ultra-wide is fixed-focus with more limited manual
support. `CameraCapabilities.discover()` therefore enumerates whatever back
cameras Camera2 actually exposes and **degrades to auto** where manual is
unavailable, instead of assuming all three are independently controllable.

Sources:
- [Samsung Galaxy A55 5G — Wikipedia](https://en.wikipedia.org/wiki/Samsung_Galaxy_A55_5G)
- [GSMArena — Galaxy A55 specifications](https://www.gsmarena.com/samsung_galaxy_a55-12824.php)
- [DXOMARK — Galaxy A55 5G camera test](https://www.dxomark.com/samsung-galaxy-a55-5g-camera-test/)
- [Camera FV-5 — A55 Camera2 technical details](https://www.camerafv5.com/devices/manufacturers/samsung/sm-a5560_a55x_0/)

---

## Verbatim UI strings

- Ownership: `EREN DOĞU ADLI KİŞİYE AİT A55` (owner + dynamic `Build.MODEL` short tag)
- Format: `VWFNDR™ JPG`
- Gallery: `DESTROY ALL PHOTOS` → "HOLD THE SHUTTER 3S TO CONFIRM"
- Volume up: `MODE` (the volume-up key toggles AUTO/MANUAL)
- Gallery stamp: `4:3 | 24MM | ISO 50 | S 1/649 | EV 0`

---

## Device-tuning notes

These are correct in principle but can only be verified on real hardware:

- **Preview transform** (`CameraPreview.configureTransform`) and **JPEG
  orientation** (`CameraViewModel.jpegOrientation`) follow the canonical
  Camera2 formulas; a specific device/rotation may need a 90°/180° tweak.
- **Tap-to-focus** maps the tap to the sensor active array approximately; exact
  mapping across all rotations is a refinement.
