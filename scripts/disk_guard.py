"""Refuse new local build work below a 1 GiB free-space reserve."""
import shutil
import sys

FLOOR = 1024**3


def has_capacity(free_bytes):
    return free_bytes >= FLOOR


if __name__ == '__main__':
    free = shutil.disk_usage('/').free
    print(f'free_bytes={free}; reserve_bytes={FLOOR}; capacity_ok={has_capacity(free)}')
    sys.exit(0 if has_capacity(free) else 1)
