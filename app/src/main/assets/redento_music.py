"""Keep the song credits present in YouTube Music's flat search results."""
from yt_dlp.extractor.youtube import YoutubeMusicSearchURLIE
from yt_dlp.utils import parse_duration, traverse_obj


class RedentoMusicSearchIE(YoutubeMusicSearchURLIE, plugin_name='redento'):
    def _music_reponsive_list_entry(self, renderer):
        row = super()._music_reponsive_list_entry(renderer)
        if not row or not renderer.get('playlistItemData', {}).get('videoId'):
            return row
        for column in renderer.get('flexColumns', [])[1:]:
            runs = traverse_obj(column, ('musicResponsiveListItemFlexColumnRenderer', 'text', 'runs')) or []
            for run in runs:
                target = traverse_obj(run, ('navigationEndpoint', 'browseEndpoint')) or {}
                page = traverse_obj(target, ('browseEndpointContextSupportedConfigs',
                                             'browseEndpointContextMusicConfig', 'pageType'))
                text = run.get('text')
                if not text:
                    continue
                if page == 'MUSIC_PAGE_TYPE_ARTIST' and not row.get('artist'):
                    row.update(artist=text, channel_id=target.get('browseId'))
                elif page == 'MUSIC_PAGE_TYPE_ALBUM':
                    row.update(album=text, album_id=target.get('browseId'))
                elif page == 'MUSIC_PAGE_TYPE_GENRE':
                    row['genre'] = text
                elif ':' in text and not target:
                    duration = parse_duration(text)
                    if duration:
                        row['duration'] = duration
        thumbs = traverse_obj(renderer, ('thumbnail', 'musicThumbnailRenderer', 'thumbnail', 'thumbnails'))
        if thumbs:
            row['thumbnails'] = thumbs
        return row


class RedentoReleasesIE(YoutubeMusicSearchURLIE):
    IE_NAME = 'redento:releases'
    _VALID_URL = r'redento:releases$'

    def _albums(self, data):
        tabs = traverse_obj(data, ('contents', 'singleColumnBrowseResultsRenderer', 'tabs')) or []
        for tab in tabs:
            sections = traverse_obj(tab, ('tabRenderer', 'content', 'sectionListRenderer', 'contents')) or []
            for section in sections:
                items = traverse_obj(section, ('gridRenderer', 'items')) or traverse_obj(
                    section, ('musicCarouselShelfRenderer', 'contents')) or []
                for item in items:
                    card = item.get('musicTwoRowItemRenderer') or {}
                    album_id = traverse_obj(card, ('navigationEndpoint', 'browseEndpoint', 'browseId'))
                    title = self._get_text(card, 'title')
                    if album_id and album_id.startswith('MPRE') and title:
                        yield self.url_result(
                            f'https://music.youtube.com/browse/{album_id}', ie='YoutubeTab',
                            video_id=album_id, video_title=title,
                            thumbnails=traverse_obj(card, ('thumbnailRenderer', 'musicThumbnailRenderer',
                                                           'thumbnail', 'thumbnails')) or [])

    def _real_extract(self, url):
        browse_id = 'FEmusic_new_releases_albums'
        client = 'web_music'
        config = self._download_ytcfg(client, browse_id) if not self.skip_webpage else {}
        data = self._extract_response(
            browse_id, {'browseId': browse_id}, default_client=client, ytcfg=config,
            headers=self.generate_api_headers(ytcfg=config, default_client=client), check_get_keys=('contents',))
        return self.playlist_result(self._albums(data), browse_id, 'Lançamentos')


class RedentoSmokeIE(YoutubeMusicSearchURLIE):
    """Exercise the installed upstream dispatcher with an offline music shelf."""
    IE_NAME = 'redento:smoke'
    _VALID_URL = r'redento:smoke$'

    def _real_extract(self, url):
        def column(text, page=None):
            run = {'text': text}
            if page:
                run['navigationEndpoint'] = {'browseEndpoint': {
                    'browseEndpointContextSupportedConfigs': {
                        'browseEndpointContextMusicConfig': {'pageType': 'MUSIC_PAGE_TYPE_' + page}}}}
            return {'musicResponsiveListItemFlexColumnRenderer': {'text': {'runs': [run]}}}

        song = {'playlistItemData': {'videoId': 'abcdefghijk'},
                'flexColumns': [column('Probe'), column('Probe Artist', 'ARTIST'),
                                column('Probe Album', 'ALBUM'), column('2:03')]}
        shelf = {'contents': [{'musicShelfRenderer': {'contents': [{'musicResponsiveListItemRenderer': song}]}}]}
        parser = self._downloader.get_info_extractor(YoutubeMusicSearchURLIE.ie_key())
        return self.playlist_result(parser._extract_entries(shelf, []), 'probe', 'Plugin probe')


