package org.clearrec;

import android.media.*;
import java.io.*;
import java.nio.*;

/** Use the system's local audio decoder. Compressed originals remain at their external location. */
final class Decode {
  static void convert(File src, File dest) throws Exception {
    MediaExtractor ex = new MediaExtractor();
    MediaCodec codec = null;
    Wav.Writer sink = null;
    try {
      ex.setDataSource(src.getAbsolutePath());
      MediaFormat fmt = null;
      for (int i = 0; i < ex.getTrackCount(); i++) {
        MediaFormat f = ex.getTrackFormat(i);
        if (f.getString(MediaFormat.KEY_MIME).startsWith("audio/")) {
          ex.selectTrack(i);
          fmt = f;
          break;
        }
      }
      if (fmt == null) throw new IOException("文件中没有音轨");
      String mime = fmt.getString(MediaFormat.KEY_MIME);
      codec = MediaCodec.createDecoderByType(mime);
      codec.configure(fmt, null, null, 0);
      codec.start();
      MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
      boolean eos = false;
      int idle = 0;
      while (true) {
        Job.check();
        if (!eos) {
          int ix = codec.dequeueInputBuffer(10000);
          if (ix >= 0) {
            ByteBuffer data = codec.getInputBuffer(ix);
            data.clear();
            int n = ex.readSampleData(data, 0);
            eos = n < 0;
            codec.queueInputBuffer(
                ix,
                0,
                Math.max(n, 0),
                eos ? 0 : ex.getSampleTime(),
                eos ? MediaCodec.BUFFER_FLAG_END_OF_STREAM : 0);
            if (!eos) ex.advance();
            idle = 0;
          }
        }
        int ix = codec.dequeueOutputBuffer(info, 10000);
        if (ix < 0) {
          if (++idle > 800) throw new IOException("解码超时");
          continue;
        }
        idle = 0;
        if (info.size > 0) {
          MediaFormat out = codec.getOutputFormat(ix);
          int ch = out.getInteger(MediaFormat.KEY_CHANNEL_COUNT),
              sr = out.getInteger(MediaFormat.KEY_SAMPLE_RATE);
          if (ch < 1 || ch > 8 || sr < 8000 || sr > 192000) throw new IOException("不支持此声道或采样率");
          if (dest.getParentFile().getUsableSpace() < 33554432L) throw new IOException("解码空间不足");
          if (sink == null) sink = new Wav.Writer(dest, sr);
          if (sr != sink.rate) throw new IOException("文件采样率发生变化");
          int enc =
              out.containsKey(MediaFormat.KEY_PCM_ENCODING)
                  ? out.getInteger(MediaFormat.KEY_PCM_ENCODING)
                  : AudioFormat.ENCODING_PCM_16BIT;
          if (enc != AudioFormat.ENCODING_PCM_FLOAT && enc != AudioFormat.ENCODING_PCM_16BIT)
            throw new IOException("需要 16 位或浮点 PCM");
          int n = info.size / ch / (enc == AudioFormat.ENCODING_PCM_FLOAT ? 4 : 2);
          ByteBuffer data = codec.getOutputBuffer(ix).order(ByteOrder.nativeOrder());
          data.position(info.offset);
          float[] mono = new float[n];
          for (int i = 0; i < n; i++)
            for (int j = 0; j < ch; j++)
              mono[i] +=
                  (enc == AudioFormat.ENCODING_PCM_FLOAT
                          ? data.getFloat()
                          : data.getShort() / 32768f)
                      / ch;
          sink.put(mono, n);
        }
        codec.releaseOutputBuffer(ix, false);
        if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break;
      }
      if (sink == null) throw new IOException("没有可解码的声音");
    } finally {
      ex.release();
      if (codec != null) codec.release();
      if (sink != null) sink.close();
    }
  }
}
