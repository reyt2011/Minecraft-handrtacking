#!/usr/bin/env python3
"""Receive JPEG frames from Minecraft Head Tracking Android and run PC-side MediaPipe."""
import argparse
import socket
import struct
import time
import urllib.request
from pathlib import Path

import cv2
import mediapipe as mp
import numpy as np

MODEL_URL = "https://storage.googleapis.com/mediapipe-models/hand_landmarker/hand_landmarker/float16/1/hand_landmarker.task"
MODEL_PATH = Path(__file__).with_name("hand_landmarker.task")


def read_exact(sock, size):
    chunks = bytearray()
    while len(chunks) < size:
        part = sock.recv(size - len(chunks))
        if not part:
            return None
        chunks.extend(part)
    return bytes(chunks)


def ensure_model():
    if not MODEL_PATH.exists():
        print("Downloading MediaPipe hand model…")
        urllib.request.urlretrieve(MODEL_URL, MODEL_PATH)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--host", default="0.0.0.0", help="listen address")
    parser.add_argument("--port", type=int, default=5010)
    parser.add_argument("--max-hands", type=int, default=2)
    args = parser.parse_args()
    ensure_model()

    BaseOptions = mp.tasks.BaseOptions
    HandLandmarker = mp.tasks.vision.HandLandmarker
    options = mp.tasks.vision.HandLandmarkerOptions(
        base_options=BaseOptions(model_asset_path=str(MODEL_PATH)),
        running_mode=mp.tasks.vision.RunningMode.VIDEO,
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
    print("Allow Python through Windows Firewall if prompted. Press Q in preview to quit.")

    with HandLandmarker.create_from_options(options) as landmarker:
        while True:
            conn, addr = server.accept()
            print(f"Phone connected: {addr[0]}")
            conn.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
            previous_ts = 0
            frames = 0
            fps_started = time.perf_counter()
            try:
                while True:
                    header = read_exact(conn, 4)
                    if header is None:
                        break
                    size = struct.unpack(">I", header)[0]
                    if size <= 0 or size > 8_000_000:
                        raise ValueError(f"Invalid frame size: {size}")
                    payload = read_exact(conn, size)
                    if payload is None:
                        break
                    encoded = np.frombuffer(payload, dtype=np.uint8)
                    bgr = cv2.imdecode(encoded, cv2.IMREAD_COLOR)
                    if bgr is None:
                        continue
                    rgb = cv2.cvtColor(bgr, cv2.COLOR_BGR2RGB)
                    mp_image = mp.Image(image_format=mp.ImageFormat.SRGB, data=rgb)
                    timestamp = max(int(time.monotonic() * 1000), previous_ts + 1)
                    previous_ts = timestamp
                    result = landmarker.detect_for_video(mp_image, timestamp)

                    for hand_index, landmarks in enumerate(result.hand_landmarks):
                        points = [(int(p.x * bgr.shape[1]), int(p.y * bgr.shape[0])) for p in landmarks]
                        for a, b in mp.tasks.vision.HandLandmarksConnections.HAND_CONNECTIONS:
                            cv2.line(bgr, points[a], points[b], (70, 220, 110), 2, cv2.LINE_AA)
                        for x, y in points:
                            cv2.circle(bgr, (x, y), 3, (40, 170, 255), -1, cv2.LINE_AA)
                        handed = result.handedness[hand_index][0].category_name
                        cv2.putText(bgr, handed, (points[0][0], max(24, points[0][1] - 12)),
                                    cv2.FONT_HERSHEY_SIMPLEX, 0.65, (255, 255, 255), 2, cv2.LINE_AA)

                    frames += 1
                    elapsed = time.perf_counter() - fps_started
                    if elapsed >= 1.0:
                        fps = frames / elapsed
                        frames = 0
                        fps_started = time.perf_counter()
                        cv2.putText(bgr, f"PC tracking: {fps:.1f} FPS | hands: {len(result.hand_landmarks)}",
                                    (12, 28), cv2.FONT_HERSHEY_SIMPLEX, 0.65, (30, 240, 240), 2, cv2.LINE_AA)
                        print(f"Tracking {fps:.1f} FPS | hands: {len(result.hand_landmarks)}")
                    cv2.imshow("Minecraft Head Tracking - PC", bgr)
                    if cv2.waitKey(1) & 0xFF in (ord("q"), 27):
                        conn.close()
                        server.close()
                        cv2.destroyAllWindows()
                        return
            except (ConnectionError, OSError, ValueError) as exc:
                print(f"Connection ended: {exc}")
            finally:
                conn.close()
                cv2.destroyAllWindows()


if __name__ == "__main__":
    main()
