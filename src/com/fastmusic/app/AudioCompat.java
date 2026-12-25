package com.fastmusic.app;

import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.os.Build;
import android.os.Handler;

/** 音频属性与音频焦点兼容（API 19 / 21 / 26 分支）。 */
final class AudioCompat {
    private AudioCompat() {
    }

    private static AudioAttributes attrs() {
        return new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build();
    }

    static void applyAttrs(MediaPlayer mp) {
        if (Build.VERSION.SDK_INT >= 21) {
            try {
                mp.setAudioAttributes(attrs());
                return;
            } catch (Throwable ignored) {
            }
        }
        try {
            mp.setAudioStreamType(AudioManager.STREAM_MUSIC);
        } catch (Throwable ignored) {
        }
    }

    /** 构造音频焦点请求：API 26+ 返回 AudioFocusRequest 对象；低版本返回 null。 */
    static Object buildFocusRequest(AudioManager.OnAudioFocusChangeListener l, Handler h) {
        if (Build.VERSION.SDK_INT >= 26) {
            try {
                return new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                        .setAudioAttributes(attrs())
                        .setOnAudioFocusChangeListener(l, h)
                        .setWillPauseWhenDucked(false)
                        .build();
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    static boolean request(AudioManager am, Object req, AudioManager.OnAudioFocusChangeListener l) {
        if (am == null) return false;
        try {
            if (Build.VERSION.SDK_INT >= 26 && req != null) {
                return am.requestAudioFocus((AudioFocusRequest) req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
            }
            return am.requestAudioFocus(l, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
                    == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
        } catch (Throwable e) {
            return false;
        }
    }

    static void abandon(AudioManager am, Object req, AudioManager.OnAudioFocusChangeListener l) {
        if (am == null) return;
        try {
            if (Build.VERSION.SDK_INT >= 26 && req != null) {
                am.abandonAudioFocusRequest((AudioFocusRequest) req);
            } else {
                am.abandonAudioFocus(l);
            }
        } catch (Throwable ignored) {
        }
    }
}