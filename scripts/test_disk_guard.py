import importlib.util
from pathlib import Path
import unittest

class DiskGuardTest(unittest.TestCase):
    def load_guard(self):
        path = Path(__file__).with_name('disk_guard.py')
        self.assertTrue(path.is_file(), 'Disk capacity guard is not implemented')
        spec = importlib.util.spec_from_file_location('disk_guard', path)
        module = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(module)
        return module

    def test_floor_prevents_new_build_when_below_one_gib(self):
        guard = self.load_guard()
        self.assertFalse(guard.has_capacity(1024**3 - 1))

    def test_floor_allows_build_at_exact_one_gib(self):
        guard = self.load_guard()
        self.assertTrue(guard.has_capacity(1024**3))

if __name__ == '__main__':
    unittest.main()
