#!/usr/bin/env python3
"""Low-latency JPEG receiver and PC-side MediaPipe hand tracker."""
import argparse
import socket
import struct
import sys
import threading
import time
import urllib.request
from pathlib import Path

import cv2
import mediapipe as mp
import numpy as np

MODEL_URL = "https://storage.googleapis.com/mediapipe-models/hand_landmarker/hand_landmarker/float16/1/hand_landmarker.task"
def bundled_model_candidates():
    candidates = []
    if getattr(sys, "frozen", False):
        exe_dir = Path(sys.executable).resolve().parent
        candidates.extend([
            exe_dir / "hand_landmarker.task",
            exe_dir / "_internal" / "hand_landmarker.task",
        ])
    candidates.extend([
        Path(__file__).resolve().with_name("hand_landmarker.task"),
        Path.cwd() / "hand_landmarker.task",
    ])
    if getattr(sys, "_MEIPASS", None):
        candidates.append(Path(sys._MEIPASS) / "hand_landmarker.task")
    return candidates


MODEL_PATH = next((p for p in bundled_model_candidates() if p.is_file()),
                  bundled_model_candidates()[0])
# MediaPipe Hands landmark connections (21-point hand topology).
HAND_CONNECTIONS = [
    (0,1),(1,2),(2,3),(3,4), (0,5),(5,6),(6,7),(7,8),
    (5,9),(9,10),(10,11),(11,12), (9,13),(13,14),(14,15),(15,16),
    (13,17),(17,18),(18,19),(19,20),(0,17)
]


def read_exact(sock, size):
    data = bytearray()
    while len(data) < size:
        chunk = sock.recv(size - len(data))
        if not chunk:
            return None
        data.extend(chunk)
    return bytes(data)


def ensure_model():
    global MODEL_PATH
    for candidate in bundled_model_candidates():
        if candidate.is_file() and candidate.stat().st_size > 1_000_000:
            MODEL_PATH = candidate
            print(f"Using hand model: {MODEL_PATH}")
            return
    # Fallback: download beside the EXE (or beside the script) if packaging
    # omitted the asset. This avoids an immediate crash on first launch.
    if getattr(sys, "frozen", False):
        MODEL_PATH = Path(sys.executable).resolve().parent / "hand_landmarker.task"
    else:
        MODEL_PATH = Path(__file__).resolve().with_name("hand_landmarker.task")
    print(f"Hand model missing; downloading to {MODEL_PATH} …")
    urllib.request.urlretrieve(MODEL_URL, MODEL_PATH)
    if not MODEL_PATH.is_file() or MODEL_PATH.stat().st_size < 1_000_000:
        raise RuntimeError(f"MediaPipe model download is incomplete: {MODEL_PATH}")


def receive_latest(conn, shared, lock, state):
    """Drain TCP continuously; keep only the newest decoded frame for inference."""
    try:
        while state["active"]:
            header = read_exact(conn, 4)
            if header is None:
                break
            size = struct.unpack(">I", header)[0]
            if size <= 0 or size > 8_000_000:
                raise ValueError(f"Invalid frame size: {size}")
            payload = read_exact(conn, size)
            if payload is None:
                break
            frame = cv2.imdecode(np.frombuffer(payload, dtype=np.uint8), cv2.IMREAD_COLOR)
            if frame is not None:
                with lock:
                    shared["frame"] = frame
                    shared["sequence"] += 1
    except (ConnectionError, OSError, ValueError) as exc:
        state["error"] = str(exc)
    finally:
        state["active"] = False


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--host", default="0.0.0.0")
    parser.add_argument("--port", type=int, default=5010)
    parser.add_argument("--max-hands", type=int, default=2)
    args = parser.parse_args()
    ensure_model()

    tasks = mp.tasks
    options = tasks.vision.HandLandmarkerOptions(
        base_options=tasks.BaseOptions(model_asset_path=str(MODEL_PATH)),
        running_mode=tasks.vision.RunningMode.VIDEO,
        num_hands=args.max_hands,
        min_hand_detection_confidence=0.55,
        min_hand_presence_confidence=0.5,
        min_tracking_confidence=0.5,
    )

    server = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
    server.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    server.bind((args.host, args.port))
    server.listen(1)
    print(f"Waiting for phone on {args.host}:{args.port}")
    print("Allow Python through Windows Firewall on a private network. Press Q in preview to quit.")

    with tasks.vision.HandLandmarker.create_from_options(options) as landmarker:
        while True:
            conn, addr = server.accept()
            print(f"Phone connected: {addr[0]}")
            conn.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
            shared = {"frame": None, "sequence": 0}
            lock = threading.Lock()
            state = {"active": True, "error": None}
            reader = threading.Thread(target=receive_latest, args=(conn, shared, lock, state), daemon=True)
            reader.start()
            last_sequence = 0
            previous_ts = 0
            fps_count = 0
            fps_started = time.perf_counter()
            try:
                while state["active"] or reader.is_alive():
                    with lock:
                        frame = shared["frame"]
                        sequence = shared["sequence"]
                    if frame is None or sequence == last_sequence:
                        time.sleep(0.002)
                        if not state["active"]:
                            break
                        continue
                    last_sequence = sequence
                    rgb = cv2.cvtColor(frame, cv2.COLOR_BGR2RGB)
                    mp_image = mp.Image(image_format=mp.ImageFormat.SRGB, data=rgb)
                    timestamp = max(int(time.monotonic() * 1000), previous_ts + 1)
                    previous_ts = timestamp
                    result = landmarker.detect_for_video(mp_image, timestamp)

                    for hand_index, landmarks in enumerate(result.hand_landmarks):
                        points = [(int(p.x * frame.shape[1]), int(p.y * frame.shape[0])) for p in landmarks]
                        for a, b in HAND_CONNECTIONS:
                            cv2.line(frame, points[a], points[b], (70, 220, 110), 2, cv2.LINE_AA)
                        for x, y in points:
                            cv2.circle(frame, (x, y), 3, (40, 170, 255), -1, cv2.LINE_AA)
                        label = result.handedness[hand_index][0].category_name
                        cv2.putText(frame, label, (points[0][0], max(24, points[0][1] - 12)),
                                    cv2.FONT_HERSHEY_SIMPLEX, 0.65, (255, 255, 255), 2, cv2.LINE_AA)

                    fps_count += 1
                    elapsed = time.perf_counter() - fps_started
                    if elapsed >= 1.0:
                        fps = fps_count / elapsed
                        fps_count = 0
                        fps_started = time.perf_counter()
                        print(f"PC inference: {fps:.1f} FPS | hands: {len(result.hand_landmarks)}")
                    cv2.putText(frame, f"PC tracking | hands: {len(result.hand_landmarks)}",
                                (12, 28), cv2.FONT_HERSHEY_SIMPLEX, 0.65, (30, 240, 240), 2, cv2.LINE_AA)
                    cv2.imshow("Minecraft Head Tracking - PC", frame)
                    if cv2.waitKey(1) & 0xFF in (ord("q"), 27):
                        state["active"] = False
                        server.close()
                        return
            finally:
                state["active"] = False
                try:
                    conn.shutdown(socket.SHUT_RDWR)
                except OSError:
                    pass
                conn.close()
                reader.join(timeout=1.0)
                cv2.destroyAllWindows()
            if state["error"]:
                print(f"Stream ended: {state['error']}")
            else:
                print("Phone disconnected; waiting for reconnect…")


if __name__ == "__main__":
    main()
