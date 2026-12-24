package org.clearrec;

import java.io.*;
import java.nio.file.*;
import java.util.*;

public class Regression {
  static void require(boolean condition, String message) {
    if (!condition) throw new AssertionError(message);
  }

  static void stereoCase(int l, int r, double expected, String label) {
    byte[] data = new byte[4 * 16000];
    for (int k = 0; k < 16000; k++) {
      int x = (k % 2 == 0) ? 1 : -1;
      data[k * 4] = (byte) (l * x);
      data[k * 4 + 1] = (byte) ((l * x) >> 8);
      data[k * 4 + 2] = (byte) (r * x);
      data[k * 4 + 3] = (byte) ((r * x) >> 8);
    }
    float[] mono = new float[16000];
    Stereo mixer = new Stereo();
    mixer.mix(data, mono, 16000);
    for (float v : mono) require(Math.abs(Math.abs(v) * 32768 - expected) < .1, label);
  }

  static void stereoFile(File root) throws Exception {
    File file = new File(root, "opposed.wav");
    byte[] data = new byte[4 * 50000];
    for (int i = 0; i < 50000; i++) {
      int sample = (int) (10000 * Math.sin(i * .37));
      data[4 * i] = (byte) sample;
      data[4 * i + 1] = (byte) (sample >> 8);
      data[4 * i + 2] = (byte) -sample;
      data[4 * i + 3] = (byte) (-sample >> 8);
    }
    try (Wav.Writer writer = new Wav.Writer(file, 16000)) {
      writer.put(data, data.length);
    }
    try (RandomAccessFile f = new RandomAccessFile(file, "rw")) {
      f.seek(22);
      f.write(2);
      f.seek(28);
      Wav.le(f, 64000);
      f.write(4);
    }
    try (Wav.Reader reader = new Wav.Reader(file)) {
      require(reader.channels == 2, "channel count");
      Wav.Source source = new Wav.Source(reader);
      float[] buf = new float[256];
      int count = 0;
      for (int n; (n = source.fill(buf)) > 0; ) {
        for (int i = 0; i < n; i++, count++)
          require(
              Math.abs(buf[i] * 32768 - (int) (10000 * Math.sin(count * .37))) < 1,
              "opposed signal");
      }
      require(count == 50000, "read all windows");
      require(reader.stereo.protectedSamples == 50000, "protection report");
    }
  }

  public static void main(String[] args) throws Exception {
    File dir = new File("build/regression");
    dir.mkdirs();
    stereoCase(4600, 5200, 4900, "normal stereo");
    stereoCase(8000, -8000, 8000, "opposite polarity");
    stereoCase(0, -4100, 4100, "empty channel");
    stereoCase(32767, 3100, 3100, "one side clipped");
    stereoCase(4500, -32767, 4500, "opposite side clipped");
    stereoFile(dir);
    float[][] block = new float[96][256];
    Condition meter = new Condition();
    meter.measure(block, 96, false);
    require(!meter.steady && !meter.suspectLimit, "silence is not strong interference");
    for (float[] chunk : block) Arrays.fill(chunk, .18f);
    meter.measure(block, 96, false);
    require(meter.steady && meter.dry(95) > .999, "steady loud section");
    meter.measure(block, 96, true);
    require(!meter.steady && meter.dry(95) < .001, "low-band processing");
    for (float[] chunk : block) Arrays.fill(chunk, .995f);
    meter.measure(block, 96, false);
    require(meter.suspectLimit, "near limit");
    System.out.println(
        "PASS  stereo cancellation, silent and clipped channel, normal mixing, protection"
            + " transitions");

    File example = new File("app/src/main/assets/demo.wav");
    File filter = new File(dir, "filter.wav"),
        voice = new File(dir, "voice.wav"),
        standard = new File(dir, "s.wav"),
        ai = new File(dir, "a.wav");
    byte[] weights = Files.readAllBytes(Paths.get("app/src/main/assets/gtcrn.onnx"));
    Files.deleteIfExists(voice.toPath());
    Engine.Stats filterStats = Engine.run(example, filter, voice, null, p -> {}, false);
    require(!filterStats.hasModel && !voice.exists(), "pure DSP cannot produce an AI file");
    byte[] saved = Files.readAllBytes(filter.toPath());
    try {
      Engine.runVoice(example, voice, new byte[] {2, 5, 1}, p -> {});
      throw new AssertionError("invalid model succeeded");
    } catch (ai.onnxruntime.OrtException expected) {
    }
    require(
        Arrays.equals(saved, Files.readAllBytes(filter.toPath())), "filter survives invalid model");
    try {
      Engine.runVoice(
          example,
          voice,
          weights,
          p -> {
            if (p > 2) throw new InterruptedIOException();
          });
      throw new AssertionError("cancel failed");
    } catch (InterruptedIOException expected) {
    }
    require(
        Arrays.equals(saved, Files.readAllBytes(filter.toPath())), "filter survives cancellation");
    Engine.runVoice(example, voice, weights, p -> {});
    Engine.run(example, standard, ai, weights, p -> {}, false);
    require(
        Arrays.equals(saved, Files.readAllBytes(standard.toPath())), "filter stage matches bench");
    require(
        Arrays.equals(Files.readAllBytes(voice.toPath()), Files.readAllBytes(ai.toPath())),
        "AI stage matches bench");
    System.out.println(
        "PASS  DSP independence, invalid model, cancellation, two-stage vs desktop byte"
            + " equivalence");
  }
}
