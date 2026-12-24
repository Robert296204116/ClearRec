package org.clearrec;

/** PCM16 stereo fold-down. Only deviate from equal weights on strong evidence. */
final class Stereo {
  private boolean first = true;
  private double left = .5;
  long protectedSamples;

  private static short sample(byte[] pcm, int offset) {
    return (short) ((pcm[offset] & 255) | (pcm[offset + 1] << 8));
  }

  void mix(byte[] pcm, float[] mono, int sr) {
    // Evaluate in short non-overlapping windows, cross-fade changes over 12 ms.
    int window = Math.max(256, sr / 4);
    for (int i = 0; i < mono.length; i += window) {
      int end = Math.min(mono.length, i + window);
      double aa = 0, bb = 0, ab = 0;
      int ac = 0, bc = 0;
      for (int j = i; j < end; j++) {
        double a = sample(pcm, j * 4), b = sample(pcm, j * 4 + 2);
        aa += a * a;
        bb += b * b;
        ab += a * b;
        if (Math.abs(a) >= 32735) ac++;
        if (Math.abs(b) >= 32735) bc++;
      }
      double target = .5;
      int count = end - i;
      if (count < 128 && !first) target = left;
      else if (aa > 1e4 * bb) target = 1;
      else if (bb > 1e4 * aa) target = 0;
      else if (ac > count * .025 && bc == 0 && bb > count * 16384.) target = 0;
      else if (bc > count * .025 && ac == 0 && aa > count * 16384.) target = 1;
      // Keep a stable polarity rather than following whichever channel is louder.
      else if (ab < -.78 * Math.sqrt(aa * bb)) target = 1;
      if (target != .5) protectedSamples += count;
      if (first) left = target;
      first = false;
      double step = 1. / (.012 * sr);
      for (int j = i; j < end; j++) {
        left += Math.max(-step, Math.min(step, target - left));
        mono[j] =
            (float) ((sample(pcm, 4 * j) * left + sample(pcm, 4 * j + 2) * (1 - left)) / 32768.);
      }
    }
  }
}
