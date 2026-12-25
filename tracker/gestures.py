"""Simple gesture detection from 21 normalized hand landmarks."""
from math import dist

def pinch(landmarks, threshold=0.25):
    """Return whether thumb and index tips are close relative to palm width."""
    if len(landmarks) != 21:
        return False
    def point(i):
        p = landmarks[i]
        return (p["x"], p["y"], p["z"])
    width = dist(point(5), point(17))
    if width < 1e-6:
        return False
    return dist(point(4), point(8)) / width < threshold
