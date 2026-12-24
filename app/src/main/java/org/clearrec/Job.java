package org.clearrec;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.media.*;
import android.os.*;
import java.io.*;
import java.nio.*;
import java.text.*;
import java.util.*;

public final class Job extends Service {
  static volatile int alarm, marks, warnings;
  static volatile boolean probe, eventFailure;
  static volatile long remaining, started;
  private static volatile long run;
  private static final Queue<Long> pendingMarks =
      new java.util.concurrent.ConcurrentLinkedQueue<>();

  static boolean mark() {
    if (mode != 1 || stop || probe || elapsed == 0 || eventFailure) return false;
    pendingMarks.add(elapsed);
    return true;
  }

  static volatile int mode; // 0 idle, 1 capturing, 2 processing
  static volatile boolean stop, cancel, saveOnly;
  static volatile int progress, level;
  static volatile long elapsed;
  static volatile String status = "", message = "", latest = "";
  static volatile int finished;
  static final String[] variants = {"original.wav", "standard.wav", "strong.wav"};
  static final String[] names = {"原声", "滤波", "AI 人声"};

  static File base(Context c) {
    File f = new File(c.getNoBackupFilesDir(), "takes");
    f.mkdirs();
    return f;
  }

  static byte[] asset(Context c, String name) throws IOException {
    try (InputStream input = c.getAssets().open(name);
        ByteArrayOutputStream out = new ByteArrayOutputStream()) {
      copy(input, out);
      return out.toByteArray();
    }
  }

  static void copy(InputStream input, OutputStream output) throws IOException {
    byte[] buf = new byte[65536];
    int n;
    while ((n = input.read(buf)) != -1) output.write(buf, 0, n);
  }

  static void commit(File a, File b) throws IOException {
    if (!a.renameTo(b)) throw new IOException("保存文件失败，请检查存储空间");
  }

  static void check() throws IOException {
    if (cancel) throw new InterruptedIOException("已停止处理，已有录音仍保留");
  }

  static void recover(Context c) {
    if (mode != 0) return;
    File[] files = base(c).listFiles();
    if (files == null) return;
    for (File d : files) {
      File f = new File(d, "capture.part");
      try {
        Session.salvage(d);
      } catch (IOException e) {
        message = "有录音未能恢复，请检查存储空间后重新打开";
        continue;
      }
      File[] parts = d.listFiles();
      if (parts != null)
        for (File v : parts)
          if (v.getName().endsWith(".tmp")
              || v.getName().equals("capture.part") && v.length() <= 45) v.delete();
      d.delete(); // Only removes an empty directory.
    }
  }

  @Override
  public IBinder onBind(Intent i) {
    return null;
  }

