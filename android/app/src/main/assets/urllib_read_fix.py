"""Backport the closed-response read fix from yt-dlp PR 15049 (Unlicense).

The bundled yt-dlp is 2025.11.12, before the upstream fix was merged.
See https://github.com/yt-dlp/yt-dlp/pull/15049.
"""
from yt_dlp.networking._urllib import UrllibResponseAdapter

__all__ = []

_upstream_read = UrllibResponseAdapter.read

if not getattr(_upstream_read, '_rika_closed_read_fix', False):
    def _read_if_open(self, amt=None):
        if self.closed:
            return b''
        return _upstream_read(self, amt)

    _read_if_open._rika_closed_read_fix = True
    UrllibResponseAdapter.read = _read_if_open
