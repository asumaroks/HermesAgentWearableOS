import base64
import importlib.util
import json
import pathlib
import unittest

spec = importlib.util.spec_from_file_location("device_bridge", pathlib.Path(__file__).parents[1] / "hermes_wear" / "bridge.py")
bridge = importlib.util.module_from_spec(spec)
spec.loader.exec_module(bridge)


class DeviceBridgeTest(unittest.TestCase):
    def test_declined_request_is_an_error(self):
        with self.assertRaises(ValueError):
            bridge.decode_reply({"error": "User declined"}, "location")

    def test_malformed_or_out_of_range_location_is_rejected(self):
        for latitude in (91, "nan", float("inf")):
            with self.assertRaises(ValueError):
                bridge.decode_reply({"value": json.dumps({"latitude": latitude, "longitude": 0, "accuracy_m": 50, "age_seconds": 0})}, "location")

    def test_location_includes_age_and_accuracy(self):
        data = {"latitude": 56.95, "longitude": 24.1, "accuracy_m": 150, "age_seconds": 20, "approximate": True}
        self.assertEqual(data, bridge.decode_reply({"value": json.dumps(data)}, "location"))

    def test_image_validates_size_mime_and_magic(self):
        valid = {"mime": "image/jpeg", "content_base64": base64.b64encode(b"\xff\xd8\xffdata").decode()}
        self.assertEqual(valid, bridge.decode_reply({"value": json.dumps(valid)}, "camera"))
        for mime, raw in (("text/html", b"hello"), ("image/jpeg", b"not a jpeg"), ("image/png", b"x" * (2 * 1024 * 1024 + 1))):
            with self.assertRaises(ValueError):
                bridge.decode_reply({"value": json.dumps({"mime": mime, "content_base64": base64.b64encode(raw).decode()})}, "camera")

    def test_device_allowlist_is_closed(self):
        with self.assertRaises(ValueError):
            bridge.decode_reply({"value": "{}"}, "shell")

    def test_missing_or_empty_reply_does_not_succeed(self):
        for data in (None, {}, {"value": ""}, {"value": "not-json"}):
            with self.assertRaises(ValueError):
                bridge.decode_reply(data, "location")


if __name__ == "__main__":
    unittest.main()
