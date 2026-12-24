package org.clearrec;

/** Advisory only. This classifier sees PCM artifacts, never the presence of a device. */
final class Monitor {
  final double[] re = new double[Engine.N], im = new double[Engine.N];
  int hot, quiet, line, wide;
  private final boolean[] silent = new boolean[30];
  private int quietCursor, observed;
  // Track two seconds of level variation even when automatic gain hides clipping.
  final double[] envelope = new double[20];
  final double[] sorted = new double[20];
  int cursor, filled;
  final int[] peaks = new int[20];

  int accept(byte[] data, int n, int sr, boolean muted) {
    double sum = 0;
    int peak = 0, clip = 0;
    for (int i = 0; i < n; i += 2) {
      int v = Math.abs((int) (short) ((data[i] & 255) | (data[i + 1] << 8)));
      sum += v * (double) v;
      peak = Math.max(peak, v);
      if (v >= 32735) clip++;
    }
    return accept(data, n, sr, Math.sqrt(sum / (n / 2)) / 32768., peak, clip, muted);
  }

  double rms;
  int peak, clip;
  double flatness, concentration;

  int accept(byte[] pcm, int size, int rate, double rms, int peak, int clipped, boolean muted) {
    this.rms = rms;
    this.peak = peak;
    this.clip = clipped;
    int now = cursor;
    peaks[now] = 0;
    envelope[now] = rms;
    cursor = (cursor + 1) % envelope.length;
    filled = Math.min(filled + 1, envelope.length);
    hot = clipped > size * .001 || rms > .19 ? hot + 1 : 0;
    // A few ADC counts or an isolated click must not hide three seconds of near-silence.
    if (silent[quietCursor]) quiet--;
    silent[quietCursor] = rms < .00030;
    if (silent[quietCursor]) quiet++;
    quietCursor = (quietCursor + 1) % silent.length;
    observed = Math.min(observed + 1, silent.length);
    // Inspect native PCM. Naive decimation folds high frequencies into the voice band.
    boolean repeated = false;
    if (size / 2 >= Engine.N) {
      for (int k = 0; k < Engine.N; k++) {
        int j = k * 2;
        re[k] =
            ((short) ((pcm[j] & 255) | (pcm[j + 1] << 8))) / 32768. * Engine.win[k] * Engine.win[k];
        im[k] = 0;
      }
      Engine.fft(re, im, false);
      double max = 0, sum = 0, logs = 0;
      int top = 0, hi = (int) (Engine.N * 3950. / rate);
      for (int k = 2; k < hi; k++) {
        double p = re[k] * re[k] + im[k] * im[k] + 1e-15;
        sum += p;
        logs += Math.log(p);
        if (p > max) {
          max = p;
          top = k;
        }
      }
      flatness = Math.exp(logs / (hi - 2)) * (hi - 2) / sum;
      concentration = max / sum;
      line = top * rate / (Engine.N) > 650 && rms > .012 && concentration > .39 ? line + 1 : 0;
      // A syllable may temporarily exceed the interfering tone.
      if (top * rate / Engine.N > 650 && rms > .012 && concentration > .26) peaks[now] = top;
      if (filled == peaks.length && peaks[now] > 0) {
        int same = 0;
        for (int bin : peaks) if (bin == top) same++;
        repeated = same >= 11;
      }
      wide = flatness > .42 && rms > .045 ? wide + 1 : 0;
    }
    if (muted) return 1;
    if (observed == silent.length && quiet >= 28 && rms < .00030) return 2;
    if (hot >= 12) return 3;
    if (line >= 15 || repeated) return 4;
    if (wide >= 22) return 5;
    if (filled == envelope.length) {
      System.arraycopy(envelope, 0, sorted, 0, filled);
      java.util.Arrays.sort(sorted);
      if (sorted[10] > .020 && sorted[17] < sorted[2] * 1.18) return 6;
    }
    return 0;
  }

  static final String[] TEXT = {
    "", "系统已将输入静音", "持续近静音，请检查输入", "持续高电平或削波", "持续尖音，可能掩盖人声", "底噪持续偏强，请留意收音", "声音强且持续不变，请核对人声"
  };
}
