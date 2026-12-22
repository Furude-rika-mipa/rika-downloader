"""Anonymous Douyin extractor based on yt-dlp PR 17826 (Unlicense).

Upstream: https://github.com/yt-dlp/yt-dlp/pull/17826
This handles publicly accessible videos without using browser account data.
"""
import hashlib
import json
import time
import urllib.parse
import uuid

from yt_dlp.extractor.tiktok import DouyinIE
from yt_dlp.utils import ExtractorError, traverse_obj

__all__ = []  # Extend the built-in extractor without registering a second handler.


class AndroidDouyinIE(DouyinIE, plugin_name='android_guest'):
    _SEC_SALT = 'A96D855A08C0A9707F8BEF0D9A527E4E'
    _AID = 6383

    def _real_extract(self, url):
        video_id = self._match_id(url)
        cookies = self._get_cookies(self._WEBPAGE_HOST)
        if not cookies.get('passport_csrf_token'):
            self._set_cookie('.douyin.com', 'passport_csrf_token', uuid.uuid4().hex)
        if not cookies.get('ttwid'):
            self._request_webpage(f'{self._WEBPAGE_HOST}ttwid/register', video_id, data=json.dumps({
                'aid': self._AID, 'service': 'www.douyin.com',
            }).encode(), headers={'content-type': 'application/json'})
        if not self._get_cookies(self._WEBPAGE_HOST).get('ttwid'):
            raise ExtractorError('Unable to establish guest session', expected=True)
        cookies = self._get_cookies(self._WEBPAGE_HOST)
        guest = traverse_obj(cookies, (('uifid', 'uifid_temp', 'uifidtemp', 'UIFID', 'UIFID_TEMP', 'UIFIDTEMP'), 'value'), get_all=False)
        if not guest:
            guest = self._request_webpage(self._WEBPAGE_HOST, video_id).headers.get('x-tt-trace-host')
        if not guest:
            raise ExtractorError('Unable to establish guest session', expected=True)
        timestamp = str(int(time.time()))
        query = {'aweme_id': video_id, 'aid': self._AID, 'uifid': guest, 'timestamp': timestamp}
        encoded = urllib.parse.urlencode(query)
        query['x-secsdk-web-signature'] = hashlib.md5(f'{guest}_{timestamp}_{self._SEC_SALT}_{encoded}'.encode()).hexdigest()
        detail = traverse_obj(self._download_json(
            'https://www.douyin.com/aweme/v1/web/aweme/detail/', video_id,
            'Downloading web detail JSON', 'Failed to download web detail JSON', query=query, fatal=False),
            ('aweme_detail', {dict}))
        if not detail:
            raise ExtractorError('Douyin guest request did not return video information', expected=True)
        return {**self._parse_aweme_video_app(detail), 'http_headers': {'Referer': self._WEBPAGE_HOST}}
