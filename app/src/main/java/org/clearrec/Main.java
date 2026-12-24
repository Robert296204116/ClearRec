package org.clearrec;

import static android.view.ViewGroup.LayoutParams.*;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.media.*;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.text.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.JSONObject;

public final class Main extends Activity {
  static final int BG = 0xfff4f6f4,
      INK = 0xff143333,
      GREEN = 0xff007565,
      MINT = 0xff86f2cf,
      MUTED = 0xff536b67,
      WHITE = 0xffffffff,
      SAGE = 0xffdeeee8,
      RED = 0xffc54538;
  Handler h = new Handler(Looper.getMainLooper());
  LinearLayout screen, history, buttons, nav;
  TextView clock, sub, rec, caption, banner, latest, tag;
  Bars bars;
  int seen = -1, shown = -1;
  boolean pending;

  boolean saveOnly() {
    return getSharedPreferences("prefs", 0).getBoolean("saveOnly", false);
  }

  MediaPlayer media;
  File export;
  Dialog player;
  SeekBar seek;
  TextView position, play;
  boolean dragging;

  int px(int v) {
    return Math.round(v * getResources().getDisplayMetrics().density);
  }

  LinearLayout col(boolean row) {
    LinearLayout l = new LinearLayout(this);
    l.setOrientation(row ? 0 : 1);
    l.setGravity(Gravity.CENTER_VERTICAL);
    return l;
  }

  void pad(View l, int x, int y) {
    l.setPadding(px(x), px(y), px(x), px(y));
  }

  void bg(View l, int color, int rad) {
    GradientDrawable d = new GradientDrawable();
    d.setColor(color);
    d.setCornerRadius(px(rad));
    l.setBackground(d);
  }

  void add(LinearLayout l, View v, int height, int gap) {
    LinearLayout.LayoutParams p =
        new LinearLayout.LayoutParams(MATCH_PARENT, height == -1 ? WRAP_CONTENT : px(height));
    p.topMargin = px(gap);
    l.addView(v, p);
  }

  void cell(LinearLayout l, View v, int height, int gap, float weight) {
    LinearLayout.LayoutParams p =
        new LinearLayout.LayoutParams(0, height == -1 ? WRAP_CONTENT : px(height), weight);
    p.leftMargin = px(gap);
    l.addView(v, p);
  }

  TextView txt(String s, int size, int c, boolean bold) {
    TextView v = new TextView(this);
    v.setText(s);
    v.setTextColor(c);
    v.setTextSize(size);
    v.setTypeface(Typeface.create(bold ? "sans-serif-medium" : "sans-serif", 0));
    v.setIncludeFontPadding(false);
    v.setGravity(Gravity.CENTER_VERTICAL);
    return v;
  }

  TextView button(String s, int color, int fill, View.OnClickListener fn) {
    TextView v = txt(s, 15, color, true);
    v.setGravity(Gravity.CENTER);
    bg(v, fill, 16);
    v.setOnClickListener(fn);
    v.setFocusable(true);
    v.setAccessibilityDelegate(
        new View.AccessibilityDelegate() {
          @Override
          public void onInitializeAccessibilityNodeInfo(
              View x, android.view.accessibility.AccessibilityNodeInfo n) {
            super.onInitializeAccessibilityNodeInfo(x, n);
            n.setClassName("android.widget.Button");
          }
        });
    return v;
  }

  void toast(String s) {
    Toast.makeText(this, s, Toast.LENGTH_LONG).show();
  }

  String time(long ms) {
    long sec = ms / 1000;
    return String.format(Locale.US, "%02d:%02d:%02d", sec / 3600, sec / 60 % 60, sec % 60);
  }

  class Bars extends View {
    Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    float[] y = new float[59];

    Bars() {
      super(Main.this);
      p.setStrokeCap(Paint.Cap.ROUND);
    }

    void step() {
      System.arraycopy(y, 1, y, 0, y.length - 1);
      y[y.length - 1] = Math.min(1, Job.level / 85f);
      invalidate();
    }

