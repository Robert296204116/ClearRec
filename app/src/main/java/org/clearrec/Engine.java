package org.clearrec;

import ai.onnxruntime.*;
import java.io.*;
import java.nio.*;
import java.util.*;

/** Shared by the Android worker and desktop benchmark. All STFT state is per recording. */
public final class Engine {
  static final int N = 512, H = 256, B = 257;
  static final double[] win = new double[N], cos = new double[N], sin = new double[N];

  static {
    for (int i = 0; i < N; i++) {
      win[i] = Math.sin(Math.PI * i / N);
      cos[i] = Math.cos(2 * Math.PI * i / N);
      sin[i] = Math.sin(2 * Math.PI * i / N);
    }
  }

  static void fft(double[] x, double[] y, boolean inverse) {
    for (int i = 0; i < N; i++) {
      int j = Integer.reverse(i) >>> 23;
      if (j > i) {
        double a = x[i];
        x[i] = x[j];
        x[j] = a;
        a = y[i];
        y[i] = y[j];
        y[j] = a;
      }
    }
    for (int m = 2; m <= N; m *= 2)
      for (int i = 0; i < N; i += m)
        for (int j = 0; j < m / 2; j++) {
          int a = i + j, b = a + m / 2, k = j * N / m;
          double c = cos[k], s = inverse ? sin[k] : -sin[k];
          double u = c * x[b] - s * y[b], v = s * x[b] + c * y[b];
          x[b] = x[a] - u;
          y[b] = y[a] - v;
          x[a] += u;
          y[a] += v;
        }
    if (inverse)
      for (int i = 0; i < N; i++) {
        x[i] /= N;
        y[i] /= N;
      }
  }

  static void synth(double[] a, double[] b, float[] tail, float[] out) {
    b[0] = b[H] = 0;
    for (int k = 1; k < H; k++) {
      a[N - k] = a[k];
      b[N - k] = -b[k];
    }
    fft(a, b, true);
    for (int j = 0; j < H; j++) {
      out[j] = (float) (a[j] * win[j] + tail[j]);
      tail[j] = (float) (a[H + j] * win[H + j]);
    }
  }

  /** Cache outputs stay owned by their Result until the following inference is complete. */
  static final class Model implements AutoCloseable {
    final OrtEnvironment env = OrtEnvironment.getEnvironment();
    final OrtSession session;
    final Map<String, OnnxTensor> inputs = new LinkedHashMap<>();
    final FloatBuffer bin = direct(B * 2);
    final OnnxTensor spectrum;
    final OnnxTensor[] init = new OnnxTensor[3];
    final String[] keys = {"conv_cache", "tra_cache", "inter_cache"};
    OrtSession.Result state;

    static FloatBuffer direct(int n) {
      return ByteBuffer.allocateDirect(4 * n).order(ByteOrder.nativeOrder()).asFloatBuffer();
    }

    Model(byte[] model) throws OrtException {
      try (OrtSession.SessionOptions op = new OrtSession.SessionOptions()) {
        op.setIntraOpNumThreads(1);
        op.setInterOpNumThreads(1);
        session = env.createSession(model, op);
      }
      spectrum = OnnxTensor.createTensor(env, bin, new long[] {1, B, 1, 2});
      inputs.put("mix", spectrum);
      long[][] dims = {{2, 1, 16, 16, 33}, {2, 3, 1, 1, 16}, {2, 1, 33, 16}};
      for (int j = 0; j < 3; j++) {
        int n = 1;
        for (long d : dims[j]) n *= d;
        init[j] = OnnxTensor.createTensor(env, direct(n), dims[j]);
        inputs.put(keys[j], init[j]);
      }
    }

    void next(double[] a, double[] b) throws OrtException {
      bin.clear();
      for (int j = 0; j < B; j++) bin.put((float) a[j]).put((float) b[j]);
      bin.rewind();
      OrtSession.Result old = state;
      state = session.run(inputs);
      if (old != null) old.close();
      for (String k : keys) inputs.put(k, (OnnxTensor) state.get(k + "_out").get());
      FloatBuffer out = ((OnnxTensor) state.get("enh").get()).getFloatBuffer();
      for (int j = 0; j < B; j++) {
        a[j] = out.get();
        b[j] = out.get();
      }
    }

    public void close() throws OrtException {
      if (state != null) state.close();
      for (OnnxTensor t : init) t.close();
      spectrum.close();
      session.close();
    }
  }

  public interface Progress {
    void update(int percent) throws IOException;
  }

  public static final class Stats {
    long frames, low, tones, clipped, samples, steady, limited, guarded;
    boolean hasModel;
    long stereoProtected;

    public boolean preferOriginal() {
      return guarded * 2 >= frames && frames >= 12;
    }

