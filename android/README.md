# Android phone camera module

This module follows the camera discovery/selection approach in reyt2011/VRBoxCamera:
- enumerate CameraX logical camera IDs;
- expose physical lens IDs under their logical camera;
- probe numeric vendor Camera2 IDs omitted from cameraIdList (0..31);
- label very short focal lengths as possible ultra-wide candidates;
- persist the chosen logical + physical ID pair. Hidden vendor IDs require a direct Camera2 preview path, not CameraX.

Two independent orientation values are maintained:
- camera rotation rotates the displayed camera image;
- tracking rotation rotates landmark coordinates before they are sent to the PC.

Both buttons advance by 90 degrees and wrap after 270 degrees. They never change the selected camera.

The actual selected lens is read on the phone at runtime. The repository cannot know which physical lens is currently active on a specific device.
