package com.fastmusic.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Handler;

/**
 * MediaSession 封装（仅 API 21+ 实例化）。
 * 单独成类，避免 Android 4.4 加载 PlaybackService 时解析不到 android.media.session.* 类型。
 */
final class SessionBridge {
    interface Host {
        void hostPlay();

        void hostPause();

        void hostNext();

        void hostPrev();

        void hostSeek(long ms);
    }

    private final MediaSession session;

    SessionBridge(Context ctx, Handler h, final Host host) {
        session = new MediaSession(ctx.getApplicationContext(), "FastMusic");
        session.setCallback(new MediaSession.Callback() {
            @Override
            public void onPlay() {
                host.hostPlay();
            }

            @Override
            public void onPause() {
                host.hostPause();
            }

            @Override
            public void onStop() {
                host.hostPause();
            }

            @Override
            public void onSkipToNext() {
                host.hostNext();
            }

            @Override
            public void onSkipToPrevious() {
                host.hostPrev();
            }

            @Override
            public void onSeekTo(long pos) {
                host.hostSeek(pos);
            }
        }, h);
        try {
            session.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS
                    | MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS);
        } catch (Throwable ignored) {
        }
        session.setActive(true);
    }

    Object token() {
        return session.getSessionToken();
    }

    void update(Song s, boolean playing, long posMs, long durMs, Bitmap cover, String lrcRaw) {
        try {
            MediaMetadata.Builder mb = new MediaMetadata.Builder();
            if (s != null) {
                mb.putString(MediaMetadata.METADATA_KEY_TITLE, s.titleText());
                mb.putString(MediaMetadata.METADATA_KEY_ARTIST, s.artistText());
                mb.putString(MediaMetadata.METADATA_KEY_ALBUM, s.albumText());
                mb.putString(MediaMetadata.METADATA_KEY_MEDIA_ID, String.valueOf(s.id));
                mb.putString(MediaMetadata.METADATA_KEY_MEDIA_URI, s.uri);
                mb.putLong(MediaMetadata.METADATA_KEY_DURATION, durMs);
                if (cover != null) mb.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, cover);
                // 极速桌面 DockData 约定：标准 LYRICS + lyricInfo JSON（lyric / rawLyric）
                String raw = lrcRaw == null ? "" : lrcRaw;
                mb.putString("android.media.metadata.LYRICS", raw);
                String esc = raw.replace("\\", "\\\\")
                        .replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "");
                mb.putString("lyricInfo", "{\"lyric\":\"" + esc + "\",\"rawLyric\":\"" + esc + "\"}");
            }
            session.setMetadata(mb.build());

            long actions = PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_PLAY
                    | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_SKIP_TO_NEXT
                    | PlaybackState.ACTION_SKIP_TO_PREVIOUS | PlaybackState.ACTION_SEEK_TO;
            int st = playing ? PlaybackState.STATE_PLAYING
                    : (s != null ? PlaybackState.STATE_PAUSED : PlaybackState.STATE_NONE);
            PlaybackState.Builder pb = new PlaybackState.Builder()
                    .setActions(actions)
                    .setState(st, posMs, playing ? 1f : 0f)
                    .setBufferedPosition(durMs);
            session.setPlaybackState(pb.build());
        } catch (Throwable ignored) {
        }
    }

    void release() {
        try {
            session.setActive(false);
            session.release();
        } catch (Throwable ignored) {
        }
    }
}