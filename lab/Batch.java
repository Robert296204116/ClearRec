package org.clearrec;

import java.io.File;
import java.nio.file.*;

/** Render all files for the hold-out comparison using one fixed engine version. */
public final class Batch {
  public static void main(String[] args) throws Exception {
    byte[] weights = Files.readAllBytes(Paths.get(args[0]));
    for (String file : Files.readAllLines(Paths.get(args[1]))) {
      File src = new File(file);
      File dest = new File(src.getParentFile(), args[2]);
      dest.mkdirs();
      Engine.Stats stats =
          Engine.run(
              src,
              new File(dest, "standard.wav"),
              new File(dest, "strong.wav"),
              weights,
              x -> {},
              false);
      Files.write(dest.toPath().resolve("quality.json"), stats.report().getBytes("UTF-8"));
      System.out.println(src);
    }
  }
}
