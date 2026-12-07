package com.tfnews.studio;

/*
 * Writes the exported video with the phone's own hardware:
 *  - the picture arrives already encoded as H.264 by the phone's hardware video encoder
 *    (WebCodecs inside the page), one frame at a time;
 *  - the sound arrives as raw PCM and is encoded to AAC here with the phone's MediaCodec encoder;
 *  - MediaMuxer puts both into one MP4 file, which is then saved to Movies/TF News Studio.
 * Nothing is kept in memory: every frame goes straight to the file, so long videos are fine.
 */

import android.content.ContentValues;
import android.content.Context;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;

public class TFEncoder {

    private static TFEncoder cur;

    public static synchronized boolean busy() { return cur != null; }

    private static class Sample {
        final boolean video; final byte[] data; final long pts; final int flags;
        Sample(boolean v, byte[] d, long p, int f) { video = v; data = d; pts = p; flags = f; }
    }

    private final Context ctx;
    private final File file;
    private final String name;
    private final int width, height, fps;
    private MediaMuxer mux;
    private MediaFormat vFmt, aFmt;
    private int vTrack = -1, aTrack = -1;
    private boolean started = false;
    private final ArrayList<Sample> pend = new ArrayList<>();
    private long lastVPts = -1, lastAPts = -1;
    private int frames = 0;

    private MediaCodec aac;
    private final int sampleRate, channels;
    private long aSamples = 0;
    private boolean audioEos = false;
    private final MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();

