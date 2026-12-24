package org.clearrec;

import static org.clearrec.Check.require;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Replay PCM through the actual recorder monitor, without running any denoiser. */
public final class FieldCheck {
  static int replay(File source, double gain) throws Exception {
    Monitor detector = new Monitor();
    try (Wav.Reader wav = new Wav.Reader(source)) {
      int first = -1, code = 0, hits = 0, chunks = 0;
      while (wav.left >= wav.rate / 10) {
        float[] frame = wav.read(wav.rate / 10);
        byte[] data = new byte[frame.length * 2];
        for (int k = 0; k < frame.length; k++) {
          int v = (int) Math.round(32768 * gain * frame[k]);
          data[2 * k] = (byte) v;
          data[2 * k + 1] = (byte) (v >> 8);
        }
        int alarm = detector.accept(data, data.length, wav.rate, false);
        chunks++;
        if (alarm != 0) {
          hits++;
          if (first < 0) {
            first = 100 * chunks;
            code = alarm;
          }
        }
      }
      System.out.printf(
          Locale.US,
          "%s/%s,%.4f,%d,%d,%d,%d%n",
          source.getParentFile().getName(),
          source.getName(),
          gain,
          first,
          code,
          hits,
          chunks);
      return first;
    }
  }

  public static void main(String[] args) throws Exception {
    if (args.length > 0) {
      System.out.println("file,gain,first_ms,first_flag,flagged_blocks,blocks");
      for (String arg : args)
        for (double gain : new double[] {1, .25, .0625}) replay(new File(arg), gain);
      return;
    }
    Monitor quiet = new Monitor();
    byte[] noise = new byte[9600];
    int flag = 0;
    for (int i = 0; i < 30; i++) {
      Arrays.fill(noise, (byte) 0);
      // A nearly silent 48 kHz buffer with a small DC offset and two louder transient blocks.
      for (int j = 0; j < noise.length; j += 2) noise[j] = (byte) (i == 7 || i == 21 ? 40 : 8);
      flag = quiet.accept(noise, noise.length, 48000, false);
      if (i < 29) require(flag != 2, "early silence");
    }
    require(flag == 2, "low-level signal with transients was not flagged");
    Arrays.fill(noise, (byte) 24);
    require(
        quiet.accept(noise, noise.length, 48000, false) != 2, "false silence on return of audio");
    System.out.println(
        "PASS  low input with two transients | minimum quiet duration | immediate exit");
    File d = Files.createTempDirectory("clearrec-check").toFile();
    File part = new File(d, "capture.part"), src = new File(d, "original.wav");
    try {
      try (Session s = new Session(d)) {
        require(s.write(90, 0), "early mark");
        require(s.warn(2500, 2) && !s.warn(2600, 2), "merge warnings");
        require(s.warn(2700, 1), "mute priority");
        require(s.write(6200, 0), "manual mark");
        require(s.warn(18200, 2), "separate events");
      }
      Files.write(
          new File(d, "events.csv").toPath(),
          "20000,\n-5,0\n100,31\nfoo".getBytes(),
          StandardOpenOption.APPEND);
      List<Session.Event> e = Session.read(d);
      require(
          e.size() == 5 && e.get(0).rewind() == 0 && e.get(3).rewind() == 1200,
          "partial tail or rewind");
      long bytes = 0;
      try (Wav.Writer w = new Wav.Writer(part, 48000)) {
        byte[] data = new byte[9600];
        for (int k = 0; k < 148; k++) {
          data[1] = (byte) k;
          w.put(data, data.length);
          if (k % 10 == 0) w.checkpoint();
        }
        bytes = w.bytes;
      }
      try (RandomAccessFile f = new RandomAccessFile(part, "rw")) {
        Wav.fix(f, bytes - 48000);
        f.seek(f.length());
        f.write(1);
      }
      Session.salvage(d);
      byte[] snapshot = Files.readAllBytes(src.toPath());
      try (Wav.Reader r = new Wav.Reader(src)) {
        require(
            r.frames == bytes / 2 && r.read((int) r.frames)[147 * 4800] == (byte) 147 / 128f,
            "lost recorded frames");
      }
      require(Session.interrupted(d) && !part.exists(), "recovery not visible");
      Files.write(part.toPath(), new byte[100]);
      Session.salvage(d);
      require(Arrays.equals(snapshot, Files.readAllBytes(src.toPath())), "must not overwrite");
      require(
          Session.available(Session.MIN_FREE - 1, 48000) == 0
              && Session.available(1L << 40, 48000) == Session.LIMIT,
          "space bounds");
      require(
          Session.available(Session.RESERVE + 96000L * 1200, 48000) == 1200000, "room estimate");
      require(replay(new File("app/src/main/assets/demo.wav"), 1) > 0, "tone hidden under speech");
      require(replay(new File("lab/speech.wav"), 1) < 0, "false alert on clean phrase");
      System.out.println(
          "PASS  cue timing | alert grouping | malformed journal | interrupted recording | no"
              + " overwrite | space | clean speech");
    } finally {
      for (File v : d.listFiles()) v.delete();
      d.delete();
    }
  }
}
