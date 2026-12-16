package org.androshogi.ui.main;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.SoundPool;

import org.androshogi.R;

/** Owns the low-latency sound used when one move is played on the board. */
final class MoveSoundPlayer {
    private final SoundPool soundPool;
    private final int soundId;
    // Constructed on the main looper, which also receives the SoundPool callback.
    private boolean loaded;
    private boolean pending;
    private boolean released;

    MoveSoundPlayer(Context context) {
        AudioAttributes attributes = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build();
        soundPool = new SoundPool.Builder()
                .setMaxStreams(1)
                .setAudioAttributes(attributes)
                .build();
        soundPool.setOnLoadCompleteListener((pool, sampleId, status) -> {
            if (released || status != 0) return;
            loaded = true;
            if (pending) {
                pending = false;
                play();
            } else {
                // Prime the first playback at zero volume. A move takes priority
                // over this stream even if it arrives during warm-up.
                pool.play(sampleId, 0f, 0f, 0, 0, 1f);
            }
        });
        soundId = soundPool.load(context.getApplicationContext(), R.raw.koma_sound, 1);
    }

    void play() {
        if (released || soundId == 0) return;
        if (!loaded) {
            pending = true;
            return;
        }
        soundPool.play(soundId, 1f, 1f, 1, 0, 1f);
    }

    void release() {
        if (released) return;
        released = true;
        pending = false;
        soundPool.setOnLoadCompleteListener(null);
        soundPool.release();
    }
}