class RedentoYtmApiIE(YoutubeMusicSearchURLIE):
    IE_NAME = 'redento:ytmusicapi'
    _VALID_URL = r'redento:ytmusicapi:(?P<id>.+)$'

    def _real_extract(self, url):
        import sys
        from pathlib import Path
        from urllib.parse import unquote
        vendor = str(Path(__file__).resolve().parents[2] / 'python')
        if vendor not in sys.path:
            sys.path.insert(0, vendor)
        from ytmusicapi import YTMusic
        query = unquote(self._match_id(url))
        entries = []
        for row in YTMusic().search(query, filter='songs', limit=20):
            video = row.get('videoId')
            if not video:
                continue
            artists = row.get('artists') or [{}]
            album = row.get('album') or {}
            entries.append(self.url_result(
                'https://www.youtube.com/watch?v=' + video, ie='Youtube',
                video_id=video, video_title=row.get('title'),
                artist=', '.join(a['name'] for a in artists if a.get('name')),
                channel_id=artists[0].get('id'), album=album.get('name'), album_id=album.get('id'),
                duration=row.get('duration_seconds'), thumbnails=row.get('thumbnails')))
        return self.playlist_result(entries, playlist_id='ytmusicapi')


class RedentoLyricsIE(YoutubeMusicSearchURLIE):
    IE_NAME = 'redento:lyrics'
    _VALID_URL = r'redento:lyrics:(?P<id>[A-Za-z0-9_-]{11})$'

    def _real_extract(self, url):
        import sys
        from pathlib import Path
        vendor = str(Path(__file__).resolve().parents[2] / 'python')
        if vendor not in sys.path:
            sys.path.insert(0, vendor)
        from ytmusicapi import YTMusic
        video = self._match_id(url)
        music = YTMusic()
        browse = music.get_watch_playlist(videoId=video, limit=1).get('lyrics')
        text = ''
        if browse:
            try:
                response = music.get_lyrics(browse, timestamps=True)
            except (KeyError, TypeError, ValueError):
                response = None
            if not response:
                response = music.get_lyrics(browse)
            rows = (response or {}).get('lyrics')
            if isinstance(rows, list):
                lines = []
                for row in rows:
                    minute, rest = divmod(max(0, int(row.start_time)), 60000)
                    second, ms = divmod(rest, 1000)
                    line = f'[{minute:02}:{second:02}.{ms:03}]{row.text.strip()}'
                    end = getattr(row, 'end_time', None)
                    if end is not None and str(end).isdigit() and int(end) > int(row.start_time):
                        minute, rest = divmod(int(end), 60000)
                        second, ms = divmod(rest, 1000)
                        line += f'<{minute:02}:{second:02}.{ms:03}>'
                    lines.append(line)
                text = '\n'.join(lines)
            elif isinstance(rows, str):
                text = rows
        return self.playlist_result([], playlist_id=video, playlist_title='Lyrics', description=text)


class RedentoArtistsIE(YoutubeMusicSearchURLIE):
    IE_NAME = 'redento:artists'
    _VALID_URL = r'redento:(?P<mode>artists|similar):(?P<id>.+)$'

    def _real_extract(self, url):
        import sys
        from pathlib import Path
        from urllib.parse import unquote
        vendor = str(Path(__file__).resolve().parents[2] / 'python')
        if vendor not in sys.path:
            sys.path.insert(0, vendor)
        from ytmusicapi import YTMusic
        query = unquote(self._match_id(url))
        client = YTMusic()
        rows = client.search(query, filter='artists', limit=12)
        if self._match_valid_url(url).group('mode') == 'similar':
            seed = next((r for r in rows if r.get('browseId') and
                         (r.get('artist') or r.get('title') or '').strip().casefold() == query.strip().casefold()), None)
            rows = ((client.get_artist(seed['browseId']).get('related') or {}).get('results') or []) if seed else []
        entries = []
        for row in rows:
            channel = row.get('browseId')
            name = row.get('artist') or row.get('title')
            if channel and channel.startswith('UC') and name:
                entries.append(self.url_result('https://www.youtube.com/channel/' + channel,
                    video_id=channel, video_title=name, thumbnails=row.get('thumbnails') or []))
        return self.playlist_result(entries, playlist_id='redento-artists')