    protected void onDraw(Canvas c) {
      float dx = getWidth() / 59f, mid = getHeight() / 2f;
      p.setStrokeWidth(dx * .48f);
      for (int i = 0; i < 59; i++) {
        double t = (i - 29) / 29.;
        double amp =
            Job.mode == 1
                ? y[i]
                : (.065
                    + (.35 + .63 * Math.pow(Math.sin(i * 2.48), 2))
                        * Math.exp(-2.1 * t * t)
                        * (.25 + .68 * Math.abs(Math.sin(.29 * i))));
        float len = (float) Math.max(px(1), amp * mid * .94);
        p.setColor(
            Job.mode == 2 && i * 100 / 59 > Job.progress
                ? 0xff375451
                : (i % 6 == 0 ? 0xff53bda6 : MINT));
        c.drawLine((i + .5f) * dx, mid - len, (i + .5f) * dx, mid + len, p);
      }
    }
  }

  @Override
  protected void onCreate(Bundle state) {
    super.onCreate(state);
    if (state != null && state.getString("export") != null)
      export = new File(state.getString("export"));
    Job.recover(this);
    ScrollView scroll = new ScrollView(this);
    scroll.setFillViewport(true);
    scroll.setBackgroundColor(BG);
    if (Build.VERSION.SDK_INT >= 35)
      scroll.setOnApplyWindowInsetsListener(
          (v, insets) -> {
            Insets b =
                insets.getInsets(
                    WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            v.setPadding(b.left, b.top, b.right, b.bottom);
            return insets;
          });
    setContentView(scroll);
    screen = col(false);
    pad(screen, 20, 22);
    scroll.addView(screen, new ScrollView.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
    LinearLayout top = col(true);
    ImageView icon = new ImageView(this);
    icon.setImageResource(R.drawable.logo);
    bg(icon, INK, 12);
    icon.setClipToOutline(true);
    top.addView(icon, new LinearLayout.LayoutParams(px(36), px(36)));
    cell(top, txt("ClearRec", 24, INK, true), 45, 10, 3);
    cell(top, button("设置", MUTED, 0, v -> settings()), 45, 0, 1);
    add(screen, top, 46, 0);
    LinearLayout hero = col(false);
    bg(hero, INK, 26);
    pad(hero, 21, 21);
    add(screen, hero, -1, 17);
    LinearLayout info = col(true);
    tag = txt("●  本机录音", 13, MINT, true);
    cell(info, tag, 25, 0, 2);
    TextView local = txt("全程离线", 13, 0xffc3d8d1, false);
    local.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
    cell(info, local, 25, 0, 1);
    add(hero, info, 25, 0);
    clock = txt("00:00:00", 41, WHITE, false);
    clock.setTypeface(Typeface.create("sans-serif-light", 0));
    clock.setGravity(Gravity.CENTER);
    add(hero, clock, 62, 7);
    bars = new Bars();
    add(hero, bars, 61, 4);
    sub = txt("", 13, 0xffc6dbd5, false);
    sub.setGravity(Gravity.CENTER);
    add(hero, sub, 39, 3);
    rec = button("●   开始录音", INK, MINT, v -> primary());
    add(hero, rec, 55, 6);
    buttons = col(true);
    cell(buttons, button("＋  导入音频", GREEN, SAGE, v -> choose()), 50, 0, 1);
    cell(buttons, button("试听示例", GREEN, SAGE, v -> demo()), 50, 10, 1);
    add(screen, buttons, 50, 12);
    banner = txt("", 13, GREEN, false);
    add(screen, banner, -1, 11);
    LinearLayout row = col(true);
    cell(row, txt("录音库", 20, INK, true), 36, 0, 2);
    latest = txt("", 13, MUTED, false);
    latest.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
    cell(row, latest, 36, 0, 1);
    add(screen, row, 36, 16);
    history = col(false);
    add(screen, history, -1, 1);
    caption = txt("录音仅存于本机。卸载前请导出重要文件。", 12, MUTED, false);
    caption.setGravity(Gravity.CENTER);
    add(screen, caption, -1, 18);
  }

  @Override
  protected void onSaveInstanceState(Bundle b) {
    super.onSaveInstanceState(b);
    if (export != null) b.putString("export", export.getPath());
  }

  @Override
  protected void onResume() {
    super.onResume();
    shown = -1;
    h.post(tick);
  }

  @Override
  protected void onPause() {
    h.removeCallbacks(tick);
    super.onPause();
  }

  @Override
  protected void onStop() {
    if (media != null && media.isPlaying()) {
      media.pause();
      play.setText("播放");
    }
    super.onStop();
  }

  @Override
  protected void onDestroy() {
    if (player != null) player.dismiss();
    release();
    super.onDestroy();
  }

  void release() {
    if (media != null) {
      media.release();
      media = null;
    }
  }

  final Runnable tick =
      new Runnable() {
        public void run() {
          int m = Job.mode;
          if (m != shown || seen != Job.finished) {
            boolean completed = seen != -1 && seen != Job.finished;
            if (m == 1) Arrays.fill(bars.y, 0);
            if (m == 0) {
              pending = false;
              load();
              if (completed && !Job.message.isEmpty()) toast(Job.message);
            }
            tag.setText(m == 1 ? "●  正在录音" : m == 2 ? "●  正在处理" : "●  准备就绪");
            rec.setText(m == 1 ? "■   完成录音" : m == 2 ? "停止处理" : "●   开始录音");
            rec.setTextColor(m == 1 ? WHITE : INK);
            bg(rec, m == 1 ? RED : MINT, 16);
            buttons.setVisibility(m == 0 ? View.VISIBLE : View.GONE);
            banner.setText(
                m == 1
                    ? (Job.saveOnly ? "本次只保存原声，结束后可以马上继续录音。" : "先保存原声，再依次生成滤波与 AI 人声。")
                    : m == 2 ? "处理时保留原声。可以稍后从录音库重试。" : Job.message);
            banner.setVisibility(banner.length() == 0 ? View.GONE : View.VISIBLE);
            seen = Job.finished;
            shown = m;
            bars.invalidate();
          }
          clock.setText(m == 2 ? Job.progress + "%" : time(m == 0 ? 0 : Job.elapsed));
          sub.setText(
              m == 0 ? (saveOnly() ? "仅存原声  ·  稍后可手动增强" : "录完自动增强  ·  始终保留原声") : Job.status);
          sub.setTextColor(m == 1 && Job.alarm != 0 ? 0xffffbc81 : 0xffc6dbd5);
          if (m == 1) bars.step();
          else if (m == 2) bars.invalidate();
          if (media != null && !dragging) {
            int now = media.getCurrentPosition();
            seek.setProgress(now);
            position.setText(time(now) + "   /   " + time(media.getDuration()));
            if (!media.isPlaying()) play.setText("播放");
          }
          h.postDelayed(this, 140);
        }
      };

  void primary() {
    if (Job.mode == 1) {
      Job.stop = true;
      rec.setText("保存中…");
      return;
    }
    if (Job.mode == 2) {
      Job.cancel = true;
      return;
    }
    if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != 0)
      requestPermissions(new String[] {android.Manifest.permission.RECORD_AUDIO}, 11);
    else begin("record", null, null);
  }

  @Override
  public void onRequestPermissionsResult(int req, String[] perm, int[] result) {
    super.onRequestPermissionsResult(req, perm, result);
    if (req == 12) {
      toast(result.length > 0 && result[0] == 0 ? "已允许显示任务通知" : "仍可在应用内完成录音");
      return;
    }
    if (req == 11 && result.length > 0 && result[0] == 0) begin("record", null, null);
    else toast("未获得麦克风权限，仍可导入录音。");
  }

  void begin(String what, Uri uri, File d) {
    if (pending || Job.mode != 0 || isFinishing()) return;
    Intent i = new Intent(this, Job.class).setAction(what);
    if (uri != null) i.setData(uri);
    if (d != null) i.putExtra("id", d.getName());
    try {
      pending = true;
      startForegroundService(i);
      h.postDelayed(() -> pending = false, 1400);
    } catch (Exception e) {
      pending = false;
      toast("未能启动，请在前台重试");
    }
  }

  void demo() {
    new AlertDialog.Builder(this)
        .setTitle("听一段模拟干扰")
        .setMessage("示例使用合成中文语音，加入持续音和底噪。处理后请在录音库切换试听。示例不能代表真实屏蔽盒的效果。")
        .setNegativeButton("取消", null)
        .setPositiveButton("生成对比", (d, w) -> begin("demo", null, null))
        .show();
  }

  void choose() {
    Intent i =
        new Intent(Intent.ACTION_OPEN_DOCUMENT)
            .setType("audio/*")
            .addCategory(Intent.CATEGORY_OPENABLE);
    try {
      startActivityForResult(i, 2);
    } catch (Exception e) {
      toast("系统文件选择器不可用");
    }
  }

  @Override
  protected void onActivityResult(int req, int res, Intent data) {
    super.onActivityResult(req, res, data);
    if (res != RESULT_OK || data == null || data.getData() == null) return;
    Uri uri = data.getData();
    if (req == 2) begin("import", uri, null);
    if (req == 3 && export != null) {
      File from = export;
      new Thread(
              () -> {
                try (InputStream in = new FileInputStream(from);
                    OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                  Job.copy(in, out);
                  out.flush();
                  h.post(() -> toast("已导出 " + from.getName()));
                } catch (Exception e) {
                  h.post(() -> toast("导出失败，请检查目标位置"));
                }
              })
          .start();
    }
  }

  String title(File d) {
    String type =
        new File(d, "demo").exists()
            ? "试听示例"
            : new File(d, "capture.csv").exists() ? "现场录音" : "导入音频";
    String id = d.getName();
    return type
        + "   "
        + id.substring(4, 6)
        + "/"
        + id.substring(6, 8)
        + "  "
        + id.substring(9, 11)
        + ":"
        + id.substring(11, 13)
        + ":"
        + id.substring(13, 15);
  }

  void load() {
    history.removeAllViews();
    File[] dirs = Job.base(this).listFiles(d -> new File(d, Job.variants[0]).isFile());
    if (dirs == null) dirs = new File[0];
    Arrays.sort(dirs, (a, b) -> b.getName().compareTo(a.getName()));
    latest.setText(dirs.length + " 条");
    if (dirs.length == 0) {
      LinearLayout empty = col(false);
      pad(empty, 18, 20);
      bg(empty, WHITE, 20);
      add(empty, txt("还没有录音", 16, INK, true), -1, 0);
      add(empty, txt("试试上方的示例，比较原声、滤波和 AI 人声。", 14, MUTED, false), -1, 9);
      add(history, empty, -1, 9);
    }
    for (File d : dirs) {
      LinearLayout item = col(true), desc = col(false);
      bg(item, WHITE, 18);
      pad(item, 15, 15);
      String t = "";
      try (Wav.Reader r = new Wav.Reader(new File(d, Job.variants[0]))) {
        t = time(r.frames * 1000 / r.rate);
      } catch (Exception ignored) {
      }
      add(desc, txt(title(d), 15, INK, true), -1, 0);
      add(
          desc,
          txt(
              t
                  + "    ·    "
                  + (new File(d, "strong.wav").exists()
                      ? "三版对比"
                      : new File(d, "standard.wav").exists() ? "原声与滤波" : "仅原声"),
              13,
              MUTED,
              false),
          -1,
          7);
      cell(item, desc, -1, 0, 4);
      cell(item, button("试听", GREEN, SAGE, v -> open(d)), 45, 3, 1);
      item.setOnClickListener(v -> open(d));
      add(history, item, -1, 10);
    }
  }

  File chosen;

  void open(File d) {
    if (Job.mode != 0) {
      toast("请先结束当前任务");
      return;
    }
    LinearLayout sheet = col(false);
    pad(sheet, 20, 20);
    ScrollView scroll = new ScrollView(this);
    scroll.addView(sheet);
    add(sheet, txt(title(d), 17, INK, true), -1, 0);
    LinearLayout switches = col(true);
    add(sheet, switches, 48, 18);
    TextView[] tabs = new TextView[3];
    seek = new SeekBar(this);
    add(sheet, seek, 40, 15);
    position = txt("", 14, MUTED, false);
    position.setGravity(Gravity.CENTER);
    add(sheet, position, 22, 1);
    play =
        button(
            "播放",
            WHITE,
            GREEN,
            v -> {
              if (media == null) return;
              if (media.isPlaying()) {
                media.pause();
                play.setText("播放");
              } else {
                if (media.getCurrentPosition() >= media.getDuration() - 35) media.seekTo(0);
                media.start();
                play.setText("暂停");
              }
            });
    add(sheet, play, 50, 15);
    dragging = false;
    seek.setOnSeekBarChangeListener(
        new SeekBar.OnSeekBarChangeListener() {
          public void onProgressChanged(SeekBar v, int n, boolean user) {
            if (user) position.setText(time(n));
          }

          public void onStartTrackingTouch(SeekBar v) {
            dragging = true;
          }

          public void onStopTrackingTouch(SeekBar v) {
            if (media != null) media.seekTo(v.getProgress(), MediaPlayer.SEEK_CLOSEST);
            dragging = false;
          }
        });
    for (int j = 0; j < 3; j++) {
      final int k = j;
      tabs[j] =
          button(
              Job.names[j],
              INK,
              BG,
              v -> {
                File f = new File(d, Job.variants[k]);
                if (!f.exists()) return;
                int ms = media == null ? 0 : media.getCurrentPosition();
                boolean was = media != null && media.isPlaying();
                release();
                chosen = f;
                try {
                  media = new MediaPlayer();
                  media.setDataSource(f.getPath());
                  media.prepare();
                  seek.setMax(media.getDuration());
                  media.seekTo(ms, MediaPlayer.SEEK_CLOSEST);
                  if (was) media.start();
                  play.setText(was ? "暂停" : "播放");
                  for (int a = 0; a < 3; a++) {
                    bg(tabs[a], k == a ? INK : BG, 13);
                    tabs[a].setTextColor(k == a ? WHITE : MUTED);
                  }
                } catch (Exception e) {
                  release();
                  toast("系统未能播放该文件，可以尝试导出");
                }
              });
      cell(switches, tabs[j], 46, j > 0 ? 5 : 0, 1);
      if (!new File(d, Job.variants[j]).exists()) {
        tabs[j].setEnabled(false);
        tabs[j].setAlpha(.35f);
      }
    }
    tabs[0].performClick();
    String hint = "建议调低音量。金额、日期和否定词请对照原声核实。";
    String advice = "";
    boolean caution = false;
    File stats = new File(d, "quality.json");
    if (stats.exists())
      try {
        JSONObject o =
            new JSONObject(new String(java.nio.file.Files.readAllBytes(stats.toPath()), "UTF-8"));
        long samples = o.getLong("samples16k"), near = o.getLong("nearFullScaleSamples");
        caution = o.optBoolean("preferOriginal", false);
        if (caution) advice = "建议保留原声  ·  持续强声或限幅可能掩盖人声，无法确认已恢复。";
        else if (near > samples * .001) advice = "部分采样接近满幅，可能有削波。";
        if (o.optLong("stereoProtectedSamples", 0) > 0) hint = "部分双声道片段已调整混合比例。" + hint;
        if (!caution && o.getLong("lowBandFrames") > 0) advice = "建议试听滤波版  ·  已尝试压低强低频。";
      } catch (Exception ignored) {
      }
    if (!advice.isEmpty()) {
      TextView recommendation = txt(advice, 14, caution ? 0xff744000 : INK, true);
      bg(recommendation, caution ? 0xffffefd5 : SAGE, 14);
      pad(recommendation, 12, 11);
      add(sheet, recommendation, -1, 12);
    }
    add(sheet, txt(hint, 13, MUTED, false), -1, 14);
    add(
        sheet,
        button(
            "导出当前版本  ·  WAV",
            GREEN,
            SAGE,
            v -> {
              export = chosen;
              Intent it =
                  new Intent(Intent.ACTION_CREATE_DOCUMENT)
                      .setType("audio/wav")
                      .addCategory(Intent.CATEGORY_OPENABLE)
                      .putExtra(
                          Intent.EXTRA_TITLE, "ClearRec_" + d.getName() + "_" + chosen.getName());
              try {
                startActivityForResult(it, 3);
              } catch (Exception e) {
                toast("文件选择器不可用");
              }
            }),
        48,
        15);
    if (!new File(d, "strong.wav").exists())
      add(
          sheet,
          button(
              new File(d, "standard.wav").isFile() ? "继续生成 AI 人声" : "生成增强版",
              GREEN,
              BG,
              v -> {
                player.dismiss();
                begin("redo", null, d);
              }),
          46,
          8);
    LinearLayout foot = col(true);
    cell(
        foot,
        button(
            "删除",
            RED,
            0,
            v ->
                new AlertDialog.Builder(this)
                    .setTitle("删除这条录音？")
                    .setMessage("本机保存的所有版本都会删除，操作无法撤销。")
                    .setNegativeButton("取消", null)
                    .setPositiveButton(
                        "确认删除",
                        (a, w) -> {
                          player.dismiss();
                          File[] fs = d.listFiles();
                          if (fs != null) for (File f : fs) f.delete();
                          if (!d.delete()) toast("部分文件未删除");
                          load();
                        })
                    .show()),
        48,
        0,
        1);
    cell(foot, button("关闭", INK, 0, v -> player.dismiss()), 48, 0, 1);
    add(sheet, foot, 48, 6);
    player = new AlertDialog.Builder(this).setView(scroll).create();
    player.setOnDismissListener(x -> release());
    player.show();
  }

  void settings() {
    LinearLayout sheet = col(false);
    pad(sheet, 22, 16);
    Switch buzz = new Switch(this);
    buzz.setText("异常时振动提醒");
    buzz.setTextColor(INK);
    SharedPreferences prefs = getSharedPreferences("prefs", 0);
    buzz.setChecked(prefs.getBoolean("buzz", false));
    buzz.setOnCheckedChangeListener((v, e) -> prefs.edit().putBoolean("buzz", e).apply());
    Switch fast = new Switch(this);
    fast.setText("录音结束后仅存原声");
    fast.setTextColor(INK);
    fast.setChecked(prefs.getBoolean("saveOnly", false));
    fast.setOnCheckedChangeListener((v, e) -> prefs.edit().putBoolean("saveOnly", e).apply());
    add(sheet, fast, 52, 0);
    add(sheet, txt("下次录音生效。可连续录制多段，稍后在试听页手动增强。导入和内置示例仍自动处理。", 14, MUTED, false), -1, 4);
    if (Build.VERSION.SDK_INT >= 33
        && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != 0)
      add(
          sheet,
          button(
              "允许通知栏显示录音与停止按钮",
              GREEN,
              SAGE,
              v ->
                  requestPermissions(
                      new String[] {android.Manifest.permission.POST_NOTIFICATIONS}, 12)),
          50,
          14);
    add(sheet, buzz, 52, 12);
    add(sheet, txt("持续尖音、强底噪、削波或近静音可能触发提醒，不能确认附近存在干扰器。振动声可能被录入。", 14, MUTED, false), -1, 8);
    add(
        sheet,
        txt("支持 WAV 和系统可解码的音频。压缩文件会先转成单声道 PCM。导出时请留意自选目标是否同步到云端。", 14, MUTED, false),
        -1,
        14);
    add(
        sheet,
        txt("ClearRec  0.3.0 α   ·   Apache 2.0\n模型 GTCRN   ·   推理 ONNX Runtime", 13, MUTED, false),
        -1,
        18);
    add(
        sheet,
        button(
            "开源许可",
            GREEN,
            SAGE,
            v -> {
              try {
                String[] names = getAssets().list("notices");
                new AlertDialog.Builder(this)
                    .setItems(
                        names,
                        (d, n) -> {
                          try {
                            String msg =
                                new String(Job.asset(this, "notices/" + names[n]), "UTF-8");
                            new AlertDialog.Builder(this)
                                .setTitle(names[n])
                                .setMessage(msg)
                                .setPositiveButton("关闭", null)
                                .show();
                          } catch (Exception ignored) {
                          }
                        })
                    .show();
              } catch (Exception ignored) {
              }
            }),
        48,
        16);
    ScrollView s = new ScrollView(this);
    s.addView(sheet);
    new AlertDialog.Builder(this).setTitle("设置与说明").setView(s).setPositiveButton("完成", null).show();
  }
}
