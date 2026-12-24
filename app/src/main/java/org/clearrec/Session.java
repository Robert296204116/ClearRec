package org.clearrec;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Append only while recording. Times always refer to frames in the original WAV. */
final class Session implements Closeable {
  static final long RESERVE = 32L << 20, MIN_FREE = 48L << 20, LIMIT = 10800000L;
  static final int MARK = 0;
  static final String[] LABEL = {"重点", "系统静音", "接近无声", "音量过高", "持续尖音", "强底噪", "持续强声"};

  static final class Event {
    final long ms;
    final int kind;

    Event(long ms, int kind) {
      this.ms = ms;
      this.kind = kind;
    }

    int rewind() {
      return (int) Math.max(0, ms - 5000);
    }
  }

  static long available(long free, int rate) {
    if (free < MIN_FREE || rate <= 0) return 0;
    return Math.min(LIMIT, (free - RESERVE) / (rate * 2L) * 1000);
  }

  static List<Event> read(File dir) {
    List<Event> events = new ArrayList<>();
    File f = new File(dir, "events.csv");
    if (!f.isFile()) return events;
    try (BufferedReader r =
        new BufferedReader(
            new InputStreamReader(new FileInputStream(f), StandardCharsets.US_ASCII))) {
      for (String s; (s = r.readLine()) != null; ) {
        String[] p = s.split(",", -1);
        if (p.length != 2) continue;
        try {
          long ms = Long.parseLong(p[0]);
          int kind = Integer.parseInt(p[1]);
          if (ms >= 0 && ms <= LIMIT && kind >= 0 && kind < LABEL.length)
            events.add(new Event(ms, kind));
        } catch (NumberFormatException ignored) {
        }
      }
    } catch (IOException ignored) {
    }
    return events;
  }

  static boolean interrupted(File dir) {
    return new File(dir, "unfinished").exists();
  }

  static void salvage(File dir) throws IOException {
    File part = new File(dir, "capture.part"), wav = new File(dir, "original.wav");
    if (!wav.exists() && part.isFile() && part.length() > 45) {
      new File(dir, "unfinished").createNewFile();
      Wav.salvage(part);
      if (!part.renameTo(wav)) throw new IOException("原声尚未恢复，请检查空间后重启应用");
    }
  }

  private final FileOutputStream out;
  private int previous;
  private long lastWarning = -50000;
  private final long[] recent = new long[LABEL.length];
  boolean failed;

  Session(File dir) {
    Arrays.fill(recent, -30000);
    FileOutputStream f = null;
    try {
      f = new FileOutputStream(new File(dir, "events.csv"), true);
    } catch (IOException ex) {
      failed = true;
    }
    out = f;
  }

  boolean warn(long ms, int kind) {
    if (kind == 0) return false;
    boolean newEvent =
        (kind != previous || ms - lastWarning >= 2500) && (kind == 1 || ms - recent[kind] >= 15000);
    previous = kind;
    lastWarning = ms;
    if (!newEvent) return false;
    recent[kind] = ms;
    return write(ms, kind);
  }

  boolean write(long ms, int kind) {
    if (failed) return false;
    try {
      out.write((ms + "," + kind + "\n").getBytes(StandardCharsets.US_ASCII));
      return true;
    } catch (IOException ex) {
      failed = true;
      return false;
    }
  }

  public void close() {
    if (out != null)
      try {
        out.close();
      } catch (IOException ignored) {
      }
  }
}
