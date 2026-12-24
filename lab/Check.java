package org.clearrec;

import java.io.*;
import java.nio.file.*;
import java.util.*;

public final class Check {
  static void require(boolean ok, String key) {
    if (!ok) throw new AssertionError(key);
  }

  public static void main(String[] args) throws Exception {
    Random rng = new Random(17);
    double[] x = rng.doubles(512).toArray(), z = x.clone(), b = new double[512];
    Engine.fft(z, b, false);
    Engine.fft(z, b, true);
    for (int j = 0; j < 512; j++) require(Math.abs(x[j] - z[j]) < 1e-10, "FFT");
    File tmp = new File("build/check");
    tmp.mkdirs();
    File src = new File(tmp, "source.wav"),
        f = new File(tmp, "std.wav"),
        g = new File(tmp, "ai.wav");
    byte[] model = Files.readAllBytes(Paths.get("app/src/main/assets/gtcrn.onnx"));
    for (int rate : new int[] {8000, 16000, 22050, 44100, 48000, 96000}) {
      int n = rate * 2 + 77;
      float[] y = new float[n];
      for (int i = 0; i < n; i++) y[i] = (float) (.2 * Math.sin(2 * Math.PI * i * 311 / rate));
      try (Wav.Writer w = new Wav.Writer(src, rate)) {
        w.put(y, n);
      }
      try (Wav.Reader r = new Wav.Reader(src)) {
        Wav.Source stream = new Wav.Source(r);
        int i = 0;
        float[] buf = new float[256];
        for (int count; (count = stream.fill(buf)) > 0; ) {
          for (int k = 0; k < count; k++, i++)
            if (i > 80 && i < stream.total - 80)
              require(
                  Math.abs(buf[k] - .2 * Math.sin(2 * Math.PI * i * 311 / 16000)) < .002,
                  "SRC " + rate + " frame " + i);
        }
        require(i == stream.total, "resample length");
      }
    }
    for (int n : new int[] {1, 255, 256, 257, 8193, 24576, 25001, 50003}) {
      float[] y = new float[n];
      if (n > 8192) for (int j = 0; j < n; j++) y[j] = (float) (.08 * rng.nextGaussian());
      try (Wav.Writer w = new Wav.Writer(src, 16000)) {
        w.put(y, n);
      }
      byte[] orig = Files.readAllBytes(src.toPath());
      Engine.Stats stats = Engine.run(src, f, g, model, p -> {}, false);
      require(Arrays.equals(orig, Files.readAllBytes(src.toPath())), "original modified");
      require(stats.samples == n, "stats length");
      for (File part : new File[] {f, g})
        try (Wav.Reader r = new Wav.Reader(part)) {
          require(r.frames == n && r.rate == 16000, "render length " + n);
          if (n <= 8192) for (float v : r.read(n)) require(Math.abs(v) < .0002, "silence");
        }
    }
    try (RandomAccessFile q = new RandomAccessFile(src, "rw")) {
      q.setLength(1045);
    }
    Wav.salvage(src);
    try (Wav.Reader r = new Wav.Reader(src)) {
      require(r.frames == 500, "salvage");
    }
    try {
      Engine.run(src, src, g, model, p -> {}, false);
      throw new AssertionError("alias");
    } catch (IOException ok) {
    }
    try {
      Engine.run(
          src,
          f,
          g,
          model,
          p -> {
            throw new InterruptedIOException();
          },
          false);
      throw new AssertionError("cancel");
    } catch (InterruptedIOException ok) {
    }
    try (RandomAccessFile q = new RandomAccessFile(src, "rw")) {
      q.setLength(20);
    }
    try (Wav.Reader r = new Wav.Reader(src)) {
      throw new AssertionError("truncated");
    } catch (IOException ok) {
    }
    Monitor m = new Monitor();
    byte[] data = new byte[3200];
    int code = 0;
    for (int i = 0; i < 30; i++) code = m.accept(data, 3200, 16000, 0, 0, 0, false);
    require(code == 2, "silent flag");
    for (int i = 0; i < 1600; i++) {
      short a = (short) (4000 * Math.sin(2 * Math.PI * 1820 * i / 16000));
      data[2 * i] = (byte) a;
      data[2 * i + 1] = (byte) (a >> 8);
    }
    for (int i = 0; i < 15; i++) code = m.accept(data, 3200, 16000, .086, 4000, 0, false);
    require(code == 4, "tone flag");
    for (int i = 0; i < 12; i++) code = m.accept(data, 3200, 16000, .31, 32767, 20, false);
    require(code == 3, "clipping flag");
    require(m.accept(data, 3200, 16000, 0, 0, 0, true) == 1, "muted flag");
    System.out.println("PASS  silence, persistent line, overload and mute monitor");
    System.out.println(
        "PASS  FFT | 6 source rates | 8 boundary lengths | PCM/AI silence | original | salvage |"
            + " alias | cancel | truncation");
  }
}
