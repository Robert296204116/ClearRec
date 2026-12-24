package org.clearrec;

import java.util.Arrays;

/** Analysis uses only the input. It never reads clean references or ASR output. */
final class Condition {
  private static final int H = Engine.H;
  private final double[] level = new double[96];
  private final double[] ramp = new double[96];
  private boolean started;
  private double mix;
  boolean steady, suspectLimit;

  void measure(float[][] x, int len, boolean low) {
    int nearLimit = 0, full = 0;
    for (int i = 0; i < len; i++) {
      double e = 0;
      for (float v : x[i]) {
        e += (double) v * v;
        if (Math.abs(v) > .985) nearLimit++;
        if (Math.abs(v) > .999) full++;
      }
      level[i] = e / H;
    }
    Arrays.sort(level, 0, len);
    // A loud, almost unmodulated signal is a poor candidate for aggressive noise reduction.
    // A short tail inherits the preceding block's decision to avoid a sudden burst.
    if (len >= 12)
      steady = !low && level[len / 2] > .001 && level[len * 9 / 10] < level[len / 10] * 1.585;
    suspectLimit = nearLimit > len * H * .04 || full > len * H * .006;
    if (low) steady = false;
    double target = steady || suspectLimit ? 1 : 0;
    if (!started) mix = target;
    started = true;
    for (int i = 0; i < len; i++) {
      mix += Math.max(-.125, Math.min(.125, target - mix));
      ramp[i] = .5 - .5 * Math.cos(Math.PI * mix);
    }
  }

  double dry(int i) {
    return ramp[i];
  }
}