    public String report() {
      return String.format(
          Locale.ROOT,
          "{\"frames\":%d,\"lowBandFrames\":%d,\"tonalFrames\":%d,\"nearFullScaleSamples\":%d,\"samples16k\":%d,\"steadyFrames\":%d,\"limitedFrames\":%d,\"guardedFrames\":%d,\"preferOriginal\":%b,\"ai\":%b,\"stereoProtectedSamples\":%d}",
          frames,
          low,
          tones,
          clipped,
          samples,
          steady,
          limited,
          guarded,
          preferOriginal(),
          hasModel,
          stereoProtected);
    }
  }

  /**
   * One block of lookahead estimates a persistent spectral floor. No clean reference at inference.
   */
  static final class Profile {
    final double[] target = new double[B],
        gain = new double[B],
        noise = new double[B],
        mask = new double[B];
    boolean lowDominant, tone, first = true;

    Profile() {
      Arrays.fill(gain, 1);
      Arrays.fill(mask, 1);
    }

    void estimate(double[][] power, int len) {
      double[] scratch = new double[len], ordered = new double[17];
      int narrow = 0;
      for (int i = 0; i < len; i++) {
        double sum = 0, lo = 0;
        for (int k = 0; k < B; k++) {
          sum += power[i][k];
          if (k < 12) lo += power[i][k];
        }
        if (sum > 1.0 && lo > .985 * sum) narrow++;
      }
      lowDominant = len >= 12 && narrow > .78 * len;
      tone = false;
      Arrays.fill(target, 1);
      for (int k = 0; k < B; k++) {
        for (int i = 0; i < len; i++) scratch[i] = power[i][k];
        Arrays.sort(scratch);
        double q = len < 12 ? 0 : scratch[len / 5] * 3.7;
        noise[k] = first ? q : Math.min(q * 2, .2 * noise[k] + .8 * q);
        if (k < 2) target[k] = 0.03;
        if (lowDominant && k <= 15) target[k] = k < 12 ? .0002 : .25 * (k - 11);
      }
      for (int k = 3; k < B - 2; k++) {
        int j = 0;
        for (int a = Math.max(1, k - 8); a <= Math.min(k + 8, B - 1); a++) ordered[j++] = noise[a];
        Arrays.sort(ordered, 0, j);
        double bg = Math.max(1e-6, ordered[j / 2]);
        if (noise[k] > bg * 18 && noise[k] > .0001) {
          tone = true;
          for (int d = -2; d <= 2; d++)
            target[k + d] =
                Math.min(
                    target[k + d],
                    Math.max(.001, Math.min(.18, Math.sqrt(bg / (noise[k] + 1e-12)) * .7))
                        * (Math.abs(d) == 2 ? 2.0 : 1.));
        }
      }
      if (first) System.arraycopy(target, 0, gain, 0, B);
      first = false;
    }
  }

  // Run the steep highpass continuously so it is warm if low-band overload starts later.
  static final class Rumble {
    static final int ORDER = 24;
    final double[][] sos = new double[ORDER / 2][5];
    double blend;

    Rumble() {
      double w = 2 * Math.PI * 400 / 16000;
      for (int j = 0; j < sos.length; j++) {
        double alpha = Math.sin(w) * Math.cos((2 * j + 1) * Math.PI / (2 * ORDER));
        sos[j][0] = (.5 + .5 * Math.cos(w)) / (1 + alpha);
        sos[j][1] = -2 * Math.cos(w) / (1 + alpha);
        sos[j][2] = (1 - alpha) / (1 + alpha);
      }
    }

    float filter(double x) {
      for (double[] q : sos) {
        double y = q[0] * x + q[3];
        q[3] = q[4] - 2 * q[0] * x - q[1] * y;
        q[4] = q[0] * x - q[2] * y;
        x = y;
      }
      return (float) x;
    }
  }

  public static Stats runVoice(File src, File strong, byte[] weights, Progress callback)
      throws Exception {
    if (weights == null) throw new IllegalArgumentException("模型未加载");
    return run(src, null, strong, weights, callback, false);
  }

