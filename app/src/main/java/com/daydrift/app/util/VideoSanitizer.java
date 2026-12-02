package com.daydrift.app.util;

import android.content.Context;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.media.MediaMuxer;
import android.os.Build;
import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.nio.ByteBuffer;

/**
 * Sanitizes wallpaper video files by copying ONLY the video stream into a
 * clean,
 * audio-free MP4 container with zero re-encoding and full orientation/FPS
 * preservation.
 */
public class VideoSanitizer {
    private static final String TAG = "VideoSanitizer";

    public static class VideoMetadata {
        public final int width;
        public final int height;
        public final long durationMs;
        public final float fps;
        public final boolean isSilent;
        public final long sizeBytes;

        public VideoMetadata(int width, int height, long durationMs, float fps, boolean isSilent, long sizeBytes) {
            this.width = width;
            this.height = height;
            this.durationMs = durationMs;
            this.fps = fps;
            this.isSilent = isSilent;
            this.sizeBytes = sizeBytes;
        }
    }

    public static boolean needsSanitization(String path) {
        if (path == null)
            return false;
        File f = new File(path);
        if (!f.exists() || f.getName().startsWith("silent_"))
            return false;
        MediaExtractor extractor = new MediaExtractor();
        try {
            extractor.setDataSource(path);
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                String mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("audio/")) {
                    return true;
                }
            }
            return false;
        } catch (Exception e) {
            return false;
        } finally {
            try {
                extractor.release();
            } catch (Exception ignored) {
            }
        }
    }

    public static VideoMetadata probeVideo(String path) {
        int w = 0;
        int h = 0;
        long durMs = 0;
        float fps = 60.0f;
        boolean hasAudio = false;
        long size = 0;

        if (path == null)
            return new VideoMetadata(0, 0, 0, 60f, true, 0);
        File f = new File(path);
        if (!f.exists())
            return new VideoMetadata(0, 0, 0, 60f, true, 0);
        size = f.length();

        MediaExtractor extractor = new MediaExtractor();
        try {
            extractor.setDataSource(path);
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                MediaFormat format = extractor.getTrackFormat(i);
                String mime = format.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("video/") && w == 0) {
                    if (format.containsKey(MediaFormat.KEY_WIDTH)) {
                        w = format.getInteger(MediaFormat.KEY_WIDTH);
                    }
                    if (format.containsKey(MediaFormat.KEY_HEIGHT)) {
                        h = format.getInteger(MediaFormat.KEY_HEIGHT);
                    }
                    if (format.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                        try {
                            fps = format.getInteger(MediaFormat.KEY_FRAME_RATE);
                        } catch (Exception e) {
                            try {
                                fps = format.getFloat(MediaFormat.KEY_FRAME_RATE);
                            } catch (Exception ignored) {
                            }
                        }
                    }
                } else if (mime != null && mime.startsWith("audio/")) {
                    hasAudio = true;
                }
            }
        } catch (Exception ignored) {
        } finally {
            try {
                extractor.release();
            } catch (Exception ignored) {
            }
        }

        MediaMetadataRetriever mmr = new MediaMetadataRetriever();
        try (FileInputStream fis = new FileInputStream(f)) {
            mmr.setDataSource(fis.getFD());
            String durStr = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            if (durStr != null)
                durMs = Long.parseLong(durStr);
            if (w == 0 || h == 0) {
                String wStr = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH);
                String hStr = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT);
                if (wStr != null)
                    w = Integer.parseInt(wStr);
                if (hStr != null)
                    h = Integer.parseInt(hStr);
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && fps <= 0f) {
                String captureRate = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE);
                if (captureRate != null)
                    fps = Float.parseFloat(captureRate);
            }
        } catch (Exception ignored) {
        } finally {
            try {
                mmr.release();
            } catch (Exception ignored) {
            }
        }

        if (fps <= 0f)
            fps = 60.0f;
        return new VideoMetadata(w, h, durMs, fps, !hasAudio, size);
    }

    public static String sanitizeVideo(Context context, String originalPath) {
        if (originalPath == null)
            return null;
        File origFile = new File(originalPath);
        if (!origFile.exists())
            return originalPath;

        if (origFile.getName().startsWith("silent_")) {
            return originalPath;
        }

        MediaExtractor extractor = new MediaExtractor();
        MediaMuxer muxer = null;
        try {
            extractor.setDataSource(originalPath);
            int trackCount = extractor.getTrackCount();
            int videoTrackIndex = -1;
            boolean hasAudio = false;

            for (int i = 0; i < trackCount; i++) {
                MediaFormat format = extractor.getTrackFormat(i);
                String mime = format.getString(MediaFormat.KEY_MIME);
                if (mime != null) {
                    if (mime.startsWith("video/") && videoTrackIndex == -1) {
                        videoTrackIndex = i;
                    } else if (mime.startsWith("audio/")) {
                        hasAudio = true;
                    }
                }
            }

            if (!hasAudio || videoTrackIndex == -1) {
                return originalPath;
            }

            File outDir = new File(context.getFilesDir(), "user_media");
            if (!outDir.exists())
                outDir.mkdirs();
            File outFile = new File(outDir, "silent_" + origFile.getName());

            if (outFile.exists() && outFile.length() > 0) {
                return outFile.getAbsolutePath();
            }

            extractor.selectTrack(videoTrackIndex);
            MediaFormat videoFormat = extractor.getTrackFormat(videoTrackIndex);

            muxer = new MediaMuxer(outFile.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            if (videoFormat.containsKey(MediaFormat.KEY_ROTATION)) {
                int rotation = videoFormat.getInteger(MediaFormat.KEY_ROTATION);
                muxer.setOrientationHint(rotation);
            }
            int muxerVideoTrack = muxer.addTrack(videoFormat);
            muxer.start();

            int bufSize = 4 * 1024 * 1024;
            if (videoFormat.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                bufSize = Math.max(bufSize, videoFormat.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE));
            }
            ByteBuffer buffer = ByteBuffer.allocateDirect(bufSize);
            MediaCodec.BufferInfo bufferInfo = new MediaCodec.BufferInfo();

            while (true) {
                int sampleSize = extractor.readSampleData(buffer, 0);
                if (sampleSize < 0) {
                    break;
                }
                bufferInfo.offset = 0;
                bufferInfo.size = sampleSize;
                bufferInfo.presentationTimeUs = extractor.getSampleTime();
                int sampleFlags = extractor.getSampleFlags();
                int codecFlags = 0;
                if ((sampleFlags & MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                    codecFlags |= MediaCodec.BUFFER_FLAG_KEY_FRAME;
                }
                if ((sampleFlags & MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME) != 0) {
                    codecFlags |= MediaCodec.BUFFER_FLAG_PARTIAL_FRAME;
                }
                bufferInfo.flags = codecFlags;

                muxer.writeSampleData(muxerVideoTrack, buffer, bufferInfo);
                extractor.advance();
            }

            muxer.stop();
            muxer.release();
            muxer = null;

            // Remove old bloated un-sanitized raw copy once silent output succeeds
            if (outFile.exists() && outFile.length() > 0) {
                try {
                    origFile.delete();
                } catch (Exception ignored) {
                }
                Log.i(TAG, "Successfully stripped audio track: " + outFile.getAbsolutePath());
                return outFile.getAbsolutePath();
            }
            return originalPath;
        } catch (Exception e) {
            Log.e(TAG, "Video sanitization failed, using original", e);
            return originalPath;
        } finally {
            try {
                if (muxer != null)
                    muxer.release();
            } catch (Exception ignored) {
            }
            try {
                extractor.release();
            } catch (Exception ignored) {
            }
        }
    }
}
