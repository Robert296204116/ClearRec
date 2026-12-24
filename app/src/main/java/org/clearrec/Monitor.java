package org.clearrec;

/** Advisory only. This classifier sees PCM artifacts, never the presence of a device. */
final class Monitor {
  final double[] re = new double[Engine.N], im = new double[Engine.N];
  int hot, quiet, line, wide;
  double flatness, concentration;

  int accept(byte[] pcm, int size, int rate, double rms, int peak, int clipped, boolean muted) {
    hot = clipped > size * .001 || rms > .19 ? hot + 1 : 0;
    quiet = peak <= 3 ? quiet + 1 : 0;
    int step = Math.max(1, rate / 16000);
    if (size / 2 >= step * Engine.N) {
      for (int k = 0; k < Engine.N; k++) {
        int j = k * step * 2;
        re[k] =
            ((short) ((pcm[j] & 255) | (pcm[j + 1] << 8))) / 32768. * Engine.win[k] * Engine.win[k];
        im[k] = 0;
      }
      Engine.fft(re, im, false);
      double max = 0, sum = 0, logs = 0;
      int top = 0, hi = (int) (Engine.N * 3950. * step / rate);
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
      line =
          top * rate / (step * Engine.N) > 650 && rms > .012 && concentration > .39 ? line + 1 : 0;
      wide = flatness > .42 && rms > .045 ? wide + 1 : 0;
    }
    if (muted) return 1;
    if (quiet >= 30) return 2;
    if (hot >= 12) return 3;
    if (line >= 15) return 4;
    if (wide >= 22) return 5;
    return 0;
  }

  static final String[] TEXT = {
    "", "系统已将输入静音", "持续近静音，请检查输入", "持续高电平或削波", "持续尖音，可能掩盖人声", "底噪持续偏强，请留意收音"
  };
}
