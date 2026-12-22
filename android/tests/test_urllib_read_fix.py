"""Exercise the bundled engine's short-response behavior, without network access.

Run with the bundled yt-dlp zipapp as the first argument.
"""
import importlib.util
import pathlib
import sys
import urllib.request

sys.path.insert(0, sys.argv[1])
from yt_dlp.networking._urllib import UrllibResponseAdapter

plugin = pathlib.Path(__file__).resolve().parents[1] / 'app/src/main/assets/urllib_read_fix.py'
spec = importlib.util.spec_from_file_location('urllib_read_fix_test', plugin)
module = importlib.util.module_from_spec(spec)
spec.loader.exec_module(module)

response = UrllibResponseAdapter(urllib.request.urlopen('data:,hello%20world'))
assert response.read(512) == b'hello world'
assert response.closed
assert response.read(0) == b''
assert response.read() == b''

response = UrllibResponseAdapter(urllib.request.urlopen('data:,hello%20world'))
assert response.read(6) == b'hello '
assert response.read(0) == b''
assert response.read() == b'world'
assert response.read() == b''
print('short and partial response reads passed')