  public static Stats run(
      File src, File standard, File strong, byte[] weights, Progress progress, boolean netOnly)
      throws Exception {
    if ((standard != null
            && (src.getCanonicalFile().equals(standard.getCanonicalFile())
                || standard.getCanonicalFile().equals(strong.getCanonicalFile())))
        || src.getCanonicalFile().equals(strong.getCanonicalFile()))
      throw new IOException("请使用不同文件");
    Stats stat = new Stats();
    try (Wav.Reader reader = new Wav.Reader(src);
        Model model = weights == null ? null : new Model(weights);
        Wav.Writer dsp = standard == null ? null : new Wav.Writer(standard, 16000);
        Wav.Writer ai = model == null ? null : new Wav.Writer(strong, 16000)) {
      Wav.Source input = new Wav.Source(reader);
      stat.hasModel = model != null;
      Condition guard = new Condition();
      final int K = 96;
      double[][] re = new double[K][N], im = new double[K][N], power = new double[K][B];
      double[] u = new double[N], v = new double[N];
      float[] prev = new float[H], raw = new float[H], dTail = new float[H], aTail = new float[H];
      float[] dOut = new float[H], aOut = new float[H];
      Profile profile = new Profile();
      Rumble high = new Rumble();
      float[][] blocks = new float[K][H], filtered = new float[K][H];
      long produced = 0, frame = 0, frames = 1 + (input.total + H - 1) / H;

      while (frame < frames) {
        int len = (int) Math.min(K, frames - frame);
        int dominated = 0;
        double bandTotal = 0, bandResidual = 0;
        for (int i = 0; i < len; i++) {
          raw = blocks[i];
          Arrays.fill(raw, 0);
          int read = input.fill(raw);
          stat.samples += read;
          double before = 0, after = 0;
          for (int j = 0; j < H; j++) {
            if (Math.abs(raw[j]) >= .999f) stat.clipped++;
            float hp = filtered[i][j] = high.filter(raw[j]);
            before += raw[j] * raw[j];
            after += hp * hp;
          }
          bandTotal += before;
          bandResidual += after;
          if (before > .25 && after < before * .0005) dominated++;
        }
        // Look at the full block as well as quiet gaps. Stronger speech can otherwise
        // repeatedly switch off the high-pass path. Hysteresis avoids level jumps.
        boolean staying = high.blend > .5;
        double limit = staying ? .012 : .005;
        boolean low =
            !netOnly
                && bandTotal > len * .25
                && bandResidual < bandTotal * limit
                && (len >= 12 ? dominated > len * (staying ? .18 : .30) : staying);
        if (low) stat.low += len;
        guard.measure(blocks, len, low);
        if (guard.steady) stat.steady += len;
        if (guard.suspectLimit) stat.limited += len;
        if (guard.steady || guard.suspectLimit) stat.guarded += len;
        for (int i = 0; i < len; i++) {
          raw = blocks[i];
          for (int j = 0; j < H; j++) {
            high.blend += Math.min(.004, Math.max(-.004, (low ? 1 : 0) - high.blend));
            if (low && frame == 0 && i == 0) high.blend = 1;
            double z = filtered[i][j] * 24.;
            if (frame == 0 && i < 2) z *= Math.max(0, (i * H + j - 256) / 256.);
            raw[j] = (float) (raw[j] * (1 - high.blend) + Math.tanh(z) * high.blend);
          }
          for (int j = 0; j < H; j++) {
            re[i][j] = prev[j] * win[j];
            re[i][j + H] = raw[j] * win[j + H];
          }
          System.arraycopy(raw, 0, prev, 0, H);
          Arrays.fill(im[i], 0);
          fft(re[i], im[i], false);
          for (int k = 0; k < B; k++) power[i][k] = re[i][k] * re[i][k] + im[i][k] * im[i][k];
        }
        profile.estimate(power, len);
        stat.frames += len;
        if (profile.tone) stat.tones += len;
        for (int i = 0; i < len; i++, frame++) {
          if ((frame & 15) == 0) progress.update((int) (frame * 100 / frames));
          double[] a = re[i], b = im[i];
          double protect = netOnly ? 0 : guard.dry(i);
          for (int k = 0; k < B; k++) {
            double gain = profile.gain[k] = .67 * profile.gain[k] + .33 * profile.target[k];
            double local =
                (2 * power[i][k] + power[i][Math.max(k - 1, 0)] + power[i][Math.min(k + 1, H)])
                    * .25;
            double post = Math.max(0, 1 - profile.noise[k] / (local + 1e-11));
            double g = profile.mask[k] = .55 * profile.mask[k] + .45 * (.24 + .76 * post);
            if (low) {
              g = 1;
              gain = 1;
            }
            // Keep the conservative copy close to the actual recording on difficult blocks.
            double soft = gain * g;
            soft += .90 * protect * (1 - soft);
            u[k] = a[k] * soft;
            v[k] = b[k] * soft;
            if (!netOnly) {
              a[k] *= gain;
              b[k] *= gain;
            }
          }
          if (model != null) {
            model.next(a, b);
            // Blend with the phase-aligned conservative spectrum before synthesis.
            // Avoid amplifying missing content, in particular in strong, steady noise.
            double base = netOnly ? 0 : (low ? .5 : .12);
            double dry = base + protect * (.65 - base);
            for (int k = 0; k < B; k++) {
              a[k] += dry * (u[k] - a[k]);
              b[k] += dry * (v[k] - b[k]);
            }
          }
          if (dsp != null) synth(u, v, dTail, dOut);
          if (model != null) synth(a, b, aTail, aOut);
          if (frame == 0) continue;
          int n = (int) Math.min(H, input.total - produced);
          for (int j = 0; j < n; j++) {
            if (!Float.isFinite(aOut[j])) throw new IllegalStateException("模型输出异常");
          }
          if (dsp != null) dsp.put(dOut, n);
          if (ai != null) ai.put(aOut, n);
          produced += n;
        }
      }
      if (produced != input.total) throw new IOException("录音长度异常");
      stat.stereoProtected = reader.stereo.protectedSamples;
      progress.update(100);
    }
    return stat;
  }
}
