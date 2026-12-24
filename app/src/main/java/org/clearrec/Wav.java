package org.clearrec;

import java.io.*;
import java.nio.*;

/**
 * Streaming PCM16. A recorder checkpoints the two sizes, so an interrupted take can be recovered.
 */
public final class Wav {
  static void le(RandomAccessFile f, int n) throws IOException {
    f.writeInt(Integer.reverseBytes(n));
  }

  static int le(RandomAccessFile f) throws IOException {
    return Integer.reverseBytes(f.readInt());
  }

  public static final class Writer implements Closeable {
    final RandomAccessFile f;
    final int rate;
    long bytes;
    byte[] output = new byte[512];

    public Writer(File dest, int rate) throws IOException {
      this.rate = rate;
      f = new RandomAccessFile(dest, "rw");
      f.setLength(0);
      f.writeBytes("RIFF");
      le(f, 36);
      f.writeBytes("WAVEfmt ");
      le(f, 16);
      le(f, 65537);
      le(f, rate);
      le(f, rate * 2);
      le(f, 2 + (16 << 16));
      f.writeBytes("data");
      le(f, 0);
    }

    public void put(byte[] b, int len) throws IOException {
      if (len < 0 || (len & 1) != 0 || bytes + len > 0xffffff00L) throw new IOException("WAV 大小超限");
      f.write(b, 0, len);
      bytes += len;
    }

    public void put(float[] a, int n) throws IOException {
      if (n * 2 > output.length) output = new byte[n * 2];
      byte[] b = output;
      for (int i = 0; i < n; i++) {
        int v = Math.max(-32768, Math.min(32767, Math.round(32768 * a[i])));
        b[2 * i] = (byte) v;
        b[2 * i + 1] = (byte) (v >> 8);
      }
      put(b, n * 2);
    }

    public void checkpoint() throws IOException {
      fix(f, bytes);
      f.seek(bytes + 44);
    }

    public void close() throws IOException {
      try {
        checkpoint();
      } finally {
        f.close();
      }
    }
  }

  static void fix(RandomAccessFile f, long n) throws IOException {
    f.seek(4);
    le(f, (int) n + 36);
    f.seek(40);
    le(f, (int) n);
  }

  public static void salvage(File part) throws IOException {
    try (RandomAccessFile f = new RandomAccessFile(part, "rw")) {
      long n = (f.length() - 44) & ~1L;
      if (n < 2) throw new EOFException();
      f.setLength(44 + n);
      fix(f, n);
    }
  }

  public static final class Reader implements Closeable {
    final RandomAccessFile f;
    int rate, channels;
    final Stereo stereo = new Stereo();
    long left, frames;

    public Reader(File src) throws IOException {
      f = new RandomAccessFile(src, "r");
      try {
        if (f.readInt() != 0x52494646) throw new IOException("仅支持 WAV");
        f.skipBytes(4);
        if (f.readInt() != 0x57415645) throw new IOException("WAVE 文件头有误");
        while (true) {
          int id = f.readInt();
          long n = Integer.toUnsignedLong(le(f)), start = f.getFilePointer();
          if (n > f.length() - start) throw new IOException("音频文件不完整");
          if (id == 0x666d7420 && n >= 16) {
            int fmt = le(f);
            channels = fmt >>> 16;
            rate = le(f);
            le(f);
            int bits = le(f);
            if ((fmt & 65535) != 1
                || (bits >>> 16) != 16
                || channels < 1
                || channels > 2
                || (bits & 65535) != channels * 2
                || rate < 8000
                || rate > 192000) throw new IOException("需要 16 位 PCM 单声道或双声道 WAV");
          } else if (id == 0x64617461 && rate > 0 && n >= channels * 2) {
            frames = left = n / (2 * channels);
            break;
          }
          f.seek(start + n + (n & 1));
        }
      } catch (IOException e) {
        f.close();
        throw e;
      }
    }

    float[] read(int count) throws IOException {
      int n = (int) Math.min(count, left);
      left -= n;
      byte[] data = new byte[n * channels * 2];
      f.readFully(data);
      ShortBuffer b = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer();
      float[] a = new float[n];
      if (channels == 2) stereo.mix(data, a, rate);
      else for (int i = 0; i < n; i++) a[i] = b.get() / 32768f;
      return a;
    }

    public void close() throws IOException {
      f.close();
    }
  }

  /**
   * Continuous, windowed-sinc sample-rate conversion. Source positions never reset at block
   * boundaries.
   */
  static final class Source {
    final Reader r;
    final long total;
    final int R = 32;
    final double[][] kernel = new double[320][2 * R];
    long idx, pos;
    float[] buf = new float[0];

    Source(Reader r) {
      this.r = r;
      total = (r.frames * 16000 + r.rate - 1) / r.rate;
      double fc = .935 * Math.min(1., 16000. / r.rate);
      for (int p = 0; p < 320; p++) {
        double norm = 0;
        for (int i = 0; i < 2 * R; i++) {
          double x = i - R + 1 - p / 320.;
          double t =
              (Math.abs(x) < 1e-9 ? fc : Math.sin(Math.PI * x * fc) / (Math.PI * x))
                  * (.5 + .5 * Math.cos(Math.PI * x / R));
          kernel[p][i] = t;
          norm += t;
        }
        for (int i = 0; i < 2 * R; i++) kernel[p][i] /= norm;
      }
    }

    int fill(float[] out) throws IOException {
      int n = (int) Math.min(out.length, total - idx);
      for (int i = 0; i < n; i++, idx++) {
        long a = idx * r.rate, center = a / 16000;
        if (center + R >= pos + buf.length && r.left > 0) {
          int keep = Math.min(buf.length, 2 * R + 1);
          float[] b = r.read(32768);
          float[] next = new float[keep + b.length];
          System.arraycopy(buf, buf.length - keep, next, 0, keep);
          System.arraycopy(b, 0, next, keep, b.length);
          pos += buf.length - keep;
          buf = next;
        }
        int k = (int) (center - pos);
        if (r.rate == 16000) {
          out[i] = buf[k];
          continue;
        }
        double[] coef = kernel[(int) (a % 16000) / 50];
        double v = 0;
        for (int j = Math.max(0, R - 1 - k); j < 2 * R && k + j - R + 1 < buf.length; j++)
          v += buf[k + j - R + 1] * coef[j];
        out[i] = (float) v;
      }
      return n;
    }
  }
}
