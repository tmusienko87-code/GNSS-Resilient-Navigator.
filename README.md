# GNSS Resilient Navigator — Android source v0.11

Target device: Samsung Galaxy S23. Initial map region: Kyiv and Kyiv Oblast.

## Project status
This is a reorganized Android Studio source project based on the supplied archive. It is **not an APK** and has not been compiled or tested on a physical S23 in this environment.

## Included
- Kotlin Android app sources from the supplied archive.
- Gradle Android application module structure.
- AIDL interface declaration for the optional BRouter service.
- GNSS stale-fix detection: the UI enters an estimated/dead-reckoning state after 3 seconds without location updates, even if Android still reports the GPS provider enabled.
- Conservative dead-reckoning gate: the last speed and GNSS course must both be no older than 10 seconds.
- Estimated uncertainty grows during GNSS loss; extrapolation stops when it exceeds 75 m.
- Road snapping is allowed only while estimated uncertainty is below 35 m and the road is within 35 m.
- Runtime permission callbacks for location and optional Bluetooth OBD access.

## Critical limitations before road use
1. Dead reckoning uses the last GNSS course-over-ground and the most recent speed. It deliberately does not substitute the phone compass: handset azimuth is not necessarily the vehicle's direction. Turns after GNSS loss therefore cannot be tracked reliably.
2. Speed and course extrapolation are stopped if either sample is older than 10 seconds, speed is too low, or estimated uncertainty exceeds 75 m. This deliberately limits runaway estimates; the app may stop advancing during a prolonged outage.
3. The Mapsforge `.map` import validates the file header and checks that its bounding box covers central Kyiv. This does not guarantee coverage of all of Kyiv Oblast; inspect the map provider's coverage before relying on it.
4. Offline routing requires the separate BRouter app and compatible local `.rd5` segments. BRouter is optional and not bundled.
5. GNSS jamming and spoofing are not reliably distinguishable from all other causes of bad fixes in this prototype. Do not use it as the sole navigation or safety system.

## Build
Open this folder in Android Studio (JDK 17 recommended), allow Gradle sync, then Build > Build Bundle(s) / APK(s) > Build APK(s).

## Kyiv map data
No Kyiv/Oblast map data is included. A compatible Mapsforge `.map` extract and BRouter `.rd5` coverage must be sourced separately, with licensing checked. The app currently looks for `kyiv.map` in its private files directory; the app includes an import/copy screen.

## Next engineering milestones
- Add calibrated vehicle-heading tracking and stationary-state detection; current course extrapolation cannot follow turns during GNSS loss.
- Calibrate and test vehicle-heading tracking; turns during GNSS loss are still not followed.
- Improve map matching and add route-aware confidence checks.
- Add GPX route import and offline destination search.
- Test under controlled GNSS-loss conditions on the Galaxy S23 before any real-world reliance.

## Offline map import (v0.9 update)
The app has an **Офлайн-карта** picker. Choose a Mapsforge `.map` file from Android's file picker; the app copies it to a temporary file, validates its Mapsforge header and checks that central Kyiv lies inside its geographic bounds, then installs it into private storage. A failed import should leave the previously installed map intact. The imported map remains available on later launches as `kyiv.map`.

A Kyiv-and-oblast-only `.map` file is **not included** in this source package. The official Mapsforge Europe download currently offers a whole-Ukraine map (about 833 MB), not a Kyiv-only extract: https://download.mapsforge.org/maps/v5/europe/ukraine.map . That file is much larger than the intended regional package and should be treated only as a temporary coverage option. Mapsforge map data is based on OpenStreetMap; retain the required OSM attribution and check the provider's terms. The app does not download map data automatically.

The current map import/rendering and permission-handling code is source-level implementation and still needs an Android Studio Gradle build and device test. The map display is separate from BRouter routing: importing a `.map` file does not install BRouter `.rd5` routing segments.


## v0.11 engineering update
- Added `VehicleMotionTracker`, using Android's game-rotation-vector sensor to track relative yaw changes after an initial alignment to a reliable GNSS course.
- During GNSS loss, the estimated vehicle heading follows phone rotation changes, allowing turns to be represented when the phone is rigidly mounted in a fixed position.
- Added a stationary-state gate using linear acceleration and speed. Dead-reckoning movement is suppressed when the vehicle is detected as stationary.
- Registered and unregistered motion sensors with the Activity lifecycle.
- Bumped Android version to 0.11 (versionCode 11).

### Important v0.11 limitations
1. The phone must be firmly mounted and must not move relative to the vehicle. The rotation-vector yaw is relative; it is aligned to GNSS course only when a sufficiently accurate moving GNSS fix is available.
2. Game-rotation-vector yaw can drift, and magnetic/metallic environments, phone mounting angle, sensor quality, vibration and vehicle dynamics can affect it. No accuracy guarantee is made.
3. The stationary detector is a conservative heuristic based on low speed and low linear acceleration. It is not a safety-critical vehicle-state detector.
4. If the phone lacks the required sensors, the corresponding capability is unavailable; dead reckoning must stop rather than invent a heading.
5. This source revision has not been compiled or tested on a Galaxy S23 in this environment. Build and controlled road/bench testing are still required.

## v0.10 engineering update
The app now handles the result of the runtime location permission request and resumes GNSS startup when permission is granted. The optional Bluetooth OBD permission flow also resumes the connection attempt after approval. During GNSS loss, dead reckoning now requires both speed and course samples to be at most 10 seconds old, speed above 1.5 m/s, and estimated uncertainty below 75 m. Uncertainty grows faster over time, and road snapping is restricted to lower-uncertainty estimates. These are conservative prototype limits, not validated accuracy guarantees.

## Cloud APK build with GitHub Actions (no Android Studio required)
1. Create a new **private** or **public** GitHub repository.
2. Upload the contents of this project folder to the repository root (the `app` folder, root Gradle files, and `.github` folder must be at the top level).
3. Open the repository's **Actions** tab. If prompted, enable workflows.
4. Select **Android APK build** and press **Run workflow**. A push to `main` or `master` also starts a build automatically.
5. When the run completes successfully, open it and download the artifact named `GNSS-Resilient-Navigator-v0.11-debug`.
6. Extract the downloaded artifact ZIP; it contains `app-debug.apk`.

The workflow installs JDK 17 and Gradle 8.9 in GitHub's runner and builds the debug APK. It does not require Android Studio on the PC or phone. A successful cloud build confirms compilation only; it does not replace installation and sensor testing on the Galaxy S23.