    private TFEncoder(Context c, String name, int w, int h, int fps, int sr, int ch, boolean audio) throws Exception {
        ctx = c.getApplicationContext();
        this.name = name; width = w; height = h; this.fps = fps;
        sampleRate = sr; channels = Math.max(1, Math.min(2, ch));
        File dir = new File(ctx.getCacheDir(), "export");
        dir.mkdirs();
        File[] old = dir.listFiles();
        if (old != null) for (File f : old) f.delete();
        file = new File(dir, "video.mp4");
        mux = new MediaMuxer(file.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
        if (audio) {
            MediaFormat f = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, channels);
            f.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC);
            f.setInteger(MediaFormat.KEY_BIT_RATE, 160000);
            f.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 65536);
            aac = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC);
            aac.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            aac.start();
        }
    }

    /* ---------------- called from the page ---------------- */

    public static synchronized String start(Context c, String name, int w, int h, int fps, int sr, int ch, boolean audio) {
        if (cur != null) cur.release(true);
        cur = null;
        try {
            cur = new TFEncoder(c, name, w, h, fps, sr, ch, audio);
            return "ok";
        } catch (Throwable e) {
            cur = null;
            return "fail: " + e.getMessage();
        }
    }

    /** avcC box (decoder description) from the page, when the encoder gives one. */
    public static synchronized void avcC(byte[] d) {
        if (cur == null || cur.vFmt != null || d == null || d.length < 8) return;
        try {
            int p = 5, nSps = d[p++] & 0x1f;
            byte[] sps = null, pps = null;
            for (int i = 0; i < nSps; i++) {
                int len = ((d[p] & 0xff) << 8) | (d[p + 1] & 0xff); p += 2;
                if (sps == null) { sps = new byte[len]; System.arraycopy(d, p, sps, 0, len); }
                p += len;
            }
            int nPps = d[p++] & 0xff;
            for (int i = 0; i < nPps; i++) {
                int len = ((d[p] & 0xff) << 8) | (d[p + 1] & 0xff); p += 2;
                if (pps == null) { pps = new byte[len]; System.arraycopy(d, p, pps, 0, len); }
                p += len;
            }
            if (sps != null && pps != null) cur.setVideoFormat(sps, pps);
        } catch (Throwable ignored) { }
    }

    public static synchronized boolean video(byte[] data, long pts, boolean key) {
        if (cur == null) return false;
        try { cur.onVideo(data, pts, key); return true; } catch (Throwable e) { return false; }
    }

    public static synchronized boolean audio(byte[] pcm) {
        if (cur == null) return false;
        try { cur.onAudio(pcm); return true; } catch (Throwable e) { return false; }
    }

    /** Finishes the file and saves it. Returns the saved file's address, or null. */
    public static synchronized Uri finish(Context c) throws Exception {
        TFEncoder e = cur;
        if (e == null) throw new Exception("no export");
        cur = null;
        try {
            e.end();
            if (e.frames == 0) throw new Exception("no frames");
            return e.publish();
        } finally {
            e.release(false);
            try { e.file.delete(); } catch (Throwable ignored) { }
        }
    }

    public static synchronized void cancel() {
        if (cur != null) {
            cur.release(true);
            cur = null;
        }
    }

    /* ---------------- video ---------------- */

    private void setVideoFormat(byte[] sps, byte[] pps) {
        MediaFormat f = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height);
        f.setByteBuffer("csd-0", ByteBuffer.wrap(withStart(sps)));
        f.setByteBuffer("csd-1", ByteBuffer.wrap(withStart(pps)));
        f.setInteger(MediaFormat.KEY_FRAME_RATE, fps);
        vFmt = f;
        tryStart();
    }

    private static byte[] withStart(byte[] nal) {
        byte[] o = new byte[nal.length + 4];
        o[3] = 1;
        System.arraycopy(nal, 0, o, 4, nal.length);
        return o;
    }

    /** Finds SPS / PPS in an Annex-B keyframe. */
    private void scanParams(byte[] d) {
        byte[] sps = null, pps = null;
        int n = d.length, i = 0;
        ArrayList<int[]> nals = new ArrayList<>();
        while (i + 3 < n) {
            if (d[i] == 0 && d[i + 1] == 0 && (d[i + 2] == 1 || (d[i + 2] == 0 && i + 3 < n && d[i + 3] == 1))) {
                int s = d[i + 2] == 1 ? i + 3 : i + 4;
                nals.add(new int[]{i, s});
                i = s;
            } else i++;
        }
        for (int k = 0; k < nals.size(); k++) {
            int s = nals.get(k)[1];
            int e = k + 1 < nals.size() ? nals.get(k + 1)[0] : n;
            if (s >= e) continue;
            int type = d[s] & 0x1f;
            if (type == 7 && sps == null) { sps = new byte[e - s]; System.arraycopy(d, s, sps, 0, e - s); }
            if (type == 8 && pps == null) { pps = new byte[e - s]; System.arraycopy(d, s, pps, 0, e - s); }
        }
        if (sps != null && pps != null) setVideoFormat(sps, pps);
    }

    private void onVideo(byte[] data, long pts, boolean key) {
        if (vFmt == null) {
            if (!key) return;
            scanParams(data);
            if (vFmt == null) return;
        }
        if (pts <= lastVPts) pts = lastVPts + 1000;
        lastVPts = pts;
        frames++;
        write(new Sample(true, data, pts, key ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0));
    }

    /* ---------------- sound ---------------- */

    private void onAudio(byte[] pcm) {
        if (aac == null || audioEos) return;
        int off = 0;
        int guard = 0;
        while (off < pcm.length && guard++ < 400) {
            int idx = aac.dequeueInputBuffer(10000);
            if (idx < 0) { drainAudio(false); continue; }
            ByteBuffer b = aac.getInputBuffer(idx);
            b.clear();
            int len = Math.min(b.remaining(), pcm.length - off);
            len -= len % (2 * channels);
            if (len <= 0) { aac.queueInputBuffer(idx, 0, 0, ptsNow(), 0); break; }
            b.put(pcm, off, len);
            aac.queueInputBuffer(idx, 0, len, ptsNow(), 0);
            aSamples += len / (2 * channels);
            off += len;
            drainAudio(false);
        }
    }

    private long ptsNow() { return aSamples * 1000000L / sampleRate; }

    private void drainAudio(boolean toEnd) {
        if (aac == null) return;
        int idle = 0;
        while (true) {
            int idx = aac.dequeueOutputBuffer(info, toEnd ? 10000 : 0);
            if (idx == MediaCodec.INFO_TRY_AGAIN_LATER) {
                if (!toEnd || ++idle > 200) return;
                continue;
            }
            if (idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                aFmt = aac.getOutputFormat();
                tryStart();
                continue;
            }
            if (idx < 0) continue;
            ByteBuffer b = aac.getOutputBuffer(idx);
            boolean eos = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
            if ((info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && info.size > 0 && b != null) {
                byte[] d = new byte[info.size];
                b.position(info.offset);
                b.get(d, 0, info.size);
                long pts = info.presentationTimeUs;
                if (pts <= lastAPts) pts = lastAPts + 1;
                lastAPts = pts;
                write(new Sample(false, d, pts, 0));
            }
            aac.releaseOutputBuffer(idx, false);
            if (eos) return;
        }
    }

    /* ---------------- file ---------------- */

    private void tryStart() {
        if (started || vFmt == null) return;
        if (aac != null && aFmt == null) return;
        vTrack = mux.addTrack(vFmt);
        if (aFmt != null) aTrack = mux.addTrack(aFmt);
        mux.start();
        started = true;
        for (Sample s : pend) put(s);
        pend.clear();
    }

    private void write(Sample s) {
        if (!started) { pend.add(s); return; }
        put(s);
    }

    private final MediaCodec.BufferInfo wi = new MediaCodec.BufferInfo();

    private void put(Sample s) {
        int t = s.video ? vTrack : aTrack;
        if (t < 0) return;
        wi.set(0, s.data.length, s.pts, s.flags);
        mux.writeSampleData(t, ByteBuffer.wrap(s.data), wi);
    }

    private void end() {
        if (aac != null && !audioEos) {
            audioEos = true;
            try {
                int idx = aac.dequeueInputBuffer(50000);
                if (idx >= 0) aac.queueInputBuffer(idx, 0, 0, ptsNow(), MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                drainAudio(true);
            } catch (Throwable ignored) { }
        }
        if (!started && vFmt != null) {
            // the sound never started: save the picture alone
            aFmt = null;
            if (aac != null) { try { aac.stop(); aac.release(); } catch (Throwable ignored) { } aac = null; }
            tryStart();
        }
        if (started) mux.stop();
    }

    private Uri publish() throws Exception {
        ContentValues cv = new ContentValues();
        cv.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
        cv.put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4");
        cv.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/TF News Studio");
        cv.put(MediaStore.MediaColumns.IS_PENDING, 1);
        Uri uri = ctx.getContentResolver().insert(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), cv);
        if (uri == null) throw new Exception("could not create the file");
        try (OutputStream out = ctx.getContentResolver().openOutputStream(uri);
             InputStream in = new FileInputStream(file)) {
            byte[] buf = new byte[1 << 17];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        } catch (Exception e) {
            try { ctx.getContentResolver().delete(uri, null, null); } catch (Throwable ignored) { }
            throw e;
        }
        ContentValues done = new ContentValues();
        done.put(MediaStore.MediaColumns.IS_PENDING, 0);
        ctx.getContentResolver().update(uri, done, null, null);
        return uri;
    }

    private void release(boolean deleteFile) {
        try { if (aac != null) { aac.stop(); aac.release(); } } catch (Throwable ignored) { }
        aac = null;
        try { if (mux != null) { if (started && deleteFile) { try { mux.stop(); } catch (Throwable ignored) { } } mux.release(); } } catch (Throwable ignored) { }
        mux = null;
        if (deleteFile) try { file.delete(); } catch (Throwable ignored) { }
    }
}
