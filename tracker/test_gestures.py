import unittest
from gestures import pinch

class PinchTest(unittest.TestCase):
    def test_missing(self):
        self.assertFalse(pinch([]))

    def test_pinch(self):
        points = [{"x": 0.0, "y": 0.0, "z": 0.0} for _ in range(21)]
        points[17]["x"] = 1.0
        self.assertTrue(pinch(points))
        points[8]["x"] = 0.8
        self.assertFalse(pinch(points))

    def test_degenerate(self):
        points = [{"x": 0, "y": 0, "z": 0} for _ in range(21)]
        self.assertFalse(pinch(points))

if __name__ == "__main__":
    unittest.main()