  private PendingIntent action(String what) {
    Intent cmd = new Intent(this, Job.class).setAction(what).putExtra("run", run);
    return PendingIntent.getService(
        this,
        what.hashCode() ^ (int) run,
        cmd,
        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
  }

  private Notification notice(boolean mic) {
    PendingIntent open =
        PendingIntent.getActivity(
            this, 0, new Intent(this, Main.class), PendingIntent.FLAG_IMMUTABLE);
    String text = "原始文件单独保存";
    if (mic) {
      text =
          alarm != 0
              ? Monitor.TEXT[alarm]
              : (probe ? "请说一句话，5 秒后自动保存" : "已标 " + marks + " 处重点 · " + warnings + " 处收音提醒");
      if (eventFailure) text = "无法保存标记，仍在录音";
      else if (remaining > 0 && remaining < 120000) text = "可录不足 2 分钟，请尽快保存";
    }
    Notification.Builder b =
        new Notification.Builder(this, "audio")
            .setSmallIcon(R.drawable.notice)
            .setContentIntent(open)
            .setContentTitle(mic ? (probe ? "麦克风试录" : "净声正在录音") : "正在本机处理音频")
            .setContentText(text)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setOngoing(true)
            .setOnlyAlertOnce(true);
    if (mic && started > 0) b.setWhen(started).setUsesChronometer(true);
    if (Build.VERSION.SDK_INT >= 31)
      b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
    if (mic && !probe)
      b.addAction(new Notification.Action.Builder(null, "标记重点", action("mark")).build());
    return b.addAction(
            new Notification.Action.Builder(
                    null, mic ? "完成录音" : "停止处理", action(mic ? "stop" : "cancel"))
                .build())
        .build();
  }

  private void refresh() {
    try {
      getSystemService(NotificationManager.class).notify(8, notice(true));
    } catch (RuntimeException ignored) {
    } // Notification access can change while recording.
  }

  private void foreground(boolean mic) {
    NotificationManager nm = getSystemService(NotificationManager.class);
    NotificationChannel ch =
        new NotificationChannel("audio", "录音与处理", NotificationManager.IMPORTANCE_LOW);
    ch.setSound(null, null);
    nm.createNotificationChannel(ch);
    Notification n = notice(mic);
    if (Build.VERSION.SDK_INT >= 29) {
      int type =
          mic
              ? (Build.VERSION.SDK_INT >= 30 ? ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE : 0)
              : (Build.VERSION.SDK_INT >= 35
                  ? ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
                  : ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
      if (Build.VERSION.SDK_INT == 29 && mic) type = ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC;
      startForeground(8, n, type);
    } else startForeground(8, n);
  }

  @Override
  public int onStartCommand(Intent i, int flags, int id) {
    String act = i == null ? "" : i.getAction();
    if ("stop".equals(act) || "cancel".equals(act) || "mark".equals(act)) {
      if (mode == 0) {
        stopSelf(id);
        return START_NOT_STICKY;
      }
      if (i.getLongExtra("run", -1) != run) return START_NOT_STICKY;
      if ("mark".equals(act)) mark();
      if (mode == 1 && "stop".equals(act)) stop = true;
      if (mode == 2 && "cancel".equals(act)) cancel = true;

      return START_NOT_STICKY;
    }
    if (mode != 0) return START_NOT_STICKY;
    if (i == null) {
      stopSelf(id);
      return START_NOT_STICKY;
    }
    run = SystemClock.elapsedRealtimeNanos();
    probe = "probe".equals(act);
    boolean mic = "record".equals(act) || probe;
    pendingMarks.clear();
    remaining = started = marks = warnings = 0;
    eventFailure = false;
    saveOnly = mic && (probe || getSharedPreferences("prefs", 0).getBoolean("saveOnly", true));
    cancel = stop = false;
    alarm = level = progress = 0;
    elapsed = 0;
    status = mic ? "正在打开麦克风" : "准备文件";
    message = latest = "";
    try {
      foreground(mic);
    } catch (Exception e) {
      message = "无法启动后台任务，请检查权限";
      finished++;
      stopSelf();
      return START_NOT_STICKY;
    }
    mode = mic ? 1 : 2;
    Thread t = new Thread(() -> execute(i, mic), "ClearRec-worker");
    t.start();
    return START_NOT_STICKY;
  }

  private void execute(Intent i, boolean mic) {
    String act = i.getAction();
    File dir =
        "redo".equals(act)
            ? new File(base(this), i.getStringExtra("id"))
            : new File(
                base(this),
                new SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.US).format(new Date()));
    PowerManager.WakeLock lock =
        getSystemService(PowerManager.class)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ClearRec:Audio");
    File src = new File(dir, variants[0]),
        dsp = new File(dir, "standard.tmp"),
        ai = new File(dir, "strong.tmp");
    try {
      lock.acquire(4 * 3600 * 1000L);
      if ("redo".equals(act)) {
        if (!src.isFile()) throw new IOException("找不到原声");
      } else if (!dir.mkdir()) throw new IOException("录音目录创建失败，请重试");
      if (mic) {
        if (probe) new File(dir, "probe").createNewFile();
        capture(dir);
        if (saveOnly) {
          message =
              probe
                  ? (warnings > 0 ? "试录有收音提醒，请回听人声是否清楚" : "试录完成，请回听确认每个字都听得清")
                  : "原声已保存，可立即再录或稍后增强";
          if (eventFailure) message += " · 标记未完整保存";
          return;
        }
        mode = 2;
        foreground(false);
      } else if (!"redo".equals(act)) {
        boolean demo = "demo".equals(act);
        try (InputStream stream =
            demo
                ? getAssets().open("demo.wav")
                : getContentResolver().openInputStream(i.getData())) {
          if (stream == null) throw new IOException("无法打开音频");
          File input = new File(dir, "import.tmp");
          try (OutputStream out = new FileOutputStream(input)) {
            byte[] b = new byte[65536];
            int n;
            while ((n = stream.read(b)) != -1) {
              check();
              if (dir.getUsableSpace() < 33554432L) throw new IOException("空间不足");
              out.write(b, 0, n);
            }
          }
          if (demo) new File(dir, "demo").createNewFile();
          boolean wav;
          try (Wav.Reader test = new Wav.Reader(input)) {
            wav = true;
          } catch (IOException e) {
            wav = false;
          }
          if (wav) commit(input, src);
          else {
            status = "解码音频";
            File decoded = new File(dir, "decode.tmp");
            Decode.convert(input, decoded);
            commit(decoded, src);
            input.delete();
          }
        }
      }
      check();
      // Commit the filter before starting any ML work. A failed model must not discard it.
      File standard = new File(dir, variants[1]);
      boolean filterReady = standard.isFile();
      long bytes;
      try (Wav.Reader in = new Wav.Reader(src)) {
        bytes = ((in.frames * 16000L + in.rate - 1) / in.rate) * 2 + 44;
      }
      if (!filterReady) {
        if (dir.getUsableSpace() < bytes + 33554432L) throw new IOException("滤波空间不足");
        status = "分析音频并保存滤波版";
        Engine.Stats stats =
            Engine.run(
                src,
                dsp,
                ai,
                null,
                p -> {
                  check();
                  progress = p / 5;
                },
                false);
        check();
        commit(dsp, standard);
        saveStats(dir, stats);
      }
      check();
      if (dir.getUsableSpace() < bytes + 33554432L) {
        message = "空间不足，已保留原声与滤波版";
        return;
      }
      status = "滤波已保存，正在本机增强人声";
      progress = 20;
      try {
        Engine.Stats stats =
            Engine.runVoice(
                src,
                ai,
                asset(this, "gtcrn.onnx"),
                p -> {
                  check();
                  progress = 20 + p * 4 / 5;
                });
        check();
        commit(ai, new File(dir, variants[2]));
        saveStats(dir, stats);
        message = stats.preferOriginal() ? "干扰较重，建议先核对原声" : "已保存原声、滤波与 AI 人声";
      } catch (InterruptedIOException cancelled) {
        throw cancelled;
      } catch (Exception | LinkageError failure) {
        message = "AI 处理未完成，已保留原声和滤波版，可稍后重试";
      }
    } catch (Throwable e) {
      String reason = e instanceof IOException ? e.getMessage() : "请检查音频格式、权限或剩余空间";
      message = (reason == null ? "处理未完成" : reason) + (src.isFile() ? " · 可试听原声" : "");
    } finally {
      if (lock.isHeld()) lock.release();
      dsp.delete();
      ai.delete();
      new File(dir, "import.tmp").delete();
      new File(dir, "decode.tmp").delete();
      if (src.isFile()) latest = dir.getName();
      else if (!new File(dir, "capture.part").exists()
          || new File(dir, "capture.part").length() <= 45) {
        File[] files = dir.listFiles();
        if (files != null) for (File f : files) if (!f.getName().endsWith(".wav")) f.delete();
        dir.delete();
      }
      new Handler(Looper.getMainLooper())
          .post(
              () -> {
                stopForeground(STOP_FOREGROUND_REMOVE);
                mode = 0;
                finished++;
                stopSelf();
              });
    }
  }

  private static void saveStats(File dir, Engine.Stats stats) {
    File temp = new File(dir, "quality.tmp");
    try {
      try (OutputStream f = new FileOutputStream(temp)) {
        f.write(stats.report().getBytes("UTF-8"));
      }
      commit(temp, new File(dir, "quality.json"));
    } catch (IOException ignored) {
      temp.delete();
    }
  }

  private AudioRecord open() throws IOException {
    AudioManager a = getSystemService(AudioManager.class);
    int[] types =
        "true"
                .equalsIgnoreCase(
                    a.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED))
            ? new int[] {9, 6, 1}
            : new int[] {6, 1};
    for (int rate : new int[] {48000, 44100, 16000})
      for (int type : types) {
        int m = AudioRecord.getMinBufferSize(rate, 16, 2);
        if (m < 0) continue;
        AudioRecord r = null;
        try {
          r =
              new AudioRecord(
                  type,
                  rate,
                  AudioFormat.CHANNEL_IN_MONO,
                  AudioFormat.ENCODING_PCM_16BIT,
                  Math.max(m * 3, rate));
          if (r.getState() == AudioRecord.STATE_INITIALIZED) {
            r.startRecording();
            if (r.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING) return r;
          }
        } catch (RuntimeException ignored) {
        }
        if (r != null) r.release();
      }
    throw new IOException("麦克风不可用，请检查权限或通话状态");
  }

