# PC receiver — Minecraft Head Tracking

## Pipeline
Android camera → CameraX (640×480, latest-frame policy) → JPEG quality 82 → persistent TCP connection → PC → MediaPipe Hand Landmarker → OpenCV preview.

Tracking runs on the PC, not on the phone. The phone only captures and compresses frames. TCP uses a 4-byte big-endian frame length followed by JPEG bytes. The sender drops a new frame while the previous frame is being transmitted, preventing an unbounded queue and stale-frame delay.

## Run on Windows
1. Install Python 3.10 or 3.11 and make sure the `py` command works.
2. Run `run_pc.bat`. It installs the Python dependencies, downloads the official MediaPipe model on first launch, then opens the receiver.
3. Allow Python through Windows Firewall on your private network.
4. Find the PC's local IPv4 address with `ipconfig` (Wi-Fi adapter).
5. Connect phone and PC to the same Wi-Fi network. Avoid guest Wi-Fi / AP isolation.
6. In the Android app press `PC: OFF`, enter the PC IPv4 address and port `5010`, then tap Connect.
7. A preview window on the PC shows detected hand landmarks. Press Q to quit.

## Performance
Initial stream target is 640×480 JPEG at quality 82. This is a deliberate latency/clarity balance and can be raised after measuring the phone, Wi-Fi and PC. Keep the phone on 5 GHz Wi-Fi where possible and close other heavy camera apps. FPS shown by the receiver is the actual PC processing rate, not a promised fixed rate.

## Network
The receiver listens on all local interfaces at TCP port 5010. Use only on a trusted private network; it is intended for phone-to-PC local streaming, not internet exposure. Do not forward this port on your router.
