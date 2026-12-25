# Minecraft Head Tracking Android

A standalone Android app, separate from VRBoxCamera, for the first camera + stereo preview + MediaPipe hand-detection prototype.

## Included
- CameraX camera list with logical cameras and physical lenses, following the discovery/picker pattern in VRBoxCamera.
- One camera frame duplicated into left and right eye viewports by OpenGL ES.
- Two independent rotation controls: CAM and HAND; each advances 0° → 90° → 180° → 270° → 0°.
- MediaPipe Tasks Vision Hand Landmarker in two-hand mode.
- Stale frames are dropped; no hand pose is invented when tracking is lost.

## Camera-selection limitation
Android isolates each app's private preferences. This app cannot silently read the currently selected physical lens from VRBoxCamera. It offers the same style of camera/physical-lens picker and stores its own choice. Exact cross-app selection sync needs an explicit export/import or shared provider in VRBoxCamera.

## Build
From this directory: `gradle assembleDebug`. Download Google's official MediaPipe model to `app/src/main/assets/hand_landmarker.task` before local builds. GitHub Actions downloads it automatically and publishes the debug APK as an Actions artifact.
