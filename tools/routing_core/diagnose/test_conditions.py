import gzip
import json
import struct
import unittest
from unittest.mock import patch

import conditions


class CoreReadTest(unittest.TestCase):
    def test_split_inside_id(self):
        body = b"DMCORE03" + struct.pack("<3I", 1, 2, 5) + bytes(96) + struct.pack("<5q", 10, 20, 30, 40, 50)
        parts = [body[i:i+64] for i in range(0, len(body), 64)]

        def chunk(name, sha):
            if name == "routing-core.json":
                return json.dumps({"files": [{"name": "uk.dmcore", "parts": [
                    {"name": str(i), "sha256": "x", "raw": len(p)} for i, p in enumerate(parts)]}]})
            return gzip.compress(parts[int(name)])

        with patch.object(conditions, "fetch", chunk):
            self.assertEqual(list(conditions.way_ids()), [10, 20, 30, 40, 50])