  private void capture(File dir) throws Exception {
    File part = new File(dir, "capture.part"), dest = new File(dir, variants[0]);
    if (dir.getUsableSpace() < Session.MIN_FREE) throw new IOException("可用空间不足 48 MiB，请先清理空间");
    File unfinished = new File(dir, "unfinished");
    unfinished.createNewFile();
    AudioRecord r = open();
    int sr = r.getSampleRate();
    Monitor meter = new Monitor();
    long lastAlert = -20000, checkAt = sr, nextSync = sr * 10L;
    long lastNotice = -2000, free = dir.getUsableSpace();
    int shownAlarm = -1, shownMarks = -1, shownWarnings = -1;
    boolean low = false;
    started = System.currentTimeMillis();
    try (Wav.Writer w = new Wav.Writer(part, sr);
        Session events = new Session(dir);
        PrintWriter log = new PrintWriter(new File(dir, "capture.csv"), "UTF-8")) {
      log.println("ms,dbfs,peak,near_limit_fraction,flag,sample_rate,android_source");
      byte[] b = new byte[sr / 5];
      int zeros = 0;
      while (!stop) {
        int n = r.read(b, 0, b.length);
        if (n < 0 || n == 0 && ++zeros >= 10) throw new IOException("录音中断，请检查麦克风");
        if (n == 0) continue;
        zeros = 0;
        if (probe) n = (int) Math.min(n, sr * 10L - w.bytes);
        w.put(b, n);
        elapsed = w.bytes * 500 / sr;
        boolean muted = false;
        if (Build.VERSION.SDK_INT >= 29) {
          AudioRecordingConfiguration cfg = r.getActiveRecordingConfiguration();
          muted = cfg != null && cfg.isClientSilenced();
        }
        alarm = meter.accept(b, n, sr, muted);
        double db = 20 * Math.log10(meter.rms + 1e-8);
        int peak = meter.peak, clip = meter.clip;
        level = Math.max(0, (int) (100 + db * 1.7));
        flushMarks(events);
        if (events.warn(elapsed, alarm)) warnings++;
        eventFailure = events.failed;
        remaining =
            Math.min(Session.LIMIT - elapsed, Math.max(0, free - Session.RESERVE) * 500 / sr);
        if (shownMarks != marks
            || low != (remaining < 120000)
            || ((alarm != shownAlarm || shownWarnings != warnings)
                && elapsed - lastNotice >= 1000)) {
          refresh();
          shownAlarm = alarm;
          shownWarnings = warnings;
          shownMarks = marks;
          lastNotice = elapsed;
          low = remaining < 120000;
        }
        boolean warn = alarm != 0;
        status = warn ? Monitor.TEXT[alarm] : "正在采集  ·  " + sr / 1000. + " kHz";
        if (warn
            && elapsed - lastAlert > 20000
            && getSharedPreferences("prefs", 0).getBoolean("buzz", false)) {
          lastAlert = elapsed;
          try {
            getSystemService(Vibrator.class)
                .vibrate(VibrationEffect.createOneShot(130, VibrationEffect.DEFAULT_AMPLITUDE));
          } catch (RuntimeException ignored) {
          }
        }
        log.printf(
            Locale.US,
            "%d,%.2f,%d,%.5f,%s,%d,%d%n",
            elapsed,
            db,
            peak,
            clip * 2f / n,
            Monitor.TEXT[alarm],
            sr,
            r.getAudioSource());
        if (w.bytes >= checkAt) {
          w.checkpoint();
          if (w.bytes >= nextSync) {
            w.f.getFD().sync();
            nextSync = w.bytes + sr * 10L;
          }
          log.flush();
          checkAt = w.bytes + sr * 2;
          free = dir.getUsableSpace();
          if (free < Session.RESERVE || elapsed >= Session.LIMIT)
            throw new IOException("达到空间或单段三小时上限");
        }
        if (probe && elapsed >= 5000) break;
      }
      flushMarks(events);
      if (w.bytes == 0) throw new IOException("录音太短");
    } finally {
      try {
        r.stop();
      } catch (RuntimeException ignored) {
      }
      r.release();
      if (part.length() > 45) {
        Wav.salvage(part);
        commit(part, dest);
      }
    }
    unfinished.delete();
  }

  static void flushMarks(Session events) {
    for (Long ms; (ms = pendingMarks.poll()) != null; ) if (events.write(ms, Session.MARK)) marks++;
    eventFailure = events.failed;
  }
}
