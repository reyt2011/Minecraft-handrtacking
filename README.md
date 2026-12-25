# Minecraft Head Tracking Android + Minecraft Java integration

This repository contains a standalone Android companion app and the planned PC/Minecraft components.

## Android companion app
See [android/README.md](android/README.md). The app is named **Minecraft Head Tracking Android** and is separate from VRBoxCamera:
- CameraX camera / physical lens picker.
- OpenGL ES stereo preview: the same camera frame is rendered to both VR eye halves, using the stereo preview approach from VRBoxCamera.
- Two independent 90-degree rotation controls: camera image and hand-tracking coordinates.
- MediaPipe Tasks Vision Hand Landmarker configured for up to two hands.
- A camera preview and hand-count status for the first device test.

## Other components
- tracker/ — gesture logic for the future PC service.
- protocol/ — hand-pose message schema.
- minecraft-client/ and minecraft-server/ — planned Minecraft Java mod components.

## Important
Android isolates app-private settings. The companion app cannot silently read the selected physical lens from VRBoxCamera; it includes its own matching logical/physical camera picker. Exact cross-app lens synchronization needs an explicit export/import or provider in VRBoxCamera.

## APK
GitHub Actions workflow: `.github/workflows/minecraft-android.yml`. It downloads the official MediaPipe hand-landmarker model, builds a debug APK, and uploads it as an Actions artifact.
